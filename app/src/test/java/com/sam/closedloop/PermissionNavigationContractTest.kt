package com.sam.closedloop

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionNavigationContractTest {
    private val source = File("src/main/java/com/sam/closedloop/PermissionSurface.kt").readText()

    @Test
    fun `entire row remains one accessible click target regardless of ready state`() {
        val card = source.substringAfter("private fun navigationCard(")
            .substringBefore("private fun sectionIcon(")
        assertTrue(card.contains("isClickable = true"))
        assertTrue(card.contains("isFocusable = true"))
        assertTrue(card.contains("isEnabled = true"))
        assertEquals(1, Regex("setOnClickListener").findAll(card).count())
        assertTrue(card.contains("setOnClickListener { onClick() }"))
        assertTrue(card.contains("View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS"))
        assertTrue(card.contains("contentDescription = listOfNotNull(title, status, description)"))
        assertFalse(source.contains("PermissionItemInteractionPolicy.isActionable"))
    }

    @Test
    fun `details use a standard activity instance and back finishes only that page`() {
        val navigation = source.substringAfter("private fun openPermissionDetails(")
            .substringBefore("private fun primaryButton(")
        assertTrue(navigation.contains("Intent(this, SystemPermissionActivity::class.java)"))
        assertTrue(navigation.contains(".putExtra(EXTRA_PERMISSION_SECTION, section.name)"))
        assertFalse(navigation.contains("FLAG_ACTIVITY"))
        val header = source.substringAfter("private fun buildPage()").substringBefore("private fun refresh(")
        assertTrue(header.contains("detailSection?.title ?: \"系统权限管理\""))
        assertTrue(header.contains("setOnClickListener { finish() }"))
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val activity = Regex("<activity\\b[^>]*android:name=\"\\.SystemPermissionActivity\"[^>]*>")
            .find(manifest)?.value.orEmpty()
        assertTrue(activity.contains("android:exported=\"false\""))
        assertFalse(activity.contains("launchMode"))
    }

    @Test
    fun `detail rendering exits before root controls and only shows chosen section`() {
        val refresh = source.substringAfter("private fun refresh(")
            .substringBefore("private fun sourceAppAccessEntry()")
        val root = refresh.indexOf("content.addView(primaryButton())")
        val details = refresh.substringBefore("content.addView(primaryButton())")
        assertTrue(root > 0)
        assertTrue(details.contains("detailSection?.let { section ->"))
        assertTrue(details.contains("items.filter { it.section == section }"))
        assertTrue(details.contains("return"))
        assertFalse(refresh.contains("optionalExpanded"))
        assertTrue(source.contains("if (detailSection == null && savedInstanceState == null &&"))
    }

    @Test
    fun `opening granted special permission still navigates and records a return check`() {
        val request = source.substringAfter("private fun beginSpecialPermissionRequest(")
            .substringBefore("private fun completePendingSpecialPermission(")
        assertFalse(request.substringBefore("pendingSpecialPermission = permission").contains("return"))
        assertTrue(request.contains("if (before) \"settings_view_started\" else \"request_started\""))
        assertTrue(request.contains("val settingsIntent = if (before) grantedIntent else intent"))
        assertTrue(request.contains("startActivity(settingsIntent)"))
        val resume = source.substringAfter("override fun onResume()").substringBefore("override fun onStart()")
        assertTrue(resume.contains("completePendingSpecialPermission()"))
        assertTrue(resume.contains("refresh()"))
    }

    @Test
    fun `granted battery and calendar entries open settings rather than silently returning`() {
        val battery = source.substringAfter("private fun openBatteryOptimizationSettings()").substringBefore("private fun openFullScreenIntentSettings()")
        assertTrue(battery.contains("Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)"))
        assertTrue(battery.contains("grantedIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,"))
        val calendar = source.substringAfter("private fun requestCalendarPermissions()").substringBefore("private fun beginSpecialPermissionRequest(")
        assertTrue(calendar.substringBefore("PermissionDiagnostics.record(").contains("openAppDetails()"))
        assertTrue(calendar.contains("calendarPermissionLauncher.launch("))
    }

    @Test
    fun `activity recreation restores check summary and pending permission return diagnostics`() {
        val create = source.substringAfter("override fun onCreate(").substringBefore("override fun onResume()")
        val save = source.substringAfter("override fun onSaveInstanceState(").substringBefore("private fun buildPage()")
        assertTrue(create.contains("intent.getStringExtra(EXTRA_PERMISSION_SECTION)"))
        assertTrue(create.contains("savedInstanceState?.getBoolean(\"checkCompleted\")"))
        assertTrue(save.contains("putBoolean(\"checkCompleted\", checkCompleted)"))
        listOf("pendingSpecialPermission", "pendingSpecialBeforeState").forEach { key ->
            assertTrue(create.contains("savedInstanceState?.getString(\"$key\")"))
            assertTrue(save.contains("putString(\"$key\", $key)"))
        }
    }
}
