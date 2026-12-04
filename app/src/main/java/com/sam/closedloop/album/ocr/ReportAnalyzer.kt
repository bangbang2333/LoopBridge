package com.sam.closedloop.album.ocr

import com.sam.closedloop.album.data.ProjectTaxonomy
import com.sam.closedloop.album.data.ReportAnalysisStatus
import com.sam.closedloop.album.data.ReportKind

enum class RowCheckStatus {
    VERIFIED,
    NEEDS_CONFIRMATION,
    REJECTED,
}

data class AnalyzedRow(
    val candidate: OcrCandidate,
    val parsed: ParsedLine,
    val categoryName: String,
    val groupName: String,
    val status: RowCheckStatus,
    val reasons: List<String>,
)

data class ReportAnalysis(
    val kind: ReportKind,
    val title: String,
    val confidence: Int,
    val recognizedDate: RecognizedReportDate?,
    val rows: List<AnalyzedRow>,
    val notices: List<String>,
) {
    val verifiedRows: List<AnalyzedRow> get() = rows.filter { it.status == RowCheckStatus.VERIFIED }
    val confirmationRows: List<AnalyzedRow> get() = rows.filter { it.status == RowCheckStatus.NEEDS_CONFIRMATION }
    val rejectedRows: List<AnalyzedRow> get() = rows.filter { it.status == RowCheckStatus.REJECTED }

    val status: ReportAnalysisStatus
        get() = when {
            kind == ReportKind.NON_REPORT -> ReportAnalysisStatus.NO_STRUCTURED_DATA
            kind == ReportKind.UNCERTAIN -> ReportAnalysisStatus.NEEDS_CONFIRMATION
            verifiedRows.isEmpty() && confirmationRows.isEmpty() -> ReportAnalysisStatus.NO_STRUCTURED_DATA
            confirmationRows.isNotEmpty() ||
                recognizedDate == null || recognizedDate.score < VERIFIED_DATE_SCORE ->
                ReportAnalysisStatus.NEEDS_CONFIRMATION
            else -> ReportAnalysisStatus.VERIFIED
        }

    fun summaryNote(): String = notices.joinToString("；").take(240)

    companion object {
        const val VERIFIED_DATE_SCORE = 70
    }
}

/** Report-level classification followed by conservative row-level self checks. */
object ReportAnalyzer {
    private val labHeaders = listOf(
        "检验报告", "检验报告单", "化验报告", "报告详情", "医学检验", "实验室检查",
    )
    private val tableHeaders = listOf(
        "项目名称", "检验项目", "检查项目", "测量结果", "检验结果", "结果", "单位", "参考范围", "参考区间",
    )
    private val physicalHeaders = listOf(
        "健康体检报告", "体检报告", "体检结果", "专家建议", "阳性结果和异常情况",
    )
    private val medicalHeaders = listOf(
        "检查报告", "影像报告", "超声报告", "骨密度检查报告", "放射科", "检查所见", "诊断意见", "结果汇总",
    )
    private val narrativeSections = listOf(
        "检查描述", "检查结果", "检查结论", "影像所见", "影像表现", "影像诊断", "诊断结果", "诊断结论", "检查意见",
    )
    private val narrativeReportMetadata = listOf(
        "报告内容仅供参考", "实际以纸质为准", "查看PDF报告", "查看云影像", "发布时间",
    )
    private val medicalModalities = listOf(
        "CT", "MRI", "磁共振", "核磁", "心电图", "超声", "彩超", "骨密度", "CR/DR", "DR", "X线", "放射",
    )
    private val reportMetadata = listOf(
        "报告日期", "检验日期", "检查日期", "扫描日期", "采样日期", "采集日期", "送检日期", "报告编号", "标本",
    )
    private val nonReportUi = listOf(
        "移动数据热点", "购物清单", "手机钥匙", "刚刚", "分钟前", "通知设置", "当前血糖", "更新于",
    )
    private val suspiciousNames = Regex(
        "报告|日期|时间|姓名|患者|病人|性别|年龄|医院|科室|医生|标本|编号|结果单位|参[考孝]范围|参考区间|项目.{0,3}称|顶目.{0,3}称|检查项目|检验项目|当前血糖|更新时间|通知|下载|APP|用户ID|体检号|操作员|审核者|诊断标准|CT号|样式",
        RegexOption.IGNORE_CASE,
    )
    private val numericResult = Regex("[<>≤≥]?-?\\d+(?:\\.\\d+)?")
    private val qualitativeResult = Regex(
        "淡黄色|深黄色|黄色|无色|红色|茶色|清晰|透明|微浊|浑浊|成形|软便|软|水样|稀便|弱阳性|阳性(?:\\([0-9+－-]+\\))?|阴性|未检出|未见|正常|异常|可疑|痕量|±|\\+{1,4}|-{1,4}",
    )
    private val categoricalReference = Regex(
        "(?:淡黄色|深黄色|黄色|无色|红色|茶色|清晰|透明|微浊|浑浊|成形|软便|软|水样|稀便|弱阳性|阳性|阴性|未检出|未见|正常|异常|可疑|痕量|±|\\+{1,4}|-{1,4})(?:[~～|/、,， ]*(?:淡黄色|深黄色|黄色|无色|红色|茶色|清晰|透明|微浊|浑浊|成形|软便|软|水样|稀便|弱阳性|阳性|阴性|未检出|未见|正常|异常|可疑|痕量|±|\\+{1,4}|-{1,4}))*",
    )
    private val sentencePunctuation = Regex("[，,。；;？！?]")
    private val whitespaceRegex = Regex("\\s+")
    private val strongLabProject = Regex("糖化血红蛋白|HBA?1C|A1C比率", RegexOption.IGNORE_CASE)

