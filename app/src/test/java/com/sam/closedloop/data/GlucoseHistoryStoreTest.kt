package com.sam.closedloop.data

import org.junit.Assert.assertEquals
import org.junit.Test

class GlucoseHistoryStoreTest {
    @Test
    fun `same source event updates when its canonical corrected value changes`() {
        val original = content(value = 6.0, offset = 0.0)
        val corrected = content(value = 6.5, offset = 0.5)

        assertEquals(
            CanonicalHistorySaveResult.UPDATED,
            canonicalHistorySaveDecision(original, corrected)
        )
    }

    @Test
    fun `identical source event remains idempotent`() {
        val reading = content(value = 6.5, offset = 0.5)

        assertEquals(
            CanonicalHistorySaveResult.UNCHANGED,
            canonicalHistorySaveDecision(reading, reading.copy())
        )
    }

    @Test
    fun `new source event is inserted`() {
        assertEquals(
            CanonicalHistorySaveResult.INSERTED,
            canonicalHistorySaveDecision(null, content(value = 6.0, offset = 0.0))
        )
    }

    private fun content(value: Double, offset: Double) = CanonicalHistoryContent(
        valueMmolL = value,
        valueMgDl = (value * 18.0).toInt(),
        originalValueMmolL = 6.0,
        originalValueMgDl = 108,
        correctionOffsetMmolL = offset,
        trend = "→"
    )
}
