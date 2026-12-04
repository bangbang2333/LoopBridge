package com.sam.closedloop.notification

/** Final defense before a parsed notification can enter history, cloud sync, alerts, or AAPS. */
object ParsedGlucoseValidator {
    enum class RejectionReason {
        MISSING_VALUE,
        VALUE_OUT_OF_RANGE,
        MEASUREMENT_TOO_OLD,
        MEASUREMENT_IN_FUTURE
    }

    data class Result(val rejectionReason: RejectionReason?) {
        val accepted: Boolean get() = rejectionReason == null
    }

    fun validate(
        rawValueMmolL: Double?,
        measuredAtMillis: Long,
        observedAtMillis: Long
    ): Result {
        if (rawValueMmolL == null || !rawValueMmolL.isFinite()) {
            return Result(RejectionReason.MISSING_VALUE)
        }
        if (!isValueInRange(rawValueMmolL)) {
            return Result(RejectionReason.VALUE_OUT_OF_RANGE)
        }
        if (measuredAtMillis > observedAtMillis + MAX_FUTURE_SKEW_MILLIS) {
            return Result(RejectionReason.MEASUREMENT_IN_FUTURE)
        }
        if (observedAtMillis - measuredAtMillis > MAX_REALTIME_AGE_MILLIS) {
            return Result(RejectionReason.MEASUREMENT_TOO_OLD)
        }
        return Result(null)
    }

    fun isValueInRange(valueMmolL: Double?): Boolean =
        valueMmolL != null &&
            valueMmolL.isFinite() &&
            valueMmolL in MIN_GLUCOSE_MMOL..MAX_GLUCOSE_MMOL

    private const val MIN_GLUCOSE_MMOL = 2.0
    private const val MAX_GLUCOSE_MMOL = 30.0
    private const val MAX_REALTIME_AGE_MILLIS = 10 * 60_000L
    internal const val MAX_FUTURE_SKEW_MILLIS = 5 * 60_000L
}

/**
 * Re-reading an unchanged card cannot make its embedded measurement time newer. A genuinely new
 * source card has a new content version and is processed normally, so skipping this retry does not
 * suppress future readings.
 */
internal object NotificationValidationRetryPolicy {
    fun shouldRetry(reason: ParsedGlucoseValidator.RejectionReason?): Boolean =
        reason != ParsedGlucoseValidator.RejectionReason.MEASUREMENT_TOO_OLD
}
