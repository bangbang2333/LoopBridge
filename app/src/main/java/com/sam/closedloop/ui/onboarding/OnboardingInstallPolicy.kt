package com.sam.closedloop.ui.onboarding

internal object OnboardingInstallPolicy {
    private const val FRESH_INSTALL_TIME_TOLERANCE_MILLIS = 1_000L

    data class Decision(
        val shouldShow: Boolean
    )

    fun decide(
        completedOnboardingVersion: Int,
        firstInstallTimeMillis: Long,
        lastUpdateTimeMillis: Long,
        manualGuideRequested: Boolean = false
    ): Decision {
        val freshInstall = firstInstallTimeMillis > 0L &&
            lastUpdateTimeMillis >= firstInstallTimeMillis &&
            lastUpdateTimeMillis - firstInstallTimeMillis <= FRESH_INSTALL_TIME_TOLERANCE_MILLIS
        return Decision(
            shouldShow = manualGuideRequested ||
                (completedOnboardingVersion <= 0 && freshInstall)
        )
    }
}
