package com.sam.closedloop.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrendUserEventVisualContractTest {
    @Test
    fun `event visuals use persistent beams and five second enlarged motion`() {
        val source = sourceFile(
            "app/src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt",
            "src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt"
        ).readText()

        assertTrue(source.contains("drawUserEventBeams("))
        assertTrue(source.contains("val baseAlpha = if (selected) 1f else 0.56f"))
        assertTrue(source.contains("drawEventBeamAnchorFlare("))
        assertTrue(source.contains("softenedEdgeAlpha"))
        assertTrue(source.contains("EVENT_MARKER_RADIUS_DP = 8.2f"))
        assertTrue(source.contains("drawEventMarkerShell("))
        assertTrue(source.contains("0.94f + edgeAlpha * 0.06f"))
        assertTrue(source.contains("drawSourceJumpGlyph("))
        assertTrue(source.contains("drawMiniStarship("))
        assertTrue(source.contains("drawDoublePortalSourceWarp("))
        assertTrue(source.contains("drawGoldenFingerGlyph("))
        assertTrue(source.contains("drawOverlordCoronaTouch("))
        assertTrue(source.contains("drawOverlordHand("))
        assertTrue(source.contains("drawOperationWarpArchive("))
        assertTrue(source.contains("eventSelectionScale("))
        assertTrue(source.contains("drawEventSelectionOrbit("))
        assertFalse(source.contains("drawSelectedEventProjection("))
        assertTrue(source.contains("EVENT_ANIMATION_DURATION_MILLIS = 5_000L"))
        assertTrue(source.contains("repeatCount = if (selectedEvent != null) 0 else ValueAnimator.INFINITE"))
        assertTrue(source.contains("TrendUserEventClusterPolicy.cluster("))
        assertFalse(source.contains("collisionOffset("))
        assertTrue(source.contains("drawEventClusterCard("))
        assertTrue(source.contains("selectedCluster.eventIndices.map { userEvents[it] }"))
        assertTrue(source.contains("按时间顺序"))
        assertTrue(source.contains("\"切换血糖来源\" else \"调整血糖校准\""))
    }

    @Test
    fun `event animation uses the full card while data keeps its original plot bounds`() {
        val chartSource = sourceFile(
            "app/src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt",
            "src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt"
        ).readText()
        val axisSource = sourceFile(
            "app/src/main/java/com/sam/closedloop/ui/home/AxisCanvasCore.kt",
            "src/main/java/com/sam/closedloop/ui/home/AxisCanvasCore.kt"
        ).readText()
        val layoutSource = sourceFile(
            "app/src/main/res/layout/activity_main.xml",
            "src/main/res/layout/activity_main.xml"
        ).readText()
        val trendTag = layoutSource.substringAfter("<com.sam.closedloop.ui.home.GlucoseTrendChartView")
            .substringBefore("/>")

        assertTrue(chartSource.contains("val left = plotLeft()"))
        assertTrue(chartSource.contains("val right = plotRight()"))
        assertTrue(chartSource.contains("PLOT_LEFT_INSET_DP = 30f"))
        assertTrue(chartSource.contains("PLOT_RIGHT_INSET_DP = 34f"))
        assertTrue(axisSource.contains("PLOT_LEFT_INSET_DP = 30f"))
        assertTrue(axisSource.contains("PLOT_RIGHT_INSET_DP = 34f"))
        assertFalse(trendTag.contains("layout_marginStart"))
        assertFalse(trendTag.contains("layout_marginEnd"))
    }

    private fun sourceFile(vararg candidates: String): File =
        candidates.asSequence().map(::File).firstOrNull(File::isFile)
            ?: error("Cannot locate ${candidates.joinToString()}")
}