    fun analyze(candidates: List<OcrCandidate>, nowMillis: Long = System.currentTimeMillis()): ReportAnalysis {
        val ordered = candidates.sortedBy { it.topFraction }
        val normalizedRows = ordered.map { candidate ->
            candidate.text
                .replace(whitespaceRegex, "")
                .replace('檢', '检')
                .replace('驗', '验')
                .replace('査', '查')
                .replace("检查查", "检查")
                .replace("报损告", "报告")
                .replace("枪验", "检验")
                .replace("项目各称", "项目名称")
                .replace("起声", "超声")
        }
        val joined = normalizedRows.joinToString("\n")
        val tableParsedRows = OcrTableParser.parse(ordered)
        val parsedCandidates = ordered.mapNotNull { candidate ->
            val parsed = tableParsedRows[candidate.id] ?: OcrLineParser.parse(candidate.text)
            parsed.takeIf { OcrLineParser.isLikelyMeasurement(candidate.text, it) }
                ?.let { candidate to it }
        }
        val tableEvidence = tableHeaders.count { joined.contains(it, ignoreCase = true) }
        val labEvidence = labHeaders.count { joined.contains(it, ignoreCase = true) }
        val metadataEvidence = reportMetadata.count { joined.contains(it, ignoreCase = true) }
        val physicalEvidence = physicalHeaders.count { joined.contains(it, ignoreCase = true) }
        val medicalEvidence = medicalHeaders.count { joined.contains(it, ignoreCase = true) }
        val narrativeEvidence = narrativeSections.count { joined.contains(it, ignoreCase = true) }
        val narrativeMetadataEvidence = narrativeReportMetadata.count { joined.contains(it, ignoreCase = true) }
        val modalityEvidence = medicalModalities.count { modality ->
            if (modality in setOf("CT", "MRI", "DR", "CR/DR")) {
                Regex("(?<![A-Za-z])" + Regex.escape(modality) + "(?![A-Za-z])", RegexOption.IGNORE_CASE)
                    .containsMatchIn(joined)
            } else joined.contains(modality, ignoreCase = true)
        }
        val nonReportEvidence = nonReportUi.count { joined.contains(it, ignoreCase = true) }
        val strongLabProjectEvidence = normalizedRows.count(strongLabProject::containsMatchIn)

        val kind = classify(
            textRowCount = ordered.size,
            parsedRowCount = parsedCandidates.size,
            tableEvidence = tableEvidence,
            labEvidence = labEvidence,
            metadataEvidence = metadataEvidence,
            physicalEvidence = physicalEvidence,
            medicalEvidence = medicalEvidence,
            narrativeEvidence = narrativeEvidence,
            narrativeMetadataEvidence = narrativeMetadataEvidence,
            modalityEvidence = modalityEvidence,
            nonReportEvidence = nonReportEvidence,
            strongLabProjectEvidence = strongLabProjectEvidence,
        )
        val confidence = classificationConfidence(
            kind,
            parsedCandidates.size,
            tableEvidence,
            labEvidence,
            metadataEvidence,
            physicalEvidence,
            medicalEvidence,
            narrativeEvidence,
            narrativeMetadataEvidence,
            modalityEvidence,
            nonReportEvidence,
        )
        val analyzedRows = analyzeRows(
            parsedCandidates,
            kind,
            tableParsedRows.keys,
            reportHasTable = tableEvidence > 0,
        )
        val recognizedDate = ReportDateExtractor.extract(ordered, nowMillis)
        val notices = buildList {
            when (kind) {
                ReportKind.NON_REPORT -> add("未发现完整医疗报告证据，默认不导入")
                ReportKind.UNCERTAIN -> add("疑似医疗资料，但报告类型证据不足")
                ReportKind.PHYSICAL_EXAM -> add("已识别为体检报告，只结构化其中完整表格行")
                ReportKind.MEDICAL_REPORT -> add("已识别为描述性检查报告，只保留通过校验的数值行")
                else -> Unit
            }
            when {
                recognizedDate == null -> add("正文未找到可靠检查日期")
                recognizedDate.score < ReportAnalysis.VERIFIED_DATE_SCORE -> add("检查日期证据较弱，需要确认")
            }
            val verified = analyzedRows.count { it.status == RowCheckStatus.VERIFIED }
            val confirmation = analyzedRows.count { it.status == RowCheckStatus.NEEDS_CONFIRMATION }
            val rejected = analyzedRows.count { it.status == RowCheckStatus.REJECTED }
            if (verified > 0) add("$verified 个项目通过自检")
            if (confirmation > 0) add("$confirmation 个项目需要确认")
            if (rejected > 0) add("已清理 $rejected 个重复或不完整候选")
            if (kind == ReportKind.LAB_REPORT && verified == 0 && confirmation == 0) {
                add("疑似检验报告，但没有找到完整项目行")
            }
        }
        return ReportAnalysis(
            kind = kind,
            title = chooseTitle(ordered, kind),
            confidence = confidence,
            recognizedDate = recognizedDate,
            rows = analyzedRows,
            notices = notices,
        )
    }

