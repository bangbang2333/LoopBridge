package com.sam.closedloop.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationContentRecoveryPolicyTest {
    @Test
    fun `current notification metadata with stale parsed time is recoverable`() {
        val now = 1_000_000L

        val result = NotificationContentRecoveryPolicy.assessFreshMetadataWithStaleMeasurement(
            rejectionReason = ParsedGlucoseValidator.RejectionReason.MEASUREMENT_TOO_OLD,
            notificationPostTimeMillis = now - 200L,
            notificationWhenMillis = now - 300L,
            measuredAtMillis = now - 51 * 60_000L,
            observedAtMillis = now,
            ongoing = true,
            foregroundService = true
        )

        assertTrue(result.eligible)
        assertEquals("FRESH_METADATA_WITH_STALE_READABLE_CONTENT", result.reason)
        assertEquals(200L, result.metadataAgeMillis)
    }

    @Test
    fun `old notification metadata does not create a reread incident`() {
        val now = 2_000_000L

        val result = NotificationContentRecoveryPolicy.assessFreshMetadataWithStaleMeasurement(
            rejectionReason = ParsedGlucoseValidator.RejectionReason.MEASUREMENT_TOO_OLD,
            notificationPostTimeMillis = now - 5 * 60_000L,
            notificationWhenMillis = 0L,
            measuredAtMillis = now - 30 * 60_000L,
            observedAtMillis = now,
            ongoing = true,
            foregroundService = true
        )

        assertFalse(result.eligible)
        assertEquals("NOTIFICATION_METADATA_NOT_FRESH", result.reason)
    }

    @Test
    fun `fresh metadata must materially lead the stale measurement`() {
        val now = 2_000_000L

        val result = NotificationContentRecoveryPolicy.assessFreshMetadataWithStaleMeasurement(
            rejectionReason = ParsedGlucoseValidator.RejectionReason.MEASUREMENT_TOO_OLD,
            notificationPostTimeMillis = now - 30_000L,
            notificationWhenMillis = 0L,
            measuredAtMillis = now - 45_000L,
            observedAtMillis = now,
            ongoing = true,
            foregroundService = true
        )

        assertFalse(result.eligible)
        assertEquals("METADATA_DOES_NOT_LEAD_STALE_MEASUREMENT", result.reason)
    }

    @Test
    fun `transient alert notification cannot start stale-card rereads`() {
        val now = 2_000_000L

        val result = NotificationContentRecoveryPolicy.assessFreshMetadataWithStaleMeasurement(
            rejectionReason = ParsedGlucoseValidator.RejectionReason.MEASUREMENT_TOO_OLD,
            notificationPostTimeMillis = now,
            notificationWhenMillis = now,
            measuredAtMillis = now - 30 * 60_000L,
            observedAtMillis = now,
            ongoing = false,
            foregroundService = false
        )

        assertFalse(result.eligible)
        assertEquals("NOT_PERSISTENT_SOURCE_CARD", result.reason)
    }

    @Test
    fun `only too-old measurements use stale-content recovery`() {
        val result = NotificationContentRecoveryPolicy.assessFreshMetadataWithStaleMeasurement(
            rejectionReason = ParsedGlucoseValidator.RejectionReason.VALUE_OUT_OF_RANGE,
            notificationPostTimeMillis = 10_000L,
            notificationWhenMillis = 10_000L,
            measuredAtMillis = 1_000L,
            observedAtMillis = 10_000L,
            ongoing = true,
            foregroundService = true
        )

        assertFalse(result.eligible)
        assertEquals("REJECTION_IS_NOT_MEASUREMENT_TOO_OLD", result.reason)
    }

    @Test
    fun `stale-content rereads are bounded`() {
        assertEquals(4, NotificationContentRecoveryPolicy.staleContentRetryAttemptCount())
        assertEquals(500L, NotificationContentRecoveryPolicy.staleContentRetryDelayMillis(1))
        assertEquals(1_500L, NotificationContentRecoveryPolicy.staleContentRetryDelayMillis(2))
        assertEquals(3_500L, NotificationContentRecoveryPolicy.staleContentRetryDelayMillis(3))
        assertEquals(8_000L, NotificationContentRecoveryPolicy.staleContentRetryDelayMillis(4))
        assertNull(NotificationContentRecoveryPolicy.staleContentRetryDelayMillis(5))
    }

    @Test
    fun `source-app recovery scans have a fixed finite schedule`() {
        assertEquals(
            listOf(0L, 1_000L, 3_000L, 6_000L, 12_000L, 25_000L, 45_000L),
            NotificationContentRecoveryPolicy.sourceAppRecoveryOffsetsMillis().toList()
        )
        assertEquals(
            30_000L,
            NotificationContentRecoveryPolicy.SOURCE_APP_RECOVERY_REQUEST_TTL_MILLIS -
                NotificationContentRecoveryPolicy.sourceAppRecoveryOffsetsMillis().last()
        )
    }

    @Test
    fun `listener recovery is suppressed inside cooldown using elapsed time`() {
        val result = NotificationContentRecoveryPolicy.listenerRecoveryCooldownDecision(
            nowWallMillis = 9_000_000L,
            nowElapsedMillis = 500_000L,
            lastRequestedWallMillis = 1_000L,
            lastRequestedElapsedMillis = 450_000L
        )

        assertFalse(result.requestRecovery)
        assertEquals(50_000L, result.ageSinceLastRequestMillis)
        assertTrue(result.remainingCooldownMillis > 0L)
    }

    @Test
    fun `listener recovery is allowed after cooldown and after clock epoch reset`() {
        val afterCooldown = NotificationContentRecoveryPolicy.listenerRecoveryCooldownDecision(
            nowWallMillis = 2_000_000L,
            nowElapsedMillis = 2_000_000L,
            lastRequestedWallMillis = 1L,
            lastRequestedElapsedMillis = 1L
        )
        val clocksReset = NotificationContentRecoveryPolicy.listenerRecoveryCooldownDecision(
            nowWallMillis = 100L,
            nowElapsedMillis = 100L,
            lastRequestedWallMillis = 1_000L,
            lastRequestedElapsedMillis = 1_000L
        )

        assertTrue(afterCooldown.requestRecovery)
        assertTrue(clocksReset.requestRecovery)
    }

    @Test
    fun `source-app request has a strict wall-clock lifetime`() {
        val requestedAt = 1_000_000L

        assertTrue(
            NotificationContentRecoveryPolicy.requestStillUsable(
                requestedAt,
                requestedAt + NotificationContentRecoveryPolicy
                    .SOURCE_APP_RECOVERY_REQUEST_TTL_MILLIS
            )
        )
        assertFalse(
            NotificationContentRecoveryPolicy.requestStillUsable(
                requestedAt,
                requestedAt + NotificationContentRecoveryPolicy
                    .SOURCE_APP_RECOVERY_REQUEST_TTL_MILLIS + 1L
            )
        )
        assertFalse(NotificationContentRecoveryPolicy.requestStillUsable(requestedAt, requestedAt - 1L))
    }

    @Test
    fun `source-app exhaustion only recovers listener for confirmed stale-content contradiction`() {
        assertFalse(
            NotificationContentRecoveryPolicy.shouldRequestListenerRecoveryAfterSourceAppWindow(
                confirmedFreshMetadataStaleContent = false,
                sourceExplicitlyUnavailable = false
            )
        )
        assertFalse(
            NotificationContentRecoveryPolicy.shouldRequestListenerRecoveryAfterSourceAppWindow(
                confirmedFreshMetadataStaleContent = true,
                sourceExplicitlyUnavailable = true
            )
        )
        assertTrue(
            NotificationContentRecoveryPolicy.shouldRequestListenerRecoveryAfterSourceAppWindow(
                confirmedFreshMetadataStaleContent = true,
                sourceExplicitlyUnavailable = false
            )
        )
    }
}
