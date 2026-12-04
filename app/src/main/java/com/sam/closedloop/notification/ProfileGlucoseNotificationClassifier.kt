package com.sam.closedloop.notification

import android.content.Context
import com.sam.closedloop.data.BridgeEventStore

internal data class ProfileNotificationInput(
    val packageName: String,
    val raw: String?,
    val hasCustomViewText: Boolean,
    val isGroupSummary: Boolean,
    val notificationId: Int? = null,
    val isOngoing: Boolean = false,
    val isForegroundService: Boolean = false,
    val customViewRaw: String? = null,
    val notificationChannelId: String? = null,
    val sisensingCard: SiliconNotificationCardContract.Reading? = null
)

internal enum class CanonicalContentSource { RAW, CUSTOM_VIEW }
internal enum class CanonicalFallbackCondition { NEVER, CUSTOM_VIEW_DECLARED }
internal enum class ProfileTimeParserMode { ABSOLUTE_HH_MM, ABSOLUTE_OR_ZH_RELATIVE }
internal enum class RelativeTimeReferenceMode { NONE, POST_TIME_FALLBACK_READ_AT }
internal enum class ProfileFingerprintMode { STANDARD, RELATIVE_MEASUREMENT_MINUTE }
internal enum class ProfileAmbiguityPolicy { UNIQUE_VALUE_AND_TIME }
internal enum class StandardTrend {
    RISING_FAST,
    RISING,
    FLAT,
    FALLING,
    FALLING_FAST,
    UNKNOWN
}
internal enum class ProfileLiveShapeMode {
    CUSTOM_VIEW,
    FIXED_ID_ONGOING,
    FIXED_ID_ONGOING_PATTERN,
    FIXED_ID_CHANNEL_FOREGROUND,
    ONGOING_CUSTOM_UNIT,
    NEVER
}

/**
 * Migration-only built-in representation of the signed vendor profile schema.
 *
 * It contains parameters only. Execution order, unique-value/time ambiguity handling, source
 * status precedence and every fail-closed decision remain fixed in the engine below.
 */
internal data class DeclarativeGlucoseProfile(
    val packageName: String,
    val contentSource: CanonicalContentSource,
    val fallbackContentSource: CanonicalContentSource? = null,
    val fallbackCondition: CanonicalFallbackCondition = CanonicalFallbackCondition.NEVER,
    val normalizeChineseDayPeriod: Boolean = false,
    val timeParserMode: ProfileTimeParserMode = ProfileTimeParserMode.ABSOLUTE_HH_MM,
    val relativeTimeReferenceMode: RelativeTimeReferenceMode = RelativeTimeReferenceMode.NONE,
    val fingerprintMode: ProfileFingerprintMode = ProfileFingerprintMode.STANDARD,
    val unavailablePattern: ProfilePattern? = null,
    val liveShapeMode: ProfileLiveShapeMode,
    val notificationId: Int? = null,
    val notificationChannelId: String? = null,
    val livePattern: ProfilePattern? = null,
    val trendTextMap: Map<String, StandardTrend> = emptyMap(),
    val trendViewMap: Map<String, StandardTrend> = emptyMap(),
    val trendResourceViewNames: List<String> = emptyList(),
    val trendResourceType: String? = null,
    val trendResourceMap: Map<String, StandardTrend> = emptyMap(),
    val ambiguityPolicy: ProfileAmbiguityPolicy =
        ProfileAmbiguityPolicy.UNIQUE_VALUE_AND_TIME
)

internal object BuiltInGlucoseProfiles {
    const val SHADOW_SCHEMA_VERSION = 1

