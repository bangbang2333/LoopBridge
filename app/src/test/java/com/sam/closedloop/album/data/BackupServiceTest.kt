package com.sam.closedloop.album.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupServiceTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun acceptsOnlyRelativeNormalizedEntries() {
        assertTrue(BackupService.isSafeEntry("manifest.json"))
        assertTrue(BackupService.isSafeEntry("images/abc.jpg"))
        assertFalse(BackupService.isSafeEntry("../vault.json"))
        assertFalse(BackupService.isSafeEntry("images/../../vault.json"))
        assertFalse(BackupService.isSafeEntry("/absolute/file"))
        assertFalse(BackupService.isSafeEntry("..\\vault.json"))
    }

    @Test
    fun acceptsOnlyPlainImageFileNames() {
        assertTrue(BackupService.isSafeFileName("550e8400-e29b-41d4-a716-446655440000.jpg"))
        assertFalse(BackupService.isSafeFileName("../outside.jpg"))
        assertFalse(BackupService.isSafeFileName("images/inside.jpg"))
        assertFalse(BackupService.isSafeFileName(".."))
    }

    @Test
    fun completeBackupRoundTripsStateAndOriginalImage() {
        val reportsDirectory = temporaryFolder.newFolder("complete-reports")
        val bytes = "original-report-image".toByteArray()
        File(reportsDirectory, "report-a.jpg").writeBytes(bytes)
        val state = stateWithReports(report("a", "report-a.jpg", bytes.sha256()))
        val archive = ByteArrayOutputStream()

        val exportResult = BackupService.export(archive, state, reportsDirectory)
        val payload = BackupService.read(
            ByteArrayInputStream(archive.toByteArray()),
            temporaryFolder.newFolder("complete-restore"),
        )

        assertTrue(exportResult.isComplete)
        assertEquals(1, exportResult.reportsExported)
        assertEquals(state, payload.state)
        assertEquals(BackupMetadata(true, 1, 1), payload.metadata)
        assertArrayEquals(bytes, File(payload.imagesDirectory, "report-a.jpg").readBytes())
    }

    @Test
    fun missingOriginalRejectsCompleteBackupBeforeWritingAnything() {
        val reportsDirectory = temporaryFolder.newFolder("missing-reports")
        val output = ByteArrayOutputStream()
        val state = stateWithReports(report("missing", "missing.jpg", "unused"))

        val error = assertThrows(IncompleteBackupException::class.java) {
            BackupService.export(output, state, reportsDirectory)
        }

        assertEquals(1, error.inspection.missingReports.size)
        assertEquals(0, output.size())
    }

    @Test
    fun explicitPartialBackupFiltersMissingReportsAndTheirReferences() {
        val reportsDirectory = temporaryFolder.newFolder("partial-reports")
        val availableBytes = "available-image".toByteArray()
        File(reportsDirectory, "available.jpg").writeBytes(availableBytes)
        val available = report("available", "available.jpg", availableBytes.sha256())
        val missing = report("missing", "missing.jpg", "not-a-real-hash")
        val category = VaultState.defaultCategories().first()
        val state = VaultState(
            reports = listOf(available, missing),
            categories = VaultState.defaultCategories(),
            measurements = listOf(measurement("m1", available.id, category.id), measurement("m2", missing.id, category.id)),
            categoryAssignments = listOf(assignment(available.id, category.id), assignment(missing.id, category.id)),
        )
        val archive = ByteArrayOutputStream()

        val exportResult = BackupService.export(archive, state, reportsDirectory, allowPartial = true)
        val payload = BackupService.read(
            ByteArrayInputStream(archive.toByteArray()),
            temporaryFolder.newFolder("partial-restore"),
        )

        assertFalse(exportResult.isComplete)
        assertEquals(1, exportResult.reportsExported)
        assertEquals(1, exportResult.reportsSkipped)
        assertEquals(BackupMetadata(false, 2, 1), payload.metadata)
        assertEquals(listOf("available"), payload.state.reports.map(ReportRecord::id))
        assertEquals(listOf("m1"), payload.state.measurements.map(MeasurementRecord::id))
        assertEquals(listOf("available"), payload.state.categoryAssignments.map(ReportCategoryAssignment::reportId))
    }

    @Test
    fun contentHashDetectsChangedOriginalAndAcceptsLegacyBlankHash() {
        val image = temporaryFolder.newFile("hash-report.jpg").apply { writeText("original") }
        val expected = image.readBytes().sha256()

        assertTrue(BackupService.matchesContentHash(image, expected.uppercase()))
        image.writeText("changed")
        assertFalse(BackupService.matchesContentHash(image, expected))
        assertTrue(BackupService.matchesContentHash(image, ""))
    }

    private fun stateWithReports(vararg reports: ReportRecord) = VaultState(reports = reports.toList())

    private fun report(id: String, fileName: String, contentHash: String) = ReportRecord(
        id = id,
        imageFileName = fileName,
        originalDisplayName = "$id.jpg",
        examDate = "2026-08-16",
        addedAt = 1L,
        contentHash = contentHash,
    )

    private fun measurement(id: String, reportId: String, categoryId: String) = MeasurementRecord(
        id = id,
        reportId = reportId,
        categoryId = categoryId,
        originalName = "测试项目",
        result = "1",
        unit = "",
        referenceText = "",
        referenceLow = null,
        referenceHigh = null,
        createdAt = 1L,
    )

    private fun assignment(reportId: String, categoryId: String) = ReportCategoryAssignment(
        reportId = reportId,
        categoryId = categoryId,
        source = CategoryAssignmentSource.MANUAL,
        confidence = 100,
        needsReview = false,
        createdAt = 1L,
    )

    private fun ByteArray.sha256(): String = MessageDigest.getInstance("SHA-256")
        .digest(this)
        .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
}
