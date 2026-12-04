package com.sam.closedloop.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryAlarmDeliveryPolicyTest {
    @Test
    fun exactRecoveryCadenceStaysAboveAndroidDozeMinimum() {
        assertEquals(10 * 60_000L, RECOVERY_EXACT_ALARM_INTERVAL_MILLIS)
        assertTrue(RECOVERY_EXACT_ALARM_INTERVAL_MILLIS > 9 * 60_000L)
    }

    @Test
    fun delayedDeliveryWithRecoveredCurrentStateKeepsHistoricalImpactUnknown() {
        val assessment = RecoveryAlarmDeliveryPolicy.assess(
            expectedElapsedAt = 1_000L,
            delayMillis = 3 * 60 * 60_000L,
            warningThresholdMillis = 90_000L,
            currentImpactObserved = false
        )

        assertEquals("DELAYED_IMPACT_UNKNOWN", assessment.outcome)
        assertEquals(
            "HISTORICAL_IMPACT_UNKNOWN_CURRENT_STATE_RECOVERED",
            assessment.impactAssessment
        )
        assertTrue(assessment.historicalImpactMayHaveRecoveredBeforeAssessment)
        assertTrue(assessment.recordUnthrottled)
    }

    @Test
    fun delayedDeliveryWithCurrentFailureRecordsCurrentImpactOnly() {
        val assessment = RecoveryAlarmDeliveryPolicy.assess(
            expectedElapsedAt = 1_000L,
            delayMillis = 15 * 60_000L,
            warningThresholdMillis = 90_000L,
            currentImpactObserved = true
        )

        assertEquals("DELAYED_WITH_CURRENT_IMPACT", assessment.outcome)
        assertEquals("CURRENT_IMPACT_OBSERVED_AT_DELIVERY", assessment.impactAssessment)
        assertFalse(assessment.historicalImpactMayHaveRecoveredBeforeAssessment)
    }

    @Test
    fun largeNegativeDelayIsReportedAsCycleMismatch() {
        val assessment = RecoveryAlarmDeliveryPolicy.assess(
            expectedElapsedAt = 1_000L,
            delayMillis = -30 * 60_000L,
            warningThresholdMillis = 15 * 60_000L,
            currentImpactObserved = false
        )

        assertEquals("CYCLE_MISMATCH_SUSPECTED", assessment.outcome)
        assertFalse(assessment.delayCalculationValid)
        assertTrue(assessment.recordUnthrottled)
        assertFalse(assessment.acceptRecoveryExecution)
        assertEquals(
            RecoveryAlarmDeliveryTransitionPolicy.Action.REASSERT_CURRENT,
            RecoveryAlarmDeliveryTransitionPolicy.decide(assessment)
        )
    }

    @Test
    fun trackedDeliveryInsideThresholdRemainsOnTime() {
        val assessment = RecoveryAlarmDeliveryPolicy.assess(
            expectedElapsedAt = 1_000L,
            delayMillis = 30_000L,
            warningThresholdMillis = 90_000L,
            currentImpactObserved = false
        )

        assertEquals("ON_TIME", assessment.outcome)
        assertTrue(assessment.delayCalculationValid)
        assertFalse(assessment.recordUnthrottled)
        assertTrue(assessment.acceptRecoveryExecution)
        assertEquals(
            RecoveryAlarmDeliveryTransitionPolicy.Action.PREARM_SUCCESSOR,
            RecoveryAlarmDeliveryTransitionPolicy.decide(assessment)
        )
    }

    @Test
    fun missingScheduleTrackingIsExplicitlyUnknown() {
        val assessment = RecoveryAlarmDeliveryPolicy.assess(
            expectedElapsedAt = 0L,
            delayMillis = null,
            warningThresholdMillis = 90_000L,
            currentImpactObserved = false
        )

        assertEquals("UNTRACKED", assessment.outcome)
        assertFalse(assessment.delayCalculationValid)
    }

    @Test
    fun futureTrackedDeadlineIsReassertedWithoutCreatingANewCycle() {
        val tracked = RecoveryAlarmSchedulePolicy.TrackedSchedule(
            cycleId = "current",
            expectedAt = 20_000L,
            expectedElapsedAt = 8_000L,
            scheduledElapsedAt = 1_000L,
            mode = "EXACT_ALLOW_IDLE"
        )

        val plan = RecoveryAlarmSchedulePolicy.plan(
            tracked = tracked,
            nowMillis = 15_000L,
            nowElapsed = 5_000L,
            intervalMillis = RECOVERY_EXACT_ALARM_INTERVAL_MILLIS,
            desiredMode = "EXACT_ALLOW_IDLE",
            createSuccessor = false,
            newCycleId = "unused"
        )

        assertEquals(RecoveryAlarmSchedulePolicy.Decision.REASSERT_CURRENT, plan.decision)
        assertEquals(tracked.cycleId, plan.cycleId)
        assertEquals(tracked.expectedAt, plan.expectedAt)
        assertEquals(tracked.expectedElapsedAt, plan.expectedElapsedAt)
    }

    @Test
    fun exactPermissionModeChangeReusesCurrentDeadlineInsteadOfPushingItOut() {
        val tracked = RecoveryAlarmSchedulePolicy.TrackedSchedule(
            cycleId = "fallback-cycle",
            expectedAt = 20_000L,
            expectedElapsedAt = 8_000L,
            scheduledElapsedAt = 1_000L,
            mode = "INEXACT_ALLOW_IDLE"
        )

        val upgraded = RecoveryAlarmSchedulePolicy.plan(
            tracked = tracked,
            nowMillis = 15_000L,
            nowElapsed = 5_000L,
            intervalMillis = RECOVERY_EXACT_ALARM_INTERVAL_MILLIS,
            desiredMode = "EXACT_ALLOW_IDLE",
            createSuccessor = false,
            newCycleId = "must-not-shift-deadline"
        )

        assertEquals(RecoveryAlarmSchedulePolicy.Decision.REASSERT_CURRENT, upgraded.decision)
        assertEquals(tracked.cycleId, upgraded.cycleId)
        assertEquals(tracked.expectedElapsedAt, upgraded.expectedElapsedAt)
        assertEquals("EXACT_ALLOW_IDLE", upgraded.desiredMode)
    }

    @Test
    fun acceptedDeliveryPrearmAlwaysCreatesSuccessorBeforeRecoveryWorkPolicyReturns() {
        val tracked = RecoveryAlarmSchedulePolicy.TrackedSchedule(
            cycleId = "consumed",
            expectedAt = 20_000L,
            expectedElapsedAt = 5_000L,
            scheduledElapsedAt = 1_000L,
            mode = "EXACT_ALLOW_IDLE"
        )

        val plan = RecoveryAlarmSchedulePolicy.plan(
            tracked = tracked,
            nowMillis = 20_100L,
            nowElapsed = 5_100L,
            intervalMillis = RECOVERY_EXACT_ALARM_INTERVAL_MILLIS,
            desiredMode = "EXACT_ALLOW_IDLE",
            createSuccessor = true,
            newCycleId = "successor"
        )

        assertEquals(RecoveryAlarmSchedulePolicy.Decision.CREATE_NEW_CYCLE, plan.decision)
        assertEquals("successor", plan.cycleId)
        assertEquals(5_100L + RECOVERY_EXACT_ALARM_INTERVAL_MILLIS, plan.expectedElapsedAt)
    }

    @Test
    fun elapsedClockResetInvalidatesTrackedDeadlineAndCreatesNewCycle() {
        val tracked = RecoveryAlarmSchedulePolicy.TrackedSchedule(
            cycleId = "pre-reboot",
            expectedAt = 99_000L,
            expectedElapsedAt = 90_000L,
            scheduledElapsedAt = 80_000L,
            mode = "EXACT_ALLOW_IDLE"
        )

        val plan = RecoveryAlarmSchedulePolicy.plan(
            tracked = tracked,
            nowMillis = 200_000L,
            nowElapsed = 2_000L,
            intervalMillis = RECOVERY_EXACT_ALARM_INTERVAL_MILLIS,
            desiredMode = "EXACT_ALLOW_IDLE",
            createSuccessor = false,
            newCycleId = "post-reboot"
        )

        assertEquals(RecoveryAlarmSchedulePolicy.Decision.CREATE_NEW_CYCLE, plan.decision)
        assertEquals("post-reboot", plan.cycleId)
    }

    @Test
    fun implausiblyFarFutureDeadlineIsReplacedInsteadOfReassertedForever() {
        val tracked = RecoveryAlarmSchedulePolicy.TrackedSchedule(
            cycleId = "corrupt-future",
            expectedAt = 99_000_000L,
            expectedElapsedAt = 99_000_000L,
            scheduledElapsedAt = 1_000L,
            mode = "EXACT_ALLOW_IDLE"
        )

        val plan = RecoveryAlarmSchedulePolicy.plan(
            tracked = tracked,
            nowMillis = 10_000L,
            nowElapsed = 5_000L,
            intervalMillis = RECOVERY_EXACT_ALARM_INTERVAL_MILLIS,
            desiredMode = "EXACT_ALLOW_IDLE",
            createSuccessor = false,
            newCycleId = "bounded-replacement"
        )

        assertEquals(RecoveryAlarmSchedulePolicy.Decision.CREATE_NEW_CYCLE, plan.decision)
        assertEquals("bounded-replacement", plan.cycleId)
        assertEquals(
            5_000L + RECOVERY_EXACT_ALARM_INTERVAL_MILLIS,
            plan.expectedElapsedAt
        )
    }

    @Test
    fun queuedOldDeliveryAfterSuccessorPrearmReassertsSuccessorWithoutConsumingIt() {
        val successor = RecoveryAlarmSchedulePolicy.TrackedSchedule(
            cycleId = "successor",
            expectedAt = 700_000L,
            expectedElapsedAt = 610_000L,
            scheduledElapsedAt = 10_000L,
            mode = "EXACT_ALLOW_IDLE"
        )
        val staleDeliveryAssessment = RecoveryAlarmDeliveryPolicy.assess(
            expectedElapsedAt = successor.expectedElapsedAt,
            delayMillis = 20_000L - successor.expectedElapsedAt,
            warningThresholdMillis = 90_000L,
            currentImpactObserved = true
        )

        assertEquals("CYCLE_MISMATCH_SUSPECTED", staleDeliveryAssessment.outcome)
        assertEquals(
            RecoveryAlarmDeliveryTransitionPolicy.Action.REASSERT_CURRENT,
            RecoveryAlarmDeliveryTransitionPolicy.decide(staleDeliveryAssessment)
        )

        val reassertion = RecoveryAlarmSchedulePolicy.plan(
            tracked = successor,
            nowMillis = 110_000L,
            nowElapsed = 20_000L,
            intervalMillis = RECOVERY_EXACT_ALARM_INTERVAL_MILLIS,
            desiredMode = "EXACT_ALLOW_IDLE",
            createSuccessor = false,
            newCycleId = "must-not-replace-successor"
        )

        assertEquals(RecoveryAlarmSchedulePolicy.Decision.REASSERT_CURRENT, reassertion.decision)
        assertEquals(successor.cycleId, reassertion.cycleId)
        assertEquals(successor.expectedElapsedAt, reassertion.expectedElapsedAt)
    }
}
