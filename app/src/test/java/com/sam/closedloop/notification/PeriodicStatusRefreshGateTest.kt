package com.sam.closedloop.notification

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class PeriodicStatusRefreshGateTest {
    @Test fun servicesShareOneCheckPerPeriod() {
        val gate = PeriodicStatusRefreshGate()
        val primary = requireNotNull(gate.claim(0))
        assertNull(gate.claim(0))
        gate.finish(primary, true)
        assertNull(gate.claim(15_000))
        assertNull(gate.claim(29_999))
        assertNotNull(gate.claim(30_000))
    }

    @Test fun failedPrimaryAllowsImmediateFallback() {
        val gate = PeriodicStatusRefreshGate()
        gate.finish(requireNotNull(gate.claim(1_000)), false)
        assertNotNull(gate.claim(1_001))
    }

    @Test fun stalledOwnerExpiresAndLateCompletionCannotClearItsReplacement() {
        val gate = PeriodicStatusRefreshGate()
        val old = requireNotNull(gate.claim(1_000))
        val replacement = requireNotNull(gate.claim(31_000))
        gate.finish(old, true)
        assertNull(gate.claim(31_001))
        gate.finish(replacement, true)
        assertNull(gate.claim(60_999))
        assertNotNull(gate.claim(61_000))
    }

    @Test fun concurrentServiceTicksHaveExactlyOneOwner() {
        val gate = PeriodicStatusRefreshGate()
        val executor = Executors.newFixedThreadPool(2)
        val start = CountDownLatch(1)
        try {
            val requests = (1..2).map { executor.submit<Boolean> {
                start.await()
                gate.claim(100) != null
            } }
            start.countDown()
            assertEquals(1, requests.count { it.get(2, TimeUnit.SECONDS) })
        } finally { executor.shutdownNow() }
    }

    @Test fun restartedClockDoesNotBlockChecks() {
        val gate = PeriodicStatusRefreshGate()
        gate.finish(requireNotNull(gate.claim(100_000)), true)
        assertNotNull(gate.claim(0))
    }
}
