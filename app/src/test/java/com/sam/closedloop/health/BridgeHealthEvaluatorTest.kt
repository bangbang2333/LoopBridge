package com.sam.closedloop.health

import com.sam.closedloop.data.GlucoseSourceStore
import com.sam.closedloop.data.SiliconConnectionStore
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test
import com.sam.closedloop.notification.ParsedGlucoseValidator

class BridgeHealthEvaluatorTest {
    @Test
    fun firstReadingUsesConfirmedSelectionAgeWithoutInventingAMeasurement() {
        val clear = SiliconConnectionStore.NotificationState.CLEAR
        val warming = SiliconConnectionStore.NotificationState.WAITING
        fun state(age: Long?, source: SiliconConnectionStore.NotificationState = clear) =
            BridgeHealthEvaluator.evaluateGlucoseState(null, source, age)
        assertEquals(BridgeHealthEvaluator.GlucoseState.WAITING, state(null))
        assertEquals(BridgeHealthEvaluator.GlucoseState.WAITING, state(-1))
        assertEquals(BridgeHealthEvaluator.GlucoseState.WAITING, state(420_000))
        assertEquals(BridgeHealthEvaluator.GlucoseState.DELAYED, state(420_001))
        assertEquals(BridgeHealthEvaluator.GlucoseState.DELAYED, state(600_000))
        assertEquals(BridgeHealthEvaluator.GlucoseState.INTERRUPTED, state(600_001))
        assertEquals(BridgeHealthEvaluator.GlucoseState.SOURCE_WAITING, state(600_001, warming))
        assertEquals(BridgeHealthEvaluator.GlucoseState.FRESH,
            BridgeHealthEvaluator.evaluateGlucoseState(100, clear, 600_001))
    }

    @Test
    fun unselectedSourceShowsSetupInsteadOfListenerOrDataFailure() {
        BridgeHealthEvaluator.ListenerState.entries.forEach { listener ->
            val health = snapshot(
                glucoseState = BridgeHealthEvaluator.GlucoseState.WAITING,
                sourceState = SiliconConnectionStore.NotificationState.CLEAR,
                sourceNotificationCount = 0
            ).copy(sourceSelected = false, listenerState = listener)
            assertEquals("请选择动态来源", health.statusLabel)
            assertEquals("选择正在使用的动态血糖仪后，开始读取血糖。", health.statusDescription)
            assertFalse(health.healthy)
            assertFalse(health.sourceHealthy)
            assertFalse(health.assistantAwaitingFreshReading)
            assertFalse(BridgePromptPolicy.shouldShowModal(health))
            assertEquals(BridgeRecoveryUiPolicy.Action.NONE, BridgeRecoveryUiPolicy.action(health))
            assertEquals("未选择来源", BridgeRecoveryUiPolicy.statusSummary(health))
            assertEquals(false, health.diagnosticValues()["sourceSelected"])
            assertEquals("请在闭环助手中选择动态来源",
                com.sam.closedloop.notification.assistantPersistentCompactStatusHint(health))
        }
    }

    @Test
    fun disconnectedListenerIsStartingDuringProcessStartupGrace() {
        val state = BridgeHealthEvaluator.evaluateListenerState(
            listenerAccessEnabled = true,
            listenerConnected = false,
            listenerHeartbeatAgeMillis = null,
            listenerInitializationGraceMillis = 15_000L
        )

        assertEquals(BridgeHealthEvaluator.ListenerState.STARTING, state)
    }

    @Test
    fun disconnectedListenerIsUnresponsiveAfterStartupGrace() {
        val state = BridgeHealthEvaluator.evaluateListenerState(
            listenerAccessEnabled = true,
            listenerConnected = false,
            listenerHeartbeatAgeMillis = null,
            listenerInitializationGraceMillis = 0L
        )

        assertEquals(BridgeHealthEvaluator.ListenerState.UNRESPONSIVE, state)
    }

