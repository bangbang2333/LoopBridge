package com.sam.closedloop.notification

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationContentRecoveryContractTest {
    @Test
    fun `fresh metadata stale content remains rejected while bounded rereads recover snapshots`() {
        val pipeline = source("NotificationPipelineService.kt")

        assertTrue(pipeline.contains("assessFreshMetadataWithStaleMeasurement"))
        assertTrue(pipeline.contains("FRESH_METADATA_STALE_CONTENT"))
        assertTrue(pipeline.contains("freshMetadataStaleContentRetryKey"))
        assertTrue(pipeline.contains("activeNotifications.orEmpty().firstOrNull"))
        assertTrue(pipeline.contains("VALIDATION_REJECTED"))
        assertFalse(pipeline.contains("STALE_MEASUREMENT_CANNOT_RECOVER_WITHOUT_CONTENT_CHANGE"))
    }

    @Test
    fun `exhausted stale snapshot recovery is forced once per cooldown`() {
        val pipeline = source("NotificationPipelineService.kt")

        assertTrue(pipeline.contains("fresh_metadata_stale_content_exhausted"))
        assertTrue(pipeline.contains("listenerRecoveryCooldownDecision"))
        assertTrue(pipeline.contains("requestListenerRecovery(trigger, force = true)"))
        assertTrue(pipeline.contains("LISTENER_RECOVERY_COOLDOWN_SUPPRESSED"))
        assertTrue(pipeline.contains("LISTENER_RECOVERY_REQUESTED"))
        assertTrue(pipeline.contains("cooldownClaimDurablyCommitted"))
        assertTrue(pipeline.contains("LISTENER_RECOVERY_REQUESTED_VOLATILE_COOLDOWN"))
    }

    @Test
    fun `user source app window is finite cross process and observable`() {
        val pipeline = source("NotificationPipelineService.kt")
        val requestStore = source("SourceAppRecoveryRequestStore.kt")

        assertTrue(pipeline.contains("fun beginSourceAppRecoveryWindow(context: Context"))
        assertTrue(pipeline.contains("GlucoseSourceChangedReceiver::class.java"))
        assertTrue(pipeline.contains("source_app_recovery_window"))
        listOf("STARTED", "ATTEMPT", "RECOVERED", "EXHAUSTED").forEach {
            assertTrue("missing recovery-window outcome $it", pipeline.contains("\"$it\""))
        }
        assertTrue(requestStore.contains("STATE_REQUEST"))
        assertTrue(requestStore.contains("compareAndSetString"))
        assertTrue(requestStore.contains("private fun Request.toJson"))
        val exhaustedPath = pipeline
            .substringAfter("private fun finishSourceAppRecoveryWindowExhausted")
            .substringBefore("private fun completeSourceAppRecoveryWindowIfFresh")
        val recoveredPath = pipeline
            .substringAfter("private fun completeSourceAppRecoveryWindowIfFresh")
            .substringBefore("private fun isCurrentConnection")
        assertTrue(exhaustedPath.contains("SourceAppRecoveryRequestStore.clear(this, window.requestId)"))
        assertTrue(recoveredPath.contains("SourceAppRecoveryRequestStore.clear(this, window.requestId)"))
        assertFalse(pipeline.contains("SourceAppRecoveryRequestStore.clear(this, window.id)"))
        assertFalse(requestStore.contains("STATE_ID"))
        assertFalse(requestStore.contains("STATE_TRIGGER"))
        assertFalse(requestStore.contains("STATE_REQUESTED_AT"))
    }

    @Test
    fun `fresh accepted source state is published without weakening safety outputs`() {
        val pipeline = source("NotificationPipelineService.kt")

        assertTrue(pipeline.contains("sourceFreshnessUpdated"))
        assertTrue(pipeline.contains("GlucoseSourceStore.selectedPackageForOutput(this) == sourcePackage"))
        assertTrue(pipeline.contains("acceptedHealth?.glucoseState =="))
        assertTrue(pipeline.contains("BridgeHealthEvaluator.GlucoseState.FRESH"))
        assertTrue(pipeline.contains("acceptedReadingFresh"))
        assertTrue(pipeline.contains("clearNoDataProblem"))
        assertTrue(pipeline.contains("GlucoseAlertManager.handleReadingAt"))
        assertTrue(pipeline.contains("accepted_glucose_source_recovered"))
        assertTrue(pipeline.contains("SaveResult.SAVED_NEWER"))
        assertTrue(pipeline.contains("scheduleAfterNewReading"))
    }

    @Test
    fun `cadence and source refresh keep a wakelocked correlated transaction`() {
        val pipeline = source("NotificationPipelineService.kt")
        val wakeLock = source("BridgeCpuWakeLock.kt")

        assertTrue(pipeline.contains("stage = \"source_refresh_transaction\""))
        assertTrue(pipeline.contains("outcome = \"REQUESTED\""))
        assertTrue(pipeline.contains("\"QUERY\""))
        assertTrue(pipeline.contains("\"PROCESS_TERMINAL_\$outcome\""))
        assertTrue(pipeline.contains("PROCESS_TERMINAL_QUEUE_DRAINED"))
        assertTrue(pipeline.contains("PROCESSING_MARKER_REACHED"))
        assertTrue(pipeline.contains("one_shot_source_refresh_query"))
        assertTrue(pipeline.contains("one_shot_source_refresh_processing"))
        assertTrue(pipeline.contains("BridgeCpuWakeLock.acquireLease"))
        assertTrue(pipeline.contains("BridgeCpuWakeLock.withLock"))
        assertTrue(pipeline.contains("RECOVERY_TRANSACTION_WAKE_LOCK_MILLIS"))
        assertTrue(wakeLock.contains("class Lease"))
        assertTrue(wakeLock.contains("wake_lock_lease"))
        assertTrue(wakeLock.contains("lease.release(\"TIMEOUT\")"))
        assertFalse(wakeLock.contains("BridgeStateStore"))
        assertTrue(wakeLock.contains("lease.attachTimeout(timeoutExecutor.schedule("))
        assertTrue(wakeLock.contains("timeoutFuture.getAndSet(null)?.cancel(false)"))
    }

    @Test
    fun `every source app attempt and zero-card completion keep an end-to-end wake lease`() {
        val pipeline = source("NotificationPipelineService.kt")
        val sourceWindow = pipeline
            .substringAfter("private fun startSourceAppRecoveryWindow")
            .substringBefore("private fun scheduleOneShotSelectedSourceScan")
        val oneShot = pipeline
            .substringAfter("private fun runOneShotSelectedSourceScan")
            .substringBefore("private fun recordOneShotSourceScanTerminal")

        assertTrue(sourceWindow.contains("val posted = pollingHandler.postDelayed"))
        assertTrue(sourceWindow.contains("BridgeCpuWakeLock.acquireLease("))
        assertTrue(sourceWindow.contains("source_app_recovery_attempt_transaction"))
        assertTrue(sourceWindow.contains("correlationId = \"\${window.id}:\${index + 1}\""))
        assertFalse(sourceWindow.contains("initialAttemptLease"))
        assertFalse(oneShot.contains("release(\"NO_SOURCE_NOTIFICATION\")"))
        assertTrue(oneShot.contains("PROCESSING_MARKER_REACHED_NO_CARD"))
        assertTrue(oneShot.contains("BRIDGE_HANDLER_REJECTED_NO_CARD_MARKER"))
    }

    @Test
    fun `transient reread reports handler rejection and cancels superseded source`() {
        val pipeline = source("NotificationPipelineService.kt")
        val retry = pipeline
            .substringAfter("private fun scheduleTransientCardRetry")
            .substringBefore("private fun freshMetadataStaleContentRetryKey")

        assertTrue(retry.contains("val posted = pollingHandler.postDelayed"))
        assertTrue(retry.contains("if (!posted)"))
        assertTrue(retry.contains("RETRY_SCHEDULE_FAILED"))
        assertTrue(retry.contains("HANDLER_REJECTED"))
        assertTrue(retry.contains("TransientRetryScheduleResult.SCHEDULE_FAILED"))
        assertTrue(retry.contains("SOURCE_SELECTION_SUPERSEDED"))
        assertTrue(retry.contains("assessOutputSourceGate"))
        assertTrue(retry.contains("SOURCE_AUTHORITY_UNAVAILABLE"))
    }

    @Test
    fun `active recovery scans publish observation and refresh visible evidence after parsing`() {
        val pipeline = source("NotificationPipelineService.kt")

        assertTrue(pipeline.split("recordSelectedSourceActiveScan(").size >= 4)
        assertTrue(pipeline.contains("SourceNotificationObservationStore.recordScan"))
        assertTrue(pipeline.contains("publishActiveSourceScanCompletion"))
        assertTrue(pipeline.contains("AssistantNotificationManager.refreshNoDataProblemIfActive"))
        assertTrue(pipeline.contains("source_app_recovery_attempt_complete"))
        assertTrue(pipeline.contains("one_shot_source_refresh_complete"))
    }

    @Test
    fun `source-app exhaustion only rebinds after active-scan stale-content contradiction`() {
        val pipeline = source("NotificationPipelineService.kt")
        val exhaustedPath = pipeline
            .substringAfter("private fun finishSourceAppRecoveryWindowExhausted")
            .substringBefore("private fun completeSourceAppRecoveryWindowIfFresh")

        assertTrue(pipeline.contains("activeScanKeyHashesByAttempt"))
        assertTrue(pipeline.contains("STALE_CONTENT_CONTRADICTION_CONFIRMED"))
        assertTrue(pipeline.contains("shouldRequestListenerRecoveryAfterSourceAppWindow"))
        assertTrue(exhaustedPath.contains("if (listenerRecoveryEligible)"))
        assertTrue(exhaustedPath.contains("source_app_recovery_window_exhausted_confirmed_stale_content"))
        assertTrue(exhaustedPath.contains("NotificationState.DISCONNECTED"))
        assertTrue(exhaustedPath.contains("NotificationState.UNAVAILABLE"))
        assertTrue(exhaustedPath.contains("\"totalDurationMillis\" to totalDurationMillis"))
        assertTrue(exhaustedPath.contains("\"totalAttempts\" to recoveryOffsets.size"))
        assertTrue(exhaustedPath.contains("\"scheduledWindowDurationMillis\""))
    }

    @Test
    fun `enqueue safety gates remain after removing unused diagnostic aggregation`() {
        val pipeline = source("NotificationPipelineService.kt")
        val callback = pipeline
            .substringAfter("override fun onNotificationPosted")
            .substringBefore("private fun scheduleSelectedSourceActiveScan")

        listOf(
            "if (selectedSourcePackageAtEnqueue == null)",
            "if (!selectedSource)",
            "if (!localCoreBootstrapAllowed(this))",
            "if (!isCurrentConnection(expectedGeneration))",
            "if (!::bridgeHandler.isInitialized)",
            "handoffLease?.release(\"CALLBACK_POST_REJECTED\")"
        ).forEach { guard -> assertTrue("missing enqueue guard $guard", pipeline.contains(guard)) }
        assertFalse(pipeline.contains("recordEnqueueDropSnapshot"))
        assertFalse(pipeline.contains("countsByReason"))
        assertTrue(callback.contains("enqueueNotificationProcessing"))
        assertFalse(callback.contains("if (!localCoreBootstrapAllowed"))
    }

    @Test
    fun `authorized listener session has bounded retry and generation safe disconnects`() {
        val pipeline = source("NotificationPipelineService.kt")

        assertTrue(pipeline.contains("ensureAuthorizedListenerSession(\"listener_connected\")"))
        assertTrue(pipeline.contains("AUTHORIZED_SESSION_RETRY_DELAYS_MILLIS"))
        assertTrue(pipeline.contains("START_RETRY_FAILED"))
        assertTrue(pipeline.contains("START_EXHAUSTED_RECOVERY_REQUESTED"))
        assertTrue(pipeline.contains("authorizedSessionGateDetails"))
        assertTrue(pipeline.contains("expectedConnectionGeneration"))
        assertTrue(pipeline.contains("expectedConnectionGeneration = connectionGeneration.takeIf"))
    }

    private fun source(name: String): String = sequenceOf(
        File("app/src/main/java/com/sam/closedloop/notification/$name"),
        File("src/main/java/com/sam/closedloop/notification/$name")
    ).first(File::isFile).readText()
}
