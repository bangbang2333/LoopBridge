package com.sam.closedloop.data

import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import org.json.JSONObject

/** Persists listener liveness so the separate foreground watchdog can detect a silent detach. */
object NotificationListenerHealthStore {
    const val ACTION_HEALTH_CHANGED =
        "com.sam.closedloop.action.NOTIFICATION_LISTENER_HEALTH_CHANGED"
    private const val PREFS = "notification_listener_health"
    private const val KEY_CONNECTED = "connected"
    private const val KEY_LAST_HEARTBEAT = "last_heartbeat"
    private const val KEY_CONNECTION_GENERATION = "connection_generation"
    private const val STATE_CONNECTED = "listener.connected"
    private const val STATE_LAST_HEARTBEAT = "listener.last_heartbeat"
    private const val STATE_SNAPSHOT = "listener.health_snapshot"

    data class Snapshot(
        val connected: Boolean,
        val lastHeartbeatMillis: Long,
        val connectionGeneration: Long = 0L
    ) {
        fun isFresh(now: Long, maxAgeMillis: Long): Boolean {
            val ageMillis = now - lastHeartbeatMillis
            return connected &&
                lastHeartbeatMillis > 0L &&
                ageMillis in 0..maxAgeMillis
        }
    }

    /**
     * Records an actual framework onListenerConnected() callback.
     *
     * Heartbeats deliberately do not advance this generation. Recovery verification can
     * therefore distinguish a new system binding from work that was queued by the old binding.
     */
    fun markConnected(context: Context): Snapshot? {
        return mutateSnapshot(context, "mark_connected") { current ->
            val nextGeneration = if (current.connectionGeneration == Long.MAX_VALUE) {
                1L
            } else {
                current.connectionGeneration + 1L
            }
            Snapshot(
                connected = true,
                lastHeartbeatMillis = System.currentTimeMillis(),
                connectionGeneration = nextGeneration
            )
        }
    }

    /**
     * Updates liveness only for the currently connected generation.
     *
     * A delayed poll/parse callback from a released listener must never turn a disconnected
     * snapshot back into a healthy connection.
     */
    fun markHeartbeat(
        context: Context,
        expectedConnectionGeneration: Long? = null
    ): Boolean = mutateSnapshot(context, "mark_heartbeat") { current ->
        if (!current.connected ||
            (expectedConnectionGeneration != null &&
                current.connectionGeneration != expectedConnectionGeneration)
        ) {
            null
        } else {
            current.copy(lastHeartbeatMillis = System.currentTimeMillis())
        }
    } != null

    /**
     * Clears the persisted connection result when the app process starts.
     * The secure setting may still say that access is enabled while Android
     * has not actually rebound the NotificationListenerService yet.
     */
    fun markProcessStarted(context: Context) {
        mutateSnapshot(context, "mark_process_started") { current ->
            Snapshot(
                connected = false,
                lastHeartbeatMillis = 0L,
                connectionGeneration = current.connectionGeneration
            )
        }
    }

    /**
     * Marks only the binding generation observed by the recovery caller as disconnected.
     * A delayed unbind step must not overwrite a newer onListenerConnected() callback.
     */
    fun markDisconnected(
        context: Context,
        expectedConnectionGeneration: Long? = null
    ): Boolean = mutateSnapshot(context, "mark_disconnected") { current ->
        if (expectedConnectionGeneration != null &&
            current.connectionGeneration != expectedConnectionGeneration
        ) {
            null
        } else {
            current.copy(connected = false)
        }
    } != null

