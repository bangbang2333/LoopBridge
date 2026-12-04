package com.sam.closedloop.notification

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthTaskListenerRecoveryPolicyTest {
    @Test
    fun `connected listener between ui and recovery thresholds is only rechecked`() {
        assertTrue(
            BridgeHealthEvaluatorThresholdContract.uiThresholdMillis() <
                ListenerRecoveryPolicy.FRESHNESS_THRESHOLD_MILLIS
        )
        assertEquals(
            HealthTaskListenerRecoveryPolicy.Decision.RECHECK_WITHOUT_RECOVERY,
            HealthTaskListenerRecoveryPolicy.decide(
                listenerConnected = true,
                heartbeatAgeMillis = 110_000L
            )
        )
    }

    @Test
    fun `disconnected or recovery-stale listener requests recovery`() {
        assertEquals(
            HealthTaskListenerRecoveryPolicy.Decision.REQUEST_RECOVERY,
            HealthTaskListenerRecoveryPolicy.decide(
                listenerConnected = false,
                heartbeatAgeMillis = 10_000L
            )
        )
        assertEquals(
            HealthTaskListenerRecoveryPolicy.Decision.REQUEST_RECOVERY,
            HealthTaskListenerRecoveryPolicy.decide(
                listenerConnected = true,
                heartbeatAgeMillis =
                    ListenerRecoveryPolicy.FRESHNESS_THRESHOLD_MILLIS + 1L
            )
        )
    }

    @Test
    fun `suppressed recovery diagnostics retain threshold and generation evidence`() {
        val coordinator = source("notification/ListenerRecoveryCoordinator.kt")
        val suppression = coordinator.substring(
            coordinator.indexOf("if (!force && health.isFresh"),
            coordinator.indexOf("val verifiedAgeMillis")
        )

        assertTrue(suppression.contains("heartbeatAgeMillis"))
        assertTrue(suppression.contains("freshnessThresholdMillis"))
        assertTrue(suppression.contains("listenerConnected"))
        assertTrue(suppression.contains("connectionGeneration"))
    }

    private fun source(relative: String): String = sequenceOf(
        File("app/src/main/java/com/sam/closedloop/$relative"),
        File("src/main/java/com/sam/closedloop/$relative")
    ).first(File::isFile).readText()
}

/** Avoids making production visibility broader solely for a threshold assertion. */
private object BridgeHealthEvaluatorThresholdContract {
    fun uiThresholdMillis(): Long {
        val source = sequenceOf(
            File("app/src/main/java/com/sam/closedloop/health/BridgeHealthEvaluator.kt"),
            File("src/main/java/com/sam/closedloop/health/BridgeHealthEvaluator.kt")
        ).first(File::isFile).readText()
        return Regex("LISTENER_FRESH_MILLIS = ([0-9_]+)L")
            .find(source)
            ?.groupValues
            ?.get(1)
            ?.replace("_", "")
            ?.toLong()
            ?: error("missing UI listener threshold")
    }
}
