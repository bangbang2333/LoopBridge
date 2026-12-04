package com.sam.closedloop.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AssistantStatusRefreshPolicyTest {
    @Test fun foregroundServiceRetainsNinetySecondCadenceExpectation() {
        assertEquals(90_000L, expectedStatusRefreshGapMillis("listener_service"))
    }
    @Test fun healthWorkerRetainsItsCadenceExpectation() {
        assertEquals(8 * 60_000L, expectedStatusRefreshGapMillis("health_check_worker"))
    }
    @Test fun firstRefreshAndNormalTicksNeverReportAnIncident() {
        val tracker = StatusRefreshGapTracker()
        assertNull(tracker.record(0L, 90_000L))
        assertNull(tracker.record(30_000L, 90_000L))
        assertNull(tracker.record(30_000L + 599_999L, 90_000L))
    }
    @Test fun tenMinuteGapUsesThePreviousPairedCadence() {
        val tracker = StatusRefreshGapTracker()
        tracker.record(1_000L, 90_000L)
        assertEquals(StatusRefreshGap(600_000L, 90_000L, 510_000L),
            tracker.record(601_000L, 480_000L))
        assertEquals(StatusRefreshGap(600_000L, 480_000L, 120_000L),
            tracker.record(1_201_000L, 90_000L))
    }
    @Test fun delayedCallerCannotRewindTheTimeAndCadencePair() {
        val tracker = StatusRefreshGapTracker()
        tracker.record(1_000L, 90_000L)
        assertNull(tracker.record(500L, 480_000L))
        assertEquals(StatusRefreshGap(600_000L, 90_000L, 510_000L),
            tracker.record(601_000L, 90_000L))
    }
    @Test fun newProcessDoesNotInheritTheOldProcessGap() {
        StatusRefreshGapTracker().record(1_000L, 90_000L)
        assertNull(StatusRefreshGapTracker().record(50_000_000L, 90_000L))
    }
}
