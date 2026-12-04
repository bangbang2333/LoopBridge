package com.sam.closedloop.notification

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteViewsDiagnosticsPolicyTest {
    @Test
    fun groupSummariesDoNotProduceRemoteViewsExtractionErrors() {
        assertFalse(shouldRecordCustomViewExtractionIssue(isGroupSummary = true))
        assertTrue(shouldRecordCustomViewExtractionIssue(isGroupSummary = false))
    }
}
