package com.sam.closedloop.notification

import com.sam.closedloop.data.GlucoseDataLossAlertState
import com.sam.closedloop.data.GLUCOSE_DATA_LOSS_ALERT_DELAY_OPTIONS
import com.sam.closedloop.health.BridgeHealthEvaluator
import kotlin.math.abs
import kotlin.math.max

/** Pure state machine for the user-enabled missing/invalid glucose sound alert. */
internal object GlucoseDataLossAlertPolicy {
    const val MIN_DELAY_MINUTES = 20
    const val MAX_DELAY_MINUTES = 30
    const val SOUND_RETRY_MILLIS = 5 * 60_000L
    private const val MAX_FUTURE_CLOCK_SKEW_MILLIS = 2 * 60_000L

    enum class ProblemKind {
        LISTENER_DISABLED,
        LISTENER_UNRESPONSIVE,
        DATA_DELAYED,
        DATA_INTERRUPTED,
        SOURCE_DISCONNECTED,
        SOURCE_UNAVAILABLE,
        DATA_WAITING_AFTER_HISTORY
    }

    data class Input(
        val enabled: Boolean,
        val delayMinutes: Int,
        val sourcePackage: String,
        val listenerState: BridgeHealthEvaluator.ListenerState,
        val glucoseState: BridgeHealthEvaluator.GlucoseState,
        val listenerHeartbeatAt: Long,
        val lastGlucoseAt: Long,
        val now: Long,
        val nowElapsed: Long
    )

    data class Decision(
        val nextState: GlucoseDataLossAlertState,
        val problemKind: ProblemKind?,
        val shouldAttemptSound: Boolean,
        val incidentStarted: Boolean,
        val recovered: Boolean,
        val dueAt: Long?,
        val reason: String
    )

    fun evaluate(
        input: Input,
        previous: GlucoseDataLossAlertState
    ): Decision {
        if (!input.enabled) {
            return Decision(
                nextState = GlucoseDataLossAlertState(),
                problemKind = null,
                shouldAttemptSound = false,
                incidentStarted = false,
                recovered = previous.incidentStartedAt > 0L,
                dueAt = null,
                reason = "disabled"
            )
        }

        val delayMinutes = input.delayMinutes
            .takeIf { it in GLUCOSE_DATA_LOSS_ALERT_DELAY_OPTIONS }
            ?: MIN_DELAY_MINUTES
        val previousForSource = normalizedPreviousForSource(previous, input)
        val problem = problemKind(input)
        if (problem == null) {
            val normal = input.listenerState == BridgeHealthEvaluator.ListenerState.HEALTHY &&
                input.glucoseState == BridgeHealthEvaluator.GlucoseState.FRESH
            return if (normal) {
                Decision(
                    nextState = GlucoseDataLossAlertState(
                        sourcePackage = input.sourcePackage,
                        lastEvaluatedAt = input.now,
                        lastEvaluatedElapsed = input.nowElapsed
                    ),
                    problemKind = null,
                    shouldAttemptSound = false,
                    incidentStarted = false,
                    recovered = previousForSource.incidentStartedAt > 0L,
                    dueAt = null,
                    reason = "fresh"
                )
            } else {
                // Initial sensor warm-up and the listener's short STARTING grace are expected
                // waiting states. They neither start a new alarm nor erase an already-known gap.
                Decision(
                    nextState = previousForSource.copy(
                        lastEvaluatedAt = input.now,
                        lastEvaluatedElapsed = input.nowElapsed
                    ),
                    problemKind = previousForSource.problemKind?.let {
                        runCatching { ProblemKind.valueOf(it) }.getOrNull()
                    },
                    shouldAttemptSound = false,
                    incidentStarted = false,
                    recovered = false,
                    dueAt = nextDueAt(previousForSource, delayMinutes),
                    reason = "expected_wait"
                )
            }
        }

        val candidateStartedAt = candidateIncidentStartedAt(input, problem)
        val existingStartedAt = previousForSource.incidentStartedAt
            .takeIf { it in 1L..(input.now + MAX_FUTURE_CLOCK_SKEW_MILLIS) }
        val monitoringStartedAt = previousForSource.monitoringStartedAt
            .takeIf { it in 1L..input.now }
        val incidentStartedAt = when {
            existingStartedAt != null -> existingStartedAt
            monitoringStartedAt != null -> max(candidateStartedAt, monitoringStartedAt)
            else -> candidateStartedAt
        }.coerceAtMost(input.now)
        val intervalMillis = delayMinutes * 60_000L
        val dueAt = previousForSource.alertedAt.takeIf { it > 0L }
            ?.plus(intervalMillis)
            ?: (incidentStartedAt + intervalMillis)
        val retryDue = previousForSource.lastSoundAttemptAt <= 0L ||
            input.now - previousForSource.lastSoundAttemptAt >= SOUND_RETRY_MILLIS
        val shouldAttempt = input.now >= dueAt && retryDue
        return Decision(
            nextState = previousForSource.copy(
                monitoringStartedAt = monitoringStartedAt ?: 0L,
                incidentStartedAt = incidentStartedAt,
                problemKind = problem.name,
                lastEvaluatedAt = input.now,
                lastEvaluatedElapsed = input.nowElapsed
            ),
            problemKind = problem,
            shouldAttemptSound = shouldAttempt,
            incidentStarted = existingStartedAt == null,
            recovered = false,
            dueAt = dueAt,
            reason = when {
                shouldAttempt -> "alert_due"
                input.now < dueAt && previousForSource.alertedAt > 0L -> "waiting_for_repeat"
                input.now < dueAt -> "waiting_for_first_delay"
                else -> "retry_cooldown"
            }
        )
    }

