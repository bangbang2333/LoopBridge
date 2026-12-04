package com.sam.closedloop.notification

import com.sam.closedloop.health.BridgeHealthEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantNoDataNotificationTextTest {
    @Test
    fun `only a fresh parsed glucose clears an active no data alert`() {
        assertTrue(shouldClearNoDataAlert(BridgeHealthEvaluator.GlucoseState.FRESH))
        assertFalse(shouldClearNoDataAlert(BridgeHealthEvaluator.GlucoseState.DELAYED))
        assertFalse(shouldClearNoDataAlert(BridgeHealthEvaluator.GlucoseState.INTERRUPTED))
        assertFalse(shouldClearNoDataAlert(BridgeHealthEvaluator.GlucoseState.SOURCE_UNAVAILABLE))
    }

    @Test
    fun `explicit source disconnection remains attributed to source`() {
        val text = assistantNoDataNotificationText(
            sourceNotificationRecentlyConfirmed = true,
            sourceDisconnected = true
        )

        assertEquals("动态血糖仪数据中断", text.title)
        assertEquals(AssistantNoDataAlertVariant.SOURCE_DISCONNECTED, text.variant)
        assertTrue(text.message.contains("已与传感器断开"))
    }

    @Test
    fun `visible source alert owns the unread fresh data gap without reopening source`() {
        val text = assistantNoDataNotificationText(
            sourceNotificationRecentlyConfirmed = true,
            sourceDisconnected = false
        )

        assertEquals("闭环助手未读到新血糖", text.title)
        assertEquals(AssistantNoDataAlertVariant.SOURCE_VISIBLE_ASSISTANT_STALE, text.variant)
        assertTrue(text.message.contains("闭环助手已看到动态血糖仪通知"))
        assertTrue(text.message.contains("没有解析到新的有效血糖"))
        assertTrue(text.message.contains("请以血糖仪软件显示为准"))
        assertTrue(!text.message.contains("请打开动态血糖仪软件"))
    }

    @Test
    fun `explicit unavailable source status remains attributed to source`() {
        val text = assistantNoDataNotificationText(
            sourceNotificationRecentlyConfirmed = true,
            sourceDisconnected = false,
            sourceUnavailable = true
        )

        assertEquals("动态血糖仪未提供血糖", text.title)
        assertEquals(AssistantNoDataAlertVariant.SOURCE_UNAVAILABLE, text.variant)
        assertTrue(text.message.contains("通知中没有可用血糖数据"))
    }

    @Test
    fun `missing source notification alert gives the source recovery action`() {
        val text = assistantNoDataNotificationText(
            sourceNotificationRecentlyConfirmed = false,
            sourceDisconnected = false,
            sourceNotificationAbsenceRecentlyConfirmed = true
        )

        assertEquals("未找到血糖通知", text.title)
        assertEquals(AssistantNoDataAlertVariant.SOURCE_NOTIFICATION_MISSING, text.variant)
        assertTrue(text.message.contains("未发现所选动态血糖仪的数据通知"))
        assertTrue(text.message.contains("打开动态血糖仪软件"))
    }

    @Test
    fun `stale scan does not claim that source notification is missing`() {
        val text = assistantNoDataNotificationText(
            sourceNotificationRecentlyConfirmed = false,
            sourceDisconnected = false,
            sourceNotificationAbsenceRecentlyConfirmed = false
        )

        assertEquals("闭环助手未读到新血糖", text.title)
        assertEquals(AssistantNoDataAlertVariant.SOURCE_PRESENCE_UNKNOWN, text.variant)
        assertTrue(text.message.contains("尚未获得一次新的通知扫描结果"))
        assertFalse(text.message.contains("未发现所选动态血糖仪"))
    }

    @Test
    fun `active alert is resubmitted only when diagnostic evidence changes`() {
        assertFalse(
            shouldSubmitNoDataAlert(
                active = true,
                previousVariant = AssistantNoDataAlertVariant.SOURCE_NOTIFICATION_MISSING.name,
                nextVariant = AssistantNoDataAlertVariant.SOURCE_NOTIFICATION_MISSING
            )
        )
        assertTrue(
            shouldSubmitNoDataAlert(
                active = true,
                previousVariant = AssistantNoDataAlertVariant.SOURCE_NOTIFICATION_MISSING.name,
                nextVariant = AssistantNoDataAlertVariant.SOURCE_VISIBLE_ASSISTANT_STALE
            )
        )
        assertTrue(
            shouldSubmitNoDataAlert(
                active = false,
                previousVariant = null,
                nextVariant = AssistantNoDataAlertVariant.SOURCE_NOTIFICATION_MISSING
            )
        )
    }
}
