package com.sam.closedloop.notification

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CanonicalGlucoseStorageContractTest {
    @Test
    fun `latest glucose commits source and global rows atomically and fails closed`() {
        val store = source("GlucoseNotificationStore.kt")
        val savePath = store
            .substringAfter("fun saveIfNotOlder")
            .substringBefore("fun getLatest")

        assertTrue(store.contains("STORAGE_FAILED"))
        assertTrue(savePath.contains("BridgeStateStore.readStringResult"))
        assertTrue(savePath.contains("BridgeStateStore.ReadResult.Failure"))
        assertTrue(savePath.contains("BridgeStateStore.putAll("))
        assertTrue(savePath.contains("sourceStateKey(notification.sourcePackage) to encoded"))
        assertTrue(savePath.contains("STATE_KEY_LATEST to encoded"))
        assertTrue(savePath.contains("if (!committed) return SaveResult.STORAGE_FAILED"))
        assertTrue(savePath.contains("canonicalStatePersisted\" to true"))
        assertTrue(savePath.contains("operation = \"legacy_mirror\""))
        assertFalse(savePath.contains("BridgeStateStore.putString("))
    }

    @Test
    fun `storage failure retains retry and cannot enter normal accepted outputs`() {
        val pipeline = source("NotificationPipelineService.kt")
        val failedStoragePath = pipeline
            .substringAfter("if (latestSaveResult == null ||")
            .substringBefore("// Data clearing can invalidate privacy/invitation bootstrap")
        val failureHelper = pipeline
            .substringAfter("private fun recordCanonicalStorageFailure")
            .substringBefore("private fun runCanonicalStorageFailureCriticalLowFailSafe")

        assertTrue(failedStoragePath.contains("SaveResult.STORAGE_FAILED"))
        assertTrue(failedStoragePath.contains("recordCanonicalStorageFailure"))
        assertTrue(failedStoragePath.contains("CANONICAL_STORAGE_FAILED"))
        assertTrue(failedStoragePath.trimEnd().endsWith("return\n        }"))
        assertTrue(failureHelper.contains("runCanonicalStorageFailureCriticalLowFailSafe"))
        assertTrue(failureHelper.contains("lastFailedVersion = contentVersion"))
        assertTrue(failureHelper.contains("notificationRetainedForRetry\" to true"))
        listOf(
            "AapsBroadcastSender",
            "GlucoseHistoryStore",
            "GlucoseSyncRepository",
            "scheduleAfterNewReading",
            "markDataReceived",
            "markContentProcessed"
        ).forEach { forbidden ->
            assertFalse("storage failure escaped to $forbidden", failedStoragePath.contains(forbidden))
        }
    }

    @Test
    fun `canonical success is an explicit whitelist and fresh health gates recovery clearing`() {
        val pipeline = source("NotificationPipelineService.kt")

        assertTrue(pipeline.contains("latestSaveResult == GlucoseNotificationStore.SaveResult.SAVED_NEWER ||"))
        assertTrue(pipeline.contains("GlucoseNotificationStore.SaveResult.UPDATED_SAME_MEASUREMENT"))
        assertFalse(pipeline.contains("canonicalLatestSaved = latestSaveResult != null"))
        assertFalse(pipeline.contains("localCoreComplete = latestSaveResult != null"))
        assertTrue(pipeline.contains("acceptedHealth?.glucoseState =="))
        assertTrue(pipeline.contains("BridgeHealthEvaluator.GlucoseState.FRESH"))
    }

    @Test
    fun `source captured at enqueue is rechecked before canonical commit`() {
        val pipeline = source("NotificationPipelineService.kt")
        val beforeCommit = pipeline
            .substringAfter("// RemoteViews inflation and parsing can be slow.")
            .substringBefore("val previouslyStored =")
        val normalOutputs = pipeline.substringAfter("val previouslyStored =")

        assertTrue(pipeline.contains("selectedSourcePackageAtEnqueue"))
        assertTrue(pipeline.contains("fun sourceSelectionCurrent(checkpoint: String)"))
        assertTrue(pipeline.contains("GlucoseSourceStore.selectedPackageForOutput(this)"))
        assertTrue(beforeCommit.contains("sourceSelectionCurrent(\"before_canonical_commit\")"))
        assertTrue(pipeline.contains("sourceSelectionCurrent(\"after_canonical_commit\")"))
        assertTrue(pipeline.contains("sourceSelectionCurrent(\"before_cadence_and_aaps_dispatch\")"))
        assertTrue(pipeline.contains("aaps_source_superseded_before_broadcast"))
        assertTrue(pipeline.contains("sourceSelectionCurrent(\"after_aaps_before_glucose_alert\")"))
        assertTrue(pipeline.contains("sourceSelectionCurrent(\"after_alert_before_history_and_cloud\")"))
        assertTrue(pipeline.contains("AapsDispatchResult.SOURCE_SUPERSEDED"))
        assertTrue(pipeline.contains("PROCESSING_CANCELED_SOURCE_AUTHORITY_UNAVAILABLE"))
        assertTrue(normalOutputs.contains("saveCanonicalLatest(latest)"))
        assertTrue(normalOutputs.contains("AapsBroadcastSender.sendIfEnabled"))
    }

    private fun source(name: String): String = sequenceOf(
        File("app/src/main/java/com/sam/closedloop/notification/$name"),
        File("src/main/java/com/sam/closedloop/notification/$name")
    ).first(File::isFile).readText()
}
