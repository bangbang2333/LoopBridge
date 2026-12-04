package com.sam.closedloop.notification

import java.math.BigDecimal
import java.math.RoundingMode

/** Verified SiSensing notification protocols. Package differences are parameters, not new parsers. */
object SiliconNotificationCardContract {
    const val PACKAGE = "com.sisensing.sisensingcgm"
    const val LITE_PACKAGE = "com.sisensing.eco"
    const val HEALTH_PACKAGE = "com.sibionics.gstoc"
    const val LAYOUT = "common_notification_foreground_bs_info"
    const val HEALTH_LAYOUT = "notification_realtime_in_use"
    const val HEALTH_STATUS_LAYOUT = "notification_realtime_status"
    const val VALUE_VIEW = "tv_bs_value"
    const val TIME_VIEW = "tv_bs_time"
    const val TREND_VIEW = "iv_trend"
    const val CHANNEL = "cgm_bs_foreground_channel"
    enum class Profile(
        val packageName: String,
        val versionCode: Long,
        val versionName: String,
        val channel: String,
        val integerFloatMgDl: Boolean
    ) {
        DYNAMIC(PACKAGE, 86, "02.25.00.00", CHANNEL, false),
        LITE(LITE_PACKAGE, 39, "02.26.01.00", "bs_foreground_channel", true),
        HEALTH(HEALTH_PACKAGE, 16, "01.14.00.00", CHANNEL, true)
    }

    fun isSupportedPackage(packageName: String): Boolean =
        Profile.entries.any { it.packageName == packageName }

    fun forVersion(packageName: String, code: Long, name: String?): Profile? {
        // These exact Health releases share the inspected realtime/status layouts,
        // text formats and trend resources. The 01.15.01.00 APK was checked against
        // 01.15.00.00 on 2026-11-15; other version/name combinations remain unverified.
        if (packageName == HEALTH_PACKAGE &&
            ((code == 17L && name == "01.15.00.00") ||
                (code == 18L && name == "01.15.01.00"))
        ) {
            return Profile.HEALTH
        }
        return Profile.entries.firstOrNull {
            it.packageName == packageName && it.versionCode == code && it.versionName == name
        }
    }

    /** Light/night resources have the same enum semantics but different packaged drawables. */
    fun trendResourceNames(packageName: String, name: String): List<String> =
        if (packageName == LITE_PACKAGE && name in setOf(
                "arrow_bs_rd", "arrow_bs_sd", "arrow_bs_stable", "arrow_bs_syrg", "arrow_bs_rr"
            )
        ) listOf("${name}_white", name) else listOf(name)
    private val timePattern = Regex("(?:[01]\\d|2[0-3]):[0-5]\\d")
    private val valuePattern = Regex(
        "(?:当前血糖\\s*[:：]\\s*)?([0-9]{1,3}(?:\\.[0-9]+)?)\\s*" +
            "(mmol\\s*/\\s*l|mg\\s*/\\s*dl)",
        RegexOption.IGNORE_CASE
    )
    private val initializationPattern = Regex("传感器初始化中[，,]剩余[0-9]{1,2}分钟")
    private val healthInitializationPattern = Regex("传感器初始化中(?:[，,]?剩余[0-9]{1,3}分钟)?")
    private val healthTimePattern = Regex("(?:更新时间\\s*[：:]?\\s*)?((?:[01]\\d|2[0-3]):[0-5]\\d)")

    fun supports(versionCode: Long, versionName: String?): Boolean =
        versionCode == 86L && versionName == "02.25.00.00"

    enum class SourceStatus(val label: String) {
        WAITING_SENSOR("等待连接传感器"),
        INITIALIZING("传感器初始化中"),
        SYNCING("传感器数据同步中"),
        DISCONNECTED("蓝牙连接断开"),
        SENSOR_ABNORMAL("传感器异常"),
        EXPIRED("传感器已过期"),
        INVALID("传感器已失效"),
        EXTREME_HIGH("血糖极高，通知未提供数值"),
        EXTREME_LOW("血糖极低，通知未提供数值"),
        UNKNOWN("血糖源未提供数值")
    }

