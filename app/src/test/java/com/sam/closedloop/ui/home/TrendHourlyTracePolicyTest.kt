package com.sam.closedloop.ui.home

import com.sam.closedloop.data.GlucoseReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrendHourlyTracePolicyTest {
    @Test
    fun `complete twenty four hour window keeps one real reading per hour`() {
        val start = 1_700_000_000_000L
        val end = start + 24L * 60L * 60L * 1_000L
        val readings = (0 until 24 * 12).map { index ->
            reading(index, start + index * 5L * 60L * 1_000L)
        }

        val hourly = TrendHourlyTracePolicy.hourlyReadings(readings, start, end, rangeHours = 24)

        assertEquals(24, hourly.size)
        assertTrue(hourly.all { it in readings })
    }

    @Test
    fun `short windows keep the established constellation presentation`() {
        val start = 1_700_000_000_000L
        val readings = listOf(reading(0, start), reading(1, start + 60_000L))

        val hourly = TrendHourlyTracePolicy.hourlyReadings(
            readings,
            start,
            start + 6L * 60L * 60L * 1_000L,
            rangeHours = 6
        )

        assertTrue(hourly.isEmpty())
    }

    private fun reading(index: Int, measuredAtMillis: Long): GlucoseReading = GlucoseReading(
        id = index.toLong(),
        sourcePackage = "source",
        valueMmolL = 5.0 + index % 7 / 10.0,
        valueMgDl = 90,
        measuredAtMillis = measuredAtMillis,
        receivedAtMillis = measuredAtMillis,
        trend = null
    )
}
