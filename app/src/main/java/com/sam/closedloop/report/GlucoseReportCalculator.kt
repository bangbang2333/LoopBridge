package com.sam.closedloop.report

import com.sam.closedloop.data.GlucoseReading
import com.sam.closedloop.data.GlucoseTargetRange
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

enum class GlucoseReportBand {
    VERY_HIGH,
    HIGH,
    TARGET,
    LOW,
    VERY_LOW
}

data class GlucoseRangeMetric(
    val band: GlucoseReportBand,
    val count: Int,
    val percent: Double,
    val averageMinutesPerDay: Int
)

data class GlucoseAgpPoint(
    val minuteOfDay: Int,
    val p05: Double,
    val p25: Double,
    val median: Double,
    val p75: Double,
    val p95: Double
)

data class GlucoseDayPoint(
    val minuteOfDay: Int,
    val valueMmolL: Double
)

data class GlucoseDaySeries(
    val dayStartMillis: Long,
    val points: List<GlucoseDayPoint>
)

data class GlucoseReportSnapshot(
    val periodStartMillis: Long,
    val periodEndExclusiveMillis: Long,
    val periodDays: Int,
    val readingCount: Int,
    val activeDays: Int,
    val meanMmolL: Double?,
    val standardDeviationMmolL: Double?,
    val coefficientOfVariationPercent: Double?,
    val gmiPercent: Double?,
    val targetRange: GlucoseTargetRange,
    val veryLowUpperMmolL: Double,
    val veryHighLowerMmolL: Double,
    val rangeMetrics: List<GlucoseRangeMetric>,
    val agpPoints: List<GlucoseAgpPoint>,
    val dailySeries: List<GlucoseDaySeries>
)

/**
 * Pure read-only calculations over the canonical local history. This module never parses,
 * persists, uploads, alerts on, or dispatches a glucose reading.
 */
object GlucoseReportCalculator {
    const val STANDARD_VERY_LOW_MMOL_L = 3.0
    const val STANDARD_VERY_HIGH_MMOL_L = 13.9
    private const val AGP_BIN_MINUTES = 15
    private const val MIN_GMI_ACTIVE_DAYS = 7
    private const val MIN_GMI_READINGS_PER_ACTIVE_DAY = 96

    fun calculate(
        readings: List<GlucoseReading>,
        targetRange: GlucoseTargetRange,
        periodStartMillis: Long,
        periodEndExclusiveMillis: Long,
        periodDays: Int,
        timeZone: TimeZone = TimeZone.getDefault()
    ): GlucoseReportSnapshot {
        require(periodEndExclusiveMillis > periodStartMillis)
        require(periodDays > 0)

        val validReadings = readings.asSequence()
            .filter { it.measuredAtMillis in periodStartMillis until periodEndExclusiveMillis }
            .filter { it.valueMmolL.isFinite() && it.valueMmolL > 0.0 }
            .sortedBy { it.measuredAtMillis }
            .distinctBy { it.measuredAtMillis }
            .toList()
        val values = validReadings.map(GlucoseReading::valueMmolL)
        val mean = values.takeIf { it.isNotEmpty() }?.average()
        val standardDeviation = mean?.let { average ->
            sqrt(values.sumOf { (it - average).pow(2) } / values.size)
        }
        val coefficientOfVariation = if (mean != null && mean > 0.0 && standardDeviation != null) {
            standardDeviation / mean * 100.0
        } else {
            null
        }
        val activeDayStarts = validReadings.asSequence()
            .map { localDayStart(it.measuredAtMillis, timeZone) }
            .distinct()
            .toList()
        val hasSufficientGmiData =
            activeDayStarts.size >= MIN_GMI_ACTIVE_DAYS &&
                validReadings.size >= activeDayStarts.size * MIN_GMI_READINGS_PER_ACTIVE_DAY
        val gmi = mean
            ?.takeIf { hasSufficientGmiData }
            ?.let { 3.31 + 0.02392 * it * 18.0 }
        val veryLowUpper = min(STANDARD_VERY_LOW_MMOL_L, targetRange.lowMmolL)
        val veryHighLower = maxOf(STANDARD_VERY_HIGH_MMOL_L, targetRange.highMmolL)
        val counts = GlucoseReportBand.entries.associateWith { 0 }.toMutableMap()
        validReadings.forEach { reading ->
            val band = when {
                reading.valueMmolL < veryLowUpper -> GlucoseReportBand.VERY_LOW
                reading.valueMmolL < targetRange.lowMmolL -> GlucoseReportBand.LOW
                reading.valueMmolL <= targetRange.highMmolL -> GlucoseReportBand.TARGET
                reading.valueMmolL <= veryHighLower -> GlucoseReportBand.HIGH
                else -> GlucoseReportBand.VERY_HIGH
            }
            counts[band] = counts.getValue(band) + 1
        }
        val total = validReadings.size
        val rangeMetrics = listOf(
            GlucoseReportBand.VERY_HIGH,
            GlucoseReportBand.HIGH,
            GlucoseReportBand.TARGET,
            GlucoseReportBand.LOW,
            GlucoseReportBand.VERY_LOW
        ).map { band ->
            val count = counts.getValue(band)
            val percent = if (total == 0) 0.0 else count * 100.0 / total
            GlucoseRangeMetric(
                band = band,
                count = count,
                percent = percent,
                averageMinutesPerDay = (percent / 100.0 * 24.0 * 60.0).toInt()
            )
        }

        return GlucoseReportSnapshot(
            periodStartMillis = periodStartMillis,
            periodEndExclusiveMillis = periodEndExclusiveMillis,
            periodDays = periodDays,
            readingCount = total,
            activeDays = activeDayStarts.size,
            meanMmolL = mean,
            standardDeviationMmolL = standardDeviation,
            coefficientOfVariationPercent = coefficientOfVariation,
            gmiPercent = gmi,
            targetRange = targetRange,
            veryLowUpperMmolL = veryLowUpper,
            veryHighLowerMmolL = veryHighLower,
            rangeMetrics = rangeMetrics,
            agpPoints = calculateAgp(validReadings, timeZone),
            dailySeries = calculateDailySeries(validReadings, timeZone)
        )
    }

