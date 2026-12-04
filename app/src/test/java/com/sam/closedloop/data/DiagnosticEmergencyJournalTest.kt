package com.sam.closedloop.data

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticEmergencyJournalTest {
    @Test
    fun `retention removes only expired records and expired overflow summary`() {
        fun record(at: Long) = DiagnosticEmergencyJournal.Record(
            id = "event-$at", occurredAt = at, failureStage = "sqlite_write",
            errorClass = "java.io.IOException", rootCauseClass = null,
            originalEventId = null, originalCategory = null, originalStage = null,
            originalOutcome = null
        )
        val state = DiagnosticEmergencyJournal.State(
            records = mutableListOf(record(99L), record(100L), record(110L)),
            coalescedCount = 3L, coalescedFirstAt = 50L, coalescedLastAt = 99L,
            lastCoalescedFailureStage = "sqlite_write", lastCoalescedErrorClass = "java.io.IOException"
        )
        assertTrue(DiagnosticEmergencyJournal.removeExpired(state, 100L))
        assertEquals(listOf(100L, 110L), state.records.map { it.occurredAt })
        assertEquals(0L, state.coalescedCount)
        assertFalse(DiagnosticEmergencyJournal.removeExpired(state, 100L))
    }

    @Test
    fun `retention keeps an overflow summary with a recent last failure`() {
        val state = DiagnosticEmergencyJournal.State(coalescedCount = 3L,
            coalescedFirstAt = 50L, coalescedLastAt = 100L)
        assertFalse(DiagnosticEmergencyJournal.removeExpired(state, 100L))
        assertEquals(3L, state.coalescedCount)
    }

    @Test
    fun `overflow is counted with its time range instead of silently dropped`() {
        val state = DiagnosticEmergencyJournal.State()
        repeat(70) { index ->
            DiagnosticEmergencyJournal.appendBounded(
                state,
                DiagnosticEmergencyJournal.Record(
                    id = "event-$index",
                    occurredAt = 1_000L + index,
                    failureStage = "sqlite_write",
                    errorClass = "java.io.IOException",
                    rootCauseClass = null,
                    originalEventId = null,
                    originalCategory = "diagnostic_internal",
                    originalStage = "persist",
                    originalOutcome = "FAILED"
                )
            )
        }

        assertEquals(64, state.records.size)
        assertEquals(6L, state.coalescedCount)
        assertNotNull(state.coalescedFirstAt)
        assertEquals(1_069L, state.coalescedLastAt)
        assertEquals("sqlite_write", state.lastCoalescedFailureStage)
        assertEquals("java.io.IOException", state.lastCoalescedErrorClass)
    }

    @Test
    fun `release-obfuscated journal remains a typed and stable Gson contract`() {
        val legacyJson = """
            {
              "a": [{
                "a": "event-1",
                "b": 1234,
                "c": "sqlite_write",
                "d": "java.io.IOException",
                "e": null,
                "f": null,
                "g": "diagnostic_internal",
                "h": "persist",
                "i": "FAILED"
              }],
              "b": 2,
              "c": 1200,
              "d": 1300,
              "e": "sqlite_write",
              "f": "java.io.IOException"
            }
        """.trimIndent()

        val state = Gson().fromJson(legacyJson, DiagnosticEmergencyJournal.State::class.java)

        assertEquals("event-1", state.records.single().id)
        assertEquals(2L, state.coalescedCount)
        assertEquals("sqlite_write", state.lastCoalescedFailureStage)
        val stableJson = Gson().toJson(state)
        assertTrue(stableJson.contains("\"records\""))
        assertTrue(stableJson.contains("\"id\":\"event-1\""))
    }
}
