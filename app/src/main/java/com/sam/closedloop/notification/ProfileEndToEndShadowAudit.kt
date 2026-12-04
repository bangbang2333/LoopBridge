package com.sam.closedloop.notification

import android.content.Context
import com.sam.closedloop.aaps.AapsBroadcastSender
import com.sam.closedloop.aaps.AapsPayloadContract
import com.sam.closedloop.data.BridgeEventStore
import com.sam.closedloop.data.CriticalLowAlarmState
import com.sam.closedloop.data.GlucoseMeasurement
import com.sam.closedloop.data.GlucoseSourceStore
import kotlin.math.round

internal data class ProfileFingerprintInput(
    val notificationKey: String,
    val postTimeMillis: Long,
    val notificationWhenMillis: Long,
    val readAtMillis: Long,
    val raw: String?,
    val contentTrend: String?,
    val bigContentTrend: String?
)

internal data class ProfileShadowEvaluation(
    val classification: GlucoseNotificationClassifier.Result,
    val measuredAtMillis: Long?,
    val rawValueMmolL: Double?,
    val trend: String?,
    val contentFingerprint: String,
    val duplicate: Boolean,
    val correctedValueMmolL: Double?,
    val notification: GlucoseNotification?,
    val aapsPayload: AapsPayloadContract?,
    val criticalLowDecision: CriticalLowAlarmPolicy.Decision?
)

/** Fixed declarative engine used by formal output and by migration parity audits. */
internal object DeclarativeGlucoseEngine {
    fun contentFingerprint(
        profile: DeclarativeGlucoseProfile,
        input: ProfileFingerprintInput
    ): String {
        val useRelativeFingerprint =
            profile.fingerprintMode == ProfileFingerprintMode.RELATIVE_MEASUREMENT_MINUTE &&
                GlucoseTimeText.containsRelative(input.raw.orEmpty())
        val referenceTime = when (profile.relativeTimeReferenceMode) {
            RelativeTimeReferenceMode.NONE -> input.readAtMillis
            RelativeTimeReferenceMode.POST_TIME_FALLBACK_READ_AT ->
                input.postTimeMillis.takeIf { it > 0L } ?: input.readAtMillis
        }
        val versionRaw = if (useRelativeFingerprint) {
            GlucoseTimeText.normalizeRelativeForFingerprint(
                input.raw.orEmpty(),
                referenceTime
            )
        } else {
            input.raw.orEmpty()
        }
        val notificationVersion = if (useRelativeFingerprint) {
            "${input.notificationKey}|relative-time"
        } else {
            "${input.notificationKey}|${input.postTimeMillis}|${input.notificationWhenMillis}"
        }
        return buildString {
            append(notificationVersion)
            append('|').append(versionRaw.hashCode())
            append('|').append(input.contentTrend)
            append('|').append(input.bigContentTrend)
        }
    }

