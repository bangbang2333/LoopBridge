package com.sam.closedloop.notification

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import com.sam.closedloop.data.BridgeEventStore
import com.sam.closedloop.data.BridgeStateStore
import com.sam.closedloop.data.NotificationListenerHealthStore
import com.sam.closedloop.data.PrivacyConsentStore
import com.sam.closedloop.data.GlucoseSourceStore
import com.sam.closedloop.data.SiliconConnectionStore
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID

/** Android permits allow-while-idle alarms no more frequently than about once per nine minutes. */
internal const val RECOVERY_EXACT_ALARM_INTERVAL_MILLIS = 10 * 60_000L
internal const val RECOVERY_ALARM_FUTURE_DEADLINE_TOLERANCE_MILLIS = 60_000L

/**
 * Alarm state is read and written by both the default process and `:bridge`. SharedPreferences is
 * not coherent across Android processes, and two concurrent set/write pairs can otherwise leave
 * AlarmManager and the recorded deadline describing different cycles. Keep the critical section
 * short and protect it with both an in-process monitor and an OS file lock.
 */
internal object BridgeAlarmStateLock {
    private val localMonitor = Any()

    fun <T> withLock(context: Context, block: () -> T): T = synchronized(localMonitor) {
        val lockFile = File(context.applicationContext.noBackupFilesDir, "bridge_alarm_state.lock")
        RandomAccessFile(lockFile, "rw").use { randomAccessFile ->
            randomAccessFile.channel.use { channel ->
                channel.lock().use { block() }
            }
        }
    }
}

/**
 * Reinstates Android-owned work after a boot, package replacement, or process recreation.
 * It never starts an Activity. For recovery reasons that can happen in the background it also
 * requests the keep-alive foreground service; Android versions that reject that start fall back
 * to the durable listener recovery coordinator.
 */
object BridgeRecoveryScheduler {
    fun restoreIfConsented(context: Context, reason: String) {
        val appContext = context.applicationContext
        // Upgrades can retain WorkManager rows created by an older build. Always remove those
        // rows, including before consent, so they cannot survive a package replacement.
        if (!PrivacyConsentStore.isAccepted(appContext)) {
            BridgeRecoveryAlarm.cancel(appContext, "privacy_not_accepted")
            return
        }
        val schedulingFailures = mutableListOf<String>()
        fun schedule(name: String, block: () -> Unit) {
            runCatching(block).onFailure { error ->
                schedulingFailures += "$name:${error.javaClass.simpleName}"
            }
        }
        // Listener health/recovery is part of the offline safety kernel, not a licensed cloud
        // feature. Keep it scheduled even when every business worker below is restricted.
        schedule("listener_health") { HealthTaskCore.scheduleInitialCheck(appContext) }
        val userForegroundRecovery = reason == "privacy_accepted"
        val backgroundKeepAliveRecovery = reason == "boot_completed" ||
            reason == "user_unlocked" ||
            reason.contains("package_replaced") ||
            reason == "recovery_alarm" ||
            reason == "recovery_alarm_backup" ||
            reason == "exact_alarm_permission_granted"
        if (userForegroundRecovery || backgroundKeepAliveRecovery) {
            schedule("bridge_keep_alive") { RuntimeService.start(appContext, reason) }
        }
        // A package replacement kills the old listener process, but its persisted heartbeat can
        // still look fresh during the normal liveness window. Always wake the bridge recovery
        // state machine after an in-place update instead of trusting that timestamp.
        val forceListenerRecovery = reason.contains("package_replaced")
        var listenerRecoverySignaled = false
        var durableRecoveryRequested = false
        if (isNotificationListenerEnabled(appContext) &&
            (forceListenerRecovery || !NotificationListenerHealthStore.isFresh(
                appContext,
                ListenerRecoveryPolicy.FRESHNESS_THRESHOLD_MILLIS
            ))
        ) {
            durableRecoveryRequested = ListenerRecoveryCoordinator.request(
                appContext,
                "system_recovery_$reason",
                force = forceListenerRecovery
            )
            // The durable coordinator already owns the complete unbind/rebind sequence.
            // Starting the bridge state machine as well used to create a second forced incident
            // after package replacement and could tear down the newly restored binding.
            if (!durableRecoveryRequested && userForegroundRecovery) {
                if (forceListenerRecovery) {
                    RuntimeService.requestImmediateRecovery(
                        appContext,
                        "system_recovery_$reason"
                    )
                } else {
                    RuntimeService.start(appContext, "system_recovery_$reason")
                }
            }
            listenerRecoverySignaled = true
        }
        BridgeEventStore.recordDetailed(
            appContext,
            "lifecycle",
            "system_recovery",
            when {
                listenerRecoverySignaled -> "LISTENER_RECOVERY_REQUESTED"
                else -> "MAINTENANCE_RESTORED"
            },
            when {
                listenerRecoverySignaled -> "已恢复后台任务并通知桥接进程检查监听"
                else -> "已恢复后台任务"
            },
            mapOf(
                "reason" to reason,
                "forceListenerRecovery" to forceListenerRecovery,
                "listenerRecoverySignaled" to listenerRecoverySignaled,
                "durableRecoveryRequested" to durableRecoveryRequested,
                "foregroundServiceRequested" to
                    (userForegroundRecovery || backgroundKeepAliveRecovery),
                "backgroundKeepAliveRecovery" to backgroundKeepAliveRecovery,
                "schedulingFailures" to schedulingFailures
            )
        )
        BridgeRecoveryAlarm.ensureScheduled(
            appContext,
            force = reason == "boot_completed" ||
                reason == "user_unlocked" ||
                reason.contains("package_replaced") ||
                reason == "process_created" ||
                reason == "privacy_accepted" ||
                reason == "recovery_alarm_backup" ||
                reason == "exact_alarm_permission_granted",
            reason = reason
        )
    }