    private val microtechUnavailablePattern = ProfilePattern.compile(
        "(?:^|[^+\\d.-])--(?:\\.-)?\\s*(?:\\|\\s*)?" +
            "mmol\\s*(?:[·/／]\\s*)?l?"
    )
    private val outaiLivePattern = ProfilePattern.compile(
        "更新时间\\s*[：:]\\s*(?:[01]?\\d|2[0-3]):[0-5]\\d.*" +
            "[0-9]{1,2}(?:\\.[0-9]+)?\\s*(?:\\|\\s*)?(?:[↗↑→↓↘])?" +
            "\\s*(?:\\|\\s*)?mmol/L"
    )
    private val commonTrendTextMap = linkedMapOf(
        "快速升高" to StandardTrend.RISING_FAST,
        "迅速升高" to StandardTrend.RISING_FAST,
        "缓慢升高" to StandardTrend.RISING_FAST,
        "↗" to StandardTrend.RISING,
        "↑" to StandardTrend.RISING_FAST,
        "维持稳定状态" to StandardTrend.FLAT,
        "→" to StandardTrend.FLAT,
        "快速下降" to StandardTrend.FALLING_FAST,
        "迅速下降" to StandardTrend.FALLING_FAST,
        "缓慢下降" to StandardTrend.FALLING_FAST,
        "↘" to StandardTrend.FALLING,
        "↓" to StandardTrend.FALLING_FAST
    )
    private val defaultTrendResources = linkedMapOf(
        "arrow_bs_rr" to StandardTrend.RISING_FAST,
        "arrow_bs_rd" to StandardTrend.FALLING_FAST,
        "arrow_bs_sd" to StandardTrend.FALLING,
        "arrow_bs_stable" to StandardTrend.FLAT,
        "arrow_bs_syrg" to StandardTrend.RISING
    )
    private val outaiTrendViews = linkedMapOf(
        "trend_up_large" to StandardTrend.RISING_FAST,
        "trend_up" to StandardTrend.RISING_FAST,
        "trend_up_little" to StandardTrend.RISING,
        "trend_normal" to StandardTrend.FLAT,
        "trend_down_little" to StandardTrend.FALLING,
        "trend_down" to StandardTrend.FALLING_FAST,
        "trend_down_large" to StandardTrend.FALLING_FAST
    )
    private val sannuoTrendResources = linkedMapOf(
        "sdk_home_ic_angle_180" to StandardTrend.RISING_FAST,
        "cgm_home_ic_angle_180" to StandardTrend.RISING_FAST,
        "sdk_home_ic_angle_90" to StandardTrend.RISING_FAST,
        "cgm_home_ic_angle_90" to StandardTrend.RISING_FAST,
        "sdk_home_ic_angle_45" to StandardTrend.RISING,
        "cgm_home_ic_angle_45" to StandardTrend.RISING,
        "sdk_home_ic_angle_0" to StandardTrend.FLAT,
        "cgm_home_ic_angle_0" to StandardTrend.FLAT,
        "sdk_home_ic_angle_45_n" to StandardTrend.FALLING,
        "cgm_home_ic_angle_45_n" to StandardTrend.FALLING,
        "sdk_home_ic_angle_90_n" to StandardTrend.FALLING_FAST,
        "cgm_home_ic_angle_90_n" to StandardTrend.FALLING_FAST,
        "sdk_home_ic_angle_180_n" to StandardTrend.FALLING_FAST,
        "cgm_home_ic_angle_180_n" to StandardTrend.FALLING_FAST
    )

    private fun customProfile(
        packageName: String,
        liveShapeMode: ProfileLiveShapeMode,
        normalizeChineseDayPeriod: Boolean = false,
        timeParserMode: ProfileTimeParserMode = ProfileTimeParserMode.ABSOLUTE_HH_MM,
        relativeTimeReferenceMode: RelativeTimeReferenceMode = RelativeTimeReferenceMode.NONE,
        fingerprintMode: ProfileFingerprintMode = ProfileFingerprintMode.STANDARD,
        unavailablePattern: ProfilePattern? = null,
        notificationId: Int? = null,
        notificationChannelId: String? = null,
        livePattern: ProfilePattern? = null,
        trendViewMap: Map<String, StandardTrend> = emptyMap(),
        trendResourceViewNames: List<String> = listOf("iv_trend"),
        trendResourceMap: Map<String, StandardTrend> = defaultTrendResources
    ) = DeclarativeGlucoseProfile(
        packageName = packageName,
        contentSource = CanonicalContentSource.CUSTOM_VIEW,
        fallbackContentSource = CanonicalContentSource.RAW,
        fallbackCondition = CanonicalFallbackCondition.CUSTOM_VIEW_DECLARED,
        normalizeChineseDayPeriod = normalizeChineseDayPeriod,
        timeParserMode = timeParserMode,
        relativeTimeReferenceMode = relativeTimeReferenceMode,
        fingerprintMode = fingerprintMode,
        unavailablePattern = unavailablePattern,
        liveShapeMode = liveShapeMode,
        notificationId = notificationId,
        notificationChannelId = notificationChannelId,
        livePattern = livePattern,
        trendTextMap = commonTrendTextMap,
        trendViewMap = trendViewMap,
        trendResourceViewNames = trendResourceViewNames,
        trendResourceType = "mipmap",
        trendResourceMap = trendResourceMap
    )

