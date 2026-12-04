package com.sam.closedloop.notification

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantAlertLifecycleContractTest {
    @Test
    fun `legacy watchdog cleanup cannot clear current health alerts`() {
        val source = sequenceOf(
            File("app/src/main/java/com/sam/closedloop/PrimarySurface.kt"),
            File("src/main/java/com/sam/closedloop/PrimarySurface.kt")
        ).first(File::isFile).readText()
        val cleanup = source
            .substringAfter("private fun removeLegacyWatchdogNotification()")
            .substringBefore("override fun onDestroy()")

        assertTrue(cleanup.contains("manager.cancel(20_241)"))
        assertTrue(cleanup.contains("deleteNotificationChannel(\"glucose_listener_watchdog\")"))
        assertFalse(cleanup.contains("clearListenerProblem"))
        assertFalse(cleanup.contains("clearNoDataProblem"))
    }
}
