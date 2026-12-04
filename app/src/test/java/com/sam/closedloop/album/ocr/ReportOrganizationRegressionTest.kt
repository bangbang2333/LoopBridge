package com.sam.closedloop.album.ocr

import com.sam.closedloop.album.data.*
import org.junit.Assert.*
import org.junit.Test

class ReportOrganizationRegressionTest {
    private fun row(text: String, top: Float = .1f) = OcrCandidate(text = text, topFraction = top, bottomFraction = top + .02f)

    @Test fun dateLabelsBelongToTheirOwnDates() {
        assertEquals("2026-02-24", ReportDateExtractor.extract(listOf(row("检查日期：2026-02-24 报告日期：2026-02-25")))?.isoDate)
        assertEquals("2026-02-24", ReportDateExtractor.extract(listOf(row("检查日期：2026-02-24 打印日期：2026-03-01")))?.isoDate)
        assertEquals("2026-02-24", ReportDateExtractor.extract(listOf(row("出生日期：1990-01-01 检查日期：2026-02-24")))?.isoDate)
    }

    @Test fun adjacentPrintingLabelCannotPoisonExamDate() {
        assertEquals("2026-02-24", ReportDateExtractor.extract(listOf(
            row("打印日期：2026-03-01", .1f), row("检查日期：2026-02-24", .13f),
        ))?.isoDate)
        assertEquals("2026-02-24", ReportDateExtractor.extract(listOf(
            row("检查日期", .1f), row("2026-02-24", .13f),
        ))?.isoDate)
    }

    @Test fun labAbbreviationsDoNotBecomeCtReports() {
        listOf("PCT", "ACTH").forEach { abbreviation ->
            val result = ReportAnalyzer.analyze(listOf(row("检验报告"), row("检查日期：2026-02-24", .15f),
                row("项目名称 结果 单位 参考范围", .2f), row("$abbreviation 1.2 ng/mL 0-5", .3f)))
            assertEquals(ReportKind.LAB_REPORT, result.kind)
        }
        assertEquals(ReportKind.MEDICAL_REPORT, ReportAnalyzer.analyze(listOf(
            row("CT"), row("检查日期：2026-02-24", .15f), row("胸部平扫", .2f),
        )).kind)
    }

    @Test fun aSingleValidProjectKeepsItsGroupEvenWithAnotherReportTheme() {
        val rows = listOf("肌酐" to "肾功能", "葡萄糖" to "糖代谢").map { (name, group) ->
            AnalyzedRow(row(name), ParsedLine(originalName = name, result = "5"), name, group, RowCheckStatus.VERIFIED, emptyList())
        }
        val analysis = ReportAnalysis(ReportKind.LAB_REPORT, "项目名称：肾功能", 90, null, rows, emptyList())
        assertEquals(setOf("肾功能", "糖代谢"), ReportCategoryPlanner.suggestions(analysis).map { it.name }.toSet())
    }

    @Test fun oldCategoriesCollapseWithoutLosingRelevantGroups() {
        assertEquals(setOf("糖代谢", "肾功能", "心血管", "其他检查"), ProjectTaxonomy.mutuallyExclusiveGroups(
            listOf("糖代谢", "胰岛自身抗体", "尿常规", "肾功能", "心电图", "感染筛查", "炎症指标")))
        assertEquals(8, ProjectTaxonomy.groupNames().size)
    }
}