    private val profiles = listOf(
        customProfile(
            "com.sisensing.eco",
            liveShapeMode = ProfileLiveShapeMode.CUSTOM_VIEW
        ),
        customProfile(
            "com.sisensing.sisensingcgm",
            liveShapeMode = ProfileLiveShapeMode.CUSTOM_VIEW
        ),
        customProfile(
            "com.sibionics.gstoc",
            liveShapeMode = ProfileLiveShapeMode.FIXED_ID_CHANNEL_FOREGROUND,
            notificationId = 8888,
            notificationChannelId = "cgm_bs_foreground_channel"
        ),
        customProfile(
            "com.sisensing.omlgs1",
            liveShapeMode = ProfileLiveShapeMode.FIXED_ID_CHANNEL_FOREGROUND,
            notificationId = 8888,
            notificationChannelId = "cgm_bs_foreground_channel"
        ),
        customProfile(
            "com.ottai.tag",
            normalizeChineseDayPeriod = true,
            liveShapeMode = ProfileLiveShapeMode.FIXED_ID_ONGOING_PATTERN,
            notificationId = 0x2187,
            livePattern = outaiLivePattern,
            trendViewMap = outaiTrendViews,
            trendResourceViewNames = emptyList(),
            trendResourceMap = emptyMap()
        ),
        DeclarativeGlucoseProfile(
            "com.yuwell.cgm",
            CanonicalContentSource.RAW,
            trendTextMap = commonTrendTextMap,
            trendResourceViewNames = listOf("iv_trend"),
            trendResourceType = "mipmap",
            trendResourceMap = defaultTrendResources,
            liveShapeMode = ProfileLiveShapeMode.FIXED_ID_ONGOING,
            notificationId = 1
        ),
        customProfile(
            "com.microtech.aidexx",
            timeParserMode = ProfileTimeParserMode.ABSOLUTE_OR_ZH_RELATIVE,
            relativeTimeReferenceMode = RelativeTimeReferenceMode.POST_TIME_FALLBACK_READ_AT,
            fingerprintMode = ProfileFingerprintMode.RELATIVE_MEASUREMENT_MINUTE,
            unavailablePattern = microtechUnavailablePattern,
            liveShapeMode = ProfileLiveShapeMode.ONGOING_CUSTOM_UNIT
        ),
        customProfile(
            "com.microtechmd.cgms",
            timeParserMode = ProfileTimeParserMode.ABSOLUTE_OR_ZH_RELATIVE,
            relativeTimeReferenceMode = RelativeTimeReferenceMode.POST_TIME_FALLBACK_READ_AT,
            fingerprintMode = ProfileFingerprintMode.RELATIVE_MEASUREMENT_MINUTE,
            unavailablePattern = microtechUnavailablePattern,
            liveShapeMode = ProfileLiveShapeMode.ONGOING_CUSTOM_UNIT
        ),
        customProfile(
            "com.sino.care",
            liveShapeMode = ProfileLiveShapeMode.ONGOING_CUSTOM_UNIT,
            trendResourceViewNames = listOf("iv_cgm_trend", "arrow_iv"),
            trendResourceMap = sannuoTrendResources
        ),
        customProfile(
            "com.ottai.tag.cofoe",
            normalizeChineseDayPeriod = true,
            liveShapeMode = ProfileLiveShapeMode.FIXED_ID_ONGOING_PATTERN,
            notificationId = 0x2187,
            livePattern = outaiLivePattern,
            trendViewMap = outaiTrendViews,
            trendResourceViewNames = emptyList(),
            trendResourceMap = emptyMap()
        ),
        customProfile(
            "com.wondfohealth.cgm",
            liveShapeMode = ProfileLiveShapeMode.NEVER
        ),
        customProfile(
            "com.microtech.aidexx.bw",
            liveShapeMode = ProfileLiveShapeMode.ONGOING_CUSTOM_UNIT
        )
    ).associateBy(DeclarativeGlucoseProfile::packageName)

