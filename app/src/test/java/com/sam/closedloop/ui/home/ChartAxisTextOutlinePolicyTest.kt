package com.sam.closedloop.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartAxisTextOutlinePolicyTest {

    @Test
    fun `small axis labels use a crisp subpixel outline`() {
        assertEquals(0.28f, ChartAxisTextOutlinePolicy.WIDTH_DP)
        assertEquals(96, ChartAxisTextOutlinePolicy.ALPHA)
        assertTrue(ChartAxisTextOutlinePolicy.WIDTH_DP < 0.5f)
        assertTrue(ChartAxisTextOutlinePolicy.ALPHA < 128)
    }
}