    fun onRecoveryAlarm(context: Context, backup: Boolean) {
        BridgeRecoveryAlarm.prepareForRecovery(context, backup)
        restoreIfConsented(context, if (backup) "recovery_alarm_backup" else "recovery_alarm")
    }

    fun canScheduleExactRecovery(context: Context): Boolean =
        BridgeRecoveryAlarm.canScheduleExact(context)

    fun cancel(context: Context, reason: String) {
        BridgeRecoveryAlarm.cancel(context.applicationContext, reason)
    }

    /**
     * Reasserts the Android alarm immediately. `force` is retained as an observable caller intent;
     * it never pushes an already-valid deadline farther out because every refresh now performs a
     * real AlarmManager set operation.
     */
    fun refreshRecoveryAlarm(context: Context, reason: String, force: Boolean = false) {
        val appContext = context.applicationContext
        val consented = PrivacyConsentStore.isAccepted(appContext)
        if (consented) {
            BridgeRecoveryAlarm.ensureScheduled(appContext, force = force, reason = reason)
            if (canScheduleExactRecovery(appContext)) {
                AssistantNotificationManager.clearDelayedRecoverySettings(appContext)
            }
        } else {
            BridgeRecoveryAlarm.cancel(appContext, "privacy_not_accepted")
        }
    }

    const val ACTION_RECOVERY_ALARM = "com.sam.closedloop.action.BRIDGE_RECOVERY_ALARM"
    const val ACTION_RECOVERY_BACKUP_ALARM =
        "com.sam.closedloop.action.BRIDGE_RECOVERY_BACKUP_ALARM"
}

/** Independent OS wake-ups used only to repair a suspended or dead listener binding. */
private object BridgeRecoveryAlarm {
    private const val LEGACY_PREFS = "bridge_recovery_alarm"
    private const val STATE_PREFIX = "alarm.recovery."
    private const val KEY_MIGRATED = "migrated_v2"
    private const val KEY_NEXT_AT = "next_at"
    private const val KEY_NEXT_ELAPSED_AT = "next_elapsed_at"
    private const val KEY_SCHEDULED_AT = "scheduled_at"
    private const val KEY_SCHEDULED_ELAPSED_AT = "scheduled_elapsed_at"
    private const val KEY_MODE = "mode"
    private const val KEY_CYCLE_ID = "cycle_id"
    private const val KEY_BACKUP_NEXT_AT = "backup_next_at"
    private const val KEY_BACKUP_NEXT_ELAPSED_AT = "backup_next_elapsed_at"
    private const val KEY_BACKUP_SCHEDULED_AT = "backup_scheduled_at"
    private const val KEY_BACKUP_SCHEDULED_ELAPSED_AT = "backup_scheduled_elapsed_at"
    private const val KEY_BACKUP_CYCLE_ID = "backup_cycle_id"
    private const val KEY_LAST_DELAY_PROMPT_AT = "last_delay_prompt_at"
    private const val MODE_EXACT = "EXACT_ALLOW_IDLE"
    private const val MODE_INEXACT = "INEXACT_ALLOW_IDLE"
    private const val INTERVAL_MILLIS = RECOVERY_EXACT_ALARM_INTERVAL_MILLIS
    private const val BACKUP_INTERVAL_MILLIS = 30 * 60_000L
    private const val DELAY_WARNING_MILLIS = 90_000L
    private const val INEXACT_DELAY_WARNING_MILLIS = 15 * 60_000L

    private val persistedKeys = listOf(
        KEY_NEXT_AT,
        KEY_NEXT_ELAPSED_AT,
        KEY_SCHEDULED_AT,
        KEY_SCHEDULED_ELAPSED_AT,
        KEY_MODE,
        KEY_CYCLE_ID,
        KEY_BACKUP_NEXT_AT,
        KEY_BACKUP_NEXT_ELAPSED_AT,
        KEY_BACKUP_SCHEDULED_AT,
        KEY_BACKUP_SCHEDULED_ELAPSED_AT,
        KEY_BACKUP_CYCLE_ID,
        KEY_LAST_DELAY_PROMPT_AT
    )

    private data class LaneState(
        val cycleId: String?,
        val expectedAt: Long,
        val expectedElapsedAt: Long,
        val scheduledAt: Long,
        val scheduledElapsedAt: Long,
        val mode: String
    )

    private data class ScheduleResult(
        val cycleId: String,
        val expectedAt: Long,
        val expectedElapsedAt: Long,
        val scheduledMode: String,
        val decision: RecoveryAlarmSchedulePolicy.Decision,
        val stateCommitted: Boolean,
        val exactFailure: Throwable?
    )