    fun forPackage(packageName: String): DeclarativeGlucoseProfile? = profiles[packageName]
    fun all(): List<DeclarativeGlucoseProfile> = profiles.values.toList()
}

/** Declarative classifier used by formal signed-profile output and migration parity tests. */
internal object ProfileGlucoseNotificationClassifier {
    private const val MAX_CANONICAL_CONTENT_LENGTH = 16 * 1024
    private val alertMarkers = listOf(
        "您的血糖偏低", "您的血糖偏高", "血糖偏低", "血糖偏高", "低血糖预警",
        "高血糖预警", "低血糖提醒", "高血糖提醒", "紧急低血糖", "血糖过低",
        "血糖过高", "血糖低于", "血糖高于", "快速下降提醒", "快速上升提醒",
        "glucose alert", "low glucose", "high glucose", "urgent low"
    )
    private val alertPattern = Regex(
        "(?:低|高)血糖|血糖.{0,12}(?:偏低|偏高|过低|过高|低于|高于)|" +
            "(?:low|high).{0,12}glucose|glucose.{0,12}(?:low|high)",
        RegexOption.IGNORE_CASE
    )
    private val sourceStatusMarkers = listOf(
        "蓝牙连接断开", "连接已断开", "设备已断开", "连接断开", "连接异常", "信号丢失",
        "传感器数据同步中", "数据同步中，请稍候", "正在同步传感器数据", "传感器连接中",
        "传感器初始化中", "传感器初始化异常", "传感器异常", "传感器暂时异常",
        "传感器已过期", "连接新的传感器", "血糖数据即将显示", "设备持续监测中", "监测已结束"
    )
    private val timePattern = Regex("(?<!\\d)(?:[01]?\\d|2[0-3]):[0-5]\\d(?!\\d)")
    private val unitBoundGlucosePattern = Regex(
        "(?<![-+\\d.])([0-9]{1,2}(?:\\.[0-9]+)?)\\s*" +
            "(?:\\|\\s*)?(?:[↗↑→↓↘]\\s*)?" +
            "(?:\\|\\s*)?mmol\\s*(?:[·/／]\\s*)?l?",
        RegexOption.IGNORE_CASE
    )