    data class Slot(
        val name: String,
        val layoutName: String?,
        val controlsPresent: Boolean,
        val valueText: String?,
        val timeText: String?,
        val valueVisible: Boolean,
        val timeVisible: Boolean,
        val trendVisible: Boolean,
        val trend: String? = null
    )

    data class Reading(
        val classification: GlucoseNotificationClassifier.Result,
        val slot: String? = null,
        val displayedValue: String? = null,
        val trend: String? = null,
        val status: SourceStatus? = null,
        val sourcePackage: String = PACKAGE
    ) {
        val canonicalContent: String? get() = classification.canonicalContent
    }

    fun read(
        notificationId: Int,
        channelId: String?,
        channelSupported: Boolean,
        foreground: Boolean,
        slots: List<Slot>,
        profile: Profile = Profile.DYNAMIC
    ): Reading {
        if (notificationId != 8888 || !foreground ||
            (channelSupported && channelId != profile.channel)
        ) return rejected("source_profile_mismatch").copy(sourcePackage = profile.packageName)

        val readings = slots.map { readSlot(it, profile) }
        val complete = readings.filter {
            it.classification.isLiveReading || it.status != null
        }
        if (complete.size > 1) {
            val first = complete.first()
            val conflict = complete.drop(1).any {
                it.classification.kind != first.classification.kind ||
                    it.canonicalContent != first.canonicalContent || it.status != first.status ||
                    (it.trend != null && first.trend != null && it.trend != first.trend)
            }
            if (conflict) return rejected("silicon_slot_conflict")
                .copy(sourcePackage = profile.packageName)
        }
        // Choose an entire slot. Never combine one slot's value with another slot's time/arrow.
        return (complete.firstOrNull { it.trend != null } ?: complete.firstOrNull()
            ?: readings.firstOrNull() ?: rejected("missing_canonical_content"))
            .copy(sourcePackage = profile.packageName)
    }

