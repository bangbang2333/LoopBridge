package com.sam.closedloop.notification

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class SourceAppAutoRecoveryContractTest {
    private fun source(name: String) = File("src/main/java/com/sam/closedloop/$name").readText()
    private val recovery = source("notification/SourceAppAutoRecovery.kt")

    @Test fun `automatic recovery is driven by runtime and independent watchdog not UI taps`() {
        val runtime = source("notification/RuntimeService.kt").substringAfter("private val ticker =")
            .substringBefore("override fun onCreate()")
        val watchdog = source("notification/HealthTaskCore.kt")
        assertTrue(runtime.contains("SourceAppAutoRecovery.requestCheck(this@RuntimeService, \"keep_alive_tick\")"))
        assertTrue(watchdog.contains("SourceAppAutoRecovery.requestCheck(context, \"health_check_worker\")"))
        assertTrue(runtime.indexOf("SourceAppAutoRecovery.requestCheck") < runtime.indexOf("AssistantPersistentStatusNotification.refresh("))
    }

    @Test fun `recovery is independent of sound notification settings and parser implementation`() {
        assertFalse(recovery.contains("GlucoseAlertStore"))
        assertFalse(recovery.contains("dataLossAlertEnabled"))
        assertFalse(recovery.contains("AssistantNotificationManager.isEnabled"))
        assertFalse(recovery.contains("AapsBroadcastSender"))
        assertFalse(recovery.contains("GlucoseAlarmPlayer"))
        assertFalse(recovery.contains("ParsedGlucoseValidator"))
        assertFalse(recovery.contains("saveSelected"))
    }

    @Test fun `an independent coalesced executor prevents blocking glucose or foreground promotion`() {
        assertTrue(recovery.contains("Executors.newSingleThreadExecutor"))
        assertTrue(recovery.contains("if (!queued.compareAndSet(false, true)) return"))
        assertTrue(recovery.contains("finally {\n                    queued.set(false)"))
        assertFalse(recovery.contains("Thread.sleep"))
        assertFalse(recovery.contains("AlarmManager"))
    }

    @Test fun `only an authoritative supported selected source with local authorization can open`() {
        listOf("PrivacyConsentStore.isAccepted", "InvitationActivationStore.mayUseLocally",
            "ClosedLoopExportGate.isAllowed", "isNotificationListenerEnabled",
            "GlucoseSourceStore.selectedPackageForOutput", "GlucoseSourceStore.isSupportedPackage").forEach {
            assertTrue(it, recovery.contains(it))
        }
        assertTrue(recovery.contains("GlucoseSourceStore.selectedPackageForOutput(context) != sourcePackage"))
        assertFalse(recovery.contains("forceStopPackage"))
        assertFalse(recovery.contains("killBackgroundProcesses"))
    }

    @Test fun `request is not reported as proven activity visibility or sensor recovery`() {
        assertTrue(recovery.contains("\"activityVisibleVerified\" to false"))
        assertTrue(recovery.contains("\"glucoseRecovered\" to (outcome == \"RECOVERED\")"))
        assertTrue(recovery.contains("NotificationPipelineService.beginSourceAppRecoveryWindow(context,"))
        assertTrue(recovery.contains("\"automatic_no_data_10m\""))
        assertTrue(recovery.contains("BridgeStateStore.readStringResult"))
        assertTrue(recovery.contains("BridgeStateStore.compareAndSetString"))
    }
}
