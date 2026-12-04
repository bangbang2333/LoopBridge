package com.sam.closedloop.notification

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import com.sam.closedloop.data.BridgeEventStore
import com.sam.closedloop.data.BridgeStateStore
import com.sam.closedloop.data.GlucoseSourceStore
import com.sam.closedloop.data.PrivacyConsentStore
import com.sam.closedloop.data.SiliconConnectionStore
import java.util.UUID

/**
 * One-shot, Android-owned watchdog for the next expected five-minute CGM notification update.
 *
 * The first deadline is derived from the glucose measurement timestamp, not from when a delayed
 * callback happened to reach LoopBridge. This alarm deliberately does not use allow-while-idle:
 * Android limits that facility to roughly one delivery per nine minutes, so the independent
 * ten-minute [BridgeRecoveryScheduler] alarm remains the honest deep-idle fallback.
 */
object BridgeCadenceRecoveryAlarm {
    const val ACTION_CADENCE_RECOVERY_ALARM =
        "com.sam.closedloop.action.BRIDGE_CADENCE_RECOVERY_ALARM"

    private const val LEGACY_PREFS = "bridge_cadence_recovery_alarm"
    private const val STATE_PREFIX = "alarm.cadence."
    private const val KEY_MIGRATED = "migrated_v2"
    private const val KEY_CYCLE_ID = "cycle_id"
    private const val KEY_SOURCE_PACKAGE = "source_package"
    private const val KEY_MEASURED_AT = "measured_at"
    private const val KEY_EXPECTED_AT = "expected_at"
    private const val KEY_EXPECTED_ELAPSED_AT = "expected_elapsed_at"
    private const val KEY_SCHEDULED_AT = "scheduled_at"
    private const val KEY_SCHEDULED_ELAPSED_AT = "scheduled_elapsed_at"
    private const val REQUEST_CODE = 30_403

    internal const val EXPECTED_READING_INTERVAL_MILLIS = 5 * 60_000L
    internal const val SOURCE_SETTLE_GRACE_MILLIS = 30_000L
    internal const val SILICON_DYNAMIC_HEALTH_SETTLE_GRACE_MILLIS = 75_000L
    internal const val ALARM_INTERVAL_MILLIS =
        EXPECTED_READING_INTERVAL_MILLIS + SOURCE_SETTLE_GRACE_MILLIS
    internal const val LONG_OUTAGE_THRESHOLD_MILLIS = 30 * 60_000L
    internal const val LONG_OUTAGE_RETRY_MILLIS = 15 * 60_000L
    internal const val MAX_MEASUREMENT_FUTURE_SKEW_MILLIS = 5 * 60_000L
    internal const val FUTURE_DEADLINE_TOLERANCE_MILLIS = 60_000L
    private const val MINIMUM_FUTURE_TRIGGER_MILLIS = 1_000L
    private const val EXTRA_CYCLE_ID = "cadence_cycle_id"
    private const val EXTRA_EXPECTED_AT = "cadence_expected_at"
    private const val EXTRA_EXPECTED_ELAPSED_AT = "cadence_expected_elapsed_at"
    private const val UNTRACKED_FALLBACK_IDENTITY = "state-commit-fallback"

    private val stateKeys = listOf(
        KEY_CYCLE_ID,
        KEY_SOURCE_PACKAGE,
        KEY_MEASURED_AT,
        KEY_EXPECTED_AT,
        KEY_EXPECTED_ELAPSED_AT,
        KEY_SCHEDULED_AT,
        KEY_SCHEDULED_ELAPSED_AT
    )

    internal fun normalRetryMillisFor(sourcePackage: String): Long =
        EXPECTED_READING_INTERVAL_MILLIS +
            if (sourcePackage == GlucoseSourceStore.SILICON_HEALTH_PACKAGE) {
                // 硅基动感健康 (guiji-health) only. This does not include 硅基轻享、
                // 硅基动感、欧姆龙动态, or any other configured source.
                SILICON_DYNAMIC_HEALTH_SETTLE_GRACE_MILLIS
            } else {
                SOURCE_SETTLE_GRACE_MILLIS
            }

    internal fun requiresSiliconDynamicHealthCycleReplacement(
        trackedSourcePackage: String?,
        selectedSourcePackage: String,
        trackedMeasuredAtMillis: Long = 0L,
        trackedExpectedAtMillis: Long = 0L
    ): Boolean {
        if (trackedSourcePackage == null) return false
        val target = GlucoseSourceStore.SILICON_HEALTH_PACKAGE
        val timingScopeChanged = trackedSourcePackage != selectedSourcePackage &&
            (trackedSourcePackage == target || selectedSourcePackage == target)
        val targetStillUsesSharedDeadline = trackedSourcePackage == target &&
            selectedSourcePackage == target &&
            trackedMeasuredAtMillis > 0L &&
            trackedExpectedAtMillis - trackedMeasuredAtMillis == ALARM_INTERVAL_MILLIS
        return timingScopeChanged || targetStillUsesSharedDeadline
    }

    private data class ScheduleResult(
        val state: CadenceRecoveryPolicy.TrackedCycle,
        val stateCommitted: Boolean,
        val exactRequested: Boolean,
        val exactScheduled: Boolean,
        val exactFailure: Throwable?,
        val scheduleReason: String
    )

    private data class AlarmSubmission(
        val exactScheduled: Boolean,
        val exactFailure: Throwable?
    )

    private data class DeliveryHandling(
        val decision: CadenceRecoveryPolicy.DeliveryDecision,
        val deliveredCycleId: String?,
        val deliveredExpectedAt: Long,
        val deliveredExpectedElapsedAt: Long,
        val currentBeforeDelivery: CadenceRecoveryPolicy.TrackedCycle?,
        val next: ScheduleResult
    )

