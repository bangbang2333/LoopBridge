package com.sam.closedloop.album.data

import org.junit.Assert.*
import org.junit.Test

class AlbumExamplesTest {
    private val real = ReportRecord("real", "real.jpg", "示例医院的真实报告", "2026-09-09", addedAt = 1)

    @Test fun firstOpenShowsExamplesWithoutAddingThemToStoredRecords() {
        val stored = VaultState()
        assertTrue(stored.reports.isEmpty())
        assertEquals(5, AlbumExamples.presentation(stored).reports.size)
        assertTrue(AlbumExamples.presentation(stored).reports.all(AlbumExamples::isPreview))
        assertTrue(VaultJson.decode(VaultJson.encode(stored)).reports.isEmpty())
    }

    @Test fun realSaveHidesExamplesAndClearingLaterDoesNotBringThemBack() {
        val saved = AlbumExamples.afterSave(VaultState(), VaultState(reports = listOf(real)))
        assertTrue(saved.hasImportedReports)
        assertEquals(listOf(real), AlbumExamples.presentation(saved).reports)
        val restored = VaultJson.decode(VaultJson.encode(saved))
        val cleared = AlbumExamples.afterSave(restored, VaultState())
        assertTrue(cleared.hasImportedReports)
        assertTrue(AlbumExamples.presentation(cleared).reports.isEmpty())
    }

    @Test fun migrationRemovesOnlyExactLegacyExampleIdentities() {
        val example = AlbumExamples.state.reports.first().copy(id = "album-demo-1")
        val similarUserRecord = example.copy(id = "user-copy", originalDisplayName = "示例", contentHash = "user-original")
        val next = AlbumExamples.afterSave(VaultState(), VaultState(reports = listOf(example, real, similarUserRecord)))
        assertEquals(listOf(real, similarUserRecord), next.reports)
        assertFalse(AlbumExamples.isLegacyExample(example.copy(contentHash = "different-content")))
    }

    @Test fun legacyExamplesAloneDoNotCountAsARealImport() {
        val legacy = AlbumExamples.state.reports.first().copy(id = "album-demo-1")
        val migrated = AlbumExamples.afterSave(VaultState(reports = listOf(legacy)), VaultState(reports = listOf(legacy)))
        assertTrue(migrated.reports.isEmpty())
        assertFalse(migrated.hasImportedReports)
        assertEquals(5, AlbumExamples.presentation(migrated).reports.size)
    }

    @Test fun aLoadFailureMustNotBeDisguisedAsANewExampleAlbum() {
        assertTrue(AlbumExamples.presentation(VaultState(), loadFailed = true).reports.isEmpty())
    }
}
