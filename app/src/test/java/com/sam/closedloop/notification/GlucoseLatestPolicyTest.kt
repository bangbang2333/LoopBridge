package com.sam.closedloop.notification

import org.junit.Assert.assertEquals
import org.junit.Test

class GlucoseLatestPolicyTest {
    @Test
    fun historicalNotificationCannotOverwriteCurrentReading() {
        assertEquals(
            GlucoseLatestPolicy.Decision.REJECT_OLDER,
            GlucoseLatestPolicy.decide(existingMeasuredAt = 200L, incomingMeasuredAt = 100L)
        )
    }

    @Test
    fun notificationOrderDoesNotPreventNewerReading() {
        assertEquals(
            GlucoseLatestPolicy.Decision.SAVE_NEWER,
            GlucoseLatestPolicy.decide(existingMeasuredAt = 100L, incomingMeasuredAt = 200L)
        )
    }

    @Test
    fun sameMeasurementCanRefreshCorrectionOrTrendMetadata() {
        assertEquals(
            GlucoseLatestPolicy.Decision.UPDATE_SAME_MEASUREMENT,
            GlucoseLatestPolicy.decide(existingMeasuredAt = 200L, incomingMeasuredAt = 200L)
        )
    }
}