    /**
     * Call only for a validated reading. The state machine still enforces strict monotonicity so
     * duplicate or older accepted cards can never move the watchdog deadline into the future.
     */
    fun scheduleAfterNewReading(
        context: Context,
        sourcePackage: String,
        measuredAtMillis: Long,
        observedAtMillis: Long,
        reason: String
    ) {
        val appContext = context.applicationContext
        if (!bootstrapAllowed(appContext) || !isNotificationListenerEnabled(appContext)) {
            cancel(appContext, "reading_gate_closed")
            return
        }
        val now = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        runCatching {
            BridgeAlarmStateLock.withLock(appContext) {
                migrateLegacyStateLocked(appContext)
                val current = readState(appContext)
                val plan = CadenceRecoveryPolicy.planForReading(
                    tracked = current,
                    sourcePackage = sourcePackage,
                    measuredAtMillis = measuredAtMillis,
                    nowMillis = now,
                    nowElapsed = nowElapsed,
                    intervalMillis = normalRetryMillisFor(sourcePackage),
                    minimumFutureTriggerMillis = MINIMUM_FUTURE_TRIGGER_MILLIS,
                    newCycleId = UUID.randomUUID().toString()
                )
                if (plan.decision != CadenceRecoveryPolicy.ReadingDecision.SCHEDULE_NEWER) {
                    BridgeEventStore.recordDetailedThrottled(
                        context = appContext,
                        category = "lifecycle",
                        throttleKey = "cadence_reading_${plan.decision}",
                        stage = "cadence_recovery_alarm",
                        outcome = plan.decision.name,
                        summary = "未用重复或无效读数推迟血糖节拍检查",
                        details = mapOf(
                            "reason" to reason,
                            "sourcePackage" to sourcePackage,
                            "measuredAt" to measuredAtMillis,
                            "observedAt" to observedAtMillis,
                            "trackedSourcePackage" to current?.sourcePackage,
                            "trackedMeasuredAt" to current?.measuredAtMillis,
                            "stateBackend" to "BRIDGE_STATE_STORE"
                        ),
                        minIntervalMillis = 30 * 60_000L
                    )
                    return@withLock
                }
                scheduleNewReadingLocked(
                    context = appContext,
                    previous = current,
                    plan = plan,
                    now = now,
                    nowElapsed = nowElapsed,
                    reason = reason,
                    observedAtMillis = observedAtMillis
                )
            }
        }.onFailure { error ->
            recordFailure(
                appContext,
                stage = "schedule_after_new_reading",
                error = error,
                details = mapOf(
                    "reason" to reason,
                    "sourcePackage" to sourcePackage,
                    "measuredAt" to measuredAtMillis,
                    "observedAt" to observedAtMillis
                )
            )
        }
    }

    fun restoreAfterListenerConnected(context: Context) {
        val appContext = context.applicationContext
        if (!bootstrapAllowed(appContext) || !isNotificationListenerEnabled(appContext)) return
        val now = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        runCatching {
            BridgeAlarmStateLock.withLock(appContext) {
                migrateLegacyStateLocked(appContext)
                val selectedPackage = GlucoseSourceStore.selectedPackageForOutput(appContext) ?: return@withLock
                val tracked = readState(appContext)
                val replaceSiliconDynamicHealthCycle =
                    requiresSiliconDynamicHealthCycleReplacement(
                        trackedSourcePackage = tracked?.sourcePackage,
                        selectedSourcePackage = selectedPackage,
                        trackedMeasuredAtMillis = tracked?.measuredAtMillis ?: 0L,
                        trackedExpectedAtMillis = tracked?.expectedAt ?: 0L
                    )
                val sourceChanged = tracked != null && tracked.sourcePackage != selectedPackage
                if (tracked != null && !sourceChanged && !replaceSiliconDynamicHealthCycle) {
                    reassertOrRetryLocked(
                        context = appContext,
                        tracked = tracked,
                        now = now,
                        nowElapsed = nowElapsed,
                        reason = "listener_connected_reassert"
                    )
                    return@withLock
                }
                val lastDataAt = SiliconConnectionStore.getLastDataTime(
                    appContext,
                    selectedPackage
                )
                val normalRetryMillis = normalRetryMillisFor(selectedPackage)
                val replaceLegacyTargetDeadline = tracked?.sourcePackage == selectedPackage &&
                    selectedPackage == GlucoseSourceStore.SILICON_HEALTH_PACKAGE
                val initial = if (replaceLegacyTargetDeadline) {
                    val plan = CadenceRecoveryPolicy.planForReading(
                        tracked = null,
                        sourcePackage = selectedPackage,
                        measuredAtMillis = checkNotNull(tracked).measuredAtMillis,
                        nowMillis = now,
                        nowElapsed = nowElapsed,
                        intervalMillis = normalRetryMillis,
                        minimumFutureTriggerMillis = MINIMUM_FUTURE_TRIGGER_MILLIS,
                        newCycleId = UUID.randomUUID().toString()
                    )
                    CadenceRecoveryPolicy.TrackedCycle(
                        cycleId = plan.cycleId,
                        sourcePackage = plan.sourcePackage,
                        measuredAtMillis = plan.measuredAtMillis,
                        expectedAt = plan.expectedAt,
                        expectedElapsedAt = plan.expectedElapsedAt,
                        scheduledElapsedAt = nowElapsed
                    )
                } else if (sourceChanged) {
                    CadenceRecoveryPolicy.TrackedCycle(
                        cycleId = UUID.randomUUID().toString(),
                        sourcePackage = selectedPackage,
                        measuredAtMillis = lastDataAt.coerceAtLeast(0L),
                        expectedAt = now + normalRetryMillis,
                        expectedElapsedAt = nowElapsed + normalRetryMillis,
                        scheduledElapsedAt = nowElapsed
                    )
                } else {
                    CadenceRecoveryPolicy.bootstrapCycle(
                        sourcePackage = selectedPackage,
                        measuredAtMillis = lastDataAt,
                        nowMillis = now,
                        nowElapsed = nowElapsed,
                        normalRetryMillis = normalRetryMillis,
                        longOutageThresholdMillis = LONG_OUTAGE_THRESHOLD_MILLIS,
                        longOutageRetryMillis = LONG_OUTAGE_RETRY_MILLIS,
                        newCycleId = UUID.randomUUID().toString()
                    )
                }
                scheduleTrackedLocked(
                    context = appContext,
                    previous = tracked,
                    next = initial,
                    now = now,
                    nowElapsed = nowElapsed,
                    reason = if (sourceChanged && !replaceSiliconDynamicHealthCycle) {
                        "selected_source_changed"
                    } else if (!replaceSiliconDynamicHealthCycle) {
                        "listener_connected_bootstrap"
                    } else if (replaceLegacyTargetDeadline) {
                        "silicon_dynamic_health_timing_upgrade"
                    } else {
                        "silicon_dynamic_health_timing_scope_changed"
                    }
                )
            }
        }.onFailure { error ->
            recordFailure(appContext, "listener_connected_restore", error)
        }
    }

