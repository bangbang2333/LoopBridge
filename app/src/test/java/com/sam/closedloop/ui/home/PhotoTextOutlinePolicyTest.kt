package com.sam.closedloop.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoTextOutlinePolicyTest {

    @Test
    fun `high contrast text stays crisp without a shadow`() {
        val outline = PhotoTextOutlinePolicy.resolve(
            PhotoContrastStyle(foreground = 0, outline = 0, score = 4.8),
            requestedRadiusDp = 1.9f
        )

        assertEquals(0f, outline.radiusDp)
        assertEquals(0, outline.alpha)
    }

    @Test
    fun `medium contrast uses only a subpixel outline`() {
        val outline = PhotoTextOutlinePolicy.resolve(
            PhotoContrastStyle(foreground = 0, outline = 0, score = 4.0),
            requestedRadiusDp = 1.15f
        )

        assertEquals(0.28f, outline.radiusDp)
        assertEquals(96, outline.alpha)
    }

    @Test
    fun `difficult regions cap the outline instead of blurring large text`() {
        val outline = PhotoTextOutlinePolicy.resolve(
            PhotoContrastStyle(foreground = 0, outline = 0, score = 2.5),
            requestedRadiusDp = 1.9f
        )

        assertEquals(0.42f, outline.radiusDp)
        assertEquals(128, outline.alpha)
    }
}
