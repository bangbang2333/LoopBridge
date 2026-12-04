package com.sam.closedloop.sync

import com.sam.closedloop.data.LOCAL_DIAGNOSTIC_RETENTION_MILLIS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeCrashCachePolicyTest {
    @Test fun expiredCrashRemovalLeavesAllRecoveryAndForegroundStateUntouched() {
        val now = LOCAL_DIAGNOSTIC_RETENTION_MILLIS + 1_000L
        val protectedState = mapOf<String, Any>(
            "process_started_at" to 500L,
            "process_started_elapsed" to 10L,
            "process_session_id" to "session",
            "boot_session_id" to "boot",
            "foreground_at" to 510L,
            "background_at" to 520L,
            "startup_stage" to "MAIN_APPLICATION_READY",
            "startup_failure_at" to 100L,
            "last_exit_reason_timestamp" to 600L,
            "last_exit_reason_signatures" to "checkpoint"
        )
        val stored = protectedState + mapOf(
            RuntimeCrashCachePolicy.AT to 999L,
            RuntimeCrashCachePolicy.TYPE to "java.lang.IllegalStateException",
            RuntimeCrashCachePolicy.MESSAGE to "private old error",
            RuntimeCrashCachePolicy.STACK to "old stack",
            RuntimeCrashCachePolicy.STARTUP_STAGE to "EARLY_APPLICATION"
        )
        val retained = stored - RuntimeCrashCachePolicy.expiredKeys(999L, now)
        assertEquals(protectedState, retained)
    }

    @Test fun sevenDayBoundaryAndRecentOrFutureCrashesAreKept() {
        val now = LOCAL_DIAGNOSTIC_RETENTION_MILLIS + 1_000L
        assertTrue(RuntimeCrashCachePolicy.expiredKeys(1_000L, now).isEmpty())
        assertTrue(RuntimeCrashCachePolicy.expiredKeys(now - 1L, now).isEmpty())
        assertTrue(RuntimeCrashCachePolicy.expiredKeys(now + 1L, now).isEmpty())
    }

    @Test fun orphanCrashFieldsWithoutATimestampDoNotPersistForever() {
        assertEquals(RuntimeCrashCachePolicy.keys,
            RuntimeCrashCachePolicy.expiredKeys(0L, LOCAL_DIAGNOSTIC_RETENTION_MILLIS))
    }

    @Test fun newCrashStackContainsOnlyEightCodeFramesAndNoExceptionMessage() {
        val error = IllegalStateException("private glucose and token")
        error.stackTrace = Array(12) { StackTraceElement("com.example.Reader", "read", "Reader.kt", it + 1) }
        val summary = requireNotNull(RuntimeCrashCachePolicy.stackSummary(error))
        assertEquals(8, summary.lines().size)
        assertFalse(summary.contains("private"))
        assertFalse(summary.contains("token"))
        assertTrue(summary.contains("Reader.kt:1"))
    }

    @Test fun legacyRawMessageAndThreadPrefixAreRemovedFromStackCache() {
        val summary = RuntimeCrashCachePolicy.sanitizedStack(
            "thread: private name\njava.lang.Exception: private message\n" +
                "at com.example.Reader.read(Reader.kt:7)\nhttps://host/private-token"
        )
        assertEquals("at com.example.Reader.read(Reader.kt:7)", summary)
        assertNull(RuntimeCrashCachePolicy.sanitizedStack("private message only"))
        assertNull(RuntimeCrashCachePolicy.sanitizedStack(null))
    }
}
