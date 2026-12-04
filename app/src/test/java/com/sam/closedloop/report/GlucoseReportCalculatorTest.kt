package com.sam.closedloop.report

import com.sam.closedloop.data.GlucoseReading
import com.sam.closedloop.data.GlucoseTargetRange
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseReportCalculatorTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val periodStart = utcMillis(2026, Calendar.AUGUST, 1)

    @Test
    fun `calculates five ranges and variation without mutating readings`() {
        val values = listOf(2.8, 3.5, 5.0, 11.0, 14.5)
        val readings = values.mapIndexed { index, value ->
            reading(index.toLong(), value, periodStart + index * 5 * 60_000L)
        }

        val snapshot = GlucoseReportCalculator.calculate(
            readings = readings,
            targetRange = GlucoseTargetRange(4.0, 10.0),
            periodStartMillis = periodStart,
            periodEndExclusiveMillis = periodStart + DAY_MILLIS,
            periodDays = 1,
            timeZone = utc
        )

        assertEquals(5, snapshot.readingCount)
        assertEquals(1, snapshot.activeDays)
        assertEquals(7.36, requireNotNull(snapshot.meanMmolL), 0.001)
        assertEquals(4.593, requireNotNull(snapshot.standardDeviationMmolL), 0.001)
        assertEquals(62.41, requireNotNull(snapshot.coefficientOfVariationPercent), 0.01)
        assertNull(snapshot.gmiPercent)
        GlucoseReportBand.entries.forEach { band ->
            val metric = snapshot.rangeMetrics.first { it.band == band }
            assertEquals(1, metric.count)
            assertEquals(20.0, metric.percent, 0.001)
            assertEquals(288, metric.averageMinutesPerDay)
        }
        assertEquals(values, readings.map(GlucoseReading::valueMmolL))
    }

    @Test
    fun `filters the requested period and builds local day and AGP series`() {
        val readings = listOf(
            reading(0, 9.0, periodStart - 1L),
            reading(1, 4.0, periodStart + 5 * 60_000L),
            reading(2, 6.0, periodStart + DAY_MILLIS + 5 * 60_000L),
            reading(3, 8.0, periodStart + 2 * DAY_MILLIS + 5 * 60_000L),
            reading(4, 12.0, periodStart + 3 * DAY_MILLIS)
        )

        val snapshot = GlucoseReportCalculator.calculate(
            readings = readings,
            targetRange = GlucoseTargetRange(),
            periodStartMillis = periodStart,
            periodEndExclusiveMillis = periodStart + 3 * DAY_MILLIS,
            periodDays = 3,
            timeZone = utc
        )

        assertEquals(3, snapshot.readingCount)
        assertEquals(3, snapshot.activeDays)
        assertEquals(3, snapshot.dailySeries.size)
        assertEquals(listOf(5, 5, 5), snapshot.dailySeries.map { it.points.single().minuteOfDay })
        assertEquals(1, snapshot.agpPoints.size)
        snapshot.agpPoints.single().also { point ->
            assertEquals(7, point.minuteOfDay)
            assertEquals(4.2, point.p05, 0.001)
            assertEquals(5.0, point.p25, 0.001)
            assertEquals(6.0, point.median, 0.001)
            assertEquals(7.0, point.p75, 0.001)
            assertEquals(7.8, point.p95, 0.001)
        }
    }

    @Test
    fun `shows GMI only after seven active days with dense local history`() {
        val readings = buildList {
            repeat(7) { day ->
                repeat(96) { index ->
                    val timestamp = periodStart + day * DAY_MILLIS + index * 15 * 60_000L
                    add(reading((day * 96 + index).toLong(), 6.0, timestamp))
                }
            }
        }

        val snapshot = GlucoseReportCalculator.calculate(
            readings = readings,
            targetRange = GlucoseTargetRange(),
            periodStartMillis = periodStart,
            periodEndExclusiveMillis = periodStart + 7 * DAY_MILLIS,
            periodDays = 7,
            timeZone = utc
        )

        assertEquals(672, snapshot.readingCount)
        assertEquals(7, snapshot.activeDays)
        assertEquals(5.893, requireNotNull(snapshot.gmiPercent), 0.001)
        assertEquals(96, snapshot.agpPoints.size)
        assertTrue(snapshot.dailySeries.all { it.points.size == 96 })
    }

    private fun reading(id: Long, valueMmolL: Double, measuredAtMillis: Long) = GlucoseReading(
        id = id,
        sourcePackage = "local-test-source",
        valueMmolL = valueMmolL,
        valueMgDl = (valueMmolL * 18.0).toInt(),
        measuredAtMillis = measuredAtMillis,
        receivedAtMillis = measuredAtMillis,
        trend = null
    )

    private fun utcMillis(year: Int, month: Int, day: Int): Long =
        Calendar.getInstance(utc).apply {
            clear()
            set(year, month, day, 0, 0, 0)
        }.timeInMillis

    private companion object {
        const val DAY_MILLIS = 24L * 60L * 60L * 1_000L
    }
}
