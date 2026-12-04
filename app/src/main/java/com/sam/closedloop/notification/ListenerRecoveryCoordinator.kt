package com.sam.closedloop.notification

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.sam.closedloop.data.BridgeEventStore
import com.sam.closedloop.data.BridgeStateStore
import com.sam.closedloop.data.NotificationListenerHealthStore
import com.sam.closedloop.data.PrivacyConsentStore
import java.util.UUID

internal data class ListenerRecoveryScheduleResult(
    val stateCommitted: Boolean,
    val alarmSubmitted: Boolean
) {
    val durable: Boolean get() = stateCommitted && alarmSubmitted
}

internal object ListenerRecoveryDurabilityPolicy {
    fun mayRequestUnbind(
        attemptStateCommitted: Boolean,
        nextStepSchedule: ListenerRecoveryScheduleResult
    ): Boolean = attemptStateCommitted && nextStepSchedule.durable

    fun mayRequestRebind(
        verificationSchedule: ListenerRecoveryScheduleResult
    ): Boolean = verificationSchedule.stateCommitted
}

/**
 * Android-owned listener recovery whose next step survives the :bridge process being killed.
 *
 * Android documents that requestUnbind() may kill the listener service. The listener therefore
 * never owns the delayed requestRebind()/verification callbacks: this coordinator runs in the
 * default process and persists every step before handing it to AlarmManager.
 */
object ListenerRecoveryCoordinator {
    private const val ACTION_START =
        "com.sam.closedloop.action.LISTENER_RECOVERY_START"
    private const val ACTION_CONFIRM =
        "com.sam.closedloop.action.LISTENER_RECOVERY_CONFIRM"
    private const val ACTION_REBIND =
        "com.sam.closedloop.action.LISTENER_RECOVERY_REBIND"
    private const val ACTION_VERIFY =
        "com.sam.closedloop.action.LISTENER_RECOVERY_VERIFY"
    private const val ACTION_RETRY =
        "com.sam.closedloop.action.LISTENER_RECOVERY_RETRY"

