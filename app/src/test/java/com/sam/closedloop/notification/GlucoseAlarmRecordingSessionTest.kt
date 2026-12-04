package com.sam.closedloop.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseAlarmRecordingSessionTest {
    @Test
    fun validRecordingRequiresDurationAndBytesWithinLimits() {
        assertFalse(GlucoseAlarmRecordingSession.isValid(999L, 100L))
        assertFalse(GlucoseAlarmRecordingSession.isValid(1_000L, 0L))
        assertFalse(
            GlucoseAlarmRecordingSession.isValid(
                1_000L,
                GlucoseAlarmRecordingSession.MAX_FILE_BYTES + 1L
            )
        )
        assertTrue(GlucoseAlarmRecordingSession.isValid(1_000L, 100L))
        assertTrue(GlucoseAlarmRecordingSession.isValid(15_000L, 100L))
    }

    @Test
    fun durationLabelRoundsUpAndStaysWithinRecordingLimit() {
        assertEquals(0, GlucoseAlarmRecordingSession.durationSeconds(0L))
        assertEquals(1, GlucoseAlarmRecordingSession.durationSeconds(1L))
        assertEquals(2, GlucoseAlarmRecordingSession.durationSeconds(1_001L))
        assertEquals(15, GlucoseAlarmRecordingSession.durationSeconds(99_000L))
    }
}
