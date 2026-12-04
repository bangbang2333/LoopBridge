package com.sam.closedloop.data

import com.sam.closedloop.notification.GlucoseNotification
import com.sam.closedloop.notification.GlucoseTimeText
import com.sam.closedloop.notification.ParsedGlucoseValidator
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.roundToInt

object GlucoseMeasurement {
    private const val DAY_MILLIS = 24 * 60 * 60 * 1_000L
    private const val MAX_FUTURE_SKEW_MILLIS = 5 * 60 * 1_000L
    private const val ONE_MINUTE_MILLIS = 60_000L
    private val glucosePattern = Regex("([0-9]+(?:\\.[0-9]+)?)")
    private val timePattern = Regex("^(?:[01]?\\d|2[0-3]):[0-5]\\d$")

    fun rawValueMmolL(notification: GlucoseNotification): Double? =
        glucosePattern.find(notification.valueText)?.value?.toDoubleOrNull()

    fun valueMmolL(notification: GlucoseNotification): Double? {
        val raw = rawValueMmolL(notification) ?: return null
        val effective = if (notification.correctionApplied) {
            round((raw + notification.correctionOffsetMmolL) * 10.0) / 10.0
        } else {
            raw
        }
        return effective.takeIf(ParsedGlucoseValidator::isValueInRange)
    }

    fun rawValueMgDl(notification: GlucoseNotification): Int? =
        rawValueMmolL(notification)?.let { (it * 18.0182).roundToInt() }

    fun valueMgDl(notification: GlucoseNotification): Int? =
        valueMmolL(notification)?.let { (it * 18.0182).roundToInt() }

    fun measuredAtMillis(notification: GlucoseNotification): Long {
        val relativeTimeSupported =
            notification.sourcePackage == GlucoseSourceStore.MICROTECH_PACKAGE ||
                notification.sourcePackage == GlucoseSourceStore.MICROTECH_DONGTAI_PACKAGE
        return measuredAtMillis(
            displayTime = notification.glucoseTimeText,
            postTimeMillis = notification.postTimeMillis,
            readAtMillis = notification.readAtMillis,
            relativeTimeSupported = relativeTimeSupported,
            sourcePackage = notification.sourcePackage
        )
    }

    internal fun measuredAtMillis(
        displayTime: String?,
        postTimeMillis: Long,
        readAtMillis: Long,
        relativeTimeSupported: Boolean,
        sourcePackage: String? = null
    ): Long {
        displayTime ?: return postTimeMillis
        if (relativeTimeSupported) {
            GlucoseTimeText.relativeAgeMinutes(displayTime)?.let { ageMinutes ->
                val referenceTime = postTimeMillis
                    .takeIf { it > 0L }
                    ?: readAtMillis
                val referenceMinute = Math.floorDiv(
                    referenceTime,
                    ONE_MINUTE_MILLIS
                ) * ONE_MINUTE_MILLIS
                return referenceMinute - ageMinutes * ONE_MINUTE_MILLIS
            }
        }
        if (!timePattern.matches(displayTime)) return postTimeMillis
        val (hour, minute) = displayTime.split(":").map(String::toInt)
        // Silicon notifications can expose the next minute before their post clock reaches it.
        // Anchor date resolution and minute correction to the original post time so rereading
        // the same notification cannot produce a second measurement when that minute arrives.
        val stableSiliconReference =
            sourcePackage == GlucoseSourceStore.SILICON_Q_PACKAGE ||
                sourcePackage == GlucoseSourceStore.SILICON_DYNAMIC_PACKAGE ||
                sourcePackage == GlucoseSourceStore.SILICON_HEALTH_PACKAGE
        val referenceTime = if (stableSiliconReference && postTimeMillis > 0L) {
            postTimeMillis
        } else {
            maxOf(postTimeMillis, readAtMillis)
        }
        val sameDate = Calendar.getInstance().apply {
            timeInMillis = referenceTime
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        // CGM notifications expose only HH:mm. Build full timestamps for yesterday, today and
        // tomorrow, then choose the closest one that is not meaningfully in the future. This
        // prevents a stale "yesterday 19:18" notification read at "today 11:18" from becoming
        // a future reading at "today 19:18". Tomorrow remains a candidate only for a few
        // minutes of clock skew around midnight.
        val measuredAt = listOf(sameDate - DAY_MILLIS, sameDate, sameDate + DAY_MILLIS)
            .filter { it <= referenceTime + MAX_FUTURE_SKEW_MILLIS }
            .minByOrNull { abs(referenceTime - it) }
            ?: postTimeMillis
        /*
         * Some CGM apps round an ahead-running source clock to the next displayed minute.
         * Keeping 09:48 for a notification observed at 09:47:13 creates future readings and
         * distorts trend ordering. Moving exactly one minute back preserves a stable,
         * minute-aligned identity instead of clamping to a different readAt on every refresh.
         */
        // Omron's custom notification card exposes its measurement minute directly. Preserve
        // that displayed HH:mm even when the callback arrives just before the minute boundary;
        // the generic ahead-running-clock correction remains unchanged for every other source.
        return if (sourcePackage != GlucoseSourceStore.OMRON_DYNAMIC_PACKAGE &&
            measuredAt > referenceTime &&
            measuredAt - referenceTime <= ONE_MINUTE_MILLIS
        ) {
            measuredAt - ONE_MINUTE_MILLIS
        } else {
            measuredAt
        }
    }
}
