package com.sam.closedloop.permission

import com.sam.closedloop.data.GlucoseSourceStore
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class SourceAppAccessPolicyTest {
    @Test fun `discovery checks only exact supported packages once`() {
        val queried = mutableListOf<String>()
        val found = SourceAppAccessPolicy.discover { name ->
            queried += name
            if (name == GlucoseSourceStore.OMRON_DYNAMIC_PACKAGE)
                SourceAppAccessPolicy.Installation(100L, true) else null
        }
        assertEquals(GlucoseSourceStore.supported().map { it.packageName }, queried)
        assertEquals(queried.toSet().size, queried.size)
        assertEquals(listOf(GlucoseSourceStore.OMRON_DYNAMIC_ID), found.installed.map { it.source.id })
        assertEquals(0, found.failedQueries)
    }

    @Test fun `no installed apps returns an empty list without selecting a default`() {
        val found = SourceAppAccessPolicy.discover { null }
        assertTrue(found.installed.isEmpty())
        assertEquals(0, found.failedQueries)
    }

    @Test fun `all supported installed apps are collected independently of selected source`() {
        val found = SourceAppAccessPolicy.discover { SourceAppAccessPolicy.Installation(100L, true) }
        assertEquals(GlucoseSourceStore.supported(), found.installed.map { it.source })
    }

    @Test fun `one failed query does not hide other installed apps`() {
        val found = SourceAppAccessPolicy.discover { name ->
            when (name) {
                GlucoseSourceStore.SILICON_Q_PACKAGE -> throw SecurityException("blocked")
                GlucoseSourceStore.OMRON_DYNAMIC_PACKAGE -> SourceAppAccessPolicy.Installation(100L, true)
                else -> null
            }
        }
        assertEquals(1, found.failedQueries)
        assertEquals(GlucoseSourceStore.OMRON_DYNAMIC_ID, found.installed.single().source.id)
    }

    @Test fun `disabled apps remain visible but are not launch eligible`() {
        val found = SourceAppAccessPolicy.discover { name ->
            if (name == GlucoseSourceStore.OMRON_DYNAMIC_PACKAGE)
                SourceAppAccessPolicy.Installation(100L, false) else null
        }
        assertFalse(found.installed.single().installation.enabled)
    }

    @Test(expected = CancellationException::class)
    fun `cancelled activity discovery is not reported as a package failure`() {
        SourceAppAccessPolicy.discover { throw CancellationException() }
    }

    @Test fun `reinstall and unknown installation invalidate the old attempt marker`() {
        assertTrue(SourceAppAccessPolicy.attemptApplies(100L, 100L))
        assertFalse(SourceAppAccessPolicy.attemptApplies(100L, 200L))
        assertFalse(SourceAppAccessPolicy.attemptApplies(null, 100L))
        assertFalse(SourceAppAccessPolicy.attemptApplies(0L, 0L))
    }

    @Test fun `automatic setup offer is once only and foreground only`() {
        assertTrue(SourceAppAccessPolicy.shouldOfferAfterOnboarding(false, true))
        assertFalse(SourceAppAccessPolicy.shouldOfferAfterOnboarding(true, true))
        assertFalse(SourceAppAccessPolicy.shouldOfferAfterOnboarding(false, false))
        assertFalse(SourceAppAccessPolicy.shouldOfferAfterOnboarding(true, false))
    }
}
