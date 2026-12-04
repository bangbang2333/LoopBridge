package com.sam.closedloop.ui.home

import com.sam.closedloop.data.GlucoseReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class TrendPointDensityPolicyTest {

    @Test
    fun `all ranges keep readable constellation cores`() {
        assertEquals(3.2f, TrendPointDensityPolicy.pointRadiusDp(1), 0.001f)
        assertEquals(3f, TrendPointDensityPolicy.pointRadiusDp(3), 0.001f)
        assertEquals(2.7f, TrendPointDensityPolicy.pointRadiusDp(6), 0.001f)
        assertEquals(2.5f, TrendPointDensityPolicy.pointRadiusDp(12), 0.001f)
        assertEquals(2.35f, TrendPointDensityPolicy.pointRadiusDp(24), 0.001f)
    }

    @Test
    fun `twenty four hour five minute history is reduced while preserving ends and spike`() {
        val readings = readings(count = 288, spikeAt = 145)

        val visible = TrendPointDensityPolicy.reduce(readings, rangeHours = 24)

        assertEquals(48, visible.size)
        assertEquals(readings.first(), visible.first())
        assertEquals(readings.last(), visible.last())
        assertTrue(visible.contains(readings[145]))
        assertTrue(visible.zipWithNext().all { (left, right) -> left.measuredAtMillis < right.measuredAtMillis })
    }

    @Test
    fun `short windows keep every normal five minute reading`() {
        val readings = readings(count = 36)

        assertEquals(readings, TrendPointDensityPolicy.reduce(readings, rangeHours = 3))
    }

    @Test
    fun `screen collision filter keeps stars apart and favors important points`() {
        val points = listOf(
            TrendPointDensityPolicy.PositionedPoint(0, 0f, 0f, 0),
            TrendPointDensityPolicy.PositionedPoint(1, 3f, 0f, 2),
            TrendPointDensityPolicy.PositionedPoint(2, 12f, 0f, 0),
            TrendPointDensityPolicy.PositionedPoint(3, 15f, 0f, 4)
        )

        assertEquals(
            listOf(1, 3),
            TrendPointDensityPolicy.nonOverlappingIndices(points, minimumDistance = 7f)
        )
    }

    @Test
    fun `one hour minute-level extreme density never overlaps star cores`() {
        val minimumDistance = TrendPointDensityPolicy.minimumCenterDistanceDp(1)
        val points = List(60) { index ->
            TrendPointDensityPolicy.PositionedPoint(
                index = index,
                x = index * 2f,
                y = 20f,
                priority = if (index == 59) 4 else 0
            )
        }

        val visibleIndices = TrendPointDensityPolicy.nonOverlappingIndices(points, minimumDistance)
        val visible = visibleIndices.map(points::get)

        assertTrue(visibleIndices.contains(59))
        assertTrue(
            visible.indices.all { leftIndex ->
                visible.drop(leftIndex + 1).all { right ->
                    hypot(
                        visible[leftIndex].x - right.x,
                        visible[leftIndex].y - right.y
                    ) >= minimumDistance
                }
            }
        )
    }

    @Test
    fun `telescope expands only local horizontal spacing with a smooth fixed edge`() {
        val center = 100f
        val selected = TrendPointDensityPolicy.telescopeX(100f, center, 60f, 0.72f, 1f, 0f, 200f)
        val nearby = TrendPointDensityPolicy.telescopeX(120f, center, 60f, 0.72f, 1f, 0f, 200f)
        val outside = TrendPointDensityPolicy.telescopeX(170f, center, 60f, 0.72f, 1f, 0f, 200f)

        assertEquals(100f, selected, 0.001f)
        assertTrue(nearby > 120f)
        assertTrue(nearby < 160f)
        assertEquals(170f, outside, 0.001f)
    }

    private fun readings(count: Int, spikeAt: Int = -1): List<GlucoseReading> =
        List(count) { index ->
            val value = if (index == spikeAt) 14.8 else 6.0 + (index % 8) * 0.05
            GlucoseReading(
                id = index.toLong(),
                sourcePackage = "source",
                valueMmolL = value,
                valueMgDl = (value * 18).toInt(),
                measuredAtMillis = 1_700_000_000_000L + index * 5 * 60_000L,
                receivedAtMillis = 1_700_000_000_000L + index * 5 * 60_000L,
                trend = null
            )
        }
}
