package com.sam.closedloop.notification

/**
 * Fail-closed continuity policy for notification measurements without an explicit full date.
 *
 * Without an authoritative canonical value, or after a long canonical-data gap, both a bare
 * clock time and a relative label can be made to look current by fresh notification metadata.
 * One different, normally advancing measurement in the same listener generation is therefore
 * required before the candidate may become canonical.
 */
internal object AbsoluteTimeAliasPolicy {
    internal const val ABSOLUTE_LONG_GAP_MILLIS = 12 * 60 * 60_000L
    internal const val MIN_CONFIRMATION_ADVANCE_MILLIS = 60_000L
    internal const val MAX_CONFIRMATION_ADVANCE_MILLIS = 15 * 60_000L
    internal const val MIN_CONFIRMATION_OBSERVATION_SEPARATION_MILLIS = 60_000L

    internal enum class MeasurementTimeKind {
        ABSOLUTE_HH_MM,
        RELATIVE,
        OTHER
    }

    internal data class Baseline(
        val measurementTokenSha256: String,
        val notificationKeySha256: String,
        val measurementTimeKind: MeasurementTimeKind,
        val inferredMeasuredAtMillis: Long,
        val baselineObservedAtMillis: Long,
        val previousCanonicalMeasuredAtMillis: Long?,
        val connectionGeneration: Long
    )

    internal data class Input(
        val measurementTimeKind: MeasurementTimeKind,
        val measurementTokenSha256: String,
        val notificationKeySha256: String,
        val inferredMeasuredAtMillis: Long,
        val observedAtMillis: Long,
        val previousCanonicalMeasuredAtMillis: Long?,
        val connectionGeneration: Long,
        val minimumConfirmationObservationSeparationMillis: Long =
            MIN_CONFIRMATION_OBSERVATION_SEPARATION_MILLIS
    )

    internal enum class Outcome {
        ALLOW_NOT_APPLICABLE,
        ALLOW_SHORT_GAP,
        ALLOW_AFTER_CONFIRMATION,
        HOLD_FIRST_CANDIDATE,
        HOLD_SAME_CANDIDATE,
        HOLD_GENERATION_CHANGED,
        HOLD_TIME_KIND_CHANGED,
        HOLD_CANONICAL_CHANGED,
        HOLD_NOTIFICATION_IDENTITY_CHANGED,
        HOLD_OBSERVATION_INTERVAL_TOO_SHORT,
        HOLD_REPLACED_NON_FORWARD,
        HOLD_REPLACED_ADVANCE_TOO_LARGE
    }

    internal data class Decision(
        val outcome: Outcome,
        val hold: Boolean,
        /** Relative time advances this baseline; confirmed absolute ambiguity clears it. */
        val nextBaseline: Baseline?,
        val longGapMillis: Long? = null,
        val confirmationAdvanceMillis: Long? = null
    )

    internal fun decide(input: Input, baseline: Baseline?): Decision {
        if (input.measurementTimeKind == MeasurementTimeKind.OTHER) {
            return allow(Outcome.ALLOW_NOT_APPLICABLE)
        }
        val previousCanonical = input.previousCanonicalMeasuredAtMillis
        val gap = previousCanonical?.let { input.observedAtMillis - it }
        if (input.measurementTimeKind == MeasurementTimeKind.ABSOLUTE_HH_MM &&
            gap != null && gap in 0 until ABSOLUTE_LONG_GAP_MILLIS
        ) {
            return allow(Outcome.ALLOW_SHORT_GAP, gap)
        }

        val candidate = Baseline(
            measurementTokenSha256 = input.measurementTokenSha256,
            notificationKeySha256 = input.notificationKeySha256,
            measurementTimeKind = input.measurementTimeKind,
            inferredMeasuredAtMillis = input.inferredMeasuredAtMillis,
            baselineObservedAtMillis = input.observedAtMillis,
            previousCanonicalMeasuredAtMillis = previousCanonical,
            connectionGeneration = input.connectionGeneration
        )
        if (baseline == null) {
            return hold(Outcome.HOLD_FIRST_CANDIDATE, candidate, gap)
        }
        if (baseline.connectionGeneration != input.connectionGeneration) {
            return hold(Outcome.HOLD_GENERATION_CHANGED, candidate, gap)
        }
        if (baseline.measurementTimeKind != input.measurementTimeKind) {
            return hold(Outcome.HOLD_TIME_KIND_CHANGED, candidate, gap)
        }
        if (baseline.previousCanonicalMeasuredAtMillis != previousCanonical) {
            return hold(Outcome.HOLD_CANONICAL_CHANGED, candidate, gap)
        }
        if (baseline.notificationKeySha256 != input.notificationKeySha256) {
            return hold(Outcome.HOLD_NOTIFICATION_IDENTITY_CHANGED, candidate, gap)
        }
        if (baseline.measurementTokenSha256 == input.measurementTokenSha256) {
            return hold(Outcome.HOLD_SAME_CANDIDATE, baseline, gap)
        }
        val observationSeparation = input.observedAtMillis - baseline.baselineObservedAtMillis
        if (observationSeparation < input.minimumConfirmationObservationSeparationMillis) {
            return hold(Outcome.HOLD_OBSERVATION_INTERVAL_TOO_SHORT, candidate, gap)
        }

        val advance = input.inferredMeasuredAtMillis - baseline.inferredMeasuredAtMillis
        if (advance in MIN_CONFIRMATION_ADVANCE_MILLIS..MAX_CONFIRMATION_ADVANCE_MILLIS) {
            return Decision(
                outcome = Outcome.ALLOW_AFTER_CONFIRMATION,
                hold = false,
                nextBaseline = if (
                    input.measurementTimeKind == MeasurementTimeKind.RELATIVE
                ) {
                    candidate.copy(
                        previousCanonicalMeasuredAtMillis = input.inferredMeasuredAtMillis
                    )
                } else {
                    null
                },
                longGapMillis = gap,
                confirmationAdvanceMillis = advance
            )
        }
        return hold(
            outcome = if (advance <= 0L) {
                Outcome.HOLD_REPLACED_NON_FORWARD
            } else {
                Outcome.HOLD_REPLACED_ADVANCE_TOO_LARGE
            },
            baseline = candidate,
            gap = gap,
            advance = advance
        )
    }

    internal fun measurementTimeKind(measurementTimeText: String?): MeasurementTimeKind {
        val canonical = measurementTimeText.orEmpty().trim()
        return when {
            ABSOLUTE_HOUR_MINUTE_PATTERN.matches(canonical) ->
                MeasurementTimeKind.ABSOLUTE_HH_MM
            GlucoseTimeText.relativeAgeMinutes(canonical) != null ->
                MeasurementTimeKind.RELATIVE
            else -> MeasurementTimeKind.OTHER
        }
    }

    private fun allow(outcome: Outcome, gap: Long? = null) = Decision(
        outcome = outcome,
        hold = false,
        nextBaseline = null,
        longGapMillis = gap
    )

    private fun hold(
        outcome: Outcome,
        baseline: Baseline,
        gap: Long?,
        advance: Long? = null
    ) = Decision(
        outcome = outcome,
        hold = true,
        nextBaseline = baseline,
        longGapMillis = gap,
        confirmationAdvanceMillis = advance
    )

    private val ABSOLUTE_HOUR_MINUTE_PATTERN =
        Regex("^(?:[01]?\\d|2[0-3]):[0-5]\\d$")
}
