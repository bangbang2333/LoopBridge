package com.sam.closedloop.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeEventPolicyTest {
    @Test fun `routine workflow outcomes no longer create local log assets`() {
        listOf("SUCCESS", "ACCEPTED", "ACCEPTED_AAPS_SKIPPED", "RECEIVED", "SCHEDULED",
            "STARTED", "INFO", "OBSERVED_SAMPLED", "VALIDATION_REJECTED", "UNKNOWN_TRANSITION")
            .forEach { assertFalse(it, shouldRetainLocalDiagnostic("notification", "callback", it)) }
    }

    @Test fun `actual faults are retained without treating every unknown status as failure`() {
        listOf("FAILED", "QUERY_FAILED", "FAILED_KEEPING_RESTRICTION", "ANR_SUSPECTED",
            "CRASH", "ERROR", "TIMEOUT", "DATABASE_CORRUPT")
            .forEach { assertTrue(it, shouldRetainLocalDiagnostic("lifecycle", "operation", it)) }
        assertFalse(shouldRetainLocalDiagnostic("lifecycle", "operation", "REVOKED"))
        assertFalse(shouldRetainLocalDiagnostic("glucose_alert", "auto_stop", "TIMEOUT"))
    }

    @Test fun `only long background gaps are local incidents`() {
        assertFalse(shouldRetainLocalDiagnostic("lifecycle", "background_execution_gap", "GAP_DETECTED"))
        assertFalse(shouldRetainLocalDiagnostic("lifecycle", "background_execution_gap", "GAP_DETECTED",
            mapOf("gapDurationMillis" to 599_999L)))
        assertTrue(shouldRetainLocalDiagnostic("lifecycle", "background_execution_gap", "GAP_DETECTED",
            mapOf("gapDurationMillis" to 600_000L)))
    }

    @Test fun `local details exclude glucose text credentials identifiers and nested snapshots`() {
        val safe = sanitizeLocalDiagnosticDetails(mapOf(
            "raw" to "当前血糖 7.8 mmol/L", "valueMmolL" to 7.8, "measuredAt" to 123L,
            "token" to "secret", "clientId" to "private-id", "url" to "https://host/secret",
            "message" to "user phone 12345", "snapshot" to mapOf("password" to "secret"),
            "errorClass" to "java.net.SocketException", "reason" to "MEASUREMENT_TOO_OLD",
            "durationMillis" to 42L, "listenerConnected" to false
        ))
        assertEquals(setOf("errorClass", "reason", "durationMillis", "listenerConnected"), safe.keys)
        assertEquals(42L, safe["durationMillis"])
    }

    @Test fun `allowed detail names cannot carry arbitrary text or nonfinite numbers`() {
        assertTrue(sanitizeLocalDiagnosticDetails(mapOf(
            "errorClass" to "https://host/token", "reason" to "user typed private content",
            "durationMillis" to Double.NaN, "httpCode" to Double.POSITIVE_INFINITY
        )).isEmpty())
    }

    @Test fun `stack keeps bounded code frames but not the exception message`() {
        val input = "java.lang.IllegalStateException: private patient value\n" +
            (1..12).joinToString("\n") { "at com.example.Reader.read(Reader.kt:$it)" }
        val stack = sanitizeLocalDiagnosticDetails(mapOf("stackTrace" to input))["stackTrace"] as String
        assertEquals(8, stack.lines().size)
        assertFalse(stack.contains("private"))
        assertTrue(stack.contains("Reader.kt:1"))
    }

    @Test fun `one recurring incident stays quiet until its interval passes`() {
        assertFalse(shouldRecordThrottledEvent(20_000L, 10_000L, LOCAL_DIAGNOSTIC_MIN_INTERVAL_MILLIS))
        assertTrue(shouldRecordThrottledEvent(910_000L, 10_000L, LOCAL_DIAGNOSTIC_MIN_INTERVAL_MILLIS))
        assertTrue(shouldRecordThrottledEvent(5_000L, 10_000L, LOCAL_DIAGNOSTIC_MIN_INTERVAL_MILLIS))
    }

    @Test fun `cleanup is due on first use or reboot but not every record`() {
        assertTrue(localDiagnosticCleanupDue(500L, 0L))
        assertFalse(localDiagnosticCleanupDue(20_000L, 10_000L))
        assertTrue(localDiagnosticCleanupDue(10_000L + LOCAL_DIAGNOSTIC_MAINTENANCE_INTERVAL_MILLIS, 10_000L))
        assertTrue(localDiagnosticCleanupDue(100L, 10_000L))
    }

    @Test fun `retention cutoff is seven days and never negative`() {
        assertEquals(1_234L, localDiagnosticRetentionCutoff(LOCAL_DIAGNOSTIC_RETENTION_MILLIS + 1_234L))
        assertEquals(0L, localDiagnosticRetentionCutoff(1L))
    }

    @Test fun `outcome remains compact and older spelling remains readable`() {
        assertEquals("CONTENT_CHANGED_NO_FRESH_DATA", normalizeDiagnosticOutcome("CONTENT_CHANGED_WITHOUT_FRESH_DATA"))
        assertEquals(MAX_DIAGNOSTIC_OUTCOME_LENGTH, normalizeDiagnosticOutcome("X".repeat(100)).length)
    }
}
