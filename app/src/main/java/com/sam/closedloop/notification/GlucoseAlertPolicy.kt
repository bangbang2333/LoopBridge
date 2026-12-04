package com.sam.closedloop.notification

import com.sam.closedloop.data.GlucoseAlertConfig
import com.sam.closedloop.data.GlucoseAlertState
import com.sam.closedloop.data.GlucoseAlertZone

object GlucoseAlertPolicy {
    private const val MAX_READING_AGE_MILLIS = 7 * 60_000L
    private const val MAX_FUTURE_SKEW_MILLIS = 2 * 60_000L
    private const val LOW_RECOVERY_MARGIN = 0.3
    private const val HIGH_RECOVERY_MARGIN = 0.5

    data class Decision(
        val nextState: GlucoseAlertState,
        val shouldAlert: Boolean,
        val shouldClear: Boolean,
        val reason: String
    )

    fun evaluate(
        config: GlucoseAlertConfig,
        previous: GlucoseAlertState,
        valueMmolL: Double,
        measuredAt: Long,
        now: Long,
        quietHoursActive: Boolean = false
    ): Decision {
        if (!config.enabled) {
            return Decision(GlucoseAlertState(), false, previous.zone != GlucoseAlertZone.NORMAL, "disabled")
        }
        val readingAgeMillis = now - measuredAt
        if (readingAgeMillis < -MAX_FUTURE_SKEW_MILLIS) {
            return Decision(previous, false, false, "future_timestamp")
        }
        if (measuredAt <= previous.lastMeasurementAt) {
            return Decision(previous, false, false, "duplicate_or_older")
        }
        if (readingAgeMillis > MAX_READING_AGE_MILLIS) {
            return Decision(previous.copy(lastMeasurementAt = measuredAt), false, false, "stale")
        }

        val zone = when {
            valueMmolL <= config.lowMmolL -> GlucoseAlertZone.LOW
            valueMmolL >= config.highMmolL -> GlucoseAlertZone.HIGH
            previous.zone == GlucoseAlertZone.LOW &&
                valueMmolL < config.lowMmolL + LOW_RECOVERY_MARGIN -> GlucoseAlertZone.LOW
            previous.zone == GlucoseAlertZone.HIGH &&
                valueMmolL > config.highMmolL - HIGH_RECOVERY_MARGIN -> GlucoseAlertZone.HIGH
            else -> GlucoseAlertZone.NORMAL
        }
        val enteredAbnormal = zone != GlucoseAlertZone.NORMAL && zone != previous.zone
        val repeatDue = zone != GlucoseAlertZone.NORMAL &&
            now - previous.lastAlertAt >= config.repeatMinutes * 60_000L
        val shouldAlert = !quietHoursActive && (enteredAbnormal || repeatDue)
        val shouldClear = previous.zone != GlucoseAlertZone.NORMAL && zone == GlucoseAlertZone.NORMAL
        return Decision(
            nextState = previous.copy(
                zone = zone,
                lastMeasurementAt = measuredAt,
                lastAlertAt = if (shouldAlert) now else previous.lastAlertAt,
                alarmSoundUntil = if (zone == GlucoseAlertZone.NORMAL) 0L else previous.alarmSoundUntil,
                warningAnimationUntil = if (zone == GlucoseAlertZone.NORMAL) {
                    0L
                } else {
                    previous.warningAnimationUntil
                },
                lastValueMmolL = valueMmolL
            ),
            shouldAlert = shouldAlert,
            shouldClear = shouldClear,
            reason = when {
                shouldAlert && enteredAbnormal -> "entered_${zone.name.lowercase()}"
                shouldAlert -> "repeat_${zone.name.lowercase()}"
                shouldClear -> "recovered"
                quietHoursActive && zone != GlucoseAlertZone.NORMAL -> "quiet_hours"
                else -> "unchanged"
            }
        )
    }
}
