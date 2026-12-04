package com.sam.closedloop.notification

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrendIconSilhouetteMatcherTest {
    @Test
    fun sameTransparentOutlineMatchesAcrossBlackAndWhiteTints() {
        val black = intArrayOf(
            pixel(0, 0x000000), pixel(255, 0x0d0d0d),
            pixel(128, 0x0d0d0d), pixel(0, 0x000000)
        )
        val white = intArrayOf(
            pixel(0, 0xffffff), pixel(255, 0xffffff),
            pixel(128, 0xffffff), pixel(0, 0xffffff)
        )

        assertTrue(TrendIconSilhouetteMatcher.matches(black, white))
    }

    @Test
    fun differentArrowOutlinesDoNotMatch() {
        val up = intArrayOf(
            pixel(0, 0x000000), pixel(255, 0x000000),
            pixel(128, 0x000000), pixel(0, 0x000000)
        )
        val down = intArrayOf(
            pixel(0, 0xffffff), pixel(128, 0xffffff),
            pixel(255, 0xffffff), pixel(0, 0xffffff)
        )

        assertFalse(TrendIconSilhouetteMatcher.matches(up, down))
    }

    @Test
    fun fullyOpaqueImagesCannotMatchByAlphaAlone() {
        val dark = IntArray(4) { pixel(255, 0x111111) }
        val light = IntArray(4) { pixel(255, 0xffffff) }

        assertFalse(TrendIconSilhouetteMatcher.matches(dark, light))
    }

    @Test
    fun emptyImagesCannotBecomeAFalseTrendMatch() {
        val transparent = IntArray(4) { pixel(0, 0x000000) }

        assertFalse(TrendIconSilhouetteMatcher.matches(transparent, transparent))
    }

    private fun pixel(alpha: Int, rgb: Int): Int =
        (alpha shl 24) or (rgb and 0x00ffffff)
}
