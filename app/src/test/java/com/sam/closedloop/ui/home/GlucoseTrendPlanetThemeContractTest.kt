package com.sam.closedloop.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseTrendPlanetThemeContractTest {

    @Test
    fun `plain chart uses clean adaptive points while photo chart keeps constellation stars`() {
        val source = trendSource()
        val pointDrawing = source.substringAfter("private fun drawPoints(")
            .substringBefore("private fun drawOverviewConstellationStars(")
        val defaultPointDrawing = source.substringAfter("private fun drawDefaultPoints(")
            .substringBefore("private fun drawOverviewConstellationStars(")

        assertTrue(pointDrawing.contains("if (photoBackgroundEnabled)"))
        assertTrue(pointDrawing.contains("drawDetailedPoints(canvas, left, right, top, bottom, start, end)"))
        assertTrue(pointDrawing.contains("drawOverviewConstellationStars(canvas, left, right, top, bottom, start, end)"))
        assertTrue(pointDrawing.contains("drawDefaultPoints(canvas, left, right, top, bottom, start, end)"))
        assertTrue(defaultPointDrawing.contains("TrendSeriesPresentationPolicy.drawsDefaultPoint("))
        assertTrue(defaultPointDrawing.contains("canvas.drawCircle(point.x, point.y, radius, defaultPointPaint)"))
        assertFalse(defaultPointDrawing.contains("drawMiniCelestialBody("))
        assertFalse(defaultPointDrawing.contains("drawGlucoseConstellationStar("))
        assertTrue(source.contains("GlucoseStarTwinklePolicy.state(starTwinkleProgress, stableSeed, selected)"))
        assertTrue(source.contains("STAR_TWINKLE_CYCLE_DURATION_MILLIS = 12_000L"))
        assertTrue(source.contains("repeatCount = ValueAnimator.INFINITE"))
        assertTrue(source.contains("private fun drawSelectedDefaultPoint("))
        assertTrue(source.contains("private fun drawSelectedGlucoseStar("))
        assertTrue(source.contains("selectedEvent == null && (photoBackgroundEnabled || selectedReading == null)"))
        assertTrue(source.contains("CelestialKind.EARTH, null -> EARTH_ROTATION_DURATION_MILLIS"))
        assertTrue(source.contains("repeatCount = if (selectedEvent != null) 0 else ValueAnimator.INFINITE"))
        assertTrue(source.contains("selected = true"))
        assertFalse(source.substringAfter("val reading = readings.getOrNull(selectedIndex) ?: return")
            .substringBefore("private fun drawFoodEventCard(")
            .contains("drawTelescopeRing("))
    }

    @Test
    fun `observation backdrop feathers a layered galaxy only over the portrait`() {
        val source = trendSource()

        assertTrue(source.contains("val starDust = List(52)"))
        assertTrue(source.contains("if (!photoBackgroundEnabled) return"))
        assertTrue(source.contains("PHOTO_OBSERVATION_SCRIM_ALPHA = 124"))
        assertTrue(source.contains("PHOTO_OBSERVATION_SCRIM_ALPHA * observationProgress"))
        assertTrue(source.contains("Color.argb(scrimAlpha, 8, 24, 38)"))
        assertTrue(source.contains("Color.argb((250 * reveal).roundToInt(), 2, 14, 24)"))
        assertTrue(source.contains("nebulaPaint.shader = RadialGradient("))
        assertTrue(source.contains("nebulaPaint.shader = LinearGradient("))
        assertTrue(source.contains("floatArrayOf(0f, 0.48f, 0.82f, 1f)"))
        assertTrue(source.contains("distanceFade"))
        assertTrue(source.contains("PorterDuff.Mode.DST_IN"))
        assertTrue(source.contains("floatArrayOf(0f, 0.12f, 0.88f, 1f)"))
        assertTrue(source.contains("floatArrayOf(0f, 0.18f, 0.82f, 1f)"))
        assertTrue(source.contains("left,\n            0f,\n            right,\n            0f"))
    }

    @Test
    fun `stars twinkle continuously while event inspection still holds for five seconds`() {
        val source = trendSource()
        val surface = sourceFile(
            "app/src/main/java/com/sam/closedloop/PrimarySurface.kt",
            "src/main/java/com/sam/closedloop/PrimarySurface.kt"
        ).readText()

        assertTrue(source.contains("repeatCount = if (selectedEvent != null) 0 else ValueAnimator.INFINITE"))
        assertTrue(source.contains("interpolator = LinearInterpolator()"))
        assertTrue(source.contains("ensureStarTwinkleAnimation()"))
        assertTrue(source.contains("starTwinkleAnimator?.cancel()"))
        assertTrue(source.contains("val holdMillis = if (selectedFoodEventIndex >= 0 || selectedUserEventIndex >= 0)"))
        assertTrue(source.contains("postDelayed(autoDismissRunnable, holdMillis)"))
        assertTrue(source.contains("EVENT_ANIMATION_DURATION_MILLIS = 5_000L"))
        assertTrue(source.contains("INSPECTION_HOLD_AFTER_RELEASE_MILLIS = 1_000L"))
        assertTrue(surface.contains("binding.chartAxis.postDelayed(axisAutoHide, 1_000L)"))
    }

    private fun trendSource(): String = sourceFile(
        "app/src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt",
        "src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt"
    ).readText()

    private fun sourceFile(vararg candidates: String): File =
        candidates.asSequence().map(::File).firstOrNull(File::isFile)
            ?: error("Cannot locate ${candidates.joinToString()}")
}
