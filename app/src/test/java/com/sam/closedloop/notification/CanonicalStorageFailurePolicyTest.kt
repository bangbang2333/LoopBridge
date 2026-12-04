package com.sam.closedloop.notification

import com.sam.closedloop.data.CriticalLowAlarmState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CanonicalStorageFailurePolicyTest {
    @Test
    fun `validated severe low retains local fail-safe when canonical storage fails`() {
        val now = 1_000_000L
        assertTrue(
            CanonicalStorageFailurePolicy.shouldRunCriticalLowFailSafe(
                parsedGlucoseValidated = true,
                effectiveValueMmolL = 2.9,
                measuredAtMillis = now - 60_000L,
                evaluatedAtMillis = now
            )
        )
    }

    @Test
    fun `ordinary or invalid readings cannot escape failed canonical storage`() {
        val now = 1_000_000L
        assertFalse(
            CanonicalStorageFailurePolicy.shouldRunCriticalLowFailSafe(
                parsedGlucoseValidated = true,
                effectiveValueMmolL = 3.0,
                measuredAtMillis = now,
                evaluatedAtMillis = now
            )
        )
        assertFalse(
            CanonicalStorageFailurePolicy.shouldRunCriticalLowFailSafe(
                parsedGlucoseValidated = false,
                effectiveValueMmolL = 2.5,
                measuredAtMillis = now,
                evaluatedAtMillis = now
            )
        )
        assertFalse(
            CanonicalStorageFailurePolicy.shouldRunCriticalLowFailSafe(
                parsedGlucoseValidated = true,
                effectiveValueMmolL = Double.NaN,
                measuredAtMillis = now,
                evaluatedAtMillis = now
            )
        )
        assertFalse(
            CanonicalStorageFailurePolicy.shouldRunCriticalLowFailSafe(
                parsedGlucoseValidated = true,
                effectiveValueMmolL = 2.5,
                measuredAtMillis = now - 8 * 60_000L,
                evaluatedAtMillis = now
            )
        )
    }

    @Test
    fun `same severe low measurement is not replayed after fail-safe state advanced`() {
        val now = 1_000_000L
        val measuredAt = now - 60_000L

        assertFalse(
            CanonicalStorageFailurePolicy.shouldRunCriticalLowFailSafe(
                parsedGlucoseValidated = true,
                effectiveValueMmolL = 2.7,
                measuredAtMillis = measuredAt,
                evaluatedAtMillis = now,
                previousCriticalLow = CriticalLowAlarmState(
                    active = true,
                    lastMeasurementAt = measuredAt,
                    lastValueMmolL = 2.7
                )
            )
        )
    }
}
