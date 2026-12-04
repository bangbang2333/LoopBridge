package com.sam.closedloop.notification

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeProcessIsolationContractTest {

    @Test
    fun `bridge status diagnostics cross into the main process before scheduling work`() {
        val source = sourceFile(
            "app/src/main/java/com/sam/closedloop/notification/AssistantPersistentStatusNotification.kt",
            "src/main/java/com/sam/closedloop/notification/AssistantPersistentStatusNotification.kt"
        ).readText()

        assertTrue(source.contains("MaintenanceEventCore.REASON_DIAGNOSTIC_GAP"))
        assertFalse(source.contains("TelemetryTaskCore.triggerUpload"))
    }

    @Test
    fun `maintenance receiver remains in the default process`() {
        val manifest = sourceFile(
            "app/src/main/AndroidManifest.xml",
            "src/main/AndroidManifest.xml"
        ).readText()
        val declaration = Regex(
            """<receiver\s+android:name="\.sync\.BridgeMaintenanceReceiver"[\s\S]*?/>"""
        ).find(manifest)?.value ?: error("BridgeMaintenanceReceiver declaration missing")

        assertFalse(declaration.contains("android:process"))
    }

    @Test
    fun `main process status refreshes are routed to the bridge writer`() {
        val statusSource = sourceFile(
            "app/src/main/java/com/sam/closedloop/notification/AssistantPersistentStatusNotification.kt",
            "src/main/java/com/sam/closedloop/notification/AssistantPersistentStatusNotification.kt"
        ).readText()
        val watchdogPath = statusSource.between(
            "fun refreshFromWatchdog",
            "private fun refreshInternal"
        )
        val processGuard = watchdogPath.indexOf("if (!ProcessUtils.isBridgeProcess(context))")
        val bridgeRequest = watchdogPath.indexOf("PersistentStatusRefreshReceiver.request(context, trigger)")
        val directPublish = watchdogPath.indexOf(".notify(NOTIFICATION_ID, notification)")

        assertTrue("main-process guard missing", processGuard >= 0)
        assertTrue("bridge refresh request missing", bridgeRequest > processGuard)
        assertTrue("direct publish must be behind the bridge guard", directPublish > bridgeRequest)
        assertTrue(
            "status refresh publication must be serialized inside the bridge process",
            statusSource.contains("@Synchronized\n    private fun refreshInternal")
        )
    }

    @Test
    fun `status refresh receiver remains in the bridge process`() {
        val manifest = sourceFile(
            "app/src/main/AndroidManifest.xml",
            "src/main/AndroidManifest.xml"
        ).readText()
        val declaration = Regex(
            """<receiver\s+android:name="\.notification\.PersistentStatusRefreshReceiver"[\s\S]*?/>"""
        ).find(manifest)?.value ?: error("PersistentStatusRefreshReceiver declaration missing")

        assertTrue(declaration.contains("android:process=\":bridge\""))
    }

    @Test
    fun `status-only receiver cannot rescan or reparse glucose`() {
        val source = sourceFile(
            "app/src/main/java/com/sam/closedloop/notification/PersistentStatusRefreshReceiver.kt",
            "src/main/java/com/sam/closedloop/notification/PersistentStatusRefreshReceiver.kt"
        ).readText()

        assertTrue(source.contains("AssistantPersistentStatusNotification.refreshFromWatchdog"))
        assertFalse(source.contains("requestSelectedSourceRefresh"))
        assertFalse(source.contains("GlucoseNotificationStore"))
        assertFalse(source.contains("GlucoseCorrectionStore"))
        assertFalse(source.contains("AapsBroadcastSender"))
    }

    @Test
    fun `bridge application returns before any main process work scheduling`() {
        val source = sourceFile(
            "app/src/main/java/com/sam/closedloop/RuntimeApplication.kt",
            "src/main/java/com/sam/closedloop/RuntimeApplication.kt"
        ).readText()
        val isolationComment = source.indexOf(
            "Never initialize network callbacks or WorkManager scheduling here."
        )
        val bridgeReturn = source.indexOf("return", isolationComment)
        val mainProcessRecovery = source.indexOf("BridgeRecoveryScheduler.restoreIfConsented")

        assertTrue(isolationComment >= 0)
        assertTrue(bridgeReturn > isolationComment)
        assertTrue(mainProcessRecovery > bridgeReturn)
        assertFalse(source.contains("WorkManager.getInstance"))
    }

    @Test
    fun `every diagnostic WorkManager entry point rejects the bridge process first`() {
        val source = sourceFile(
            "app/src/main/java/com/sam/closedloop/sync/TelemetryTaskCore.kt",
            "src/main/java/com/sam/closedloop/sync/TelemetryTaskCore.kt"
        ).readText()

        assertBridgeGuardPrecedesWorkManager(
            source.between("fun schedulePeriodic", "fun triggerUpload")
        )
        val triggerUpload = source.between("fun triggerUpload", "fun triggerFreshGlucoseUpload")
        assertTrue(triggerUpload.contains("if (ProcessUtils.isBridgeProcess(context)) return"))
        assertTrue(triggerUpload.contains("enqueueOneTime"))
        assertBridgeGuardPrecedesWorkManager(
            source.between("fun cancelBusinessWork", "private fun enqueueOneTime")
        )
        assertBridgeGuardPrecedesWorkManager(
            source.between("private fun enqueueOneTime", "private fun networkConstraints")
        )
    }

    private fun assertBridgeGuardPrecedesWorkManager(source: String) {
        val guard = source.indexOf("if (ProcessUtils.isBridgeProcess(context)) return")
        val workManager = source.indexOf("WorkManager.getInstance")
        assertTrue("bridge guard missing", guard >= 0)
        assertTrue("WorkManager call missing", workManager >= 0)
        assertTrue("WorkManager is reachable before the bridge guard", guard < workManager)
    }

    private fun String.between(start: String, end: String): String {
        val startIndex = indexOf(start)
        val endIndex = indexOf(end, startIndex + start.length)
        assertTrue("missing start marker: $start", startIndex >= 0)
        assertTrue("missing end marker: $end", endIndex > startIndex)
        return substring(startIndex, endIndex)
    }

    private fun sourceFile(vararg candidates: String): File =
        candidates.asSequence().map(::File).firstOrNull(File::isFile)
            ?: error("Cannot locate ${candidates.joinToString()}")
}
