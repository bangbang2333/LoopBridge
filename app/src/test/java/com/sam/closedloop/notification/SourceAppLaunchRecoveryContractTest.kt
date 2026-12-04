package com.sam.closedloop.notification

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceAppLaunchRecoveryContractTest {
    @Test
    fun everyAssistantEntryPointThatOpensTheSelectedSourceStartsABoundedRecoveryWindow() {
        val primary = source("PrimarySurface.kt")
            .substringAfter("private fun openSelectedGlucoseSource()")
            .substringBefore("private fun startNotificationWatchdogIfAllowed")
        val permission = source("PermissionSurface.kt")
            .substringAfter("private fun openSelectedSourceApp()")
            .substringBefore("private fun openAapsBroadcastSettings")

        listOf(primary, permission).forEach { launchPath ->
            assertTrue(launchPath.contains("RuntimeService.start("))
            assertTrue(launchPath.contains("NotificationPipelineService.beginSourceAppRecoveryWindow("))
        }
    }

    private fun source(name: String): String = sequenceOf(
        File("app/src/main/java/com/sam/closedloop/$name"),
        File("src/main/java/com/sam/closedloop/$name")
    ).first(File::isFile).readText()
}
