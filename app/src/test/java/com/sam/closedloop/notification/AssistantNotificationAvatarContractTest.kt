package com.sam.closedloop.notification

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantNotificationAvatarContractTest {
    @Test
    fun `persistent notification stays on the standard template and uses the saved avatar`() {
        val source = projectFile(
            "app/src/main/java/com/sam/closedloop/notification/AssistantPersistentStatusNotification.kt"
        ).readText()

        assertTrue(source.contains("UserPreferencesStore.profile(context).avatarPath"))
        assertTrue(source.contains("notificationAvatar(context)?.let(builder::setLargeIcon)"))
        assertTrue(source.contains("setContentTitle(title)"))
        assertTrue(source.contains("setContentText(presentation.content)"))
        assertFalse(source.contains("setCustomContentView"))
        assertFalse(source.contains("setColorized(true)"))
    }

    @Test
    fun `removed notification background is not exposed in display settings`() {
        val layout = projectFile("app/src/main/res/layout/activity_main.xml").readText()
        val surface = projectFile(
            "app/src/main/java/com/sam/closedloop/PrimarySurface.kt"
        ).readText()

        assertFalse(layout.contains("profileNotificationBackgroundSetting"))
        assertFalse(layout.contains("自定义通知栏背景图片"))
        assertFalse(surface.contains("NOTIFICATION_BACKGROUND"))
    }

    private fun projectFile(path: String): File {
        val direct = File(path)
        if (direct.isFile) return direct
        return File("../$path")
    }
}
