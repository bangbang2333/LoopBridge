package com.sam.closedloop.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

class TrendTimelineWindowPolicyTest {
    @Test
    fun `real current time defines the shared chart end without future padding`() {
        val end = TrendTimelineWindowPolicy.currentEndMillis(time(21, 39))

        assertEquals(time(21, 39), end)
    }

    @Test
    fun `an exact half-hour current time also stays unchanged`() {
        val end = TrendTimelineWindowPolicy.currentEndMillis(time(21, 30))

        assertEquals(time(21, 30), end)
    }

    private fun time(hour: Int, minute: Int): Long =
        (hour * 60L + minute) * 60L * 1_000L
}
