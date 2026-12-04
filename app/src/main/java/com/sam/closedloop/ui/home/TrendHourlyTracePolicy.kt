package com.sam.closedloop.ui.home

import com.sam.closedloop.data.GlucoseReading
import kotlin.math.abs
import kotlin.math.ceil

/** Selects at most one real reading per hour for the quiet data layer behind the constellation. */
internal object TrendHourlyTracePolicy {
    private const val HOUR_MILLIS = 60L * 60L * 1_000L

    fun hourlyReadings(
        readings: List<GlucoseReading>,
        windowStartMillis: Long,
        windowEndMillis: Long,
        rangeHours: Int
    ): List<GlucoseReading> {
        if (rangeHours < 12 || windowEndMillis <= windowStartMillis) return emptyList()
        val bucketCount = ceil(
            (windowEndMillis - windowStartMillis).toDouble() / HOUR_MILLIS
        ).toInt().coerceAtLeast(1)
        val selected = arrayOfNulls<GlucoseReading>(bucketCount)
        val selectedDistances = LongArray(bucketCount) { Long.MAX_VALUE }

        readings.forEach { reading ->
            if (!reading.valueMmolL.isFinite() || reading.valueMmolL <= 0.0) return@forEach
            if (reading.measuredAtMillis !in windowStartMillis until windowEndMillis) return@forEach
            val bucketIndex = ((reading.measuredAtMillis - windowStartMillis) / HOUR_MILLIS)
                .toInt()
                .coerceIn(0, bucketCount - 1)
            val bucketCenter = windowStartMillis + bucketIndex * HOUR_MILLIS + HOUR_MILLIS / 2L
            val distance = abs(reading.measuredAtMillis - bucketCenter)
            if (distance < selectedDistances[bucketIndex]) {
                selected[bucketIndex] = reading
                selectedDistances[bucketIndex] = distance
            }
        }
        return selected.filterNotNull()
    }
}