    fun onAlarm(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        if (!bootstrapAllowed(appContext) || !isNotificationListenerEnabled(appContext)) {
            cancel(appContext, "delivery_gate_closed")
            return
        }
        val now = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        val deliveredCycleId = intent.getStringExtra(EXTRA_CYCLE_ID)
            ?: intent.data?.lastPathSegment
        val deliveredExpectedAt = intent.getLongExtra(EXTRA_EXPECTED_AT, 0L)
        val deliveredExpectedElapsedAt = intent.getLongExtra(EXTRA_EXPECTED_ELAPSED_AT, 0L)
        val handlingResult = runCatching {
            BridgeAlarmStateLock.withLock(appContext) {
                migrateLegacyStateLocked(appContext)
                val tracked = readState(appContext)
                val decision = CadenceRecoveryPolicy.classifyDelivery(
                    trackedCycleId = tracked?.cycleId,
                    deliveredCycleId = deliveredCycleId
                )
                val base = tracked ?: run {
                    val selectedPackage = GlucoseSourceStore.selectedPackage(appContext)
                    CadenceRecoveryPolicy.bootstrapCycle(
                        sourcePackage = selectedPackage,
                        measuredAtMillis = SiliconConnectionStore.getLastDataTime(
                            appContext,
                            selectedPackage
                        ),
                        nowMillis = now,
                        nowElapsed = nowElapsed,
                        normalRetryMillis = normalRetryMillisFor(selectedPackage),
                        longOutageThresholdMillis = LONG_OUTAGE_THRESHOLD_MILLIS,
                        longOutageRetryMillis = LONG_OUTAGE_RETRY_MILLIS,
                        newCycleId = deliveredCycleId ?: UUID.randomUUID().toString()
                    )
                }
                val next = reassertOrRetryLocked(
                    context = appContext,
                    tracked = base,
                    now = now,
                    nowElapsed = nowElapsed,
                    reason = if (decision == CadenceRecoveryPolicy.DeliveryDecision.STALE) {
                        "stale_delivery_current_cycle_reassert"
                    } else {
                        "delivery_prearm_retry"
                    }
                )
                DeliveryHandling(
                    decision = decision,
                    deliveredCycleId = deliveredCycleId,
                    deliveredExpectedAt = deliveredExpectedAt,
                    deliveredExpectedElapsedAt = deliveredExpectedElapsedAt,
                    currentBeforeDelivery = tracked,
                    next = next
                )
            }
        }
        if (handlingResult.isFailure) {
            recordFailure(
                appContext,
                stage = "delivery_prearm",
                error = handlingResult.exceptionOrNull()!!,
                details = mapOf(
                    "deliveredCycleId" to deliveredCycleId,
                    "deliveredExpectedAt" to deliveredExpectedAt,
                    "deliveredExpectedElapsedAt" to deliveredExpectedElapsedAt,
                    "firedAt" to now,
                    "firedElapsedAt" to nowElapsed,
                    "sourceRescanRequestedAfterPrearmFailure" to true
                )
            )
            requestBridgeRescan(appContext)
            return
        }

        val handling = handlingResult.getOrThrow()
        val current = handling.currentBeforeDelivery
        val lastDataAt = current?.measuredAtMillis?.takeIf { it > 0L }
            ?: SiliconConnectionStore.getLastDataTime(appContext)
        val lastDataAgeMillis = lastDataAt.takeIf { it > 0L }?.let {
            (now - it).coerceAtLeast(0L)
        }
        BridgeEventStore.recordDetailed(
            context = appContext,
            category = "lifecycle",
            stage = "cadence_recovery_alarm_delivery",
            outcome = when (handling.decision) {
                CadenceRecoveryPolicy.DeliveryDecision.CURRENT -> "SOURCE_RESCAN_REQUESTED"
                CadenceRecoveryPolicy.DeliveryDecision.UNTRACKED ->
                    "UNTRACKED_SOURCE_RESCAN_REQUESTED"
                CadenceRecoveryPolicy.DeliveryDecision.STALE ->
                    "STALE_DELIVERY_CURRENT_CYCLE_REASSERTED_RESCAN_REQUESTED"
            },
            summary = if (handling.decision == CadenceRecoveryPolicy.DeliveryDecision.STALE) {
                "旧节拍唤醒未覆盖当前周期，已重新确认当前计划并读取当前通知"
            } else {
                "血糖节拍超时，已请求重新读取当前通知"
            },
            details = mapOf(
                "deliveredCycleId" to handling.deliveredCycleId,
                "trackedCycleId" to current?.cycleId,
                "deliveryDecision" to handling.decision.name,
                "deliveredExpectedAt" to handling.deliveredExpectedAt,
                "deliveredExpectedElapsedAt" to handling.deliveredExpectedElapsedAt,
                "firedAt" to now,
                "firedElapsedAt" to nowElapsed,
                "deliveryDelayMillis" to handling.deliveredExpectedElapsedAt.takeIf { it > 0L }
                    ?.let { nowElapsed - it },
                "sourcePackage" to current?.sourcePackage,
                "lastDataAt" to lastDataAt.takeIf { it > 0L },
                "lastDataAgeMillis" to lastDataAgeMillis,
                "nextCycleId" to handling.next.state.cycleId,
                "nextExpectedAt" to handling.next.state.expectedAt,
                "nextExpectedElapsedAt" to handling.next.state.expectedElapsedAt,
                "nextStateCommitted" to handling.next.stateCommitted,
                "sourceRescanRequested" to true,
                "allowWhileIdle" to false,
                "deepIdleFallbackIntervalMillis" to RECOVERY_EXACT_ALARM_INTERVAL_MILLIS,
                "stateBackend" to "BRIDGE_STATE_STORE"
            )
        )
        // A stale generation must never mutate the newer cycle, but the OS wake-up is still a
        // valuable chance to perform an idempotent read of the currently selected notification.
        requestBridgeRescan(appContext)
    }