    @Test
    fun freshValidatedGlucoseKeepsUserStatusNormalDuringTransientSourceWarning() {
        val state = BridgeHealthEvaluator.evaluateGlucoseState(
            glucoseAgeMillis = 2 * 60_000L,
            sourceState = SiliconConnectionStore.NotificationState.DISCONNECTED
        )

        assertEquals(BridgeHealthEvaluator.GlucoseState.FRESH, state)
    }

    @Test
    fun sourceWarningSurfacesWhenNoFreshGlucoseArrives() {
        val state = BridgeHealthEvaluator.evaluateGlucoseState(
            glucoseAgeMillis = BridgeHealthEvaluator.GLUCOSE_ON_TIME_MILLIS + 1L,
            sourceState = SiliconConnectionStore.NotificationState.DISCONNECTED
        )

        assertEquals(BridgeHealthEvaluator.GlucoseState.SOURCE_DISCONNECTED, state)
    }

    @Test
    fun glucoseAgeIsCalculatedFromTheMeasurementTimestamp() {
        val now = 20 * 60_000L

        assertEquals(
            8 * 60_000L,
            BridgeHealthEvaluator.glucoseMeasurementAgeMillis(
                nowMillis = now,
                measuredAtMillis = 12 * 60_000L
            )
        )
    }

    @Test
    fun futureMeasurementTimestampIsNotTreatedAsFreshAfterWallClockRollback() {
        val age = BridgeHealthEvaluator.glucoseMeasurementAgeMillis(
            nowMillis = 10 * 60_000L,
            measuredAtMillis = 12 * 60_000L
        )

        assertEquals(-2 * 60_000L, age)
        assertEquals(
            BridgeHealthEvaluator.GlucoseState.DELAYED,
            BridgeHealthEvaluator.evaluateGlucoseState(
                glucoseAgeMillis = age,
                sourceState = SiliconConnectionStore.NotificationState.CLEAR
            )
        )
    }

    @Test
    fun omronNextMinuteReadingIsFreshWhenItArrivesTwoSecondsEarly() {
        val rawAge = BridgeHealthEvaluator.glucoseMeasurementAgeMillis(
            nowMillis = 12 * 60 * 60_000L + 35 * 60_000L + 58_000L,
            measuredAtMillis = 12 * 60 * 60_000L + 36 * 60_000L
        )
        val healthAge = BridgeHealthEvaluator.glucoseAgeForSourceHealth(
            sourcePackage = GlucoseSourceStore.OMRON_DYNAMIC_PACKAGE,
            glucoseAgeMillis = rawAge
        )

        assertEquals(-2_000L, rawAge)
        assertEquals(0L, healthAge)
        assertEquals(
            BridgeHealthEvaluator.GlucoseState.FRESH,
            BridgeHealthEvaluator.evaluateGlucoseState(
                glucoseAgeMillis = healthAge,
                sourceState = SiliconConnectionStore.NotificationState.CLEAR
            )
        )
    }

    @Test
    fun omronFutureTimestampBeyondBoundaryToleranceRemainsDelayed() {
        val healthAge = BridgeHealthEvaluator.glucoseAgeForSourceHealth(
            sourcePackage = GlucoseSourceStore.OMRON_DYNAMIC_PACKAGE,
            glucoseAgeMillis = -BridgeHealthEvaluator.OMRON_FUTURE_MINUTE_TOLERANCE_MILLIS - 1L
        )

        assertEquals(
            -BridgeHealthEvaluator.OMRON_FUTURE_MINUTE_TOLERANCE_MILLIS - 1L,
            healthAge
        )
        assertEquals(
            BridgeHealthEvaluator.GlucoseState.DELAYED,
            BridgeHealthEvaluator.evaluateGlucoseState(
                glucoseAgeMillis = healthAge,
                sourceState = SiliconConnectionStore.NotificationState.CLEAR
            )
        )
    }

