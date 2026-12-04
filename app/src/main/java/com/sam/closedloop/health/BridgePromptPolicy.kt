package com.sam.closedloop.health

/** Decides when bridge health is serious enough to interrupt a foreground user with a modal. */
object BridgePromptPolicy {
    fun shouldShowModal(health: BridgeHealthEvaluator.Snapshot): Boolean = when {
        !health.sourceSelected -> false
        health.listenerState == BridgeHealthEvaluator.ListenerState.DISABLED ||
            health.listenerState == BridgeHealthEvaluator.ListenerState.UNRESPONSIVE -> true
        health.glucoseState == BridgeHealthEvaluator.GlucoseState.INTERRUPTED ->
            !health.sourceNotificationRecentlyConfirmed
        health.glucoseState == BridgeHealthEvaluator.GlucoseState.SOURCE_DISCONNECTED ||
            health.glucoseState == BridgeHealthEvaluator.GlucoseState.SOURCE_UNAVAILABLE ->
            !health.sourceNotificationRecentlyConfirmed &&
                (health.glucoseAgeMillis ?: 0L) >=
                BridgeHealthEvaluator.GLUCOSE_INTERRUPTED_MILLIS
        else -> false
    }

    /** A displayed anomaly modal must stop blocking the user as soon as its trigger is gone. */
    fun shouldResolveDisplayedModal(health: BridgeHealthEvaluator.Snapshot): Boolean =
        !shouldShowModal(health)
}
