package com.sam.closedloop.notification

import com.sam.closedloop.data.GlucoseSourceStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CadenceRecoveryPolicyTest {
    @Test
    fun `only 硅基动感健康 uses its later notification settle deadline`() {
        assertEquals(
            5 * 60_000L + 75_000L,
            BridgeCadenceRecoveryAlarm.normalRetryMillisFor(
                GlucoseSourceStore.SILICON_HEALTH_PACKAGE
            )
        )
        GlucoseSourceStore.supported()
            .filterNot { it.packageName == GlucoseSourceStore.SILICON_HEALTH_PACKAGE }
            .forEach { source ->
                assertEquals(
                    "${source.name} must retain the shared cadence",
                    BridgeCadenceRecoveryAlarm.ALARM_INTERVAL_MILLIS,
                    BridgeCadenceRecoveryAlarm.normalRetryMillisFor(source.packageName)
                )
            }
        assertEquals(
            BridgeCadenceRecoveryAlarm.ALARM_INTERVAL_MILLIS,
            BridgeCadenceRecoveryAlarm.normalRetryMillisFor("com.example.other")
        )
    }

    @Test
    fun `cycle replacement is limited to entering or leaving 硅基动感健康`() {
        assertTrue(
            BridgeCadenceRecoveryAlarm.requiresSiliconDynamicHealthCycleReplacement(
                trackedSourcePackage = GlucoseSourceStore.OMRON_DYNAMIC_PACKAGE,
                selectedSourcePackage = GlucoseSourceStore.SILICON_HEALTH_PACKAGE
            )
        )
        assertTrue(
            BridgeCadenceRecoveryAlarm.requiresSiliconDynamicHealthCycleReplacement(
                trackedSourcePackage = GlucoseSourceStore.SILICON_HEALTH_PACKAGE,
                selectedSourcePackage = GlucoseSourceStore.OMRON_DYNAMIC_PACKAGE
            )
        )
        assertFalse(
            BridgeCadenceRecoveryAlarm.requiresSiliconDynamicHealthCycleReplacement(
                trackedSourcePackage = GlucoseSourceStore.OMRON_DYNAMIC_PACKAGE,
                selectedSourcePackage = GlucoseSourceStore.OUTAI_PACKAGE
            )
        )
        val everyOtherSource = GlucoseSourceStore.supported()
            .filterNot { it.packageName == GlucoseSourceStore.SILICON_HEALTH_PACKAGE }
        everyOtherSource.forEach { tracked ->
            everyOtherSource.forEach { selected ->
                assertFalse(
                    "${tracked.name} -> ${selected.name} must not enter the 硅基动感健康 branch",
                    BridgeCadenceRecoveryAlarm.requiresSiliconDynamicHealthCycleReplacement(
                        trackedSourcePackage = tracked.packageName,
                        selectedSourcePackage = selected.packageName
                    )
                )
            }
        }
        assertTrue(
            BridgeCadenceRecoveryAlarm.requiresSiliconDynamicHealthCycleReplacement(
                trackedSourcePackage = GlucoseSourceStore.SILICON_HEALTH_PACKAGE,
                selectedSourcePackage = GlucoseSourceStore.SILICON_HEALTH_PACKAGE,
                trackedMeasuredAtMillis = 1_000_000L,
                trackedExpectedAtMillis = 1_000_000L +
                    BridgeCadenceRecoveryAlarm.ALARM_INTERVAL_MILLIS
            )
        )
        assertFalse(
            BridgeCadenceRecoveryAlarm.requiresSiliconDynamicHealthCycleReplacement(
                trackedSourcePackage = GlucoseSourceStore.SILICON_HEALTH_PACKAGE,
                selectedSourcePackage = GlucoseSourceStore.SILICON_HEALTH_PACKAGE,
                trackedMeasuredAtMillis = 1_000_000L,
                trackedExpectedAtMillis = 1_000_000L +
                    BridgeCadenceRecoveryAlarm.normalRetryMillisFor(
                        GlucoseSourceStore.SILICON_HEALTH_PACKAGE
                    )
            )
        )
    }

    @Test
    fun `new reading deadline is based on measurement not delayed callback time`() {
        val measuredAt = 1_000_000L
        val observedAt = measuredAt + 2 * 60_000L
        val nowElapsed = 50_000L

        val plan = CadenceRecoveryPolicy.planForReading(
            tracked = null,
            sourcePackage = "com.example.cgm",
            measuredAtMillis = measuredAt,
            nowMillis = observedAt,
            nowElapsed = nowElapsed,
            intervalMillis = BridgeCadenceRecoveryAlarm.ALARM_INTERVAL_MILLIS,
            minimumFutureTriggerMillis = 1_000L,
            newCycleId = "new-cycle"
        )

        assertEquals(CadenceRecoveryPolicy.ReadingDecision.SCHEDULE_NEWER, plan.decision)
        assertEquals(measuredAt + 5 * 60_000L + 30_000L, plan.expectedAt)
        assertEquals(nowElapsed + 3 * 60_000L + 30_000L, plan.expectedElapsedAt)
        assertFalse(plan.measurementDeadlineAlreadyPassed)
    }

    @Test
    fun `late callback cannot move already passed measurement deadline forward by full cadence`() {
        val measuredAt = 1_000_000L
        val now = measuredAt + 8 * 60_000L

        val plan = CadenceRecoveryPolicy.planForReading(
            tracked = null,
            sourcePackage = "com.example.cgm",
            measuredAtMillis = measuredAt,
            nowMillis = now,
            nowElapsed = 90_000L,
            intervalMillis = BridgeCadenceRecoveryAlarm.ALARM_INTERVAL_MILLIS,
            minimumFutureTriggerMillis = 1_000L,
            newCycleId = "late-cycle"
        )

        assertEquals(measuredAt + BridgeCadenceRecoveryAlarm.ALARM_INTERVAL_MILLIS, plan.expectedAt)
        assertEquals(91_000L, plan.expectedElapsedAt)
        assertTrue(plan.measurementDeadlineAlreadyPassed)
    }

    @Test
    fun `duplicate and older readings preserve existing cycle and deadline`() {
        val tracked = cycle(measuredAt = 1_000_000L, expectedAt = 1_330_000L)

        listOf(1_000_000L, 999_000L).forEach { candidate ->
            val plan = CadenceRecoveryPolicy.planForReading(
                tracked = tracked,
                sourcePackage = tracked.sourcePackage,
                measuredAtMillis = candidate,
                nowMillis = 1_100_000L,
                nowElapsed = 60_000L,
                intervalMillis = BridgeCadenceRecoveryAlarm.ALARM_INTERVAL_MILLIS,
                minimumFutureTriggerMillis = 1_000L,
                newCycleId = "must-not-be-used"
            )

            assertEquals(CadenceRecoveryPolicy.ReadingDecision.IGNORE_NOT_NEWER, plan.decision)
            assertEquals(tracked.cycleId, plan.cycleId)
            assertEquals(tracked.expectedAt, plan.expectedAt)
            assertEquals(tracked.expectedElapsedAt, plan.expectedElapsedAt)
        }
    }

    @Test
    fun `newer measurement replaces cycle even when received only one millisecond later`() {
        val tracked = cycle(measuredAt = 1_000_000L, expectedAt = 1_330_000L)

        val plan = CadenceRecoveryPolicy.planForReading(
            tracked = tracked,
            sourcePackage = tracked.sourcePackage,
            measuredAtMillis = 1_000_001L,
            nowMillis = 1_010_000L,
            nowElapsed = 70_000L,
            intervalMillis = BridgeCadenceRecoveryAlarm.ALARM_INTERVAL_MILLIS,
            minimumFutureTriggerMillis = 1_000L,
            newCycleId = "newer"
        )

        assertEquals(CadenceRecoveryPolicy.ReadingDecision.SCHEDULE_NEWER, plan.decision)
        assertEquals("newer", plan.cycleId)
    }

    @Test
    fun `stale delivery cannot own or clear newer tracked generation`() {
        assertEquals(
            CadenceRecoveryPolicy.DeliveryDecision.STALE,
            CadenceRecoveryPolicy.classifyDelivery(
                trackedCycleId = "new-cycle",
                deliveredCycleId = "old-cycle"
            )
        )
        assertEquals(
            CadenceRecoveryPolicy.DeliveryDecision.CURRENT,
            CadenceRecoveryPolicy.classifyDelivery(
                trackedCycleId = "new-cycle",
                deliveredCycleId = "new-cycle"
            )
        )
        assertEquals(
            CadenceRecoveryPolicy.DeliveryDecision.UNTRACKED,
            CadenceRecoveryPolicy.classifyDelivery(
                trackedCycleId = null,
                deliveredCycleId = "orphan-cycle"
            )
        )

        val newer = cycle(
            measuredAt = 1_000_000L,
            expectedAt = 1_330_000L,
            expectedElapsedAt = 430_000L,
            scheduledElapsedAt = 100_000L
        )
        val reasserted = CadenceRecoveryPolicy.planRetryOrReassert(
            tracked = newer,
            nowMillis = 1_100_000L,
            nowElapsed = 200_000L,
            normalRetryMillis = BridgeCadenceRecoveryAlarm.ALARM_INTERVAL_MILLIS,
            longOutageThresholdMillis = BridgeCadenceRecoveryAlarm.LONG_OUTAGE_THRESHOLD_MILLIS,
            longOutageRetryMillis = BridgeCadenceRecoveryAlarm.LONG_OUTAGE_RETRY_MILLIS
        )
        assertEquals(newer, reasserted)
    }

    @Test
    fun `future tracked deadline is reasserted without changing generation`() {
        val tracked = cycle(
            measuredAt = 1_000_000L,
            expectedAt = 1_330_000L,
            expectedElapsedAt = 430_000L,
            scheduledElapsedAt = 100_000L
        )

        val next = CadenceRecoveryPolicy.planRetryOrReassert(
            tracked = tracked,
            nowMillis = 1_100_000L,
            nowElapsed = 200_000L,
            normalRetryMillis = BridgeCadenceRecoveryAlarm.ALARM_INTERVAL_MILLIS,
            longOutageThresholdMillis = BridgeCadenceRecoveryAlarm.LONG_OUTAGE_THRESHOLD_MILLIS,
            longOutageRetryMillis = BridgeCadenceRecoveryAlarm.LONG_OUTAGE_RETRY_MILLIS
        )

        assertEquals(tracked, next)
    }

    @Test
    fun `long outage keeps a lower frequency watchdog instead of stopping recovery`() {
        val tracked = cycle(
            measuredAt = 1_000_000L,
            expectedAt = 1_330_000L,
            expectedElapsedAt = 330_000L,
            scheduledElapsedAt = 1_000L
        )
        val now = tracked.measuredAtMillis + 60 * 60_000L
        val nowElapsed = 500_000L

        val next = CadenceRecoveryPolicy.planRetryOrReassert(
            tracked = tracked,
            nowMillis = now,
            nowElapsed = nowElapsed,
            normalRetryMillis = BridgeCadenceRecoveryAlarm.ALARM_INTERVAL_MILLIS,
            longOutageThresholdMillis = BridgeCadenceRecoveryAlarm.LONG_OUTAGE_THRESHOLD_MILLIS,
            longOutageRetryMillis = BridgeCadenceRecoveryAlarm.LONG_OUTAGE_RETRY_MILLIS
        )

        assertEquals(
            now + BridgeCadenceRecoveryAlarm.LONG_OUTAGE_RETRY_MILLIS,
            next.expectedAt
        )
        assertEquals(
            nowElapsed + BridgeCadenceRecoveryAlarm.LONG_OUTAGE_RETRY_MILLIS,
            next.expectedElapsedAt
        )
        assertEquals(tracked.cycleId, next.cycleId)
    }

    @Test
    fun `elapsed clock reset rebuilds deadline rather than trusting pre reboot elapsed time`() {
        val tracked = cycle(
            measuredAt = 1_000_000L,
            expectedAt = 1_330_000L,
            expectedElapsedAt = 900_000L,
            scheduledElapsedAt = 800_000L
        )

        val next = CadenceRecoveryPolicy.planRetryOrReassert(
            tracked = tracked,
            nowMillis = 1_100_000L,
            nowElapsed = 5_000L,
            normalRetryMillis = BridgeCadenceRecoveryAlarm.ALARM_INTERVAL_MILLIS,
            longOutageThresholdMillis = BridgeCadenceRecoveryAlarm.LONG_OUTAGE_THRESHOLD_MILLIS,
            longOutageRetryMillis = BridgeCadenceRecoveryAlarm.LONG_OUTAGE_RETRY_MILLIS
        )

        assertEquals(
            5_000L + BridgeCadenceRecoveryAlarm.ALARM_INTERVAL_MILLIS,
            next.expectedElapsedAt
        )
        assertEquals(tracked.cycleId, next.cycleId)
    }

    @Test
    fun `implausibly far future cadence deadline is bounded and rebuilt`() {
        val tracked = cycle(
            measuredAt = 1_000_000L,
            expectedAt = 99_000_000L,
            expectedElapsedAt = 99_000_000L,
            scheduledElapsedAt = 100_000L
        )
        val now = 1_100_000L
        val nowElapsed = 200_000L

        val next = CadenceRecoveryPolicy.planRetryOrReassert(
            tracked = tracked,
            nowMillis = now,
            nowElapsed = nowElapsed,
            normalRetryMillis = BridgeCadenceRecoveryAlarm.ALARM_INTERVAL_MILLIS,
            longOutageThresholdMillis = BridgeCadenceRecoveryAlarm.LONG_OUTAGE_THRESHOLD_MILLIS,
            longOutageRetryMillis = BridgeCadenceRecoveryAlarm.LONG_OUTAGE_RETRY_MILLIS
        )

        assertEquals(
            nowElapsed + BridgeCadenceRecoveryAlarm.ALARM_INTERVAL_MILLIS,
            next.expectedElapsedAt
        )
        assertEquals(tracked.cycleId, next.cycleId)
    }

    @Test
    fun `state commit failure reasserts a complete same-source predecessor`() {
        val previous = cycle(
            measuredAt = 1_000_000L,
            expectedAt = 1_330_000L,
            expectedElapsedAt = 180_000L,
            scheduledElapsedAt = 100_000L
        )
        val attempted = previous.copy(
            cycleId = "attempted-new-cycle",
            measuredAtMillis = 1_300_000L,
            expectedAt = 1_630_000L,
            expectedElapsedAt = 530_000L,
            scheduledElapsedAt = 200_000L
        )

        assertEquals(
            CadenceStateCommitFailurePolicy.Action.REASSERT_PREVIOUS_WAKE,
            CadenceStateCommitFailurePolicy.decide(
                previous = previous,
                attempted = attempted,
                nowElapsed = 200_000L,
                maximumFutureLeadMillis = 21 * 60_000L
            )
        )
    }

    @Test
    fun `state commit failure retains attempted wake when no predecessor exists`() {
        val attempted = cycle(
            measuredAt = 1_300_000L,
            expectedAt = 1_630_000L,
            expectedElapsedAt = 530_000L,
            scheduledElapsedAt = 200_000L
        ).copy(cycleId = "attempted-new-cycle")

        assertEquals(
            CadenceStateCommitFailurePolicy.Action.RETAIN_ATTEMPTED_WAKE,
            CadenceStateCommitFailurePolicy.decide(
                previous = null,
                attempted = attempted,
                nowElapsed = 200_000L,
                maximumFutureLeadMillis = 21 * 60_000L
            )
        )
    }

    @Test
    fun `state commit failure keeps the attempted set when it already owns the same identity`() {
        val attempted = cycle(
            measuredAt = 1_300_000L,
            expectedAt = 1_630_000L,
            expectedElapsedAt = 530_000L,
            scheduledElapsedAt = 200_000L
        )
        val previousSameCycle = attempted.copy(
            expectedAt = 1_300_000L,
            expectedElapsedAt = 180_000L,
            scheduledElapsedAt = 100_000L
        )

        assertEquals(
            CadenceStateCommitFailurePolicy.Action.RETAIN_ATTEMPTED_WAKE,
            CadenceStateCommitFailurePolicy.decide(
                previous = previousSameCycle,
                attempted = attempted,
                nowElapsed = 200_000L,
                maximumFutureLeadMillis = 21 * 60_000L
            )
        )
    }

    @Test
    fun `state commit failure does not revive a different-source or invalid predecessor`() {
        val attempted = cycle(
            measuredAt = 1_300_000L,
            expectedAt = 1_630_000L,
            expectedElapsedAt = 530_000L,
            scheduledElapsedAt = 200_000L
        ).copy(cycleId = "attempted-new-cycle")
        val differentSource = attempted.copy(
            cycleId = "different-source-old-cycle",
            sourcePackage = "com.example.old.cgm",
            measuredAtMillis = 1_000_000L,
            expectedElapsedAt = 180_000L,
            scheduledElapsedAt = 100_000L
        )
        val preRebootCoordinates = attempted.copy(
            cycleId = "pre-reboot-old-cycle",
            measuredAtMillis = 1_000_000L,
            expectedElapsedAt = 900_000L,
            scheduledElapsedAt = 800_000L
        )

        listOf(differentSource, preRebootCoordinates).forEach { previous ->
            assertEquals(
                CadenceStateCommitFailurePolicy.Action.RETAIN_ATTEMPTED_WAKE,
                CadenceStateCommitFailurePolicy.decide(
                    previous = previous,
                    attempted = attempted,
                    nowElapsed = 200_000L,
                    maximumFutureLeadMillis = 21 * 60_000L
                )
            )
        }
    }

    private fun cycle(
        measuredAt: Long,
        expectedAt: Long,
        expectedElapsedAt: Long = 430_000L,
        scheduledElapsedAt: Long = 100_000L
    ) = CadenceRecoveryPolicy.TrackedCycle(
        cycleId = "tracked-cycle",
        sourcePackage = "com.example.cgm",
        measuredAtMillis = measuredAt,
        expectedAt = expectedAt,
        expectedElapsedAt = expectedElapsedAt,
        scheduledElapsedAt = scheduledElapsedAt
    )
}
