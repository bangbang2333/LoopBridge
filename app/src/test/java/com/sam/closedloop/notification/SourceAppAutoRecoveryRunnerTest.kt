package com.sam.closedloop.notification

import com.sam.closedloop.health.BridgeHealthEvaluator.GlucoseState
import org.junit.Assert.*
import org.junit.Test

class SourceAppAutoRecoveryRunnerTest {
    private val now = 1_800_000_000_000L
    private val due = SourceAppAutoRecoveryPolicy.Input("com.sisensing.omlgs1", now - 600_000L,
        GlucoseState.INTERRUPTED, now, 2_000_000L, 7)
    private var stored = SourceAppAutoRecoveryRunner.Stored(null, null)
    private var writes = 0
    private var launches = 0
    private fun commit(old: SourceAppAutoRecoveryRunner.Stored, new: SourceAppAutoRecoveryPolicy.State): SourceAppAutoRecoveryRunner.Commit {
        if (old != stored) return SourceAppAutoRecoveryRunner.Commit.MISMATCH
        stored = SourceAppAutoRecoveryRunner.Stored((++writes).toString(), new)
        return SourceAppAutoRecoveryRunner.Commit.UPDATED
    }
    private fun run(input: () -> SourceAppAutoRecoveryPolicy.Input? = { due },
        save: (SourceAppAutoRecoveryRunner.Stored, SourceAppAutoRecoveryPolicy.State) -> SourceAppAutoRecoveryRunner.Commit = ::commit,
        committed: (SourceAppAutoRecoveryPolicy.Input, SourceAppAutoRecoveryPolicy.State?, SourceAppAutoRecoveryPolicy.Decision) -> Unit = { _, _, _ -> },
        launch: (String) -> Boolean = { launches++; true }) = SourceAppAutoRecoveryRunner.run(
        input, { stored }, save, committed, launch)

    @Test fun `durable claim and event happen before launch`() {
        val steps = mutableListOf<String>()
        val result = run(save = { old, next -> steps += "commit"; commit(old, next) },
            committed = { _, _, _ -> steps += "event" },
            launch = { assertEquals(1, stored.state?.attemptCount); steps += "launch"; true })
        assertEquals(listOf("commit", "event", "launch"), steps)
        assertEquals(SourceAppAutoRecoveryRunner.Outcome.REQUEST_DISPATCHED, result.outcome)
    }

    @Test fun `commit failure never launches`() {
        val result = run(save = { _, _ -> SourceAppAutoRecoveryRunner.Commit.FAILED })
        assertEquals(SourceAppAutoRecoveryRunner.Outcome.COMMIT_FAILED, result.outcome)
        assertEquals(0, launches)
    }

    @Test fun `two independent callers cannot dispatch the same attempt`() {
        assertEquals(SourceAppAutoRecoveryRunner.Outcome.REQUEST_DISPATCHED, run().outcome)
        assertEquals(SourceAppAutoRecoveryRunner.Outcome.OBSERVED, run().outcome)
        assertEquals(1, launches)
        assertEquals(1, writes)
    }

    @Test fun `losing a CAS race observes the other process claim instead of launching`() {
        val result = run(save = { old, next ->
            commit(old, next)
            SourceAppAutoRecoveryRunner.Commit.MISMATCH
        })
        assertEquals(SourceAppAutoRecoveryRunner.Outcome.OBSERVED, result.outcome)
        assertEquals(0, launches)
        assertEquals(1, writes)
    }

    @Test fun `persistent contention is bounded and does not launch`() {
        var tries = 0
        val result = run(save = { _, _ -> tries++; SourceAppAutoRecoveryRunner.Commit.MISMATCH })
        assertEquals(SourceAppAutoRecoveryRunner.Outcome.CONTENDED, result.outcome)
        assertEquals(3, tries)
        assertEquals(0, launches)
    }

    @Test fun `fresh data arriving between claim and launch cancels external action`() {
        var reads = 0
        val result = run(input = {
            if (reads++ == 0) due else due.copy(lastGlucoseAt = now, glucoseState = GlucoseState.FRESH)
        })
        assertEquals(SourceAppAutoRecoveryRunner.Outcome.CANCELLED, result.outcome)
        assertEquals(0, launches)
    }

    @Test fun `source switch between claim and launch cannot open the former source`() {
        var reads = 0
        val result = run(input = { if (reads++ == 0) due else due.copy(sourcePackage = "com.ottai.tag") })
        assertEquals(SourceAppAutoRecoveryRunner.Outcome.CANCELLED, result.outcome)
        assertEquals(0, launches)
    }

    @Test fun `authorization disappearing after claim cancels launch`() {
        var reads = 0
        val result = run(input = { if (reads++ == 0) due else null })
        assertEquals(SourceAppAutoRecoveryRunner.Outcome.CANCELLED, result.outcome)
        assertEquals(0, launches)
    }

    @Test fun `ineligible caller does not initialize state or launch`() {
        assertEquals(SourceAppAutoRecoveryRunner.Outcome.INELIGIBLE, run(input = { null }).outcome)
        assertEquals(0, writes)
        assertEquals(0, launches)
    }

    @Test fun `another process clearing the incident after claim cancels launch`() {
        val result = run(committed = { _, _, _ -> stored = SourceAppAutoRecoveryRunner.Stored("other", null) })
        assertEquals(SourceAppAutoRecoveryRunner.Outcome.CANCELLED, result.outcome)
        assertEquals(0, launches)
    }

    @Test fun `launch failure still waits ten minutes before next attempt`() {
        val failed = run(launch = { launches++; false })
        assertEquals(SourceAppAutoRecoveryRunner.Outcome.LAUNCH_FAILED, failed.outcome)
        assertEquals(SourceAppAutoRecoveryRunner.Outcome.OBSERVED, run().outcome)
        assertEquals(1, launches)
        val next = run(input = { due.copy(nowWall = now + 600_000L, nowElapsed = due.nowElapsed + 600_000L) })
        assertEquals(SourceAppAutoRecoveryRunner.Outcome.REQUEST_DISPATCHED, next.outcome)
        assertEquals(2, launches)
    }

    @Test fun `healthy repeated checks neither write state nor launch repeatedly`() {
        val healthy = due.copy(lastGlucoseAt = now, glucoseState = GlucoseState.FRESH)
        run(input = { healthy })
        repeat(10) { run(input = { healthy }) }
        assertEquals(1, writes)
        assertEquals(0, launches)
    }
}
