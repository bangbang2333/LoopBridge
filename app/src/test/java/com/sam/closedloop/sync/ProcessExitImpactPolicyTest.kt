package com.sam.closedloop.sync

import android.app.ApplicationExitInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessExitImpactPolicyTest {
    @Test
    fun cachedMainProcessReclaimIsNotACoreBridgeIncident() {
        val result = assess(
            processName = PACKAGE,
            reason = ApplicationExitInfo.REASON_LOW_MEMORY,
            importance = 400,
            description = "iAwareF[MemFreeLow](cch-empty)"
        )

        assertEquals(ProcessExitImpactPolicy.ProcessRole.MAIN, result.processRole)
        assertEquals(ProcessExitImpactPolicy.Impact.CACHED_PROCESS_RECLAIM, result.impact)
        assertFalse(result.requiresAttention)
    }

    @Test
    fun foregroundBridgeLowMemoryExitIsACoreIncident() {
        val result = assess(
            processName = "$PACKAGE:bridge",
            reason = ApplicationExitInfo.REASON_LOW_MEMORY,
            importance = 125,
            description = "iAwareF[LowMem](fg-service)"
        )

        assertEquals(ProcessExitImpactPolicy.ProcessRole.BRIDGE, result.processRole)
        assertEquals(ProcessExitImpactPolicy.Impact.CORE_FOREGROUND_PROCESS_EXIT, result.impact)
        assertTrue(result.requiresAttention)
    }

    @Test
    fun oemForegroundBridgeKillIsACoreIncidentEvenWhenReasonIsOther() {
        val result = assess(
            processName = "$PACKAGE:bridge",
            reason = ApplicationExitInfo.REASON_OTHER,
            importance = 125,
            description = "o-kill(4008)"
        )

        assertEquals(ProcessExitImpactPolicy.Impact.CORE_FOREGROUND_PROCESS_EXIT, result.impact)
        assertTrue(result.requiresAttention)
    }

    @Test
    fun cachedSwipeUpExitIsStillClassifiedAsForceStop() {
        val result = assess(
            processName = PACKAGE,
            reason = ApplicationExitInfo.REASON_OTHER,
            importance = 400,
            description = "SwipeUpClean"
        )

        assertEquals(ProcessExitImpactPolicy.Impact.FORCE_STOP, result.impact)
        assertTrue(result.requiresAttention)
    }

    @Test
    fun crashAlwaysRequiresAttentionEvenAtCachedImportance() {
        val result = assess(
            processName = PACKAGE,
            reason = ApplicationExitInfo.REASON_CRASH,
            importance = 400,
            description = null
        )

        assertEquals(ProcessExitImpactPolicy.Impact.CRASH_OR_ANR, result.impact)
        assertTrue(result.requiresAttention)
    }

    private fun assess(
        processName: String,
        reason: Int,
        importance: Int,
        description: String?
    ) = ProcessExitImpactPolicy.assess(
        appPackage = PACKAGE,
        processName = processName,
        reason = reason,
        importance = importance,
        description = description
    )

    private companion object {
        const val PACKAGE = "com.sam.closedloop"
    }
}
