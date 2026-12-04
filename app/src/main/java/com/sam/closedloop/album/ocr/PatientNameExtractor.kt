package com.sam.closedloop.album.ocr

data class PatientNameResult(
    val name: String,
    val confidence: Int,
    val needsReview: Boolean,
)

/** Extracts a labelled patient name while rejecting staff and identifier rows. */
object PatientNameExtractor {
    private val whitespace = Regex("\\s+")
    private const val NAME_CHARS = "[\\u3400-\\u9FFF·]"
    private const val FIELD_BOUNDARY =
        "性别|年龄|出生|科别|科室|门诊|住院|病历|患者卡号|患者编号|患者ID|" +
            "卡号|编号|ID|样本|标本|检验|检查|报告|电话|民族|婚姻|职业|地址|床号|" +
            "[男女性0-9，,；;（）()]|$"
    private val exactPattern = Regex(
        "(?:患者姓名|病人姓名|受检者姓名|受检者|姓名|名字)[:：]?" +
            "($NAME_CHARS{2,4}?)(?=$FIELD_BOUNDARY)",
    )
    private val patientPattern = Regex(
        "(?:患者|病人)[:：]($NAME_CHARS{2,4}?)(?=$FIELD_BOUNDARY)",
    )
    private val blockedLineWords = Regex(
        "医生|医师|审核|复核|检验者|申请人|送检者|打印",
    )
    private val identifierWords = Regex("卡号|编号|ID|Id|id|住院号|门诊号|病案号|条码")
    private val invalidNameWords = Regex(
        "患者|病人|姓名|性别|年龄|医院|报告|检验|检查|项目|结果|医生|医师|科室|标本|审核|日期|未知|未填",
    )
    private val titleSuffix = Regex("(?:先生|女士|同志)$")

    fun extract(candidates: List<OcrCandidate>): PatientNameResult {
        val ranked = candidates.asSequence()
            .filter { it.topFraction <= 0.68f }
            .mapNotNull(::rank)
            .toList()
        val accepted = ranked.filter { it.score >= ACCEPT_SCORE }
        val best = accepted.maxByOrNull(RankedName::score)
        if (best == null) {
            return PatientNameResult("", ranked.maxOfOrNull(RankedName::score) ?: 0, needsReview = true)
        }
        val equallyStrongConflict = accepted.any { it.name != best.name && it.score >= best.score }
        if (equallyStrongConflict) {
            return PatientNameResult("", best.score.coerceAtMost(100), needsReview = true)
        }
        return PatientNameResult(best.name, best.score.coerceAtMost(100), needsReview = false)
    }

    private fun rank(candidate: OcrCandidate): RankedName? {
        val line = candidate.text.replace(whitespace, "").trim()
        if (line.isBlank() || blockedLineWords.containsMatchIn(line)) return null
        val exact = exactPattern.find(line)
        if (exact == null && identifierWords.containsMatchIn(line)) return null
        val match = exact ?: patientPattern.find(line) ?: return null
        val name = match.groupValues[1]
            .replace(titleSuffix, "")
            .trim('：', ':', '，', ',', '；', ';', '·')
        if (name.length !in 2..6 || invalidNameWords.containsMatchIn(name)) return null

        var score = if (exact != null) 92 else 84
        if (line.contains("患者姓名") || line.contains("病人姓名") || line.contains("受检者姓名")) score += 8
        if (candidate.topFraction <= 0.30f) score += 4
        if (candidate.confidence >= 0.5f) score += 3
        if (candidate.confidence in 0f..<0.35f) score -= 4
        return RankedName(name, score)
    }

    private data class RankedName(val name: String, val score: Int)

    private const val ACCEPT_SCORE = 88
}
