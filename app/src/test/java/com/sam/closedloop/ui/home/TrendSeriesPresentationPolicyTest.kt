package com.sam.closedloop.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrendSeriesPresentationPolicyTest {
    @Test
    fun `short windows use dots and long windows use a line`() {
        assertEquals(
            TrendSeriesPresentationPolicy.DefaultMode.POINTS,
            TrendSeriesPresentationPolicy.defaultMode(3)
        )
        assertEquals(
            TrendSeriesPresentationPolicy.DefaultMode.POINTS_AND_LINE,
            TrendSeriesPresentationPolicy.defaultMode(6)
        )
        assertEquals(
            TrendSeriesPresentationPolicy.DefaultMode.LINE,
            TrendSeriesPresentationPolicy.defaultMode(24)
        )
    }

    @Test
    fun `line windows retain only latest and outside target markers`() {
        assertTrue(TrendSeriesPresentationPolicy.drawsDefaultPoint(24, isLatest = true, isOutsideTarget = false))
        assertTrue(TrendSeriesPresentationPolicy.drawsDefaultPoint(24, isLatest = false, isOutsideTarget = true))
        assertFalse(TrendSeriesPresentationPolicy.drawsDefaultPoint(24, isLatest = false, isOutsideTarget = false))
    }
}
