package com.sam.closedloop

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionFeatureOrderContractTest {
    private val source = File("src/main/java/com/sam/closedloop/PermissionSurface.kt").readText()

    @Test
    fun `essential checks precede optional features and duplicate checks are removed`() {
        val items = source.substringAfter("private fun permissionItems(")
            .substringBefore("private fun corePermissionEntry(")
        val reading = items.indexOf("section = PermissionSection.READING")
        val background = items.indexOf("section = PermissionSection.BACKGROUND")
        val alerts = items.indexOf("section = PermissionSection.ALERTS")
        val optional = items.indexOf("section = PermissionSection.OPTIONAL")

        assertTrue(reading >= 0)
        assertTrue(background > reading)
        assertTrue(alerts > background)
        assertTrue(optional > alerts)
        assertEquals(1, Regex("section = PermissionSection.READING").findAll(items).count())
        assertFalse(items.contains("\"通知使用权\""))
        assertFalse(items.contains("\"血糖数据状态\""))
        assertFalse(items.contains("\"AAPS 广播\""))
        assertFalse(items.contains("\"后台运行\""))
        assertFalse(items.contains("\"省电模式\""))
        assertTrue(items.contains("health.statusDescription"))
        assertTrue(items.contains("PermissionReadingPolicy.state(health)"))
    }

    @Test
    fun `optional permissions open a detail page and remain excluded from results`() {
        val overlay = source.indexOf("\"悬浮球权限\"")
        val calendar = source.indexOf("\"写入日历权限\"")
        assertTrue(overlay >= 0)
        assertTrue(calendar > overlay)
        assertTrue(source.contains("Settings.canDrawOverlays(this)"))
        assertTrue(source.contains("GlucoseCalendarWriter.hasPermissions(this)"))
        assertTrue(source.contains("content.addView(optionalPermissionsEntry())"))
        val entry = source.substringAfter("private fun optionalPermissionsEntry()")
            .substringBefore("private fun openPermissionDetails(")
        assertTrue(entry.contains("navigationCard("))
        assertTrue(entry.contains("openPermissionDetails(PermissionSection.OPTIONAL)"))
        assertFalse(source.contains("optionalExpanded"))
        val refresh = source.substringAfter("private fun refresh(")
            .substringBefore("private fun sourceAppAccessEntry()")
        assertTrue(refresh.contains("items.count { it.section.required && it.state != true }"))
        assertTrue(source.contains("OPTIONAL(\"其他功能权限\", R.drawable.ic_settings, false)"))
        assertFalse(refresh.contains("全部正常"))
    }

    @Test
    fun `manual background setup belongs only to background details and is not a claimed pass`() {
        val manual = source.substringAfter("if (section == PermissionSection.BACKGROUND)")
            .substringBefore("private fun navigationCard(")
        assertTrue(manual.contains("\"自启动与省电\""))
        assertTrue(manual.contains("status = \"手动确认\""))
        assertTrue(manual.contains("navigationCard("))
        assertTrue(manual.contains(") { openAppDetails() }"))
        assertFalse(source.contains("showExplanation("))
        assertFalse(source.contains("dialog_permission_explanation"))
        val items = source.substringAfter("private fun permissionItems(").substringBefore("private fun corePermissionEntry(")
        assertFalse(items.contains("PermissionSection.GUIDANCE"))
        assertFalse(items.contains("自启动与省电"))
        val root = source.substringAfter("private fun refresh(").substringBefore("private fun sourceAppAccessEntry()")
        assertFalse(root.contains("自启动与省电"))
    }

    @Test
    fun `five root entries share one navigation style and expose all checks in details`() {
        val refresh = source.substringAfter("private fun refresh(").substringBefore("private fun sourceAppAccessEntry()")
        assertTrue(refresh.contains("listOf(PermissionSection.READING, PermissionSection.BACKGROUND, PermissionSection.ALERTS)"))
        assertTrue(refresh.contains("content.addView(corePermissionEntry(section, items.filter { it.section == section }))"))
        assertTrue(refresh.contains("content.addView(sourceAppAccessEntry())"))
        assertTrue(refresh.contains("content.addView(optionalPermissionsEntry())"))
        val core = source.substringAfter("private fun corePermissionEntry(")
            .substringBefore("private fun renderPermissionDetails(")
        assertTrue(core.contains("PermissionSummaryPolicy.isReady(items.map { it.state })"))
        assertTrue(core.contains("items.count { it.state != true }"))
        assertTrue(core.contains("return navigationCard("))
        assertTrue(core.contains("openPermissionDetails(section)"))
        val sourceEntry = source.substringAfter("private fun sourceAppAccessEntry()")
            .substringBefore("private fun optionalPermissionsEntry()")
        assertTrue(sourceEntry.contains("navigationCard("))
        assertFalse(sourceEntry.contains("green_wash"))
        val details = source.substringAfter("private fun renderPermissionDetails(")
            .substringBefore("private fun navigationCard(")
        assertTrue(refresh.contains("renderPermissionDetails(section, items.filter { it.section == section })"))
        assertTrue(details.contains("items.forEach { item ->"))
        assertFalse(details.contains("items.filter { it.state != true }"))
        assertTrue(details.contains(") { item.onAction() }"))
        val card = source.substringAfter("private fun navigationCard(")
            .substringBefore("private fun sectionIcon(")
        assertTrue(card.contains("MaterialCardView(this)"))
        assertTrue(card.contains("radius = dp(18).toFloat()"))
        assertTrue(card.contains("R.color.surface"))
        assertTrue(card.contains("minimumHeight = dp(72)"))
        assertTrue(card.contains("bottomMargin = dp(12)"))
        assertTrue(card.contains("label(title, 16f, true)"))
        assertTrue(card.contains("addView(chevron())"))
        assertFalse(source.contains("statusPill("))
    }
}
