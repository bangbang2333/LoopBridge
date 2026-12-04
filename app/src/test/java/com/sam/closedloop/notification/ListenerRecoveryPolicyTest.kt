package com.sam.closedloop.notification

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenerRecoveryPolicyTest {
    @Test
    fun destructiveUnbindRequiresDurableStateAndAlarmSubmission() {
        val alarmSubmissionFailed = ListenerRecoveryScheduleResult(
            stateCommitted = true,
            alarmSubmitted = false
        )

        assertFalse(alarmSubmissionFailed.durable)
        assertFalse(
            ListenerRecoveryDurabilityPolicy.mayRequestUnbind(
                attemptStateCommitted = true,
                nextStepSchedule = alarmSubmissionFailed
            )
        )
        assertFalse(
            ListenerRecoveryDurabilityPolicy.mayRequestUnbind(
                attemptStateCommitted = true,
                nextStepSchedule = ListenerRecoveryScheduleResult(
                    stateCommitted = false,
                    alarmSubmitted = true
                )
            )
        )
        assertTrue(
            ListenerRecoveryDurabilityPolicy.mayRequestUnbind(
                attemptStateCommitted = true,
                nextStepSchedule = ListenerRecoveryScheduleResult(
                    stateCommitted = true,
                    alarmSubmitted = true
                )
            )
        )
    }

    @Test
    fun requestUnbindAlsoRequiresTheAttemptStateCommit() {
        val durableNextStep = ListenerRecoveryScheduleResult(
            stateCommitted = true,
            alarmSubmitted = true
        )
        assertTrue(
            ListenerRecoveryDurabilityPolicy.mayRequestUnbind(
                attemptStateCommitted = true,
                nextStepSchedule = durableNextStep
            )
        )
        assertFalse(
            ListenerRecoveryDurabilityPolicy.mayRequestUnbind(
                attemptStateCommitted = false,
                nextStepSchedule = durableNextStep
            )
        )
    }

    @Test
    fun restorativeRebindRequiresDurableStateButNotVerificationAlarmSubmission() {
        assertTrue(
            ListenerRecoveryDurabilityPolicy.mayRequestRebind(
                ListenerRecoveryScheduleResult(
                    stateCommitted = true,
                    alarmSubmitted = false
                )
            )
        )
        assertTrue(
            ListenerRecoveryDurabilityPolicy.mayRequestRebind(
                ListenerRecoveryScheduleResult(
                    stateCommitted = true,
                    alarmSubmitted = true
                )
            )
        )
        assertFalse(
            ListenerRecoveryDurabilityPolicy.mayRequestRebind(
                ListenerRecoveryScheduleResult(
                    stateCommitted = false,
                    alarmSubmitted = true
                )
            )
        )
    }

    @Test
    fun activeRecoveryIncidentIsSingleFlightUntilItExpires() {
        assertTrue(
            ListenerRecoveryPolicy.shouldKeepActiveIncident(
                active = true,
                incidentAgeMillis = 1_500L
            )
        )
        assertTrue(
            ListenerRecoveryPolicy.shouldKeepActiveIncident(
                active = true,
                incidentAgeMillis = ListenerRecoveryPolicy.MAX_ACTIVE_INCIDENT_AGE_MILLIS
            )
        )
        assertFalse(
            ListenerRecoveryPolicy.shouldKeepActiveIncident(
                active = false,
                incidentAgeMillis = 1_500L
            )
        )
        assertFalse(
            ListenerRecoveryPolicy.shouldKeepActiveIncident(
                active = true,
                incidentAgeMillis =
                    ListenerRecoveryPolicy.MAX_ACTIVE_INCIDENT_AGE_MILLIS + 1L
            )
        )
    }

    @Test
    fun foregroundRecoveryConfirmsStalenessBeforeUnbinding() {
        assertTrue(
            ListenerRecoveryPolicy.needsFreshnessConfirmation(
                directDisconnectSignal = false,
                staleConfirmed = false
            )
        )
    }

    @Test
    fun explicitDisconnectCanRecoverImmediately() {
        assertFalse(
            ListenerRecoveryPolicy.needsFreshnessConfirmation(
                directDisconnectSignal = true,
                staleConfirmed = false
            )
        )
    }

    @Test
    fun confirmedStalenessDoesNotLoopThroughAnotherConfirmation() {
        assertFalse(
            ListenerRecoveryPolicy.needsFreshnessConfirmation(
                directDisconnectSignal = false,
                staleConfirmed = true
            )
        )
    }

    @Test
    fun foregroundForcedRequestCannotTearDownARecentlyVerifiedListener() {
        assertTrue(
            ListenerRecoveryPolicy.shouldSuppressRecentlyVerifiedRecovery(
                verifiedAgeMillis = 5_000L,
                listenerDisconnected = false,
                reason = "app_foreground"
            )
        )
    }

    @Test
    fun packageReplacementAndExplicitDisconnectMayBypassVerifiedCooldown() {
        assertFalse(
            ListenerRecoveryPolicy.shouldSuppressRecentlyVerifiedRecovery(
                verifiedAgeMillis = 5_000L,
                listenerDisconnected = false,
                reason = "system_recovery_package_replaced"
            )
        )
        assertFalse(
            ListenerRecoveryPolicy.shouldSuppressRecentlyVerifiedRecovery(
                verifiedAgeMillis = 5_000L,
                listenerDisconnected = true,
                reason = "listener_disconnected"
            )
        )
    }

    @Test
    fun disconnectedListenerRecoversImmediatelyAfterProcessRestart() {
        assertTrue(
            ListenerRecoveryPolicy.shouldRecoverImmediately(
                listenerConnected = false,
                force = false
            )
        )
        assertFalse(
            ListenerRecoveryPolicy.shouldRecoverImmediately(
                listenerConnected = true,
                force = false
            )
        )
    }

    @Test
    fun packageReplacementUsesOemComponentRefreshOnFirstDisconnectedAttempt() {
        assertTrue(
            ListenerRecoveryPolicy.shouldRefreshOemComponent(
                listenerConnected = false,
                attempt = 1,
                reason = "process_created_after_package_replaced"
            )
        )
        assertFalse(
            ListenerRecoveryPolicy.shouldRefreshOemComponent(
                listenerConnected = false,
                attempt = 1,
                reason = "watchdog_stale"
            )
        )
        assertTrue(
            ListenerRecoveryPolicy.shouldRefreshOemComponent(
                listenerConnected = false,
                attempt = 3,
                reason = "watchdog_stale"
            )
        )
    }

    @Test
    fun listenerComponentRefreshCoversOriginOsAndColorOsVendors() {
        assertTrue(
            ColorOsBackgroundSupport.isListenerRecoveryAffectedVendor(
                manufacturer = "vivo",
                brand = "vivo"
            )
        )
        assertTrue(
            ColorOsBackgroundSupport.isListenerRecoveryAffectedVendor(
                manufacturer = "unknown",
                brand = "iQOO"
            )
        )
        assertTrue(
            ColorOsBackgroundSupport.isListenerRecoveryAffectedVendor(
                manufacturer = "OPPO",
                brand = "oppo"
            )
        )
        assertFalse(
            ColorOsBackgroundSupport.isListenerRecoveryAffectedVendor(
                manufacturer = "Google",
                brand = "google"
            )
        )
    }

    @Test
    fun recoveryRequiresANewerFreshHeartbeat() {
        assertFalse(
            ListenerRecoveryPolicy.isVerifiedRecovery(
                connected = true,
                baselineConnectionGeneration = 4L,
                currentConnectionGeneration = 4L,
                baselineHeartbeatAt = 1_000L,
                currentHeartbeatAt = 1_000L,
                heartbeatAgeMillis = 100L
            )
        )
        assertFalse(
            ListenerRecoveryPolicy.isVerifiedRecovery(
                connected = false,
                baselineConnectionGeneration = 4L,
                currentConnectionGeneration = 5L,
                baselineHeartbeatAt = 1_000L,
                currentHeartbeatAt = 2_000L,
                heartbeatAgeMillis = 100L
            )
        )
        assertTrue(
            ListenerRecoveryPolicy.isVerifiedRecovery(
                connected = true,
                baselineConnectionGeneration = 4L,
                currentConnectionGeneration = 5L,
                baselineHeartbeatAt = 1_000L,
                currentHeartbeatAt = 2_000L,
                heartbeatAgeMillis = 100L
            )
        )
    }

    @Test
    fun queuedHeartbeatFromOldBindingCannotVerifyRecovery() {
        assertFalse(
            ListenerRecoveryPolicy.isVerifiedRecovery(
                connected = true,
                baselineConnectionGeneration = 8L,
                currentConnectionGeneration = 8L,
                baselineHeartbeatAt = 1_000L,
                currentHeartbeatAt = 2_000L,
                heartbeatAgeMillis = 100L
            )
        )
    }

    @Test
    fun delayedRetryRecognizesAListenerThatRecoveredAfterThePreviousAttempt() {
        assertTrue(
            ListenerRecoveryPolicy.isVerifiedRecovery(
                connected = true,
                baselineConnectionGeneration = 1_002L,
                currentConnectionGeneration = 1_003L,
                baselineHeartbeatAt = 1_000L,
                currentHeartbeatAt = 2_000L,
                heartbeatAgeMillis = 61L
            )
        )
    }

    @Test
    fun everyRecoveryAttemptChecksForACompletedRecoveryBeforeUnbinding() {
        val source = sequenceOf(
            File("src/main/java/com/sam/closedloop/notification/ListenerRecoveryCoordinator.kt"),
            File("app/src/main/java/com/sam/closedloop/notification/ListenerRecoveryCoordinator.kt")
        ).first(File::isFile).readText()
        val beginAttempt = source.substring(
            source.indexOf("private fun beginAttempt"),
            source.indexOf("private fun handleRebind")
        )

        assertTrue(beginAttempt.indexOf("ListenerRecoveryPolicy.isVerifiedRecovery") >= 0)
        assertTrue(
            beginAttempt.indexOf("ListenerRecoveryPolicy.isVerifiedRecovery") <
                beginAttempt.indexOf("NotificationListenerService.requestUnbind")
        )
    }

    @Test
    fun scheduledStepRequiresMatchingIncidentPhaseAndToken() {
        assertTrue(
            ListenerRecoveryPolicy.acceptsScheduledStep(
                expectedIncidentId = "incident-a",
                expectedPhase = "VERIFYING",
                expectedStepToken = 7L,
                currentIncidentId = "incident-a",
                currentPhase = "VERIFYING",
                currentStepToken = 7L
            )
        )
        assertFalse(
            ListenerRecoveryPolicy.acceptsScheduledStep(
                expectedIncidentId = "incident-a",
                expectedPhase = "VERIFYING",
                expectedStepToken = 6L,
                currentIncidentId = "incident-a",
                currentPhase = "VERIFYING",
                currentStepToken = 7L
            )
        )
        assertFalse(
            ListenerRecoveryPolicy.acceptsScheduledStep(
                expectedIncidentId = "incident-old",
                expectedPhase = "VERIFYING",
                expectedStepToken = 7L,
                currentIncidentId = "incident-a",
                currentPhase = "VERIFYING",
                currentStepToken = 7L
            )
        )
    }

    @Test
    fun controlledUnbindOnlyAcceptsTheCurrentWaitingAttempt() {
        assertTrue(
            ListenerRecoveryPolicy.acceptsControlledUnbind(
                trigger = "incident-a#2",
                currentIncidentId = "incident-a",
                currentPhase = "WAITING_REBIND",
                currentAttempt = 2
            )
        )
        assertFalse(
            ListenerRecoveryPolicy.acceptsControlledUnbind(
                trigger = "incident-a#1",
                currentIncidentId = "incident-a",
                currentPhase = "WAITING_REBIND",
                currentAttempt = 2
            )
        )
        assertFalse(
            ListenerRecoveryPolicy.acceptsControlledUnbind(
                trigger = "incident-a#2",
                currentIncidentId = "incident-a",
                currentPhase = "VERIFYING",
                currentAttempt = 2
            )
        )
    }

    @Test
    fun delayedInexactRecoveryPromptIsRateLimitedForOneDay() {
        val day = 24 * 60 * 60_000L
        assertFalse(
            ListenerRecoveryPolicy.shouldPromptForDelayedRecovery(
                exactCapable = true,
                delayMillis = 11 * 60_000L,
                nowMillis = day,
                lastPromptAtMillis = 0L
            )
        )
        assertTrue(
            ListenerRecoveryPolicy.shouldPromptForDelayedRecovery(
                exactCapable = false,
                delayMillis = 11 * 60_000L,
                nowMillis = day,
                lastPromptAtMillis = 0L
            )
        )
        assertFalse(
            ListenerRecoveryPolicy.shouldPromptForDelayedRecovery(
                exactCapable = false,
                delayMillis = 11 * 60_000L,
                nowMillis = day + 1_000L,
                lastPromptAtMillis = day
            )
        )
        assertTrue(
            ListenerRecoveryPolicy.shouldPromptForDelayedRecovery(
                exactCapable = false,
                delayMillis = 11 * 60_000L,
                nowMillis = day * 2,
                lastPromptAtMillis = day
            )
        )
    }

    @Test
    fun recoveryStateSerializationKeepsGenerationAndStepIdentity() {
        val state = ListenerRecoveryCoordinator.State(
            incidentId = "incident-a",
            phase = ListenerRecoveryCoordinator.Phase.VERIFYING,
            reason = "test",
            attempt = 2,
            startedAt = 100L,
            baselineHeartbeatAt = 200L,
            baselineConnectionGeneration = 9L,
            nextAction = "verify",
            nextAtElapsed = 300L,
            stepToken = 10L,
            lastVerifiedAt = 50L
        )

        assertEquals(state, ListenerRecoveryCoordinator.State.fromJson(state.toJson()))
    }

    @Test
    fun retryPreservesThePreviousAttemptBaselineUntilRecoveryIsRechecked() {
        val state = ListenerRecoveryCoordinator.State(
            incidentId = "incident-a",
            phase = ListenerRecoveryCoordinator.Phase.RETRY_WAIT,
            attempt = 2,
            baselineHeartbeatAt = 1_000L,
            baselineConnectionGeneration = 10L
        )

        val next = ListenerRecoveryCoordinator.nextAttempt(state)

        assertEquals(3, next.attempt)
        assertEquals(ListenerRecoveryCoordinator.Phase.WAITING_REBIND, next.phase)
        assertEquals(1_000L, next.baselineHeartbeatAt)
        assertEquals(10L, next.baselineConnectionGeneration)
    }

    @Test
    fun olderRecoveryStateMigratesWithSafeGenerationDefaults() {
        val migrated = ListenerRecoveryCoordinator.State.fromJson(
            """{"incidentId":"old","phase":"VERIFYING","baselineHeartbeatAt":123}"""
        )

        assertEquals("old", migrated.incidentId)
        assertEquals(ListenerRecoveryCoordinator.Phase.VERIFYING, migrated.phase)
        assertEquals(123L, migrated.baselineHeartbeatAt)
        assertEquals(0L, migrated.baselineConnectionGeneration)
        assertEquals(0L, migrated.stepToken)
    }

    @Test
    fun recoveryBackoffIsBounded() {
        assertEquals(30_000L, ListenerRecoveryPolicy.retryDelayMillis(1))
        assertEquals(120_000L, ListenerRecoveryPolicy.retryDelayMillis(2))
        assertEquals(300_000L, ListenerRecoveryPolicy.retryDelayMillis(3))
        assertEquals(300_000L, ListenerRecoveryPolicy.retryDelayMillis(20))
    }
}
