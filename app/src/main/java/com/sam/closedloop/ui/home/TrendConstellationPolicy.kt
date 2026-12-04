package com.sam.closedloop.ui.home

import com.sam.closedloop.data.GlucoseReading
import kotlin.math.abs
import kotlin.math.floor

/** Selects a small, truthful set of readings for the resting constellation overview. */
internal object TrendConstellationPolicy {
    enum class Magnitude { HERO, MAJOR, MINOR }

    data class OverviewStar(
        val reading: GlucoseReading,
        val magnitude: Magnitude
    )

    fun overviewStars(
        readings: List<GlucoseReading>,
        rangeHours: Int
    ): List<OverviewStar> {
        val anchors = largestTriangleSample(readings, maximumOverviewStars(rangeHours))
        if (anchors.isEmpty()) return emptyList()
        val minimum = anchors.minOf(GlucoseReading::valueMmolL)
        val maximum = anchors.maxOf(GlucoseReading::valueMmolL)
        val span = (maximum - minimum).coerceAtLeast(0.1)
        val rankedIndices = anchors.indices.sortedByDescending { index ->
            val reading = anchors[index]
            val previous = anchors.getOrNull(index - 1)?.valueMmolL
            val next = anchors.getOrNull(index + 1)?.valueMmolL
            val curvature = if (previous != null && next != null) {
                abs(reading.valueMmolL - (previous + next) / 2.0) / span
            } else {
                0.08
            }
            val extreme = if (reading.valueMmolL == minimum || reading.valueMmolL == maximum) 1.8 else 0.0
            val alert = if (reading.valueMmolL !in 4.0..10.0) 2.2 else 0.0
            val endpoint = if (index == 0 || index == anchors.lastIndex) 0.3 else 0.0
            curvature * 3.4 + extreme + alert + endpoint
        }
        val heroCount = when {
            anchors.size >= 10 -> 3
            anchors.size >= 5 -> 2
            else -> 1
        }
        val majorCount = ((anchors.size + 2) / 3)
            .coerceAtLeast(2)
            .coerceAtMost((anchors.size - heroCount).coerceAtLeast(0))
        val heroes = rankedIndices.take(heroCount).toSet()
        val majors = rankedIndices.drop(heroCount).take(majorCount).toSet()
        return anchors.mapIndexed { index, reading ->
            OverviewStar(
                reading = reading,
                magnitude = when (index) {
                    in heroes -> Magnitude.HERO
                    in majors -> Magnitude.MAJOR
                    else -> Magnitude.MINOR
                }
            )
        }
    }

    fun maximumOverviewStars(rangeHours: Int): Int = when {
        rangeHours >= 24 -> 16
        rangeHours >= 12 -> 15
        rangeHours >= 6 -> 14
        rangeHours >= 3 -> 12
        else -> 10
    }

    private fun largestTriangleSample(
        readings: List<GlucoseReading>,
        threshold: Int
    ): List<GlucoseReading> {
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
            val averageValue = averageRange.map(GlucoseReading::valueMmolL).average()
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
