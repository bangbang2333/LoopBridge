package com.sam.closedloop.ui.home

import com.sam.closedloop.data.GlucoseReading
import kotlin.math.roundToInt

internal object TrendSummaryPolicy {
    data class Summary(
        val highestMmolL: Double,
        val lowestMmolL: Double,
        val averageMmolL: Double,
        val maximumFluctuationMmolL: Double,
        val inRangePercent: Int
    )

    fun summary(
        readings: List<GlucoseReading>,
        targetLowMmolL: Double,
        targetHighMmolL: Double
    ): Summary? {
        val values = readings
            .map(GlucoseReading::valueMmolL)
            .filter { it.isFinite() && it > 0.0 }
        if (values.isEmpty()) return null
        val highest = values.maxOrNull() ?: return null
        val lowest = values.minOrNull() ?: return null
        val inRangeCount = values.count { it in targetLowMmolL..targetHighMmolL }
        return Summary(
            highestMmolL = highest,
            lowestMmolL = lowest,
            averageMmolL = values.average(),
            maximumFluctuationMmolL = highest - lowest,
            inRangePercent = (inRangeCount * 100.0 / values.size)
                .roundToInt()
                .coerceIn(0, 100)
        )
    }

    fun displayText(rangeLabel: String, summary: Summary): String =
        "$rangeLabel · ${format(summary.lowestMmolL)}—${format(summary.highestMmolL)} mmol/L · " +
            "范围内 ${summary.inRangePercent}%"

    private fun format(value: Double): String = String.format(java.util.Locale.US, "%.1f", value)
}
