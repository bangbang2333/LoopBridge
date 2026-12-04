package com.sam.closedloop.notification

import com.sam.closedloop.health.BridgeHealthEvaluator.GlucoseState

/** Timers only: never changes a source, glucose value, alarm configuration or export decision. */
internal object SourceAppAutoRecoveryPolicy {
    const val FIRST_DELAY_MILLIS = 10 * 60_000L
    const val RETRY_INTERVAL_MILLIS = 10 * 60_000L

    data class Input(
        val sourcePackage: String,
        val lastGlucoseAt: Long,
        val glucoseState: GlucoseState,
        val nowWall: Long,
        val nowElapsed: Long,
        val bootCount: Int,
        val sourceId: String = ""
    )

    data class State(
        val sourcePackage: String,
        val measurementAt: Long,
        val anchorWall: Long,
        val anchorElapsed: Long,
        val bootCount: Int,
        val ageAtAnchorMillis: Long,
        val incidentActive: Boolean = false,
        val lastAttemptWall: Long = 0L,
        val lastAttemptElapsed: Long = 0L,
        val attemptCount: Int = 0
    )

    data class Decision(
        val nextState: State,
        val shouldLaunch: Boolean,
        val reason: String,
        val dataGapMillis: Long,
        val nextAttemptInMillis: Long?,
        val recovered: Boolean = false
    )

    fun isSiliconHealth(input: Input): Boolean =
        input.sourceId == "guiji-health" && input.sourcePackage == "com.sibionics.gstoc"

    fun evaluate(input: Input, previous: State?): Decision {
        val sourceChanged = previous != null && previous.sourcePackage != input.sourcePackage
        var state = if (previous == null || sourceChanged) {
            // An existing selected source can already be overdue when our process restarts.
            // A newly selected source, however, must not inherit another source's old incident.
            newState(input, if (sourceChanged) 0L else measurementAge(input))
        } else {
            normalizeClock(previous, input)
        }
        if (state.measurementAt != input.lastGlucoseAt) {
            state = state.copy(
                measurementAt = input.lastGlucoseAt,
                anchorWall = input.nowWall,
                anchorElapsed = input.nowElapsed,
                ageAtAnchorMillis = measurementAge(input)
            )
        }

        // A sensor explicitly warming up before its first reading is not a disconnected sensor.
        if (input.lastGlucoseAt <= 0L && input.glucoseState == GlucoseState.SOURCE_WAITING) {
            val waiting = if (state.incidentActive || state.attemptCount > 0) newState(input, 0L) else state
            return Decision(waiting, false, "SENSOR_INITIALIZING", 0L, null)
        }
        if (input.lastGlucoseAt <= 0L && !state.incidentActive) {
            // No history and no explicit warm-up: count ten minutes from the first missing-data
            // observation, not from installation or from an earlier warm-up session.
            state = newState(input, 0L)
        }
        val age = (state.ageAtAnchorMillis +
            (input.nowElapsed - state.anchorElapsed).coerceAtLeast(0L)).coerceAtLeast(0L)
        val fresh = input.lastGlucoseAt > 0L && input.glucoseState == GlucoseState.FRESH &&
            age < FIRST_DELAY_MILLIS
        if (fresh) {
            return Decision(
                state.copy(incidentActive = false,
                    lastAttemptWall = if (isSiliconHealth(input)) state.lastAttemptWall else 0L,
                    lastAttemptElapsed = if (isSiliconHealth(input)) state.lastAttemptElapsed else 0L,
                    attemptCount = 0),
                false, "DATA_FRESH", age, null,
                recovered = previous?.sourcePackage == input.sourcePackage && previous.incidentActive
            )
        }
        state = state.copy(incidentActive = true)
        val firstRemaining = (FIRST_DELAY_MILLIS - age).coerceAtLeast(0L)
        val retryRemaining = if (state.lastAttemptWall > 0L) {
            (RETRY_INTERVAL_MILLIS - (input.nowElapsed - state.lastAttemptElapsed)
                .coerceAtLeast(0L)).coerceAtLeast(0L)
        } else 0L
        val remaining = maxOf(firstRemaining, retryRemaining)
        if (remaining > 0L) {
            return Decision(state, false,
                if (retryRemaining > 0L) "RETRY_COOLDOWN" else "WAITING_FOR_TEN_MINUTES",
                age, remaining)
        }
        // This state must be durably claimed before any external activity can be launched.
        return Decision(
            state.copy(lastAttemptWall = input.nowWall, lastAttemptElapsed = input.nowElapsed,
                attemptCount = (state.attemptCount + 1).coerceAtMost(1_000_000)),
            true, if (state.attemptCount == 0) "FIRST_ATTEMPT_DUE" else "RETRY_DUE",
            age, RETRY_INTERVAL_MILLIS
        )
    }

