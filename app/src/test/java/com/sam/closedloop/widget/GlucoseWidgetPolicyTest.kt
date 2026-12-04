package com.sam.closedloop.widget

import com.sam.closedloop.health.BridgeHealthEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseWidgetPolicyTest {
    @Test
    fun unselectedSourceDoesNotShowReadingOrConnectionFailure() {
        val decision = GlucoseWidgetPolicy.decide(
            locallyAuthorized = true,
            restricted = false,
            listenerState = BridgeHealthEvaluator.ListenerState.UNRESPONSIVE,
            glucoseState = BridgeHealthEvaluator.GlucoseState.WAITING,
            overallState = BridgeHealthEvaluator.OverallState.WAITING,
            sourceSelected = false
        )
        assertEquals("请选择动态来源", decision.statusText)
        assertEquals(GlucoseWidgetPolicy.Tone.WAITING, decision.tone)
        assertFalse(decision.showReading)
    }

    @Test
    fun `fresh healthy glucose is visible`() {
        val decision = decide(
            listener = BridgeHealthEvaluator.ListenerState.HEALTHY,
            glucose = BridgeHealthEvaluator.GlucoseState.FRESH,
            overall = BridgeHealthEvaluator.OverallState.NORMAL
        )

        assertEquals("正常", decision.statusText)
        assertEquals(GlucoseWidgetPolicy.Tone.NORMAL, decision.tone)
        assertTrue(decision.showReading)
    }

    @Test
    fun `brief delay keeps last reading but marks it delayed`() {
        val decision = decide(
            listener = BridgeHealthEvaluator.ListenerState.HEALTHY,
            glucose = BridgeHealthEvaluator.GlucoseState.DELAYED,
            overall = BridgeHealthEvaluator.OverallState.DELAYED
        )

        assertEquals("更新延迟", decision.statusText)
        assertTrue(decision.showReading)
    }

    @Test
    fun `fresh reading stays visible while listener heartbeat recovers`() {
        val decision = decide(
            listener = BridgeHealthEvaluator.ListenerState.UNRESPONSIVE,
            glucose = BridgeHealthEvaluator.GlucoseState.FRESH,
            overall = BridgeHealthEvaluator.OverallState.PROBLEM
        )

        assertEquals("正在恢复", decision.statusText)
        assertEquals(GlucoseWidgetPolicy.Tone.WAITING, decision.tone)
        assertTrue(decision.showReading)
    }

    @Test
    fun `delayed reading stays visible while listener heartbeat recovers`() {
        val decision = decide(
            listener = BridgeHealthEvaluator.ListenerState.UNRESPONSIVE,
            glucose = BridgeHealthEvaluator.GlucoseState.DELAYED,
            overall = BridgeHealthEvaluator.OverallState.PROBLEM
        )

        assertEquals("更新延迟", decision.statusText)
        assertEquals(GlucoseWidgetPolicy.Tone.WAITING, decision.tone)
        assertTrue(decision.showReading)
    }

    @Test
    fun `starting listener keeps a fresh cached reading visible`() {
        val decision = decide(
            listener = BridgeHealthEvaluator.ListenerState.STARTING,
            glucose = BridgeHealthEvaluator.GlucoseState.FRESH,
            overall = BridgeHealthEvaluator.OverallState.WAITING
        )

        assertEquals("正在恢复", decision.statusText)
        assertTrue(decision.showReading)
    }

    @Test
    fun `disabled notification access hides cached reading`() {
        val decision = decide(
            listener = BridgeHealthEvaluator.ListenerState.DISABLED,
            glucose = BridgeHealthEvaluator.GlucoseState.FRESH,
            overall = BridgeHealthEvaluator.OverallState.PROBLEM
        )

        assertEquals("需要处理", decision.statusText)
        assertFalse(decision.showReading)
    }

    @Test
    fun `interrupted data never presents the old value as current`() {
        val decision = decide(
            listener = BridgeHealthEvaluator.ListenerState.HEALTHY,
            glucose = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            overall = BridgeHealthEvaluator.OverallState.PROBLEM
        )

        assertEquals("未读到新血糖", decision.statusText)
        assertFalse(decision.showReading)
    }

    @Test
    fun `source disconnection directly names missing cgm data`() {
        val decision = decide(
            listener = BridgeHealthEvaluator.ListenerState.HEALTHY,
            glucose = BridgeHealthEvaluator.GlucoseState.SOURCE_DISCONNECTED,
            overall = BridgeHealthEvaluator.OverallState.PROBLEM
        )

        assertEquals("血糖仪连接中断", decision.statusText)
        assertFalse(decision.showReading)
    }

    @Test
    fun `explicit unavailable source does not look like an assistant parsing failure`() {
        val decision = decide(
            listener = BridgeHealthEvaluator.ListenerState.HEALTHY,
            glucose = BridgeHealthEvaluator.GlucoseState.SOURCE_UNAVAILABLE,
            overall = BridgeHealthEvaluator.OverallState.PROBLEM
        )

        assertEquals("血糖仪无可用数据", decision.statusText)
        assertFalse(decision.showReading)
    }

    @Test
    fun `authorization restrictions hide the reading`() {
        val unactivated = GlucoseWidgetPolicy.decide(
            locallyAuthorized = false,
            restricted = false,
            listenerState = null,
            glucoseState = null,
            overallState = null
        )
        val revoked = GlucoseWidgetPolicy.decide(
            locallyAuthorized = true,
            restricted = true,
            listenerState = BridgeHealthEvaluator.ListenerState.HEALTHY,
            glucoseState = BridgeHealthEvaluator.GlucoseState.FRESH,
            overallState = BridgeHealthEvaluator.OverallState.NORMAL
        )

        assertEquals("需要激活", unactivated.statusText)
        assertEquals("需要处理", revoked.statusText)
        assertFalse(unactivated.showReading)
        assertFalse(revoked.showReading)
    }

    private fun decide(
        listener: BridgeHealthEvaluator.ListenerState,
        glucose: BridgeHealthEvaluator.GlucoseState,
        overall: BridgeHealthEvaluator.OverallState
    ) = GlucoseWidgetPolicy.decide(
        locallyAuthorized = true,
        restricted = false,
        listenerState = listener,
        glucoseState = glucose,
        overallState = overall
    )
}
