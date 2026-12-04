package com.sam.closedloop.album.util

import com.sam.closedloop.album.data.MeasurementRecord

data class MeasurementComparison(
    val comparable: Boolean,
    val delta: Double? = null,
    val currentOutOfRange: Boolean? = null,
)

object ComparisonRules {
    fun compare(previous: MeasurementRecord?, current: MeasurementRecord): MeasurementComparison {
        val currentValue = current.result.trim().toDoubleOrNull()
        val outOfRange = currentValue?.let { value ->
            val below = current.referenceLow?.let { value < it } ?: false
            val above = current.referenceHigh?.let { value > it } ?: false
            if (current.referenceLow == null && current.referenceHigh == null) null else below || above
        }
        if (previous == null) return MeasurementComparison(false, currentOutOfRange = outOfRange)
        val previousValue = previous.result.trim().toDoubleOrNull()
        val sameContext = current.unit.trim() == previous.unit.trim() &&
            current.referenceText.trim() == previous.referenceText.trim() &&
            current.referenceText.isNotBlank()
        return MeasurementComparison(
            comparable = sameContext && currentValue != null && previousValue != null,
            delta = if (sameContext && currentValue != null && previousValue != null) {
                currentValue - previousValue
            } else {
                null
            },
            currentOutOfRange = outOfRange,
        )
    }
}
