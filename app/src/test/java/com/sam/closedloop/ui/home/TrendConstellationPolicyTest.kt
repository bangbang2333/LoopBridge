package com.sam.closedloop.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrendConstellationPolicyTest {
    @Test
    fun `six hour resting overview keeps fourteen truthful anchors`() {
        val readings = readings(72, spikeAt = 37)

        val stars = TrendConstellationPolicy.overviewStars(readings, rangeHours = 6)

        assertEquals(14, stars.size)
        assertEquals(readings.first(), stars.first().reading)
        assertEquals(readings.last(), stars.last().reading)
        assertTrue(stars.any { it.reading === readings[37] })
        assertEquals(3, stars.count { it.magnitude == TrendConstellationPolicy.Magnitude.HERO })
    }

    @Test
    fun `resting constellation stays sparse across every range`() {
        val readings = readings(288)

        assertEquals(10, TrendConstellationPolicy.overviewStars(readings, 1).size)
        assertEquals(12, TrendConstellationPolicy.overviewStars(readings, 3).size)
        assertEquals(14, TrendConstellationPolicy.overviewStars(readings, 6).size)
        assertEquals(15, TrendConstellationPolicy.overviewStars(readings, 12).size)
        assertEquals(16, TrendConstellationPolicy.overviewStars(readings, 24).size)
    }

    private fun readings(count: Int, spikeAt: Int = -1) = List(count) { index ->
        val value = if (index == spikeAt) 14.8 else 6.0 + (index % 9) * 0.04
        com.sam.closedloop.data.GlucoseReading(
            id = index.toLong(),
            sourcePackage = "source",
            valueMmolL = value,
            valueMgDl = (value * 18).toInt(),
            measuredAtMillis = 1_700_000_000_000L + index * 5L * 60_000L,
            receivedAtMillis = 1_700_000_000_000L + index * 5L * 60_000L,
            trend = null
        )
    }
}
