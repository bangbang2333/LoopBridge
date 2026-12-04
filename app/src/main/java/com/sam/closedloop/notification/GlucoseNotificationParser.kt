package com.sam.closedloop.notification

internal data class ParsedGlucose(val valueText: String, val arrowText: String?)

/** Migration-only parser retained for non-formal builds and legacy parity tests. */
internal object GlucoseNotificationParser {

    @Suppress("UNUSED_PARAMETER")
    fun parse(
        raw: String,
        imageTrend: String?,
        hasCustomViewText: Boolean
    ): ParsedGlucose? {
        val normalized = raw.replace(" ", "")
        val value = MMOL_PATTERN.find(raw)?.groupValues?.get(1) ?: return null
        val textTrend = when {
            normalized.contains("↗") -> "↗"
            normalized.contains("↘") -> "↘"
            normalized.contains("↑") ||
                normalized.contains("快速升高") ||
                normalized.contains("迅速升高") ||
                normalized.contains("缓慢升高") -> "↑"
            normalized.contains("↓") ||
                normalized.contains("快速下降") ||
                normalized.contains("迅速下降") ||
                normalized.contains("缓慢下降") -> "↓"
            normalized.contains("→") || normalized.contains("维持稳定状态") -> "→"
            else -> null
        }
        return ParsedGlucose("$value mmol/L", textTrend ?: imageTrend)
    }

    private val MMOL_PATTERN = Regex(
        "(?<![-+\\d.])([0-9]{1,2}(?:\\.[0-9]+)?)\\s*" +
            "(?:\\|\\s*)?(?:[↗↑→↓↘]\\s*)?" +
            "(?:\\|\\s*)?mmol\\s*(?:[·/／]\\s*)?l?",
        RegexOption.IGNORE_CASE
    )
}
