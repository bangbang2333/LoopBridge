package com.sam.closedloop.notification

import com.sam.closedloop.health.BridgeHealthEvaluator.GlucoseState
import org.junit.Assert.*
import org.junit.Test

class SourceAppAutoRecoveryPolicyTest {
    private val base = 1_800_000_000_000L
    private val elapsed = 2_000_000L
    private val minute = 60_000L
    private val omron = "com.sisensing.omlgs1"
    private fun input(age: Long, advance: Long = 0L, state: GlucoseState = GlucoseState.INTERRUPTED,
        source: String = omron) = SourceAppAutoRecoveryPolicy.Input(
        source, base - age, state, base + advance, elapsed + advance, 7)
    private fun decide(input: SourceAppAutoRecoveryPolicy.Input, state: SourceAppAutoRecoveryPolicy.State? = null) =
        SourceAppAutoRecoveryPolicy.evaluate(input, state)

    @Test fun `first launch is not early but is due exactly at ten minutes`() {
        val before = decide(input(10 * minute - 1))
        assertFalse(before.shouldLaunch)
        assertEquals(1L, before.nextAttemptInMillis)
        val due = decide(input(10 * minute - 1, 1), before.nextState)
        assertTrue(due.shouldLaunch)
        assertEquals(1, due.nextState.attemptCount)
        assertEquals("FIRST_ATTEMPT_DUE", due.reason)
    }

    @Test fun `an already overdue selected source is attempted immediately after process startup`() {
        assertTrue(decide(input(30 * minute)).shouldLaunch)
    }

    @Test fun `seven minute warning does not start an extra ten minute countdown`() {
        val delayed = decide(input(7 * minute, state = GlucoseState.DELAYED))
        assertFalse(delayed.shouldLaunch)
        assertEquals(3 * minute, delayed.nextAttemptInMillis)
        assertTrue(decide(input(7 * minute, 3 * minute), delayed.nextState).shouldLaunch)
    }

    @Test fun `repeated scans cannot reset the first deadline`() {
        var state: SourceAppAutoRecoveryPolicy.State? = null
        for (seconds in 0..599 step 30) {
            val d = decide(input(0, seconds * 1_000L, GlucoseState.DELAYED), state)
            assertFalse(d.shouldLaunch)
            state = d.nextState
        }
        assertTrue(decide(input(0, 10 * minute), state).shouldLaunch)
    }

    @Test fun `repeat occurs ten minutes after the actual attempt and never on every tick`() {
        val first = decide(input(10 * minute))
        for (seconds in 0..599 step 30) {
            assertFalse(decide(input(10 * minute, seconds * 1_000L), first.nextState).shouldLaunch)
        }
        val second = decide(input(10 * minute, 10 * minute), first.nextState)
        assertTrue(second.shouldLaunch)
        assertEquals(2, second.nextState.attemptCount)
        assertEquals("RETRY_DUE", second.reason)
        assertTrue(decide(input(10 * minute, 20 * minute), second.nextState).shouldLaunch)
    }

    @Test fun `late execution does not catch up with a burst of overdue launches`() {
        val first = decide(input(120 * minute))
        assertTrue(first.shouldLaunch)
        val sameTick = decide(input(120 * minute), first.nextState)
        assertFalse(sameTick.shouldLaunch)
        assertEquals(10 * minute, sameTick.nextAttemptInMillis)
    }

    @Test fun `failed launch and successful request use the same persistent cooldown`() {
        // A claim is persisted before the OS call, independent of its return value.
        val claim = decide(input(10 * minute)).nextState
        assertFalse(decide(input(10 * minute, 9 * minute), claim.copy()).shouldLaunch)
        assertTrue(decide(input(10 * minute, 10 * minute), claim.copy()).shouldLaunch)
    }

    @Test fun `fresh validated reading stops the incident and later loss gets a new deadline`() {
        val first = decide(input(10 * minute))
        val freshInput = input(0, minute, GlucoseState.FRESH)
        val recovered = decide(freshInput, first.nextState)
        assertTrue(recovered.recovered)
        assertFalse(recovered.shouldLaunch)
        assertFalse(recovered.nextState.incidentActive)
        assertEquals(0, recovered.nextState.attemptCount)
        assertEquals(0L, recovered.nextState.lastAttemptWall)
        assertTrue(decide(input(0, 10 * minute), recovered.nextState).shouldLaunch)
    }

    @Test fun `healthy scans of the same reading need no repeated state write`() {
        val first = decide(input(minute, state = GlucoseState.FRESH))
        val again = decide(input(minute, minute, GlucoseState.FRESH), first.nextState)
        assertEquals(first.nextState, again.nextState)
        assertFalse(again.recovered)
    }

    @Test fun `old replayed readings do not constitute recovery`() {
        val first = decide(input(30 * minute))
        val replay = decide(input(30 * minute, minute), first.nextState)
        assertFalse(replay.recovered)
        assertFalse(replay.shouldLaunch)
        assertEquals(1, replay.nextState.attemptCount)
    }

    @Test fun `new but still stale reading does not reset retry cooldown`() {
        val first = decide(input(30 * minute))
        val staleNew = decide(input(20 * minute, minute), first.nextState)
        assertFalse(staleNew.recovered)
        assertFalse(staleNew.shouldLaunch)
        assertEquals(9 * minute, staleNew.nextAttemptInMillis)
    }

