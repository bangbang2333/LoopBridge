package com.sam.closedloop.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationListenerHealthStoreTest {
    @Test
    fun freshHeartbeatRequiresConnectedStateAndBoundedAge() {
        val now = 10_000L

        assertTrue(
            NotificationListenerHealthStore.Snapshot(true, 9_000L)
                .isFresh(now, 1_000L)
        )
        assertFalse(
            NotificationListenerHealthStore.Snapshot(false, 9_000L)
                .isFresh(now, 1_000L)
        )
        assertFalse(
            NotificationListenerHealthStore.Snapshot(true, 8_999L)
                .isFresh(now, 1_000L)
        )
    }

    @Test
    fun futureHeartbeatIsNotTreatedAsHealthyAfterClockMovesBackward() {
        assertFalse(
            NotificationListenerHealthStore.Snapshot(true, 10_001L)
                .isFresh(now = 10_000L, maxAgeMillis = 180_000L)
        )
    }
}
