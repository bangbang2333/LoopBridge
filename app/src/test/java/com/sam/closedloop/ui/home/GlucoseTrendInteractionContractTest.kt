package com.sam.closedloop.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseTrendInteractionContractTest {

    @Test
    fun `default range changes replace atomically while photo ranges may animate`() {
        val source = sourceFile(
            "app/src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt",
            "src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt"
        ).readText()

        assertTrue(source.contains("TrendRangeTransitionPolicy.shouldAnimate("))
        assertTrue(source.contains("photoBackgroundEnabled = photoBackgroundEnabled"))
        assertTrue(source.contains("ValueAnimator.ofFloat(0f, 1f)"))
        assertTrue(source.contains("RANGE_TRANSITION_DURATION_MILLIS = 230L"))
        assertTrue(source.contains("LATEST_PULSE_DURATION_MILLIS = 520L"))
        assertTrue(source.contains("ValueAnimator.areAnimatorsEnabled()"))
        assertTrue(source.contains("latestKey != lastLatestReadingKey"))
        assertTrue(source.contains("previousX + (finalX - previousX) * rangeTransitionProgress"))
    }

    @Test
    fun `tapping the selected range does not reload the chart`() {
        val surface = sourceFile(
            "app/src/main/java/com/sam/closedloop/PrimarySurface.kt",
            "src/main/java/com/sam/closedloop/PrimarySurface.kt"
        ).readText()

        assertTrue(surface.contains("if (selected == currentRange) return"))
    }

    @Test
    fun `observation mode uses a night lens selected star and light haptics without crosshair`() {
        val chartSource = sourceFile(
            "app/src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt",
            "src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt"
        ).readText()
        val axisSource = sourceFile(
            "app/src/main/java/com/sam/closedloop/ui/home/AxisCanvasCore.kt",
            "src/main/java/com/sam/closedloop/ui/home/AxisCanvasCore.kt"
        ).readText()
        val surfaceSource = sourceFile(
            "app/src/main/java/com/sam/closedloop/PrimarySurface.kt",
            "src/main/java/com/sam/closedloop/PrimarySurface.kt"
        ).readText()

        assertTrue(chartSource.contains("performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)"))
        assertTrue(chartSource.contains("drawObservationBackdrop("))
        assertTrue(chartSource.contains("RadialGradient("))
        assertTrue(chartSource.contains("TrendPointDensityPolicy.telescopeX("))
        assertTrue(chartSource.contains("drawSelectedGlucoseStar("))
        assertTrue(chartSource.contains("drawTelescopeRing("))
        assertTrue(chartSource.contains("drawReadingCard("))
        assertTrue(chartSource.contains("TrendReadingCardPlacementPolicy.top("))
        assertTrue(chartSource.contains("SELECTION_FLARE_DURATION_MILLIS = 420L"))
        assertTrue(chartSource.contains("coreFocusAlpha = if (isUnselectedInObservation) 1f - 0.16f"))
        assertFalse(chartSource.contains("crosshairPaint"))
        assertTrue(chartSource.contains("fun endInspection()"))
        assertTrue(chartSource.contains("fun dismissInspection()"))
        assertTrue(chartSource.contains("fun isBlankAt(x: Float, y: Float)"))
        assertTrue(axisSource.contains("fun setInspectionActive(active: Boolean)"))
        assertTrue(axisSource.contains("AXIS_REVEAL_DURATION_MILLIS = 180L"))
        assertTrue(axisSource.contains("value == 15 || value == 0"))
        assertTrue(axisSource.contains("setOf(0, ticks.lastIndex / 2, ticks.lastIndex)"))
        assertTrue(surfaceSource.contains("binding.chartAxis.setInspectionActive(true)"))
        assertTrue(surfaceSource.contains("binding.trendChart.endInspection()"))
        assertTrue(surfaceSource.contains("binding.trendChart.dismissInspection()"))
        assertTrue(surfaceSource.contains("binding.trendChart.isBlankAt(event.x, event.y)"))
        assertTrue(surfaceSource.contains("binding.chartAxis.setInspectionActive(false)"))
    }

    @Test
    fun `photo constellation visitors can be held for their name and resume on release`() {
        val chartSource = sourceFile(
            "app/src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt",
            "src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt"
        ).readText()
        val surfaceSource = sourceFile(
            "app/src/main/java/com/sam/closedloop/PrimarySurface.kt",
            "src/main/java/com/sam/closedloop/PrimarySurface.kt"
        ).readText()

        assertTrue(chartSource.contains("TrendAmbientMotionPolicy.ambientVisitors(starTwinkleProgress, ambientCycleIndex)"))
        assertTrue(chartSource.contains("drawCompactAsteroid("))
        assertTrue(chartSource.contains("drawCompactRingedPlanet("))
        assertTrue(chartSource.contains("drawCompactSatellite("))
        assertTrue(chartSource.contains("drawCompactPulsar("))
        assertTrue(chartSource.contains("drawCompactSupernova("))
        assertTrue(chartSource.contains("drawCompactSpiralGalaxy("))
        assertTrue(chartSource.contains("drawCompactStarship("))
        assertTrue(chartSource.contains("fun holdAmbientVisitorAt(x: Float, y: Float): Boolean"))
        assertTrue(chartSource.contains("starTwinkleAnimator?.pause()"))
        assertTrue(chartSource.contains("animator.resume()"))
        assertTrue(chartSource.contains("canvas.drawText(visitor.name"))
        assertTrue(chartSource.contains("if (!photoBackgroundEnabled || isGlucoseDetailActive()"))
        assertTrue(surfaceSource.contains("holdingAmbientVisitor = binding.trendChart.holdAmbientVisitorAt"))
        assertTrue(surfaceSource.contains("binding.trendChart.releaseAmbientVisitor()"))
        assertTrue(surfaceSource.contains("if (!holdingAmbientVisitor && moved)"))
    }

    private fun sourceFile(vararg candidates: String): File =
        candidates.asSequence().map(::File).firstOrNull(File::isFile)
            ?: error("Cannot locate ${candidates.joinToString()}")
}
