package com.sam.closedloop.notification

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseDataLossAlertContractTest {
    @Test
    fun `settings expose an independent default twenty minute data loss alert`() {
        val store = source("data/GlucoseAlertStore.kt")
        val surface = source("PrimarySurface.kt")
        val dialog = projectFile("app/src/main/res/layout/dialog_glucose_alert.xml").readText()

        assertTrue(store.contains("val dataLossAlertEnabled: Boolean = true"))
        assertTrue(store.contains("val dataLossAlertDelayMinutes: Int = 20"))
        assertTrue(store.contains("listOf(20, 25, 30)"))
        assertTrue(dialog.contains("@+id/alertDataLossEnabledSwitch"))
        assertTrue(dialog.contains("@+id/alertDataLossDelayValue"))
        assertTrue(dialog.contains("断联与数据异常报警"))
        assertTrue(dialog.contains("连续异常达到设定时间后响铃，恢复前按此间隔重复。"))
        assertFalse(dialog.contains("传感器首次初始化不报警"))
        assertFalse(dialog.contains("静音或震动模式下仍会响"))
        assertTrue(surface.contains("dataLossAlertPreviouslyEnabled = current.dataLossAlertEnabled"))
    }

    @Test
    fun `health refresh evaluates alert before notification permission can return`() {
        val persistent = source("notification/AssistantPersistentStatusNotification.kt")
        val body = persistent.substring(
            persistent.indexOf("private fun refreshInternal"),
            persistent.indexOf("private fun compactShortCriticalText")
        )

        assertTrue(body.contains("GlucoseDataLossAlertManager.evaluate"))
        assertTrue(
            body.indexOf("GlucoseDataLossAlertManager.evaluate") <
                body.indexOf("if (!AssistantNotificationManager.isEnabled")
        )
    }

    @Test
    fun `fresh reading clears only data loss sound before threshold alarms`() {
        val manager = source("notification/GlucoseAlertManager.kt")
        val player = source("notification/GlucoseAlarmPlayer.kt")
        val readingBody = manager.substring(
            manager.indexOf("internal fun handleReadingAt"),
            manager.indexOf("fun preview")
        )

        assertTrue(readingBody.contains("GlucoseDataLossAlertManager.onFreshReading"))
        assertTrue(
            readingBody.indexOf("GlucoseDataLossAlertManager.onFreshReading") <
                readingBody.indexOf("handleCriticalLowReading")
        )
        assertTrue(player.contains("fun stopAlarm(owner: AlarmOwner? = null)"))
        assertTrue(player.contains("alarmOwner == AlarmOwner.GLUCOSE_THRESHOLD"))
    }

    @Test
    fun `data loss output is forced and repeats by the same interval without another android alarm`() {
        val manager = source("notification/GlucoseDataLossAlertManager.kt")
        val policy = source("notification/GlucoseDataLossAlertPolicy.kt")

        assertTrue(manager.contains("forceSound = true"))
        assertTrue(manager.contains("owner = GlucoseAlarmPlayer.AlarmOwner.DATA_LOSS"))
        assertTrue(policy.contains("previousForSource.alertedAt.takeIf { it > 0L }"))
        assertTrue(manager.contains("firstTriggerAndRepeatUseSameInterval"))
        assertTrue(manager.contains("repeatUntilFreshReading"))
        assertFalse(manager.contains("AlarmManager"))
        assertFalse(manager.contains("PendingIntent"))
    }

    @Test
    fun `configuration and source changes reset only their data loss incident`() {
        val alertCore = source("notification/AlertEventCore.kt")
        val sourceCore = source("notification/SourceEventCore.kt")

        assertTrue(alertCore.contains("GlucoseDataLossAlertManager.onConfigChanged"))
        assertTrue(sourceCore.contains("GlucoseDataLossAlertManager.resetForSourceChange"))
    }

    private fun source(path: String): String = projectFile("app/src/main/java/com/sam/closedloop/$path")
        .readText()

    private fun projectFile(path: String): File {
        val direct = File(path)
        if (direct.exists()) return direct
        return File("../$path")
    }
}
