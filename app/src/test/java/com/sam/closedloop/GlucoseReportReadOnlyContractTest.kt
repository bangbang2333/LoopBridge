package com.sam.closedloop

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseReportReadOnlyContractTest {
    private val activity = projectFile(
        "app/src/main/java/com/sam/closedloop/GlucoseReportActivity.kt"
    ).readText()
    private val calculator = projectFile(
        "app/src/main/java/com/sam/closedloop/report/GlucoseReportCalculator.kt"
    ).readText()
    private val reportSources = activity + "\n" + calculator

    @Test
    fun `report reads canonical local history and the local target range`() {
        assertTrue(activity.contains("GlucoseHistoryStore.queryRange("))
        assertTrue(activity.contains("UserPreferencesStore.targetRange(applicationContext)"))
        assertTrue(activity.contains("Dispatchers.IO"))
        assertTrue(calculator.contains("Pure read-only calculations over the canonical local history"))
    }

    @Test
    fun `report has no parser persistence upload alert or dispatch dependency`() {
        listOf(
            "saveCanonical",
            "appendIfNew",
            "saveTargetRange",
            "GlucoseSyncRepository",
            "AapsBroadcastSender",
            "NotificationPipelineService",
            "GlucoseAlertManager",
            "TransportTaskCore",
            "ProfileSyncRepository"
        ).forEach { forbiddenReference ->
            assertFalse(
                "Read-only report must not reference $forbiddenReference",
                reportSources.contains(forbiddenReference)
            )
        }
    }

    @Test
    fun `report is a secondary screen opened from the existing home trend card`() {
        val manifest = projectFile("app/src/main/AndroidManifest.xml").readText()
        val mainLayout = projectFile("app/src/main/res/layout/activity_main.xml").readText()
        val primarySurface = projectFile(
            "app/src/main/java/com/sam/closedloop/PrimarySurface.kt"
        ).readText()

        assertTrue(manifest.contains("android:name=\".GlucoseReportActivity\""))
        assertTrue(manifest.contains("android:exported=\"false\""))
        assertTrue(mainLayout.contains("android:text=\"血糖报告 ›\""))
        assertTrue(primarySurface.contains("Intent(this, GlucoseReportActivity::class.java)"))
        assertFalse(projectFile("app/src/main/res/layout/activity_glucose_report.xml").readText()
            .contains("BottomNavigation"))
    }

    @Test
    fun `report keeps professional range percentages and contextual metric help`() {
        val reportLayout = projectFile(
            "app/src/main/res/layout/activity_glucose_report.xml"
        ).readText()

        assertTrue(reportLayout.contains("@drawable/bg_report_target_row"))
        assertTrue(reportLayout.contains("android:id=\"@+id/reportVeryHighLabel\""))
        assertTrue(reportLayout.contains("android:id=\"@+id/reportVeryHighMetric\""))
        assertFalse(reportLayout.contains("Duration"))
        assertFalse(reportLayout.contains("日均"))
        assertFalse(reportLayout.contains("reportGmiHint"))
        assertTrue(reportLayout.contains("reportMeanHelp"))
        assertTrue(reportLayout.contains("reportGmiHelp"))
        assertTrue(reportLayout.contains("reportCvHelp"))
        assertTrue(reportLayout.contains("reportSdHelp"))
        assertTrue(reportLayout.contains("@drawable/ic_report_question"))
        assertTrue(activity.contains("dialog_report_metric_help"))
        assertTrue(activity.contains("showMetricHelp"))
        assertTrue(activity.contains("bindMetricHelp()"))
        assertFalse(activity.contains("formatCompactDuration"))
        assertTrue(activity.contains("metricWithUnit"))

        val questionIcon = projectFile(
            "app/src/main/res/drawable/ic_report_question.xml"
        ).readText()
        assertTrue(questionIcon.contains("android:width=\"20dp\""))
        assertTrue(questionIcon.contains("android:viewportWidth=\"20\""))
        assertTrue(questionIcon.contains("M10,2c4.418"))
        assertFalse(questionIcon.contains("android:strokeWidth"))
    }

    @Test
    fun `report chart plots align with undecorated section titles`() {
        listOf(
            "app/src/main/java/com/sam/closedloop/ui/report/GlucoseAgpReportView.kt",
            "app/src/main/java/com/sam/closedloop/ui/report/MultiDayGlucoseReportView.kt"
        ).forEach { path ->
            val chart = projectFile(path).readText()
            assertTrue(chart.contains("RectF(0f"))
            assertTrue(chart.contains("labelPaint.textAlign = Paint.Align.LEFT"))
            assertTrue(chart.contains("plot.left + 5f * density"))
            assertFalse(chart.contains("plot.left - 6f * density"))
        }
        val reportLayout = projectFile(
            "app/src/main/res/layout/activity_glucose_report.xml"
        ).readText()
        assertFalse(reportLayout.contains("android:layout_width=\"4dp\""))
    }

    @Test
    fun `report charts prioritize readable glucose reference lines over time grid lines`() {
        listOf(
            "app/src/main/java/com/sam/closedloop/ui/report/GlucoseAgpReportView.kt",
            "app/src/main/java/com/sam/closedloop/ui/report/MultiDayGlucoseReportView.kt"
        ).forEach { path ->
            val chart = projectFile(path).readText()
            assertTrue(chart.contains("horizontalGridPaint"))
            assertTrue(chart.contains("verticalGridPaint"))
            assertTrue(chart.contains("targetBoundaryPaint"))
            assertTrue(chart.contains("targetRangeTicks"))
            assertTrue(chart.contains("axisLabelTicks"))
            assertTrue(chart.contains("value > targetLow && value < targetHigh"))
            assertTrue(chart.contains("upperValue += 2"))
            assertTrue(chart.contains("labelPaint.isFakeBoldText = isTargetBoundary"))
            assertTrue(chart.contains("centeredBaseline"))
            assertFalse(chart.contains("yy - 5f * density"))
            assertFalse(chart.contains("13.9"))
        }
    }

    @Test
    fun `period controls stay outside the scrolling report content`() {
        val reportLayout = projectFile(
            "app/src/main/res/layout/activity_glucose_report.xml"
        ).readText()
        val stickyPanelIndex = reportLayout.indexOf("reportStickyPeriodPanel")
        val scrollViewIndex = reportLayout.indexOf("<ScrollView")

        assertTrue(stickyPanelIndex >= 0)
        assertTrue(scrollViewIndex > stickyPanelIndex)
        assertTrue(reportLayout.indexOf("reportPeriod7") < scrollViewIndex)
        assertTrue(reportLayout.indexOf("reportDateRange") < scrollViewIndex)
        assertTrue(reportLayout.indexOf("reportPreviousPeriod") < scrollViewIndex)
        assertTrue(reportLayout.indexOf("reportNextPeriod") < scrollViewIndex)
        assertTrue(reportLayout.contains("reportScrollView"))
        assertTrue(activity.contains("rememberReportScrollPosition"))
        assertTrue(activity.contains("restoreReportScrollPosition"))
    }

    @Test
    fun `long periods expose coverage and compare without writing history`() {
        val reportLayout = projectFile(
            "app/src/main/res/layout/activity_glucose_report.xml"
        ).readText()
        val agpView = projectFile(
            "app/src/main/java/com/sam/closedloop/ui/report/GlucoseAgpReportView.kt"
        ).readText()
        val multiDayView = projectFile(
            "app/src/main/java/com/sam/closedloop/ui/report/MultiDayGlucoseReportView.kt"
        ).readText()

        assertTrue(reportLayout.contains("reportPeriodFootprint"))
        assertTrue(reportLayout.contains("周期足迹"))
        assertTrue(activity.contains("previousStart"))
        assertTrue(activity.contains("previousSnapshot"))
        assertTrue(activity.contains("reportPreviousLegend"))
        assertTrue(agpView.contains("DashPathEffect"))
        assertTrue(multiDayView.contains("drawDailyOverlays"))
        assertTrue(multiDayView.contains("series.forEachIndexed"))
        assertFalse(multiDayView.contains("takeLast"))
        assertFalse(multiDayView.contains("MAX_VISIBLE_DAYS"))
        assertFalse(multiDayView.contains("drawFullPeriodTrend"))
        assertFalse(activity.contains("平均血糖趋势"))
        assertFalse(reportSources.contains("saveCanonical"))
        assertFalse(reportSources.contains("appendIfNew"))
    }

    private fun projectFile(path: String): File {
        val direct = File(path)
        if (direct.isFile) return direct
        return File("../$path")
    }
}