    @Test
    fun unrelatedSourceFutureTimestampKeepsExistingBehavior() {
        val healthAge = BridgeHealthEvaluator.glucoseAgeForSourceHealth(
            sourcePackage = GlucoseSourceStore.MICROTECH_PACKAGE,
            glucoseAgeMillis = -2_000L
        )

        assertEquals(-2_000L, healthAge)
        assertEquals(
            BridgeHealthEvaluator.GlucoseState.DELAYED,
            BridgeHealthEvaluator.evaluateGlucoseState(
                glucoseAgeMillis = healthAge,
                sourceState = SiliconConnectionStore.NotificationState.CLEAR
            )
        )
    }

    @Test
    fun acceptedSiliconFutureReadingsShowNormalThroughAcceptanceBoundary() {
        listOf(GlucoseSourceStore.SILICON_Q_PACKAGE, GlucoseSourceStore.SILICON_DYNAMIC_PACKAGE).forEach { source ->
            listOf(62_000L, ParsedGlucoseValidator.MAX_FUTURE_SKEW_MILLIS).forEach { lead ->
                assertTrue(ParsedGlucoseValidator.validate(5.5, 1_000_000L + lead, 1_000_000L).accepted)
                val state = BridgeHealthEvaluator.evaluateGlucoseState(
                    BridgeHealthEvaluator.glucoseAgeForSourceHealth(source, -lead),
                    SiliconConnectionStore.NotificationState.CLEAR
                )
                assertEquals(BridgeHealthEvaluator.GlucoseState.FRESH, state)
                assertEquals("读取正常", snapshot(glucoseState = state, sourceState = SiliconConnectionStore.NotificationState.CLEAR, sourceNotificationCount = 1).statusLabel)
            }
            val excessiveLead = ParsedGlucoseValidator.MAX_FUTURE_SKEW_MILLIS + 1L
            assertFalse(ParsedGlucoseValidator.validate(5.5, 1_000_000L + excessiveLead, 1_000_000L).accepted)
            assertEquals(-excessiveLead, BridgeHealthEvaluator.glucoseAgeForSourceHealth(source, -excessiveLead))
            assertEquals(420_001L, BridgeHealthEvaluator.glucoseAgeForSourceHealth(source, 420_001L))
        }
    }

    @Test
    fun futureListenerHeartbeatIsNotTreatedAsHealthyAfterWallClockRollback() {
        val state = BridgeHealthEvaluator.evaluateListenerState(
            listenerAccessEnabled = true,
            listenerConnected = true,
            listenerHeartbeatAgeMillis = -1L,
            listenerInitializationGraceMillis = 0L
        )

        assertEquals(BridgeHealthEvaluator.ListenerState.UNRESPONSIVE, state)
    }

    @Test
    fun measurementAgeCrossesTheSevenAndTenMinuteHealthBoundaries() {
        val clear = SiliconConnectionStore.NotificationState.CLEAR

        assertEquals(
            BridgeHealthEvaluator.GlucoseState.FRESH,
            BridgeHealthEvaluator.evaluateGlucoseState(
                BridgeHealthEvaluator.GLUCOSE_ON_TIME_MILLIS,
                clear
            )
        )
        assertEquals(
            BridgeHealthEvaluator.GlucoseState.DELAYED,
            BridgeHealthEvaluator.evaluateGlucoseState(
                BridgeHealthEvaluator.GLUCOSE_ON_TIME_MILLIS + 1L,
                clear
            )
        )
        assertEquals(
            BridgeHealthEvaluator.GlucoseState.DELAYED,
            BridgeHealthEvaluator.evaluateGlucoseState(
                BridgeHealthEvaluator.GLUCOSE_INTERRUPTED_MILLIS,
                clear
            )
        )
        assertEquals(
            BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            BridgeHealthEvaluator.evaluateGlucoseState(
                BridgeHealthEvaluator.GLUCOSE_INTERRUPTED_MILLIS + 1L,
                clear
            )
        )
    }