    fun classify(
        input: ProfileNotificationInput,
        suppliedProfile: DeclarativeGlucoseProfile? = null
    ): GlucoseNotificationClassifier.Result {
        if (input.isGroupSummary) {
            return result(GlucoseNotificationClassifier.Kind.GROUP_SUMMARY, "group_summary")
        }
        val profile = suppliedProfile ?: BuiltInGlucoseProfiles.forPackage(input.packageName)
            ?: return result(GlucoseNotificationClassifier.Kind.NOT_GLUCOSE, "unsupported_package")
        val exactCard = input.sisensingCard.takeIf {
            SiliconNotificationCardContract.isSupportedPackage(input.packageName)
        }
        if (exactCard != null && exactCard.sourcePackage != input.packageName) {
            return result(GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE, "silicon_card_source_mismatch")
        }
        if (exactCard != null && !exactCard.classification.isLiveReading) {
            return exactCard.classification
        }
        val content = (exactCard?.canonicalContent ?: input.raw).orEmpty()
            .replace("\n", " ").trim()
        if (content.isBlank()) {
            return result(GlucoseNotificationClassifier.Kind.NOT_GLUCOSE, "empty_content")
        }
        if (alertMarkers.any { content.contains(it, ignoreCase = true) } ||
            alertPattern.containsMatchIn(content)
        ) {
            return result(
                GlucoseNotificationClassifier.Kind.HISTORICAL_ALERT,
                "historical_glucose_alert"
            )
        }
        val displayedCardHasLiveReading = hasDisplayFirstLiveCard(input)
        if (!displayedCardHasLiveReading) {
            sourceStatusMarkers.firstOrNull {
                content.contains(it, ignoreCase = true)
            }?.let { marker ->
                return result(
                    GlucoseNotificationClassifier.Kind.SOURCE_STATUS,
                    "source_status:$marker",
                    timePattern.find(content)?.value
                )
            }
        }

        val primaryContent = when (profile.contentSource) {
            CanonicalContentSource.RAW -> content
            CanonicalContentSource.CUSTOM_VIEW -> (exactCard?.canonicalContent ?: input.customViewRaw)
                ?.replace("\n", " ")
                ?.trim()
        }
        val fallbackAllowed = when (profile.fallbackCondition) {
            CanonicalFallbackCondition.NEVER -> false
            CanonicalFallbackCondition.CUSTOM_VIEW_DECLARED -> input.hasCustomViewText
        }
        val fallbackContent = if (primaryContent == null && fallbackAllowed) {
            when (profile.fallbackContentSource) {
                CanonicalContentSource.RAW -> content
                CanonicalContentSource.CUSTOM_VIEW -> input.customViewRaw
                null -> null
            }
        } else {
            null
        }
        val extracted = (primaryContent ?: fallbackContent).orEmpty()
        val canonical = if (profile.normalizeChineseDayPeriod) {
            GlucoseTimeText.normalizeChineseDayPeriodTimes(extracted)
        } else {
            extracted
        }
        if (canonical.length > MAX_CANONICAL_CONTENT_LENGTH) {
            return result(
                GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE,
                "canonical_content_too_large"
            )
        }
        if (canonical.isBlank()) {
            return result(
                GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE,
                "missing_canonical_content"
            )
        }
        if (profile.unavailablePattern?.containsMatchIn(canonical) == true) {
            return result(
                GlucoseNotificationClassifier.Kind.SOURCE_STATUS,
                "source_status:glucose_unavailable"
            )
        }

        val measurementTimes = when (profile.timeParserMode) {
            ProfileTimeParserMode.ABSOLUTE_OR_ZH_RELATIVE ->
                GlucoseTimeText.extractDistinct(canonical, allowRelative = true)
            ProfileTimeParserMode.ABSOLUTE_HH_MM -> timePattern.findAll(canonical)
                .map(MatchResult::value)
                .distinct()
                .toList()
        }
        if (measurementTimes.size > 1) {
            return result(
                GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE,
                "multiple_measurement_times"
            )
        }
        val measurementTime = measurementTimes.singleOrNull()
        val values = unitBoundGlucosePattern.findAll(canonical)
            .map { it.groupValues[1].toDoubleOrNull() }
            .filterNotNull()
            .distinct()
            .toList()
        if (values.size > 1) {
            return result(
                GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE,
                "multiple_glucose_values",
                measurementTime
            )
        }
        val hasGlucoseWords = canonical.contains("血糖", ignoreCase = true) ||
            canonical.contains("glucose", ignoreCase = true) ||
            canonical.contains("mmol", ignoreCase = true)
        if (values.isEmpty() || (!hasGlucoseWords && !input.hasCustomViewText)) {
            return result(GlucoseNotificationClassifier.Kind.NOT_GLUCOSE, "no_glucose_measurement")
        }
        if (measurementTime == null) {
            return result(
                GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE,
                "missing_measurement_time"
            )
        }

        val verifiedShape = verifiedShape(profile, input, canonical)
        val explicitLiveMarker = canonical.contains("当前血糖", ignoreCase = true) ||
            canonical.contains("current glucose", ignoreCase = true)
        if (!input.hasCustomViewText && !explicitLiveMarker && !verifiedShape) {
            return result(
                GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE,
                "missing_live_reading_marker",
                measurementTime
            )
        }
        if (!verifiedShape) {
            return result(
                GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE,
                "source_profile_mismatch",
                measurementTime
            )
        }
        return result(
            GlucoseNotificationClassifier.Kind.LIVE_READING,
            "canonical_live_reading",
            measurementTime,
            canonical
        )
    }

    private fun hasDisplayFirstLiveCard(input: ProfileNotificationInput): Boolean {
        if (input.packageName !in displayFirstCustomViewPackages) return false
        val displayed = input.customViewRaw?.replace("\n", " ")?.trim().orEmpty()
        if (displayed.isBlank()) return false
        val values = unitBoundGlucosePattern.findAll(displayed)
            .map { it.groupValues[1].toDoubleOrNull() }
            .filterNotNull()
            .distinct()
            .toList()
        val times = timePattern.findAll(displayed)
            .map(MatchResult::value)
            .distinct()
            .toList()
        return values.size == 1 && times.size == 1
    }

    private val displayFirstCustomViewPackages = setOf("com.sisensing.omlgs1")