    private const val EXTRA_REASON = "reason"
    private const val EXTRA_FORCE = "force"
    private const val EXTRA_INCIDENT_ID = "incident_id"
    private const val EXTRA_EXPECTED_PHASE = "expected_phase"
    private const val EXTRA_STEP_TOKEN = "step_token"
    private const val STATE_KEY = "listener.recovery_coordinator"
    private const val CONFIRM_DELAY_MILLIS = 30_000L
    private const val UNBIND_SETTLE_MILLIS = 1_500L
    private const val OEM_COMPONENT_SETTLE_MILLIS = 2_000L
    private const val VERIFY_DELAY_MILLIS = 15_000L
    private const val OVERDUE_GRACE_MILLIS = 30_000L
    private const val WAKE_LOCK_TIMEOUT_MILLIS = 25_000L
    private const val FAST_PATH_MAX_DELAY_MILLIS = 30_000L
    private val fastPathHandler by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        Handler(Looper.getMainLooper())
    }
    private val fastPathCallbacks = mutableMapOf<String, Runnable>()

    internal enum class Phase {
        IDLE,
        CONFIRMING,
        WAITING_REBIND,
        VERIFYING,
        RETRY_WAIT
    }

    internal data class State(
        val incidentId: String = "",
        val phase: Phase = Phase.IDLE,
        val reason: String = "",
        val attempt: Int = 0,
        val startedAt: Long = 0L,
        val baselineHeartbeatAt: Long = 0L,
        val baselineConnectionGeneration: Long = 0L,
        val nextAction: String = "",
        val nextAtElapsed: Long = 0L,
        val stepToken: Long = 0L,
        val lastVerifiedAt: Long = 0L
    ) {
        val active: Boolean get() = phase != Phase.IDLE

        fun toJson(): String = JsonObject().apply {
            addProperty("incidentId", incidentId)
            addProperty("phase", phase.name)
            addProperty("reason", reason)
            addProperty("attempt", attempt)
            addProperty("startedAt", startedAt)
            addProperty("baselineHeartbeatAt", baselineHeartbeatAt)
            addProperty("baselineConnectionGeneration", baselineConnectionGeneration)
            addProperty("nextAction", nextAction)
            addProperty("nextAtElapsed", nextAtElapsed)
            addProperty("stepToken", stepToken)
            addProperty("lastVerifiedAt", lastVerifiedAt)
        }.toString()

        companion object {
            fun fromJson(raw: String?): State = runCatching {
                val json = JsonParser.parseString(
                    raw ?: return@runCatching State()
                ).asJsonObject
                State(
                    incidentId = json.stringOrDefault("incidentId"),
                    phase = runCatching {
                        Phase.valueOf(json.stringOrDefault("phase", Phase.IDLE.name))
                    }.getOrDefault(Phase.IDLE),
                    reason = json.stringOrDefault("reason"),
                    attempt = json.intOrDefault("attempt"),
                    startedAt = json.longOrDefault("startedAt"),
                    baselineHeartbeatAt = json.longOrDefault("baselineHeartbeatAt"),
                    baselineConnectionGeneration = json.longOrDefault(
                        "baselineConnectionGeneration"
                    ),
                    nextAction = json.stringOrDefault("nextAction"),
                    nextAtElapsed = json.longOrDefault("nextAtElapsed"),
                    stepToken = json.longOrDefault("stepToken"),
                    lastVerifiedAt = json.longOrDefault("lastVerifiedAt")
                )
            }.getOrDefault(State())

            private fun JsonObject.stringOrDefault(
                key: String,
                default: String = ""
            ): String = get(key)?.takeUnless { it.isJsonNull }?.asString ?: default

            private fun JsonObject.intOrDefault(key: String): Int =
                get(key)?.takeUnless { it.isJsonNull }?.asInt ?: 0

            private fun JsonObject.longOrDefault(key: String): Long =
                get(key)?.takeUnless { it.isJsonNull }?.asLong ?: 0L
        }
    }

    /**
     * Returns true when the durable default-process coordinator accepted the request.
     *
     * The app's minimum Android version is API 24, where requestUnbind()/requestRebind() became
     * available. On API 24-33 only the live :bridge instance performs requestUnbind(); every
     * delayed rebind/verification step remains owned by this default process.
     */
    fun request(context: Context, reason: String, force: Boolean = false): Boolean {
        val appContext = context.applicationContext
        if (!PrivacyConsentStore.isAccepted(appContext) ||
            !isNotificationListenerEnabled(appContext)
        ) {
            return true
        }
        return runCatching {
            appContext.sendBroadcast(
                Intent(appContext, ListenerRecoveryReceiver::class.java)
                    .setAction(ACTION_START)
                    .putExtra(EXTRA_REASON, reason)
                    .putExtra(EXTRA_FORCE, force)
            )
            true
        }.getOrElse { error ->
            record(
                appContext,
                outcome = "FAILED",
                summary = "监听恢复请求发送失败：${error.javaClass.simpleName}",
                details = mapOf("reason" to reason, "message" to error.message)
            )
            false
        }
    }

    fun isActive(context: Context): Boolean = read(context.applicationContext).active

    internal fun acceptsControlledUnbind(context: Context, trigger: String?): Boolean {
        val current = read(context.applicationContext)
        return ListenerRecoveryPolicy.acceptsControlledUnbind(
            trigger = trigger,
            currentIncidentId = current.incidentId,
            currentPhase = current.phase.name,
            currentAttempt = current.attempt
        )
    }

    internal fun nextAttempt(state: State): State = state.copy(
        phase = Phase.WAITING_REBIND,
        attempt = state.attempt + 1
    )

    internal fun handle(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        if (intent.action != ACTION_START) {
            if (!acceptsScheduledStep(appContext, intent)) return
            intent.action?.let { action ->
                cancelFastPath(action)
                cancelStepAlarm(appContext, action)
            }
        }
        BridgeCpuWakeLock.withLock(
            appContext,
            trigger = "listener_recovery_${intent.action?.substringAfterLast('.')}",
            timeoutMillis = WAKE_LOCK_TIMEOUT_MILLIS
        ) {
            when (intent.action) {
                ACTION_START -> handleStart(
                    appContext,
                    intent.getStringExtra(EXTRA_REASON) ?: "unknown",
                    intent.getBooleanExtra(EXTRA_FORCE, false)
                )
                ACTION_CONFIRM -> handleConfirmation(appContext)
                ACTION_REBIND -> handleRebind(appContext)
                ACTION_VERIFY -> handleVerification(appContext)
                ACTION_RETRY -> handleRetry(appContext)
            }
        }
    }

    private fun handleStart(context: Context, reason: String, force: Boolean) {
        if (!PrivacyConsentStore.isAccepted(context) ||
            !isNotificationListenerEnabled(context)
        ) {
            clear(context)
            return
        }

        val now = System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtime()
        val current = read(context)
        val incidentAgeMillis = now - current.startedAt
        if (ListenerRecoveryPolicy.shouldKeepActiveIncident(
                active = current.active,
                incidentAgeMillis = incidentAgeMillis
            )
        ) {
            val missingSchedule = current.nextAtElapsed <= 0L || current.nextAction.isBlank()
            val overdueSchedule = current.nextAtElapsed > 0L &&
                elapsed - current.nextAtElapsed > OVERDUE_GRACE_MILLIS
            if (missingSchedule || overdueSchedule) {
                val resumedSchedule = schedule(
                    context,
                    current.nextAction.ifBlank { actionForPhase(current.phase) },
                    delayMillis = 250L,
                    state = current,
                    reason = "resume_overdue"
                )
                if (resumedSchedule.durable) {
                    record(
                        context,
                        outcome = "RESUMED",
                        summary = "监听恢复步骤已超时，重新交给系统调度",
                        state = current,
                        details = mapOf(
                            "missingSchedule" to missingSchedule,
                            "overdueMillis" to if (current.nextAtElapsed > 0L) {
                                elapsed - current.nextAtElapsed
                            } else {
                                null
                            },
                            "requestedReason" to reason,
                            "requestedForce" to force
                        )
                    )
                }
            }
            return
        }

        val health = NotificationListenerHealthStore.snapshot(context)
        val listenerDisconnected = !health.connected
        val directDisconnect = listenerDisconnected && reason.contains("listener_disconnected")
        val recoverImmediately = ListenerRecoveryPolicy.shouldRecoverImmediately(
            listenerConnected = health.connected,
            force = force
        )
        val heartbeatAgeMillis = health.lastHeartbeatMillis.takeIf { it > 0L }?.let {
            (now - it).coerceAtLeast(0L)
        }
        if (!force && health.isFresh(now, ListenerRecoveryPolicy.FRESHNESS_THRESHOLD_MILLIS)) {
            val details = mapOf(
                "requestedReason" to reason,
                "listenerConnected" to health.connected,
                "heartbeatAt" to health.lastHeartbeatMillis,
                "heartbeatAgeMillis" to heartbeatAgeMillis,
                "freshnessThresholdMillis" to
                    ListenerRecoveryPolicy.FRESHNESS_THRESHOLD_MILLIS,
                "connectionGeneration" to health.connectionGeneration
            )
            if (current.active) {
                complete(
                    context,
                    current,
                    "SUPPRESSED",
                    "监听心跳仍正常，取消重复恢复请求",
                    details
                )
            } else {
                record(
                    context,
                    outcome = "SUPPRESSED",
                    summary = "监听心跳仍正常，取消重复恢复请求",
                    state = current,
                    details = details
                )
            }
            return
        }
        val verifiedAgeMillis = now - current.lastVerifiedAt
        if (ListenerRecoveryPolicy.shouldSuppressRecentlyVerifiedRecovery(
                verifiedAgeMillis = verifiedAgeMillis,
                listenerDisconnected = listenerDisconnected,
                reason = reason
            )
        ) {
            val details = mapOf(
                "requestedReason" to reason,
                "listenerConnected" to health.connected,
                "heartbeatAt" to health.lastHeartbeatMillis,
                "heartbeatAgeMillis" to heartbeatAgeMillis,
                "freshnessThresholdMillis" to
                    ListenerRecoveryPolicy.FRESHNESS_THRESHOLD_MILLIS,
                "connectionGeneration" to health.connectionGeneration,
                "verifiedAgeMillis" to verifiedAgeMillis,
                "verifiedCooldownMillis" to
                    ListenerRecoveryPolicy.VERIFIED_RECOVERY_COOLDOWN_MILLIS
            )
            if (current.active) {
                complete(
                    context,
                    current,
                    "SUPPRESSED_RECENTLY_VERIFIED",
                    "监听刚完成新连接验证，取消重复恢复请求",
                    details
                )
            } else {
                record(
                    context,
                    outcome = "SUPPRESSED_RECENTLY_VERIFIED",
                    summary = "监听刚完成新连接验证，取消重复恢复请求",
                    state = current,
                    details = details
                )
            }
            return
        }

        val incident = State(
            incidentId = UUID.randomUUID().toString(),
            phase = if (recoverImmediately) Phase.WAITING_REBIND else Phase.CONFIRMING,
            reason = reason,
            attempt = 1,
            startedAt = now,
            baselineHeartbeatAt = health.lastHeartbeatMillis,
            baselineConnectionGeneration = health.connectionGeneration,
            lastVerifiedAt = current.lastVerifiedAt
        )
        // Persist before touching the listener process. requestUnbind() may synchronously
        // disconnect (or terminate) :bridge, whose callback must see that recovery is active.
        val incidentStateCommitted = write(context, incident)
        if (!incidentStateCommitted) {
            recordStateCommitFailure(context, "start_incident", incident)
            return
        }
        // The replacement incident now owns callback identity. Only after that durable handoff
        // may old alarms be cancelled; otherwise a failed write could strand the old incident.
        if (force || current.active) cancelStepAlarms(context)
        record(
            context,
            outcome = "STARTED",
            summary = if (recoverImmediately) {
                "通知监听异常，开始跨进程系统级恢复"
            } else {
                "通知监听心跳异常，等待复核后恢复"
            },
            state = incident,
            details = mapOf(
                "forced" to force,
                "directDisconnect" to directDisconnect,
                "listenerDisconnected" to listenerDisconnected,
                "listenerConnected" to health.connected,
                "connectionGeneration" to health.connectionGeneration
            )
        )
        if (recoverImmediately) {
            beginAttempt(context, incident)
        } else {
            val confirmationSchedule = schedule(
                context,
                ACTION_CONFIRM,
                CONFIRM_DELAY_MILLIS,
                incident,
                "confirm_stale"
            )
            if (!confirmationSchedule.durable) return
        }
    }

    private fun handleConfirmation(context: Context) {
        val state = read(context)
        if (state.phase != Phase.CONFIRMING) return
        val health = NotificationListenerHealthStore.snapshot(context)
        val now = System.currentTimeMillis()
        val heartbeatAgeMillis = health.lastHeartbeatMillis.takeIf { it > 0L }?.let {
            (now - it).coerceAtLeast(0L)
        }
        if (health.isFresh(
                now,
                ListenerRecoveryPolicy.FRESHNESS_THRESHOLD_MILLIS
            )
        ) {
            complete(
                context,
                state,
                "SUPPRESSED",
                "复核时监听心跳已恢复，取消系统级重连",
                mapOf(
                    "listenerConnected" to health.connected,
                    "heartbeatAt" to health.lastHeartbeatMillis,
                    "heartbeatAgeMillis" to heartbeatAgeMillis,
                    "freshnessThresholdMillis" to
                        ListenerRecoveryPolicy.FRESHNESS_THRESHOLD_MILLIS,
                    "connectionGeneration" to health.connectionGeneration
                )
            )
            return
        }
        beginAttempt(context, state.copy(phase = Phase.WAITING_REBIND))
    }

    @SuppressLint("NewApi") // Static requestUnbind(ComponentName) is guarded by API 34.
    private fun beginAttempt(context: Context, state: State) {
        val health = NotificationListenerHealthStore.snapshot(context)
        val heartbeatAge = health.lastHeartbeatMillis.takeIf { it > 0L }?.let {
            (System.currentTimeMillis() - it).coerceAtLeast(0L)
        }
        if (ListenerRecoveryPolicy.isVerifiedRecovery(
                connected = health.connected,
                baselineConnectionGeneration = state.baselineConnectionGeneration,
                currentConnectionGeneration = health.connectionGeneration,
                baselineHeartbeatAt = state.baselineHeartbeatAt,
                currentHeartbeatAt = health.lastHeartbeatMillis,
                heartbeatAgeMillis = heartbeatAge
            )
        ) {
            AssistantNotificationManager.clearListenerProblem(context)
            complete(
                context,
                state,
                "VERIFIED",
                "执行下一次恢复前检测到通知监听已恢复，取消再次重连",
                mapOf(
                    "newHeartbeatAt" to health.lastHeartbeatMillis,
                    "newConnectionGeneration" to health.connectionGeneration,
                    "recoveryDurationMillis" to
                        (System.currentTimeMillis() - state.startedAt).coerceAtLeast(0L),
                    "verifiedBeforeAttempt" to true
                )
            )
            return
        }
        val baseline = maxOf(state.baselineHeartbeatAt, health.lastHeartbeatMillis)
        val baselineGeneration = maxOf(
            state.baselineConnectionGeneration,
            health.connectionGeneration
        )
        val component = listenerComponent(context)
        val updated = state.copy(
            phase = Phase.WAITING_REBIND,
            baselineHeartbeatAt = baseline,
            baselineConnectionGeneration = baselineGeneration,
            nextAction = "",
            nextAtElapsed = 0L
        )
        // Store the attempt before requestUnbind(), otherwise the disconnect callback can race
        // ahead and enqueue a second recovery incident from the listener process.
        val attemptStateCommitted = write(context, updated)
        if (!attemptStateCommitted) {
            recordStateCommitFailure(context, "begin_attempt", updated)
            return
        }
        val shouldRefreshOemComponent =
            ListenerRecoveryPolicy.shouldRefreshOemComponent(
                listenerConnected = health.connected,
                attempt = state.attempt,
                reason = state.reason
            ) &&
                ColorOsBackgroundSupport.isListenerRecoveryAffectedDevice(context)
        val settleDelay = when {
            shouldRefreshOemComponent -> OEM_COMPONENT_SETTLE_MILLIS
            health.connected -> UNBIND_SETTLE_MILLIS
            else -> 250L
        }

        // Persist and arm rebind before asking :bridge to unbind. On API 24-33 the instance
        // requestUnbind() may terminate that whole process immediately.
        val nextStepSchedule = schedule(
            context,
            ACTION_REBIND,
            settleDelay,
            updated,
            "request_rebind"
        )
        if (!ListenerRecoveryDurabilityPolicy.mayRequestUnbind(
                attemptStateCommitted = attemptStateCommitted,
                nextStepSchedule = nextStepSchedule
            )
        ) {
            // The listener is intentionally left bound. A lifecycle/health signal will observe
            // the still-active incident and retry persisting its missing next step.
            return
        }
        // Component toggling can itself break the live listener binding. It is deliberately
        // deferred until the rebind deadline and callback identity are durable.
        val oemComponentRefreshed = shouldRefreshOemComponent &&
            ColorOsBackgroundSupport.refreshListenerComponent(context, component)
        val unbindRequested = health.connected && runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                NotificationListenerService.requestUnbind(component)
            } else {
                context.sendBroadcast(
                    Intent(context, ListenerRecoveryBridgeReceiver::class.java)
                        .setAction(RemoteRecoveryEventCore.ACTION_REQUEST_UNBIND)
                        .putExtra(
                            RemoteRecoveryEventCore.EXTRA_TRIGGER,
                            "${updated.incidentId}#${updated.attempt}"
                        )
                )
            }
            true
        }.getOrElse { error ->
            record(
                context,
                outcome = "FAILED",
                summary = "监听解绑请求失败：${error.javaClass.simpleName}",
                state = read(context),
                details = mapOf("message" to error.message)
            )
            false
        }
        if (unbindRequested) {
            NotificationListenerHealthStore.markDisconnected(
                context,
                expectedConnectionGeneration = health.connectionGeneration
            )
        }
        record(
            context,
            outcome = if (unbindRequested) "UNBIND_REQUESTED" else "REBIND_PENDING",
            summary = if (unbindRequested) {
                "已由独立进程请求释放旧监听绑定"
            } else {
                "监听已断开，将直接请求系统重新绑定"
            },
            state = read(context),
            details = mapOf(
                "listenerConnectedBeforeUnbind" to health.connected,
                "connectionGenerationBeforeUnbind" to health.connectionGeneration,
                "oemComponentRefreshed" to oemComponentRefreshed,
                "unbindOwner" to if (Build.VERSION.SDK_INT >=
                    Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                ) {
                    "default_process_static"
                } else {
                    "bridge_instance"
                }
            )
        )
    }

    private fun handleRebind(context: Context) {
        val state = read(context)
        if (state.phase != Phase.WAITING_REBIND) return
        val verifying = state.copy(phase = Phase.VERIFYING)
        // requestRebind mutates Android's listener binding. Persist and arm its verification
        // first so a process death or storage failure cannot leave an untracked mutation.
        val verificationSchedule = schedule(
            context,
            ACTION_VERIFY,
            VERIFY_DELAY_MILLIS,
            verifying,
            "verify_rebind"
        )
        if (!ListenerRecoveryDurabilityPolicy.mayRequestRebind(verificationSchedule)) return
        if (!verificationSchedule.alarmSubmitted) {
            // The listener may already be unbound. Restoring it is safer than waiting for the
            // periodic recovery alarm merely because this verification wake could not be armed.
            record(
                context,
                outcome = "VERIFY_WAKE_FALLBACK_REQUIRED",
                summary = "验证唤醒未能提交，仍继续请求恢复通知监听",
                state = read(context),
                details = mapOf(
                    "durableWakeSubmitted" to false,
                    "verifyFallbackRequired" to true,
                    "restorativeRebindAllowed" to true
                )
            )
        }
        val requested = runCatching {
            NotificationListenerService.requestRebind(listenerComponent(context))
            true
        }.getOrElse { error ->
            record(
                context,
                outcome = "FAILED",
                summary = "通知监听重绑请求失败：${error.javaClass.simpleName}",
                state = state,
                details = mapOf("message" to error.message)
            )
            false
        }
        if (!requested) {
            scheduleRetry(context, read(context))
            return
        }
        record(
            context,
            outcome = "REBIND_REQUESTED",
            summary = "独立恢复进程已请求系统重新绑定通知监听",
            state = verifying,
            details = mapOf(
                "durableWakeSubmitted" to verificationSchedule.alarmSubmitted,
                "verifyFallbackRequired" to !verificationSchedule.alarmSubmitted
            )
        )
    }

    private fun handleVerification(context: Context) {
        val state = read(context)
        if (state.phase != Phase.VERIFYING) return
        val health = NotificationListenerHealthStore.snapshot(context)
        val heartbeatAge = health.lastHeartbeatMillis.takeIf { it > 0L }?.let {
            (System.currentTimeMillis() - it).coerceAtLeast(0L)
        }
        val recovered = ListenerRecoveryPolicy.isVerifiedRecovery(
            connected = health.connected,
            baselineConnectionGeneration = state.baselineConnectionGeneration,
            currentConnectionGeneration = health.connectionGeneration,
            baselineHeartbeatAt = state.baselineHeartbeatAt,
            currentHeartbeatAt = health.lastHeartbeatMillis,
            heartbeatAgeMillis = heartbeatAge
        )
        if (recovered) {
            AssistantNotificationManager.clearListenerProblem(context)
            complete(
                context,
                state,
                "VERIFIED",
                "通知监听已重新连接并恢复新心跳",
                mapOf(
                    "newHeartbeatAt" to health.lastHeartbeatMillis,
                    "newConnectionGeneration" to health.connectionGeneration,
                    "recoveryDurationMillis" to
                        (System.currentTimeMillis() - state.startedAt).coerceAtLeast(0L)
                )
            )
            return
        }
        scheduleRetry(
            context,
            state,
            mapOf(
                "listenerConnected" to health.connected,
                "baselineConnectionGeneration" to state.baselineConnectionGeneration,
                "currentConnectionGeneration" to health.connectionGeneration,
                "currentHeartbeatAt" to health.lastHeartbeatMillis,
                "heartbeatAgeMillis" to heartbeatAge
            )
        )
    }

    private fun scheduleRetry(
        context: Context,
        state: State,
        extra: Map<String, Any?> = emptyMap()
    ) {
        val delay = ListenerRecoveryPolicy.retryDelayMillis(state.attempt)
        val waiting = state.copy(phase = Phase.RETRY_WAIT)
        val retrySchedule = schedule(context, ACTION_RETRY, delay, waiting, "retry")
        if (!retrySchedule.durable) return
        if (state.attempt >= 2) AssistantNotificationManager.notifyListenerProblem(context)
        record(
            context,
            outcome = "RETRYING",
            summary = "监听尚未恢复，将继续执行系统级重连",
            state = waiting,
            details = extra + mapOf("retryDelayMillis" to delay)
        )
    }

    private fun handleRetry(context: Context) {
        val state = read(context)
        if (state.phase != Phase.RETRY_WAIT) return
        if (!isNotificationListenerEnabled(context)) {
            clear(context)
            return
        }
        beginAttempt(context, nextAttempt(state))
    }

    private fun complete(
        context: Context,
        state: State,
        outcome: String,
        summary: String,
        details: Map<String, Any?> = emptyMap()
    ) {
        val now = System.currentTimeMillis()
        val completedState = State(
            phase = Phase.IDLE,
            lastVerifiedAt = if (outcome == "VERIFIED") now else state.lastVerifiedAt
        )
        if (!write(context, completedState)) {
            recordStateCommitFailure(context, "complete_${outcome.lowercase()}", completedState)
            return
        }
        // Persist IDLE before cancelling. A callback racing after this point is rejected by its
        // incident/phase/token identity even if alarm cancellation itself fails.
        cancelStepAlarms(context)
        record(context, outcome, summary, state, details)
    }

    private fun clear(context: Context) {
        val clearedState = State(lastVerifiedAt = read(context).lastVerifiedAt)
        if (!write(context, clearedState)) {
            recordStateCommitFailure(context, "clear", clearedState)
            return
        }
        cancelStepAlarms(context)
    }

    private fun schedule(
        context: Context,
        action: String,
        delayMillis: Long,
        state: State,
        reason: String
    ): ListenerRecoveryScheduleResult {
        val appContext = context.applicationContext
        val triggerAt = SystemClock.elapsedRealtime() + delayMillis
        val alarmManager = appContext.getSystemService(AlarmManager::class.java)
        val exact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { alarmManager.canScheduleExactAlarms() }.getOrDefault(false)
        } else {
            true
        }
        val nextStepToken = if (state.stepToken == Long.MAX_VALUE) 1L else state.stepToken + 1L
        val scheduledState = state.copy(
            nextAction = action,
            nextAtElapsed = triggerAt,
            stepToken = nextStepToken
        )
        // Persist before even creating the FLAG_UPDATE_CURRENT PendingIntent. Creating it can
        // replace extras on an existing alarm; doing that first would make the old durable state
        // reject its only callback if this write failed.
        val stateCommitted = write(appContext, scheduledState)
        if (!stateCommitted) {
            recordStateCommitFailure(
                appContext,
                "schedule_${action.substringAfterLast('.').lowercase()}",
                scheduledState
            )
            return ListenerRecoveryScheduleResult(
                stateCommitted = false,
                alarmSubmitted = false
            )
        }
        val pendingIntent = pendingIntent(appContext, action, scheduledState)
        scheduleFastPath(appContext, action, delayMillis, scheduledState)
        val alarmSubmitted = runCatching {
            if (exact) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    pendingIntent
                )
            } else {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    pendingIntent
                )
            }
            true
        }.getOrElse { error ->
            // Keep the persisted deadline and in-process fast path as recovery evidence, but they
            // are not a durable system wake. The caller must not unbind the live listener until
            // AlarmManager has accepted the next step.
            record(
                appContext,
                outcome = "FAILED",
                summary = "监听恢复步骤调度失败：${error.javaClass.simpleName}",
                state = scheduledState,
                details = mapOf(
                    "step" to action.substringAfterLast('.'),
                    "reason" to reason,
                    "message" to error.message,
                    "durableWakeSubmitted" to false,
                    "destructiveListenerMutationAllowed" to false
                )
            )
            false
        }
        return ListenerRecoveryScheduleResult(
            stateCommitted = stateCommitted,
            alarmSubmitted = alarmSubmitted
        )
    }

    private fun cancelStepAlarms(context: Context) {
        synchronized(fastPathCallbacks) {
            fastPathCallbacks.values.forEach(fastPathHandler::removeCallbacks)
            fastPathCallbacks.clear()
        }
        runCatching {
            context.applicationContext.getSystemService(AlarmManager::class.java).apply {
                listOf(ACTION_CONFIRM, ACTION_REBIND, ACTION_VERIFY, ACTION_RETRY).forEach {
                    cancel(pendingIntent(context, it, null))
                }
            }
        }
    }

    private fun cancelStepAlarm(context: Context, action: String) {
        runCatching {
            context.getSystemService(AlarmManager::class.java)
                .cancel(pendingIntent(context, action, null))
        }
    }

    private fun pendingIntent(context: Context, action: String, state: State?): PendingIntent =
        PendingIntent.getBroadcast(
            context.applicationContext,
            requestCode(action),
            Intent(context.applicationContext, ListenerRecoveryReceiver::class.java)
                .setAction(action)
                .apply {
                    if (state != null) putStepIdentity(state)
                },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun scheduleFastPath(
        context: Context,
        action: String,
        delayMillis: Long,
        state: State
    ) {
        cancelFastPath(action)
        if (delayMillis > FAST_PATH_MAX_DELAY_MILLIS) return
        val runnable = Runnable {
            synchronized(fastPathCallbacks) { fastPathCallbacks.remove(action) }
            runCatching {
                context.sendBroadcast(
                    Intent(context, ListenerRecoveryReceiver::class.java)
                        .setAction(action)
                        .putStepIdentity(state)
                )
            }.onFailure { error ->
                record(
                    context,
                    outcome = "FAILED",
                    summary = "监听恢复快速步骤发送失败：${error.javaClass.simpleName}",
                    state = state,
                    details = mapOf("step" to action.substringAfterLast('.'))
                )
            }
        }
        synchronized(fastPathCallbacks) { fastPathCallbacks[action] = runnable }
        fastPathHandler.postDelayed(runnable, delayMillis.coerceAtLeast(0L))
    }

    private fun cancelFastPath(action: String) {
        val callback = synchronized(fastPathCallbacks) { fastPathCallbacks.remove(action) }
        if (callback != null) fastPathHandler.removeCallbacks(callback)
    }

    private fun Intent.putStepIdentity(state: State): Intent = apply {
        putExtra(EXTRA_INCIDENT_ID, state.incidentId)
        putExtra(EXTRA_EXPECTED_PHASE, state.phase.name)
        putExtra(EXTRA_STEP_TOKEN, state.stepToken)
    }

    private fun acceptsScheduledStep(context: Context, intent: Intent): Boolean {
        val current = read(context)
        val expectedIncidentId = intent.getStringExtra(EXTRA_INCIDENT_ID)
        val expectedPhase = intent.getStringExtra(EXTRA_EXPECTED_PHASE)
        val expectedStepToken = intent.getLongExtra(EXTRA_STEP_TOKEN, 0L)
        val accepted = ListenerRecoveryPolicy.acceptsScheduledStep(
            expectedIncidentId = expectedIncidentId,
            expectedPhase = expectedPhase,
            expectedStepToken = expectedStepToken,
            currentIncidentId = current.incidentId,
            currentPhase = current.phase.name,
            currentStepToken = current.stepToken
        )
        if (!accepted) {
            record(
                context,
                outcome = "IGNORED_STALE_STEP",
                summary = "已忽略过期的监听恢复回调",
                state = current,
                details = mapOf(
                    "callbackStep" to intent.action?.substringAfterLast('.'),
                    "expectedIncidentId" to expectedIncidentId,
                    "expectedPhase" to expectedPhase,
                    "expectedStepToken" to expectedStepToken
                )
            )
        }
        return accepted
    }

    private fun requestCode(action: String): Int = when (action) {
        ACTION_CONFIRM -> 31_101
        ACTION_REBIND -> 31_102
        ACTION_VERIFY -> 31_103
        ACTION_RETRY -> 31_104
        else -> 31_100
    }

    private fun actionForPhase(phase: Phase): String = when (phase) {
        Phase.CONFIRMING -> ACTION_CONFIRM
        Phase.WAITING_REBIND -> ACTION_REBIND
        Phase.VERIFYING -> ACTION_VERIFY
        Phase.RETRY_WAIT -> ACTION_RETRY
        Phase.IDLE -> ACTION_START
    }

    private fun listenerComponent(context: Context) =
        ComponentName(context, GlucoseNotificationListenerService::class.java)

    private fun read(context: Context): State =
        State.fromJson(BridgeStateStore.getString(context, STATE_KEY))

    private fun write(context: Context, state: State): Boolean =
        BridgeStateStore.putAll(context, mapOf(STATE_KEY to state.toJson()))

    private fun recordStateCommitFailure(
        context: Context,
        operation: String,
        state: State
    ) {
        BridgeEventStore.recordDetailedThrottled(
            context = context.applicationContext,
            category = "listener",
            throttleKey = "listener_recovery_state_commit_failed_$operation",
            stage = "listener_recovery_state",
            outcome = "STATE_COMMIT_FAILED",
            summary = "监听恢复状态未能持久化，已停止后续步骤并等待外部恢复重试",
            details = mapOf(
                "operation" to operation,
                "phase" to state.phase.name,
                "attempt" to state.attempt,
                "incidentIdPresent" to state.incidentId.isNotBlank(),
                "stateValueIncluded" to false,
                "notificationContentIncluded" to false
            ),
            minIntervalMillis = 30 * 60_000L
        )
    }

    private fun record(
        context: Context,
        outcome: String,
        summary: String,
        state: State = read(context),
        details: Map<String, Any?> = emptyMap()
    ) {
        BridgeEventStore.recordDetailed(
            context,
            category = "listener",
            stage = "listener_recovery_coordinator",
            outcome = outcome,
            summary = summary,
            details = mapOf(
                "incidentId" to state.incidentId,
                "phase" to state.phase.name,
                "reason" to state.reason,
                "attempt" to state.attempt,
                "startedAt" to state.startedAt,
                "baselineHeartbeatAt" to state.baselineHeartbeatAt,
                "baselineConnectionGeneration" to state.baselineConnectionGeneration,
                "nextAction" to state.nextAction.substringAfterLast('.'),
                "nextAtElapsed" to state.nextAtElapsed,
                "stepToken" to state.stepToken,
                "sdkInt" to Build.VERSION.SDK_INT
            ) + details
        )
    }
}
