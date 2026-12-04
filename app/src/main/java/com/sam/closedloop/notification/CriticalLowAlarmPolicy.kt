package com.sam.closedloop.notification

import com.sam.closedloop.data.CriticalLowAlarmState

object CriticalLowAlarmPolicy {
    const val TRIGGER_BELOW_MMOL_L = 3.0
    const val REARM_AT_OR_ABOVE_MMOL_L = 3.3
    const val ACKNOWLEDGED_REPEAT_MILLIS = 30 * 60_000L
    private const val MAX_READING_AGE_MILLIS = 7 * 60_000L
    private const val MAX_FUTURE_SKEW_MILLIS = 2 * 60_000L

    data class Decision(
        val nextState: CriticalLowAlarmState,
        val shouldStart: Boolean,
        val shouldKeepIncidentIsolated: Boolean,
        val shouldClearAcknowledgedIncident: Boolean,
        val reason: String
    )

    fun evaluate(
        previous: CriticalLowAlarmState,
        valueMmolL: Double,
        measuredAt: Long,
        now: Long
    ): Decision {
        val age = now - measuredAt
        if (age < -MAX_FUTURE_SKEW_MILLIS) {
            return unchanged(previous, "future_timestamp")
        }
        if (measuredAt <= previous.lastMeasurementAt) {
            return unchanged(previous, "duplicate_or_older")
        }
        if (age > MAX_READING_AGE_MILLIS) {
            return Decision(
                previous.copy(lastMeasurementAt = measuredAt),
                shouldStart = false,
                shouldKeepIncidentIsolated = previous.active,
                shouldClearAcknowledgedIncident = false,
                reason = "stale"
            )
        }

        if (previous.active) {
            val updated = previous.copy(
                lastMeasurementAt = measuredAt,
                lastValueMmolL = valueMmolL
            )
            if (!previous.acknowledged) {
                return Decision(
                    updated,
                    shouldStart = false,
                    shouldKeepIncidentIsolated = true,
                    shouldClearAcknowledgedIncident = false,
                    reason = "awaiting_acknowledgement"
                )
            }
            if (valueMmolL >= REARM_AT_OR_ABOVE_MMOL_L) {
                return Decision(
                    CriticalLowAlarmState(lastMeasurementAt = measuredAt),
                    shouldStart = false,
                    shouldKeepIncidentIsolated = false,
                    shouldClearAcknowledgedIncident = true,
                    reason = "acknowledged_incident_rearmed"
                )
            }
            if (valueMmolL < TRIGGER_BELOW_MMOL_L &&
                now - previous.acknowledgedAt >= ACKNOWLEDGED_REPEAT_MILLIS
            ) {
                return Decision(
                    CriticalLowAlarmState(
                        active = true,
                        acknowledged = false,
                        triggeredAt = now,
                        lastMeasurementAt = measuredAt,
                        lastValueMmolL = valueMmolL
                    ),
                    shouldStart = true,
                    shouldKeepIncidentIsolated = true,
                    shouldClearAcknowledgedIncident = false,
                    reason = "severe_low_persisted_after_acknowledgement"
                )
            }
            return Decision(
                updated,
                shouldStart = false,
                shouldKeepIncidentIsolated = true,
                shouldClearAcknowledgedIncident = false,
                reason = "acknowledged_incident_continues"
            )
        }

        if (valueMmolL < TRIGGER_BELOW_MMOL_L) {
            return Decision(
                CriticalLowAlarmState(
                    active = true,
                    acknowledged = false,
                    triggeredAt = now,
                    lastMeasurementAt = measuredAt,
                    lastValueMmolL = valueMmolL
                ),
                shouldStart = true,
                shouldKeepIncidentIsolated = true,
                shouldClearAcknowledgedIncident = false,
                reason = "entered_severe_low"
            )
        }

        return Decision(
            previous.copy(lastMeasurementAt = measuredAt, lastValueMmolL = valueMmolL),
            shouldStart = false,
            shouldKeepIncidentIsolated = false,
            shouldClearAcknowledgedIncident = false,
            reason = "normal"
        )
    }

    private fun unchanged(previous: CriticalLowAlarmState, reason: String) = Decision(
        previous,
        shouldStart = false,
        shouldKeepIncidentIsolated = previous.active,
        shouldClearAcknowledgedIncident = false,
        reason = reason
    )
}
