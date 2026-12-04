package com.sam.closedloop.notification

/** Prevents a just-reconnected listener from being torn down by a stale recovery request. */
object ListenerRecoveryPolicy {
    /**
     * Handler/Binder callbacks can be delayed for more than one poll interval while ColorOS is
     * waking the device. A connected listener is therefore considered stale only after three
     * minutes. Explicit disconnect callbacks still bypass this grace period.
     */
    const val FRESHNESS_THRESHOLD_MILLIS = 3 * 60_000L
    private const val VERIFIED_HEARTBEAT_MAX_AGE_MILLIS = 60_000L
    const val VERIFIED_RECOVERY_COOLDOWN_MILLIS = 60_000L
    private const val DELAYED_RECOVERY_PROMPT_THRESHOLD_MILLIS = 10 * 60_000L
    private const val DELAYED_RECOVERY_PROMPT_COOLDOWN_MILLIS = 24 * 60 * 60_000L
    const val MAX_ACTIVE_INCIDENT_AGE_MILLIS = 30 * 60_000L

    /**
     * Recovery is single-flight. A new request, including an explicit foreground request, must
     * join the current incident instead of cancelling its scheduled rebind/verification steps.
     * Only an incident old enough to be considered abandoned may be replaced.
     */
    fun shouldKeepActiveIncident(
        active: Boolean,
        incidentAgeMillis: Long
    ): Boolean = active &&
        incidentAgeMillis in 0..MAX_ACTIVE_INCIDENT_AGE_MILLIS

    fun needsFreshnessConfirmation(
        directDisconnectSignal: Boolean,
        staleConfirmed: Boolean
    ): Boolean = !directDisconnectSignal && !staleConfirmed

    /**
     * A foreground "force" request may be queued just before a successful reconnect callback.
     * It must not tear the fresh binding down again. Only a package replacement, where Android
     * has definitely killed the old listener process, or a disconnected listener state may
     * bypass this verified cooldown.
     */
    fun shouldSuppressRecentlyVerifiedRecovery(
        verifiedAgeMillis: Long,
        listenerDisconnected: Boolean,
        reason: String
    ): Boolean = !listenerDisconnected &&
        !reason.contains("package_replaced") &&
        verifiedAgeMillis in 0 until VERIFIED_RECOVERY_COOLDOWN_MILLIS

    /** A known-disconnected listener can safely skip the stale-heartbeat confirmation delay. */
    fun shouldRecoverImmediately(
        listenerConnected: Boolean,
        force: Boolean
    ): Boolean = !listenerConnected || force

    /**
     * ColorOS often ignores requestRebind() for a listener component left behind by an APK
     * replacement. In that known transition refresh the component on the first attempt; for
     * ordinary stalls retain the conservative third-attempt fallback.
     */
    fun shouldRefreshOemComponent(
        listenerConnected: Boolean,
        attempt: Int,
        reason: String
    ): Boolean = !listenerConnected &&
        (attempt >= 3 || reason.contains("package_replaced"))

    fun isVerifiedRecovery(
        connected: Boolean,
        baselineConnectionGeneration: Long,
        currentConnectionGeneration: Long,
        baselineHeartbeatAt: Long,
        currentHeartbeatAt: Long,
        heartbeatAgeMillis: Long?
    ): Boolean = connected &&
        currentConnectionGeneration > baselineConnectionGeneration &&
        currentHeartbeatAt > baselineHeartbeatAt &&
        heartbeatAgeMillis != null &&
        heartbeatAgeMillis in 0..VERIFIED_HEARTBEAT_MAX_AGE_MILLIS

    /**
     * Rejects delayed AlarmManager/Handler callbacks left behind by an older incident or step.
     */
    fun acceptsScheduledStep(
        expectedIncidentId: String?,
        expectedPhase: String?,
        expectedStepToken: Long,
        currentIncidentId: String,
        currentPhase: String,
        currentStepToken: Long
    ): Boolean =
        !expectedIncidentId.isNullOrBlank() &&
            !expectedPhase.isNullOrBlank() &&
            expectedStepToken > 0L &&
            expectedIncidentId == currentIncidentId &&
            expectedPhase == currentPhase &&
            expectedStepToken == currentStepToken

    /**
     * An OEM may deliver the bridge-process unbind broadcast after the default process has
     * already advanced to rebind/verification. Only the still-current attempt may tear down
     * the live listener.
     */
    fun acceptsControlledUnbind(
        trigger: String?,
        currentIncidentId: String,
        currentPhase: String,
        currentAttempt: Int
    ): Boolean {
        val identity = trigger ?: return false
        val separator = identity.lastIndexOf('#')
        if (separator <= 0 || separator == identity.lastIndex) return false
        val incidentId = identity.substring(0, separator)
        val attempt = identity.substring(separator + 1).toIntOrNull() ?: return false
        return incidentId == currentIncidentId &&
            currentPhase == "WAITING_REBIND" &&
            attempt == currentAttempt
    }

    /** Warn at most once per day when an inexact recovery alarm arrives over ten minutes late. */
    fun shouldPromptForDelayedRecovery(
        exactCapable: Boolean,
        delayMillis: Long?,
        nowMillis: Long,
        lastPromptAtMillis: Long
    ): Boolean {
        if (exactCapable ||
            delayMillis == null ||
            delayMillis <= DELAYED_RECOVERY_PROMPT_THRESHOLD_MILLIS
        ) {
            return false
        }
        if (lastPromptAtMillis <= 0L || nowMillis < lastPromptAtMillis) return true
        return nowMillis - lastPromptAtMillis >= DELAYED_RECOVERY_PROMPT_COOLDOWN_MILLIS
    }

    /** 30 seconds, 2 minutes, then a five-minute capped retry until recovery is verified. */
    fun retryDelayMillis(attempt: Int): Long = when {
        attempt <= 1 -> 30_000L
        attempt == 2 -> 2 * 60_000L
        else -> 5 * 60_000L
    }
}