    private fun classify(
        textRowCount: Int,
        parsedRowCount: Int,
        tableEvidence: Int,
        labEvidence: Int,
        metadataEvidence: Int,
        physicalEvidence: Int,
        medicalEvidence: Int,
        narrativeEvidence: Int,
        narrativeMetadataEvidence: Int,
        modalityEvidence: Int,
        nonReportEvidence: Int,
        strongLabProjectEvidence: Int,
    ): ReportKind = when {
        physicalEvidence > 0 -> ReportKind.PHYSICAL_EXAM
        medicalEvidence > 0 &&
            (narrativeEvidence > 0 || modalityEvidence > 0 || narrativeMetadataEvidence > 0) ->
            ReportKind.MEDICAL_REPORT
        narrativeEvidence >= 2 ||
            (narrativeEvidence >= 1 && modalityEvidence >= 1) ||
            (narrativeMetadataEvidence >= 2 && modalityEvidence >= 1) -> ReportKind.MEDICAL_REPORT
        narrativeEvidence >= 1 && narrativeMetadataEvidence >= 1 -> ReportKind.MEDICAL_REPORT
        modalityEvidence >= 1 && metadataEvidence >= 1 -> ReportKind.MEDICAL_REPORT
        labEvidence > 0 && (parsedRowCount > 0 || tableEvidence >= 2) -> ReportKind.LAB_REPORT
        strongLabProjectEvidence > 0 && metadataEvidence > 0 -> ReportKind.LAB_REPORT
        medicalEvidence > 0 -> ReportKind.MEDICAL_REPORT
        parsedRowCount >= 3 && (tableEvidence >= 1 || metadataEvidence >= 1) -> ReportKind.LAB_REPORT
        parsedRowCount >= 4 && nonReportEvidence == 0 -> ReportKind.UNCERTAIN
        nonReportEvidence > 0 -> ReportKind.NON_REPORT
        textRowCount >= 3 -> ReportKind.UNCERTAIN
        else -> ReportKind.NON_REPORT
    }