    fun cancel(context: Context, reason: String = "explicit_cancel") {
        val appContext = context.applicationContext
        runCatching {
            BridgeAlarmStateLock.withLock(appContext) {
                migrateLegacyStateLocked(appContext)
                val current = readState(appContext)
                val alarmManager = appContext.getSystemService(AlarmManager::class.java)
                current?.let { alarmManager.cancel(pendingIntent(appContext, it)) }
                alarmManager.cancel(untrackedFallbackPendingIntent(appContext))
                alarmManager.cancel(legacyPendingIntent(appContext))
                clearStateLocked(appContext)
                BridgeEventStore.recordDetailedThrottled(
                    context = appContext,
                    category = "lifecycle",
                    throttleKey = "cadence_recovery_cancel_$reason",
                    stage = "cadence_recovery_alarm",
                    outcome = "CANCELLED",
                    summary = "血糖节拍检查已取消",
                    details = mapOf(
                        "reason" to reason,
                        "cycleId" to current?.cycleId,
                        "expectedAt" to current?.expectedAt
                    ),
                    minIntervalMillis = 30 * 60_000L
                )
            }
        }.onFailure { error ->
            recordFailure(appContext, "cancel", error, mapOf("reason" to reason))
        }
    }

    private fun scheduleNewReadingLocked(
        context: Context,
        previous: CadenceRecoveryPolicy.TrackedCycle?,
        plan: CadenceRecoveryPolicy.ReadingPlan,
        now: Long,
        nowElapsed: Long,
        reason: String,
        observedAtMillis: Long
    ): ScheduleResult {
        val next = CadenceRecoveryPolicy.TrackedCycle(
            cycleId = plan.cycleId,
            sourcePackage = plan.sourcePackage,
            measuredAtMillis = plan.measuredAtMillis,
            expectedAt = plan.expectedAt,
            expectedElapsedAt = plan.expectedElapsedAt,
            scheduledElapsedAt = nowElapsed
        )
        return scheduleTrackedLocked(
            context = context,
            previous = previous,
            next = next,
            now = now,
            nowElapsed = nowElapsed,
            reason = reason,
            extraDetails = mapOf(
                "observedAt" to observedAtMillis,
                "measurementToObservationDelayMillis" to
                    (observedAtMillis - plan.measuredAtMillis),
                "measurementDeadlineAlreadyPassed" to plan.measurementDeadlineAlreadyPassed,
                "readingDecision" to plan.decision.name
            )
        )
    }

    private fun reassertOrRetryLocked(
        context: Context,
        tracked: CadenceRecoveryPolicy.TrackedCycle,
        now: Long,
        nowElapsed: Long,
        reason: String
    ): ScheduleResult {
        val next = CadenceRecoveryPolicy.planRetryOrReassert(
            tracked = tracked,
            nowMillis = now,
            nowElapsed = nowElapsed,
            normalRetryMillis = normalRetryMillisFor(tracked.sourcePackage),
            longOutageThresholdMillis = LONG_OUTAGE_THRESHOLD_MILLIS,
            longOutageRetryMillis = LONG_OUTAGE_RETRY_MILLIS
        )
        return scheduleTrackedLocked(
            context = context,
            previous = tracked,
            next = next,
            now = now,
            nowElapsed = nowElapsed,
            reason = reason,
            extraDetails = mapOf(
                "deadlineReasserted" to (next.expectedElapsedAt == tracked.expectedElapsedAt),
                "longOutageCadence" to
                    (next.expectedAt - now == LONG_OUTAGE_RETRY_MILLIS)
            )
        )
    }

