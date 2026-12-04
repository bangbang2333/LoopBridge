package com.sam.closedloop.notification

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceStateDurabilityContractTest {
    @Test
    fun `accepted reading commits source freshness as one authoritative transaction`() {
        val store = dataSource("SiliconConnectionStore.kt")
        val markData = store
            .substringAfter("fun markDataReceived(")
            .substringBefore("fun markNotificationUnavailable(")

        assertTrue(markData.contains("): Boolean"))
        assertTrue(markData.contains("readLastDataForUpdate"))
        assertTrue(markData.contains("BridgeStateStore.putAll(context, stateUpdates)"))
        assertTrue(markData.contains("return false"))
        assertTrue(markData.contains("STATE_LAST_NEW_DATA_OBSERVED"))
        assertTrue(markData.contains("STATE_NOTIFICATION_STATE"))
        assertFalse(markData.contains("BridgeStateStore.putLong"))
        assertFalse(markData.contains("BridgeStateStore.putBoolean"))
        assertFalse(markData.contains("BridgeStateStore.remove"))
    }

    @Test
    fun `source status is atomic and pipeline retains card if state commit fails`() {
        val store = dataSource("SiliconConnectionStore.kt")
        val pipeline = notificationSource("NotificationPipelineService.kt")
        val statusPath = pipeline
            .substringAfter("if (classification.kind == GlucoseNotificationClassifier.Kind.SOURCE_STATUS)")
            .substringBefore("if (!classification.isLiveReading)")

        assertTrue(store.contains("data class NotificationStateUpdate"))
        assertTrue(store.contains("return NotificationStateUpdate(state, committed)"))
        assertTrue(statusPath.contains("if (!sourceStateUpdate.committed)"))
        assertTrue(statusPath.contains("SOURCE_STATUS_STATE_COMMIT_FAILED"))
        assertTrue(statusPath.contains("SOURCE_STATUS_STORAGE_FAILED"))
        assertTrue(statusPath.indexOf("markContentProcessed") >
            statusPath.indexOf("if (!sourceStateUpdate.committed)"))
    }

    @Test
    fun `source freshness commit failure cannot complete or clear assistant recovery`() {
        val pipeline = notificationSource("NotificationPipelineService.kt")

        assertTrue(pipeline.contains(".getOrDefault(false)"))
        assertTrue(pipeline.contains("SOURCE_FRESHNESS_STATE_COMMIT_FAILED"))
        assertTrue(pipeline.contains("processingComplete = completion.canonicalLatestSaved &&\n            completion.sourceFreshnessUpdated &&"))
        assertTrue(pipeline.contains("\"sourceFreshnessUpdated\" to completion.sourceFreshnessUpdated"))
    }

    @Test
    fun `active scan evidence reports a failed durable observation write`() {
        val store = dataSource("SourceNotificationObservationStore.kt")
        val writeState = store
            .substringAfter("private fun writeState")
            .substringBefore("private fun stateKey")
        val pipeline = notificationSource("NotificationPipelineService.kt")

        assertTrue(writeState.contains("check(BridgeStateStore.putAll"))
        assertFalse(writeState.contains("BridgeStateStore.putString"))
        assertTrue(pipeline.contains("record_source_notification_scan"))
        assertTrue(pipeline.contains("}.isSuccess"))
    }

    @Test
    fun `medical output and severe-low fail-safe use strict source authority`() {
        val pipeline = notificationSource("NotificationPipelineService.kt")
        val alertManager = notificationSource("GlucoseAlertManager.kt")

        assertTrue(pipeline.contains("GlucoseSourceStore.selectedPackageForOutput(this)"))
        assertTrue(pipeline.contains("PROCESSING_CANCELED_SOURCE_AUTHORITY_UNAVAILABLE"))
        assertTrue(pipeline.contains("expectedSourcePackage = selectedSourcePackageAtEnqueue"))
        assertTrue(pipeline.contains("expectedSourcePackage = expectedSourcePackage"))
        assertTrue(alertManager.contains("expectedSourcePackage: String? = null"))
        assertTrue(alertManager.contains("GlucoseSourceStore.selectedPackageForOutput(context)"))
        assertTrue(alertManager.contains("SOURCE_AUTHORITY_UNAVAILABLE"))
        assertTrue(alertManager.contains("before_critical_low_state_and_output"))
    }

    private fun dataSource(name: String): String = sequenceOf(
        File("app/src/main/java/com/sam/closedloop/data/$name"),
        File("src/main/java/com/sam/closedloop/data/$name")
    ).first(File::isFile).readText()

    private fun notificationSource(name: String): String = sequenceOf(
        File("app/src/main/java/com/sam/closedloop/notification/$name"),
        File("src/main/java/com/sam/closedloop/notification/$name")
    ).first(File::isFile).readText()
}