    fun evaluate(
        profile: DeclarativeGlucoseProfile,
        input: ProfileNotificationInput,
        rawTitle: String?,
        rawText: String?,
        postTimeMillis: Long,
        readAtMillis: Long,
        notificationKey: String?,
        profileImageTrend: String?,
        contentFingerprint: String,
        duplicate: Boolean,
        correctionEnabled: Boolean,
        correctionOffsetMmolL: Double,
        previousCriticalLow: CriticalLowAlarmState,
        criticalEvaluationAt: Long
    ): ProfileShadowEvaluation {
        val classification = ProfileGlucoseNotificationClassifier.classify(input, profile)
        if (!classification.isLiveReading || classification.canonicalContent == null) {
            return emptyEvaluation(classification, contentFingerprint, duplicate)
        }
        val parsed = parse(
            classification.canonicalContent,
            profileImageTrend,
            profile
        ) ?: return emptyEvaluation(classification, contentFingerprint, duplicate)
        val notification = GlucoseNotification(
            rawTitle = rawTitle,
            rawText = rawText,
            valueText = parsed.valueText,
            arrowText = parsed.arrowText,
            glucoseTimeText = classification.measurementTimeText,
            sourcePackage = input.packageName,
            postTimeMillis = postTimeMillis,
            readAtMillis = readAtMillis,
            notificationKey = notificationKey
        )
        val measuredAt = GlucoseMeasurement.measuredAtMillis(
            displayTime = notification.glucoseTimeText,
            postTimeMillis = postTimeMillis,
            readAtMillis = readAtMillis,
            relativeTimeSupported = profile.timeParserMode ==
                ProfileTimeParserMode.ABSOLUTE_OR_ZH_RELATIVE,
            sourcePackage = profile.packageName
        )
        val rawValue = GlucoseMeasurement.rawValueMmolL(notification)
        if (rawValue == null || !ParsedGlucoseValidator.validate(
                rawValueMmolL = rawValue,
                measuredAtMillis = measuredAt,
                observedAtMillis = readAtMillis
            ).accepted
        ) {
            return ProfileShadowEvaluation(
                classification,
                measuredAt,
                rawValue,
                parsed.arrowText,
                contentFingerprint,
                duplicate,
                null,
                null,
                null,
                null
            )
        }
        val requestedValue = if (correctionEnabled) {
            round((rawValue + correctionOffsetMmolL) * 10.0) / 10.0
        } else {
            rawValue
        }
        val correctionApplied = correctionEnabled &&
            ParsedGlucoseValidator.isValueInRange(requestedValue)
        val corrected = if (correctionApplied) requestedValue else rawValue
        val correctedNotification = notification.copy(
            correctionApplied = correctionApplied,
            correctionOffsetMmolL = if (correctionApplied) correctionOffsetMmolL else 0.0
        )
        val criticalDecision = CriticalLowAlarmPolicy.evaluate(
            previous = previousCriticalLow,
            valueMmolL = corrected,
            measuredAt = measuredAt,
            now = criticalEvaluationAt
        )
        return ProfileShadowEvaluation(
            classification = classification,
            measuredAtMillis = measuredAt,
            rawValueMmolL = rawValue,
            trend = parsed.arrowText,
            contentFingerprint = contentFingerprint,
            duplicate = duplicate,
            correctedValueMmolL = corrected,
            notification = correctedNotification,
            aapsPayload = AapsBroadcastSender.payloadForAudit(correctedNotification),
            criticalLowDecision = criticalDecision
        )
    }

    internal fun parse(
        raw: String,
        imageTrend: String?,
        profile: DeclarativeGlucoseProfile
    ): ParsedGlucose? {
        val value = Regex(
            "(?<![-+\\d.])([0-9]{1,2}(?:\\.[0-9]+)?)\\s*" +
                "(?:\\|\\s*)?(?:[↗↑→↓↘]\\s*)?" +
                "(?:\\|\\s*)?mmol\\s*(?:[·/／]\\s*)?l?",
            RegexOption.IGNORE_CASE
        ).find(raw)?.groupValues?.get(1) ?: return null
        val matchedTrends = profile.trendTextMap.entries
            .filter { (marker, _) -> raw.contains(marker, ignoreCase = true) }
            .map { it.value }
            .toSet()
        val textTrend = listOf(
            StandardTrend.RISING,
            StandardTrend.FALLING,
            StandardTrend.RISING_FAST,
            StandardTrend.FALLING_FAST,
            StandardTrend.FLAT
        ).firstOrNull(matchedTrends::contains)?.toArrow()
        return ParsedGlucose(
            valueText = "$value mmol/L",
            arrowText = textTrend ?: imageTrend
        )
    }

    private fun StandardTrend.toArrow(): String? = when (this) {
        StandardTrend.RISING_FAST -> "↑"
        StandardTrend.RISING -> "↗"
        StandardTrend.FLAT -> "→"
        StandardTrend.FALLING -> "↘"
        StandardTrend.FALLING_FAST -> "↓"
        StandardTrend.UNKNOWN -> null
    }

    private fun emptyEvaluation(
        classification: GlucoseNotificationClassifier.Result,
        fingerprint: String,
        duplicate: Boolean
    ) = ProfileShadowEvaluation(
        classification,
        null,
        null,
        null,
        fingerprint,
        duplicate,
        null,
        null,
        null,
        null
    )
}

