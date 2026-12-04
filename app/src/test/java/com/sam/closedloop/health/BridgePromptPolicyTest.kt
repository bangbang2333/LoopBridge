package com.sam.closedloop.health

import com.sam.closedloop.data.SiliconConnectionStore
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgePromptPolicyTest {
    @Test
    fun normalDeliveryDelayDoesNotShowModal() {
        val health = snapshot(
            glucoseState = BridgeHealthEvaluator.GlucoseState.DELAYED,
            glucoseAgeMillis = 7 * 60_000L + 30_000L
        )
        assertFalse(BridgePromptPolicy.shouldShowModal(health))
        assertTrue(
            BridgePromptPolicy.shouldResolveDisplayedModal(health)
        )
    }

    @Test
    fun fullyHealthySnapshotResolvesDisplayedModal() {
        val health = snapshot()
        assertFalse(BridgePromptPolicy.shouldShowModal(health))
        assertTrue(BridgePromptPolicy.shouldResolveDisplayedModal(health))
    }

    @Test
    fun persistentProblemDoesNotResolveDisplayedModal() {
        val health = snapshot(
            glucoseState = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            glucoseAgeMillis = BridgeHealthEvaluator.GLUCOSE_INTERRUPTED_MILLIS + 1L
        )
        assertTrue(BridgePromptPolicy.shouldShowModal(health))
        assertFalse(
            BridgePromptPolicy.shouldResolveDisplayedModal(health)
        )
    }

    @Test
    fun visibleSourceNotificationPreventsWrongSourceRepairModal() {
        val health = snapshot(
            glucoseState = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            glucoseAgeMillis = BridgeHealthEvaluator.GLUCOSE_INTERRUPTED_MILLIS + 1L,
            sourceNotificationCount = 1,
            sourceNotificationScanAgeMillis = 100L
        )
        assertFalse(BridgePromptPolicy.shouldShowModal(health))
        assertTrue(BridgePromptPolicy.shouldResolveDisplayedModal(health))
    }

    @Test
    fun historicalSourceCountDoesNotSuppressCurrentProblem() {
        val health = snapshot(
            glucoseState = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            glucoseAgeMillis = BridgeHealthEvaluator.GLUCOSE_INTERRUPTED_MILLIS + 1L,
            sourceNotificationCount = 1,
            sourceNotificationScanAgeMillis = 5 * 60_000L
        )

        assertTrue(BridgePromptPolicy.shouldShowModal(health))
    }

    @Test
    fun sourceRecoveryToDelayedStateResolvesDisplayedModal() {
        val health = snapshot(
            glucoseState = BridgeHealthEvaluator.GlucoseState.DELAYED,
            glucoseAgeMillis = 9 * 60_000L
        )
        assertTrue(
            BridgePromptPolicy.shouldResolveDisplayedModal(health)
        )
    }

    @Test
    fun startingListenerDoesNotInterruptUser() {
        val health = snapshot(
            listenerState = BridgeHealthEvaluator.ListenerState.STARTING,
            glucoseState = BridgeHealthEvaluator.GlucoseState.WAITING,
            glucoseAgeMillis = null
        )
        assertFalse(
            BridgePromptPolicy.shouldShowModal(health)
        )
        assertTrue(
            BridgePromptPolicy.shouldResolveDisplayedModal(health)
        )
    }

    @Test
    fun waitingForFirstReadingDoesNotInterruptUser() {
        assertFalse(
            BridgePromptPolicy.shouldShowModal(
                snapshot(
                    glucoseState = BridgeHealthEvaluator.GlucoseState.WAITING,
                    glucoseAgeMillis = null
                )
            )
        )
    }

    @Test
    fun briefExplicitSourceProblemDoesNotShowModal() {
        assertFalse(
            BridgePromptPolicy.shouldShowModal(
                snapshot(
                    glucoseState = BridgeHealthEvaluator.GlucoseState.SOURCE_UNAVAILABLE,
                    glucoseAgeMillis = 8 * 60_000L
                )
            )
        )
    }

    @Test
    fun persistentExplicitSourceProblemShowsModal() {
        assertTrue(
            BridgePromptPolicy.shouldShowModal(
                snapshot(
                    glucoseState = BridgeHealthEvaluator.GlucoseState.SOURCE_DISCONNECTED,
                    glucoseAgeMillis = BridgeHealthEvaluator.GLUCOSE_INTERRUPTED_MILLIS
                )
            )
        )
    }

    @Test
    fun unresponsiveListenerShowsModalImmediately() {
        assertTrue(
            BridgePromptPolicy.shouldShowModal(
                snapshot(listenerState = BridgeHealthEvaluator.ListenerState.UNRESPONSIVE)
            )
        )
    }

    private fun snapshot(
        listenerState: BridgeHealthEvaluator.ListenerState =
            BridgeHealthEvaluator.ListenerState.HEALTHY,
        glucoseState: BridgeHealthEvaluator.GlucoseState =
            BridgeHealthEvaluator.GlucoseState.FRESH,
        glucoseAgeMillis: Long? = 0L,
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
        glucoseAgeMillis = glucoseAgeMillis,
        sourceNotificationState = SiliconConnectionStore.NotificationState.CLEAR,
        glucoseState = glucoseState,
        overallState = if (listenerState == BridgeHealthEvaluator.ListenerState.HEALTHY &&
            glucoseState == BridgeHealthEvaluator.GlucoseState.FRESH
        ) {
            BridgeHealthEvaluator.OverallState.NORMAL
        } else {
            BridgeHealthEvaluator.OverallState.PROBLEM
        },
        sourceNotificationCount = sourceNotificationCount,
        sourceNotificationScanAgeMillis = sourceNotificationScanAgeMillis
    )
}
