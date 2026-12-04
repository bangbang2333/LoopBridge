package com.sam.closedloop.notification

/**
 * Pure policy for recovering from a notification whose Android metadata is current while the
 * readable RemoteViews body still contains an old measurement.
 *
 * The policy never relaxes glucose validation. It only decides whether the listener should
 * re-query Android for a newer snapshot and, after a bounded retry budget, whether a controlled
 * listener rebind may be requested.
 */
internal object NotificationContentRecoveryPolicy {
    const val FRESH_METADATA_WINDOW_MILLIS = 2 * 60_000L
    const val MAX_METADATA_FUTURE_SKEW_MILLIS = 2 * 60_000L
    const val MIN_METADATA_LEAD_OVER_MEASUREMENT_MILLIS = 60_000L
    const val LISTENER_RECOVERY_COOLDOWN_MILLIS = 20 * 60_000L
    const val SOURCE_APP_RECOVERY_REQUEST_TTL_MILLIS = 75_000L

    private val staleContentRetryDelaysMillis = longArrayOf(500L, 1_500L, 3_500L, 8_000L)
    private val sourceAppRecoveryOffsetsMillis =
        longArrayOf(0L, 1_000L, 3_000L, 6_000L, 12_000L, 25_000L, 45_000L)

    data class FreshMetadataAssessment(
        val eligible: Boolean,
        val newestMetadataAtMillis: Long?,
        val metadataAgeMillis: Long?,
        val metadataLeadOverMeasurementMillis: Long?,
        val reason: String
    )

    data class RecoveryCooldownDecision(
        val requestRecovery: Boolean,
        val remainingCooldownMillis: Long,
        val ageSinceLastRequestMillis: Long?
    )

    fun assessFreshMetadataWithStaleMeasurement(
        rejectionReason: ParsedGlucoseValidator.RejectionReason?,
        notificationPostTimeMillis: Long,
        notificationWhenMillis: Long,
        measuredAtMillis: Long,
        observedAtMillis: Long,
        ongoing: Boolean,
        foregroundService: Boolean
    ): FreshMetadataAssessment {
        if (rejectionReason != ParsedGlucoseValidator.RejectionReason.MEASUREMENT_TOO_OLD) {
            return ineligible("REJECTION_IS_NOT_MEASUREMENT_TOO_OLD")
        }
        if (!ongoing && !foregroundService) {
            return ineligible("NOT_PERSISTENT_SOURCE_CARD")
        }
        val metadataAt = listOf(notificationPostTimeMillis, notificationWhenMillis)
            .filter { it > 0L }
            .maxOrNull()
            ?: return ineligible("NOTIFICATION_METADATA_MISSING")
        val metadataAge = observedAtMillis - metadataAt
        if (metadataAge !in -MAX_METADATA_FUTURE_SKEW_MILLIS..FRESH_METADATA_WINDOW_MILLIS) {
            return FreshMetadataAssessment(
                eligible = false,
                newestMetadataAtMillis = metadataAt,
                metadataAgeMillis = metadataAge,
                metadataLeadOverMeasurementMillis = metadataAt - measuredAtMillis,
                reason = "NOTIFICATION_METADATA_NOT_FRESH"
            )
        }
        val metadataLead = metadataAt - measuredAtMillis
        if (metadataLead < MIN_METADATA_LEAD_OVER_MEASUREMENT_MILLIS) {
            return FreshMetadataAssessment(
                eligible = false,
                newestMetadataAtMillis = metadataAt,
                metadataAgeMillis = metadataAge,
                metadataLeadOverMeasurementMillis = metadataLead,
                reason = "METADATA_DOES_NOT_LEAD_STALE_MEASUREMENT"
            )
        }
        return FreshMetadataAssessment(
            eligible = true,
            newestMetadataAtMillis = metadataAt,
            metadataAgeMillis = metadataAge,
            metadataLeadOverMeasurementMillis = metadataLead,
            reason = "FRESH_METADATA_WITH_STALE_READABLE_CONTENT"
        )
    }

    fun staleContentRetryDelayMillis(attempt: Int): Long? =
        staleContentRetryDelaysMillis.getOrNull(attempt - 1)

    fun staleContentRetryAttemptCount(): Int = staleContentRetryDelaysMillis.size

    fun sourceAppRecoveryOffsetsMillis(): LongArray = sourceAppRecoveryOffsetsMillis.copyOf()

    fun listenerRecoveryCooldownDecision(
        nowWallMillis: Long,
        nowElapsedMillis: Long,
        lastRequestedWallMillis: Long,
        lastRequestedElapsedMillis: Long
    ): RecoveryCooldownDecision {
        val elapsedAge = if (
            lastRequestedElapsedMillis > 0L && nowElapsedMillis >= lastRequestedElapsedMillis
        ) {
            nowElapsedMillis - lastRequestedElapsedMillis
        } else {
            null
        }
        val wallAge = if (
            lastRequestedWallMillis > 0L && nowWallMillis >= lastRequestedWallMillis
        ) {
            nowWallMillis - lastRequestedWallMillis
        } else {
            null
        }
        // Elapsed realtime is authoritative within one boot. Wall time is only a reboot fallback.
        // If both clocks moved backwards, the old claim cannot safely govern the new clock epoch.
        val age = elapsedAge ?: wallAge
        val request = age == null || age >= LISTENER_RECOVERY_COOLDOWN_MILLIS
        return RecoveryCooldownDecision(
            requestRecovery = request,
            remainingCooldownMillis = if (request) {
                0L
            } else {
                (LISTENER_RECOVERY_COOLDOWN_MILLIS - checkNotNull(age)).coerceAtLeast(0L)
            },
            ageSinceLastRequestMillis = age
        )
    }

    fun requestStillUsable(requestedAtMillis: Long, nowMillis: Long): Boolean =
        requestedAtMillis > 0L &&
            nowMillis >= requestedAtMillis &&
            nowMillis - requestedAtMillis <= SOURCE_APP_RECOVERY_REQUEST_TTL_MILLIS

    /**
     * Opening the source app is only a bounded observation request. Missing notifications,
     * Binder query failures, and a source app that explicitly reports disconnection do not prove
     * that Android's notification-listener binding is unhealthy.
     */
    fun shouldRequestListenerRecoveryAfterSourceAppWindow(
        confirmedFreshMetadataStaleContent: Boolean,
        sourceExplicitlyUnavailable: Boolean
    ): Boolean = confirmedFreshMetadataStaleContent && !sourceExplicitlyUnavailable

    private fun ineligible(reason: String) = FreshMetadataAssessment(
        eligible = false,
        newestMetadataAtMillis = null,
        metadataAgeMillis = null,
        metadataLeadOverMeasurementMillis = null,
        reason = reason
    )
}
