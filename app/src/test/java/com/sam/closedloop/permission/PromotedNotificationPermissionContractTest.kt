package com.sam.closedloop.permission

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromotedNotificationPermissionContractTest {
    @Test
    fun `android 16 permission page detects promoted notification access`() {
        val state = source("com/sam/closedloop/permission/AppPermissionState.kt")
        val surface = source("com/sam/closedloop/PermissionSurface.kt")

        assertTrue(state.contains("fun promotedNotificationsAllowed(context: Context)"))
        assertTrue(state.contains(".canPostPromotedNotifications()"))
        assertTrue(surface.contains("if (Build.VERSION.SDK_INT >= 36)"))
        assertTrue(surface.contains("\"顶部实时状态\""))
        assertTrue(surface.contains("AppPermissionState.promotedNotificationsAllowed"))
        assertFalse(surface.contains("\"流体云"))
    }

    @Test
    fun `not ready card opens promoted settings with app notification fallback`() {
        val surface = source("com/sam/closedloop/PermissionSurface.kt")

        assertTrue(surface.contains("openPromotedNotificationSettings()"))
        assertTrue(surface.contains("Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS"))
        assertTrue(surface.contains("fallbackIntent = appNotificationSettingsIntent()"))
        assertTrue(surface.contains("Settings.ACTION_APP_NOTIFICATION_SETTINGS"))
        assertTrue(surface.contains("\"PROMOTED_NOTIFICATIONS\" ->"))
    }

    private fun source(path: String): String =
        projectFile("app/src/main/java/$path").readText()

    private fun projectFile(path: String): File {
        val direct = File(path)
        if (direct.exists()) return direct
        return File("../$path")
    }
}
