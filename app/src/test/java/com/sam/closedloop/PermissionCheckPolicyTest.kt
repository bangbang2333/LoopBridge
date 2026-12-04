package com.sam.closedloop

import com.sam.closedloop.data.SiliconConnectionStore
import com.sam.closedloop.health.BridgeHealthEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionCheckPolicyTest {
    @Test
    fun mergedReadingRequiresSourcePermissionListenerAndFreshData() {
        val ready = healthySnapshot()
        assertEquals(true, PermissionReadingPolicy.state(ready))
        assertEquals(false, PermissionReadingPolicy.state(ready.copy(sourceSelected = false)))
        assertEquals(false, PermissionReadingPolicy.state(ready.copy(listenerAccessEnabled = false)))
        assertEquals(false, PermissionReadingPolicy.state(ready.copy(
            listenerState = BridgeHealthEvaluator.ListenerState.UNRESPONSIVE
        )))
        BridgeHealthEvaluator.GlucoseState.entries.filter {
            it != BridgeHealthEvaluator.GlucoseState.FRESH
        }.forEach { glucose ->
            assertFalse(PermissionReadingPolicy.state(ready.copy(glucoseState = glucose)) == true)
        }
        assertEquals(null, PermissionReadingPolicy.state(ready.copy(
            listenerState = BridgeHealthEvaluator.ListenerState.STARTING
        )))
    }

    @Test
    fun mergedReadingRetainsTheCorrectRepairEntryForEachFailure() {
        val ready = healthySnapshot()
        assertEquals(PermissionReadingPolicy.Action.SOURCE_APP,
            PermissionReadingPolicy.action(ready.copy(sourceSelected = false, listenerAccessEnabled = false)))
        assertEquals(PermissionReadingPolicy.Action.NOTIFICATION_ACCESS,
            PermissionReadingPolicy.action(ready.copy(listenerAccessEnabled = false)))
        assertEquals(PermissionReadingPolicy.Action.LISTENER_RECOVERY,
            PermissionReadingPolicy.action(ready.copy(listenerState = BridgeHealthEvaluator.ListenerState.UNRESPONSIVE)))
        assertEquals(PermissionReadingPolicy.Action.SOURCE_APP,
            PermissionReadingPolicy.action(ready.copy(glucoseState = BridgeHealthEvaluator.GlucoseState.INTERRUPTED)))
    }

    private fun healthySnapshot() = BridgeHealthEvaluator.Snapshot(
        evaluatedAt = 1_000L,
        listenerAccessEnabled = true,
        listenerConnected = true,
        listenerHeartbeatAt = 1_000L,
        listenerHeartbeatAgeMillis = 0L,
        listenerState = BridgeHealthEvaluator.ListenerState.HEALTHY,
        lastGlucoseAt = 1_000L,
        lastGlucoseObservedAt = 1_000L,
        glucoseAgeMillis = 0L,
        sourceNotificationState = SiliconConnectionStore.NotificationState.CLEAR,
        glucoseState = BridgeHealthEvaluator.GlucoseState.FRESH,
        overallState = BridgeHealthEvaluator.OverallState.NORMAL
    )

    @Test
    fun healthyStateFinishesAfterQuickVisualConfirmation() {
        assertFalse(shouldFinish(elapsedMillis = 349, listenerHealthy = true, sourceFresh = true))
        assertTrue(shouldFinish(elapsedMillis = 350, listenerHealthy = true, sourceFresh = true))
    }

    @Test
    fun disabledListenerDoesNotWaitForImpossibleSourceRefresh() {
        assertTrue(
            PermissionCheckPolicy.shouldFinish(
                elapsedMillis = 350,
                listenerAccessEnabled = false,
                listenerHealthy = false,
                initialSourceFresh = false,
                currentSourceFresh = false
            )
        )
    }

    @Test
    fun recoveryWaitIsBoundedWithoutBlockingThePage() {
        assertFalse(shouldFinish(elapsedMillis = 1_999, listenerHealthy = false, sourceFresh = false))
        assertTrue(shouldFinish(elapsedMillis = 2_000, listenerHealthy = false, sourceFresh = false))
        assertTrue(shouldFinish(elapsedMillis = 3_000, listenerHealthy = false, sourceFresh = false))
    }

    private fun shouldFinish(
        elapsedMillis: Long,
        listenerHealthy: Boolean,
        sourceFresh: Boolean
    ): Boolean = PermissionCheckPolicy.shouldFinish(
        elapsedMillis = elapsedMillis,
        listenerAccessEnabled = true,
        listenerHealthy = listenerHealthy,
        initialSourceFresh = sourceFresh,
        currentSourceFresh = sourceFresh
    )
}
