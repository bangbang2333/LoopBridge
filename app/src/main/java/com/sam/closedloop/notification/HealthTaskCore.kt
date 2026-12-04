package com.sam.closedloop.notification

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker.Result
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.sam.closedloop.data.BridgeEventStore
import com.sam.closedloop.data.BridgeStateStore
import com.sam.closedloop.data.NotificationListenerHealthStore
import com.sam.closedloop.data.PrivacyConsentStore
import com.sam.closedloop.health.BridgeHealthEvaluator
import com.sam.closedloop.sync.WorkerDiagnostics
import java.util.concurrent.TimeUnit

/** Performs delayed health checks without keeping a foreground-service notification visible. */
internal class HealthTaskCore(appContext: Context, params: WorkerParameters) {
    private val applicationContext = appContext.applicationContext
    private val id = params.id
    private val runAttemptCount = params.runAttemptCount

    suspend fun doWork(): Result {
        val context = applicationContext
        BridgeEventStore.requestMaintenance(context)
        WorkerDiagnostics.started(context, "AssistantHealthCheckWorker", id, runAttemptCount)
        if (!localCoreBootstrapAllowed(context)) {
            WorkerDiagnostics.finished(
                context,
                "AssistantHealthCheckWorker",
                id,
                runAttemptCount,
                "SKIPPED_BOOTSTRAP_INCOMPLETE"
            )
            return Result.success()
        }
        if (!isNotificationListenerEnabled(context)) {
            WorkerDiagnostics.finished(context, "AssistantHealthCheckWorker", id, runAttemptCount, "SKIPPED_LISTENER_DISABLED")
            return Result.success()
        }
        SourceAppAutoRecovery.requestCheck(context, "health_check_worker")
        // This worker runs independently from the listener service's main-thread Handler.
        // It is only a best-effort watchdog, never part of the glucose/AAPS delivery path.
        AssistantPersistentStatusNotification.refreshFromWatchdog(context)
        val now = System.currentTimeMillis()
        val installedAt = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime
        }.getOrDefault(now)
        if (now - installedAt < NEW_INSTALL_GRACE_MILLIS) {
            schedule(context, WATCHDOG_INTERVAL_MINUTES)
            WorkerDiagnostics.finished(context, "AssistantHealthCheckWorker", id, runAttemptCount, "GRACE_PERIOD")
            return Result.success()
        }
        val health = BridgeHealthEvaluator.evaluate(context, now)
        if (!health.listenerHealthy) {
            val listenerSnapshot = NotificationListenerHealthStore.snapshot(context)
            val recoveryDecision = HealthTaskListenerRecoveryPolicy.decide(
                listenerConnected = health.listenerConnected,
                heartbeatAgeMillis = health.listenerHeartbeatAgeMillis
            )
            val recoveryStartedAt = BridgeStateStore.getLong(
                context,
                STATE_RECOVERY_STARTED_AT
            ) ?: now.also {
                BridgeStateStore.putLong(context, STATE_RECOVERY_STARTED_AT, it)
            }
            val lastRebindAt = BridgeStateStore.getLong(context, STATE_LAST_REBIND_AT) ?: 0L
            var recoverySignalSent = false
            if (recoveryDecision == HealthTaskListenerRecoveryPolicy.Decision.REQUEST_RECOVERY &&
                now - lastRebindAt >= MIN_REBIND_INTERVAL_MILLIS
            ) {
                BridgeStateStore.putLong(context, STATE_LAST_REBIND_AT, now)
                val durableRecoveryRequested =
                    ListenerRecoveryCoordinator.request(context, "watchdog_stale")
                recoverySignalSent = true
                BridgeEventStore.recordDetailed(
                    context,
                    "listener",
                    "watchdog_recovery_signal",
                    "REQUESTED",
                    "监听心跳超时，已通知桥接进程执行完整恢复",
                    mapOf(
                        "listenerConnected" to health.listenerConnected,
                        "heartbeatAgeMillis" to health.listenerHeartbeatAgeMillis,
                        "recoveryFreshnessThresholdMillis" to
                            ListenerRecoveryPolicy.FRESHNESS_THRESHOLD_MILLIS,
                        "connectionGeneration" to listenerSnapshot.connectionGeneration,
                        "recoveryElapsedMillis" to now - recoveryStartedAt,
                        "durableRecoveryRequested" to durableRecoveryRequested
                    )
                )
            } else if (recoveryDecision ==
                HealthTaskListenerRecoveryPolicy.Decision.RECHECK_WITHOUT_RECOVERY
            ) {
                BridgeEventStore.recordDetailedThrottled(
                    context = context,
                    category = "listener",
                    throttleKey = "watchdog_listener_ui_stale_recheck",
                    stage = "watchdog_recovery_signal",
                    outcome = "RECHECKING_BEFORE_RECOVERY",
                    summary = "监听状态已超过界面新鲜阈值，尚未达到系统重绑阈值",
                    details = mapOf(
                        "listenerConnected" to health.listenerConnected,
                        "heartbeatAgeMillis" to health.listenerHeartbeatAgeMillis,
                        "uiFreshnessThresholdMillis" to
                            BridgeHealthEvaluator.LISTENER_FRESH_MILLIS,
                        "recoveryFreshnessThresholdMillis" to
                            ListenerRecoveryPolicy.FRESHNESS_THRESHOLD_MILLIS,
                        "connectionGeneration" to listenerSnapshot.connectionGeneration
                    ),
                    minIntervalMillis = 5 * 60_000L
                )
            }
            // Self-heal silently first. Only a sustained ten-minute failure is user-visible.
            if (now - recoveryStartedAt >= LISTENER_ALERT_DELAY_MILLIS) {
                AssistantNotificationManager.notifyListenerProblem(context)
            } else {
                AssistantNotificationManager.clearListenerProblem(context)
            }
            schedule(context, RECOVERY_CHECK_INTERVAL_MINUTES)
            WorkerDiagnostics.finished(
                context,
                "AssistantHealthCheckWorker",
                id,
                runAttemptCount,
                if (recoverySignalSent) "RECOVERY_REQUESTED" else "RECOVERY_RECHECK_PENDING",
                mapOf(
                    "listenerState" to health.listenerState.name,
                    "listenerConnected" to health.listenerConnected,
                    "heartbeatAgeMillis" to health.listenerHeartbeatAgeMillis,
                    "recoveryDecision" to recoveryDecision.name,
                    "recoveryFreshnessThresholdMillis" to
                        ListenerRecoveryPolicy.FRESHNESS_THRESHOLD_MILLIS
                )
            )
            return Result.success()
        }
        BridgeStateStore.remove(context, STATE_RECOVERY_STARTED_AT)
        BridgeStateStore.remove(context, STATE_LAST_REBIND_AT)
        AssistantNotificationManager.clearListenerProblem(context)
        when (health.glucoseState) {
            BridgeHealthEvaluator.GlucoseState.FRESH ->
                AssistantNotificationManager.clearNoDataProblem(context)
            BridgeHealthEvaluator.GlucoseState.WAITING,
            BridgeHealthEvaluator.GlucoseState.SOURCE_WAITING -> {
                if (health.lastGlucoseAt > 0L) {
                    AssistantNotificationManager.notifyNoDataProblem(context, health)
                }
            }
            else -> AssistantNotificationManager.notifyNoDataProblem(context, health)
        }
        // Keep a low-frequency independent status check alive. WorkManager can delay it, so
        // this supplements rather than replaces direct notification callbacks and 30-second
        // in-service checks.
        schedule(context, WATCHDOG_INTERVAL_MINUTES)
        WorkerDiagnostics.finished(
            context, "AssistantHealthCheckWorker", id, runAttemptCount, "SUCCESS",
            mapOf("listenerState" to health.listenerState.name, "glucoseState" to health.glucoseState.name)
        )
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "assistant_health_check"
        private const val LISTENER_ALERT_DELAY_MILLIS = 10 * 60_000L
        private const val MIN_REBIND_INTERVAL_MILLIS = 60_000L
        private const val NEW_INSTALL_GRACE_MILLIS = 10 * 60_000L
        private const val WATCHDOG_INTERVAL_MINUTES = 5L
        private const val RECOVERY_CHECK_INTERVAL_MINUTES = 2L
        private const val STATE_RECOVERY_STARTED_AT = "watchdog.recovery_started_at"
        private const val STATE_LAST_REBIND_AT = "watchdog.last_rebind_at"

