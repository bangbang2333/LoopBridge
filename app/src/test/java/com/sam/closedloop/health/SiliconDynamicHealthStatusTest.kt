package com.sam.closedloop.health

import com.sam.closedloop.data.SiliconConnectionStore
import com.sam.closedloop.notification.SiliconNotificationCardContract
import org.junit.Assert.assertEquals
import org.junit.Test

class SiliconDynamicHealthStatusTest {
    private fun snapshot(detail: SiliconNotificationCardContract.SourceStatus) =
        BridgeHealthEvaluator.Snapshot(
            evaluatedAt = 1L,
            listenerAccessEnabled = true,
            listenerConnected = true,
            listenerHeartbeatAt = 1L,
            listenerHeartbeatAgeMillis = 0L,
            listenerState = BridgeHealthEvaluator.ListenerState.HEALTHY,
            lastGlucoseAt = 0L,
            lastGlucoseObservedAt = 0L,
            glucoseAgeMillis = null,
            sourceNotificationState = SiliconConnectionStore.NotificationState.UNAVAILABLE,
            glucoseState = BridgeHealthEvaluator.GlucoseState.SOURCE_UNAVAILABLE,
            overallState = BridgeHealthEvaluator.OverallState.PROBLEM,
            sourceNotificationDetail = detail
        )

    @Test fun sensorStatesHaveDistinctLabelsWithoutBecomingNumericAlarms() {
        listOf(
            SiliconNotificationCardContract.SourceStatus.INITIALIZING,
            SiliconNotificationCardContract.SourceStatus.SYNCING,
            SiliconNotificationCardContract.SourceStatus.EXPIRED,
            SiliconNotificationCardContract.SourceStatus.INVALID,
            SiliconNotificationCardContract.SourceStatus.EXTREME_LOW
        ).forEach { detail -> assertEquals(detail.label, snapshot(detail).statusLabel) }
    }

    @Test fun listenerFailuresAndFreshValidatedDataKeepTheirExistingPriority() {
        val status = snapshot(SiliconNotificationCardContract.SourceStatus.EXTREME_LOW)
        assertEquals("通知使用权未开启", status.copy(
            listenerState = BridgeHealthEvaluator.ListenerState.DISABLED
        ).statusLabel)
        assertEquals("读取正常", status.copy(
            glucoseState = BridgeHealthEvaluator.GlucoseState.FRESH,
            overallState = BridgeHealthEvaluator.OverallState.NORMAL
        ).statusLabel)
    }
}
