package com.sam.closedloop.notification

import org.junit.Assert.assertEquals
import org.junit.Test

class SourceRecoveryHandoffTest {
    @Test fun `worker and keepalive signals cannot repeatedly dispatch the same handoff`() {
        val gate = SourceRecoveryHandoff()
        var calls = 0
        val dispatch = { calls++; true }
        assertEquals(SourceRecoveryHandoff.Outcome.REQUESTED, gate.request("health", 100_000L, dispatch))
        assertEquals(SourceRecoveryHandoff.Outcome.THROTTLED, gate.request("health", 100_001L, dispatch))
        assertEquals(SourceRecoveryHandoff.Outcome.THROTTLED, gate.request("health", 129_999L, dispatch))
        assertEquals(SourceRecoveryHandoff.Outcome.REQUESTED, gate.request("health", 130_000L, dispatch))
        assertEquals(2, calls)
    }

    @Test fun `service start rejection does not consume the next retry`() {
        val gate = SourceRecoveryHandoff()
        assertEquals(SourceRecoveryHandoff.Outcome.FAILED, gate.request("health", 100_000L) { false })
        assertEquals(SourceRecoveryHandoff.Outcome.REQUESTED, gate.request("health", 100_001L) { true })
    }

    @Test fun `handoff does not suppress a different selected source`() {
        val gate = SourceRecoveryHandoff()
        assertEquals(SourceRecoveryHandoff.Outcome.REQUESTED, gate.request("first", 100_000L) { true })
        assertEquals(SourceRecoveryHandoff.Outcome.REQUESTED, gate.request("second", 100_001L) { true })
    }

    @Test fun `rebased monotonic epoch does not leave recovery silenced`() {
        val gate = SourceRecoveryHandoff()
        assertEquals(SourceRecoveryHandoff.Outcome.REQUESTED, gate.request("health", 100_000L) { true })
        assertEquals(SourceRecoveryHandoff.Outcome.REQUESTED, gate.request("health", 1_000L) { true })
    }
}
