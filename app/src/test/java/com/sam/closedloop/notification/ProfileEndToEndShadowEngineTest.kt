package com.sam.closedloop.notification

import com.sam.closedloop.aaps.AapsBroadcastSender
import com.sam.closedloop.data.CriticalLowAlarmState
import com.sam.closedloop.data.GlucoseMeasurement
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileEndToEndShadowEngineTest {
    @Test
    fun `recorded vendor shapes match all ten outputs for every live branch`() {
        val reference = 1_800_000_000_000L
        val absoluteTime = SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(reference))
        val cases = listOf(
            sample("com.sisensing.eco", "6.2 mmol/L → $absoluteTime"),
            sample("com.sisensing.sisensingcgm", "6.2 mmol/L → $absoluteTime"),
            sample(
                "com.sibionics.gstoc",
                "6.2 mmol/L → $absoluteTime",
                id = 8888,
                ongoing = false,
                foreground = true,
                channel = "cgm_bs_foreground_channel"
            ),
            sample(
                "com.sisensing.omlgs1",
                "当前血糖:7.4mmol/L | $absoluteTime | 欧姆龙动态，控糖陪伴",
                id = 8888,
                ongoing = false,
                foreground = true,
                channel = "cgm_bs_foreground_channel"
            ),
            sample(
                "com.ottai.tag",
                "更新时间：$absoluteTime | 6.2 | → | mmol/L",
                id = 0x2187
            ),
            sample(
                "com.yuwell.cgm",
                "当前血糖 6.2 mmol/L → $absoluteTime",
                id = 1,
                custom = false
            ),
            sample("com.microtech.aidexx", "6.2 mmol/L → 3 分钟前"),
            sample("com.microtechmd.cgms", "6.2 mmol/L → 3 分钟前"),
            sample("com.sino.care", "6.2 mmol/L → $absoluteTime"),
            sample(
                "com.ottai.tag.cofoe",
                "更新时间：$absoluteTime | 6.2 | → | mmol/L",
                id = 0x2187
            ),
            sample("com.microtech.aidexx.bw", "6.2 mmol/L → $absoluteTime")
        )

        cases.forEachIndexed { index, input ->
            val profile = requireNotNull(BuiltInGlucoseProfiles.forPackage(input.packageName))
            val postTime = reference
            val readAt = postTime + 10_000L
            val notificationKey = "vendor-$index"
            val fingerprint = legacyFingerprint(
                input.packageName,
                input.raw,
                notificationKey,
                postTime,
                postTime,
                readAt,
                null,
                null
            )
            val legacy = legacyEvaluation(
                input = input,
                postTime = postTime,
                readAt = readAt,
                notificationKey = notificationKey,
                fingerprint = fingerprint
            )
            val shadow = DeclarativeGlucoseEngine.evaluate(
                profile = profile,
                input = input,
                rawTitle = "CGM",
                rawText = input.raw,
                postTimeMillis = postTime,
                readAtMillis = readAt,
                notificationKey = notificationKey,
                profileImageTrend = null,
                contentFingerprint = DeclarativeGlucoseEngine.contentFingerprint(
                    profile,
                    ProfileFingerprintInput(
                        notificationKey,
                        postTime,
                        postTime,
                        readAt,
                        input.raw,
                        null,
                        null
                    )
                ),
                duplicate = false,
                correctionEnabled = true,
                correctionOffsetMmolL = 0.1,
                previousCriticalLow = CriticalLowAlarmState(),
                criticalEvaluationAt = readAt + 1_000L
            )
            val comparisons = ProfileEndToEndShadowAudit.comparisons(legacy, shadow)
            assertTrue("${input.packageName}: $comparisons", comparisons.values.all { it })
        }
    }

    @Test
    fun `microtech profile evaluates relative time trend correction aaps and critical alarm`() {
        val postTime = 1_800_000L
        val readAt = postTime + 15_000L
        val now = readAt + 5_000L
        val canonical = "2.7 mmol/L 3 分钟前 ↘"
        val input = ProfileNotificationInput(
            packageName = "com.microtech.aidexx",
            raw = "notification shell",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true,
            customViewRaw = canonical
        )
        val profile = requireNotNull(BuiltInGlucoseProfiles.forPackage(input.packageName))

        val evaluation = DeclarativeGlucoseEngine.evaluate(
            profile = profile,
            input = input,
            rawTitle = "CGM",
            rawText = canonical,
            postTimeMillis = postTime,
            readAtMillis = readAt,
            notificationKey = "microtech-key",
            profileImageTrend = null,
            contentFingerprint = "fingerprint",
            duplicate = false,
            correctionEnabled = true,
            correctionOffsetMmolL = 0.1,
            previousCriticalLow = CriticalLowAlarmState(),
            criticalEvaluationAt = now
        )

        assertEquals(GlucoseNotificationClassifier.Kind.LIVE_READING, evaluation.classification.kind)
        assertEquals(canonical, evaluation.classification.canonicalContent)
        assertEquals(1_620_000L, evaluation.measuredAtMillis)
        assertEquals(2.7, evaluation.rawValueMmolL!!, 0.0)
        assertEquals("↘", evaluation.trend)
        assertEquals("fingerprint", evaluation.contentFingerprint)
        assertFalse(evaluation.duplicate)
        assertEquals(2.8, evaluation.correctedValueMmolL!!, 0.0)
        val payload = assertNotNull(evaluation.aapsPayload).let { evaluation.aapsPayload!! }
        assertEquals("FortyFiveDown", payload.direction)
        assertEquals(1_620_000L, payload.timestampMillis)
        assertEquals(
            "[{\"type\":\"sgv\",\"date\":1620000,\"sgv\":50," +
                "\"direction\":\"FortyFiveDown\",\"bridgeSource\":\"com.microtech.aidexx\"}]",
            payload.entriesJson
        )
        assertEquals("entered_severe_low", evaluation.criticalLowDecision?.reason)
        assertTrue(evaluation.criticalLowDecision?.shouldStart == true)
    }

    @Test
    fun `relative fingerprint remains stable while age label advances`() {
        val profile = requireNotNull(BuiltInGlucoseProfiles.forPackage("com.microtech.aidexx"))
        val first = DeclarativeGlucoseEngine.contentFingerprint(
            profile,
            ProfileFingerprintInput(
                notificationKey = "same-key",
                postTimeMillis = 1_800_000L,
                notificationWhenMillis = 1_800_000L,
                readAtMillis = 1_805_000L,
                raw = "6.2 mmol/L 刚刚",
                contentTrend = "→",
                bigContentTrend = null
            )
        )
        val refreshed = DeclarativeGlucoseEngine.contentFingerprint(
            profile,
            ProfileFingerprintInput(
                notificationKey = "same-key",
                postTimeMillis = 1_980_000L,
                notificationWhenMillis = 1_980_000L,
                readAtMillis = 1_985_000L,
                raw = "6.2 mmol/L 3 分钟前",
                contentTrend = "→",
                bigContentTrend = null
            )
        )

        assertEquals(first, refreshed)
    }

    @Test
    fun `audit contract contains exactly the ten approved comparisons`() {
        val base = ProfileShadowEvaluation(
            classification = GlucoseNotificationClassifier.Result(
                GlucoseNotificationClassifier.Kind.LIVE_READING,
                "canonical_live_reading",
                "12:34",
                "6.2 mmol/L 12:34"
            ),
            measuredAtMillis = 1_000L,
            rawValueMmolL = 6.2,
            trend = "→",
            contentFingerprint = "f",
            duplicate = false,
            correctedValueMmolL = 6.3,
            notification = null,
            aapsPayload = null,
            criticalLowDecision = null
        )

        val matching = ProfileEndToEndShadowAudit.comparisons(base, base.copy())
        assertEquals(
            listOf(
                "classification",
                "canonicalContent",
                "measurementTime",
                "glucoseValue",
                "trend",
                "contentFingerprint",
                "deduplication",
                "correctedValue",
                "aapsPayload",
                "criticalLowDecision"
            ),
            matching.keys.toList()
        )
        assertTrue(matching.values.all { it })

        val mismatch = ProfileEndToEndShadowAudit.comparisons(
            base,
            base.copy(trend = "↑")
        )
        assertFalse(mismatch.getValue("trend"))
        assertEquals(9, mismatch.values.count { it })
    }

    @Test
    fun `end to end audit records migration and signed profile independently`() {
        assertEquals(
            "end_to_end_match_migration_com.ottai.tag",
            ProfileEndToEndShadowAudit.throttleKey(true, "MIGRATION", "com.ottai.tag")
        )
        assertEquals(
            "end_to_end_match_signed_com.ottai.tag",
            ProfileEndToEndShadowAudit.throttleKey(true, "SIGNED", "com.ottai.tag")
        )
    }

    private fun legacyEvaluation(
        input: ProfileNotificationInput,
        postTime: Long,
        readAt: Long,
        notificationKey: String,
        fingerprint: String
    ): ProfileShadowEvaluation {
        val classification = GlucoseNotificationClassifier.classify(
            packageName = input.packageName,
            raw = input.raw,
            hasCustomViewText = input.hasCustomViewText,
            isGroupSummary = input.isGroupSummary,
            notificationId = input.notificationId,
            isOngoing = input.isOngoing,
            isForegroundService = input.isForegroundService,
            customViewRaw = input.customViewRaw,
            notificationChannelId = input.notificationChannelId
        )
        val canonical = requireNotNull(classification.canonicalContent)
        val parsed = requireNotNull(
            GlucoseNotificationParser.parse(canonical, null, input.hasCustomViewText)
        )
        val notification = GlucoseNotification(
            rawTitle = "CGM",
            rawText = input.raw,
            valueText = parsed.valueText,
            arrowText = parsed.arrowText,
            glucoseTimeText = classification.measurementTimeText,
            sourcePackage = input.packageName,
            postTimeMillis = postTime,
            readAtMillis = readAt,
            notificationKey = notificationKey,
            correctionApplied = true,
            correctionOffsetMmolL = 0.1
        )
        val measuredAt = GlucoseMeasurement.measuredAtMillis(notification)
        val rawValue = requireNotNull(GlucoseMeasurement.rawValueMmolL(notification))
        val correctedValue = requireNotNull(GlucoseMeasurement.valueMmolL(notification))
        return ProfileShadowEvaluation(
            classification = classification,
            measuredAtMillis = measuredAt,
            rawValueMmolL = rawValue,
            trend = parsed.arrowText,
            contentFingerprint = fingerprint,
            duplicate = false,
            correctedValueMmolL = correctedValue,
            notification = notification,
            aapsPayload = AapsBroadcastSender.payloadForAudit(notification),
            criticalLowDecision = CriticalLowAlarmPolicy.evaluate(
                CriticalLowAlarmState(),
                correctedValue,
                measuredAt,
                readAt + 1_000L
            )
        )
    }

    private fun legacyFingerprint(
        packageName: String,
        raw: String?,
        notificationKey: String,
        postTime: Long,
        notificationWhen: Long,
        readAt: Long,
        contentTrend: String?,
        bigContentTrend: String?
    ): String {
        val relative = packageName in setOf(
            "com.microtech.aidexx",
            "com.microtechmd.cgms"
        ) && GlucoseTimeText.containsRelative(raw.orEmpty())
        val reference = postTime.takeIf { it > 0L } ?: readAt
        val versionRaw = if (relative) {
            GlucoseTimeText.normalizeRelativeForFingerprint(raw.orEmpty(), reference)
        } else {
            raw.orEmpty()
        }
        val notificationVersion = if (relative) {
            "$notificationKey|relative-time"
        } else {
            "$notificationKey|$postTime|$notificationWhen"
        }
        return buildString {
            append(notificationVersion)
            append('|').append(versionRaw.hashCode())
            append('|').append(contentTrend)
            append('|').append(bigContentTrend)
        }
    }

    private fun sample(
        packageName: String,
        canonical: String,
        id: Int? = null,
        ongoing: Boolean = true,
        foreground: Boolean = false,
        channel: String? = null,
        custom: Boolean = true
    ) = ProfileNotificationInput(
        packageName = packageName,
        raw = canonical,
        hasCustomViewText = custom,
        isGroupSummary = false,
        notificationId = id,
        isOngoing = ongoing,
        isForegroundService = foreground,
        customViewRaw = canonical.takeIf { custom },
        notificationChannelId = channel
    )
}