    private fun scheduleTrackedLocked(
        context: Context,
        previous: CadenceRecoveryPolicy.TrackedCycle?,
        next: CadenceRecoveryPolicy.TrackedCycle,
        now: Long,
        nowElapsed: Long,
        reason: String,
        extraDetails: Map<String, Any?> = emptyMap()
    ): ScheduleResult {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        val exactRequested = BridgeRecoveryScheduler.canScheduleExactRecovery(context)
        val submission = submitAlarm(
            alarmManager = alarmManager,
            expectedElapsedAt = next.expectedElapsedAt,
            operation = pendingIntent(context, next),
            exactRequested = exactRequested
        )
        val exactScheduled = submission.exactScheduled
        val exactFailure = submission.exactFailure
        val stateCommitted = writeState(context, next, now)
        var commitFailureDisposition: String? = null
        var attemptedAlarmRetained = false
        var previousAlarmReasserted = false
        var previousReassertedState: CadenceRecoveryPolicy.TrackedCycle? = null
        var previousReassertExactScheduled: Boolean? = null
        var previousReassertExactFailure: Throwable? = null
        var previousReassertFailure: Throwable? = null
        var attemptedAlarmCancelFailure: Throwable? = null
        var supersededPreviousAlarmCancelFailure: Throwable? = null
        var untrackedFallbackScheduled = false
        var untrackedFallbackExactScheduled: Boolean? = null
        var untrackedFallbackExactFailure: Throwable? = null
        var untrackedFallbackScheduleFailure: Throwable? = null
        var staleUntrackedFallbackCancelFailure: Throwable? = null
        if (stateCommitted) {
            // A successfully tracked cycle supersedes the single stable untracked fallback. Its
            // fixed PendingIntent identity prevents repeated state failures from accumulating.
            staleUntrackedFallbackCancelFailure = runCatching {
                alarmManager.cancel(untrackedFallbackPendingIntent(context))
            }.exceptionOrNull()
            if (previous != null && previous.cycleId != next.cycleId) {
                alarmManager.cancel(pendingIntent(context, previous))
            }
        }
        if (!stateCommitted) {
            val maximumFutureLeadMillis = maxOf(
                normalRetryMillisFor(next.sourcePackage),
                LONG_OUTAGE_RETRY_MILLIS
            ) + MAX_MEASUREMENT_FUTURE_SKEW_MILLIS + FUTURE_DEADLINE_TOLERANCE_MILLIS
            when (CadenceStateCommitFailurePolicy.decide(
                previous = previous,
                attempted = next,
                nowElapsed = nowElapsed,
                maximumFutureLeadMillis = maximumFutureLeadMillis
            )) {
                CadenceStateCommitFailurePolicy.Action.REASSERT_PREVIOUS_WAKE -> {
                    val trustedPrevious = checkNotNull(previous)
                    val reassertedState = CadenceRecoveryPolicy.planRetryOrReassert(
                        tracked = trustedPrevious,
                        nowMillis = now,
                        nowElapsed = nowElapsed,
                        normalRetryMillis = normalRetryMillisFor(
                            trustedPrevious.sourcePackage
                        ),
                        longOutageThresholdMillis = LONG_OUTAGE_THRESHOLD_MILLIS,
                        longOutageRetryMillis = LONG_OUTAGE_RETRY_MILLIS
                    )
                    previousReassertedState = reassertedState
                    val reassertion = runCatching {
                        submitAlarm(
                            alarmManager = alarmManager,
                            expectedElapsedAt = reassertedState.expectedElapsedAt,
                            operation = pendingIntent(context, reassertedState),
                            exactRequested = exactRequested
                        )
                    }
                    val reassertSubmission = reassertion.getOrNull()
                    previousReassertExactScheduled = reassertSubmission?.exactScheduled
                    previousReassertExactFailure = reassertSubmission?.exactFailure
                    previousReassertFailure = reassertion.exceptionOrNull()
                    if (reassertSubmission != null) {
                        previousAlarmReasserted = true
                        attemptedAlarmCancelFailure = runCatching {
                            alarmManager.cancel(pendingIntent(context, next))
                        }.exceptionOrNull()
                        attemptedAlarmRetained = attemptedAlarmCancelFailure != null
                        commitFailureDisposition = if (attemptedAlarmRetained) {
                            "PREVIOUS_ALARM_REASSERTED_ATTEMPTED_CANCEL_FAILED"
                        } else {
                            "PREVIOUS_ALARM_REASSERTED"
                        }
                    } else {
                        // The attempted alarm was already accepted by AlarmManager. Never cancel
                        // that only known wake-up when restoring the tracked predecessor fails.
                        attemptedAlarmRetained = true
                        commitFailureDisposition =
                            "ATTEMPTED_ALARM_RETAINED_PREVIOUS_REASSERT_FAILED"
                    }
                }
                CadenceStateCommitFailurePolicy.Action.RETAIN_ATTEMPTED_WAKE -> {
                    if (previous?.cycleId == next.cycleId) {
                        // This set operation already replaced the same PI identity, so retaining it
                        // cannot accumulate alarms even while storage remains unavailable.
                        attemptedAlarmRetained = true
                        commitFailureDisposition = "ATTEMPTED_ALARM_RETAINED_SAME_CYCLE"
                    } else {
                        // Convert a new untracked generation to one stable PI identity. Repeated
                        // storage failures then replace this fallback instead of creating a lane
                        // per listener reconnect or accepted reading.
                        val fallback = runCatching {
                            submitAlarm(
                                alarmManager = alarmManager,
                                expectedElapsedAt = next.expectedElapsedAt,
                                operation = untrackedFallbackPendingIntent(context, next),
                                exactRequested = exactRequested
                            )
                        }
                        val fallbackSubmission = fallback.getOrNull()
                        untrackedFallbackExactScheduled = fallbackSubmission?.exactScheduled
                        untrackedFallbackExactFailure = fallbackSubmission?.exactFailure
                        untrackedFallbackScheduleFailure = fallback.exceptionOrNull()
                        if (fallbackSubmission != null) {
                            untrackedFallbackScheduled = true
                            attemptedAlarmCancelFailure = runCatching {
                                alarmManager.cancel(pendingIntent(context, next))
                            }.exceptionOrNull()
                            attemptedAlarmRetained = attemptedAlarmCancelFailure != null
                            commitFailureDisposition = if (attemptedAlarmRetained) {
                                "UNTRACKED_FALLBACK_SCHEDULED_ATTEMPTED_CANCEL_FAILED"
                            } else {
                                "UNTRACKED_FALLBACK_SCHEDULED"
                            }
                            // A different but incomplete/corrupt predecessor is not authoritative.
                            // Remove its known PI only after the stable fallback is safely in place.
                            if (previous != null) {
                                supersededPreviousAlarmCancelFailure = runCatching {
                                    alarmManager.cancel(pendingIntent(context, previous))
                                }.exceptionOrNull()
                            }
                        } else {
                            // The unique attempted PI was already accepted. Keep it if conversion to
                            // the stable fallback fails; losing deduplication is safer than no wake.
                            attemptedAlarmRetained = true
                            commitFailureDisposition =
                                "ATTEMPTED_ALARM_RETAINED_FALLBACK_SCHEDULE_FAILED"
                        }
                    }
                }
            }
        }
        val result = ScheduleResult(
            state = next,
            stateCommitted = stateCommitted,
            exactRequested = exactRequested,
            exactScheduled = exactScheduled,
            exactFailure = exactFailure,
            scheduleReason = reason
        )
        val details = mapOf(
            "reason" to reason,
            "cycleId" to next.cycleId,
            "sourcePackage" to next.sourcePackage,
            "measuredAt" to next.measuredAtMillis.takeIf { it > 0L },
            "lastDataAgeMillis" to next.measuredAtMillis.takeIf { it > 0L }
                ?.let { (now - it).coerceAtLeast(0L) },
            "scheduledAt" to now,
            "scheduledElapsedAt" to nowElapsed,
            "expectedAt" to next.expectedAt,
            "expectedElapsedAt" to next.expectedElapsedAt,
            "exactRequested" to exactRequested,
            "exactScheduled" to exactScheduled,
            "exactFailureClass" to exactFailure?.javaClass?.name,
            "exactFailureMessage" to exactFailure?.message,
            "alarmApi" to if (exactScheduled) "SET_EXACT" else "SET",
            "allowWhileIdle" to false,
            "dozeMayDeferDelivery" to true,
            "deepIdleFallbackIntervalMillis" to RECOVERY_EXACT_ALARM_INTERVAL_MILLIS,
            "stateCommitted" to stateCommitted,
            "stateBackend" to "BRIDGE_STATE_STORE",
            "previousCycleId" to previous?.cycleId,
            "previousExpectedAt" to previous?.expectedAt,
            "stateCommitFailureDisposition" to commitFailureDisposition,
            "attemptedAlarmRetained" to attemptedAlarmRetained,
            "previousAlarmReasserted" to previousAlarmReasserted,
            "previousReassertedExpectedAt" to previousReassertedState?.expectedAt,
            "previousReassertedExpectedElapsedAt" to
                previousReassertedState?.expectedElapsedAt,
            "previousReassertExactScheduled" to previousReassertExactScheduled,
            "previousReassertExactFailureClass" to
                previousReassertExactFailure?.javaClass?.name,
            "previousReassertFailureClass" to previousReassertFailure?.javaClass?.name,
            "attemptedAlarmCancelFailureClass" to
                attemptedAlarmCancelFailure?.javaClass?.name,
            "supersededPreviousAlarmCancelFailureClass" to
                supersededPreviousAlarmCancelFailure?.javaClass?.name,
            "untrackedFallbackScheduled" to untrackedFallbackScheduled,
            "untrackedFallbackExactScheduled" to untrackedFallbackExactScheduled,
            "untrackedFallbackExactFailureClass" to
                untrackedFallbackExactFailure?.javaClass?.name,
            "untrackedFallbackScheduleFailureClass" to
                untrackedFallbackScheduleFailure?.javaClass?.name,
            "staleUntrackedFallbackCancelFailureClass" to
                staleUntrackedFallbackCancelFailure?.javaClass?.name
        ) + extraDetails
        if (!stateCommitted) {
            val previousOnly = previousAlarmReasserted && !attemptedAlarmRetained
            val bothRetained = previousAlarmReasserted && attemptedAlarmRetained
            BridgeEventStore.recordDetailed(
                context,
                category = "lifecycle",
                stage = "cadence_recovery_alarm",
                outcome = when {
                    previousOnly -> "SCHEDULE_STATE_COMMIT_FAILED_PREVIOUS_REASSERTED"
                    bothRetained ->
                        "SCHEDULE_STATE_COMMIT_FAILED_PREVIOUS_REASSERTED_NEW_RETAINED"
                    else -> "SCHEDULE_STATE_COMMIT_FAILED_NEW_RETAINED"
                },
                summary = when {
                    previousOnly -> "血糖节拍状态写入失败，已重新提交可信旧周期"
                    bothRetained -> "血糖节拍状态写入失败，旧周期已重提且新唤醒取消失败"
                    else -> "血糖节拍状态写入失败，已保留可触发重建的系统唤醒"
                },
                details = details
            )
        } else {
            BridgeEventStore.recordDetailedThrottled(
                context = context,
                category = "lifecycle",
                throttleKey = "cadence_recovery_scheduled_$reason",
                stage = "cadence_recovery_alarm",
                outcome = "SCHEDULED",
                summary = "血糖节拍检查已交给系统调度",
                details = details,
                minIntervalMillis = 30 * 60_000L
            )
        }
        return result
    }

