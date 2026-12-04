package com.sam.closedloop.ui.home

internal object TrendSeriesPresentationPolicy {
    enum class DefaultMode {
        POINTS,
        POINTS_AND_LINE,
        LINE
    }

    fun defaultMode(rangeHours: Int): DefaultMode = when {
        rangeHours <= 3 -> DefaultMode.POINTS
        rangeHours <= 6 -> DefaultMode.POINTS_AND_LINE
        else -> DefaultMode.LINE
    }

    fun drawsDefaultLine(rangeHours: Int): Boolean =
        defaultMode(rangeHours) != DefaultMode.POINTS

    fun drawsDefaultPoint(
        rangeHours: Int,
        isLatest: Boolean,
        isOutsideTarget: Boolean
    ): Boolean = when (defaultMode(rangeHours)) {
        DefaultMode.POINTS,
        DefaultMode.POINTS_AND_LINE -> true
        DefaultMode.LINE -> isLatest || isOutsideTarget
    }

    fun defaultPointRadiusDp(rangeHours: Int, emphasized: Boolean): Float = when {
        emphasized -> 2.6f
        rangeHours <= 3 -> 2.15f
        rangeHours <= 6 -> 1.65f
        else -> 2.1f
    }
}
