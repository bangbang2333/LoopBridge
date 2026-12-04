package com.sam.closedloop.notification

import com.sam.closedloop.data.GlucoseDataLossAlertState
import com.sam.closedloop.health.BridgeHealthEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseDataLossAlertPolicyTest {
    private val source = "com.example.cgm"
    private val now = 100 * 60_000L
    private val nowElapsed = 80 * 60_000L

    @Test
    fun firstReadingGraceDoesNotInheritTheOldSourceAlarm() {
        var previous = GlucoseDataLossAlertState(sourcePackage = "old",
            incidentStartedAt = now - 30 * 60_000L)
        for (elapsed in listOf(0L, 420_000L, 420_001L, 600_000L, 600_001L)) {
            val glucose = BridgeHealthEvaluator.evaluateGlucoseState(null,
                com.sam.closedloop.data.SiliconConnectionStore.NotificationState.CLEAR, elapsed)
            val decision = GlucoseDataLossAlertPolicy.evaluate(
                input(BridgeHealthEvaluator.ListenerState.HEALTHY, glucose, 0L,
                    evaluatedAt = now + elapsed, evaluatedElapsed = nowElapsed + elapsed), previous)
            assertFalse(decision.shouldAttemptSound)
            if (elapsed <= 420_000L) assertEquals(0L, decision.nextState.incidentStartedAt)
            else assertEquals(now + 420_001L, decision.nextState.incidentStartedAt)
            previous = decision.nextState
        }
    }

    @Test
    fun `fresh glucose keeps monitoring armed without an incident`() {
        val decision = evaluate(
            listener = BridgeHealthEvaluator.ListenerState.HEALTHY,
            glucose = BridgeHealthEvaluator.GlucoseState.FRESH,
            lastGlucoseAt = now - 60_000L
        )

        assertFalse(decision.shouldAttemptSound)
        assertNull(decision.problemKind)
        assertEquals(0L, decision.nextState.incidentStartedAt)
    }

    @Test
    fun `first sensor initialization does not start a false alarm`() {
        val decision = evaluate(
            listener = BridgeHealthEvaluator.ListenerState.HEALTHY,
            glucose = BridgeHealthEvaluator.GlucoseState.SOURCE_WAITING,
            lastGlucoseAt = 0L
        )

        assertEquals("expected_wait", decision.reason)
        assertEquals(0L, decision.nextState.incidentStartedAt)
        assertFalse(decision.shouldAttemptSound)
    }

    @Test
    fun `twenty minute stale glucose triggers at the configured data age`() {
        val baseline = GlucoseDataLossAlertState(sourcePackage = source)
        val lastGlucoseAt = now - 20 * 60_000L
        val decision = evaluate(
            listener = BridgeHealthEvaluator.ListenerState.HEALTHY,
            glucose = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            lastGlucoseAt = lastGlucoseAt,
            previous = baseline
        )

        assertTrue(decision.shouldAttemptSound)
        assertEquals(lastGlucoseAt, decision.nextState.incidentStartedAt)
        assertEquals(now, decision.dueAt)
    }

    @Test
    fun `increasing interval postpones the same continuous incident`() {
        val incidentStartedAt = now - 20 * 60_000L
        val previous = GlucoseDataLossAlertState(
            sourcePackage = source,
            incidentStartedAt = incidentStartedAt,
            problemKind = GlucoseDataLossAlertPolicy.ProblemKind.DATA_INTERRUPTED.name
        )
        val decision = evaluate(
            listener = BridgeHealthEvaluator.ListenerState.HEALTHY,
            glucose = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            lastGlucoseAt = incidentStartedAt,
            delayMinutes = 30,
            previous = previous
        )

        assertFalse(decision.shouldAttemptSound)
        assertEquals(incidentStartedAt + 30 * 60_000L, decision.dueAt)
    }

    @Test
    fun `unsupported interval falls back to twenty minutes`() {
        val incidentStartedAt = now - 20 * 60_000L
        val decision = evaluate(
            listener = BridgeHealthEvaluator.ListenerState.HEALTHY,
            glucose = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            lastGlucoseAt = incidentStartedAt,
            delayMinutes = 22,
            previous = GlucoseDataLossAlertState(sourcePackage = source)
        )

        assertTrue(decision.shouldAttemptSound)
        assertEquals(now, decision.dueAt)
    }

    @Test
    fun `continuous incident waits for the repeat interval after an alert`() {
        val previous = GlucoseDataLossAlertState(
            sourcePackage = source,
            incidentStartedAt = now - 30 * 60_000L,
            problemKind = GlucoseDataLossAlertPolicy.ProblemKind.DATA_INTERRUPTED.name,
            lastSoundAttemptAt = now - 10 * 60_000L,
            alertedAt = now - 10 * 60_000L
        )
        val decision = evaluate(
            listener = BridgeHealthEvaluator.ListenerState.HEALTHY,
            glucose = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            lastGlucoseAt = now - 30 * 60_000L,
            previous = previous
        )

        assertFalse(decision.shouldAttemptSound)
        assertEquals("waiting_for_repeat", decision.reason)
    }

    @Test
    fun `continuous incident repeats at the configured interval`() {
        val previousAlertAt = now - 20 * 60_000L
        val previous = GlucoseDataLossAlertState(
            sourcePackage = source,
            incidentStartedAt = now - 60 * 60_000L,
            problemKind = GlucoseDataLossAlertPolicy.ProblemKind.DATA_INTERRUPTED.name,
            lastSoundAttemptAt = previousAlertAt,
            alertedAt = previousAlertAt
        )
        val decision = evaluate(
            listener = BridgeHealthEvaluator.ListenerState.HEALTHY,
            glucose = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            lastGlucoseAt = now - 60 * 60_000L,
            previous = previous
        )

        assertTrue(decision.shouldAttemptSound)
        assertEquals(now, decision.dueAt)
        assertEquals("alert_due", decision.reason)
    }

    @Test
    fun `failed sound retries only after cooldown`() {
        val previous = GlucoseDataLossAlertState(
            sourcePackage = source,
            incidentStartedAt = now - 30 * 60_000L,
            problemKind = GlucoseDataLossAlertPolicy.ProblemKind.DATA_INTERRUPTED.name,
            lastSoundAttemptAt = now - 4 * 60_000L
        )
        val coolingDown = evaluate(
            listener = BridgeHealthEvaluator.ListenerState.HEALTHY,
            glucose = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            lastGlucoseAt = now - 30 * 60_000L,
            previous = previous
        )
        val retryDue = GlucoseDataLossAlertPolicy.evaluate(
            input(
                listener = BridgeHealthEvaluator.ListenerState.HEALTHY,
                glucose = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
                lastGlucoseAt = now - 30 * 60_000L,
                evaluatedAt = now + 60_000L
            ),
            previous
        )

        assertFalse(coolingDown.shouldAttemptSound)
        assertTrue(retryDue.shouldAttemptSound)
    }

    @Test
    fun `enabling during an old gap starts the twenty minute clock at enable time`() {
        val enabledAt = now - 5 * 60_000L
        val previous = GlucoseDataLossAlertState(
            sourcePackage = source,
            monitoringStartedAt = enabledAt,
            lastEvaluatedAt = enabledAt
        )
        val decision = evaluate(
            listener = BridgeHealthEvaluator.ListenerState.HEALTHY,
            glucose = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            lastGlucoseAt = now - 60 * 60_000L,
            previous = previous
        )

        assertEquals(enabledAt, decision.nextState.incidentStartedAt)
        assertFalse(decision.shouldAttemptSound)
    }

    @Test
    fun `source switch re-arms instead of inheriting the old source gap`() {
        val previous = GlucoseDataLossAlertState(
            sourcePackage = "com.example.old",
            incidentStartedAt = now - 60 * 60_000L,
            alertedAt = now - 40 * 60_000L
        )
        val decision = evaluate(
            listener = BridgeHealthEvaluator.ListenerState.HEALTHY,
            glucose = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            lastGlucoseAt = now - 60 * 60_000L,
            previous = previous
        )

        assertEquals(now, decision.nextState.incidentStartedAt)
        assertFalse(decision.shouldAttemptSound)
        assertEquals(0L, decision.nextState.alertedAt)
    }

    @Test
    fun `listener startup grace preserves but does not trigger an incident`() {
        val previous = GlucoseDataLossAlertState(
            sourcePackage = source,
            incidentStartedAt = now - 30 * 60_000L,
            problemKind = GlucoseDataLossAlertPolicy.ProblemKind.LISTENER_UNRESPONSIVE.name
        )
        val decision = evaluate(
            listener = BridgeHealthEvaluator.ListenerState.STARTING,
            glucose = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            lastGlucoseAt = now - 30 * 60_000L,
            previous = previous
        )

        assertEquals("expected_wait", decision.reason)
        assertEquals(previous.incidentStartedAt, decision.nextState.incidentStartedAt)
        assertFalse(decision.shouldAttemptSound)
    }

    @Test
    fun `fresh recovery clears incident and allows a later incident`() {
        val previous = GlucoseDataLossAlertState(
            sourcePackage = source,
            incidentStartedAt = now - 30 * 60_000L,
            alertedAt = now - 10 * 60_000L
        )
        val decision = evaluate(
            listener = BridgeHealthEvaluator.ListenerState.HEALTHY,
            glucose = BridgeHealthEvaluator.GlucoseState.FRESH,
            lastGlucoseAt = now - 60_000L,
            previous = previous
        )

        assertTrue(decision.recovered)
        assertEquals(0L, decision.nextState.incidentStartedAt)
        assertEquals(0L, decision.nextState.alertedAt)
    }

    @Test
    fun `wall clock jump re-arms instead of immediately sounding`() {
        val previous = GlucoseDataLossAlertState(
            sourcePackage = source,
            incidentStartedAt = now - 10 * 60_000L,
            lastEvaluatedAt = now - 60_000L,
            lastEvaluatedElapsed = nowElapsed - 60_000L
        )
        val jumpedInput = input(
            listener = BridgeHealthEvaluator.ListenerState.HEALTHY,
            glucose = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            lastGlucoseAt = now - 60 * 60_000L,
            evaluatedAt = now + 60 * 60_000L,
            evaluatedElapsed = nowElapsed + 60_000L
        )
        val decision = GlucoseDataLossAlertPolicy.evaluate(jumpedInput, previous)

        assertFalse(decision.shouldAttemptSound)
        assertEquals(jumpedInput.now, decision.nextState.incidentStartedAt)
    }

    private fun evaluate(
        listener: BridgeHealthEvaluator.ListenerState,
        glucose: BridgeHealthEvaluator.GlucoseState,
        lastGlucoseAt: Long,
        delayMinutes: Int = 20,
        previous: GlucoseDataLossAlertState = GlucoseDataLossAlertState()
    ): GlucoseDataLossAlertPolicy.Decision = GlucoseDataLossAlertPolicy.evaluate(
        input(listener, glucose, lastGlucoseAt, delayMinutes = delayMinutes),
        previous
    )

    private fun input(
        listener: BridgeHealthEvaluator.ListenerState,
        glucose: BridgeHealthEvaluator.GlucoseState,
        lastGlucoseAt: Long,
        delayMinutes: Int = 20,
        evaluatedAt: Long = now,
        evaluatedElapsed: Long = nowElapsed
    ) = GlucoseDataLossAlertPolicy.Input(
        enabled = true,
        delayMinutes = delayMinutes,
        sourcePackage = source,
        listenerState = listener,
        glucoseState = glucose,
        listenerHeartbeatAt = evaluatedAt - BridgeHealthEvaluator.LISTENER_FRESH_MILLIS,
        lastGlucoseAt = lastGlucoseAt,
        now = evaluatedAt,
        nowElapsed = evaluatedElapsed
    )
}
