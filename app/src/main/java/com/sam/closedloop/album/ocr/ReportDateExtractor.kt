package com.sam.closedloop.album.ocr

import com.sam.closedloop.album.util.DateSuggestion
import java.util.Calendar
import java.util.Locale

data class RecognizedReportDate(
    val isoDate: String,
    val sourceText: String,
    val score: Int,
)

/** Chooses a report-related date instead of blindly accepting the first timestamp on a screenshot. */
object ReportDateExtractor {
    private val separatedDate = Regex(
        "(?<!\\d)((?:19|20)\\d{2})\\s*[-/.年]\\s*(\\d{1,2})\\s*[-/.月]\\s*(\\d{1,2})\\s*(?:日)?" +
            "(?=(?:[01]\\d|2[0-3]):[0-5]\\d|\\D|$)",
    )
    private val fullTimestamp = Regex(
        "(?<!\\d)(?:19|20)\\d{2}\\s*[-/.年]\\s*\\d{1,2}\\s*[-/.月]\\s*\\d{1,2}\\s*(?:日)?" +
            "(?:[01]\\d|2[0-3]):[0-5]\\d",
    )
    private val compactDate = Regex("(?<!\\d)((?:19|20)\\d{2})(\\d{2})(\\d{2})(?!\\d)")
    private val chineseMonthFirstDate = Regex(
        "(十一|十二|十|一|二|三|四|五|六|七|八|九|E)月\\s*(\\d{1,2})\\s*[,，]?\\s*((?:19|20)\\d{2})",
        RegexOption.IGNORE_CASE,
    )
    private val englishMonthFirstDate = Regex(
        "(?i)(Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:tember)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)\\s*(\\d{1,2})\\s*[,，]?\\s*((?:19|20)\\d{2})",
    )
    private val preferredLabels = listOf(
        "检查日期" to 130,
        "检验日期" to 125,
        "报告日期" to 120,
        "发布时间" to 120,
        "采样日期" to 115,
        "采集日期" to 115,
        "扫描日期" to 115,
        "送检日期" to 110,
        "就诊日期" to 105,
        "申请日期" to 95,
        "报告时间" to 90,
        "采样时间" to 90,
        "日期" to 55,
    )
    private val misleadingLabels = listOf("出生日期", "打印日期", "打印时间", "手机时间")
    private val reportPageMarkers = listOf(
        "检查报告详情", "报告详情", "报告内容仅供参考", "检查描述", "检查结果", "检验报告",
    )

    fun extract(candidates: List<OcrCandidate>, nowMillis: Long = System.currentTimeMillis()): RecognizedReportDate? {
        val maximumYear = Calendar.getInstance().apply { timeInMillis = nowMillis }.get(Calendar.YEAR) + 1
        val rows = candidates.sortedBy { it.topFraction }
        val hasReportPageContext = rows.any { row -> reportPageMarkers.any(row.text::contains) }
        return rows.mapIndexedNotNull { index, candidate ->
            val dates = findDates(candidate.text)
            dates.mapIndexedNotNull { dateIndex, (date, range) ->
                val year = date.substringBefore('-').toIntOrNull() ?: return@mapIndexedNotNull null
                if (year !in 1980..maximumYear || !DateSuggestion.isValid(date)) return@mapIndexedNotNull null
                val previousEnd = dates.getOrNull(dateIndex - 1)?.second?.last?.plus(1) ?: 0
                var context = candidate.text.substring(previousEnd, range.first)
                // Only borrow a nearby label-only row; never borrow a previous date's label.
                if (dateIndex == 0 && context.isBlank() && index > 0 &&
                    candidate.topFraction - rows[index - 1].bottomFraction in 0f..0.035f &&
                    findDates(rows[index - 1].text).isEmpty()
                ) context = rows[index - 1].text
                val normalizedContext = context.replace(Regex("\\s+"), "")
                val labels = preferredLabels + misleadingLabels.map { it to -160 }
                val nearest = labels.mapNotNull { (label, score) ->
                    normalizedContext.lastIndexOf(label).takeIf { it >= 0 }?.let {
                        Triple(it + label.length, label.length, score)
                    }
                }.maxWithOrNull(compareBy<Triple<Int, Int, Int>> { it.first }.thenBy { it.second })
                val labelScore = nearest?.third?.coerceAtLeast(0) ?: 0
                val misleadingPenalty = if (nearest?.third == -160) 160 else 0
                val positionBonus = ((1f - candidate.topFraction) * 15).toInt()
                val reportPageBonus = if (
                    labelScore == 0 && hasReportPageContext && candidate.topFraction < 0.35f &&
                    fullTimestamp.containsMatchIn(candidate.text)
                ) 80 else 0
                RecognizedReportDate(
                    isoDate = date,
                    sourceText = candidate.text,
                    score = labelScore + reportPageBonus + positionBonus - misleadingPenalty,
                )
            }
        }.flatten().maxWithOrNull(
            compareBy<RecognizedReportDate> { it.score }.thenBy { it.isoDate },
        )?.takeIf { it.score >= 5 }
    }

    private fun findDates(text: String): List<Pair<String, IntRange>> {
        val separated = separatedDate.findAll(text).mapNotNull { match ->
            normalize(match.groupValues[1], match.groupValues[2], match.groupValues[3])?.let { it to match.range }
        }
        val compact = compactDate.findAll(text).mapNotNull { match ->
            normalize(match.groupValues[1], match.groupValues[2], match.groupValues[3])?.let { it to match.range }
        }
        val chinese = chineseMonthFirstDate.findAll(text).mapNotNull { match ->
            normalize(match.groupValues[3], chineseMonthNumber(match.groupValues[1]).toString(), match.groupValues[2])
                ?.let { it to match.range }
        }
        val english = englishMonthFirstDate.findAll(text).mapNotNull { match ->
            normalize(match.groupValues[3], englishMonthNumber(match.groupValues[1]).toString(), match.groupValues[2])
                ?.let { it to match.range }
        }
        return (separated + compact + chinese + english).distinct().sortedBy { it.second.first }.toList()
    }

    private fun normalize(year: String, month: String, day: String): String? = runCatching {
        "%s-%02d-%02d".format(Locale.ROOT, year, month.toInt(), day.toInt())
    }.getOrNull()

    private fun chineseMonthNumber(value: String): Int = when (value) {
        "十" -> 10
        "十一" -> 11
        "十二" -> 12
        "E" -> 3
        "e" -> 3
        else -> "一二三四五六七八九".indexOf(value).plus(1)
    }

    private fun englishMonthNumber(value: String): Int = listOf(
        "jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec",
    ).indexOf(value.take(3).lowercase(Locale.ROOT)).plus(1)
}
