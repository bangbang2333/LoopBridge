package com.sam.closedloop.notification

import com.sam.closedloop.data.CriticalLowAlarmState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class CriticalLowAlarmPolicyTest {
    private val now = 2_000_000L

    @Test
    fun `fresh reading below three starts fixed safety alarm`() {
        val decision = CriticalLowAlarmPolicy.evaluate(
            CriticalLowAlarmState(),
            valueMmolL = 2.9,
            measuredAt = now - 1_000L,
            now = now
        )

        assertTrue(decision.shouldStart)
        assertTrue(decision.nextState.active)
        assertFalse(decision.nextState.acknowledged)
    }

    @Test
    fun `exactly three does not trigger below-three rule`() {
        val decision = CriticalLowAlarmPolicy.evaluate(
            CriticalLowAlarmState(),
            valueMmolL = 3.0,
            measuredAt = now - 1_000L,
            now = now
        )

        assertFalse(decision.shouldStart)
        assertFalse(decision.shouldKeepIncidentIsolated)
    }

    @Test
    fun `unacknowledged incident remains active even if next reading recovers`() {
        val active = CriticalLowAlarmState(
            active = true,
            triggeredAt = now - 5_000L,
            lastMeasurementAt = now - 2_000L,
            lastValueMmolL = 2.8
        )
        val decision = CriticalLowAlarmPolicy.evaluate(
            active,
            valueMmolL = 4.2,
            measuredAt = now - 1_000L,
            now = now
        )

        assertTrue(decision.nextState.active)
        assertTrue(decision.shouldKeepIncidentIsolated)
        assertFalse(decision.shouldClearAcknowledgedIncident)
    }

    @Test
    fun `acknowledged incident stays muted until recovery rearm level`() {
        val acknowledged = CriticalLowAlarmState(
            active = true,
            acknowledged = true,
            triggeredAt = now - 20_000L,
            acknowledgedAt = now - 10_000L,
            lastMeasurementAt = now - 2_000L,
            lastValueMmolL = 2.8
        )
        val continuing = CriticalLowAlarmPolicy.evaluate(
            acknowledged,
            valueMmolL = 3.2,
            measuredAt = now - 1_000L,
            now = now
        )
        val recovered = CriticalLowAlarmPolicy.evaluate(
            continuing.nextState,
            valueMmolL = 3.3,
            measuredAt = now + 1_000L,
            now = now + 2_000L
        )

        assertTrue(continuing.shouldKeepIncidentIsolated)
        assertFalse(continuing.shouldStart)
        assertTrue(recovered.shouldClearAcknowledgedIncident)
        assertFalse(recovered.nextState.active)
    }

    @Test
    fun `persistent severe low alarms again thirty minutes after acknowledgement`() {
        val acknowledged = CriticalLowAlarmState(
            active = true,
            acknowledged = true,
            triggeredAt = now - 40 * 60_000L,
            acknowledgedAt = now - 31 * 60_000L,
            lastMeasurementAt = now - 2_000L,
            lastValueMmolL = 2.8
        )
        val decision = CriticalLowAlarmPolicy.evaluate(
            acknowledged,
            valueMmolL = 2.7,
            measuredAt = now - 1_000L,
            now = now
        )

        assertTrue(decision.shouldStart)
        assertFalse(decision.nextState.acknowledged)
        assertEquals("severe_low_persisted_after_acknowledgement", decision.reason)
    }

    @Test
    fun `stale reading cannot start safety alarm`() {
        val decision = CriticalLowAlarmPolicy.evaluate(
            CriticalLowAlarmState(),
            valueMmolL = 2.4,
            measuredAt = now - 8 * 60_000L,
            now = now
        )

        assertFalse(decision.shouldStart)
        assertEquals("stale", decision.reason)
    }
}
