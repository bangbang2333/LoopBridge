package com.sam.closedloop.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SiliconConnectionStoreTest {
    @Test
    fun omronSensorInitializationIsWaitingInsteadOfUnavailable() {
        assertEquals(
            SiliconConnectionStore.NotificationState.WAITING,
            SiliconConnectionStore.notificationStateForRaw("传感器初始化中，剩余51分钟")
        )
    }

    @Test
    fun freshValidatedGlucoseWinsOverTransientDisconnectCard() {
        val state = SiliconConnectionStore.evaluateConnectionState(
            lastDataAgeMillis = 2 * 60_000L,
            sourceNotificationState = SiliconConnectionStore.NotificationState.DISCONNECTED
        )

        assertEquals(SiliconConnectionStore.ConnectionState.CONNECTED, state)
    }

    @Test
    fun persistentDisconnectIsShownAfterFreshWindowExpires() {
        val state = SiliconConnectionStore.evaluateConnectionState(
            lastDataAgeMillis = SiliconConnectionStore.FRESH_DATA_MILLIS + 1L,
            sourceNotificationState = SiliconConnectionStore.NotificationState.DISCONNECTED
        )

        assertEquals(SiliconConnectionStore.ConnectionState.DISCONNECTED, state)
    }

    @Test
    fun futureValidatedTimestampIsStaleAfterWallClockRollback() {
        val state = SiliconConnectionStore.evaluateConnectionState(
            lastDataAgeMillis = -1L,
            sourceNotificationState = SiliconConnectionStore.NotificationState.CLEAR
        )

        assertEquals(SiliconConnectionStore.ConnectionState.STALE, state)
    }
}
