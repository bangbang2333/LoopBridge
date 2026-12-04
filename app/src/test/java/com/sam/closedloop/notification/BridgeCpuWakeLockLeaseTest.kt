package com.sam.closedloop.notification

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeCpuWakeLockLeaseTest {
    @Test fun explicitReleaseRemovesThePendingTimeoutWithoutASecondRelease() {
        val executor = ScheduledThreadPoolExecutor(1).apply { removeOnCancelPolicy = true }
        val outcomes = mutableListOf<String>()
        val lease = BridgeCpuWakeLock.Lease { outcomes += it }
        try {
            val future = executor.schedule({ lease.release("TIMEOUT") }, 1, TimeUnit.DAYS)
            lease.attachTimeout(future)
            assertEquals(1, executor.queue.size)

            lease.release("PROCESSING_FINISHED")
            lease.close()
            lease.release("TIMEOUT")

            assertTrue(future.isCancelled)
            assertTrue(executor.queue.isEmpty())
            assertEquals(listOf("PROCESSING_FINISHED"), outcomes)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test fun releaseBeforeTheScheduledFutureIsAttachedStillCancelsIt() {
        val outcomes = mutableListOf<String>()
        val lease = BridgeCpuWakeLock.Lease { outcomes += it }
        lease.close()
        val future = RecordingFuture()

        lease.attachTimeout(future)
        lease.release("TIMEOUT")

        assertTrue(future.isCancelled)
        assertEquals(1, future.cancelCalls.get())
        assertEquals(listOf("CLOSED"), outcomes)
    }

    @Test fun timeoutWinningBeforeAttachmentCannotBeReleasedAgainByTheCaller() {
        val outcomes = mutableListOf<String>()
        val lease = BridgeCpuWakeLock.Lease { outcomes += it }
        // schedule() may execute its runnable before returning its Future to the caller.
        lease.release("TIMEOUT")
        val future = RecordingFuture()
        lease.attachTimeout(future)
        lease.release("PROCESSING_FINISHED")

        assertTrue(future.isCancelled)
        assertEquals(listOf("TIMEOUT"), outcomes)
    }

    @Test fun concurrentAttachmentAndReleaseNeverLeaveATimerBehind() {
        val executor = Executors.newFixedThreadPool(2)
        try {
            repeat(64) {
                val released = AtomicInteger()
                val lease = BridgeCpuWakeLock.Lease { released.incrementAndGet() }
                val future = RecordingFuture()
                val start = CountDownLatch(1)
                val attach = executor.submit { start.await(); lease.attachTimeout(future) }
                val release = executor.submit { start.await(); lease.release("FINISHED") }
                start.countDown()
                attach.get(5, TimeUnit.SECONDS)
                release.get(5, TimeUnit.SECONDS)

                assertEquals(1, released.get())
                assertTrue(future.isCancelled)
                assertEquals(1, future.cancelCalls.get())
            }
        } finally {
            executor.shutdownNow()
        }
    }

    @Test fun competingTimeoutAndExplicitReleaseExecuteTheReleaseActionOnce() {
        val executor = Executors.newFixedThreadPool(2)
        try {
            val released = AtomicInteger()
            val lease = BridgeCpuWakeLock.Lease { released.incrementAndGet() }
            val future = RecordingFuture()
            lease.attachTimeout(future)
            val start = CountDownLatch(1)
            val timeout = executor.submit { start.await(); lease.release("TIMEOUT") }
            val explicit = executor.submit { start.await(); lease.close() }
            start.countDown()
            timeout.get(5, TimeUnit.SECONDS)
            explicit.get(5, TimeUnit.SECONDS)

            assertEquals(1, released.get())
            assertEquals(1, future.cancelCalls.get())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test fun timerCancellationFailureCannotPreventReleasingTheWakeLock() {
        val released = AtomicInteger()
        val lease = BridgeCpuWakeLock.Lease { released.incrementAndGet() }
        lease.attachTimeout(RecordingFuture(throwOnCancel = true))
        lease.close()
        lease.close()
        assertEquals(1, released.get())
    }

    private class RecordingFuture(private val throwOnCancel: Boolean = false) : Future<Unit> {
        val cancelCalls = AtomicInteger()
        private val cancelled = AtomicBoolean()

        override fun cancel(mayInterruptIfRunning: Boolean): Boolean {
            cancelCalls.incrementAndGet()
            if (throwOnCancel) error("Injected cancellation failure")
            return cancelled.compareAndSet(false, true)
        }

        override fun isCancelled(): Boolean = cancelled.get()
        override fun isDone(): Boolean = cancelled.get()
        override fun get() = Unit
        override fun get(timeout: Long, unit: TimeUnit) = Unit
    }
}
