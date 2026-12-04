package com.sam.closedloop.aaps

import com.sam.closedloop.notification.GlucoseNotification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AapsDispatchContractTest {
    @Test
    fun compatibleAapsActionsKeepInternationalAndChinaChannels() {
        assertEquals(
            listOf(
                "info.nightscout.androidaps.action.OTTAI_APP",
                "cn.diyaps.sharing.OT_APP"
            ),
            AapsDispatchContract.COMPATIBLE_ACTIONS
        )
    }

    @Test
    fun failedRequiredDispatchRemainsRetryable() {
        assertFalse(
            AapsDispatchContract.isProcessingTerminal(
                dispatchRequired = true,
                broadcastSubmitted = false
            )
        )
    }

    @Test
    fun submittedOrIntentionallySkippedDispatchIsTerminal() {
        assertTrue(
            AapsDispatchContract.isProcessingTerminal(
                dispatchRequired = true,
                broadcastSubmitted = true
            )
        )
        assertTrue(
            AapsDispatchContract.isProcessingTerminal(
                dispatchRequired = false,
                broadcastSubmitted = false
            )
        )
    }

    @Test
    fun policyBlockIsTerminalButNotReportedAsSubmitted() {
        assertTrue(AapsDispatchResult.BLOCKED_BY_POLICY.processingTerminal)
        assertTrue(AapsDispatchResult.DISABLED_BY_USER.processingTerminal)
        assertTrue(AapsDispatchResult.SOURCE_SUPERSEDED.processingTerminal)
        assertTrue(AapsDispatchResult.SKIPPED_INVALID.processingTerminal)
        assertFalse(AapsDispatchResult.RETRYABLE_FAILURE.processingTerminal)
        assertFalse(AapsDispatchResult.BLOCKED_BY_POLICY == AapsDispatchResult.SUBMITTED)
        assertFalse(AapsDispatchResult.SOURCE_SUPERSEDED == AapsDispatchResult.SUBMITTED)
    }

    @Test
    fun arrowsKeepAapsDirectionContract() {
        assertEquals("Flat", AapsDispatchContract.directionForArrow("→"))
        assertEquals("FortyFiveUp", AapsDispatchContract.directionForArrow("↗"))
        assertEquals("SingleUp", AapsDispatchContract.directionForArrow("↑"))
        assertEquals("FortyFiveDown", AapsDispatchContract.directionForArrow("↘"))
        assertEquals("SingleDown", AapsDispatchContract.directionForArrow("↓"))
        assertEquals("NONE", AapsDispatchContract.directionForArrow(null))
    }

    @Test
    fun freshInstallDefaultsAapsBroadcastOff() {
        assertFalse(
            AapsEnablementPolicy.defaultEnabled(
                firstInstallTime = 1_000L,
                lastUpdateTime = 1_000L
            )
        )
    }

    @Test
    fun upgradePreservesLegacyDefaultEnabledRoute() {
        assertTrue(
            AapsEnablementPolicy.defaultEnabled(
                firstInstallTime = 1_000L,
                lastUpdateTime = 2_000L
            )
        )
    }

    @Test
    fun payloadCacheKeyTracksEffectiveSgvAndDirectionOnTheWire() {
        val base = GlucoseNotification(
            rawTitle = "CGM",
            rawText = null,
            valueText = "10.0",
            arrowText = "→",
            glucoseTimeText = null,
            sourcePackage = "com.ottai.tag",
            postTimeMillis = 1_777_777_700_000L,
            readAtMillis = 1_777_777_700_100L
        )
        val corrected = base.copy(correctionApplied = true, correctionOffsetMmolL = 0.1)
        val trendRevision = base.copy(arrowText = "↗")

        val basePayload = requireNotNull(AapsBroadcastSender.payloadForAudit(base))
        val correctedPayload = requireNotNull(AapsBroadcastSender.payloadForAudit(corrected))
        val trendPayload = requireNotNull(AapsBroadcastSender.payloadForAudit(trendRevision))

        assertNotEquals(basePayload.cacheKey, correctedPayload.cacheKey)
        assertNotEquals(basePayload.cacheKey, trendPayload.cacheKey)
        assertTrue(basePayload.cacheKey.endsWith("|180|Flat"))
        assertTrue(correctedPayload.cacheKey.endsWith("|182|Flat"))
        assertTrue(trendPayload.cacheKey.endsWith("|180|FortyFiveUp"))
    }
}
