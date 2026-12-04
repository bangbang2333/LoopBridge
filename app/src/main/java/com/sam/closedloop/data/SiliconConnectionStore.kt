package com.sam.closedloop.data

import android.content.Context
import androidx.core.content.edit
import com.sam.closedloop.notification.SiliconNotificationCardContract

object SiliconConnectionStore {
    private const val PREFS = "silicon_connection"
    private const val KEY_LAST_DATA_RECEIVED = "last_data_received_millis"
    private const val KEY_IS_CONNECTED = "is_connected"
    private const val STATE_LAST_DATA_RECEIVED = "source.last_data_received"
    private const val STATE_LAST_NEW_DATA_OBSERVED = "source.last_new_data_observed"
    private const val STATE_IS_CONNECTED = "source.is_connected"
    private const val STATE_NOTIFICATION_STATE = "source.notification_state"
    private const val STATE_NOTIFICATION_DETAIL = "source.notification_detail"

    /** Five-minute CGM cadence plus two minutes of delivery tolerance. */
    const val FRESH_DATA_MILLIS = 7 * 60 * 1_000L
    const val STALE_DATA_MILLIS = 10 * 60 * 1_000L
    /** Notification grace period: allow one delayed CGM update before alerting. */
    const val NO_DATA_ALERT_MILLIS = 7 * 60 * 1_000L

    enum class ConnectionState {
        WAITING,
        CONNECTED,
        STALE,
        DISCONNECTED
    }

    enum class NotificationState {
        CLEAR,
        WAITING,
        DISCONNECTED,
        UNAVAILABLE
    }

    data class NotificationStateUpdate(
        val state: NotificationState,
        val committed: Boolean
    )

    private sealed interface LastDataRead {
        data class Value(val measuredAtMillis: Long) : LastDataRead
        data object Failure : LastDataRead
    }

