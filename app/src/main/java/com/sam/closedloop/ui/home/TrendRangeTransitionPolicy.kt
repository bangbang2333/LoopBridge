package com.sam.closedloop.ui.home

internal object TrendRangeTransitionPolicy {
    fun shouldAnimate(
        photoBackgroundEnabled: Boolean,
        hasExistingReadings: Boolean,
        rangeChanged: Boolean
    ): Boolean = photoBackgroundEnabled && hasExistingReadings && rangeChanged
}
