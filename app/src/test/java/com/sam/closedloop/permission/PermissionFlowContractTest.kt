package com.sam.closedloop.permission

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionFlowContractTest {
    @Test
    fun `fresh install actively requests and verifies battery and exact alarm access`() {
        val surface = source("com/sam/closedloop/PrimarySurface.kt")
        val manifest = projectFile("app/src/main/AndroidManifest.xml").readText()

        assertTrue(manifest.contains("android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"))
        assertTrue(manifest.contains("android.permission.SCHEDULE_EXACT_ALARM"))
        assertTrue(surface.contains("action = OnboardingAction.BATTERY_OPTIMIZATION"))
        assertTrue(surface.contains("action = OnboardingAction.EXACT_ALARM"))
        assertTrue(surface.contains("Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"))
        assertTrue(surface.contains("Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM"))
        assertTrue(surface.contains("completePendingSpecialAccessRequest()"))
        assertTrue(surface.contains("val canContinue = onboardingPageReady(page)"))
        assertTrue(surface.contains("BridgeRecoveryScheduler.refreshRecoveryAlarm"))
    }

    @Test
    fun `permission journey is recorded locally without a network snapshot collector`() {
        val diagnostics = source("com/sam/closedloop/permission/AppPermissionState.kt")

        assertTrue(diagnostics.contains("category = \"permission\""))
        assertTrue(diagnostics.contains("\"request_started\""))
        assertTrue(diagnostics.contains("\"settings_opened\""))
        assertTrue(diagnostics.contains("\"return_checked\""))
        assertTrue(diagnostics.contains("\"request_result\""))
        assertFalse(projectFile(
            "app/src/main/java/com/sam/closedloop/sync/DeviceDiagnosticsCollector.kt"
        ).exists())
    }

    @Test
    fun `only actual personal image settings request image permission`() {
        val mainRoot = projectFile("app/src/main/java")
        val requestSites = mainRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.readText().contains(".launch(AppPermissionState.mediaRequestPermissions())") }
            .map { it.relativeTo(mainRoot).invariantSeparatorsPath }
            .sorted()
            .toList()

        assertEquals(
            listOf(
                "com/sam/closedloop/PrimarySurface.kt",
                "com/sam/closedloop/widget/GlucoseWidgetConfigurationActivity.kt"
            ),
            requestSites
        )
        val surface = source("com/sam/closedloop/PrimarySurface.kt")
        assertFalse(surface.contains("onboardingImagePermissionLauncher"))
        assertFalse(surface.contains("OnboardingAction.MEDIA_IMAGES"))
    }

    private fun source(path: String): String =
        projectFile("app/src/main/java/$path").readText()

    private fun projectFile(path: String): File {
        val direct = File(path)
        if (direct.exists()) return direct
        return File("../$path")
    }
}
