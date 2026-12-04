package com.sam.closedloop.notification

import com.sam.closedloop.data.GlucoseSourceStore
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RefreshHealthReusePolicyTest {
    @Test fun unchangedReadingReusesTheCurrentRefreshSampleForEverySource() {
        GlucoseSourceStore.supported().forEach { source ->
            assertTrue(source.packageName,
                canReuseRefreshHealth(source.packageName, source.packageName, 100L, true, 100L))
        }
    }

    @Test fun readingArrivingAfterAStaleAssessmentForcesReassessment() {
        assertFalse(canReuseRefreshHealth("health", "health", 100L, false, 400L))
        assertFalse(canReuseRefreshHealth("health", "health", 0L, false, 400L))
    }

    @Test fun freshReadingExpiringBeforePresentationForcesReassessment() {
        assertFalse(canReuseRefreshHealth("health", "health", 100L, true, null))
    }

    @Test fun alreadyStaleSampleWithoutARealtimeReadingCanBeReused() {
        assertTrue(canReuseRefreshHealth("health", "health", 100L, false, null))
    }

    @Test fun switchingSourcesNeverReusesEvenWhenMeasurementTimesMatch() {
        val sources = GlucoseSourceStore.supported()
        sources.forEach { before -> sources.filter { it.packageName != before.packageName }.forEach { after ->
            assertFalse("${before.packageName} -> ${after.packageName}",
                canReuseRefreshHealth(before.packageName, after.packageName, 100L, true, 100L))
        } }
    }
}
