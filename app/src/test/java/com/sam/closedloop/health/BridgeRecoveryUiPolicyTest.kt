package com.sam.closedloop.health

import com.sam.closedloop.data.SiliconConnectionStore
import org.junit.Assert.assertEquals
import org.junit.Test

class BridgeRecoveryUiPolicyTest {
    @Test
    fun visibleSourceNotificationRepairsAssistantInsteadOfOpeningSource() {
        val health = snapshot(
            glucoseState = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            sourceNotificationCount = 1,
            sourceNotificationScanAgeMillis = 100L
        )
        assertEquals(
            BridgeRecoveryUiPolicy.Action.REFRESH_ASSISTANT,
            BridgeRecoveryUiPolicy.action(health)
        )
        assertEquals("未读到新血糖", BridgeRecoveryUiPolicy.statusSummary(health))
    }

    @Test
    fun unresponsiveListenerRoutesToListenerSettings() {
        assertEquals(
            BridgeRecoveryUiPolicy.Action.LISTENER_SETTINGS,
            BridgeRecoveryUiPolicy.action(
                snapshot(listenerState = BridgeHealthEvaluator.ListenerState.UNRESPONSIVE)
            )
        )
    }

    @Test
    fun genericInterruptedStateRepairsAssistantWithoutBlamingSourceApp() {
        assertEquals(
            BridgeRecoveryUiPolicy.Action.REFRESH_ASSISTANT,
            BridgeRecoveryUiPolicy.action(
                snapshot(glucoseState = BridgeHealthEvaluator.GlucoseState.INTERRUPTED)
            )
        )
    }

    @Test
    fun explicitSourceFailureRoutesToSourceApp() {
        assertEquals(
            BridgeRecoveryUiPolicy.Action.OPEN_SOURCE,
            BridgeRecoveryUiPolicy.action(
                snapshot(glucoseState = BridgeHealthEvaluator.GlucoseState.SOURCE_DISCONNECTED)
            )
        )
    }

    @Test
    fun staleHistoricalSourceCountDoesNotClaimCurrentVisibility() {
        assertEquals(
            BridgeRecoveryUiPolicy.Action.NONE,
            BridgeRecoveryUiPolicy.action(
                snapshot(
                    glucoseState = BridgeHealthEvaluator.GlucoseState.SOURCE_WAITING,
                    sourceNotificationCount = 1,
                    sourceNotificationScanAgeMillis = 5 * 60_000L
                )
            )
        )
    }

    private fun snapshot(
        listenerState: BridgeHealthEvaluator.ListenerState =
            BridgeHealthEvaluator.ListenerState.HEALTHY,
        glucoseState: BridgeHealthEvaluator.GlucoseState =
            BridgeHealthEvaluator.GlucoseState.FRESH,
        sourceNotificationCount: Int = 0,
        sourceNotificationScanAgeMillis: Long? = null
    ) = BridgeHealthEvaluator.Snapshot(
        evaluatedAt = 1L,
        listenerAccessEnabled = true,
        listenerConnected = listenerState == BridgeHealthEvaluator.ListenerState.HEALTHY,
        listenerHeartbeatAt = 1L,
        listenerHeartbeatAgeMillis = 0L,
        listenerState = listenerState,
        lastGlucoseAt = 1L,
        lastGlucoseObservedAt = 1L,
        glucoseAgeMillis = if (glucoseState == BridgeHealthEvaluator.GlucoseState.FRESH) {
            0L
        } else {
            BridgeHealthEvaluator.GLUCOSE_INTERRUPTED_MILLIS + 1L
        },
        sourceNotificationState = SiliconConnectionStore.NotificationState.CLEAR,
        glucoseState = glucoseState,
        overallState = if (glucoseState == BridgeHealthEvaluator.GlucoseState.FRESH) {
            BridgeHealthEvaluator.OverallState.NORMAL
        } else {
            BridgeHealthEvaluator.OverallState.PROBLEM
        },
        sourceNotificationCount = sourceNotificationCount,
        sourceNotificationScanAgeMillis = sourceNotificationScanAgeMillis
    )
}
