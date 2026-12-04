package com.sam.closedloop.aaps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AapsPerSourceDedupPolicyTest {
    private val sourceA = "com.ottai.tag"
    private val sourceB = "com.sisensing.sisensingcgm"
    private val measuredAt = 1_777_777_700_000L
    private val sourceAKey = "$sourceA|$measuredAt|180|Flat"
    private val sourceBKey = "$sourceB|${measuredAt + 300_000L}|181|SingleUp"

    @Test
    fun sourceScopedKeysRemainDistinctAcrossSourceSwitches() {
        val sourceAState = AapsPerSourceDedupPolicy.stateKey(sourceA)
        val sourceBState = AapsPerSourceDedupPolicy.stateKey(sourceB)

        assertNotEquals(sourceAState, sourceBState)
        assertTrue(
            AapsPerSourceDedupPolicy.isDuplicate(
                lastSentKey = sourceAKey,
                payloadCacheKey = sourceAKey
            )
        )
        assertFalse(
            AapsPerSourceDedupPolicy.isDuplicate(
                lastSentKey = sourceBKey,
                payloadCacheKey = sourceAKey
            )
        )
    }

    @Test
    fun returningToSourceAUsesItsOwnLastSentKeyEvenWhenGlobalKeyBelongsToB() {
        val resolution = AapsPerSourceDedupPolicy.resolve(
            sourcePackage = sourceA,
            existingPerSourceKey = sourceAKey,
            legacyPerSourcePreference = null,
            legacyGlobalKey = sourceBKey,
            legacyLastSentTimestamp = -1L,
            notificationPostTimeMillis = measuredAt,
            payloadCacheKey = sourceAKey,
            legacyRawCacheKey = "$measuredAt|180",
            legacyEffectiveCacheKey = "$measuredAt|180"
        )

        assertEquals(AapsDedupMigrationKind.NONE, resolution.migrationKind)
        assertEquals(sourceAKey, resolution.lastSentKey)
        assertTrue(AapsPerSourceDedupPolicy.isDuplicate(resolution.lastSentKey, sourceAKey))
    }

    @Test
    fun sameMeasurementRevisionCanSendWhenPayloadCacheKeyChanges() {
        val correctedKey = "$sourceA|$measuredAt|181|Flat"
        val trendOnlyRevisionKey = "$sourceA|$measuredAt|180|FortyFiveUp"

        assertFalse(AapsPerSourceDedupPolicy.isDuplicate(sourceAKey, correctedKey))
        assertFalse(AapsPerSourceDedupPolicy.isDuplicate(sourceAKey, trendOnlyRevisionKey))
        assertTrue(AapsPerSourceDedupPolicy.isDuplicate(correctedKey, correctedKey))
    }

    @Test
    fun partialDualActionProgressRetriesOnlyTheMissingAction() {
        val internationalStateKey = AapsPerSourceDedupPolicy.actionStateKey(
            sourceA,
            AapsDispatchContract.INTERNATIONAL_ACTION
        )
        val chinaStateKey = AapsPerSourceDedupPolicy.actionStateKey(
            sourceA,
            AapsDispatchContract.CHINA_ACTION
        )
        val previousPayloadKey = "$sourceA|${measuredAt - 300_000L}|175|Flat"
        val actionProgress = AapsDispatchContract.COMPATIBLE_ACTIONS.associateWith {
            previousPayloadKey
        }.toMutableMap()
        val firstAttemptSubmitted = mutableListOf<String>()
        for (action in AapsDispatchContract.COMPATIBLE_ACTIONS) {
            if (action == AapsDispatchContract.CHINA_ACTION) break // second sendBroadcast fails
            firstAttemptSubmitted += action
            actionProgress[action] = sourceAKey // persisted immediately after first returns
        }
        val actionsRequiredOnRetry = AapsDispatchContract.COMPATIBLE_ACTIONS.filter { action ->
            !AapsPerSourceDedupPolicy.isDuplicate(actionProgress[action], sourceAKey)
        }

        assertNotEquals(internationalStateKey, chinaStateKey)
        assertEquals(listOf(AapsDispatchContract.INTERNATIONAL_ACTION), firstAttemptSubmitted)
        assertEquals(listOf(AapsDispatchContract.CHINA_ACTION), actionsRequiredOnRetry)
    }

    @Test
    fun sourceQualifiedGlobalKeyMigratesWithoutResendingCurrentRecord() {
        val resolution = AapsPerSourceDedupPolicy.resolve(
            sourcePackage = sourceA,
            existingPerSourceKey = null,
            legacyPerSourcePreference = null,
            legacyGlobalKey = sourceAKey,
            legacyLastSentTimestamp = -1L,
            notificationPostTimeMillis = measuredAt,
            payloadCacheKey = sourceAKey,
            legacyRawCacheKey = "$measuredAt|180",
            legacyEffectiveCacheKey = "$measuredAt|180"
        )

        assertEquals(AapsDedupMigrationKind.GLOBAL_SOURCE_KEY, resolution.migrationKind)
        assertEquals(sourceAKey, resolution.lastSentKey)
        assertTrue(AapsPerSourceDedupPolicy.isDuplicate(resolution.lastSentKey, sourceAKey))
        assertEquals(
            2,
            AapsPerSourceDedupPolicy.completedActionStateValues(sourceA, sourceAKey).size
        )
        assertTrue(
            AapsPerSourceDedupPolicy.completedActionStateValues(sourceA, sourceAKey)
                .values.all { it == sourceAKey }
        )
    }

    @Test
    fun aGlobalKeyFromAnotherSourceCannotSuppressCurrentSource() {
        val resolution = AapsPerSourceDedupPolicy.resolve(
            sourcePackage = sourceA,
            existingPerSourceKey = null,
            legacyPerSourcePreference = null,
            legacyGlobalKey = sourceBKey,
            legacyLastSentTimestamp = -1L,
            notificationPostTimeMillis = measuredAt,
            payloadCacheKey = sourceAKey,
            legacyRawCacheKey = "$measuredAt|180",
            legacyEffectiveCacheKey = "$measuredAt|180"
        )

        assertEquals(AapsDedupMigrationKind.NONE, resolution.migrationKind)
        assertNull(resolution.lastSentKey)
    }

    @Test
    fun originalSourceLessCacheKeyStillMigratesOnlyForSiSensingQ() {
        val legacySource = "com.sisensing.eco"
        val legacyRawKey = "$measuredAt|180"
        val payloadKey = "$legacySource|$measuredAt|180|Flat"
        val legacyResolution = AapsPerSourceDedupPolicy.resolve(
            sourcePackage = legacySource,
            existingPerSourceKey = null,
            legacyPerSourcePreference = null,
            legacyGlobalKey = legacyRawKey,
            legacyLastSentTimestamp = -1L,
            notificationPostTimeMillis = measuredAt,
            payloadCacheKey = payloadKey,
            legacyRawCacheKey = legacyRawKey,
            legacyEffectiveCacheKey = legacyRawKey
        )
        val otherSourceResolution = AapsPerSourceDedupPolicy.resolve(
            sourcePackage = sourceA,
            existingPerSourceKey = null,
            legacyPerSourcePreference = null,
            legacyGlobalKey = legacyRawKey,
            legacyLastSentTimestamp = -1L,
            notificationPostTimeMillis = measuredAt,
            payloadCacheKey = sourceAKey,
            legacyRawCacheKey = legacyRawKey,
            legacyEffectiveCacheKey = legacyRawKey
        )

        assertEquals(AapsDedupMigrationKind.GLOBAL_LEGACY_KEY, legacyResolution.migrationKind)
        assertEquals(payloadKey, legacyResolution.lastSentKey)
        assertEquals(AapsDedupMigrationKind.NONE, otherSourceResolution.migrationKind)
        assertNull(otherSourceResolution.lastSentKey)
    }

    @Test
    fun originalTimestampCacheStillPreventsImmediateUpgradeResend() {
        val legacySource = "com.sisensing.eco"
        val payloadKey = "$legacySource|$measuredAt|180|Flat"
        val resolution = AapsPerSourceDedupPolicy.resolve(
            sourcePackage = legacySource,
            existingPerSourceKey = null,
            legacyPerSourcePreference = null,
            legacyGlobalKey = null,
            legacyLastSentTimestamp = 123_456L,
            notificationPostTimeMillis = 123_456L,
            payloadCacheKey = payloadKey,
            legacyRawCacheKey = "$measuredAt|180",
            legacyEffectiveCacheKey = "$measuredAt|180"
        )

        assertEquals(AapsDedupMigrationKind.LEGACY_TIMESTAMP, resolution.migrationKind)
        assertEquals(payloadKey, resolution.lastSentKey)
    }

    @Test
    fun perSourcePreferenceMirrorCanRecoverMissingDatabaseRow() {
        val resolution = AapsPerSourceDedupPolicy.resolve(
            sourcePackage = sourceA,
            existingPerSourceKey = null,
            legacyPerSourcePreference = sourceAKey,
            legacyGlobalKey = sourceBKey,
            legacyLastSentTimestamp = -1L,
            notificationPostTimeMillis = measuredAt,
            payloadCacheKey = sourceAKey,
            legacyRawCacheKey = "$measuredAt|180",
            legacyEffectiveCacheKey = "$measuredAt|180"
        )

        assertEquals(AapsDedupMigrationKind.PER_SOURCE_PREFERENCE, resolution.migrationKind)
        assertEquals(sourceAKey, resolution.lastSentKey)
    }

    @Test
    fun oldSourceQualifiedRawKeyMigratesToWirePayloadKeyWithoutUpgradeResend() {
        val legacyV1Key = "$sourceA|$measuredAt|180"
        val resolution = AapsPerSourceDedupPolicy.resolve(
            sourcePackage = sourceA,
            existingPerSourceKey = null,
            legacyPerSourcePreference = null,
            legacyGlobalKey = legacyV1Key,
            legacyLastSentTimestamp = -1L,
            notificationPostTimeMillis = measuredAt,
            payloadCacheKey = sourceAKey,
            legacyRawCacheKey = "$measuredAt|180",
            legacyEffectiveCacheKey = "$measuredAt|180"
        )

        assertEquals(AapsDedupMigrationKind.GLOBAL_LEGACY_PAYLOAD_KEY, resolution.migrationKind)
        assertEquals(sourceAKey, resolution.lastSentKey)
        assertTrue(AapsPerSourceDedupPolicy.isDuplicate(resolution.lastSentKey, sourceAKey))
    }

    @Test
    fun sourceSubmissionTimeRejectsOlderButAllowsSameMeasurementRevision() {
        assertEquals(
            AapsMonotonicDecision.REJECT_OLDER,
            AapsPerSourceDedupPolicy.monotonicDecision(
                lastSubmittedMeasuredAt = measuredAt,
                incomingMeasuredAt = measuredAt - 300_000L
            )
        )
        assertEquals(
            AapsMonotonicDecision.ACCEPT_SAME_MEASUREMENT_REVISION,
            AapsPerSourceDedupPolicy.monotonicDecision(
                lastSubmittedMeasuredAt = measuredAt,
                incomingMeasuredAt = measuredAt
            )
        )
        assertEquals(
            AapsMonotonicDecision.ACCEPT_NEWER,
            AapsPerSourceDedupPolicy.monotonicDecision(
                lastSubmittedMeasuredAt = measuredAt,
                incomingMeasuredAt = measuredAt + 300_000L
            )
        )
    }

    @Test
    fun measuredAtCanMigrateFromBothOldAndFullPayloadCacheKeys() {
        assertEquals(
            measuredAt,
            AapsPerSourceDedupPolicy.measuredAtFromCacheKey(
                sourcePackage = sourceA,
                cacheKey = "$sourceA|$measuredAt|180"
            )
        )
        assertEquals(
            measuredAt,
            AapsPerSourceDedupPolicy.measuredAtFromCacheKey(
                sourcePackage = sourceA,
                cacheKey = sourceAKey
            )
        )
        assertNull(
            AapsPerSourceDedupPolicy.measuredAtFromCacheKey(
                sourcePackage = sourceA,
                cacheKey = sourceBKey
            )
        )
    }

    @Test
    fun actionSubmissionStopsWhenSelectedSourceHasChanged() {
        assertEquals(
            AapsSourceContinuityDecision.CURRENT,
            AapsPerSourceDedupPolicy.sourceContinuityDecision(
                payloadSourcePackage = sourceA,
                selectedSourcePackage = sourceA
            )
        )
        assertEquals(
            AapsSourceContinuityDecision.SOURCE_SUPERSEDED,
            AapsPerSourceDedupPolicy.sourceContinuityDecision(
                payloadSourcePackage = sourceA,
                selectedSourcePackage = sourceB
            )
        )
        assertEquals(
            AapsSourceContinuityDecision.SOURCE_AUTHORITY_UNAVAILABLE,
            AapsPerSourceDedupPolicy.sourceContinuityDecision(
                payloadSourcePackage = sourceA,
                selectedSourcePackage = null
            )
        )
    }
}
