package com.sam.closedloop.album.ocr

import com.sam.closedloop.album.util.ReportPreviewHint

/** Finds the report body for display-only thumbnails from OCR geometry. */
object ReportPreviewPlanner {
    private val whitespace = Regex("\\s+")
    private val browserChrome = Regex(
        "[报根振损]告.*详情|wx\\.|\\.(?:cn|com)|http|返回|更多|关闭",
        RegexOption.IGNORE_CASE,
    )
    private val reportHeading = Regex(
        "医院|检验报告|化验报告|影像报告|体检报告|医学检验|" +
            "患者姓名|病人姓名|受检者|项目名称|检验项目|检查项目|" +
            "发布时间|检查描述|检查所见|影像所见|诊断意见|" +
            "^(?:CT|MRI|MR|DR|CR)$|^超声[-—：:]",
        RegexOption.IGNORE_CASE,
    )
    private val warningOrDisclaimer = Regex(
        "此结果仅对|仅对所检|纸质报告|温馨提示|免责声明|结果仅供|" +
            "如需打印|请前往医院|请到医院|本报告仅供",
        RegexOption.IGNORE_CASE,
    )

    fun plan(candidates: List<OcrCandidate>): ReportPreviewHint? {
        if (candidates.isEmpty()) return null
        val normalized = candidates.map { candidate ->
            candidate to candidate.text.replace(whitespace, "").trim()
        }
        val heading = normalized.asSequence()
            .filter { (candidate, text) ->
                candidate.topFraction <= MAX_HEADING_FRACTION &&
                    text.isNotBlank() &&
                    !browserChrome.containsMatchIn(text) &&
                    reportHeading.containsMatchIn(text)
            }
            .minByOrNull { (candidate, _) -> candidate.topFraction }
            ?.first
        val hasBrowserChromeBeforeHeading = heading != null && normalized.any { (candidate, text) ->
            candidate.topFraction < heading.topFraction && browserChrome.containsMatchIn(text)
        }
        val top = heading?.topFraction
            ?.minus(HEADING_TOP_PADDING)
            ?.let {
                if (!hasBrowserChromeBeforeHeading && it <= KEEP_SOURCE_TOP_THRESHOLD) 0f else it
            }
            ?.coerceIn(0f, MAX_CROP_TOP)
            ?: 0f
        val warningTop = normalized.asSequence()
            .filter { (candidate, text) ->
                candidate.topFraction > top + MIN_VISIBLE_BODY &&
                    warningOrDisclaimer.containsMatchIn(text)
            }
            .minByOrNull { (candidate, _) -> candidate.topFraction }
            ?.first
            ?.topFraction
            ?.minus(WARNING_TOP_PADDING)
            ?.coerceIn(top + MIN_VISIBLE_BODY, 1f)
            ?: 1f
        return ReportPreviewHint(top, warningTop)
    }

    private const val MAX_HEADING_FRACTION = 0.48f
    private const val MAX_CROP_TOP = 0.32f
    private const val HEADING_TOP_PADDING = 0.012f
    private const val KEEP_SOURCE_TOP_THRESHOLD = 0.045f
    private const val MIN_VISIBLE_BODY = 0.18f
    private const val WARNING_TOP_PADDING = 0.006f
}
