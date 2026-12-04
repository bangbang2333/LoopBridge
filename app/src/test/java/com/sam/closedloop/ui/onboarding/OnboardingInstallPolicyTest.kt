package com.sam.closedloop.ui.onboarding

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingInstallPolicyTest {
    @Test
    fun freshInstallShowsGuide() {
        val decision = OnboardingInstallPolicy.decide(
            completedOnboardingVersion = 0,
            firstInstallTimeMillis = 10_000L,
            lastUpdateTimeMillis = 10_000L
        )

        assertTrue(decision.shouldShow)
    }

    @Test
    fun completedInstallationDoesNotShowGuideAgain() {
        val decision = OnboardingInstallPolicy.decide(
            completedOnboardingVersion = 2,
            firstInstallTimeMillis = 10_000L,
            lastUpdateTimeMillis = 20_000L
        )

        assertFalse(decision.shouldShow)
    }

    @Test
    fun updateDoesNotShowGuideWhenLegacyCompletionRecordIsMissing() {
        val decision = OnboardingInstallPolicy.decide(
            completedOnboardingVersion = 0,
            firstInstallTimeMillis = 10_000L,
            lastUpdateTimeMillis = 20_000L
        )

        assertFalse(decision.shouldShow)
    }

    @Test
    fun manualRequestShowsGuideForExistingInstallation() {
        val decision = OnboardingInstallPolicy.decide(
            completedOnboardingVersion = 2,
            firstInstallTimeMillis = 10_000L,
            lastUpdateTimeMillis = 20_000L,
            manualGuideRequested = true
        )

        assertTrue(decision.shouldShow)
    }
}
