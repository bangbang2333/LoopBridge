package com.sam.closedloop.notification

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CriticalLowAlarmContractTest {
    @Test
    fun `fresh installs enable ordinary alarms and severe low remains non configurable`() {
        val store = source("com/sam/closedloop/data/GlucoseAlertStore.kt")
        val manager = source("com/sam/closedloop/notification/GlucoseAlertManager.kt")

        assertTrue(store.contains("val enabled: Boolean = true"))
        assertTrue(store.contains("json.optBoolean(\"enabled\", true)"))
        val criticalCall = "handleCriticalLowReading("
        assertTrue(manager.contains(criticalCall))
        assertTrue(manager.indexOf(criticalCall) <
            manager.indexOf("if (!config.enabled)"))
        assertTrue(manager.contains("expectedSourcePackage"))
        assertTrue(manager.contains("before_critical_low_state_and_output"))
        assertFalse(store.contains("criticalLowEnabled"))
    }

    @Test
    fun `severe low uses explicit acknowledgement and urgent system surfaces`() {
        val manifest = projectFile("app/src/main/AndroidManifest.xml").readText()
        val alertCore = source("com/sam/closedloop/notification/AlertEventCore.kt")
        val activity = source("com/sam/closedloop/CriticalLowAlarmActivity.kt")
        val layout = projectFile("app/src/main/res/layout/activity_critical_low_alarm.xml").readText()

        assertTrue(manifest.contains("android.permission.USE_FULL_SCREEN_INTENT"))
        assertTrue(manifest.contains("android.permission.ACCESS_NOTIFICATION_POLICY"))
        assertTrue(manifest.contains("android.permission.VIBRATE"))
        assertTrue(manifest.contains(".CriticalLowAlarmActivity"))
        assertTrue(manifest.contains("android:showWhenLocked=\"true\""))
        assertTrue(alertCore.contains("ACTION_CRITICAL_LOW_ACKNOWLEDGED"))
        assertTrue(activity.contains("requestCriticalAcknowledgement"))
        assertTrue(layout.contains("我知道了，停止报警"))
        assertTrue(layout.contains("确认仅表示你已收到提醒，不代表低血糖已经恢复"))
    }

    @Test
    fun `opening app alone never acknowledges severe low`() {
        val surface = source("com/sam/closedloop/PrimarySurface.kt")

        assertTrue(surface.contains("showCriticalLowAlarmIfActive()"))
        assertFalse(surface.contains("acknowledgeCriticalLowAlarm(this)"))
    }

    @Test
    fun `profile summary hides severe low details while alert dialog keeps one disclosure`() {
        val surface = source("com/sam/closedloop/PrimarySurface.kt")
        val dialog = projectFile("app/src/main/res/layout/dialog_glucose_alert.xml").readText()

        assertTrue(dialog.contains("当血糖低于 3.0 时将强制报警，直到手动确认！"))
        assertTrue(surface.contains("\"普通报警关闭\""))
        assertTrue(surface.contains("\"普通报警无声\""))
        assertFalse(surface.contains("普通报警关闭，严重低血糖报警开启"))
        assertFalse(surface.contains("普通报警无声，严重低血糖仍会响铃"))
        assertFalse(dialog.contains("普通报警保持无声；严重低血糖安全报警仍会响铃"))
    }

    private fun source(path: String): String = projectFile("app/src/main/java/$path").readText()

    private fun projectFile(path: String): File {
        val direct = File(path)
        if (direct.exists()) return direct
        return File("../$path")
    }
}
