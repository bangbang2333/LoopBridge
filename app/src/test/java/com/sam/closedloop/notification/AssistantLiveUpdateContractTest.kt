package com.sam.closedloop.notification

import com.sam.closedloop.health.BridgeHealthEvaluator
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantLiveUpdateContractTest {
    @Test
    fun `short status text keeps a glucose value and supported trend compact`() {
        assertEquals("6.8↗", AssistantLiveUpdateText.shortCriticalText(6.8, "FortyFiveUp"))
        assertEquals("12.3→", AssistantLiveUpdateText.shortCriticalText(12.3, "→"))
        assertEquals("5.9", AssistantLiveUpdateText.shortCriticalText(5.9, "rising"))
        assertNull(AssistantLiveUpdateText.shortCriticalText(Double.NaN, "→"))
        assertNull(AssistantLiveUpdateText.shortCriticalText(0.0, "→"))
    }

    @Test
    fun `compact surface keeps fresh glucose during a listener recovery state`() {
        val notification = projectFile(
            "app/src/main/java/com/sam/closedloop/notification/AssistantPersistentStatusNotification.kt"
        ).readText()

        assertEquals(
            "6.2↗",
            assistantLiveUpdateShortCriticalText(
                glucoseState = BridgeHealthEvaluator.GlucoseState.FRESH,
                freshGlucoseText = "6.2↗",
                statusLabel = "血糖读取异常"
            )
        )
        assertTrue(notification.contains("assistantLiveUpdateShortCriticalText("))
    }

    @Test
    fun `compact surface uses status only when glucose is not fresh or invalid`() {
        assertEquals(
            "超过 7 分钟未读到新血糖",
            assistantLiveUpdateShortCriticalText(
                glucoseState = BridgeHealthEvaluator.GlucoseState.DELAYED,
                freshGlucoseText = "6.2↗",
                statusLabel = "超过 7 分钟未读到新血糖"
            )
        )
        assertEquals(
            "读取正常",
            assistantLiveUpdateShortCriticalText(
                glucoseState = BridgeHealthEvaluator.GlucoseState.FRESH,
                freshGlucoseText = null,
                statusLabel = "读取正常"
            )
        )
    }

    @Test
    fun `listener disconnect retains the ordinary notification refresh behavior`() {
        val pipeline = projectFile(
            "app/src/main/java/com/sam/closedloop/notification/NotificationPipelineService.kt"
        ).readText()
        val disconnectBlock = pipeline
            .substringAfter("override fun onListenerDisconnected()")
            .substringBefore("override fun onDestroy()")

        assertTrue(
            disconnectBlock.contains("AssistantPersistentStatusNotification.refresh(this)")
        )
    }

    @Test
    fun `android 16 notification requests promotion with the color logo experiment`() {
        val manifest = projectFile("app/src/main/AndroidManifest.xml").readText()
        val build = projectFile("app/build.gradle.kts").readText()
        val notification = projectFile(
            "app/src/main/java/com/sam/closedloop/notification/AssistantPersistentStatusNotification.kt"
        ).readText()
        assertTrue(manifest.contains("android.permission.POST_PROMOTED_NOTIFICATIONS"))
        assertTrue(build.contains("compileSdk = 36"))
        assertTrue(notification.contains("android.requestPromotedOngoing"))
        assertTrue(notification.contains("setShortCriticalText"))
        assertTrue(notification.contains("result.extras.putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true)"))
        assertTrue(notification.contains(".setOngoing(true)"))
        assertTrue(!notification.contains("setCustomContentView"))
        assertTrue(notification.contains("setSmallIcon(R.mipmap.ic_launcher)"))
        assertFalse(notification.contains("setSmallIcon(R.drawable.ic_closed_loop_notification)"))
    }

    private fun projectFile(path: String): File {
        val direct = File(path)
        if (direct.isFile) return direct
        return File("../$path")
    }
}
