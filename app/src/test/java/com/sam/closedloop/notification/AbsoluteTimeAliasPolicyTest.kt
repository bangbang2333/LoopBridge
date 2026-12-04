package com.sam.closedloop.notification

import com.sam.closedloop.data.GlucoseSourceStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AbsoluteTimeAliasPolicyTest {
    @Test
    fun `yesterday 0845 canonical then today 0850 bare time is held`() {
        val decision = decide(
            token = TOKEN_A,
            inferred = TODAY_08_50,
            observed = TODAY_09_00,
            previous = YESTERDAY_08_45,
            generation = 7L
        )

        assertTrue(decision.hold)
        assertEquals(
            AbsoluteTimeAliasPolicy.Outcome.HOLD_FIRST_CANDIDATE,
            decision.outcome
        )
        assertEquals(TODAY_08_50, decision.nextBaseline?.inferredMeasuredAtMillis)
        assertEquals(KEY_A, decision.nextBaseline?.notificationKeySha256)
        assertEquals(TODAY_09_00, decision.nextBaseline?.baselineObservedAtMillis)
        assertEquals(YESTERDAY_08_45, decision.nextBaseline?.previousCanonicalMeasuredAtMillis)
        assertEquals(7L, decision.nextBaseline?.connectionGeneration)
    }

    @Test
    fun `same measurement token remains held`() {
        val first = firstBaseline()
        val repeated = decide(
            token = TOKEN_A,
            inferred = TODAY_08_50,
            observed = TODAY_09_01,
            previous = YESTERDAY_08_45,
            generation = 7L,
            baseline = first
        )

        assertTrue(repeated.hold)
        assertEquals(
            AbsoluteTimeAliasPolicy.Outcome.HOLD_SAME_CANDIDATE,
            repeated.outcome
        )
        assertEquals(first, repeated.nextBaseline)
    }

    @Test
    fun `different 0855 token advancing five minutes confirms same generation`() {
        val confirmed = decide(
            token = TOKEN_B,
            inferred = TODAY_08_55,
            observed = TODAY_09_02,
            previous = YESTERDAY_08_45,
            generation = 7L,
            baseline = firstBaseline()
        )

        assertFalse(confirmed.hold)
        assertEquals(
            AbsoluteTimeAliasPolicy.Outcome.ALLOW_AFTER_CONFIRMATION,
            confirmed.outcome
        )
        assertEquals(5 * MINUTE, confirmed.confirmationAdvanceMillis)
        assertNull(confirmed.nextBaseline)
    }

    @Test
    fun `two different stale cards in the same scan cannot confirm each other`() {
        val sameBatch = decide(
            token = TOKEN_B,
            notificationKey = KEY_A,
            inferred = TODAY_08_55,
            observed = TODAY_09_00 + 1_000L,
            previous = YESTERDAY_08_45,
            generation = 7L,
            baseline = firstBaseline()
        )

        assertTrue(sameBatch.hold)
        assertEquals(
            AbsoluteTimeAliasPolicy.Outcome.HOLD_OBSERVATION_INTERVAL_TOO_SHORT,
            sameBatch.outcome
        )
        assertEquals(TODAY_09_00 + 1_000L, sameBatch.nextBaseline?.baselineObservedAtMillis)
    }

    @Test
    fun `notification identity change replaces baseline and cannot confirm`() {
        val changedKey = decide(
            token = TOKEN_B,
            notificationKey = KEY_B,
            inferred = TODAY_08_55,
            observed = TODAY_09_02,
            previous = YESTERDAY_08_45,
            generation = 7L,
            baseline = firstBaseline()
        )

        assertTrue(changedKey.hold)
        assertEquals(
            AbsoluteTimeAliasPolicy.Outcome.HOLD_NOTIFICATION_IDENTITY_CHANGED,
            changedKey.outcome
        )
        assertEquals(KEY_B, changedKey.nextBaseline?.notificationKeySha256)
    }

    @Test
    fun `connection generation reset replaces baseline and holds`() {
        val reset = decide(
            token = TOKEN_B,
            inferred = TODAY_08_55,
            observed = TODAY_09_02,
            previous = YESTERDAY_08_45,
            generation = 8L,
            baseline = firstBaseline()
        )

        assertTrue(reset.hold)
        assertEquals(
            AbsoluteTimeAliasPolicy.Outcome.HOLD_GENERATION_CHANGED,
            reset.outcome
        )
        assertEquals(8L, reset.nextBaseline?.connectionGeneration)
        assertEquals(TOKEN_B, reset.nextBaseline?.measurementTokenSha256)
    }

    @Test
    fun `non-forward and over-fifteen-minute candidates replace baseline and hold`() {
        val nonForward = decide(
            token = TOKEN_B,
            inferred = TODAY_08_50,
            observed = TODAY_09_02,
            previous = YESTERDAY_08_45,
            generation = 7L,
            baseline = firstBaseline()
        )
        val tooLarge = decide(
            token = TOKEN_C,
            inferred = TODAY_08_50 + 16 * MINUTE,
            observed = TODAY_09_20,
            previous = YESTERDAY_08_45,
            generation = 7L,
            baseline = firstBaseline()
        )

        assertEquals(
            AbsoluteTimeAliasPolicy.Outcome.HOLD_REPLACED_NON_FORWARD,
            nonForward.outcome
        )
        assertTrue(nonForward.hold)
        assertEquals(
            AbsoluteTimeAliasPolicy.Outcome.HOLD_REPLACED_ADVANCE_TOO_LARGE,
            tooLarge.outcome
        )
        assertTrue(tooLarge.hold)
        assertEquals(TODAY_08_50 + 16 * MINUTE, tooLarge.nextBaseline?.inferredMeasuredAtMillis)
    }

    @Test
    fun `short canonical gap allows absolute but five-minute relative still holds`() {
        val shortGap = decide(
            token = TOKEN_A,
            inferred = TODAY_08_50,
            observed = TODAY_09_00,
            previous = TODAY_08_45,
            generation = 7L
        )
        val relative = decide(
            token = TOKEN_A,
            inferred = TODAY_08_59,
            observed = TODAY_09_00,
            previous = TODAY_08_55,
            generation = 7L,
            measurementTimeKind = AbsoluteTimeAliasPolicy.MeasurementTimeKind.RELATIVE
        )

        assertFalse(shortGap.hold)
        assertEquals(AbsoluteTimeAliasPolicy.Outcome.ALLOW_SHORT_GAP, shortGap.outcome)
        assertTrue(relative.hold)
        assertEquals(
            AbsoluteTimeAliasPolicy.Outcome.HOLD_FIRST_CANDIDATE,
            relative.outcome
        )
    }

    @Test
    fun `twenty-minute relative interruption holds then a true next token confirms`() {
        val previous = TODAY_09_00 - 20 * MINUTE
        val first = decide(
            token = TOKEN_A,
            inferred = TODAY_08_50,
            observed = TODAY_09_00,
            previous = previous,
            generation = 7L,
            measurementTimeKind = AbsoluteTimeAliasPolicy.MeasurementTimeKind.RELATIVE
        )
        val next = decide(
            token = TOKEN_B,
            inferred = TODAY_08_55,
            observed = TODAY_09_02,
            previous = previous,
            generation = 7L,
            baseline = first.nextBaseline,
            measurementTimeKind = AbsoluteTimeAliasPolicy.MeasurementTimeKind.RELATIVE
        )

        assertTrue(first.hold)
        assertEquals(20 * MINUTE, first.longGapMillis)
        assertFalse(next.hold)
        assertEquals(AbsoluteTimeAliasPolicy.Outcome.ALLOW_AFTER_CONFIRMATION, next.outcome)
        assertEquals(TODAY_08_55, next.nextBaseline?.previousCanonicalMeasuredAtMillis)
    }

    @Test
    fun `rolling relative readings advance continuity baseline and each next slot is allowed`() {
        val first = decide(
            token = TOKEN_A,
            inferred = TODAY_08_50,
            observed = TODAY_09_00,
            previous = TODAY_08_45,
            generation = 7L,
            measurementTimeKind = AbsoluteTimeAliasPolicy.MeasurementTimeKind.RELATIVE
        )
        val second = decide(
            token = TOKEN_B,
            inferred = TODAY_08_55,
            observed = TODAY_09_02,
            previous = TODAY_08_45,
            generation = 7L,
            baseline = first.nextBaseline,
            measurementTimeKind = AbsoluteTimeAliasPolicy.MeasurementTimeKind.RELATIVE
        )
        val third = decide(
            token = TOKEN_C,
            inferred = TODAY_09_00,
            observed = TODAY_09_20,
            previous = TODAY_08_55,
            generation = 7L,
            baseline = second.nextBaseline,
            measurementTimeKind = AbsoluteTimeAliasPolicy.MeasurementTimeKind.RELATIVE
        )

        assertTrue(first.hold)
        assertFalse(second.hold)
        assertEquals(TODAY_08_55, second.nextBaseline?.previousCanonicalMeasuredAtMillis)
        assertFalse(third.hold)
        assertEquals(TODAY_09_00, third.nextBaseline?.previousCanonicalMeasuredAtMillis)
    }

    @Test
    fun `relative confirmation whose canonical save did not advance is held on mismatch`() {
        val first = decide(
            token = TOKEN_A,
            inferred = TODAY_08_50,
            observed = TODAY_09_00,
            previous = TODAY_08_45,
            generation = 7L,
            measurementTimeKind = AbsoluteTimeAliasPolicy.MeasurementTimeKind.RELATIVE
        )
        val allowedButNotSaved = decide(
            token = TOKEN_B,
            inferred = TODAY_08_55,
            observed = TODAY_09_02,
            previous = TODAY_08_45,
            generation = 7L,
            baseline = first.nextBaseline,
            measurementTimeKind = AbsoluteTimeAliasPolicy.MeasurementTimeKind.RELATIVE
        )
        val afterFailedSave = decide(
            token = TOKEN_C,
            inferred = TODAY_09_00,
            observed = TODAY_09_20,
            previous = TODAY_08_45,
            generation = 7L,
            baseline = allowedButNotSaved.nextBaseline,
            measurementTimeKind = AbsoluteTimeAliasPolicy.MeasurementTimeKind.RELATIVE
        )

        assertFalse(allowedButNotSaved.hold)
        assertTrue(afterFailedSave.hold)
        assertEquals(
            AbsoluteTimeAliasPolicy.Outcome.HOLD_CANONICAL_CHANGED,
            afterFailedSave.outcome
        )
    }

    @Test
    fun `negative canonical gap from wall-clock rollback is held`() {
        val decision = decide(
            token = TOKEN_A,
            inferred = TODAY_08_50,
            observed = TODAY_09_00,
            previous = TODAY_09_01,
            generation = 7L
        )

        assertTrue(decision.hold)
        assertEquals(
            AbsoluteTimeAliasPolicy.Outcome.HOLD_FIRST_CANDIDATE,
            decision.outcome
        )
        assertEquals(-MINUTE, decision.longGapMillis)
    }

    @Test
    fun `relative stale body cannot become fresh only because post time moved`() {
        val first = decide(
            token = TOKEN_A,
            inferred = TODAY_08_50,
            observed = TODAY_09_00,
            previous = YESTERDAY_08_45,
            generation = 7L,
            measurementTimeKind = AbsoluteTimeAliasPolicy.MeasurementTimeKind.RELATIVE
        )
        val freshPostTimeSameBody = decide(
            token = TOKEN_A,
            inferred = TODAY_08_55,
            observed = TODAY_09_02,
            previous = YESTERDAY_08_45,
            generation = 7L,
            baseline = first.nextBaseline,
            measurementTimeKind = AbsoluteTimeAliasPolicy.MeasurementTimeKind.RELATIVE
        )

        assertTrue(first.hold)
        assertEquals(AbsoluteTimeAliasPolicy.Outcome.HOLD_FIRST_CANDIDATE, first.outcome)
        assertTrue(freshPostTimeSameBody.hold)
        assertEquals(
            AbsoluteTimeAliasPolicy.Outcome.HOLD_SAME_CANDIDATE,
            freshPostTimeSameBody.outcome
        )
    }

    @Test
    fun `relative long-gap reading needs a different advancing body token`() {
        val first = decide(
            token = TOKEN_A,
            inferred = TODAY_08_50,
            observed = TODAY_09_00,
            previous = YESTERDAY_08_45,
            generation = 7L,
            measurementTimeKind = AbsoluteTimeAliasPolicy.MeasurementTimeKind.RELATIVE
        )
        val next = decide(
            token = TOKEN_B,
            inferred = TODAY_08_55,
            observed = TODAY_09_02,
            previous = YESTERDAY_08_45,
            generation = 7L,
            baseline = first.nextBaseline,
            measurementTimeKind = AbsoluteTimeAliasPolicy.MeasurementTimeKind.RELATIVE
        )

        assertTrue(first.hold)
        assertFalse(next.hold)
        assertEquals(AbsoluteTimeAliasPolicy.Outcome.ALLOW_AFTER_CONFIRMATION, next.outcome)
    }

    @Test
    fun `first relative source also holds until the next advancing slot`() {
        val first = decide(
            token = TOKEN_A,
            inferred = TODAY_08_50,
            observed = TODAY_09_00,
            previous = null,
            generation = 7L,
            measurementTimeKind = AbsoluteTimeAliasPolicy.MeasurementTimeKind.RELATIVE
        )
        val next = decide(
            token = TOKEN_B,
            inferred = TODAY_08_55,
            observed = TODAY_09_02,
            previous = null,
            generation = 7L,
            baseline = first.nextBaseline,
            measurementTimeKind = AbsoluteTimeAliasPolicy.MeasurementTimeKind.RELATIVE
        )

        assertTrue(first.hold)
        assertFalse(next.hold)
        assertEquals(AbsoluteTimeAliasPolicy.Outcome.ALLOW_AFTER_CONFIRMATION, next.outcome)
    }

    @Test
    fun `first source bare time holds then same holds and next five-minute slot confirms`() {
        val first = decide(
            token = TOKEN_A,
            inferred = TODAY_08_50,
            observed = TODAY_09_00,
            previous = null,
            generation = 7L
        )
        val same = decide(
            token = TOKEN_A,
            inferred = TODAY_08_50,
            observed = TODAY_09_01,
            previous = null,
            generation = 7L,
            baseline = first.nextBaseline
        )
        val next = decide(
            token = TOKEN_B,
            inferred = TODAY_08_55,
            observed = TODAY_09_02,
            previous = null,
            generation = 7L,
            baseline = first.nextBaseline
        )

        assertTrue(first.hold)
        assertEquals(
            AbsoluteTimeAliasPolicy.Outcome.HOLD_FIRST_CANDIDATE,
            first.outcome
        )
        assertNull(first.nextBaseline?.previousCanonicalMeasuredAtMillis)
        assertTrue(same.hold)
        assertEquals(AbsoluteTimeAliasPolicy.Outcome.HOLD_SAME_CANDIDATE, same.outcome)
        assertFalse(next.hold)
        assertEquals(AbsoluteTimeAliasPolicy.Outcome.ALLOW_AFTER_CONFIRMATION, next.outcome)
    }

    @Test
    fun `time kind uses classifier field and ignores unrelated raw relative words`() {
        val contentContainingYesterday = "昨天 08:50 当前血糖 6.1 mmol/L"
        val resolverOutputForContentContainingYesterday =
            GlucoseTimeText.extractDistinct(contentContainingYesterday, allowRelative = false)
                .single()
        val unrelatedRawRegion = "连接状态 5 分钟前 | 当前血糖 08:50"
        assertTrue(GlucoseTimeText.containsRelative(unrelatedRawRegion))
        assertEquals(
            AbsoluteTimeAliasPolicy.MeasurementTimeKind.ABSOLUTE_HH_MM,
            AbsoluteTimeAliasPolicy.measurementTimeKind("08:50")
        )
        assertEquals(
            AbsoluteTimeAliasPolicy.MeasurementTimeKind.RELATIVE,
            AbsoluteTimeAliasPolicy.measurementTimeKind("5 分钟前")
        )
        assertEquals(
            AbsoluteTimeAliasPolicy.MeasurementTimeKind.ABSOLUTE_HH_MM,
            AbsoluteTimeAliasPolicy.measurementTimeKind(
                resolverOutputForContentContainingYesterday
            )
        )
    }

    @Test
    fun `measurement identity is deterministic sha256 and changes with next minute`() {
        val first = AbsoluteTimeAliasGuardStore.measurementTokenSha256(
            "com.example.cgm", "08:50", 6.1, "→"
        )
        val repeated = AbsoluteTimeAliasGuardStore.measurementTokenSha256(
            "com.example.cgm", "08:50", 6.1, "→"
        )
        val next = AbsoluteTimeAliasGuardStore.measurementTokenSha256(
            "com.example.cgm", "08:55", 6.1, "→"
        )

        assertTrue(Regex("^[0-9a-f]{64}$").matches(first))
        assertEquals(first, repeated)
        assertNotEquals(first, next)
    }

    @Test
    fun `second generation microtech identity includes each minute without changing other cadences`() {
        val kind = AbsoluteTimeAliasPolicy.MeasurementTimeKind.RELATIVE
        val firstMicrotechMinute = AbsoluteTimeAliasGuardStore.measurementIdentityMinute(
            GlucoseSourceStore.MICROTECH_PACKAGE,
            kind,
            TODAY_09_00
        )
        val nextMicrotechMinute = AbsoluteTimeAliasGuardStore.measurementIdentityMinute(
            GlucoseSourceStore.MICROTECH_PACKAGE,
            kind,
            TODAY_09_01
        )
        val sannuoMinute = AbsoluteTimeAliasGuardStore.measurementIdentityMinute(
            GlucoseSourceStore.SANNUO_PACKAGE,
            kind,
            TODAY_09_00
        )
        val firstGenerationMicrotechMinute =
            AbsoluteTimeAliasGuardStore.measurementIdentityMinute(
                GlucoseSourceStore.MICROTECH_DONGTAI_PACKAGE,
                kind,
                TODAY_09_00
            )

        val firstMicrotechToken = AbsoluteTimeAliasGuardStore.measurementTokenSha256(
            GlucoseSourceStore.MICROTECH_PACKAGE,
            "1 分钟前",
            5.4,
            null,
            firstMicrotechMinute
        )
        val nextMicrotechToken = AbsoluteTimeAliasGuardStore.measurementTokenSha256(
            GlucoseSourceStore.MICROTECH_PACKAGE,
            "1 分钟前",
            5.4,
            null,
            nextMicrotechMinute
        )

        assertNotEquals(firstMicrotechMinute, nextMicrotechMinute)
        assertNotEquals(firstMicrotechToken, nextMicrotechToken)
        assertNull(sannuoMinute)
        assertNull(firstGenerationMicrotechMinute)
        assertEquals(
            0L,
            AbsoluteTimeAliasGuardStore.minimumConfirmationObservationSeparationMillis(
                GlucoseSourceStore.MICROTECH_PACKAGE,
                kind
            )
        )
        assertEquals(
            AbsoluteTimeAliasPolicy.MIN_CONFIRMATION_OBSERVATION_SEPARATION_MILLIS,
            AbsoluteTimeAliasGuardStore.minimumConfirmationObservationSeparationMillis(
                GlucoseSourceStore.SANNUO_PACKAGE,
                kind
            )
        )
        assertEquals(
            AbsoluteTimeAliasPolicy.MIN_CONFIRMATION_OBSERVATION_SEPARATION_MILLIS,
            AbsoluteTimeAliasGuardStore.minimumConfirmationObservationSeparationMillis(
                GlucoseSourceStore.MICROTECH_DONGTAI_PACKAGE,
                kind
            )
        )
    }

    @Test
    fun `second generation microtech confirms an advancing minute after a delayed callback burst`() {
        val kind = AbsoluteTimeAliasPolicy.MeasurementTimeKind.RELATIVE
        val firstMinute = AbsoluteTimeAliasGuardStore.measurementIdentityMinute(
            GlucoseSourceStore.MICROTECH_PACKAGE,
            kind,
            TODAY_09_00
        )
        val nextMinute = AbsoluteTimeAliasGuardStore.measurementIdentityMinute(
            GlucoseSourceStore.MICROTECH_PACKAGE,
            kind,
            TODAY_09_01
        )
        val firstToken = AbsoluteTimeAliasGuardStore.measurementTokenSha256(
            GlucoseSourceStore.MICROTECH_PACKAGE,
            "1 分钟前",
            5.4,
            null,
            firstMinute
        )
        val nextToken = AbsoluteTimeAliasGuardStore.measurementTokenSha256(
            GlucoseSourceStore.MICROTECH_PACKAGE,
            "1 分钟前",
            5.4,
            null,
            nextMinute
        )
        val first = decide(
            token = firstToken,
            inferred = TODAY_09_00,
            observed = TODAY_09_00,
            previous = TODAY_08_45,
            generation = 7L,
            measurementTimeKind = kind,
            minimumObservationSeparationMillis = 0L
        )
        val next = decide(
            token = nextToken,
            inferred = TODAY_09_01,
            observed = TODAY_09_00 + 8_000L,
            previous = TODAY_08_45,
            generation = 7L,
            baseline = first.nextBaseline,
            measurementTimeKind = kind,
            minimumObservationSeparationMillis = 0L
        )

        assertTrue(first.hold)
        assertFalse(next.hold)
        assertEquals(AbsoluteTimeAliasPolicy.Outcome.ALLOW_AFTER_CONFIRMATION, next.outcome)
        assertEquals(MINUTE, next.confirmationAdvanceMillis)
    }

    private fun firstBaseline(): AbsoluteTimeAliasPolicy.Baseline =
        decide(
            token = TOKEN_A,
            inferred = TODAY_08_50,
            observed = TODAY_09_00,
            previous = YESTERDAY_08_45,
            generation = 7L
        ).nextBaseline!!

    private fun decide(
        token: String,
        inferred: Long,
        observed: Long,
        previous: Long?,
        generation: Long,
        baseline: AbsoluteTimeAliasPolicy.Baseline? = null,
        notificationKey: String = KEY_A,
        measurementTimeKind: AbsoluteTimeAliasPolicy.MeasurementTimeKind =
            AbsoluteTimeAliasPolicy.MeasurementTimeKind.ABSOLUTE_HH_MM,
        minimumObservationSeparationMillis: Long =
            AbsoluteTimeAliasPolicy.MIN_CONFIRMATION_OBSERVATION_SEPARATION_MILLIS
    ): AbsoluteTimeAliasPolicy.Decision = AbsoluteTimeAliasPolicy.decide(
        input = AbsoluteTimeAliasPolicy.Input(
            measurementTimeKind = measurementTimeKind,
            measurementTokenSha256 = token,
            notificationKeySha256 = notificationKey,
            inferredMeasuredAtMillis = inferred,
            observedAtMillis = observed,
            previousCanonicalMeasuredAtMillis = previous,
            connectionGeneration = generation,
            minimumConfirmationObservationSeparationMillis =
                minimumObservationSeparationMillis
        ),
        baseline = baseline
    )

    companion object {
        private const val MINUTE = 60_000L
        private const val DAY = 24 * 60 * MINUTE
        private const val YESTERDAY_08_45 = 1_000_000_000L
        private const val TODAY_08_45 = YESTERDAY_08_45 + DAY
        private const val TODAY_08_50 = TODAY_08_45 + 5 * MINUTE
        private const val TODAY_08_51 = TODAY_08_45 + 6 * MINUTE
        private const val TODAY_08_55 = TODAY_08_45 + 10 * MINUTE
        private const val TODAY_08_59 = TODAY_08_45 + 14 * MINUTE
        private const val TODAY_09_00 = TODAY_08_45 + 15 * MINUTE
        private const val TODAY_09_01 = TODAY_09_00 + MINUTE
        private const val TODAY_09_02 = TODAY_09_00 + 2 * MINUTE
        private const val TODAY_09_20 = TODAY_09_00 + 20 * MINUTE
        private const val TOKEN_A = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        private const val TOKEN_B = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
        private const val TOKEN_C = "cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc"
        private const val KEY_A = "dddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddd"
        private const val KEY_B = "eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee"
    }
}
