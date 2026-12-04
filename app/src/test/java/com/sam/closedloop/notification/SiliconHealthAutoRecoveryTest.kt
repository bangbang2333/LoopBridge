package com.sam.closedloop.notification

import com.sam.closedloop.data.GlucoseSourceStore
import com.sam.closedloop.health.BridgeHealthEvaluator.GlucoseState
import org.junit.Assert.*
import org.junit.Test

class SiliconHealthAutoRecoveryTest {
    private val now = 1_800_000_000_000L
    private val due = SourceAppAutoRecoveryPolicy.Input("com.sibionics.gstoc", now - 645_000,
        GlucoseState.INTERRUPTED, now, 2_000_000, 7, "guiji-health")

    @Test fun `target cooldown survives a fresh reading`() {
        val claimed = SourceAppAutoRecoveryPolicy.evaluate(due, null).nextState
        val fresh = due.copy(lastGlucoseAt = now - 345_000, glucoseState = GlucoseState.FRESH)
        val recovered = SourceAppAutoRecoveryPolicy.evaluate(fresh, claimed)
        assertTrue(recovered.recovered)
        assertEquals(now, recovered.nextState.lastAttemptWall)
        val later = fresh.copy(nowWall = now + 300_000, nowElapsed = 2_300_000,
            glucoseState = GlucoseState.INTERRUPTED)
        assertFalse(SourceAppAutoRecoveryPolicy.evaluate(later, recovered.nextState).shouldLaunch)
        assertTrue(SourceAppAutoRecoveryPolicy.evaluate(later.copy(nowWall = now + 600_000,
            nowElapsed = 2_600_000), recovered.nextState).shouldLaunch)
    }

    private fun runCase(initial: SourceAppAutoRecoveryPolicy.Input = due,
        scan: () -> SourceAppAutoRecoveryPolicy.Input?): Pair<SourceAppAutoRecoveryRunner.Result, Int> {
        var current: SourceAppAutoRecoveryPolicy.Input? = initial
        var stored = SourceAppAutoRecoveryRunner.Stored(null, null)
        var launches = 0
        val result = SourceAppAutoRecoveryRunner.run(input = { current }, read = { stored },
            commit = { old, next ->
                assertEquals(old, stored)
                stored = SourceAppAutoRecoveryRunner.Stored("saved", next)
                SourceAppAutoRecoveryRunner.Commit.UPDATED
            }, committed = { _, _, _ -> }, launch = { launches++; true },
            preflight = { val next = scan(); if (next == null) false else { current = next; true } })
        return result to launches
    }

    @Test fun `pending fresh reading prevents launch`() {
        val r = runCase { due.copy(lastGlucoseAt = now - 345_000, glucoseState = GlucoseState.FRESH) }
        assertEquals(SourceAppAutoRecoveryRunner.Outcome.OBSERVED, r.first.outcome)
        assertEquals(0, r.second)
    }
    @Test fun `failed scan defers launch`() {
        val r = runCase { null }
        assertEquals(SourceAppAutoRecoveryRunner.Outcome.PREFLIGHT_DEFERRED, r.first.outcome)
        assertEquals(0, r.second)
    }
    @Test fun `confirmed old card still permits launch`() {
        assertEquals(1, runCase { due }.second)
    }
    @Test fun `source change cancels launch`() {
        val r = runCase { due.copy(sourcePackage = "com.sisensing.omlgs1", sourceId = "omron-dynamic") }
        assertEquals(SourceAppAutoRecoveryRunner.Outcome.CANCELLED, r.first.outcome)
        assertEquals(0, r.second)
    }
    @Test fun `all non targets retain old behavior without scanning`() {
        val sources = GlucoseSourceStore.supported().filter { it.id != "guiji-health" }
        assertTrue(sources.size >= 10)
        for (source in sources) {
            val input = due.copy(sourcePackage = source.packageName, sourceId = source.id)
            val claimed = SourceAppAutoRecoveryPolicy.evaluate(input, null).nextState
            val recovered = SourceAppAutoRecoveryPolicy.evaluate(input.copy(lastGlucoseAt = now,
                glucoseState = GlucoseState.FRESH), claimed)
            assertEquals(source.id, 0L, recovered.nextState.lastAttemptWall)
            assertEquals(source.id, 1, runCase(input) { error("Non-target scan: ${source.id}") }.second)
        }
        assertFalse(SourceAppAutoRecoveryPolicy.isSiliconHealth(due.copy(sourceId = "guiji-d")))
        assertFalse(SourceAppAutoRecoveryPolicy.isSiliconHealth(due.copy(sourcePackage = "com.sisensing.sisensingcgm")))
    }
}