internal object ProfileEndToEndShadowAudit {
    internal fun throttleKey(
        matches: Boolean,
        profileSource: String,
        sourcePackage: String
    ): String = "end_to_end_${if (matches) "match" else "mismatch"}_" +
        "${profileSource.lowercase()}_$sourcePackage"

    internal fun comparisons(
        legacy: ProfileShadowEvaluation,
        shadow: ProfileShadowEvaluation
    ): LinkedHashMap<String, Boolean> = linkedMapOf(
        "classification" to (
            legacy.classification.kind == shadow.classification.kind &&
                legacy.classification.reason == shadow.classification.reason
            ),
        "canonicalContent" to
            (legacy.classification.canonicalContent == shadow.classification.canonicalContent),
        "measurementTime" to (legacy.measuredAtMillis == shadow.measuredAtMillis),
        "glucoseValue" to (legacy.rawValueMmolL == shadow.rawValueMmolL),
        "trend" to (legacy.trend == shadow.trend),
        "contentFingerprint" to
            (legacy.contentFingerprint == shadow.contentFingerprint),
        "deduplication" to (legacy.duplicate == shadow.duplicate),
        "correctedValue" to
            (legacy.correctedValueMmolL == shadow.correctedValueMmolL),
        "aapsPayload" to (legacy.aapsPayload == shadow.aapsPayload),
        "criticalLowDecision" to
            (legacy.criticalLowDecision == shadow.criticalLowDecision)
    )

    fun observeFingerprintAndDeduplication(
        context: Context,
        sourcePackage: String,
        legacyFingerprint: String,
        shadowFingerprint: String,
        legacyDuplicate: Boolean,
        shadowDuplicate: Boolean
    ) {
        val matches = legacyFingerprint == shadowFingerprint &&
            legacyDuplicate == shadowDuplicate
        BridgeEventStore.recordDetailedThrottled(
            context = context,
            category = "profile_shadow",
            throttleKey = "fingerprint_dedupe_${if (matches) "match" else "mismatch"}_$sourcePackage",
            stage = "fingerprint_and_deduplication",
            outcome = if (matches) "MATCH" else "MISMATCH",
            summary = if (matches) {
                "声明式规则影子指纹与去重结果一致（聚合采样）"
            } else {
                "声明式规则影子指纹或去重结果不一致"
            },
            details = mapOf(
                "sourcePackage" to sourcePackage,
                "fingerprintMatches" to (legacyFingerprint == shadowFingerprint),
                "deduplicationMatches" to (legacyDuplicate == shadowDuplicate),
                "legacyDuplicate" to legacyDuplicate,
                "shadowDuplicate" to shadowDuplicate,
                "rawContentIncluded" to false
            ),
            minIntervalMillis = if (matches) 6 * 60 * 60_000L else 5 * 60_000L
        )
    }

    fun observeAccepted(
        context: Context,
        sourcePackage: String,
        profileSource: String,
        legacy: ProfileShadowEvaluation,
        shadow: ProfileShadowEvaluation
    ) {
        val comparisons = comparisons(legacy, shadow)
        val matches = comparisons.values.all { it }
        BridgeEventStore.recordDetailedThrottled(
            context = context,
            category = "profile_shadow",
            throttleKey = throttleKey(matches, profileSource, sourcePackage),
            stage = "end_to_end_ten_fields",
            outcome = if (matches) "MATCH" else "MISMATCH",
            summary = if (matches) {
                "声明式规则影子链路十项输出与旧引擎一致（聚合采样）"
            } else {
                "声明式规则影子链路存在差异，旧引擎继续作为唯一正式输出"
            },
            details = mapOf(
                "sourcePackage" to sourcePackage,
                "profileSource" to profileSource,
                "matchedCount" to comparisons.values.count { it },
                "totalCount" to comparisons.size,
                "comparisons" to comparisons,
                "legacyKind" to legacy.classification.kind.name,
                "shadowKind" to shadow.classification.kind.name,
                "rawContentIncluded" to false
            ),
            minIntervalMillis = if (matches) 6 * 60 * 60_000L else 5 * 60_000L
        )
    }
}