    private fun verifiedShape(
        profile: DeclarativeGlucoseProfile,
        input: ProfileNotificationInput,
        canonical: String
    ): Boolean = when (profile.liveShapeMode) {
        ProfileLiveShapeMode.CUSTOM_VIEW -> input.hasCustomViewText
        ProfileLiveShapeMode.FIXED_ID_ONGOING ->
            input.notificationId == profile.notificationId && input.isOngoing
        ProfileLiveShapeMode.FIXED_ID_ONGOING_PATTERN ->
            input.notificationId == profile.notificationId &&
                input.isOngoing &&
                input.hasCustomViewText &&
                profile.livePattern?.containsMatchIn(canonical) == true
        ProfileLiveShapeMode.FIXED_ID_CHANNEL_FOREGROUND ->
            input.notificationId == profile.notificationId &&
                input.notificationChannelId == profile.notificationChannelId &&
                input.isForegroundService &&
                input.hasCustomViewText &&
                unitBoundGlucosePattern.containsMatchIn(canonical)
        ProfileLiveShapeMode.ONGOING_CUSTOM_UNIT ->
            input.isOngoing &&
                input.hasCustomViewText &&
                unitBoundGlucosePattern.containsMatchIn(canonical)
        ProfileLiveShapeMode.NEVER -> false
    }

    private fun result(
        kind: GlucoseNotificationClassifier.Kind,
        reason: String,
        time: String? = null,
        canonical: String? = null
    ) = GlucoseNotificationClassifier.Result(kind, reason, time, canonical)
}

internal object ProfileClassifierShadowAudit {
    internal fun throttleKey(
        matches: Boolean,
        profileSource: String,
        sourcePackage: String
    ): String = "classifier_${if (matches) "match" else "mismatch"}_" +
        "${profileSource.lowercase()}_$sourcePackage"

    fun observe(
        context: Context,
        input: ProfileNotificationInput,
        legacy: GlucoseNotificationClassifier.Result
    ) {
        val provisionedProfile = BuiltInGlucoseProfiles.forPackage(input.packageName)
        val profileSource = if (provisionedProfile == null) "MIGRATION" else "SIGNED"
        val shadow = runCatching {
            ProfileGlucoseNotificationClassifier.classify(input, provisionedProfile)
        }
            .getOrElse { error ->
                BridgeEventStore.recordDetailedThrottled(
                    context,
                    category = "profile_shadow",
                    throttleKey = "classifier_failure_${input.packageName}_${error.javaClass.simpleName}",
                    stage = "classify",
                    outcome = "SHADOW_FAILED",
                    summary = "声明式血糖分类影子引擎执行失败，旧引擎继续独立工作",
                    details = mapOf(
                        "schemaVersion" to BuiltInGlucoseProfiles.SHADOW_SCHEMA_VERSION,
                        "profileSource" to profileSource,
                        "sourcePackage" to input.packageName,
                        "errorClass" to error.javaClass.name,
                        "rawContentIncluded" to false
                    ),
                    minIntervalMillis = 6 * 60 * 60_000L
                )
                return
            }
        val matches = legacy.kind == shadow.kind &&
            legacy.reason == shadow.reason &&
            legacy.measurementTimeText == shadow.measurementTimeText &&
            legacy.canonicalContent == shadow.canonicalContent
        BridgeEventStore.recordDetailedThrottled(
            context,
            category = "profile_shadow",
            throttleKey = throttleKey(matches, profileSource, input.packageName),
            stage = "classify",
            outcome = if (matches) "MATCH" else "MISMATCH",
            summary = if (matches) {
                "声明式血糖分类影子引擎与旧引擎一致（聚合采样）"
            } else {
                "声明式血糖分类影子引擎与旧引擎不一致，正式输出仍使用旧引擎"
            },
            details = mapOf(
                "schemaVersion" to BuiltInGlucoseProfiles.SHADOW_SCHEMA_VERSION,
                "profileSource" to profileSource,
                "sourcePackage" to input.packageName,
                "legacyKind" to legacy.kind.name,
                "shadowKind" to shadow.kind.name,
                "legacyReason" to legacy.reason,
                "shadowReason" to shadow.reason,
                "measurementTimeMatches" to
                    (legacy.measurementTimeText == shadow.measurementTimeText),
                "canonicalContentMatches" to (legacy.canonicalContent == shadow.canonicalContent),
                "rawContentIncluded" to false
            ),
            minIntervalMillis = if (matches) 6 * 60 * 60_000L else 5 * 60_000L
        )
    }
}