    private fun classificationConfidence(
        kind: ReportKind,
        parsedRows: Int,
        tableEvidence: Int,
        labEvidence: Int,
        metadataEvidence: Int,
        physicalEvidence: Int,
        medicalEvidence: Int,
        narrativeEvidence: Int,
        narrativeMetadataEvidence: Int,
        modalityEvidence: Int,
        nonReportEvidence: Int,
    ): Int {
        val score = when (kind) {
            ReportKind.LAB_REPORT -> 45 + parsedRows.coerceAtMost(8) * 4 + tableEvidence * 4 + labEvidence * 7 + metadataEvidence * 3
            ReportKind.PHYSICAL_EXAM -> 62 + physicalEvidence * 8 + tableEvidence * 2
            ReportKind.MEDICAL_REPORT -> 52 + medicalEvidence * 7 + narrativeEvidence * 8 +
                narrativeMetadataEvidence * 3 + modalityEvidence * 3 + metadataEvidence * 3
            ReportKind.NON_REPORT -> 62 + nonReportEvidence * 9 - parsedRows.coerceAtMost(3) * 4
            ReportKind.UNCERTAIN -> 45 + parsedRows.coerceAtMost(5) * 3
            ReportKind.UNKNOWN -> 20
        }
        return score.coerceIn(0, 99)
    }

    private fun analyzeRows(
        parsedCandidates: List<Pair<OcrCandidate, ParsedLine>>,
        kind: ReportKind,
        columnParsedIds: Set<String>,
        reportHasTable: Boolean,
    ): List<AnalyzedRow> {
        val initial = parsedCandidates.map { (candidate, parsed) ->
            checkRow(candidate, parsed, kind, candidate.id in columnParsedIds, reportHasTable)
        }
        val result = mutableListOf<AnalyzedRow>()
        initial.groupBy { rowKey(it.parsed) }.values.forEach { duplicates ->
            val best = duplicates.maxByOrNull(::rowStrength) ?: return@forEach
            result += best
            duplicates.filterNot { it === best }.forEach { duplicate ->
                result += duplicate.copy(
                    status = RowCheckStatus.REJECTED,
                    reasons = duplicate.reasons + "重复识别行，已清理",
                )
            }
        }
        return result.sortedBy { it.candidate.topFraction }
    }