    private fun readSlot(slot: Slot, profile: Profile): Reading {
        val healthStatusSlot = profile == Profile.HEALTH && slot.layoutName == HEALTH_STATUS_LAYOUT
        val expectedLayout = if (profile == Profile.HEALTH) HEALTH_LAYOUT else LAYOUT
        if ((!healthStatusSlot && slot.layoutName != expectedLayout) || !slot.controlsPresent) {
            return rejected("source_profile_mismatch", slot.name)
        }
        if (!slot.valueVisible) return rejected("silicon_incomplete_card", slot.name)
        val displayed = slot.valueText?.trim().orEmpty()
        val match = valuePattern.matchEntire(displayed)
        // Health publishes sensor state in a separate layout, never a glucose-bearing slot.
        // Even a numeric-looking status/countdown must not enter the measurement path.
        if ((healthStatusSlot || (!slot.timeVisible && !slot.trendVisible && match == null)) &&
            displayed.isNotBlank()
        ) {
            val status = statusForText(displayed, profile)
            return Reading(
                classification = GlucoseNotificationClassifier.Result(
                    GlucoseNotificationClassifier.Kind.SOURCE_STATUS,
                    "source_status:silicon_${status.name.lowercase()}",
                    canonicalContent = displayed
                ),
                slot = slot.name,
                displayedValue = displayed,
                status = status
            )
        }
        if (match == null || !slot.timeVisible) {
            return rejected("silicon_incomplete_card", slot.name)
        }
        val displayedTime = slot.timeText?.trim().orEmpty()
        val time = if (profile == Profile.HEALTH) {
            healthTimePattern.matchEntire(displayedTime)?.groupValues?.get(1).orEmpty()
        } else displayedTime
        if (!timePattern.matches(time)) return rejected("silicon_incomplete_card", slot.name)
        val value = match.groupValues[1]
        val mgDl = match.groupValues[2].replace(" ", "").startsWith("mg", true)
        // Lite returns float from round(), then String.valueOf(float), e.g. "101.0".
        // Dynamic formats the rounded integer directly. Fractional mg/dL is not either contract.
        if (mgDl && value.contains('.') &&
            (!profile.integerFloatMgDl || value.substringAfter('.') != "0")
        ) return rejected("silicon_invalid_unit_value", slot.name)
        val normalized = if (mgDl) {
            // Invert this vendor's display conversion once, retaining more than one decimal.
            // Health's producer is packed; retain the bridge's existing mg/dL conversion
            // instead of assuming the verified Dynamic/Lite display conversion applies.
            val divisor = if (profile == Profile.HEALTH) "18.0182" else "18.016"
            BigDecimal(value).divide(BigDecimal(divisor), 12, RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString()
        } else {
            BigDecimal(value).stripTrailingZeros().toPlainString()
        }
        return Reading(
            classification = GlucoseNotificationClassifier.Result(
                GlucoseNotificationClassifier.Kind.LIVE_READING,
                "canonical_live_reading",
                measurementTimeText = time,
                canonicalContent = "当前血糖:$normalized mmol/L | $time"
            ),
            slot = slot.name,
            displayedValue = displayed,
            trend = slot.trend.takeIf { slot.trendVisible }
        )
    }

    internal fun statusForText(text: String, profile: Profile = Profile.DYNAMIC): SourceStatus {
        val normalized = text.filterNot(Char::isWhitespace).let {
            // The Lite producer uses 探头 while the Dynamic producer uses 传感器.
            if (profile == Profile.LITE) it.replace("探头", "传感器") else it
        }
        if (profile == Profile.HEALTH) return when (normalized) {
            "连接新的传感器以监测血糖" -> SourceStatus.WAITING_SENSOR
            "血糖数据即将显示", "传感器连接中，请稍候", "传感器连接中,请稍候" -> SourceStatus.SYNCING
            "传感器数据同步中，请稍候", "传感器数据同步中,请稍候" -> SourceStatus.SYNCING
            "蓝牙连接断开，点击进入APP查看", "蓝牙连接断开,点击进入APP查看" -> SourceStatus.DISCONNECTED
            "传感器异常，请更换", "传感器异常,请更换",
            "传感器初始化异常，请更换", "传感器初始化异常,请更换",
            "传感器暂时异常，请等待恢复", "传感器暂时异常,请等待恢复" -> SourceStatus.SENSOR_ABNORMAL
            "传感器已过期，请更换", "传感器已过期,请更换" -> SourceStatus.EXPIRED
            "血糖极高", "HI", "HIGH" -> SourceStatus.EXTREME_HIGH
            "血糖极低", "LO", "LOW" -> SourceStatus.EXTREME_LOW
            else -> if (healthInitializationPattern.matches(normalized)) {
                SourceStatus.INITIALIZING
            } else SourceStatus.UNKNOWN
        }
        return when (normalized) {
            "连接传感器以查看血糖数据" -> SourceStatus.WAITING_SENSOR
            "传感器数据同步中，请稍候", "传感器数据同步中,请稍候" -> SourceStatus.SYNCING
            "蓝牙连接断开，请及时处理", "蓝牙连接断开,请及时处理" -> SourceStatus.DISCONNECTED
            "传感器异常，请稍后再看", "传感器异常,请稍后再看" -> SourceStatus.SENSOR_ABNORMAL
            "传感器已过期" -> SourceStatus.EXPIRED
            "传感器已失效" -> SourceStatus.INVALID
            "血糖极高" -> SourceStatus.EXTREME_HIGH
            "血糖极低" -> SourceStatus.EXTREME_LOW
            else -> if (initializationPattern.matches(normalized)) {
                SourceStatus.INITIALIZING
            } else {
                SourceStatus.UNKNOWN
            }
        }
    }

    private fun rejected(reason: String, slot: String? = null) = Reading(
        GlucoseNotificationClassifier.Result(
            GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE, reason
        ),
        slot = slot
    )
}
