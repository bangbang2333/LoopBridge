package com.sam.closedloop.notification

/**
 * Separates a CGM's canonical live reading from alerts and notification-group history.
 *
 * Alert notifications often contain a perfectly valid mmol/L number, but they are not a
 * realtime data feed and may remain active for many hours.  The bridge therefore requires a
 * measurement time and a realtime-notification marker for every supported source.
 */
object GlucoseNotificationClassifier {
    enum class Kind {
        LIVE_READING,
        SOURCE_STATUS,
        HISTORICAL_ALERT,
        GROUP_SUMMARY,
        AMBIGUOUS_GLUCOSE,
        NOT_GLUCOSE
    }

    data class Result(
        val kind: Kind,
        val reason: String,
        val measurementTimeText: String? = null,
        /** Exact notification region that may be parsed after classification succeeds. */
        val canonicalContent: String? = null
    ) {
        val isLiveReading: Boolean get() = kind == Kind.LIVE_READING
    }

    fun classify(
        packageName: String,
        raw: String?,
        hasCustomViewText: Boolean,
        isGroupSummary: Boolean,
        notificationId: Int? = null,
        isOngoing: Boolean = false,
        isForegroundService: Boolean = false,
        customViewRaw: String? = null,
        notificationChannelId: String? = null,
        sisensingCard: SiliconNotificationCardContract.Reading? = null
    ): Result {
        if (isGroupSummary) return Result(Kind.GROUP_SUMMARY, "group_summary")
        if (packageName !in SUPPORTED_PACKAGES) {
            return Result(Kind.NOT_GLUCOSE, "unsupported_package")
        }

        val exactCard = sisensingCard.takeIf {
            SiliconNotificationCardContract.isSupportedPackage(packageName)
        }
        if (exactCard != null && exactCard.sourcePackage != packageName) {
            return Result(Kind.AMBIGUOUS_GLUCOSE, "silicon_card_source_mismatch")
        }
        if (exactCard != null && !exactCard.classification.isLiveReading) {
            return exactCard.classification
        }
        val content = (exactCard?.canonicalContent ?: raw).orEmpty().replace("\n", " ").trim()
        if (content.isBlank()) return Result(Kind.NOT_GLUCOSE, "empty_content")
        if (ALERT_MARKERS.any { content.contains(it, ignoreCase = true) } ||
            ALERT_PATTERN.containsMatchIn(content)
        ) {
            return Result(Kind.HISTORICAL_ALERT, "historical_glucose_alert")
        }
        val displayedCardHasLiveReading = hasDisplayFirstLiveCard(packageName, customViewRaw)
        if (!displayedCardHasLiveReading) {
            SOURCE_STATUS_MARKERS.firstOrNull { marker ->
                content.contains(marker, ignoreCase = true)
            }?.let { marker ->
                return Result(
                    Kind.SOURCE_STATUS,
                    "source_status:$marker",
                    TIME_PATTERN.find(content)?.value
                )
            }
        }

        // All custom-RemoteViews sources are parsed only from the rendered CGM card. Extras,
        // titles and ticker text may contain alarm thresholds, app versions or stale values.
        val extractedCanonicalContent = when (packageName) {
            YUWELL_PACKAGE -> content
            else -> (exactCard?.canonicalContent ?: customViewRaw)?.replace("\n", " ")?.trim()
                ?: content.takeIf { hasCustomViewText }
        }.orEmpty()
        // Outai follows the phone's 12/24-hour display setting and may render Chinese day
        // periods such as "下午1:20". Normalize only this verified source family so every
        // other CGM profile retains its existing acceptance and timestamp behavior.
        val canonicalContent = if (packageName == OUTAI_PACKAGE ||
            packageName == COFOE_OUTAI_PACKAGE
        ) {
            GlucoseTimeText.normalizeChineseDayPeriodTimes(extractedCanonicalContent)
        } else {
            extractedCanonicalContent
        }
        if (canonicalContent.isBlank()) {
            return Result(Kind.AMBIGUOUS_GLUCOSE, "missing_canonical_content")
        }
        // Microtech renders a stable foreground placeholder when CGM monitoring is disconnected
        // or has not been activated. This is an explicit source state, not a partially-rendered
        // card, so it must not enter the transient RemoteViews reread loop.
        if ((packageName == MICROTECH_PACKAGE ||
                packageName == MICROTECH_DONGTAI_PACKAGE) &&
            MICROTECH_UNAVAILABLE_PATTERN.containsMatchIn(canonicalContent)
        ) {
            return Result(Kind.SOURCE_STATUS, "source_status:glucose_unavailable")
        }

        val allowRelativeTime = packageName == MICROTECH_PACKAGE ||
            packageName == MICROTECH_DONGTAI_PACKAGE
        val measurementTimes = if (allowRelativeTime) {
            GlucoseTimeText.extractDistinct(canonicalContent, allowRelative = true)
        } else {
            TIME_PATTERN.findAll(canonicalContent)
                .map(MatchResult::value)
                .distinct()
                .toList()
        }
        if (measurementTimes.size > 1) {
            return Result(Kind.AMBIGUOUS_GLUCOSE, "multiple_measurement_times")
        }
        val measurementTime = measurementTimes.singleOrNull()
        val unitBoundValues = UNIT_BOUND_GLUCOSE_PATTERN.findAll(canonicalContent)
            .map { it.groupValues[1].toDoubleOrNull() }
            .filterNotNull()
            .distinct()
            .toList()
        if (unitBoundValues.size > 1) {
            return Result(
                Kind.AMBIGUOUS_GLUCOSE,
                "multiple_glucose_values",
                measurementTime
            )
        }
        val hasValue = unitBoundValues.isNotEmpty()
        val hasGlucoseWords = canonicalContent.contains("血糖", ignoreCase = true) ||
            canonicalContent.contains("glucose", ignoreCase = true) ||
            canonicalContent.contains("mmol", ignoreCase = true)

        if (!hasValue || (!hasGlucoseWords && !hasCustomViewText)) {
            return Result(Kind.NOT_GLUCOSE, "no_glucose_measurement")
        }
        if (measurementTime == null) {
            return Result(Kind.AMBIGUOUS_GLUCOSE, "missing_measurement_time")
        }

        val hasExplicitLiveMarker = canonicalContent.contains("当前血糖", ignoreCase = true) ||
            canonicalContent.contains("current glucose", ignoreCase = true)
        // Trend text/icons are optional presentation data for every source. A source profile may
        // constrain notification identity and canonical value/time shape, but never require a
        // particular trend word or arrow before accepting the glucose measurement.
        val hasVerifiedSourceShape = when (packageName) {
            // These two sources were already verified in production before experimental source
            // profiles existed. Preserve their legacy custom-card acceptance and apply the new
            // strict profile rules only to newly added, unverified sources.
            SILICON_Q_PACKAGE, SILICON_DYNAMIC_PACKAGE -> hasCustomViewText
            // The verified foreground card has a stable package/id/ongoing identity. Trend text
            // is presentation-only and has changed between "快速" and "迅速" in production, so
            // it must never decide whether an otherwise unique value + time is accepted.
            YUWELL_PACKAGE -> notificationId == YUWELL_FOREGROUND_NOTIFICATION_ID && isOngoing
            OUTAI_PACKAGE, COFOE_OUTAI_PACKAGE ->
                notificationId == OUTAI_FOREGROUND_NOTIFICATION_ID &&
                isOngoing &&
                hasCustomViewText &&
                OUTAI_LIVE_PATTERN.containsMatchIn(canonicalContent)
            // Verified against the GS1 Pro foreground card on a real device. Its RemoteViews
            // exposes only the value, unit and measurement time; the app title is shown by the
            // system outside that view, and the framework does not set FLAG_ONGOING_EVENT.
            // Keep this source bounded by its fixed foreground notification identity instead.
            SILICON_HEALTH_PACKAGE, OMRON_DYNAMIC_PACKAGE ->
                notificationId == SILICON_HEALTH_FOREGROUND_NOTIFICATION_ID &&
                notificationChannelId == SILICON_HEALTH_FOREGROUND_CHANNEL &&
                isForegroundService &&
                hasCustomViewText &&
                UNIT_BOUND_GLUCOSE_PATTERN.containsMatchIn(canonicalContent)
            // Static inspection of both Microtech apps confirms their custom notification
            // layouts expose value, unit and time. Until a live sensor notification confirms a
            // stable ID/channel, retain the stricter ongoing-card requirement.
            MICROTECH_PACKAGE, MICROTECH_DONGTAI_PACKAGE, BEIWEN_PACKAGE -> isOngoing &&
                hasCustomViewText &&
                UNIT_BOUND_GLUCOSE_PATTERN.containsMatchIn(canonicalContent)
            SANNUO_PACKAGE -> isOngoing &&
                hasCustomViewText &&
                UNIT_BOUND_GLUCOSE_PATTERN.containsMatchIn(canonicalContent)
            // Version 1.5.5 exposes only "设备持续监测中" in notification 0x22/channel
            // "0x11". Its other glucose-bearing notifications are threshold/rate alerts, so
            // there is no safe live-reading profile to accept until a real sensor notification
            // proves that a separate canonical value card exists.
            WONDFO_PACKAGE -> false
            else -> false
        }
        if (!hasCustomViewText &&
            !hasExplicitLiveMarker &&
            !hasVerifiedSourceShape
        ) {
            return Result(Kind.AMBIGUOUS_GLUCOSE, "missing_live_reading_marker", measurementTime)
        }
        if (packageName in STRICT_PROFILE_PACKAGES && !hasVerifiedSourceShape) {
            return Result(Kind.AMBIGUOUS_GLUCOSE, "source_profile_mismatch", measurementTime)
        }
        return Result(
            Kind.LIVE_READING,
            "canonical_live_reading",
            measurementTime,
            canonicalContent
        )
    }

