package com.sam.closedloop.permission

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class SourceAppAccessContractTest {
    @Test fun `discovery requires consent and stays off the UI thread`() {
        val surface = source("SourceAppAccessSurface.kt")
        assertTrue(surface.contains("if (!authorized()) { finish(); return }"))
        assertTrue(surface.contains("PrivacyConsentStore.isAccepted(this)"))
        assertTrue(surface.contains("withContext(Dispatchers.IO)"))
        assertTrue(surface.contains("packageManager.getPackageInfo(packageName, 0)"))
        assertFalse(surface.contains("packageManager.getInstalledPackages"))
        assertFalse(surface.contains("packageManager.getInstalledApplications"))
        assertTrue(surface.contains("catch (_: PackageManager.NameNotFoundException) { null }"))
    }

    @Test fun `opening a source only requests a launch and never implies a permission grant`() {
        val surface = source("SourceAppAccessSurface.kt")
        val open = surface.substringAfter("private fun openSource(").substringBefore("private fun openSettings(")
        assertTrue(open.contains("launchExternalPackage(source.packageName)"))
        assertTrue(open.contains("REQUEST_DISPATCHED"))
        assertTrue(open.contains("\"systemGrantVerified\" to false"))
        assertFalse(open.contains("\"GRANTED\""))
        assertTrue(surface.contains("action(\"打开\") { openSource(installed) }"))
        assertFalse(surface.contains("已授权"))
        assertFalse(surface.contains("授权成功"))
        val resume = surface.substringAfter("override fun onResume()").substringBefore("override fun onSaveInstanceState")
        assertFalse(resume.contains("launchExternalPackage("))
        assertFalse(resume.contains("openSource("))
        assertTrue(resume.contains("\"UNKNOWN\""))
    }

    @Test fun `permission prep cannot select sources affect therapy or enable automatic launches`() {
        val surface = source("SourceAppAccessSurface.kt")
        listOf("saveSelected(", "sendBroadcast(", "AapsBroadcastSender", "beginSourceAppRecoveryWindow",
            "RuntimeService.start(", "AlarmManager", "postDelayed", "FloatingGlucoseOverlayStore").forEach {
            assertFalse("Preparation must not call $it", surface.contains(it))
        }
        val primary = source("PrimarySurface.kt")
        val switching = primary.substringAfter("private fun performSourceSwitch(").substringBefore("private fun showSourceGuide(")
        assertFalse(switching.contains("launchExternalPackage"))
        assertFalse(switching.contains("SourceAppAccessActivity"))
    }

    @Test fun `new setup has a stable non exported entry and existing users retain manual access`() {
        val manifest = file("AndroidManifest.xml").readText()
        assertTrue(Regex("android:name=\".SourceAppAccessActivity\"\\s+android:exported=\"false\"").containsMatchIn(manifest))
        assertFalse(manifest.contains("android.permission.QUERY_ALL_PACKAGES"))
        assertFalse(manifest.contains("android.permission.BIND_ACCESSIBILITY_SERVICE"))
        assertTrue(source("PermissionSurface.kt").contains("content.addView(sourceAppAccessEntry())"))
        val primary = source("PrimarySurface.kt")
        assertTrue(primary.contains("action = OnboardingAction.SOURCE_APP_ACCESS"))
        assertTrue(primary.contains("activateLocalUi(allowPermissionPrompts = !offerSourceAccess)"))
        val readiness = primary.substringAfter("private fun onboardingPageReady(").substringBefore("private fun renderFirstRunOnboarding(")
        assertFalse(readiness.contains("SOURCE_APP_ACCESS")) // Never a mandatory gate.
    }

    @Test fun `unknown vendor state stays unknown and unavailable settings fall back safely`() {
        val surface = source("SourceAppAccessSurface.kt")
        assertTrue(surface.contains("if (permission == \"DRAW_OVERLAYS\") overlayState() else null"))
        assertTrue(surface.contains("runCatching { startActivity(candidate) }"))
        val settings = source("permission/SourceAppAccessSettings.kt")
        assertTrue(settings.contains("oplus.intent.action.settings.APP_SPECIAL_ACCESS_SETTINGS"))
        assertTrue(settings.contains("oplus.intent.action.settings.SPECIAL_ACCESS_SETTINGS"))
        assertFalse(settings.contains("OplusBackgroundPopUpPageActivity"))
        assertTrue(file("AndroidManifest.xml").readText().contains("oplus.permission.settings.LAUNCH_FOR_EXPORT"))
        assertTrue(settings.contains("Settings.ACTION_APPLICATION_DETAILS_SETTINGS"))
        assertTrue(settings.contains("Settings.ACTION_SETTINGS"))
        assertFalse(surface.contains("getDeclaredMethod"))
        assertFalse(surface.contains("setMode("))
    }

    @Test fun `returns survive recreation without auto advancing and diagnostics omit app inventory`() {
        val surface = source("SourceAppAccessSurface.kt")
        assertTrue(surface.contains("outState.putString(\"pendingSourceId\", pendingSourceId)"))
        assertTrue(surface.contains("savedInstanceState?.getString(\"pendingSourceId\")"))
        assertTrue(surface.contains("\"installedAppListIncluded\" to false"))
        assertTrue(surface.contains("\"glucoseValueIncluded\" to false"))
        assertTrue(surface.contains("now - lastRequestElapsed in 0..800L"))
    }

    @Test fun `installed apps have their existing logos and precede compact permission settings`() {
        val surface = source("SourceAppAccessSurface.kt")
        val render = surface.substringAfter("private fun render()").substringBefore("private fun openSource(")
        assertTrue(render.indexOf("sourceRow(installed)") < render.indexOf("sectionTitle(\"后台打开权限\")"))
        assertEquals(2, Regex("addView\\(settingRow\\(").findAll(render).count())
        val row = surface.substringAfter("private fun sourceRow(").substringBefore("private fun settingRow(")
        assertTrue(row.contains("SourceLogoResources.forSource(source.id)"))
        assertTrue(row.contains("R.drawable.bg_source_icon_unselected"))
        assertTrue(row.contains("clipToOutline = true"))
        assertTrue(row.contains("label(source.name, 15f, true)"))
        assertTrue(row.contains("isEnabled = installed.installation.enabled"))
        assertFalse(surface.contains("SystemPermissionActivity::class.java")) // No circular, duplicated settings card.
        assertFalse(render.contains("授权结果以系统为准"))
        assertFalse(render.contains("重新检查已安装的动态"))
    }

    @Test fun `successful direct settings route does not add a redundant instructional toast`() {
        val surface = source("SourceAppAccessSurface.kt")
        assertTrue(surface.contains("permission == \"BACKGROUND_POPUP\" && openedIndex > 0"))
        assertTrue(surface.contains("if (openedIndex < 0) Toast.makeText"))
    }

    private fun source(path: String) = file("java/com/sam/closedloop/$path").readText()
    private fun file(path: String) = sequenceOf(File("src/main/$path"), File("app/src/main/$path"))
        .first(File::isFile)
}