    private fun normalizedPreviousForSource(
        previous: GlucoseDataLossAlertState,
        input: Input
    ): GlucoseDataLossAlertState {
        val sourceChanged = previous.sourcePackage != null &&
            previous.sourcePackage != input.sourcePackage
        val firstObservation = previous.sourcePackage == null
        val futureState = listOf(
            previous.monitoringStartedAt,
            previous.incidentStartedAt,
            previous.lastEvaluatedAt,
            previous.lastSoundAttemptAt,
            previous.alertedAt
        ).any { it > input.now + MAX_FUTURE_CLOCK_SKEW_MILLIS }
        val clockDiscontinuity = previous.lastEvaluatedAt > 0L &&
            previous.lastEvaluatedElapsed > 0L &&
            (input.nowElapsed < previous.lastEvaluatedElapsed ||
                abs(
                    (input.now - previous.lastEvaluatedAt) -
                        (input.nowElapsed - previous.lastEvaluatedElapsed)
                ) > MAX_FUTURE_CLOCK_SKEW_MILLIS)
        return if (sourceChanged || firstObservation || futureState || clockDiscontinuity) {
            GlucoseDataLossAlertState(
                sourcePackage = input.sourcePackage,
                monitoringStartedAt = input.now,
                lastEvaluatedAt = input.now,
                lastEvaluatedElapsed = input.nowElapsed
            )
        } else {
            previous
        }
    }

    private fun problemKind(input: Input): ProblemKind? = when (input.listenerState) {
        BridgeHealthEvaluator.ListenerState.DISABLED -> ProblemKind.LISTENER_DISABLED
        BridgeHealthEvaluator.ListenerState.UNRESPONSIVE -> ProblemKind.LISTENER_UNRESPONSIVE
        BridgeHealthEvaluator.ListenerState.STARTING -> null
        BridgeHealthEvaluator.ListenerState.HEALTHY -> when (input.glucoseState) {
            BridgeHealthEvaluator.GlucoseState.FRESH -> null
            BridgeHealthEvaluator.GlucoseState.DELAYED -> ProblemKind.DATA_DELAYED
            BridgeHealthEvaluator.GlucoseState.INTERRUPTED -> ProblemKind.DATA_INTERRUPTED
            BridgeHealthEvaluator.GlucoseState.SOURCE_DISCONNECTED ->
                ProblemKind.SOURCE_DISCONNECTED
            BridgeHealthEvaluator.GlucoseState.SOURCE_UNAVAILABLE ->
                ProblemKind.SOURCE_UNAVAILABLE
            BridgeHealthEvaluator.GlucoseState.WAITING,
            BridgeHealthEvaluator.GlucoseState.SOURCE_WAITING ->
                if (input.lastGlucoseAt > 0L) ProblemKind.DATA_WAITING_AFTER_HISTORY else null
        }
    }

    private fun candidateIncidentStartedAt(input: Input, problem: ProblemKind): Long = when (problem) {
        ProblemKind.LISTENER_UNRESPONSIVE -> input.listenerHeartbeatAt
            .takeIf { it > 0L }
            ?.plus(BridgeHealthEvaluator.LISTENER_FRESH_MILLIS)
            ?: input.now
        ProblemKind.DATA_DELAYED,
        ProblemKind.DATA_INTERRUPTED,
        ProblemKind.SOURCE_DISCONNECTED,
        ProblemKind.SOURCE_UNAVAILABLE,
        ProblemKind.DATA_WAITING_AFTER_HISTORY -> input.lastGlucoseAt.takeIf { it > 0L }
            ?: input.now
        ProblemKind.LISTENER_DISABLED -> input.now
    }

    private fun nextDueAt(state: GlucoseDataLossAlertState, delayMinutes: Int): Long? {
        val intervalMillis = delayMinutes * 60_000L
        return state.alertedAt.takeIf { it > 0L }?.plus(intervalMillis)
            ?: state.incidentStartedAt.takeIf { it > 0L }?.plus(intervalMillis)
    }
}
