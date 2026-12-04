package com.sam.closedloop.album.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumPresentationTest {
    @Test fun dateHeadingsAlwaysIncludeYearMonthAndDay() {
        assertEquals("2025年3月19日", AlbumPresentation.dayTitle("2025-03-19"))
        assertEquals("2026年2月26日", AlbumPresentation.dayTitle("2026-02-26"))
        assertEquals("日期待确认", AlbumPresentation.dayTitle("undated"))
    }

    @Test fun listTitleUsesSavedMetadataAndHidesCameraFileNames() {
        val original = report("scan", "2026-09-06").copy(
            originalDisplayName = "Screenshot_20260906.jpg", reportKind = ReportKind.LAB_REPORT,
        )
        assertEquals("糖化血红蛋白", AlbumPresentation.listTitle(original, listOf("糖化血红蛋白")))
        assertEquals("检验报告", AlbumPresentation.listTitle(original, emptyList()))
        assertEquals("入院检查", AlbumPresentation.listTitle(original.copy(originalDisplayName = "入院检查.jpg"), emptyList()))
    }

    private fun report(id: String, date: String, confirmed: Boolean = true) = ReportRecord(
        id = id, imageFileName = "$id.jpg", originalDisplayName = "检查单-$id.jpg",
        examDate = date, addedAt = 1L,
        dateSource = if (confirmed) ReportDateSource.USER else ReportDateSource.FALLBACK_TODAY,
        dateNeedsReview = !confirmed,
    )

    @Test fun monthsSortNewestFirstAndNeverPresentFallbackAsAnActualExamDate() {
        val rows = listOf(report("old", "2026-06-12"), report("unknown", "2026-09-09", false),
            report("new", "2026-09-06"), report("newer", "2026-09-08"))
        val months = AlbumPresentation.months(rows)
        assertEquals(listOf("2026年9月", "2026年6月", "日期待确认"), months.map { it.title })
        assertEquals(listOf("newer", "new"), months.first().reports.map { it.id })
        assertEquals("unknown", months.last().reports.single().id)
    }

    @Test fun searchAndCategoryFilterMustBothMatch() {
        val first = report("a", "2026-09-06").copy(hospital = "测试医院")
        val second = report("b", "2026-09-08").copy(hospital = "其他医院")
        val category = ProjectCategory("c", "糖化血红蛋白", true, "糖代谢")
        val state = VaultState(reports = listOf(first, second), categories = listOf(category),
            categoryAssignments = listOf(ReportCategoryAssignment("a", "c", CategoryAssignmentSource.MANUAL, 100, false, 1)))
        assertEquals(listOf(first), AlbumPresentation.filter(state.reports, state, " 测试 ", "糖代谢"))
        assertTrue(AlbumPresentation.filter(state.reports, state, "其他", "糖代谢").isEmpty())
        assertEquals(listOf(second), AlbumPresentation.filter(state.reports, state, "2026-09-08", ""))
    }

    @Test fun legacyFineLabelsUseBroadFiltersAndUncategorizedReportsStayVisible() {
        val one = report("one", "2026-09-06")
        val two = report("two", "2026-09-07")
        val three = report("three", "2026-09-08")
        val state = VaultState(reports = listOf(one, two, three), categories = listOf(
            ProjectCategory("urine", "尿蛋白", true, "尿常规"),
            ProjectCategory("infection", "感染筛查", true, "感染筛查")),
            categoryAssignments = listOf(
                ReportCategoryAssignment("one", "urine", CategoryAssignmentSource.MANUAL, 100, false, 1),
                ReportCategoryAssignment("two", "infection", CategoryAssignmentSource.MANUAL, 100, false, 1)))
        assertEquals(listOf(one), AlbumPresentation.filter(state.reports, state, "", "肾功能"))
        assertEquals(listOf(two, three), AlbumPresentation.filter(state.reports, state, "", "其他检查"))
        assertEquals(listOf("肾功能"), AlbumPresentation.groups(one, state))
    }

    @Test fun comparisonUsesOnlyTheSelectedCategoryAndOrdersItsOriginalsByDate() {
        val june = report("june", "2026-06-12")
        val september = report("september", "2026-09-06")
        val other = report("kidney", "2026-08-01")
        val unknown = report("unknown", "2026-09-09", false)
        val state = VaultState(reports = listOf(september, other, unknown, june),
            categories = listOf(ProjectCategory("hba1c", "糖化血红蛋白", true, "糖代谢"),
                ProjectCategory("kidney", "肾功能", true, "肾功能")),
            categoryAssignments = listOf("june", "september", "unknown").map {
                ReportCategoryAssignment(it, "hba1c", CategoryAssignmentSource.MANUAL, 100, false, 1)
            } + ReportCategoryAssignment("kidney", "kidney", CategoryAssignmentSource.MANUAL, 100, false, 1))
        val visible = AlbumPresentation.filter(state.reports, state, "", "糖代谢")
        assertEquals(listOf("june", "september", "unknown"), AlbumPresentation.comparisonReports(visible).map { it.id })
        assertEquals(listOf("june"), AlbumPresentation.comparisonReports(
            AlbumPresentation.filter(state.reports, state, "2026-06", "糖代谢")).map { it.id })
    }
}