    private fun checkRow(
        candidate: OcrCandidate,
        parsed: ParsedLine,
        kind: ReportKind,
        columnAware: Boolean,
        reportHasTable: Boolean,
    ): AnalyzedRow {
        val reasons = mutableListOf<String>()
        val normalizedResult = parsed.result.replace(" ", "")
        val isNumericResult = numericResult.matches(normalizedResult)
        val isQualitativeResult = qualitativeResult.matches(normalizedResult)
        val suggestion = ProjectTaxonomy.suggestMeasurement(parsed.originalName, parsed.result)
        val isCategoricalReference = parsed.referenceText.replace(whitespaceRegex, " ").trim()
            .let(categoricalReference::matches)
        val hasOneSidedReference = parsed.referenceText.trimStart().startsWithAny("<", ">", "≤", "≥")
        val validNumericRange = parsed.referenceLow != null && parsed.referenceHigh != null &&
            parsed.referenceLow <= parsed.referenceHigh
        val nameContainsResultValue = Regex("(?<![A-Za-z])\\d+\\.\\d+|\\s[<>≤≥]?-?\\d+(?:\\.\\d+)?\\s*$")
            .containsMatchIn(parsed.originalName)
        val explanatoryName = Regex("^\\s*\\d+[、.]|的平方|计算公式|÷").containsMatchIn(parsed.originalName)
        val narrativeShaped = OcrLineParser.isObviousNonMeasurement(candidate.text) ||
            candidate.text.length > 80 ||
            sentencePunctuation.containsMatchIn(candidate.text) ||
            parsed.originalName.length > 24 ||
            sentencePunctuation.containsMatchIn(parsed.originalName) ||
            parsed.referenceText.length > 24 ||
            sentencePunctuation.containsMatchIn(parsed.referenceText) ||
            (isQualitativeResult && parsed.referenceText.isNotBlank() && !isCategoricalReference) ||
            explanatoryName
        if (kind == ReportKind.NON_REPORT) reasons += "图片未通过报告级校验"
        if (parsed.originalName.length !in 1..32 || !parsed.originalName.any(Char::isLetter)) reasons += "项目名称不完整"
        if (suspiciousNames.containsMatchIn(parsed.originalName)) reasons += "内容更像报告元数据或界面文字"
        if (!OcrLineParser.isPlausibleResult(parsed.result)) reasons += "结果格式不完整"
        if (parsed.referenceLow != null && parsed.referenceHigh != null && parsed.referenceLow > parsed.referenceHigh) {
            reasons += "参考范围上下限冲突"
        }
        if (nameContainsResultValue) reasons += "项目名中混入数值，列位置需要确认"
        if (narrativeShaped) reasons += "内容是描述段落，不是结构化项目行"

        val numericTableStructure = isNumericResult && (
            (parsed.unit.isNotBlank() && (validNumericRange || hasOneSidedReference)) ||
                (suggestion.exactAlias && (parsed.unit.isNotBlank() || validNumericRange || hasOneSidedReference)) ||
                ((columnAware || reportHasTable) && suggestion.exactAlias &&
                    parsed.unit.isBlank() && parsed.referenceText.isBlank())
            )
        val qualitativeTableStructure = isQualitativeResult &&
            (isCategoricalReference || suggestion.exactAlias || OcrLineParser.isMedicalName(parsed.originalName)) &&
            parsed.originalName.length <= 24
        val strongStructure = numericTableStructure || qualitativeTableStructure
        if (!strongStructure && candidate.confidence in 0f..<MIN_LINE_CONFIDENCE) {
            reasons += "文字识别置信度偏低"
        }
        val plausibleCandidate = isNumericResult && (
            parsed.unit.isNotBlank() || parsed.referenceText.isNotBlank() || suggestion.exactAlias
            ) || isQualitativeResult && (
            isCategoricalReference || suggestion.exactAlias || OcrLineParser.isMedicalName(parsed.originalName)
            )
        val lowConfidenceNoise = candidate.confidence in 0f..<MIN_LINE_CONFIDENCE &&
            !suggestion.exactAlias && !validNumericRange && !hasOneSidedReference
        val hardReject = kind == ReportKind.NON_REPORT || kind == ReportKind.MEDICAL_REPORT ||
            !plausibleCandidate || lowConfidenceNoise || reasons.any {
            it == "项目名称不完整" || it == "内容更像报告元数据或界面文字" ||
                it == "结果格式不完整" || it == "内容是描述段落，不是结构化项目行"
        }
        val status = when {
            hardReject -> RowCheckStatus.REJECTED
            reasons.isNotEmpty() -> RowCheckStatus.NEEDS_CONFIRMATION
            kind == ReportKind.UNCERTAIN -> RowCheckStatus.NEEDS_CONFIRMATION
            strongStructure -> RowCheckStatus.VERIFIED
            else -> RowCheckStatus.NEEDS_CONFIRMATION
        }
        if (status == RowCheckStatus.NEEDS_CONFIRMATION && reasons.isEmpty()) {
            reasons += "缺少单位或参考范围，需对照原图"
        }
        if (status == RowCheckStatus.REJECTED && reasons.isEmpty()) {
            reasons += "缺少可校验的列结构，已忽略"
        }
        return AnalyzedRow(
            candidate = candidate,
            parsed = parsed,
            categoryName = suggestion.categoryName,
            groupName = suggestion.groupName,
            status = status,
            reasons = reasons,
        )
    }

    private fun rowStrength(row: AnalyzedRow): Int =
        (if (row.status == RowCheckStatus.VERIFIED) 20 else 0) +
            (if (row.parsed.unit.isNotBlank()) 5 else 0) +
            (if (row.parsed.referenceText.isNotBlank()) 5 else 0) +
            ((row.candidate.confidence.takeIf { it >= 0f } ?: 0f) * 10).toInt()

    private fun rowKey(row: ParsedLine): String = listOf(row.originalName, row.result, row.unit, row.referenceText)
        .joinToString("|") { ProjectTaxonomy.normalize(it) }

    private fun chooseTitle(candidates: List<OcrCandidate>, kind: ReportKind): String =
        candidates.asSequence()
            .map { it.text.trim() }
            .filter { text -> text.contains("报告") && text.length in 4..40 }
            .minByOrNull(String::length)
            ?.replace(Regex("\\s+"), " ")
            ?: kind.displayName

    private fun String.startsWithAny(vararg prefixes: String): Boolean = prefixes.any(::startsWith)

    private const val MIN_LINE_CONFIDENCE = 0.48f
}
