package com.sam.closedloop.album.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumOrganizationTest {
    @Test
    fun groupsOnlyDocumentOrUserConfirmedDatesAndKeepsUnknownDatesLast() {
        val sections = AlbumOrganization.sections(
            listOf(
                report("ocr-old", "2025-01-02", ReportDateSource.OCR, addedAt = 20),
                report("user-new", "2026-03-04", ReportDateSource.USER, addedAt = 10),
                report("file-name", "2026-05-06", ReportDateSource.FILE_NAME, addedAt = 40),
                report("fallback", "2026-08-16", ReportDateSource.FALLBACK_TODAY, addedAt = 30),
                report("legacy", "2024-01-01", ReportDateSource.LEGACY, addedAt = 50),
            ),
        )

        assertEquals(listOf("2026-03-04", "2025-01-02", "undated"), sections.map { it.key })
        assertEquals(listOf("legacy", "file-name", "fallback"), sections.last().reports.map { it.id })
        assertEquals("日期待定", sections.last().title)
    }

    @Test
    fun keepsNewestImportedImageFirstWithinTheSameDay() {
        val section = AlbumOrganization.sections(
            listOf(
                report("first", "2026-05-04", ReportDateSource.OCR, addedAt = 1),
                report("second", "2026-05-04", ReportDateSource.OCR, addedAt = 2),
            ),
        ).single()

        assertEquals(listOf("second", "first"), section.reports.map { it.id })
        assertTrue(AlbumOrganization.hasReliableReportDate(section.reports.first()))
        assertFalse(
            AlbumOrganization.hasReliableReportDate(
                report("flagged", "2026-05-04", ReportDateSource.OCR, addedAt = 3, needsReview = true),
            ),
        )
    }

    private fun report(
        id: String,
        examDate: String,
        source: ReportDateSource,
        addedAt: Long,
        needsReview: Boolean = source !in setOf(ReportDateSource.OCR, ReportDateSource.USER),
    ) = ReportRecord(
        id = id,
        imageFileName = "$id.jpg",
        originalDisplayName = "$id.jpg",
        examDate = examDate,
        addedAt = addedAt,
        dateSource = source,
        dateNeedsReview = needsReview,
    )
}
