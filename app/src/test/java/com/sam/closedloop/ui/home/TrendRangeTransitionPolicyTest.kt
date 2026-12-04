package com.sam.closedloop.ui.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrendRangeTransitionPolicyTest {
    @Test
    fun `default chart replaces ranges without animation`() {
        assertFalse(
            TrendRangeTransitionPolicy.shouldAnimate(
                photoBackgroundEnabled = false,
                hasExistingReadings = true,
                rangeChanged = true
            )
        )
    }

    @Test
    fun `photo constellation may animate an actual range change`() {
        assertTrue(
            TrendRangeTransitionPolicy.shouldAnimate(
                photoBackgroundEnabled = true,
                hasExistingReadings = true,
                rangeChanged = true
            )
        )
        assertFalse(
            TrendRangeTransitionPolicy.shouldAnimate(
                photoBackgroundEnabled = true,
                hasExistingReadings = false,
                rangeChanged = true
            )
        )
        assertFalse(
            TrendRangeTransitionPolicy.shouldAnimate(
                photoBackgroundEnabled = true,
                hasExistingReadings = true,
                rangeChanged = false
            )
        )
    }
}
