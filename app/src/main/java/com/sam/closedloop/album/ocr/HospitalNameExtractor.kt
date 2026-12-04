package com.sam.closedloop.album.ocr

/** Conservatively reads a hospital name from the heading area of a report. */
object HospitalNameExtractor {
    private val labelPattern = Regex(
        "(?:医院名称|医疗机构|机构名称|就诊医院)[:：]?([\\u3400-\\u9FFFA-Za-z0-9·（）()]{2,40}?医院)",
        RegexOption.IGNORE_CASE,
    )
    private val headingPattern = Regex(
        "^([\\u3400-\\u9FFFA-Za-z0-9·（）()]{2,40}?医院)",
        RegexOption.IGNORE_CASE,
    )
    private val leadingReportWords = Regex(
        "^(?:检验报告|检查报告|体检报告|报告详情|报告单|医院名称|医疗机构|机构名称|就诊医院)[:：]?",
    )
    private val institutionMarkers = Regex("大学|医学院|附属|人民|中心|中医|协和|妇幼|儿童|肿瘤|口腔")
    private val invalidNameWords = Regex("姓名|患者|病人|医生|科室|项目|结果|参考|日期|时间|电话|地址")
    private val reportSuffix = Regex("检验报告|检查报告|体检报告|报告单|报告详情")
    private val whitespace = Regex("\\s+")

    fun extract(candidates: List<OcrCandidate>): String? = candidates.asSequence()
        .filter { it.topFraction <= 0.36f }
        .mapNotNull(::candidateName)
        .distinctBy { it.name }
        .sortedWith(compareByDescending<RankedName> { it.score }.thenBy { it.topFraction })
        .firstOrNull()
        ?.takeIf { it.score >= 5 }
        ?.name

    private fun candidateName(candidate: OcrCandidate): RankedName? {
        var line = candidate.text
            .replace('華', '华')
            .replace('學', '学')
            .replace('濟', '济')
            .replace('醫', '医')
            .replace('屬', '属')
            .replace(whitespace, "")
            .trim('，', ',', '；', ';', '|', '。')
        if (line.isBlank()) return null

        var removedPrefix = true
        while (removedPrefix) {
            val shortened = line.replaceFirst(leadingReportWords, "")
            removedPrefix = shortened != line
            line = shortened
        }

        val labeled = labelPattern.find(line)
        val match = labeled ?: headingPattern.find(line) ?: return null
        val name = match.groupValues[1].trim('：', ':', '，', ',', '；', ';')
        if (name.length !in 4..42 || invalidNameWords.containsMatchIn(name)) return null
        if (name.startsWith("检验") || name.startsWith("检查") || name.startsWith("体检") || name.startsWith("报告")) {
            return null
        }

        var score = when {
            candidate.topFraction <= 0.12f -> 4
            candidate.topFraction <= 0.24f -> 3
            else -> 1
        }
        score += if (name.length <= 26) 2 else 1
        if (institutionMarkers.containsMatchIn(name)) score += 2
        if (labeled != null) score += 2
        if (reportSuffix.containsMatchIn(line.substring(match.range.last + 1))) score += 1
        if (candidate.confidence >= 0.5f) score += 1
        return RankedName(name, score, candidate.topFraction)
    }

    private data class RankedName(val name: String, val score: Int, val topFraction: Float)
}
