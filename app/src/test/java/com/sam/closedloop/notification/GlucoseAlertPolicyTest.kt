package com.sam.closedloop.notification

import com.sam.closedloop.data.GlucoseAlertConfig
import com.sam.closedloop.data.GlucoseAlertState
import com.sam.closedloop.data.GlucoseAlertZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseAlertPolicyTest {
    private val config = GlucoseAlertConfig(enabled = true, lowMmolL = 3.9, highMmolL = 13.9, repeatMinutes = 15)
    private val now = 1_800_000L

    @Test
    fun `first fresh low reading alerts immediately`() {
        val result = GlucoseAlertPolicy.evaluate(config, GlucoseAlertState(), 3.8, now - 1_000, now)

        assertTrue(result.shouldAlert)
        assertEquals(GlucoseAlertZone.LOW, result.nextState.zone)
    }

    @Test
    fun `first fresh high reading alerts immediately`() {
        val result = GlucoseAlertPolicy.evaluate(config, GlucoseAlertState(), 14.0, now - 1_000, now)

        assertTrue(result.shouldAlert)
        assertEquals(GlucoseAlertZone.HIGH, result.nextState.zone)
    }

    @Test
    fun `duplicate and stale readings never alert`() {
        val state = GlucoseAlertState(lastMeasurementAt = now - 2_000)
        assertFalse(GlucoseAlertPolicy.evaluate(config, state, 3.0, now - 2_000, now).shouldAlert)
        assertFalse(GlucoseAlertPolicy.evaluate(config, state, 3.0, now - 8 * 60_000, now).shouldAlert)
    }

    @Test
    fun `low hysteresis avoids boundary alarm flapping`() {
        val state = GlucoseAlertState(
            zone = GlucoseAlertZone.LOW,
            lastMeasurementAt = now - 10 * 60_000,
            lastAlertAt = now - 5 * 60_000
        )
        val result = GlucoseAlertPolicy.evaluate(config, state, 4.0, now - 1_000, now)

        assertEquals(GlucoseAlertZone.LOW, result.nextState.zone)
        assertFalse(result.shouldClear)
        assertFalse(result.shouldAlert)
    }

    @Test
    fun `recovery clears alarm sound state`() {
        val state = GlucoseAlertState(
            zone = GlucoseAlertZone.LOW,
            lastMeasurementAt = now - 10 * 60_000,
            lastAlertAt = now - 5 * 60_000,
            alarmSoundUntil = now + 30_000,
            warningAnimationUntil = now + 30_000
        )
        val result = GlucoseAlertPolicy.evaluate(config, state, 5.0, now - 1_000, now)

        assertTrue(result.shouldClear)
        assertEquals(GlucoseAlertZone.NORMAL, result.nextState.zone)
        assertEquals(0L, result.nextState.alarmSoundUntil)
        assertEquals(0L, result.nextState.warningAnimationUntil)
    }

    @Test
    fun `future timestamp is rejected without poisoning last measurement`() {
        val state = GlucoseAlertState(lastMeasurementAt = now - 1_000)
        val result = GlucoseAlertPolicy.evaluate(config, state, 3.0, now + 3 * 60_000, now)

        assertFalse(result.shouldAlert)
        assertEquals(state.lastMeasurementAt, result.nextState.lastMeasurementAt)
        assertEquals("future_timestamp", result.reason)
    }

    @Test
    fun `small future clock skew remains usable`() {
        val result = GlucoseAlertPolicy.evaluate(config, GlucoseAlertState(), 3.0, now + 30_000, now)

        assertTrue(result.shouldAlert)
        assertEquals(GlucoseAlertZone.LOW, result.nextState.zone)
    }

    @Test
    fun `quiet hours track low glucose without sounding`() {
        val result = GlucoseAlertPolicy.evaluate(
            config,
            GlucoseAlertState(),
            3.0,
            now - 1_000,
            now,
            quietHoursActive = true
        )

        assertFalse(result.shouldAlert)
        assertEquals(GlucoseAlertZone.LOW, result.nextState.zone)
        assertEquals("quiet_hours", result.reason)
    }

    @Test
    fun `first fresh reading after quiet hours alerts if still abnormal`() {
        val quietState = GlucoseAlertPolicy.evaluate(
            config,
            GlucoseAlertState(),
            3.0,
            now - 2_000,
            now,
            quietHoursActive = true
        ).nextState
        val result = GlucoseAlertPolicy.evaluate(
            config,
            quietState,
            3.1,
            now + 5 * 60_000,
            now + 5 * 60_000,
            quietHoursActive = false
        )

        assertTrue(result.shouldAlert)
        assertEquals("repeat_low", result.reason)
    }
}
