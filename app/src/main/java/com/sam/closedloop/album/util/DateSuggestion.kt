package com.sam.closedloop.album.util

import com.sam.closedloop.album.data.ReportDateSource
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DateSuggestion {
    private val fileDate = Regex("(?<!\\d)((?:19|20)\\d{2})[-_.年](\\d{1,2})[-_.月](\\d{1,2})(?:日)?(?!\\d)")
    private val compactDate = Regex("(?<!\\d)((?:19|20)\\d{2})(\\d{2})(\\d{2})(?!\\d)")
    private val validDate = Regex("(?:19|20)\\d{2}-(?:0[1-9]|1[0-2])-(?:0[1-9]|[12]\\d|3[01])")

    data class Suggestion(val isoDate: String, val source: ReportDateSource)

    fun suggestFromFileName(name: String, fallbackMillis: Long = System.currentTimeMillis()): Suggestion {
        fileDate.find(name)?.let { match ->
            normalize(match.groupValues[1], match.groupValues[2], match.groupValues[3])
                .takeIf(::isValid)?.let { return Suggestion(it, ReportDateSource.FILE_NAME) }
        }
        compactDate.find(name)?.let { match ->
            normalize(match.groupValues[1], match.groupValues[2], match.groupValues[3])
                .takeIf(::isValid)?.let { return Suggestion(it, ReportDateSource.FILE_NAME) }
        }
        return Suggestion(
            SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(fallbackMillis)),
            ReportDateSource.FALLBACK_TODAY,
        )
    }

    fun fromFileName(name: String, fallbackMillis: Long = System.currentTimeMillis()): String =
        suggestFromFileName(name, fallbackMillis).isoDate

    fun isValid(value: String): Boolean {
        if (!validDate.matches(value)) return false
        val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { isLenient = false }
        return runCatching { formatter.parse(value) }.getOrNull() != null
    }

    private fun normalize(year: String, month: String, day: String): String =
        "%s-%02d-%02d".format(Locale.ROOT, year, month.toInt(), day.toInt())
}