    /** Submits exactly one identity; callers decide only after success which superseded PI to drop. */
    private fun submitAlarm(
        alarmManager: AlarmManager,
        expectedElapsedAt: Long,
        operation: PendingIntent,
        exactRequested: Boolean
    ): AlarmSubmission {
        var exactScheduled = false
        var exactFailure: Throwable? = null
        if (exactRequested) {
            runCatching {
                alarmManager.setExact(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    expectedElapsedAt,
                    operation
                )
            }.onSuccess {
                exactScheduled = true
            }.onFailure {
                exactFailure = it
            }
        }
        if (!exactScheduled) {
            alarmManager.set(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                expectedElapsedAt,
                operation
            )
        }
        return AlarmSubmission(exactScheduled, exactFailure)
    }

    private fun requestBridgeRescan(context: Context) {
        runCatching {
            context.sendBroadcast(
                Intent(context, GlucoseSourceChangedReceiver::class.java)
                    .putExtra(
                        SourceEventCore.EXTRA_REASON,
                        SourceEventCore.REASON_CADENCE_WATCHDOG
                    )
            )
        }.onFailure { error ->
            recordFailure(context, "bridge_rescan", error)
        }
        runCatching {
            RuntimeService.start(context, SourceEventCore.REASON_CADENCE_WATCHDOG)
        }.onFailure { error ->
            recordFailure(context, "runtime_start", error)
        }
    }

    private fun readState(context: Context): CadenceRecoveryPolicy.TrackedCycle? {
        val cycleId = stateString(context, KEY_CYCLE_ID)?.takeIf { it.isNotBlank() } ?: return null
        return CadenceRecoveryPolicy.TrackedCycle(
            cycleId = cycleId,
            sourcePackage = stateString(context, KEY_SOURCE_PACKAGE).orEmpty(),
            measuredAtMillis = stateLong(context, KEY_MEASURED_AT),
            expectedAt = stateLong(context, KEY_EXPECTED_AT),
            expectedElapsedAt = stateLong(context, KEY_EXPECTED_ELAPSED_AT),
            scheduledElapsedAt = stateLong(context, KEY_SCHEDULED_ELAPSED_AT)
        )
    }

    private fun writeState(
        context: Context,
        state: CadenceRecoveryPolicy.TrackedCycle,
        scheduledAt: Long
    ): Boolean = BridgeStateStore.putAll(
        context,
        mapOf(
            stateKey(KEY_CYCLE_ID) to state.cycleId,
            stateKey(KEY_SOURCE_PACKAGE) to state.sourcePackage,
            stateKey(KEY_MEASURED_AT) to state.measuredAtMillis.toString(),
            stateKey(KEY_EXPECTED_AT) to state.expectedAt.toString(),
            stateKey(KEY_EXPECTED_ELAPSED_AT) to state.expectedElapsedAt.toString(),
            stateKey(KEY_SCHEDULED_AT) to scheduledAt.toString(),
            stateKey(KEY_SCHEDULED_ELAPSED_AT) to state.scheduledElapsedAt.toString()
        )
    )