        fun scheduleInitialCheck(context: Context) = schedule(context, 2L)
        fun scheduleAfterData(context: Context) = schedule(context, WATCHDOG_INTERVAL_MINUTES)

        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK_NAME)
        }

        private fun schedule(context: Context, delayMinutes: Long) {
            if (!localCoreBootstrapAllowed(context)) return
            val request = OneTimeWorkRequestBuilder<AssistantHealthCheckWorker>()
                .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }

        private fun localCoreBootstrapAllowed(context: Context): Boolean =
            PrivacyConsentStore.isAccepted(context)
    }
}

/** Keeps the 90-second user-visible status separate from the 180-second rebind threshold. */
internal object HealthTaskListenerRecoveryPolicy {
    enum class Decision {
        RECHECK_WITHOUT_RECOVERY,
        REQUEST_RECOVERY
    }

    fun decide(listenerConnected: Boolean, heartbeatAgeMillis: Long?): Decision = when {
        !listenerConnected -> Decision.REQUEST_RECOVERY
        heartbeatAgeMillis == null -> Decision.REQUEST_RECOVERY
        heartbeatAgeMillis <= ListenerRecoveryPolicy.FRESHNESS_THRESHOLD_MILLIS ->
            Decision.RECHECK_WITHOUT_RECOVERY
        else -> Decision.REQUEST_RECOVERY
    }
}