    private data class DeliveryHandling(
        val firedState: LaneState,
        val assessment: RecoveryAlarmDeliveryPolicy.Assessment,
        val scheduleResult: ScheduleResult,
        val successorPrearmed: Boolean
    )

    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return runCatching {
            context.applicationContext.getSystemService(AlarmManager::class.java)
                .canScheduleExactAlarms()
        }.getOrDefault(false)
    }

    /**
     * Always calls AlarmManager. A future persisted deadline is useful for choosing *which* time
     * to reassert, but is never accepted as proof that Android still owns the alarm.
     */
    fun ensureScheduled(context: Context, force: Boolean, reason: String) {
        val appContext = context.applicationContext
        val exactCapable = canScheduleExact(appContext)
        if (exactCapable) AssistantNotificationManager.clearDelayedRecoverySettings(appContext)
        runCatching {
            BridgeAlarmStateLock.withLock(appContext) {
                migrateLegacyStateLocked(appContext)
                schedulePrimaryLocked(
                    context = appContext,
                    now = System.currentTimeMillis(),
                    nowElapsed = SystemClock.elapsedRealtime(),
                    exactCapable = exactCapable,
                    createSuccessor = false,
                    forceRequested = force,
                    reason = reason
                )
            }
        }.onFailure { error ->
            recordScheduleFailure(appContext, reason, exactCapable, error)
        }
    }

    /**
     * Handles the consumed one-shot while holding the cross-process state lock. Accepted delivery
     * pre-arms its successor before recovery work starts. An early/stale delivery leaves the
     * current cycle intact and idempotently re-submits its recorded deadline to AlarmManager.
     * Both then continue into idempotent recovery: process creation may have installed a newer
     * cycle before Android dispatches the older broadcast, and that ordering must not waste the
     * only OS wake-up that was able to run.
     */
    fun prepareForRecovery(context: Context, backup: Boolean) {
        val appContext = context.applicationContext
        val now = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        val exactCapable = canScheduleExact(appContext)
        val listener = NotificationListenerHealthStore.snapshot(appContext)
        val listenerHeartbeatAge = listener.lastHeartbeatMillis.takeIf { it > 0L }?.let {
            (now - it).coerceAtLeast(0L)
        }
        val sourcePackage = GlucoseSourceStore.selectedPackage(appContext)
        val lastDataAt = SiliconConnectionStore.getLastDataTime(appContext, sourcePackage)
        val lastDataAge = lastDataAt.takeIf { it > 0L }?.let { (now - it).coerceAtLeast(0L) }
        val observedImpact = !listener.connected ||
            listenerHeartbeatAge == null ||
            listenerHeartbeatAge > ListenerRecoveryPolicy.FRESHNESS_THRESHOLD_MILLIS ||
            lastDataAge == null || lastDataAge > 10 * 60_000L

        val handlingResult = runCatching {
            BridgeAlarmStateLock.withLock(appContext) {
                migrateLegacyStateLocked(appContext)
                val firedState = readLane(appContext, backup)
                val delayMillis = firedState.expectedElapsedAt.takeIf { it > 0L }?.let {
                    nowElapsed - it
                }
                val warningThreshold = if (firedState.mode == MODE_EXACT) {
                    DELAY_WARNING_MILLIS
                } else {
                    INEXACT_DELAY_WARNING_MILLIS
                }
                val assessment = RecoveryAlarmDeliveryPolicy.assess(
                    expectedElapsedAt = firedState.expectedElapsedAt,
                    delayMillis = delayMillis,
                    warningThresholdMillis = warningThreshold,
                    currentImpactObserved = observedImpact
                )
                val transition = RecoveryAlarmDeliveryTransitionPolicy.decide(assessment)
                val scheduleResult = if (backup) {
                    val backupResult = scheduleBackupLocked(
                        context = appContext,
                        now = now,
                        nowElapsed = nowElapsed,
                        createSuccessor =
                            transition == RecoveryAlarmDeliveryTransitionPolicy.Action.PREARM_SUCCESSOR,
                        reason = if (
                            transition == RecoveryAlarmDeliveryTransitionPolicy.Action.PREARM_SUCCESSOR
                        ) {
                            "delivery_prearm_backup"
                        } else {
                            "delivery_reassert_backup_mismatch"
                        }
                    )
                    // A backup delivery is also evidence that the primary path needs a concrete
                    // AlarmManager reassertion. Do this before any listener/service recovery work.
                    schedulePrimaryLocked(
                        context = appContext,
                        now = now,
                        nowElapsed = nowElapsed,
                        exactCapable = exactCapable,
                        createSuccessor = false,
                        forceRequested = false,
                        reason = "backup_delivery_primary_reassert"
                    )
                    backupResult
                } else {
                    schedulePrimaryLocked(
                        context = appContext,
                        now = now,
                        nowElapsed = nowElapsed,
                        exactCapable = exactCapable,
                        createSuccessor =
                            transition == RecoveryAlarmDeliveryTransitionPolicy.Action.PREARM_SUCCESSOR,
                        forceRequested = false,
                        reason = if (assessment.acceptRecoveryExecution) {
                            "delivery_prearm_primary"
                        } else {
                            "delivery_reassert_primary_mismatch"
                        }
                    )
                }
                DeliveryHandling(
                    firedState = firedState,
                    assessment = assessment,
                    scheduleResult = scheduleResult,
                    successorPrearmed =
                        transition == RecoveryAlarmDeliveryTransitionPolicy.Action.PREARM_SUCCESSOR
                )
            }
        }

        if (handlingResult.isFailure) {
            val error = handlingResult.exceptionOrNull()!!
            BridgeEventStore.recordDetailed(
                appContext,
                category = "lifecycle",
                stage = if (backup) {
                    "recovery_alarm_backup_delivery"
                } else {
                    "recovery_alarm_delivery"
                },
                outcome = "PREARM_FAILED_RECOVERY_CONTINUING",
                summary = "恢复唤醒续约失败，继续执行本次恢复",
                details = mapOf(
                    "backup" to backup,
                    "firedAt" to now,
                    "firedElapsedAt" to nowElapsed,
                    "exactCapable" to exactCapable,
                    "deliveryOwnedCurrentCycle" to null,
                    "idempotentRecoveryRun" to true,
                    "recoveryContinuesAfterPrearmFailure" to true,
                    "errorClass" to error.javaClass.name,
                    "message" to error.message,
                    "stackTrace" to error.stackTraceToString().take(8_000)
                )
            )
            // Recovery work is idempotent and is the best remaining chance to rebuild the alarm.
            return
        }

        val handling = handlingResult.getOrThrow()
        val firedState = handling.firedState
        val deliveryAssessment = handling.assessment
        val delayMillis = firedState.expectedElapsedAt.takeIf { it > 0L }?.let {
            nowElapsed - it
        }
        val warningThreshold = if (firedState.mode == MODE_EXACT) {
            DELAY_WARNING_MILLIS
        } else {
            INEXACT_DELAY_WARNING_MILLIS
        }
        val lastPromptAt = BridgeStateStore.getLong(appContext, stateKey(KEY_LAST_DELAY_PROMPT_AT))
            ?: 0L
        val promptForDelay = ListenerRecoveryPolicy.shouldPromptForDelayedRecovery(
            exactCapable = exactCapable,
            delayMillis = delayMillis,
            nowMillis = now,
            lastPromptAtMillis = lastPromptAt
        )
        val promptPosted = if (promptForDelay) {
            AssistantNotificationManager.notifyDelayedRecoverySettings(appContext)
        } else {
            false
        }
        if (promptPosted) {
            BridgeStateStore.putLong(appContext, stateKey(KEY_LAST_DELAY_PROMPT_AT), now)
        } else if (exactCapable) {
            AssistantNotificationManager.clearDelayedRecoverySettings(appContext)
        }
        val scheduleResult = handling.scheduleResult
        val deliveryDetails = mapOf(
            "cycleId" to firedState.cycleId,
            "backup" to backup,
            "mode" to firedState.mode,
            "scheduledAt" to firedState.scheduledAt,
            "scheduledElapsedAt" to firedState.scheduledElapsedAt,
            "expectedAt" to firedState.expectedAt,
            "expectedElapsedAt" to firedState.expectedElapsedAt,
            "firedAt" to now,
            "firedElapsedAt" to nowElapsed,
            "delayMillis" to delayMillis,
            "delayCalculationValid" to deliveryAssessment.delayCalculationValid,
            "deliveryOwnedCurrentCycle" to deliveryAssessment.acceptRecoveryExecution,
            "idempotentRecoveryRun" to true,
            "successorPrearmed" to handling.successorPrearmed,
            "currentDeadlineReasserted" to
                (scheduleResult.decision == RecoveryAlarmSchedulePolicy.Decision.REASSERT_CURRENT),
            "boundedReplacementScheduled" to
                (!handling.successorPrearmed &&
                    scheduleResult.decision ==
                    RecoveryAlarmSchedulePolicy.Decision.CREATE_NEW_CYCLE),
            "nextCycleId" to scheduleResult.cycleId,
            "nextExpectedAt" to scheduleResult.expectedAt,
            "nextExpectedElapsedAt" to scheduleResult.expectedElapsedAt,
            "nextScheduleDecision" to scheduleResult.decision.name,
            "nextScheduleStateCommitted" to scheduleResult.stateCommitted,
            "warningThresholdMillis" to warningThreshold,
            "exactCapable" to exactCapable,
            "observedImpact" to observedImpact,
            "currentImpactObservedAtDelivery" to observedImpact,
            "impactAssessment" to deliveryAssessment.impactAssessment,
            "impactAssessmentTiming" to "BEFORE_THIS_ALARM_RECOVERY_AFTER_OS_DELIVERY_RESUMED",
            "historicalImpactMayHaveRecoveredBeforeAssessment" to
                deliveryAssessment.historicalImpactMayHaveRecoveredBeforeAssessment,
            "listenerConnected" to listener.connected,
            "listenerHeartbeatAt" to listener.lastHeartbeatMillis.takeIf { it > 0L },
            "listenerHeartbeatAgeMillis" to listenerHeartbeatAge,
            "sourcePackage" to sourcePackage,
            "lastDataAt" to lastDataAt.takeIf { it > 0L },
            "lastDataAgeMillis" to lastDataAge,
            "delayedRecoveryPrompted" to promptForDelay,
            "delayedRecoveryNotificationPosted" to promptPosted
        )
        if (deliveryAssessment.recordUnthrottled) {
            BridgeEventStore.recordDetailed(
                appContext,
                category = "lifecycle",
                stage = if (backup) "recovery_alarm_backup_delivery" else "recovery_alarm_delivery",
                outcome = deliveryAssessment.outcome,
                summary = deliveryAssessment.summary,
                details = deliveryDetails
            )
        } else {
            BridgeEventStore.recordDetailedThrottled(
                context = appContext,
                category = "lifecycle",
                throttleKey = "recovery_delivery_${backup}_${deliveryAssessment.outcome}",
                stage = if (backup) "recovery_alarm_backup_delivery" else "recovery_alarm_delivery",
                outcome = deliveryAssessment.outcome,
                summary = deliveryAssessment.summary,
                details = deliveryDetails,
                minIntervalMillis = 60 * 60_000L
            )
        }
    }

    fun cancel(context: Context, reason: String) {
        val appContext = context.applicationContext
        runCatching {
            BridgeAlarmStateLock.withLock(appContext) {
                migrateLegacyStateLocked(appContext)
                val primary = readLane(appContext, backup = false)
                val backup = readLane(appContext, backup = true)
                if (PrivacyConsentStore.isAccepted(appContext)) {
                    BridgeEventStore.recordDetailed(
                        appContext,
                        category = "lifecycle",
                        stage = "recovery_alarm_cancel",
                        outcome = "CANCELLED",
                        summary = "后台恢复唤醒计划已取消",
                        details = mapOf(
                            "reason" to reason,
                            "primaryCycleId" to primary.cycleId,
                            "primaryExpectedAt" to primary.expectedAt,
                            "backupCycleId" to backup.cycleId,
                            "backupExpectedAt" to backup.expectedAt
                        )
                    )
                }
                appContext.getSystemService(AlarmManager::class.java).apply {
                    cancel(primaryPendingIntent(appContext))
                    cancel(backupPendingIntent(appContext))
                }
                clearAllStateLocked(appContext)
            }
        }.onFailure { error ->
            BridgeEventStore.recordDetailed(
                appContext,
                category = "lifecycle",
                stage = "recovery_alarm_cancel",
                outcome = "FAILED",
                summary = "后台恢复唤醒取消失败",
                details = mapOf(
                    "reason" to reason,
                    "errorClass" to error.javaClass.name,
                    "message" to error.message
                )
            )
        }
    }

    private fun schedulePrimaryLocked(
        context: Context,
        now: Long,
        nowElapsed: Long,
        exactCapable: Boolean,
        createSuccessor: Boolean,
        forceRequested: Boolean,
        reason: String
    ): ScheduleResult {
        val previous = readLane(context, backup = false)
        val desiredMode = if (exactCapable) MODE_EXACT else MODE_INEXACT
        val plan = RecoveryAlarmSchedulePolicy.plan(
            tracked = previous.toTrackedSchedule(),
            nowMillis = now,
            nowElapsed = nowElapsed,
            intervalMillis = INTERVAL_MILLIS,
            desiredMode = desiredMode,
            createSuccessor = createSuccessor,
            newCycleId = UUID.randomUUID().toString(),
            futureDeadlineToleranceMillis =
                RECOVERY_ALARM_FUTURE_DEADLINE_TOLERANCE_MILLIS
        )
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        var scheduledMode = MODE_INEXACT
        var exactFailure: Throwable? = null
        if (exactCapable) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.ELAPSED_REALTIME_WAKEUP,
                        plan.expectedElapsedAt,
                        primaryPendingIntent(context)
                    )
                } else {
                    alarmManager.setExact(
                        AlarmManager.ELAPSED_REALTIME_WAKEUP,
                        plan.expectedElapsedAt,
                        primaryPendingIntent(context)
                    )
                }
            }.onSuccess {
                scheduledMode = MODE_EXACT
            }.onFailure {
                exactFailure = it
            }
        }
        if (scheduledMode != MODE_EXACT) {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                plan.expectedElapsedAt,
                primaryPendingIntent(context)
            )
        }
        val stateCommitted = writeLane(
            context = context,
            backup = false,
            state = LaneState(
                cycleId = plan.cycleId,
                expectedAt = plan.expectedAt,
                expectedElapsedAt = plan.expectedElapsedAt,
                scheduledAt = now,
                scheduledElapsedAt = nowElapsed,
                mode = scheduledMode
            )
        )
        val result = ScheduleResult(
            cycleId = plan.cycleId,
            expectedAt = plan.expectedAt,
            expectedElapsedAt = plan.expectedElapsedAt,
            scheduledMode = scheduledMode,
            decision = plan.decision,
            stateCommitted = stateCommitted,
            exactFailure = exactFailure
        )
        recordScheduleResult(
            context = context,
            stage = "recovery_alarm",
            reason = reason,
            result = result,
            exactCapable = exactCapable,
            forceRequested = forceRequested,
            previous = previous,
            intervalMillis = INTERVAL_MILLIS,
            scheduledAt = now,
            scheduledElapsedAt = nowElapsed
        )
        if (scheduledMode == MODE_EXACT) {
            scheduleBackupLocked(
                context = context,
                now = now,
                nowElapsed = nowElapsed,
                createSuccessor = false,
                reason = "primary_$reason"
            )
        } else {
            cancelBackupLocked(context)
        }
        return result
    }

    private fun scheduleBackupLocked(
        context: Context,
        now: Long,
        nowElapsed: Long,
        createSuccessor: Boolean,
        reason: String
    ): ScheduleResult {
        val previous = readLane(context, backup = true)
        val plan = RecoveryAlarmSchedulePolicy.plan(
            tracked = previous.toTrackedSchedule(),
            nowMillis = now,
            nowElapsed = nowElapsed,
            intervalMillis = BACKUP_INTERVAL_MILLIS,
            desiredMode = MODE_INEXACT,
            createSuccessor = createSuccessor,
            newCycleId = UUID.randomUUID().toString(),
            futureDeadlineToleranceMillis =
                RECOVERY_ALARM_FUTURE_DEADLINE_TOLERANCE_MILLIS
        )
        context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            plan.expectedElapsedAt,
            backupPendingIntent(context)
        )
        val stateCommitted = writeLane(
            context = context,
            backup = true,
            state = LaneState(
                cycleId = plan.cycleId,
                expectedAt = plan.expectedAt,
                expectedElapsedAt = plan.expectedElapsedAt,
                scheduledAt = now,
                scheduledElapsedAt = nowElapsed,
                mode = MODE_INEXACT
            )
        )
        val result = ScheduleResult(
            cycleId = plan.cycleId,
            expectedAt = plan.expectedAt,
            expectedElapsedAt = plan.expectedElapsedAt,
            scheduledMode = MODE_INEXACT,
            decision = plan.decision,
            stateCommitted = stateCommitted,
            exactFailure = null
        )
        recordScheduleResult(
            context = context,
            stage = "recovery_alarm_backup",
            reason = reason,
            result = result,
            exactCapable = false,
            forceRequested = false,
            previous = previous,
            intervalMillis = BACKUP_INTERVAL_MILLIS,
            scheduledAt = now,
            scheduledElapsedAt = nowElapsed
        )
        return result
    }

    private fun recordScheduleResult(
        context: Context,
        stage: String,
        reason: String,
        result: ScheduleResult,
        exactCapable: Boolean,
        forceRequested: Boolean,
        previous: LaneState,
        intervalMillis: Long,
        scheduledAt: Long,
        scheduledElapsedAt: Long
    ) {
        val details = mapOf(
            "reason" to reason,
            "cycleId" to result.cycleId,
            "mode" to result.scheduledMode,
            "scheduleDecision" to result.decision.name,
            "deadlineReasserted" to
                (result.decision == RecoveryAlarmSchedulePolicy.Decision.REASSERT_CURRENT),
            "forceRequested" to forceRequested,
            "exactCapable" to exactCapable,
            "exactFailureClass" to result.exactFailure?.javaClass?.name,
            "exactFailureMessage" to result.exactFailure?.message,
            "stateCommitted" to result.stateCommitted,
            "previousCycleId" to previous.cycleId,
            "previousExpectedAt" to previous.expectedAt,
            "previousExpectedElapsedAt" to previous.expectedElapsedAt,
            "scheduledAt" to scheduledAt,
            "scheduledElapsedAt" to scheduledElapsedAt,
            "expectedAt" to result.expectedAt,
            "expectedElapsedAt" to result.expectedElapsedAt,
            "intervalMillis" to intervalMillis
        )
        if (!result.stateCommitted) {
            BridgeEventStore.recordDetailed(
                context,
                category = "lifecycle",
                stage = stage,
                outcome = "SCHEDULED_STATE_COMMIT_FAILED",
                summary = "系统唤醒已提交，但跨进程计划状态写入失败",
                details = details
            )
            return
        }
        BridgeEventStore.recordDetailedThrottled(
            context = context,
            category = "lifecycle",
            throttleKey = "${stage}_${result.scheduledMode}_${result.decision}",
            stage = stage,
            outcome = "SCHEDULED",
            summary = if (stage == "recovery_alarm_backup") {
                "后台恢复兜底检查已交给系统调度"
            } else if (result.scheduledMode == MODE_EXACT) {
                "精准唤醒检查已交给系统调度"
            } else {
                "精准唤醒权限不可用，已启用普通唤醒检查"
            },
            details = details,
            minIntervalMillis = 60 * 60_000L
        )
    }

    private fun recordScheduleFailure(
        context: Context,
        reason: String,
        exactCapable: Boolean,
        error: Throwable
    ) {
        BridgeEventStore.recordDetailed(
            context,
            "lifecycle",
            "recovery_alarm",
            "FAILED",
            "监听恢复检查调度失败：${error.javaClass.simpleName}",
            mapOf(
                "reason" to reason,
                "exactCapable" to exactCapable,
                "message" to error.message,
                "stackTrace" to error.stackTraceToString().take(8_000)
            )
        )
    }

    private fun readLane(context: Context, backup: Boolean): LaneState = if (backup) {
        LaneState(
            cycleId = stateString(context, KEY_BACKUP_CYCLE_ID),
            expectedAt = stateLong(context, KEY_BACKUP_NEXT_AT),
            expectedElapsedAt = stateLong(context, KEY_BACKUP_NEXT_ELAPSED_AT),
            scheduledAt = stateLong(context, KEY_BACKUP_SCHEDULED_AT),
            scheduledElapsedAt = stateLong(context, KEY_BACKUP_SCHEDULED_ELAPSED_AT),
            mode = MODE_INEXACT
        )
    } else {
        LaneState(
            cycleId = stateString(context, KEY_CYCLE_ID),
            expectedAt = stateLong(context, KEY_NEXT_AT),
            expectedElapsedAt = stateLong(context, KEY_NEXT_ELAPSED_AT),
            scheduledAt = stateLong(context, KEY_SCHEDULED_AT),
            scheduledElapsedAt = stateLong(context, KEY_SCHEDULED_ELAPSED_AT),
            mode = stateString(context, KEY_MODE) ?: MODE_INEXACT
        )
    }

    private fun LaneState.toTrackedSchedule(): RecoveryAlarmSchedulePolicy.TrackedSchedule? {
        val currentCycleId = cycleId?.takeIf { it.isNotBlank() } ?: return null
        return RecoveryAlarmSchedulePolicy.TrackedSchedule(
            cycleId = currentCycleId,
            expectedAt = expectedAt,
            expectedElapsedAt = expectedElapsedAt,
            scheduledElapsedAt = scheduledElapsedAt,
            mode = mode
        )
    }

    private fun writeLane(context: Context, backup: Boolean, state: LaneState): Boolean {
        val values = if (backup) {
            mapOf(
                stateKey(KEY_BACKUP_CYCLE_ID) to state.cycleId,
                stateKey(KEY_BACKUP_NEXT_AT) to state.expectedAt.toString(),
                stateKey(KEY_BACKUP_NEXT_ELAPSED_AT) to state.expectedElapsedAt.toString(),
                stateKey(KEY_BACKUP_SCHEDULED_AT) to state.scheduledAt.toString(),
                stateKey(KEY_BACKUP_SCHEDULED_ELAPSED_AT) to state.scheduledElapsedAt.toString()
            )
        } else {
            mapOf(
                stateKey(KEY_CYCLE_ID) to state.cycleId,
                stateKey(KEY_NEXT_AT) to state.expectedAt.toString(),
                stateKey(KEY_NEXT_ELAPSED_AT) to state.expectedElapsedAt.toString(),
                stateKey(KEY_SCHEDULED_AT) to state.scheduledAt.toString(),
                stateKey(KEY_SCHEDULED_ELAPSED_AT) to state.scheduledElapsedAt.toString(),
                stateKey(KEY_MODE) to state.mode
            )
        }
        return BridgeStateStore.putAll(context, values)
    }

    private fun cancelBackupLocked(context: Context) {
        runCatching {
            context.getSystemService(AlarmManager::class.java)
                .cancel(backupPendingIntent(context))
        }
        BridgeStateStore.putAll(
            context,
            mapOf(
                stateKey(KEY_BACKUP_CYCLE_ID) to null,
                stateKey(KEY_BACKUP_NEXT_AT) to null,
                stateKey(KEY_BACKUP_NEXT_ELAPSED_AT) to null,
                stateKey(KEY_BACKUP_SCHEDULED_AT) to null,
                stateKey(KEY_BACKUP_SCHEDULED_ELAPSED_AT) to null
            )
        )
    }

    private fun clearAllStateLocked(context: Context) {
        BridgeStateStore.putAll(
            context,
            persistedKeys.associate { stateKey(it) to null } +
                mapOf(stateKey(KEY_MIGRATED) to "1")
        )
        context.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun migrateLegacyStateLocked(context: Context) {
        if (BridgeStateStore.getBoolean(context, stateKey(KEY_MIGRATED)) == true) return
        val legacy = context.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
        val values = mutableMapOf<String, String?>()
        persistedKeys.forEach { key ->
            if (!legacy.contains(key)) return@forEach
            values[stateKey(key)] = when (key) {
                KEY_MODE, KEY_CYCLE_ID, KEY_BACKUP_CYCLE_ID -> legacy.getString(key, null)
                else -> legacy.getLong(key, 0L).toString()
            }
        }
        values[stateKey(KEY_MIGRATED)] = "1"
        val stateCommitted = BridgeStateStore.putAll(context, values)
        if (!stateCommitted) {
            // A migration bookkeeping failure must never prevent the AlarmManager reassertion
            // that follows. Keep the legacy snapshot intact so a later wake can retry it.
            runCatching {
                BridgeEventStore.recordDetailed(
                    context,
                    category = "lifecycle",
                    stage = "recovery_alarm_state_migration",
                    outcome = "STATE_COMMIT_FAILED_CONTINUING",
                    summary = "恢复闹钟旧状态迁移失败，本次仍继续提交系统唤醒",
                    details = mapOf(
                        "stateBackend" to "BRIDGE_STATE_STORE",
                        "legacyStateRetained" to true
                    )
                )
            }
            return
        }
        if (!legacy.edit().clear().commit()) {
            // The cross-process marker is already durable, so stale prefs can no longer become
            // authoritative. Cleanup is useful housekeeping, not a reason to lose this wake-up.
            runCatching {
                BridgeEventStore.recordDetailed(
                    context,
                    category = "lifecycle",
                    stage = "recovery_alarm_state_migration",
                    outcome = "LEGACY_CLEANUP_FAILED_CONTINUING",
                    summary = "恢复闹钟旧记录清理失败，但跨进程状态已生效",
                    details = mapOf(
                        "stateBackend" to "BRIDGE_STATE_STORE",
                        "legacyStateAuthoritative" to false
                    )
                )
            }
        }
    }

    private fun stateLong(context: Context, key: String): Long =
        BridgeStateStore.getLong(context, stateKey(key)) ?: 0L

    private fun stateString(context: Context, key: String): String? =
        BridgeStateStore.getString(context, stateKey(key))

    private fun stateKey(key: String): String = "$STATE_PREFIX$key"

    private fun primaryPendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        30_401,
        Intent(context, BridgeRecoveryReceiver::class.java)
            .setAction(BridgeRecoveryScheduler.ACTION_RECOVERY_ALARM),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun backupPendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        30_402,
        Intent(context, BridgeRecoveryReceiver::class.java)
            .setAction(BridgeRecoveryScheduler.ACTION_RECOVERY_BACKUP_ALARM),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

/** Pure scheduling policy used by both recovery lanes and exercised without Android framework. */
internal object RecoveryAlarmSchedulePolicy {
    enum class Decision {
        REASSERT_CURRENT,
        CREATE_NEW_CYCLE
    }

    data class TrackedSchedule(
        val cycleId: String,
        val expectedAt: Long,
        val expectedElapsedAt: Long,
        val scheduledElapsedAt: Long,
        val mode: String
    )

    data class Plan(
        val decision: Decision,
        val cycleId: String,
        val expectedAt: Long,
        val expectedElapsedAt: Long,
        val desiredMode: String
    )

    fun plan(
        tracked: TrackedSchedule?,
        nowMillis: Long,
        nowElapsed: Long,
        intervalMillis: Long,
        desiredMode: String,
        createSuccessor: Boolean,
        newCycleId: String,
        futureDeadlineToleranceMillis: Long =
            RECOVERY_ALARM_FUTURE_DEADLINE_TOLERANCE_MILLIS
    ): Plan {
        val trackedDeadlineIsUsable = tracked != null &&
            tracked.cycleId.isNotBlank() &&
            tracked.expectedElapsedAt > nowElapsed &&
            tracked.expectedElapsedAt <=
            nowElapsed + intervalMillis + futureDeadlineToleranceMillis &&
            tracked.scheduledElapsedAt in 1L..nowElapsed
        if (!createSuccessor && trackedDeadlineIsUsable) {
            val wallDeadline = tracked!!.expectedAt.takeIf { it > 0L }
                ?: nowMillis + (tracked.expectedElapsedAt - nowElapsed)
            return Plan(
                decision = Decision.REASSERT_CURRENT,
                cycleId = tracked.cycleId,
                expectedAt = wallDeadline,
                expectedElapsedAt = tracked.expectedElapsedAt,
                desiredMode = desiredMode
            )
        }
        return Plan(
            decision = Decision.CREATE_NEW_CYCLE,
            cycleId = newCycleId,
            expectedAt = nowMillis + intervalMillis,
            expectedElapsedAt = nowElapsed + intervalMillis,
            desiredMode = desiredMode
        )
    }
}

/** Separates delivery acceptance from the non-optional scheduling action it must perform. */
internal object RecoveryAlarmDeliveryTransitionPolicy {
    enum class Action {
        PREARM_SUCCESSOR,
        REASSERT_CURRENT
    }

    fun decide(assessment: RecoveryAlarmDeliveryPolicy.Assessment): Action =
        if (assessment.acceptRecoveryExecution) {
            Action.PREARM_SUCCESSOR
        } else {
            Action.REASSERT_CURRENT
        }
}

/**
 * Classifies AlarmManager delivery evidence without treating state observed after Android resumes
 * dispatch as proof that the entire delayed interval was healthy.
 */
internal object RecoveryAlarmDeliveryPolicy {
    private const val CYCLE_MISMATCH_EARLY_TOLERANCE_MILLIS = 60_000L

    data class Assessment(
        val outcome: String,
        val summary: String,
        val delayed: Boolean,
        val delayCalculationValid: Boolean,
        val impactAssessment: String,
        val historicalImpactMayHaveRecoveredBeforeAssessment: Boolean,
        val recordUnthrottled: Boolean,
        val acceptRecoveryExecution: Boolean
    )

    fun assess(
        expectedElapsedAt: Long,
        delayMillis: Long?,
        warningThresholdMillis: Long,
        currentImpactObserved: Boolean
    ): Assessment {
        if (expectedElapsedAt <= 0L || delayMillis == null) {
            return Assessment(
                outcome = "UNTRACKED",
                summary = "收到未记录计划时间的后台恢复唤醒",
                delayed = false,
                delayCalculationValid = false,
                impactAssessment = "UNKNOWN_SCHEDULE_NOT_TRACKED",
                historicalImpactMayHaveRecoveredBeforeAssessment = false,
                recordUnthrottled = true,
                acceptRecoveryExecution = true
            )
        }
        if (delayMillis < -CYCLE_MISMATCH_EARLY_TOLERANCE_MILLIS) {
            return Assessment(
                outcome = "CYCLE_MISMATCH_SUSPECTED",
                summary = "收到与当前记录周期不一致的后台恢复唤醒，无法判断延迟",
                delayed = false,
                delayCalculationValid = false,
                impactAssessment = "UNKNOWN_CYCLE_MISMATCH",
                historicalImpactMayHaveRecoveredBeforeAssessment = false,
                recordUnthrottled = true,
                acceptRecoveryExecution = false
            )
        }
        if (delayMillis > warningThresholdMillis && currentImpactObserved) {
            return Assessment(
                outcome = "DELAYED_WITH_CURRENT_IMPACT",
                summary = "后台恢复唤醒延迟，恢复时监听或数据仍异常",
                delayed = true,
                delayCalculationValid = true,
                impactAssessment = "CURRENT_IMPACT_OBSERVED_AT_DELIVERY",
                historicalImpactMayHaveRecoveredBeforeAssessment = false,
                recordUnthrottled = true,
                acceptRecoveryExecution = true
            )
        }
        if (delayMillis > warningThresholdMillis) {
            return Assessment(
                outcome = "DELAYED_IMPACT_UNKNOWN",
                summary = "后台恢复唤醒延迟；当前状态已恢复，无法判断延迟期间影响",
                delayed = true,
                delayCalculationValid = true,
                impactAssessment = "HISTORICAL_IMPACT_UNKNOWN_CURRENT_STATE_RECOVERED",
                historicalImpactMayHaveRecoveredBeforeAssessment = true,
                recordUnthrottled = true,
                acceptRecoveryExecution = true
            )
        }
        return Assessment(
            outcome = "ON_TIME",
            summary = "后台恢复唤醒按计划到达（健康采样）",
            delayed = false,
            delayCalculationValid = true,
            impactAssessment = "NOT_APPLICABLE_ON_TIME",
            historicalImpactMayHaveRecoveredBeforeAssessment = false,
            recordUnthrottled = false,
            acceptRecoveryExecution = true
        )
    }
}
