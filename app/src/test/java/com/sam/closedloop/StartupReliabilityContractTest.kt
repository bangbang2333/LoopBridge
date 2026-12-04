package com.sam.closedloop

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupReliabilityContractTest {

    @Test
    fun `crash recorder is installed before application and AndroidX provider work`() {
        val application = source("RuntimeApplication.kt")
        val attach = application.substringAfter("override fun attachBaseContext")
            .substringBefore("override fun onCreate")
        val onCreate = application.substringAfter("override fun onCreate")
            .substringBefore("override fun onTrimMemory")
        val initialization = application.substringAfter("private fun initializeApplication")
            .substringBefore("override fun onTrimMemory")

        assertTrue(attach.contains("installCrashRecorder(bridgeProcess)"))
        assertTrue(attach.contains("MAIN_ATTACH_BASE_CONTEXT"))
        assertFalse(onCreate.contains("installCrashRecorder(bridgeProcess)"))
        assertTrue(initialization.contains("THEME_APPLY_FAILED"))
        assertTrue(initialization.contains("EMERGENCY_JOURNAL_RECOVERY_FAILED"))
        assertTrue(initialization.contains("MAIN_APPLICATION_READY"))
        assertTrue(onCreate.contains("APPLICATION_INITIALIZATION_FAILED"))
        assertTrue(onCreate.contains("catch (error: Exception)"))
    }

    @Test
    fun `minimal crash marker is committed before database backed diagnostics`() {
        val runtime = source("sync/RuntimeDiagnosticsStore.kt")
        val crash = runtime.substringAfter("fun recordCrash(")
            .substringBefore("fun lifecycle(")

        assertTrue(crash.contains("KEY_LAST_CRASH_STARTUP_STAGE"))
        assertTrue(crash.contains(".commit()"))
        assertTrue(crash.indexOf(".commit()") < crash.indexOf("setAppForegroundState"))
        assertTrue(crash.indexOf(".commit()") < crash.indexOf("BridgeEventStore.recordCriticalSync"))
    }

    @Test
    fun `theme read degrades for UI but startup exposes failure for diagnostics`() {
        val theme = source("ui/ThemePreferenceStore.kt")

        assertTrue(theme.contains("readStoredChoice(context).getOrNull()"))
        assertTrue(theme.contains("readStoredChoice(context).getOrThrow()"))
        assertTrue(theme.contains("resolveStoredChoice"))
    }

    @Test
    fun `optional UI sections fail soft without swallowing cancellation or fatal errors`() {
        val surface = source("PrimarySurface.kt")
        val glucose = surface.substringAfter("private fun renderGlucose()")
            .substringBefore("private fun renderGlucoseUnsafe()")
        val chart = surface.substringAfter("private fun updateChart()")
            .substringBefore("private fun updateTrendSummary")

        assertTrue(glucose.contains("catch (error: Exception)"))
        assertFalse(glucose.contains("catch (error: Throwable)"))
        assertTrue(surface.contains("render_nightscout_status"))
        assertTrue(chart.contains("catch (cancelled: CancellationException)"))
        assertTrue(chart.contains("throw cancelled"))
        assertTrue(chart.contains("load_trend_chart"))
    }

    @Test
    fun `main activity publishes bounded cold start stages`() {
        val surface = source("PrimarySurface.kt")

        assertTrue(surface.contains("MAIN_ACTIVITY_ON_CREATE_ENTER"))
        assertTrue(surface.contains("MAIN_ACTIVITY_LAYOUT_INFLATED"))
        assertTrue(surface.contains("MAIN_ACTIVITY_INITIAL_RENDER_COMPLETE"))
        assertTrue(surface.contains("MAIN_ACTIVITY_ON_RESUME_ENTER"))
        assertTrue(surface.contains("MAIN_ACTIVITY_RESUMED_PRIVACY_DIALOG"))
        assertTrue(surface.contains("MAIN_ACTIVITY_RESUMED_PRIVACY_REQUIRED"))
        assertTrue(surface.contains("MAIN_ACTIVITY_RESUMED_ONBOARDING"))
        assertTrue(surface.contains("MAIN_ACTIVITY_RESUMED_ACCESS_CHECK"))
        assertTrue(surface.contains("MAIN_ACTIVITY_RESUMED"))
    }

    private fun source(relative: String): String {
        val roots = listOf(
            File("app/src/main/java/com/sam/closedloop"),
            File("src/main/java/com/sam/closedloop")
        )
        val root = roots.firstOrNull(File::isDirectory)
            ?: error("Cannot locate Android source root")
        return File(root, relative).readText()
    }
}
