package com.sam.closedloop.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseConstellationOverviewContractTest {
    @Test
    fun `photo chart shows constellation anchors while plain chart keeps celestial bodies`() {
        val source = sourceFile(
            "app/src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt",
            "src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt"
        ).readText()

        assertTrue(source.contains("drawOverviewConstellationStars("))
        assertTrue(source.contains("drawDetailedPoints("))
        assertTrue(source.contains("TrendConstellationPolicy.overviewStars("))
        assertTrue(source.contains("drawConstellationSkeleton("))
        assertTrue(source.contains("drawRestingConstellationBackdrop("))
        assertTrue(source.contains("drawFourPointConstellationCore("))
        assertTrue(source.contains("fourPointStarPath("))
        assertTrue(source.contains("if (!photoBackgroundEnabled || isGlucoseDetailActive())"))
        assertTrue(source.contains("if (photoBackgroundEnabled && detailed)"))
        assertTrue(source.contains("drawMiniCelestialBody("))
        assertTrue(source.contains("drawSelectedCelestialBody("))
        assertTrue(source.contains("drawConstellationSkeleton(\n                canvas,"))
        assertTrue(source.contains("alpha = (24 * alphaScale).roundToInt()"))
        assertTrue(source.contains("alpha = (136 * alphaScale).roundToInt()"))
        assertFalse(source.contains("if (detailed) 24 else 8"))
        assertFalse(source.contains("if (detailed) 136 else 42"))
        assertTrue(source.contains("overviewProminence > 0f -> overviewProminence"))
        assertTrue(source.contains("else -> 0.08f"))
        assertFalse(source.contains("constellationVeilPaint"))
        assertFalse(source.contains("starCoreGlowPaint"))
        assertTrue(source.contains("inspectionActive && selectedIndex in readings.indices"))
        assertTrue(source.contains("CONSTELLATION_CYAN"))
        assertFalse(source.contains("DEFAULT_CONSTELLATION_CYAN"))
        assertFalse(source.contains("DEFAULT_CONSTELLATION_EDGE"))
    }

    private fun sourceFile(vararg candidates: String): File =
        candidates.asSequence().map(::File).firstOrNull(File::isFile)
            ?: error("Cannot locate ${candidates.joinToString()}")
}
