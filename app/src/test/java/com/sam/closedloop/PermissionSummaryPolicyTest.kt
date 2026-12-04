package com.sam.closedloop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionSummaryPolicyTest {
    @Test fun `summary is ready only when every underlying check has passed`() {
        assertTrue(PermissionSummaryPolicy.isReady(listOf(true)))
        assertTrue(PermissionSummaryPolicy.isReady(listOf(true, true)))
        assertTrue(PermissionSummaryPolicy.isReady(listOf(true, true, true)))
        listOf<Boolean?>(false, null).forEach { unresolved ->
            repeat(3) { index ->
                val states = MutableList<Boolean?>(3) { true }.apply { this[index] = unresolved }
                assertFalse(PermissionSummaryPolicy.isReady(states))
            }
        }
    }

    @Test fun `missing check results cannot produce a successful summary`() {
        assertFalse(PermissionSummaryPolicy.isReady(emptyList()))
        assertFalse(PermissionSummaryPolicy.isReady(listOf(null, null)))
    }

    @Test fun `a formerly ready card immediately reflects a permission revocation`() {
        val states = mutableListOf<Boolean?>(true, true, true)
        assertEquals(true, PermissionSummaryPolicy.isReady(states))
        states[1] = false
        assertEquals(false, PermissionSummaryPolicy.isReady(states))
        states[1] = true
        assertEquals(true, PermissionSummaryPolicy.isReady(states))
    }
}