    fun markDataReceived(
        context: Context,
        sourcePackage: String,
        measuredAtMillis: Long,
        observedAtMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val previousMeasuredAt = when (val read = readLastDataForUpdate(context, sourcePackage)) {
            is LastDataRead.Value -> read.measuredAtMillis
            LastDataRead.Failure -> return false
        }
        val latestMeasuredAt = maxOf(previousMeasuredAt, measuredAtMillis)
        val age = observedAtMillis - measuredAtMillis
        // Several verified CGM cards publish the next rounded minute slightly early. The parser
        // has already rejected readings beyond the allowed future skew, so this small negative
        // age is still a fresh, valid reading and must clear a transient source-status warning.
        val hasFreshData = age in -MAX_ACCEPTED_FUTURE_SKEW_MILLIS..FRESH_DATA_MILLIS
        val stateUpdates = linkedMapOf<String, String?>(
            sourceKey(STATE_LAST_DATA_RECEIVED, sourcePackage) to latestMeasuredAt.toString(),
            sourceKey(STATE_IS_CONNECTED, sourcePackage) to hasFreshData.toString()
        )
        // Only a genuinely newer measurement advances transport freshness. Re-processing an old
        // active notification must not make a stalled glucose source look current.
        if (measuredAtMillis > previousMeasuredAt) {
            stateUpdates[sourceKey(STATE_LAST_NEW_DATA_OBSERVED, sourcePackage)] =
                observedAtMillis.toString()
        }
        if (age in -MAX_ACCEPTED_FUTURE_SKEW_MILLIS..STALE_DATA_MILLIS) {
            stateUpdates[sourceKey(STATE_NOTIFICATION_STATE, sourcePackage)] = null
            stateUpdates[sourceKey(STATE_NOTIFICATION_DETAIL, sourcePackage)] = null
        }
        if (!BridgeStateStore.putAll(context, stateUpdates)) return false
        // Legacy preferences are a best-effort downgrade mirror, never the authority for whether
        // the bridge may publish recovered source health.
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
                putLong(sourceKey(KEY_LAST_DATA_RECEIVED, sourcePackage), latestMeasuredAt)
                putBoolean(sourceKey(KEY_IS_CONNECTED, sourcePackage), hasFreshData)
                if (sourcePackage == GlucoseSourceStore.SILICON_Q_PACKAGE) {
                    putLong(KEY_LAST_DATA_RECEIVED, latestMeasuredAt)
                    putBoolean(KEY_IS_CONNECTED, hasFreshData)
                }
            }
        }
        return true
    }

    fun markNotificationUnavailable(
        context: Context,
        sourcePackage: String,
        raw: String?,
        detail: SiliconNotificationCardContract.SourceStatus? = null
    ): NotificationStateUpdate {
        val state = when (detail) {
            SiliconNotificationCardContract.SourceStatus.WAITING_SENSOR,
            SiliconNotificationCardContract.SourceStatus.INITIALIZING,
            SiliconNotificationCardContract.SourceStatus.SYNCING -> NotificationState.WAITING
            SiliconNotificationCardContract.SourceStatus.DISCONNECTED -> NotificationState.DISCONNECTED
            null -> notificationStateForRaw(raw)
            else -> NotificationState.UNAVAILABLE
        }
        val committed = BridgeStateStore.putAll(
            context,
            mapOf(
                sourceKey(STATE_NOTIFICATION_STATE, sourcePackage) to state.name,
                sourceKey(STATE_NOTIFICATION_DETAIL, sourcePackage) to detail?.name,
                sourceKey(STATE_IS_CONNECTED, sourcePackage) to false.toString()
            )
        )
        return NotificationStateUpdate(state, committed)
    }

    internal fun notificationStateForRaw(raw: String?): NotificationState {
        val normalized = raw.orEmpty().replace(" ", "")
        return when {
            (normalized.contains("蓝牙", ignoreCase = true) &&
                normalized.contains("断开", ignoreCase = true)) ||
                normalized.contains("连接断开", ignoreCase = true) ||
                normalized.contains("连接异常", ignoreCase = true) ||
                normalized.contains("未连接", ignoreCase = true) -> NotificationState.DISCONNECTED

            normalized.contains("同步中", ignoreCase = true) ||
                normalized.contains("初始化中", ignoreCase = true) ||
                normalized.contains("请稍候", ignoreCase = true) ||
                normalized.contains("正在准备", ignoreCase = true) -> NotificationState.WAITING

            else -> NotificationState.UNAVAILABLE
        }
    }

    fun notificationState(
        context: Context,
        sourcePackage: String = GlucoseSourceStore.selectedPackage(context)
    ): NotificationState =
        sourceStateString(context, STATE_NOTIFICATION_STATE, sourcePackage)
            ?.let { raw ->
                runCatching { NotificationState.valueOf(raw) }.getOrElse { error ->
                    BridgeEventStore.recordSubsystemFailureThrottled(
                        context = context,
                        subsystem = "source_connection_state",
                        operation = "decode_notification_state",
                        error = error,
                        safeDetails = mapOf(
                            "sourcePackage" to sourcePackage,
                            "rawStateIncluded" to false
                        )
                    )
                    null
                }
            }
            ?: NotificationState.CLEAR

    fun isConnected(context: Context): Boolean = connectionState(context) == ConnectionState.CONNECTED

    fun notificationDetail(
        context: Context,
        sourcePackage: String = GlucoseSourceStore.selectedPackage(context)
    ): SiliconNotificationCardContract.SourceStatus? =
        sourceStateString(context, STATE_NOTIFICATION_DETAIL, sourcePackage)?.let { name ->
            runCatching { SiliconNotificationCardContract.SourceStatus.valueOf(name) }.getOrNull()
        }

    fun connectionState(
        context: Context,
        sourcePackage: String = GlucoseSourceStore.selectedPackage(context)
    ): ConnectionState {
        val lastData = getLastDataTime(context, sourcePackage)
        val age = lastData.takeIf { it > 0L }?.let {
            System.currentTimeMillis() - it
        }
        return evaluateConnectionState(age, notificationState(context, sourcePackage))
    }

    internal fun evaluateConnectionState(
        lastDataAgeMillis: Long?,
        sourceNotificationState: NotificationState
    ): ConnectionState {
        // A recent, validated glucose is stronger evidence than a short-lived CGM status card.
        // Surface the explicit source problem only if the next expected reading does not arrive.
        if (lastDataAgeMillis != null && lastDataAgeMillis in 0L..FRESH_DATA_MILLIS) {
            return ConnectionState.CONNECTED
        }
        when (sourceNotificationState) {
            NotificationState.DISCONNECTED,
            NotificationState.UNAVAILABLE -> return ConnectionState.DISCONNECTED
            NotificationState.WAITING -> return if (lastDataAgeMillis == null) {
                ConnectionState.WAITING
            } else {
                ConnectionState.STALE
            }
            NotificationState.CLEAR -> Unit
        }
        if (lastDataAgeMillis == null) return ConnectionState.WAITING
        return when {
            lastDataAgeMillis < 0L -> ConnectionState.STALE
            lastDataAgeMillis <= STALE_DATA_MILLIS -> ConnectionState.STALE
            else -> ConnectionState.DISCONNECTED
        }
    }

    fun statusLabel(state: ConnectionState): String = when (state) {
        ConnectionState.WAITING -> "等待数据"
        ConnectionState.CONNECTED -> "已连接"
        ConnectionState.STALE -> "数据未更新"
        ConnectionState.DISCONNECTED -> "连接异常，请检查血糖仪通知"
    }

    fun getLastDataTime(
        context: Context,
        sourcePackage: String = GlucoseSourceStore.selectedPackage(context)
    ): Long {
        val key = sourceKey(STATE_LAST_DATA_RECEIVED, sourcePackage)
        BridgeStateStore.getLong(context, key)?.let { return it }
        if (sourcePackage != GlucoseSourceStore.SILICON_Q_PACKAGE) return 0L
        return BridgeStateStore.getLongWithLegacy(
            context, STATE_LAST_DATA_RECEIVED, PREFS, KEY_LAST_DATA_RECEIVED, 0L
        ).also { BridgeStateStore.putLong(context, key, it) }
    }

    /** Wall-clock time when a genuinely newer source measurement was first observed. */
    fun getLastNewDataObservedTime(
        context: Context,
        sourcePackage: String = GlucoseSourceStore.selectedPackage(context)
    ): Long {
        val key = sourceKey(STATE_LAST_NEW_DATA_OBSERVED, sourcePackage)
        BridgeStateStore.getLong(context, key)?.let { return it }
        // Existing installs do not have an observation timestamp until the next new reading.
        // Falling back to the measurement timestamp is conservative and cannot hide a stale feed.
        return getLastDataTime(context, sourcePackage)
    }

    private fun sourceStateString(context: Context, baseKey: String, sourcePackage: String): String? {
        val key = sourceKey(baseKey, sourcePackage)
        BridgeStateStore.getString(context, key)?.let { return it }
        if (sourcePackage != GlucoseSourceStore.SILICON_Q_PACKAGE) return null
        return BridgeStateStore.getString(context, baseKey)?.also {
            BridgeStateStore.putString(context, key, it)
        }
    }

    private fun sourceKey(baseKey: String, sourcePackage: String): String =
        "$baseKey.${sourcePackage.replace('.', '_')}"

    /** A failed authoritative read must not be treated as an empty first-reading state. */
    private fun readLastDataForUpdate(context: Context, sourcePackage: String): LastDataRead {
        fun decode(raw: String): LastDataRead = raw.toLongOrNull()
            ?.let(LastDataRead::Value)
            ?: LastDataRead.Failure

        when (val sourceRead = BridgeStateStore.readStringResult(
            context,
            sourceKey(STATE_LAST_DATA_RECEIVED, sourcePackage)
        )) {
            is BridgeStateStore.ReadResult.Value -> return decode(sourceRead.value)
            BridgeStateStore.ReadResult.Failure -> return LastDataRead.Failure
            BridgeStateStore.ReadResult.Missing -> Unit
        }
        if (sourcePackage != GlucoseSourceStore.SILICON_Q_PACKAGE) {
            return LastDataRead.Value(0L)
        }
        when (val legacyState = BridgeStateStore.readStringResult(
            context,
            STATE_LAST_DATA_RECEIVED
        )) {
            is BridgeStateStore.ReadResult.Value -> return decode(legacyState.value)
            BridgeStateStore.ReadResult.Failure -> return LastDataRead.Failure
            BridgeStateStore.ReadResult.Missing -> Unit
        }
        return runCatching {
            LastDataRead.Value(
                context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getLong(KEY_LAST_DATA_RECEIVED, 0L)
            )
        }.getOrDefault(LastDataRead.Failure)
    }

    private const val MAX_ACCEPTED_FUTURE_SKEW_MILLIS = 5 * 60_000L
}
