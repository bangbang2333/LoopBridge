package com.sam.closedloop.notification

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeCadenceReliabilityContractTest {
    @Test
    fun `newer reading schedules one android owned watchdog from measurement time`() {
        val pipeline = source("notification/NotificationPipelineService.kt")
        val cadence = source("notification/BridgeCadenceRecoveryAlarm.kt")

        assertTrue(pipeline.contains("BridgeCadenceRecoveryAlarm.scheduleAfterNewReading"))
        assertTrue(pipeline.contains("measuredAtMillis = measuredAt"))
        assertTrue(pipeline.contains("BridgeCadenceRecoveryAlarm.restoreAfterListenerConnected"))
        assertTrue(cadence.contains("EXPECTED_READING_INTERVAL_MILLIS = 5 * 60_000L"))
        assertTrue(cadence.contains("SOURCE_SETTLE_GRACE_MILLIS = 30_000L"))
        assertTrue(cadence.contains("SILICON_DYNAMIC_HEALTH_SETTLE_GRACE_MILLIS = 75_000L"))
        assertTrue(cadence.contains("normalRetryMillisFor(sourcePackage)"))
        assertTrue(cadence.contains("measuredAtMillis + intervalMillis"))
        assertTrue(cadence.contains("IGNORE_NOT_NEWER"))
    }

    @Test
    fun `only entering or leaving 硅基动感健康 replaces a tracked cadence`() {
        val cadence = source("notification/BridgeCadenceRecoveryAlarm.kt")
        val restore = cadence.substring(
            cadence.indexOf("fun restoreAfterListenerConnected"),
            cadence.indexOf("fun onAlarm")
        )

        assertTrue(restore.contains("requiresSiliconDynamicHealthCycleReplacement"))
        assertTrue(restore.contains("normalRetryMillisFor(selectedPackage)"))
        assertTrue(restore.contains("previous = tracked"))
        assertTrue(restore.contains("silicon_dynamic_health_timing_scope_changed"))
        assertTrue(restore.contains("silicon_dynamic_health_timing_upgrade"))
    }

    @Test
    fun `cadence watchdog uses exact non idle alarm and preserves allow idle recovery fallback`() {
        val cadence = source("notification/BridgeCadenceRecoveryAlarm.kt")
        val recovery = source("notification/BridgeRecoveryScheduler.kt")

        assertTrue(cadence.contains("alarmManager.setExact("))
        assertFalse(cadence.contains("setExactAndAllowWhileIdle"))
        assertTrue(recovery.contains("alarmManager.setExactAndAllowWhileIdle"))
        assertTrue(cadence.contains("LONG_OUTAGE_RETRY_MILLIS = 15 * 60_000L"))
        assertTrue(cadence.contains("dozeMayDeferDelivery"))
    }

    @Test
    fun `bridge creation and listener connection rebuild the recovery alarm`() {
        val runtime = source("notification/RuntimeService.kt")
        val pipeline = source("notification/NotificationPipelineService.kt")
        val scheduler = source("notification/BridgeRecoveryScheduler.kt")

        assertTrue(runtime.contains("reason = \"bridge_keep_alive_created\""))
        assertTrue(runtime.contains("force = true"))
        assertTrue(pipeline.contains("BridgeCadenceRecoveryAlarm.restoreAfterListenerConnected"))
        assertTrue(pipeline.contains("force = firstStartForGeneration"))
        assertTrue(scheduler.contains("force: Boolean = false"))
    }

    @Test
    fun `cadence delivery asks bridge for a content free active notification rescan`() {
        val cadence = source("notification/BridgeCadenceRecoveryAlarm.kt")
        val receiver = source("notification/RecoveryEventCore.kt")
        val sourceEvent = source("notification/SourceEventCore.kt")

        assertTrue(receiver.contains("BridgeCadenceRecoveryAlarm.onAlarm"))
        assertTrue(cadence.contains("GlucoseSourceChangedReceiver::class.java"))
        assertTrue(cadence.contains("REASON_CADENCE_WATCHDOG"))
        assertTrue(sourceEvent.contains("cadenceWatchdog -> \"N4203\""))
        assertTrue(sourceEvent.contains("if (cadenceWatchdog)"))
    }

    @Test
    fun `alarm cycle state is cross process and shared preferences are migration only`() {
        val cadence = source("notification/BridgeCadenceRecoveryAlarm.kt")
        val recovery = source("notification/BridgeRecoveryScheduler.kt")

        assertTrue(cadence.contains("BridgeStateStore.putAll"))
        assertTrue(recovery.contains("BridgeStateStore.putAll"))
        assertTrue(cadence.contains("migrateLegacyStateLocked"))
        assertTrue(recovery.contains("migrateLegacyStateLocked"))
        assertFalse(cadence.contains("getSharedPreferences(PREFS"))
        assertFalse(recovery.contains("getSharedPreferences(PREFS"))
        assertFalse(cadence.contains("private const val PREFS ="))
        assertFalse(recovery.contains("private const val PREFS ="))
        assertTrue(cadence.contains("private const val LEGACY_PREFS"))
        assertTrue(recovery.contains("private const val LEGACY_PREFS"))
        assertTrue(cadence.contains("stateBackend\" to \"BRIDGE_STATE_STORE"))
    }

    @Test
    fun `recovery delivery transition happens before restore work`() {
        val scheduler = source("notification/BridgeRecoveryScheduler.kt")
        val receiverEntry = scheduler.substring(
            scheduler.indexOf("fun onRecoveryAlarm"),
            scheduler.indexOf("fun canScheduleExactRecovery")
        )

        assertTrue(receiverEntry.indexOf("BridgeRecoveryAlarm.prepareForRecovery") <
            receiverEntry.indexOf("restoreIfConsented"))
        assertFalse(receiverEntry.contains("return"))
        assertTrue(scheduler.contains("\"deliveryOwnedCurrentCycle\""))
        assertTrue(scheduler.contains("\"idempotentRecoveryRun\" to true"))
        assertTrue(scheduler.contains("RecoveryAlarmDeliveryTransitionPolicy.Action.PREARM_SUCCESSOR"))
        assertTrue(scheduler.contains("Action.REASSERT_CURRENT"))
    }

    @Test
    fun `ordinary recovery refresh always reaches alarm manager reassertion`() {
        val scheduler = source("notification/BridgeRecoveryScheduler.kt")
        val ensureBody = scheduler.substring(
            scheduler.indexOf("fun ensureScheduled"),
            scheduler.indexOf("fun prepareForRecovery")
        )

        assertTrue(ensureBody.contains("schedulePrimaryLocked"))
        assertFalse(ensureBody.contains("currentNextElapsedAt"))
        assertFalse(ensureBody.contains("FLAG_NO_CREATE"))
        assertTrue(scheduler.contains("Decision.REASSERT_CURRENT"))
    }

    @Test
    fun `primary backup and cadence use distinct pending intent identities`() {
        val recovery = source("notification/BridgeRecoveryScheduler.kt")
        val cadence = source("notification/BridgeCadenceRecoveryAlarm.kt")

        assertTrue(recovery.contains("30_401"))
        assertTrue(recovery.contains("30_402"))
        assertTrue(cadence.contains("REQUEST_CODE = 30_403"))
        assertTrue(cadence.contains(".setData(cycleUri(state.cycleId))"))
    }

    @Test
    fun `cadence pending intent carries generation identity and stale delivery preserves current`() {
        val cadence = source("notification/BridgeCadenceRecoveryAlarm.kt")

        assertTrue(cadence.contains(".setData(cycleUri(state.cycleId))"))
        assertTrue(cadence.contains("classifyDelivery"))
        assertTrue(cadence.contains("STALE_DELIVERY_CURRENT_CYCLE_REASSERTED"))
        assertFalse(cadence.contains("prefs.edit().clear()"))
    }

    @Test
    fun `cadence state commit failure never cancels the only accepted wake`() {
        val cadence = source("notification/BridgeCadenceRecoveryAlarm.kt")
        val failureRecovery = cadence
            .substringAfter("if (!stateCommitted) {")
            .substringBefore("val result = ScheduleResult")

        assertTrue(failureRecovery.contains("CadenceStateCommitFailurePolicy.decide"))
        assertTrue(failureRecovery.contains("Action.REASSERT_PREVIOUS_WAKE"))
        assertTrue(failureRecovery.contains("Action.RETAIN_ATTEMPTED_WAKE"))
        assertTrue(failureRecovery.contains("UNTRACKED_FALLBACK_SCHEDULED"))
        assertTrue(failureRecovery.contains("PREVIOUS_ALARM_REASSERTED"))
        assertTrue(
            failureRecovery.indexOf("submitAlarm(") <
                failureRecovery.indexOf("alarmManager.cancel(pendingIntent(context, next))")
        )
        assertFalse(
            cadence.contains(
                "if (!stateCommitted && previous?.cycleId != next.cycleId)"
            )
        )
        assertTrue(cadence.contains("SCHEDULE_STATE_COMMIT_FAILED_PREVIOUS_REASSERTED"))
        assertTrue(cadence.contains("SCHEDULE_STATE_COMMIT_FAILED_NEW_RETAINED"))
        assertTrue(cadence.contains("UNTRACKED_FALLBACK_IDENTITY"))
        assertTrue(cadence.contains("untrackedFallbackPendingIntent(context, next)"))
        assertTrue(cadence.contains("alarmManager.cancel(untrackedFallbackPendingIntent(context))"))
    }

    @Test
    fun `android alarm first wakes default process then explicitly rescans bridge process`() {
        val manifest = sourceFromApp("AndroidManifest.xml")
        val recoveryReceiver = manifest.substring(
            manifest.indexOf(".notification.BridgeRecoveryReceiver"),
            manifest.indexOf("</receiver>", manifest.indexOf(".notification.BridgeRecoveryReceiver"))
        )
        val sourceReceiver = manifest.substring(
            manifest.indexOf(".notification.GlucoseSourceChangedReceiver"),
            manifest.indexOf("/>", manifest.indexOf(".notification.GlucoseSourceChangedReceiver"))
        )

        assertFalse(recoveryReceiver.contains("android:process"))
        assertTrue(sourceReceiver.contains("android:process=\":bridge\""))
    }

    @Test
    fun `temporary invitation cache loss preserves the android recovery wakeup`() {
        val scheduler = source("notification/BridgeRecoveryScheduler.kt")
        val activationGate = scheduler.substring(
            scheduler.indexOf("if (!InvitationActivationStore.mayUseLocally"),
            scheduler.indexOf("val restricted = !ClosedLoopExportGate.isAllowed")
        )

        assertTrue(activationGate.contains("BridgeRecoveryAlarm.ensureScheduled"))
        assertFalse(activationGate.contains("BridgeRecoveryAlarm.cancel"))
    }

    private fun source(relative: String): String = sequenceOf(
        File("app/src/main/java/com/sam/closedloop/$relative"),
        File("src/main/java/com/sam/closedloop/$relative")
    ).first(File::isFile).readText()

    private fun sourceFromApp(relative: String): String = sequenceOf(
        File("app/src/main/$relative"),
        File("src/main/$relative")
    ).first(File::isFile).readText()
}
