package com.sam.closedloop.notification

import com.sam.closedloop.health.BridgeHealthEvaluator
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantCompactTransitionPolicyTest {
    @Test
    fun `recovery startup unresponsive snapshot keeps a recent stable glucose`() {
        val decision = assistantPersistentCompactTransitionDecision(
            currentShortCriticalText = "血糖读取异常",
            stableShortCriticalText = "5.8→",
            stableMeasurementAgeMillis = 5 * 60_000L,
            transitionAgeMillis = 0L,
            transitionEligible = true,
            problemAlreadyConfirmed = false
        )

        assertEquals("5.8→", decision.shortCriticalText)
        assertFalse(decision.problemConfirmed)
    }

    @Test
    fun `expired stable glucose never hides an unresponsive listener`() {
        val decision = assistantPersistentCompactTransitionDecision(
            currentShortCriticalText = "血糖读取异常",
            stableShortCriticalText = "5.8→",
            stableMeasurementAgeMillis = BridgeHealthEvaluator.GLUCOSE_ON_TIME_MILLIS + 1L,
            transitionAgeMillis = 0L,
            transitionEligible = true,
            problemAlreadyConfirmed = false
        )

        assertEquals("血糖读取异常", decision.shortCriticalText)
        assertTrue(decision.problemConfirmed)
    }

    @Test
    fun `health tick inside the source transition grace does not expose an intermediate error`() {
        val decision = assistantPersistentCompactTransitionDecision(
            currentShortCriticalText = "血糖读取异常",
            stableShortCriticalText = "5.8→",
            stableMeasurementAgeMillis = 5 * 60_000L,
            transitionAgeMillis = OMRON_COMPACT_CONFIRMATION_GRACE_MILLIS - 1L,
            transitionEligible = true,
            problemAlreadyConfirmed = false
        )

        assertEquals("5.8→", decision.shortCriticalText)
        assertFalse(decision.problemConfirmed)
    }

    @Test
    fun `health tick after the source transition grace confirms the error`() {
        val decision = assistantPersistentCompactTransitionDecision(
            currentShortCriticalText = "血糖读取异常",
            stableShortCriticalText = "5.8→",
            stableMeasurementAgeMillis = 5 * 60_000L,
            transitionAgeMillis = OMRON_COMPACT_CONFIRMATION_GRACE_MILLIS,
            transitionEligible = true,
            problemAlreadyConfirmed = false
        )

        assertEquals("血糖读取异常", decision.shortCriticalText)
        assertTrue(decision.problemConfirmed)
    }

    @Test
    fun `confirmed problem cannot be hidden by a later refresh`() {
        val decision = assistantPersistentCompactTransitionDecision(
            currentShortCriticalText = "血糖读取异常",
            stableShortCriticalText = "5.8→",
            stableMeasurementAgeMillis = 5 * 60_000L,
            transitionAgeMillis = 0L,
            transitionEligible = true,
            problemAlreadyConfirmed = true
        )

        assertEquals("血糖读取异常", decision.shortCriticalText)
        assertTrue(decision.problemConfirmed)
    }

    @Test
    fun `negative clock age fails closed to the current problem`() {
        val decision = assistantPersistentCompactTransitionDecision(
            currentShortCriticalText = "血糖读取异常",
            stableShortCriticalText = "5.8→",
            stableMeasurementAgeMillis = -1L,
            transitionAgeMillis = 0L,
            transitionEligible = true,
            problemAlreadyConfirmed = false
        )

        assertEquals("血糖读取异常", decision.shortCriticalText)
        assertTrue(decision.problemConfirmed)
    }

    @Test
    fun `source and permission problems are not reclassified as unresponsive transitions`() {
        val decision = assistantPersistentCompactTransitionDecision(
            currentShortCriticalText = "动态血糖仪连接中断",
            stableShortCriticalText = "5.8→",
            stableMeasurementAgeMillis = 5 * 60_000L,
            transitionAgeMillis = 0L,
            transitionEligible = false,
            problemAlreadyConfirmed = false
        )

        assertEquals("动态血糖仪连接中断", decision.shortCriticalText)
        assertTrue(decision.problemConfirmed)
    }

    @Test
    fun `compact transition no longer schedules a one second error publication`() {
        val source = projectFile(
            "app/src/main/java/com/sam/closedloop/notification/AssistantPersistentStatusNotification.kt"
        ).readText()

        assertFalse(source.contains("OMRON_COMPACT_TRANSITION_DEBOUNCE_MILLIS"))
        assertFalse(source.contains("omron_compact_transition_debounce_expired"))
        assertFalse(source.contains("pendingOmronCompactRefresh"))
        assertFalse(source.contains("assistantPersistentCompactTransitionTrigger"))
        assertTrue(source.contains("BridgeHealthEvaluator.ListenerState.UNRESPONSIVE"))
    }

    private fun projectFile(path: String): File {
        val direct = File(path)
        if (direct.isFile) return direct
        return File("../$path")
    }
}