    /** Omron can retain an outer connection-state message while its rendered card is still live. */
    private fun hasDisplayFirstLiveCard(packageName: String, customViewRaw: String?): Boolean {
        if (packageName !in DISPLAY_FIRST_CUSTOM_VIEW_PACKAGES) return false
        val displayed = customViewRaw?.replace("\n", " ")?.trim().orEmpty()
        if (displayed.isBlank()) return false
        val values = UNIT_BOUND_GLUCOSE_PATTERN.findAll(displayed)
            .map { it.groupValues[1].toDoubleOrNull() }
            .filterNotNull()
            .distinct()
            .toList()
        val times = TIME_PATTERN.findAll(displayed)
            .map(MatchResult::value)
            .distinct()
            .toList()
        return values.size == 1 && times.size == 1
    }

    private val SUPPORTED_PACKAGES = setOf(
        SILICON_Q_PACKAGE,
        SILICON_DYNAMIC_PACKAGE,
        SILICON_HEALTH_PACKAGE,
        OMRON_DYNAMIC_PACKAGE,
        YUWELL_PACKAGE,
        OUTAI_PACKAGE,
        COFOE_OUTAI_PACKAGE,
        MICROTECH_PACKAGE,
        MICROTECH_DONGTAI_PACKAGE,
        SANNUO_PACKAGE,
        WONDFO_PACKAGE,
        BEIWEN_PACKAGE
    )
    private val STRICT_PROFILE_PACKAGES =
        setOf(
            SILICON_Q_PACKAGE,
            SILICON_DYNAMIC_PACKAGE,
            YUWELL_PACKAGE,
            OUTAI_PACKAGE,
            COFOE_OUTAI_PACKAGE,
            SILICON_HEALTH_PACKAGE,
            OMRON_DYNAMIC_PACKAGE,
            MICROTECH_PACKAGE,
            MICROTECH_DONGTAI_PACKAGE,
            SANNUO_PACKAGE,
            WONDFO_PACKAGE,
            BEIWEN_PACKAGE
        )
    private val DISPLAY_FIRST_CUSTOM_VIEW_PACKAGES = setOf(OMRON_DYNAMIC_PACKAGE)
    private val ALERT_MARKERS = listOf(
        "您的血糖偏低",
        "您的血糖偏高",
        "血糖偏低",
        "血糖偏高",
        "低血糖预警",
        "高血糖预警",
        "低血糖提醒",
        "高血糖提醒",
        "紧急低血糖",
        "血糖过低",
        "血糖过高",
        "血糖低于",
        "血糖高于",
        "快速下降提醒",
        "快速上升提醒",
        "glucose alert",
        "low glucose",
        "high glucose",
        "urgent low"
    )
    private val ALERT_PATTERN = Regex(
        "(?:低|高)血糖|血糖.{0,12}(?:偏低|偏高|过低|过高|低于|高于)|" +
            "(?:low|high).{0,12}glucose|glucose.{0,12}(?:low|high)",
        RegexOption.IGNORE_CASE
    )
    private val SOURCE_STATUS_MARKERS = listOf(
        "蓝牙连接断开",
        "连接已断开",
        "设备已断开",
        "连接断开",
        "连接异常",
        "信号丢失",
        "传感器数据同步中",
        "数据同步中，请稍候",
        "正在同步传感器数据",
        "传感器连接中",
        "传感器初始化中",
        "传感器初始化异常",
        "传感器异常",
        "传感器暂时异常",
        "传感器已过期",
        "连接新的传感器",
        "血糖数据即将显示",
        "设备持续监测中",
        "监测已结束"
    )
    private val TIME_PATTERN = Regex("(?<!\\d)(?:[01]?\\d|2[0-3]):[0-5]\\d(?!\\d)")
    private val OUTAI_LIVE_PATTERN = Regex(
        "更新时间\\s*[：:]\\s*(?:[01]?\\d|2[0-3]):[0-5]\\d.*" +
            "[0-9]{1,2}(?:\\.[0-9]+)?\\s*(?:\\|\\s*)?(?:[↗↑→↓↘])?" +
            "\\s*(?:\\|\\s*)?mmol/L",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val UNIT_BOUND_GLUCOSE_PATTERN = Regex(
        "(?<![-+\\d.])([0-9]{1,2}(?:\\.[0-9]+)?)\\s*" +
            "(?:\\|\\s*)?(?:[↗↑→↓↘]\\s*)?" +
            "(?:\\|\\s*)?mmol\\s*(?:[·/／]\\s*)?l?",
        RegexOption.IGNORE_CASE
    )
    private val MICROTECH_UNAVAILABLE_PATTERN = Regex(
        "(?<![-+\\d.])--(?:\\.-)?\\s*(?:\\|\\s*)?" +
            "mmol\\s*(?:[·/／]\\s*)?l?",
        RegexOption.IGNORE_CASE
    )
    private const val YUWELL_PACKAGE = "com.yuwell.cgm"
    private const val SILICON_Q_PACKAGE = "com.sisensing.eco"
    private const val SILICON_DYNAMIC_PACKAGE = "com.sisensing.sisensingcgm"
    private const val OUTAI_PACKAGE = "com.ottai.tag"
    private const val COFOE_OUTAI_PACKAGE = "com.ottai.tag.cofoe"
    private const val SILICON_HEALTH_PACKAGE = "com.sibionics.gstoc"
    private const val OMRON_DYNAMIC_PACKAGE = "com.sisensing.omlgs1"
    private const val MICROTECH_PACKAGE = "com.microtech.aidexx"
    private const val MICROTECH_DONGTAI_PACKAGE = "com.microtechmd.cgms"
    private const val SANNUO_PACKAGE = "com.sino.care"
    private const val WONDFO_PACKAGE = "com.wondfohealth.cgm"
    private const val BEIWEN_PACKAGE = "com.microtech.aidexx.bw"
    private const val SILICON_HEALTH_FOREGROUND_NOTIFICATION_ID = 8888
    private const val SILICON_HEALTH_FOREGROUND_CHANNEL = "cgm_bs_foreground_channel"
    private const val YUWELL_FOREGROUND_NOTIFICATION_ID = 1
    private const val OUTAI_FOREGROUND_NOTIFICATION_ID = 0x2187
}