    fun snapshot(context: Context): Snapshot {
        repeat(MAX_ATOMIC_UPDATE_ATTEMPTS) {
            when (val read = BridgeStateStore.readStringResult(context, STATE_SNAPSHOT)) {
                is BridgeStateStore.ReadResult.Value -> {
                    read.value.toSnapshotOrNull(context)?.let { return it }
                    val legacy = legacySnapshot(context)
                    when (BridgeStateStore.compareAndSetString(
                            context = context,
                            key = STATE_SNAPSHOT,
                            expectedValue = read.value,
                            updatedValue = legacy.toJson()
                        )
                    ) {
                        BridgeStateStore.CompareAndSetResult.UPDATED -> return legacy
                        BridgeStateStore.CompareAndSetResult.MISMATCH -> Unit
                        BridgeStateStore.CompareAndSetResult.FAILED ->
                            return unavailableSnapshot(legacy)
                    }
                }
                BridgeStateStore.ReadResult.Missing -> {
                    val legacy = legacySnapshot(context)
                    // Missing is itself the expected state. Never publish a legacy migration with
                    // a non-conditional put: another process may have installed a newer generation
                    // between this read and the write.
                    when (BridgeStateStore.compareAndSetString(
                            context = context,
                            key = STATE_SNAPSHOT,
                            expectedValue = null,
                            updatedValue = legacy.toJson()
                        )
                    ) {
                        BridgeStateStore.CompareAndSetResult.UPDATED -> return legacy
                        BridgeStateStore.CompareAndSetResult.MISMATCH -> Unit
                        BridgeStateStore.CompareAndSetResult.FAILED ->
                            return unavailableSnapshot(legacy)
                    }
                }
                BridgeStateStore.ReadResult.Failure ->
                    return unavailableSnapshot(legacySnapshot(context))
            }
        }
        recordAtomicUpdateExhausted(context, "snapshot_migration")
        return unavailableSnapshot(legacySnapshot(context))
    }

    fun isConnected(context: Context): Boolean = snapshot(context).connected

    fun getLastHeartbeatMillis(context: Context): Long = snapshot(context).lastHeartbeatMillis

    fun heartbeatAgeMillis(context: Context): Long {
        val lastHeartbeat = getLastHeartbeatMillis(context)
        if (lastHeartbeat <= 0L) return Long.MAX_VALUE
        return System.currentTimeMillis() - lastHeartbeat
    }

    fun isFresh(context: Context, maxAgeMillis: Long): Boolean {
        return snapshot(context).isFresh(System.currentTimeMillis(), maxAgeMillis)
    }

    private data class SnapshotRecord(val raw: String?, val snapshot: Snapshot)

    private fun mutateSnapshot(
        context: Context,
        operation: String,
        transform: (Snapshot) -> Snapshot?
    ): Snapshot? {
        repeat(MAX_ATOMIC_UPDATE_ATTEMPTS) {
            val record = currentRecord(context) ?: return null
            val updated = transform(record.snapshot) ?: return null
            when (BridgeStateStore.compareAndSetString(
                    context = context,
                    key = STATE_SNAPSHOT,
                    expectedValue = record.raw,
                    updatedValue = updated.toJson()
                )
            ) {
                BridgeStateStore.CompareAndSetResult.UPDATED -> {
                    mirrorLegacyState(context, updated)
                    notifyHealthChanged(context)
                    return updated
                }
                BridgeStateStore.CompareAndSetResult.MISMATCH -> Unit
                BridgeStateStore.CompareAndSetResult.FAILED -> return null
            }
        }
        recordAtomicUpdateExhausted(context, operation)
        return null
    }

    /**
     * Returns the exact raw value that the caller must compare-and-set, including `null` for an
     * uninitialized store. A mutation applies its transformed state directly against that value;
     * it never performs a separate migration write that could overwrite another process.
     */
    private fun currentRecord(context: Context): SnapshotRecord? =
        when (val read = BridgeStateStore.readStringResult(context, STATE_SNAPSHOT)) {
            is BridgeStateStore.ReadResult.Value -> SnapshotRecord(
                raw = read.value,
                snapshot = read.value.toSnapshotOrNull(context) ?: legacySnapshot(context)
            )
            BridgeStateStore.ReadResult.Missing -> SnapshotRecord(
                raw = null,
                snapshot = legacySnapshot(context)
            )
            BridgeStateStore.ReadResult.Failure -> null
        }

