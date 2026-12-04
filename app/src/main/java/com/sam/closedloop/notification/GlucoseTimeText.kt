package com.sam.closedloop.notification

/** Parsing helpers for the time text rendered inside a CGM notification card. */
object GlucoseTimeText {
    private const val ONE_MINUTE_MILLIS = 60_000L
    private val absolutePattern = Regex("(?<!\\d)(?:[01]?\\d|2[0-3]):[0-5]\\d(?!\\d)")
    private val chineseDayPeriodPattern = Regex(
        "(?<!\\d)(上午|下午|晚上|早上|凌晨|中午)\\s*" +
            "([0-9]{1,2})\\s*[:：]\\s*([0-5]\\d)(?!\\d)"
    )
    private val relativePattern = Regex(
        "(?<!\\d)(?:刚刚|([0-9]{1,2})[\\s\\u00A0\\u202F]*分钟前)(?!\\d)"
    )

    fun extractDistinct(content: String, allowRelative: Boolean): List<String> = buildList {
        absolutePattern.findAll(content).forEach { add(it.value) }
        if (allowRelative) {
            relativePattern.findAll(content).forEach { match ->
                add(canonicalRelativeText(match))
            }
        }
    }.distinct()

    fun contains(content: String, allowRelative: Boolean): Boolean =
        absolutePattern.containsMatchIn(content) ||
            (allowRelative && relativePattern.containsMatchIn(content))

    fun containsRelative(content: String): Boolean = relativePattern.containsMatchIn(content)

    /**
     * Converts Chinese 12-hour day periods rendered by the Outai notification card to HH:mm.
     * Invalid combinations such as "下午19:00" are left untouched so strict source
     * classification rejects them instead of inventing a measurement time.
     */
    fun normalizeChineseDayPeriodTimes(content: String): String =
        chineseDayPeriodPattern.replace(content) { match ->
            val period = match.groupValues[1]
            val hour12 = match.groupValues[2].toIntOrNull()
            val minute = match.groupValues[3].toIntOrNull()
            if (hour12 == null || hour12 !in 1..12 || minute == null) {
                match.value
            } else {
                val hour24 = when (period) {
                    "下午", "晚上", "中午" -> if (hour12 == 12) 12 else hour12 + 12
                    "上午", "早上", "凌晨" -> if (hour12 == 12) 0 else hour12
                    else -> hour12
                }
                "${hour24.toString().padStart(2, '0')}:" +
                    minute.toString().padStart(2, '0')
            }
        }

    fun relativeAgeMinutes(timeText: String): Int? {
        val match = relativePattern.matchEntire(timeText.trim()) ?: return null
        return match.groupValues[1].takeIf(String::isNotBlank)?.toIntOrNull() ?: 0
    }

    /**
     * Replaces a changing relative label with its inferred measurement minute. A source that
     * repeatedly posts "刚刚", then "1 分钟前", still produces one semantic notification
     * identity instead of being reprocessed on every refresh.
     */
    fun normalizeRelativeForFingerprint(content: String, referenceTimeMillis: Long): String =
        relativePattern.replace(content) { match ->
            val ageMinutes = match.groupValues[1]
                .takeIf(String::isNotBlank)
                ?.toLongOrNull()
                ?: 0L
            val referenceMinute = Math.floorDiv(
                referenceTimeMillis,
                ONE_MINUTE_MILLIS
            ) * ONE_MINUTE_MILLIS
            "@measurement-minute:${referenceMinute - ageMinutes * ONE_MINUTE_MILLIS}"
        }

    private fun canonicalRelativeText(match: MatchResult): String =
        match.groupValues[1].takeIf(String::isNotBlank)?.let { "$it 分钟前" } ?: "刚刚"
}