    @Test
    fun visibleClearSourceRemainsHealthyWhileWaitingForFreshCallback() {
        val health = snapshot(
            glucoseState = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            sourceState = SiliconConnectionStore.NotificationState.CLEAR,
            sourceNotificationCount = 1,
            sourceNotificationScanAgeMillis = 100L
        )

        assertTrue(health.sourceHealthy)
        assertFalse(health.healthy)
    }

    @Test
    fun historicalSourceCountDoesNotClaimCurrentSourceHealth() {
        val health = snapshot(
            glucoseState = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            sourceState = SiliconConnectionStore.NotificationState.CLEAR,
            sourceNotificationCount = 1,
            sourceNotificationScanAgeMillis = 5 * 60_000L
        )

        assertFalse(health.sourceNotificationRecentlyConfirmed)
        assertFalse(health.sourceHealthy)
    }

    @Test
    fun freshParsedMeasurementIsStrongEnoughToConfirmSourceHealth() {
        val health = snapshot(
            glucoseState = BridgeHealthEvaluator.GlucoseState.FRESH,
            sourceState = SiliconConnectionStore.NotificationState.CLEAR,
            sourceNotificationCount = 0
        )

        assertTrue(health.glucoseHealthy)
        assertTrue(health.sourceHealthy)
    }

    @Test
    fun sourceIsAbnormalOnlyWhenEvidencePointsToTheSourcePath() {
        assertFalse(
            snapshot(
                glucoseState = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
                sourceState = SiliconConnectionStore.NotificationState.CLEAR,
                sourceNotificationCount = 0
            ).sourceHealthy
        )
        assertFalse(
            snapshot(
                glucoseState = BridgeHealthEvaluator.GlucoseState.SOURCE_DISCONNECTED,
                sourceState = SiliconConnectionStore.NotificationState.DISCONNECTED,
                sourceNotificationCount = 1
            ).sourceHealthy
        )
    }

    @Test
    fun sourceDisconnectionNamesTheMissingCgmDataDirectly() {
        val health = snapshot(
            glucoseState = BridgeHealthEvaluator.GlucoseState.SOURCE_DISCONNECTED,
            sourceState = SiliconConnectionStore.NotificationState.DISCONNECTED,
            sourceNotificationCount = 1
        )

        assertEquals("动态血糖仪连接中断", health.statusLabel)
        assertTrue(health.statusDescription.contains("已与传感器断开"))
        assertTrue(health.statusDescription.contains("打开动态血糖仪软件"))
    }

    @Test
    fun interruptedReadingWithoutCurrentSourceEvidenceStaysAttributionNeutral() {
        val health = snapshot(
            glucoseState = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            sourceState = SiliconConnectionStore.NotificationState.CLEAR,
            sourceNotificationCount = 0
        )

        assertEquals("超过 10 分钟未读到新血糖", health.statusLabel)
        assertTrue(health.statusDescription.contains("闭环助手已超过 10 分钟"))
        assertTrue(health.statusDescription.contains("请以动态血糖仪软件当前显示为准"))
        assertFalse(health.statusDescription.contains("动态血糖仪数据消失"))
    }

    @Test
    fun recentlyConfirmedSourceWithoutFreshReadingIsOwnedByAssistant() {
        val health = snapshot(
            glucoseState = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            sourceState = SiliconConnectionStore.NotificationState.CLEAR,
            sourceNotificationCount = 1,
            sourceNotificationScanAgeMillis = 100L
        )

        assertTrue(health.sourceNotificationRecentlyConfirmed)
        assertTrue(health.assistantAwaitingFreshReading)
        assertEquals("正在读取新血糖", health.statusLabel)
        assertTrue(health.statusDescription.contains("闭环助手已看到"))
        assertTrue(health.statusDescription.contains("尚未解析到新的有效血糖"))
        assertFalse(health.statusDescription.contains("打开动态血糖仪软件"))
    }

