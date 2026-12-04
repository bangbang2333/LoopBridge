package com.sam.closedloop.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class BackgroundTransparencyTest {
    @Test
    fun `user transparency clamps to the complete zero through one hundred range`() {
        assertEquals(0, BackgroundTransparency.clamp(-1))
        assertEquals(0, BackgroundTransparency.clamp(0))
        assertEquals(57, BackgroundTransparency.clamp(57))
        assertEquals(100, BackgroundTransparency.clamp(100))
        assertEquals(100, BackgroundTransparency.clamp(101))
    }

    @Test
    fun `zero is solid and one hundred is fully transparent`() {
        assertEquals(255, BackgroundTransparency.opacityAlpha(0))
        assertEquals(128, BackgroundTransparency.opacityAlpha(50))
        assertEquals(0, BackgroundTransparency.opacityAlpha(100))
        assertEquals(24, BackgroundTransparency.scaleAlpha(48, 50))
        assertEquals(0, BackgroundTransparency.scaleAlpha(132, 100))
    }
}
