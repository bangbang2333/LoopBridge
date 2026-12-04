package com.sam.closedloop.ui.home

import com.sam.closedloop.data.GlucoseReading
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot

/** Keeps long windows readable without changing the full data used by touch selection. */
internal object TrendPointDensityPolicy {
    data class PositionedPoint(
        val index: Int,
        val x: Float,
        val y: Float,
        val priority: Int
    )

    fun maximumVisiblePoints(rangeHours: Int): Int = when {
        rangeHours >= 6 -> 48
        rangeHours >= 3 -> 36
        else -> 24
    }

    fun pointRadiusDp(rangeHours: Int): Float = when {
        rangeHours >= 24 -> 2.35f
        rangeHours >= 12 -> 2.5f
        rangeHours >= 6 -> 2.7f
        rangeHours >= 3 -> 3f
        else -> 3.2f
    }

    fun minimumCenterDistanceDp(rangeHours: Int): Float = when {
        rangeHours >= 24 -> 5.8f
        rangeHours >= 12 -> 6f
        rangeHours >= 6 -> 6.4f
        rangeHours >= 3 -> 7f
        else -> 7.6f
    }

    /**
     * A local telescope lens expands horizontal time spacing without touching glucose values.
     * The smooth falloff keeps the chart continuous at the edge of the lens.
     */
    fun telescopeX(
        baseX: Float,
        centerX: Float,
        radius: Float,
        extraMagnification: Float,
        progress: Float,
        left: Float,
        right: Float
    ): Float {
        if (radius <= 0f || progress <= 0f) return baseX.coerceIn(left, right)
        val distance = baseX - centerX
        val normalizedDistance = abs(distance) / radius
        if (normalizedDistance >= 1f) return baseX.coerceIn(left, right)
        val falloff = 1f - normalizedDistance
        val magnification = 1f + extraMagnification * falloff * falloff * progress.coerceIn(0f, 1f)
        return (centerX + distance * magnification).coerceIn(left, right)
    }

    /**
     * Removes only stars that would physically overlap on screen. The full line and touch
     * selection still use every reading. A higher-priority latest, peak, valley, or alert point
     * replaces a lower-priority neighbour instead of being hidden behind it.
     */
    fun nonOverlappingIndices(points: List<PositionedPoint>, minimumDistance: Float): List<Int> {
        if (points.size < 2) return points.map { it.index }
        val accepted = mutableListOf<PositionedPoint>()
        points.forEach { candidate ->
            val colliding = accepted.filter { existing ->
                hypot(existing.x - candidate.x, existing.y - candidate.y) < minimumDistance
            }
            if (colliding.isEmpty()) {
                accepted += candidate
            } else if (candidate.priority > colliding.maxOf { it.priority }) {
                accepted.removeAll(colliding.toSet())
                accepted += candidate
            }
        }
        return accepted.sortedBy { it.index }.map { it.index }
    }

    /**
     * Largest-triangle-three-buckets reduction preserves the first/latest readings and the
     * visually important peaks and valleys instead of mechanically keeping every nth point.
     */
    fun reduce(readings: List<GlucoseReading>, rangeHours: Int): List<GlucoseReading> {
        val threshold = maximumVisiblePoints(rangeHours)
        if (readings.size <= threshold || threshold < 3) return readings

        val sampled = ArrayList<GlucoseReading>(threshold)
        val every = (readings.size - 2).toDouble() / (threshold - 2)
        var anchorIndex = 0
        sampled += readings.first()

        repeat(threshold - 2) { bucketIndex ->
            val averageStart = (floor((bucketIndex + 1) * every).toInt() + 1)
                .coerceAtMost(readings.size)
            val averageEnd = (floor((bucketIndex + 2) * every).toInt() + 1)
                .coerceAtMost(readings.size)
            val averageRange = readings.subList(averageStart, averageEnd)
            val averageTime = averageRange.map { it.measuredAtMillis.toDouble() }.average()
            val averageValue = averageRange.map { it.valueMmolL }.average()

            val candidateStart = floor(bucketIndex * every).toInt() + 1
            val candidateEnd = (floor((bucketIndex + 1) * every).toInt() + 1)
                .coerceAtMost(readings.lastIndex)
            val anchor = readings[anchorIndex]
            var selectedIndex = candidateStart
            var largestArea = -1.0

            for (index in candidateStart until candidateEnd) {
                val candidate = readings[index]
                val area = abs(
                    (anchor.measuredAtMillis - averageTime) *
                        (candidate.valueMmolL - anchor.valueMmolL) -
                        (anchor.measuredAtMillis - candidate.measuredAtMillis) *
                        (averageValue - anchor.valueMmolL)
                )
                if (area > largestArea) {
                    largestArea = area
                    selectedIndex = index
                }
            }
            sampled += readings[selectedIndex]
            anchorIndex = selectedIndex
        }

        sampled += readings.last()
        return sampled
    }
}