    private fun clearStateLocked(context: Context) {
        BridgeStateStore.putAll(
            context,
            stateKeys.associate { stateKey(it) to null } + mapOf(stateKey(KEY_MIGRATED) to "1")
        )
    }

    /** Current dirty-build prefs are cancelled once; they never remain a cross-process authority. */
    private fun migrateLegacyStateLocked(context: Context) {
        if (BridgeStateStore.getBoolean(context, stateKey(KEY_MIGRATED)) == true) return
        val stateCommitted = BridgeStateStore.putAll(
            context,
            mapOf(stateKey(KEY_MIGRATED) to "1")
        )
        if (!stateCommitted) {
            // Keep the legacy alarm and prefs available for a later retry, but do not block this
            // invocation from submitting a fresh tracked watchdog below.
            runCatching {
                BridgeEventStore.recordDetailed(
                    context,
                    category = "lifecycle",
                    stage = "cadence_recovery_alarm_migration",
                    outcome = "STATE_COMMIT_FAILED_CONTINUING",
                    summary = "血糖节拍旧状态迁移失败，本次仍继续提交系统唤醒",
                    details = mapOf(
                        "stateBackend" to "BRIDGE_STATE_STORE",
                        "legacyAlarmRetained" to true,
                        "legacyStateRetained" to true
                    )
                )
            }
            return
        }
        context.getSystemService(AlarmManager::class.java).cancel(legacyPendingIntent(context))
        val legacyCleared = context.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        if (!legacyCleared) {
            runCatching {
                BridgeEventStore.recordDetailed(
                    context,
                    category = "lifecycle",
                    stage = "cadence_recovery_alarm_migration",
                    outcome = "LEGACY_CLEANUP_FAILED_CONTINUING",
                    summary = "血糖节拍旧记录清理失败，但跨进程状态已生效",
                    details = mapOf(
                        "stateBackend" to "BRIDGE_STATE_STORE",
                        "legacyAlarmCancelled" to true,
                        "legacyStateAuthoritative" to false
                    )
                )
            }
        }
    }

    private fun recordFailure(
        context: Context,
        stage: String,
        error: Throwable,
        details: Map<String, Any?> = emptyMap()
    ) {
        BridgeEventStore.recordDetailed(
            context = context,
            category = "lifecycle",
            stage = "cadence_recovery_alarm",
            outcome = "FAILED",
            summary = "血糖节拍恢复失败：${error.javaClass.simpleName}",
            details = details + mapOf(
                "failureStage" to stage,
                "errorClass" to error.javaClass.name,
                "message" to error.message,
                "stackTrace" to error.stackTraceToString().take(8_000),
                "stateBackend" to "BRIDGE_STATE_STORE"
            )
        )
    }

    private fun pendingIntent(
        context: Context,
        state: CadenceRecoveryPolicy.TrackedCycle
    ): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, BridgeRecoveryReceiver::class.java)
            .setAction(ACTION_CADENCE_RECOVERY_ALARM)
            .setData(cycleUri(state.cycleId))
            .putExtra(EXTRA_CYCLE_ID, state.cycleId)
            .putExtra(EXTRA_EXPECTED_AT, state.expectedAt)
            .putExtra(EXTRA_EXPECTED_ELAPSED_AT, state.expectedElapsedAt),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /**
     * Stable identity used only when AlarmManager accepted a wake whose state transaction failed.
     * Optional extras make the delivery observable; identity remains constant so retries replace.
     */
    private fun untrackedFallbackPendingIntent(
        context: Context,
        state: CadenceRecoveryPolicy.TrackedCycle? = null
    ): PendingIntent {
        val intent = Intent(context, BridgeRecoveryReceiver::class.java)
            .setAction(ACTION_CADENCE_RECOVERY_ALARM)
            .setData(cycleUri(UNTRACKED_FALLBACK_IDENTITY))
        if (state != null) {
            intent.putExtra(EXTRA_CYCLE_ID, state.cycleId)
                .putExtra(EXTRA_EXPECTED_AT, state.expectedAt)
                .putExtra(EXTRA_EXPECTED_ELAPSED_AT, state.expectedElapsedAt)
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun legacyPendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, BridgeRecoveryReceiver::class.java)
            .setAction(ACTION_CADENCE_RECOVERY_ALARM),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun cycleUri(cycleId: String): Uri = Uri.Builder()
        .scheme("loopbridge")
        .authority("cadence-recovery")
        .appendPath(cycleId)
        .build()

    private fun stateLong(context: Context, key: String): Long =
        BridgeStateStore.getLong(context, stateKey(key)) ?: 0L

    private fun stateString(context: Context, key: String): String? =
        BridgeStateStore.getString(context, stateKey(key))

    private fun stateKey(key: String): String = "$STATE_PREFIX$key"

    private fun bootstrapAllowed(context: Context): Boolean =
        PrivacyConsentStore.isAccepted(context) &&
            GlucoseSourceStore.selectedPackageForOutput(context) != null
}

/** Pure cadence state machine; Android plumbing only executes the returned plans. */
internal object CadenceRecoveryPolicy {
    enum class ReadingDecision {
        SCHEDULE_NEWER,
        IGNORE_NOT_NEWER,
        REJECT_INVALID
    }

    enum class DeliveryDecision {
        CURRENT,
        STALE,
        UNTRACKED
    }

    data class TrackedCycle(
        val cycleId: String,
        val sourcePackage: String,
        val measuredAtMillis: Long,
        val expectedAt: Long,
        val expectedElapsedAt: Long,
        val scheduledElapsedAt: Long
    )

    data class ReadingPlan(
        val decision: ReadingDecision,
        val cycleId: String,
        val sourcePackage: String,
        val measuredAtMillis: Long,
        val expectedAt: Long,
        val expectedElapsedAt: Long,
        val measurementDeadlineAlreadyPassed: Boolean
    )

