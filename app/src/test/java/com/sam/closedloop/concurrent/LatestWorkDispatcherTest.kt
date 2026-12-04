package com.sam.closedloop.concurrent

import org.junit.Assert.*
import org.junit.Test
import java.util.ArrayDeque
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

class LatestWorkDispatcherTest {
    @Test fun queuedRefreshesAreBoundedToTheLatestRequest() {
        val tasks = ArrayDeque<Runnable>()
        val dispatcher = LatestWorkDispatcher(Executor { tasks.add(it) })
        val displayed = mutableListOf<Int>()
        repeat(1000) { value -> dispatcher.submit { current -> if (current()) displayed += value } }
        assertEquals(1, tasks.size)
        tasks.remove().run()
        assertEquals(listOf(999), displayed)
    }

    @Test(timeout = 4000) fun slowRenderingDoesNotBlockSubmitterAndCannotPublishStaleResult() {
        val worker = Executors.newSingleThreadExecutor()
        val dispatcher = LatestWorkDispatcher(worker)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val done = CountDownLatch(1)
        val published = java.util.concurrent.CopyOnWriteArrayList<Int>()
        try {
            dispatcher.submit { current ->
                started.countDown()
                check(release.await(2, TimeUnit.SECONDS))
                if (current()) published += 1
            }
            assertTrue(started.await(1, TimeUnit.SECONDS))
            assertTrue(dispatcher.submit { current -> if (current()) published += 2 })
            assertTrue(dispatcher.submit { current -> if (current()) published += 3; done.countDown() })
            release.countDown()
            assertTrue(done.await(1, TimeUnit.SECONDS))
            assertEquals(listOf(3), published)
        } finally { release.countDown(); worker.shutdownNow() }
    }

    @Test fun renderingExceptionDoesNotLoseTheNextRefresh() {
        val tasks = ArrayDeque<Runnable>()
        val failures = mutableListOf<Exception>()
        val dispatcher = LatestWorkDispatcher(Executor { tasks.add(it) }, failures::add)
        dispatcher.submit { dispatcher.submit { }; throw IllegalStateException("bad image") }
        tasks.remove().run()
        assertEquals(1, failures.size)
        var completed = false
        dispatcher.submit { completed = true }
        tasks.remove().run()
        assertTrue(completed)
    }

    @Test fun rejectedSchedulingCanRecoverOnTheNextRequest() {
        val tasks = ArrayDeque<Runnable>()
        var reject = true
        val dispatcher = LatestWorkDispatcher(Executor {
            if (reject) throw RejectedExecutionException() else tasks.add(it)
        })
        assertFalse(dispatcher.submit { fail("Rejected request must not execute") })
        reject = false
        var completed = false
        assertTrue(dispatcher.submit { completed = true })
        tasks.remove().run()
        assertTrue(completed)
    }
}