    private fun calculateAgp(
        readings: List<GlucoseReading>,
        timeZone: TimeZone
    ): List<GlucoseAgpPoint> = readings
        .groupBy { minuteOfDay(it.measuredAtMillis, timeZone) / AGP_BIN_MINUTES }
        .toSortedMap()
        .mapNotNull { (bin, binReadings) ->
            val values = binReadings.map(GlucoseReading::valueMmolL).sorted()
            if (values.size < 3) return@mapNotNull null
            GlucoseAgpPoint(
                minuteOfDay = bin * AGP_BIN_MINUTES + AGP_BIN_MINUTES / 2,
                p05 = percentile(values, 0.05),
                p25 = percentile(values, 0.25),
                median = percentile(values, 0.50),
                p75 = percentile(values, 0.75),
                p95 = percentile(values, 0.95)
            )
        }

    private fun calculateDailySeries(
        readings: List<GlucoseReading>,
        timeZone: TimeZone
    ): List<GlucoseDaySeries> = readings
        .groupBy { localDayStart(it.measuredAtMillis, timeZone) }
        .toSortedMap()
        .map { (dayStart, dayReadings) ->
            GlucoseDaySeries(
                dayStartMillis = dayStart,
                points = dayReadings
                    .sortedBy(GlucoseReading::measuredAtMillis)
                    .map {
                        GlucoseDayPoint(
                            minuteOfDay = minuteOfDay(it.measuredAtMillis, timeZone),
                            valueMmolL = it.valueMmolL
                        )
                    }
            )
        }

    private fun percentile(sortedValues: List<Double>, percentile: Double): Double {
        if (sortedValues.size == 1) return sortedValues.first()
        val position = (sortedValues.lastIndex * percentile).coerceIn(0.0, sortedValues.lastIndex.toDouble())
        val lowerIndex = floor(position).toInt()
        val upperIndex = ceil(position).toInt()
        if (lowerIndex == upperIndex) return sortedValues[lowerIndex]
        val weight = position - lowerIndex
        return sortedValues[lowerIndex] * (1.0 - weight) + sortedValues[upperIndex] * weight
    }

    private fun localDayStart(timestampMillis: Long, timeZone: TimeZone): Long =
        Calendar.getInstance(timeZone).apply {
            timeInMillis = timestampMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun minuteOfDay(timestampMillis: Long, timeZone: TimeZone): Int =
        Calendar.getInstance(timeZone).apply { timeInMillis = timestampMillis }.let {
            it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE)
        }
}
