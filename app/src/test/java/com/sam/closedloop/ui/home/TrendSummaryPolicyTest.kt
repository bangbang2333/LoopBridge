package com.sam.closedloop.ui.home

import com.sam.closedloop.data.GlucoseReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrendSummaryPolicyTest {
    @Test
    fun `summary uses the actual visible range values`() {
        val readings = listOf(5.2, 9.2, 4.4, 6.1).mapIndexed(::reading)

        val summary = TrendSummaryPolicy.summary(readings, 4.4, 10.0)

        assertEquals(9.2, summary?.highestMmolL ?: 0.0, 0.001)
        assertEquals(4.4, summary?.lowestMmolL ?: 0.0, 0.001)
        assertEquals(6.225, summary?.averageMmolL ?: 0.0, 0.001)
        assertEquals(4.8, summary?.maximumFluctuationMmolL ?: 0.0, 0.001)
        assertEquals(100, summary?.inRangePercent)
        assertEquals(
            "24H · 4.4—9.2 mmol/L · 范围内 100%",
            summary?.let { TrendSummaryPolicy.displayText("24H", it) }
        )
    }

    @Test
    fun `time in range uses only valid readings and rounds to a whole percent`() {
        val readings = listOf(4.3, 5.2, 10.1).mapIndexed(::reading) + reading(3, Double.NaN)

        val summary = TrendSummaryPolicy.summary(readings, 4.4, 10.0)

        assertEquals(33, summary?.inRangePercent)
    }

    @Test
    fun `empty history has no fabricated summary`() {
        assertNull(TrendSummaryPolicy.summary(emptyList(), 4.4, 10.0))
    }

    private fun reading(index: Int, value: Double): GlucoseReading = GlucoseReading(
        id = index.toLong(),
        sourcePackage = "source",
        valueMmolL = value,
        valueMgDl = (value * 18).toInt(),
        measuredAtMillis = 1_700_000_000_000L + index * 5 * 60_000L,
        receivedAtMillis = 1_700_000_000_000L + index * 5 * 60_000L,
        trend = null
    )
}