    private fun measurementAge(input: Input): Long =
        if (input.lastGlucoseAt > 0L) (input.nowWall - input.lastGlucoseAt).coerceAtLeast(0L) else 0L

    private fun newState(input: Input, age: Long) = State(
        sourcePackage = input.sourcePackage, measurementAt = input.lastGlucoseAt,
        anchorWall = input.nowWall, anchorElapsed = input.nowElapsed,
        bootCount = input.bootCount, ageAtAnchorMillis = age
    )

    private fun normalizeClock(state: State, input: Input): State {
        val sameBoot = state.bootCount >= 0 && state.bootCount == input.bootCount &&
            input.nowElapsed >= state.anchorElapsed
        val unknownBootButContinuous = state.bootCount < 0 && input.bootCount < 0 &&
            input.nowElapsed >= state.anchorElapsed &&
            kotlin.math.abs((input.nowWall - state.anchorWall) -
                (input.nowElapsed - state.anchorElapsed)) <= 2 * 60_000L
        if (sameBoot || unknownBootButContinuous) return state
        // Reboot: elapsedRealtime has a new epoch. Rebase once, preserving the remaining
        // cooldown with wall time. A backwards wall clock may delay at most one retry interval.
        val age = state.ageAtAnchorMillis + (input.nowWall - state.anchorWall).coerceAtLeast(0L)
        val sinceAttempt = (input.nowWall - state.lastAttemptWall).coerceIn(0L, RETRY_INTERVAL_MILLIS)
        return state.copy(
            anchorWall = input.nowWall, anchorElapsed = input.nowElapsed, bootCount = input.bootCount,
            ageAtAnchorMillis = age,
            lastAttemptWall = if (state.lastAttemptWall > input.nowWall) input.nowWall else state.lastAttemptWall,
            lastAttemptElapsed = if (state.lastAttemptWall > 0L) input.nowElapsed - sinceAttempt else 0L
        )
    }
}

/** Injectable boundary so commit failure, concurrent ticks and a just-arrived reading are tested. */
internal object SourceAppAutoRecoveryRunner {
    data class Stored(val token: String?, val state: SourceAppAutoRecoveryPolicy.State?)
    enum class Commit { UPDATED, MISMATCH, FAILED }
    enum class Outcome { INELIGIBLE, OBSERVED, COMMIT_FAILED, CONTENDED, CANCELLED, PREFLIGHT_DEFERRED, REQUEST_DISPATCHED, LAUNCH_FAILED }
    data class Result(val outcome: Outcome, val decision: SourceAppAutoRecoveryPolicy.Decision? = null)

    fun run(
        input: () -> SourceAppAutoRecoveryPolicy.Input?,
        read: () -> Stored,
        commit: (Stored, SourceAppAutoRecoveryPolicy.State) -> Commit,
        committed: (SourceAppAutoRecoveryPolicy.Input, SourceAppAutoRecoveryPolicy.State?, SourceAppAutoRecoveryPolicy.Decision) -> Unit,
        launch: (String) -> Boolean,
        preflight: () -> Boolean = { false }
    ): Result {
        var preflightCompleted = false
        repeat(3) {
            var current = input() ?: return Result(Outcome.INELIGIBLE)
            var stored = read()
            var decision = SourceAppAutoRecoveryPolicy.evaluate(current, stored.state)
            if (decision.shouldLaunch && SourceAppAutoRecoveryPolicy.isSiliconHealth(current) &&
                !preflightCompleted
            ) {
                if (!preflight()) return Result(Outcome.PREFLIGHT_DEFERRED, decision)
                preflightCompleted = true
                val latest = input() ?: return Result(Outcome.CANCELLED, decision)
                if (latest.sourcePackage != current.sourcePackage || latest.sourceId != current.sourceId) {
                    return Result(Outcome.CANCELLED, decision)
                }
                current = latest
                stored = read()
                decision = SourceAppAutoRecoveryPolicy.evaluate(current, stored.state)
            }
            if (decision.nextState != stored.state) {
                when (commit(stored, decision.nextState)) {
                    Commit.MISMATCH -> return@repeat
                    Commit.FAILED -> return Result(Outcome.COMMIT_FAILED, decision)
                    Commit.UPDATED -> committed(current, stored.state, decision)
                }
            }
            if (!decision.shouldLaunch) return Result(Outcome.OBSERVED, decision)
            val latest = input()
            if (latest == null || latest.sourcePackage != current.sourcePackage ||
                latest.lastGlucoseAt != current.lastGlucoseAt ||
                !SourceAppAutoRecoveryPolicy.evaluate(latest, stored.state).shouldLaunch ||
                read().state != decision.nextState
            ) return Result(Outcome.CANCELLED, decision)
            val requested = launch(current.sourcePackage)
            return Result(if (requested) Outcome.REQUEST_DISPATCHED else Outcome.LAUNCH_FAILED, decision)
        }
        return Result(Outcome.CONTENDED)
    }
}
