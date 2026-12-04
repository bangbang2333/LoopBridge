package com.sam.closedloop.ui.home

import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseStarTwinklePolicyTest {
    @Test
    fun `ordinary stars twinkle out of phase while selected star stays brighter`() {
        val first = GlucoseStarTwinklePolicy.state(0.31f, 101L, selected = false)
        val second = GlucoseStarTwinklePolicy.state(0.31f, 202L, selected = false)
        val selected = GlucoseStarTwinklePolicy.state(0.31f, 101L, selected = true)

        assertNotEquals(first.brightness, second.brightness, 0.001f)
        assertTrue(selected.brightness > first.brightness)
        assertTrue(selected.scale > first.scale)
        assertTrue(selected.flash >= 0.72f)
    }

    @Test
    fun `twinkle cycle joins without a visible jump`() {
        val start = GlucoseStarTwinklePolicy.state(0f, 317L, selected = false)
        val end = GlucoseStarTwinklePolicy.state(1f, 317L, selected = false)

        assertTrue(kotlin.math.abs(start.brightness - end.brightness) < 0.001f)
        assertTrue(kotlin.math.abs(start.flash - end.flash) < 0.001f)
        assertTrue(kotlin.math.abs(start.scale - end.scale) < 0.001f)
    }
}