    @Test fun `first sensor warm up is excluded regardless of duration`() {
        val warm = input(0, state = GlucoseState.SOURCE_WAITING).copy(lastGlucoseAt = 0L)
        val first = decide(warm)
        val later = decide(warm.copy(nowWall = base + 120 * minute, nowElapsed = elapsed + 120 * minute), first.nextState)
        assertFalse(later.shouldLaunch)
        assertEquals("SENSOR_INITIALIZING", later.reason)
        assertEquals(first.nextState, later.nextState)
    }

    @Test fun `missing first data without warm up gets a ten minute observation window`() {
        val noData = input(0, state = GlucoseState.WAITING).copy(lastGlucoseAt = 0L)
        val start = decide(noData)
        assertEquals(10 * minute, start.nextAttemptInMillis)
        val later = noData.copy(nowWall = base + 10 * minute, nowElapsed = elapsed + 10 * minute)
        assertTrue(decide(later, start.nextState).shouldLaunch)
    }

    @Test fun `warm up time does not consume subsequent first data wait`() {
        val warm = input(0, state = GlucoseState.SOURCE_WAITING).copy(lastGlucoseAt = 0L)
        val start = decide(warm)
        val missing = warm.copy(glucoseState = GlucoseState.WAITING,
            nowWall = base + 120 * minute, nowElapsed = elapsed + 120 * minute)
        val d = decide(missing, start.nextState)
        assertFalse(d.shouldLaunch)
        assertEquals(10 * minute, d.nextAttemptInMillis)
    }

    @Test fun `source waiting after prior data does not mask a real outage`() {
        assertTrue(decide(input(10 * minute, state = GlucoseState.SOURCE_WAITING)).shouldLaunch)
    }

    @Test fun `all missing data variants use the same ten minute threshold`() {
        listOf(GlucoseState.WAITING, GlucoseState.SOURCE_WAITING, GlucoseState.SOURCE_DISCONNECTED,
            GlucoseState.SOURCE_UNAVAILABLE, GlucoseState.INTERRUPTED, GlucoseState.DELAYED).forEach {
            assertFalse(it.name, decide(input(9 * minute, state = it)).shouldLaunch)
            assertTrue(it.name, decide(input(10 * minute, state = it)).shouldLaunch)
        }
    }

    @Test fun `switching source never reuses previous source countdown or attempt count`() {
        val old = decide(input(30 * minute)).nextState
        val newSource = input(60 * minute, source = "com.ottai.tag")
        val changed = decide(newSource, old)
        assertFalse(changed.shouldLaunch)
        assertEquals(10 * minute, changed.nextAttemptInMillis)
        assertEquals(0, changed.nextState.attemptCount)
        assertTrue(decide(newSource.copy(nowWall = base + 10 * minute,
            nowElapsed = elapsed + 10 * minute), changed.nextState).shouldLaunch)
    }

    @Test fun `wall clock jumps do not accelerate or postpone same boot retry`() {
        val first = decide(input(10 * minute)).nextState
        for (wallJump in listOf(-24 * 60 * minute, 24 * 60 * minute)) {
            val early = input(10 * minute, 9 * minute).copy(nowWall = base + wallJump)
            assertFalse(decide(early, first).shouldLaunch)
            assertTrue(decide(early.copy(nowElapsed = elapsed + 10 * minute), first).shouldLaunch)
        }
    }

    @Test fun `wall clock jump cannot turn a two minute gap into a ten minute gap`() {
        val normal = decide(input(minute, state = GlucoseState.FRESH)).nextState
        val clockJump = input(minute, minute).copy(nowWall = base + 24 * 60 * minute)
        assertFalse(decide(clockJump, normal).shouldLaunch)
        assertEquals(2 * minute, decide(clockJump, normal).dataGapMillis)
    }

    @Test fun `reboot preserves a partially elapsed retry interval`() {
        val first = decide(input(10 * minute)).nextState
        val reboot = input(10 * minute, 5 * minute).copy(nowElapsed = 1_000L, bootCount = 8)
        val rebased = decide(reboot, first)
        assertFalse(rebased.shouldLaunch)
        assertEquals(5 * minute, rebased.nextAttemptInMillis)
        assertTrue(decide(reboot.copy(nowWall = reboot.nowWall + 5 * minute,
            nowElapsed = reboot.nowElapsed + 5 * minute), rebased.nextState).shouldLaunch)
    }

    @Test fun `reboot with backwards wall time cannot permanently suppress retries`() {
        val first = decide(input(10 * minute)).nextState
        val reboot = input(10 * minute).copy(nowWall = base - 24 * 60 * minute, nowElapsed = 1_000L, bootCount = 8)
        val rebased = decide(reboot, first)
        assertFalse(rebased.shouldLaunch)
        assertEquals(10 * minute, rebased.nextAttemptInMillis)
        assertTrue(decide(reboot.copy(nowWall = reboot.nowWall + 10 * minute,
            nowElapsed = reboot.nowElapsed + 10 * minute), rebased.nextState).shouldLaunch)
    }

    @Test fun `elapsed realtime fallback works if boot count is unavailable`() {
        val firstInput = input(10 * minute).copy(bootCount = -1)
        val first = decide(firstInput)
        assertFalse(decide(firstInput.copy(nowWall = base + minute, nowElapsed = elapsed + minute), first.nextState).shouldLaunch)
        assertTrue(decide(firstInput.copy(nowWall = base + 10 * minute, nowElapsed = elapsed + 10 * minute), first.nextState).shouldLaunch)
    }
}
