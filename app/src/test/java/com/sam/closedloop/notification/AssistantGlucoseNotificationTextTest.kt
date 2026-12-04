package com.sam.closedloop.notification

import org.junit.Assert.assertEquals
import org.junit.Test

class AssistantGlucoseNotificationTextTest {
    @Test
    fun correctedReadingIsExplicitlyMarked() {
        assertEquals(
            "6.2 mmol/L → · 已校准 · 17:30",
            AssistantGlucoseNotificationText.format(
                reading = "6.2 mmol/L →",
                time = "17:30",
                correctionApplied = true
            )
        )
    }

    @Test
    fun rawReadingDoesNotClaimCalibration() {
        assertEquals(
            "6.2 mmol/L → · 17:30",
            AssistantGlucoseNotificationText.format(
                reading = "6.2 mmol/L →",
                time = "17:30",
                correctionApplied = false
            )
        )
    }
}
