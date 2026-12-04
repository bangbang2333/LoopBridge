package com.sam.closedloop.notification

import com.sam.closedloop.data.SiliconConnectionStore
import com.sam.closedloop.health.BridgeHealthEvaluator
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantRecoveryStatusTest {
    @Test
    fun `confirmed source without fresh parsed glucose reports assistant reread`() {
        val health = snapshot(sourceCount = 1, scanAgeMillis = 100L)

        val text = assistantPersistentCompactStatusHint(health)

        assertFalse(text.contains("已看到血糖通知"))
        assertTrue(text.contains("已看到来源应用通知"))
        assertTrue(text.contains("尚未读到新血糖"))
        assertFalse(text.contains("请打开血糖仪软件"))
        assertFalse(health.healthy)
    }

    @Test
    fun `accepted glucose always bypasses process local notification signature cache`() {
        assertTrue(assistantPersistentStatusForcePublish("accepted_glucose"))
        assertTrue(assistantPersistentStatusForcePublish("accepted_glucose_source_recovered"))
        assertFalse(assistantPersistentStatusForcePublish("keep_alive_tick"))
        assertFalse(assistantPersistentStatusForcePublish("parsed_glucose_rejected"))
        assertFalse(assistantPersistentStatusForcePublish("accepted_glucose_untrusted_suffix"))
    }

    @Test
    fun `historical source count is not described as currently seen`() {
        val health = snapshot(sourceCount = 1, scanAgeMillis = 5 * 60_000L)

        val text = assistantPersistentCompactStatusHint(health)

        assertFalse(health.sourceNotificationRecentlyConfirmed)
        assertFalse(text.contains("已看到来源应用通知"))
        assertTrue(text.contains("闭环助手尚未读到新血糖"))
    }

    @Test
    fun `accepted path saves health then refreshes status and widgets before completion broadcast`() {
        val pipeline = projectFile(
            "app/src/main/java/com/sam/closedloop/notification/NotificationPipelineService.kt"
        ).readText()
        val acceptedPath = pipeline
            .substringAfter("val latestSaveAttempt = saveCanonicalLatest")
            .substringBefore("val localCoreComplete =")
        val freshnessHelper = pipeline
            .substringAfter("private fun commitAcceptedSourceFreshness")
            .substringBefore("private fun recordCanonicalStorageFailure")

        val saveLatest = acceptedPath.indexOf("(latest)")
        val saveHealth = freshnessHelper.indexOf("SiliconConnectionStore.markDataReceived")
        val freshReadingGuard = freshnessHelper.indexOf("if (acceptedReadingFresh)")
        val clearNoDataAlert = freshnessHelper.indexOf("clearNoDataProblem")
        val freshnessCall = acceptedPath.indexOf("commitAcceptedSourceFreshness")
        val aapsDispatch = acceptedPath.indexOf("AapsBroadcastSender.sendIfEnabled")
        val severeLowAlert = acceptedPath.indexOf("GlucoseAlertManager.handleReadingAt")
        val healthCard = acceptedPath.indexOf("AssistantPersistentStatusNotification.requestAcceptedRefresh")
        val refreshWidgets = acceptedPath.indexOf("GlucoseWidgetUpdater.refreshAll")
        val completionBroadcast = acceptedPath.indexOf("ACTION_GLUCOSE_UPDATED")

        assertTrue(saveLatest >= 0)
        assertTrue(saveHealth >= 0)
        assertTrue(freshReadingGuard > saveHealth)
        assertTrue(clearNoDataAlert > freshReadingGuard)
        assertTrue(freshnessCall > saveLatest)
        assertTrue(aapsDispatch > freshnessCall)
        assertTrue(severeLowAlert > aapsDispatch)
        assertTrue(healthCard > severeLowAlert)
        assertTrue(freshnessHelper.contains("GlucoseDataLossAlertManager.evaluate"))
        assertTrue(refreshWidgets > aapsDispatch)
        assertTrue(completionBroadcast > refreshWidgets)
        assertTrue(acceptedPath.contains("SaveResult.SAVED_NEWER ||"))
        assertTrue(acceptedPath.contains("SaveResult.UPDATED_SAME_MEASUREMENT"))
        assertFalse(acceptedPath.contains("canonicalLatestSaved = latestSaveResult != null"))
        assertTrue(freshnessHelper.contains("val sourceFreshnessUpdated = canonicalLatestSaved &&"))
        assertTrue(freshnessHelper.contains(".getOrDefault(false)"))
        assertTrue(freshnessHelper.contains("SOURCE_FRESHNESS_STATE_COMMIT_FAILED"))
        assertTrue(freshnessHelper.contains("acceptedHealth?.glucoseState =="))
        assertTrue(freshnessHelper.contains("BridgeHealthEvaluator.GlucoseState.FRESH"))
        assertFalse(freshnessHelper.contains("AssistantPersistentStatusNotification"))
        val cardBranch = acceptedPath.substringAfter("GlucoseAlertManager.handleReadingAt")
            .substringBefore("AssistantPersistentStatusNotification.requestAcceptedRefresh")
        assertTrue(cardBranch.contains("if (sourceFreshnessUpdated)"))
        assertFalse(cardBranch.contains("GlucoseSourceStore."))
    }

    private fun snapshot(
        sourceCount: Int,
        scanAgeMillis: Long?
    ) = BridgeHealthEvaluator.Snapshot(
        evaluatedAt = 1L,
        listenerAccessEnabled = true,
        listenerConnected = true,
        listenerHeartbeatAt = 1L,
        listenerHeartbeatAgeMillis = 0L,
        listenerState = BridgeHealthEvaluator.ListenerState.HEALTHY,
        lastGlucoseAt = 1L,
        lastGlucoseObservedAt = 1L,
        glucoseAgeMillis = BridgeHealthEvaluator.GLUCOSE_INTERRUPTED_MILLIS + 1L,
        sourceNotificationState = SiliconConnectionStore.NotificationState.CLEAR,
        glucoseState = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
        overallState = BridgeHealthEvaluator.OverallState.PROBLEM,
        sourceNotificationCount = sourceCount,
        sourceNotificationScanAgeMillis = scanAgeMillis
    )

    private fun projectFile(path: String): File {
        val direct = File(path)
        if (direct.isFile) return direct
        return File("../$path")
    }
}
