package com.sam.closedloop.notification

import com.sam.closedloop.data.CriticalLowAlarmState

/** Safety boundary used only when the validated canonical glucose could not be made durable. */
internal object CanonicalStorageFailurePolicy {
    fun shouldRunCriticalLowFailSafe(
        parsedGlucoseValidated: Boolean,
        effectiveValueMmolL: Double?,
        measuredAtMillis: Long,
        evaluatedAtMillis: Long,
        previousCriticalLow: CriticalLowAlarmState = CriticalLowAlarmState()
    ): Boolean = parsedGlucoseValidated &&
        effectiveValueMmolL?.isFinite() == true &&
        measuredAtMillis > previousCriticalLow.lastMeasurementAt &&
        CriticalLowAlarmPolicy.evaluate(
            previous = previousCriticalLow,
            valueMmolL = effectiveValueMmolL,
            measuredAt = measuredAtMillis,
            now = evaluatedAtMillis
        ).shouldKeepIncidentIsolated
}
