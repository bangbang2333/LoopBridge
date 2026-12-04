package com.sam.closedloop.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseTrendScatterContractTest {

    @Test
    fun `home trend adapts point and line rendering without changing constellation rendering`() {
        val source = sourceFile(
            "app/src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt",
            "src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt"
        ).readText()

        assertTrue(source.contains("visibleReadings = TrendPointDensityPolicy.reduce(nextReadings, rangeHours)"))
        assertTrue(source.contains("TrendPointDensityPolicy.pointRadiusDp(rangeHours)"))
        assertTrue(source.contains("TrendPointDensityPolicy.nonOverlappingIndices("))
        assertTrue(source.contains("pointReadings.forEachIndexed { index, reading ->"))
        assertTrue(source.contains("private fun drawLine(canvas"))
        assertTrue(source.contains("drawLine(canvas, left, right, top, bottom, windowStart, windowEnd)"))
        assertTrue(source.contains("TrendSeriesPresentationPolicy.drawsDefaultLine(rangeHours)"))
        assertTrue(source.contains("drawDefaultPoints(canvas, left, right, top, bottom, start, end)"))
        assertTrue(source.contains("if (photoBackgroundEnabled)"))
        assertTrue(source.contains("lineHaloPaint,"))
        assertTrue(source.contains("lineCorePaint,"))
        assertTrue(source.contains("MAX_CONNECTED_GAP_MILLIS"))
        assertTrue(source.contains("drawMiniCelestialBody("))
        assertTrue(source.contains("drawGlucoseConstellationStar("))
        assertTrue(source.contains("GlucoseStarTwinklePolicy.state("))
    }

    @Test
    fun `default statistics and photo constellation stay as separate presentations`() {
        val layout = sourceFile(
            "app/src/main/res/layout/activity_main.xml",
            "src/main/res/layout/activity_main.xml"
        ).readText()
        val surface = sourceFile(
            "app/src/main/java/com/sam/closedloop/PrimarySurface.kt",
            "src/main/java/com/sam/closedloop/PrimarySurface.kt"
        ).readText()
        val chart = sourceFile(
            "app/src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt",
            "src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt"
        ).readText()

        assertTrue(layout.contains("android:id=\"@+id/trendChartFrame\""))
        assertTrue(layout.contains("android:id=\"@+id/trendWindowSummaryText\""))
        assertTrue(layout.contains("android:id=\"@+id/trendSummaryGrid\""))
        assertTrue(layout.contains("android:id=\"@+id/trendHighestValueText\""))
        assertTrue(layout.contains("android:id=\"@+id/trendLowestValueText\""))
        assertTrue(layout.contains("android:id=\"@+id/trendAverageValueText\""))
        assertTrue(layout.contains("android:id=\"@+id/trendFluctuationValueText\""))
        assertTrue(surface.contains("TrendSummaryPolicy.displayText(currentRange.label, it)"))
        assertTrue(surface.contains("binding.trendSummaryGrid.visibility = if (hasHomeBackground) View.GONE else View.VISIBLE"))
        assertTrue(surface.contains("DEFAULT_TREND_CHART_HEIGHT_DP = 180"))
        assertTrue(surface.contains("PHOTO_TREND_CHART_HEIGHT_DP = 310"))
        assertTrue(chart.contains("if (photoBackgroundEnabled) {"))
        assertTrue(
            chart.contains(
                "drawHourlyPoints(canvas, data, left, right, top, bottom, start, end, alphaScale, hours)"
            )
        )
        assertFalse(chart.contains("hourly.zipWithNext()"))
        assertTrue(chart.contains("drawOverviewConstellationStars(canvas, left, right, top, bottom, start, end)"))
        assertTrue(chart.contains("drawGlucoseConstellationStar("))
    }

    @Test
    fun `range reload keeps the previous summary visible until replacement data arrives`() {
        val surface = sourceFile(
            "app/src/main/java/com/sam/closedloop/PrimarySurface.kt",
            "src/main/java/com/sam/closedloop/PrimarySurface.kt"
        ).readText()

        assertFalse(surface.contains("updateTrendSummary(emptyList())"))
        assertTrue(surface.contains("updateTrendSummary(history, range.lowMmolL, range.highMmolL)"))
    }

    private fun sourceFile(vararg candidates: String): File =
        candidates.asSequence().map(::File).firstOrNull(File::isFile)
            ?: error("Cannot locate ${candidates.joinToString()}")
}