    fun planForReading(
        tracked: TrackedCycle?,
        sourcePackage: String,
        measuredAtMillis: Long,
        nowMillis: Long,
        nowElapsed: Long,
        intervalMillis: Long,
        minimumFutureTriggerMillis: Long,
        newCycleId: String
    ): ReadingPlan {
        if (sourcePackage.isBlank() || measuredAtMillis <= 0L || newCycleId.isBlank()) {
            return ReadingPlan(
                decision = ReadingDecision.REJECT_INVALID,
                cycleId = tracked?.cycleId.orEmpty(),
                sourcePackage = sourcePackage,
                measuredAtMillis = measuredAtMillis,
                expectedAt = 0L,
                expectedElapsedAt = 0L,
                measurementDeadlineAlreadyPassed = false
            )
        }
        if (tracked != null &&
            tracked.sourcePackage == sourcePackage &&
            measuredAtMillis <= tracked.measuredAtMillis
        ) {
            return ReadingPlan(
                decision = ReadingDecision.IGNORE_NOT_NEWER,
                cycleId = tracked.cycleId,
                sourcePackage = sourcePackage,
                measuredAtMillis = measuredAtMillis,
                expectedAt = tracked.expectedAt,
                expectedElapsedAt = tracked.expectedElapsedAt,
                measurementDeadlineAlreadyPassed = false
            )
        }
        val measurementDeadline = measuredAtMillis + intervalMillis
        val remainingMillis = measurementDeadline - nowMillis
        val triggerDelay = maxOf(minimumFutureTriggerMillis, remainingMillis)
        return ReadingPlan(
            decision = ReadingDecision.SCHEDULE_NEWER,
            cycleId = newCycleId,
            sourcePackage = sourcePackage,
            measuredAtMillis = measuredAtMillis,
            expectedAt = measurementDeadline,
            expectedElapsedAt = nowElapsed + triggerDelay,
            measurementDeadlineAlreadyPassed = remainingMillis <= 0L
        )
    }

    fun classifyDelivery(
        trackedCycleId: String?,
        deliveredCycleId: String?
    ): DeliveryDecision = when {
        trackedCycleId.isNullOrBlank() -> DeliveryDecision.UNTRACKED
        deliveredCycleId.isNullOrBlank() -> DeliveryDecision.STALE
        trackedCycleId == deliveredCycleId -> DeliveryDecision.CURRENT
        else -> DeliveryDecision.STALE
    }

    fun bootstrapCycle(
        sourcePackage: String,
        measuredAtMillis: Long,
        nowMillis: Long,
        nowElapsed: Long,
        normalRetryMillis: Long,
        longOutageThresholdMillis: Long,
        longOutageRetryMillis: Long,
        newCycleId: String
    ): TrackedCycle {
        val ageMillis = measuredAtMillis.takeIf { it > 0L }?.let {
            (nowMillis - it).coerceAtLeast(0L)
        }
        val retryMillis = if (ageMillis == null || ageMillis > longOutageThresholdMillis) {
            longOutageRetryMillis
        } else {
            normalRetryMillis
        }
        return TrackedCycle(
            cycleId = newCycleId,
            sourcePackage = sourcePackage,
            measuredAtMillis = measuredAtMillis.coerceAtLeast(0L),
            expectedAt = nowMillis + retryMillis,
            expectedElapsedAt = nowElapsed + retryMillis,
            scheduledElapsedAt = nowElapsed
        )
    }

    fun planRetryOrReassert(
        tracked: TrackedCycle,
        nowMillis: Long,
        nowElapsed: Long,
        normalRetryMillis: Long,
        longOutageThresholdMillis: Long,
        longOutageRetryMillis: Long
    ): TrackedCycle {
        val elapsedClockStillCompatible = tracked.scheduledElapsedAt in 1L..nowElapsed
        val maximumFutureLeadMillis = maxOf(normalRetryMillis, longOutageRetryMillis) +
            BridgeCadenceRecoveryAlarm.MAX_MEASUREMENT_FUTURE_SKEW_MILLIS +
            BridgeCadenceRecoveryAlarm.FUTURE_DEADLINE_TOLERANCE_MILLIS
        if (elapsedClockStillCompatible &&
            tracked.expectedElapsedAt > nowElapsed &&
            tracked.expectedElapsedAt <= nowElapsed + maximumFutureLeadMillis
        ) {
            return tracked
        }
        val ageMillis = tracked.measuredAtMillis.takeIf { it > 0L }?.let {
            (nowMillis - it).coerceAtLeast(0L)
        }
        val retryMillis = if (ageMillis == null || ageMillis > longOutageThresholdMillis) {
            longOutageRetryMillis
        } else {
            normalRetryMillis
        }
        return tracked.copy(
            expectedAt = nowMillis + retryMillis,
            expectedElapsedAt = nowElapsed + retryMillis,
            scheduledElapsedAt = nowElapsed
        )
    }
}

/**
 * Chooses the only safe fallback after AlarmManager accepted a cadence wake but its durable state
 * transaction failed. A previous cycle is reusable only when its elapsed-clock coordinates are
 * complete, bounded, and belong to the same selected source as the attempted replacement.
 */
internal object CadenceStateCommitFailurePolicy {
    enum class Action {
        REASSERT_PREVIOUS_WAKE,
        RETAIN_ATTEMPTED_WAKE
    }

    fun decide(
        previous: CadenceRecoveryPolicy.TrackedCycle?,
        attempted: CadenceRecoveryPolicy.TrackedCycle,
        nowElapsed: Long,
        maximumFutureLeadMillis: Long
    ): Action {
        if (previous == null || previous.cycleId == attempted.cycleId) {
            return Action.RETAIN_ATTEMPTED_WAKE
        }
        val previousIsTrustworthy = previous.cycleId.isNotBlank() &&
            previous.sourcePackage.isNotBlank() &&
            previous.sourcePackage == attempted.sourcePackage &&
            previous.measuredAtMillis >= 0L &&
            previous.expectedAt > 0L &&
            previous.expectedElapsedAt > 0L &&
            previous.scheduledElapsedAt in 1L..nowElapsed &&
            previous.expectedElapsedAt <= nowElapsed + maximumFutureLeadMillis.coerceAtLeast(0L)
        return if (previousIsTrustworthy) {
            Action.REASSERT_PREVIOUS_WAKE
        } else {
            Action.RETAIN_ATTEMPTED_WAKE
        }
    }
}