    @Test
    fun seeingSourceNotificationDoesNotDeclareRecoveryWithoutFreshParsedMeasurement() {
        val health = snapshot(
            glucoseState = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            sourceState = SiliconConnectionStore.NotificationState.CLEAR,
            sourceNotificationCount = 1,
            sourceNotificationScanAgeMillis = 100L
        )

        assertFalse(health.glucoseHealthy)
        assertFalse(health.healthy)
        assertEquals(BridgeHealthEvaluator.OverallState.PROBLEM, health.overallState)
    }

    @Test
    fun explicitCurrentSourceProblemIsNotRelabeledAsAssistantReread() {
        val health = snapshot(
            glucoseState = BridgeHealthEvaluator.GlucoseState.SOURCE_DISCONNECTED,
            sourceState = SiliconConnectionStore.NotificationState.DISCONNECTED,
            sourceNotificationCount = 1,
            sourceNotificationScanAgeMillis = 100L
        )

        assertTrue(health.sourceNotificationRecentlyConfirmed)
        assertFalse(health.assistantAwaitingFreshReading)
        assertEquals("动态血糖仪连接中断", health.statusLabel)
        assertTrue(health.statusDescription.contains("已与传感器断开"))
    }

    @Test
    fun sourceAbsenceRequiresARecentScanInsteadOfHistoricalCountState() {
        val recentAbsence = snapshot(
            glucoseState = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            sourceState = SiliconConnectionStore.NotificationState.CLEAR,
            sourceNotificationCount = 0,
            sourceNotificationScanAgeMillis = 100L
        )
        val unknownPresence = snapshot(
            glucoseState = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            sourceState = SiliconConnectionStore.NotificationState.CLEAR,
            sourceNotificationCount = 0,
            sourceNotificationScanAgeMillis = null
        )

        assertTrue(recentAbsence.sourceNotificationAbsenceRecentlyConfirmed)
        assertFalse(unknownPresence.sourceNotificationAbsenceRecentlyConfirmed)
        assertFalse(unknownPresence.sourceNotificationScanRecent)
    }

    @Test
    fun futureSourceScanIsNotCurrentEvidenceAfterWallClockRollback() {
        val health = snapshot(
            glucoseState = BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            sourceState = SiliconConnectionStore.NotificationState.CLEAR,
            sourceNotificationCount = 1,
            sourceNotificationScanAgeMillis = -1L
        )

        assertFalse(health.sourceNotificationScanRecent)
        assertFalse(health.sourceNotificationRecentlyConfirmed)
        assertFalse(health.assistantAwaitingFreshReading)
    }

    private fun snapshot(
        glucoseState: BridgeHealthEvaluator.GlucoseState,
        sourceState: SiliconConnectionStore.NotificationState,
        sourceNotificationCount: Int,
        sourceNotificationScanAgeMillis: Long? = null
    ) = BridgeHealthEvaluator.Snapshot(
        evaluatedAt = 1L,
        listenerAccessEnabled = true,
        listenerConnected = true,
        listenerHeartbeatAt = 1L,
        listenerHeartbeatAgeMillis = 0L,
        listenerState = BridgeHealthEvaluator.ListenerState.HEALTHY,
        lastGlucoseAt = 1L,
        lastGlucoseObservedAt = 1L,
        glucoseAgeMillis = BridgeHealthEvaluator.GLUCOSE_INTERRUPTED_MILLIS + 1L,
        sourceNotificationState = sourceState,
        glucoseState = glucoseState,
        overallState = BridgeHealthEvaluator.OverallState.PROBLEM,
        sourceNotificationCount = sourceNotificationCount,
        sourceNotificationScanAgeMillis = sourceNotificationScanAgeMillis
    )
}