    private fun legacySnapshot(context: Context): Snapshot = Snapshot(
        connected = BridgeStateStore.getBooleanWithLegacy(
            context, STATE_CONNECTED, PREFS, KEY_CONNECTED, false
        ),
        lastHeartbeatMillis = BridgeStateStore.getLongWithLegacy(
            context, STATE_LAST_HEARTBEAT, PREFS, KEY_LAST_HEARTBEAT, 0L
        ),
        connectionGeneration = prefs(context).getLong(KEY_CONNECTION_GENERATION, 0L)
    )

    /** A state-store failure must never be presented as proof of a live listener binding. */
    private fun unavailableSnapshot(legacy: Snapshot): Snapshot = legacy.copy(
        connected = false,
        lastHeartbeatMillis = 0L
    )

    private fun recordAtomicUpdateExhausted(context: Context, operation: String) {
        BridgeEventStore.recordDetailedThrottled(
            context = context,
            category = "listener",
            throttleKey = "listener_health_atomic_update_exhausted_$operation",
            stage = "listener_health_state",
            outcome = "RACE_RETRY_EXHAUSTED",
            summary = "监听状态并发更新持续冲突，已拒绝覆盖更新后的连接状态",
            details = mapOf(
                "operation" to operation,
                "maxAttempts" to MAX_ATOMIC_UPDATE_ATTEMPTS
            ),
            minIntervalMillis = 5 * 60_000L
        )
    }

    private fun mirrorLegacyState(context: Context, snapshot: Snapshot) {
        prefs(context).edit {
            putBoolean(KEY_CONNECTED, snapshot.connected)
            putLong(KEY_LAST_HEARTBEAT, snapshot.lastHeartbeatMillis)
            putLong(KEY_CONNECTION_GENERATION, snapshot.connectionGeneration)
        }
        // Retain the previous state keys for compatibility with an older installed build.
        BridgeStateStore.putBoolean(context, STATE_CONNECTED, snapshot.connected)
        BridgeStateStore.putLong(context, STATE_LAST_HEARTBEAT, snapshot.lastHeartbeatMillis)
    }

    private fun Snapshot.toJson(): String = JSONObject()
        .put("connected", connected)
        .put("lastHeartbeatMillis", lastHeartbeatMillis)
        .put("connectionGeneration", connectionGeneration)
        .toString()

    private fun String.toSnapshotOrNull(context: Context): Snapshot? = runCatching {
        JSONObject(this).let { json ->
            Snapshot(
                connected = json.optBoolean("connected", false),
                lastHeartbeatMillis = json.optLong("lastHeartbeatMillis", 0L),
                connectionGeneration = json.optLong("connectionGeneration", 0L)
            )
        }
    }.getOrElse { error ->
        BridgeEventStore.recordSubsystemFailureThrottled(
            context = context,
            subsystem = "notification_listener_health",
            operation = "decode_snapshot",
            error = error,
            safeDetails = mapOf("payloadIncluded" to false)
        )
        null
    }

    private fun notifyHealthChanged(context: Context) {
        val appContext = context.applicationContext
        runCatching {
            appContext.sendBroadcast(
                Intent(ACTION_HEALTH_CHANGED).setPackage(appContext.packageName)
            )
        }.onFailure { error ->
            BridgeEventStore.recordDetailedThrottled(
                context = appContext,
                category = "listener",
                throttleKey = "health_changed_broadcast_${error.javaClass.name}",
                stage = "notify_health_changed",
                outcome = "FAILED",
                summary = "监听器健康状态广播失败",
                details = mapOf("errorClass" to error.javaClass.name),
                minIntervalMillis = 5 * 60_000L
            )
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private const val MAX_ATOMIC_UPDATE_ATTEMPTS = 4
}
