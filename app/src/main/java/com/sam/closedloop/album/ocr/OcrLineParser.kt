package com.sam.closedloop.album.ocr

data class ParsedLine(
    val originalName: String = "",
    val result: String = "",
    val unit: String = "",
    val referenceText: String = "",
    val referenceLow: Double? = null,
    val referenceHigh: Double? = null,
)

object OcrLineParser {
    private val rangeRegex = Regex("([<>≤≥]?\\s*-?\\d+(?:\\.\\d+)?)\\s*(?:-{1,2}|~|～|—|–|至)\\s*(-?\\d+(?:\\.\\d+)?)")
    private val oneSidedReferenceRegex = Regex("[<>≤≥]\\s*-?\\d+(?:\\.\\d+)?")
    private val numberRegex = Regex("(?<![\\d.])[<>≤≥]?\\s*-?\\d+(?:\\.\\d+)?")
    private val unitRegex = Regex(
        "(?<![A-Za-z])(?:mmol\\s*[²2]/L\\s*[²2]|mmol/L|μmol/L|umol/L|mol/L|mg/L|mg/dL|mg/24h|g/L|g/dL|g/24h|μg/L|ug/L|U/L|IU/L|IU/mL|mIU/L|mIU/mL|RU/mL|pmol/L|nmol/L|ng/mL?|ng/dL|ng/L|pg/mL|pg|fL|f['’]|mmHg|mm/h|mOsm/L|mosm/L|L/L|mL/min(?:/1\\.73m[²2])?|mL/(?:s|秒)|10\\s*[*×x^]\\s*[0-9]{1,2}\\s*(?:个|個|儿|兒)?\\s*(?:/\\s*(?:L|μL|uL))?|(?:×|x)?10\\^?[0-9]+/(?:L|μL|uL)|cells?/(?:μL|uL|HPF)|/HPF|S/C[O0]|CO[I1l]|C0[I1l]|kg/m[²2]|kg|cm|bpm|℃|°C|秒|%|比值|ratio)(?![A-Za-z])|(?<![/A-Za-z])s(?![A-Za-z])",
        RegexOption.IGNORE_CASE,
    )
    private val qualitativeRegex = Regex(
        "(?:淡黄色|深黄色|黄色|无色|红色|茶色|清晰(?!度)|透明(?!度)|微浊|浑浊|成形|软便|软|水样|稀便|弱阳性|阳性(?:\\s*\\([0-9+－-]+\\))?|阴性|未检出|未见|正常|异常|可疑|痕量|±|(?<![\\p{L}\\d.])\\+{1,4}(?![\\p{L}\\d.])|(?<![\\p{L}\\d.])-{1,4}(?![\\p{L}\\d.]))",
    )
    private val dateRegex = Regex("(?:19|20)\\d{2}[-/.年]\\d{1,2}[-/.月]\\d{1,2}")
    private val metadataNameRegex = Regex(
        "发布时间|报告时间|采样时间|审核时间|打印时间|姓名|年龄|性别|日期|时间|患者|病人|卡号|住院号|门诊号|样本号|标本号|床号|医生|科室|医院|电话|地址|编号|病历号|ID|当前血糖|更新时间|移动数据|通知|项目.{0,3}称|顶目.{0,3}称|诊断标准|CT号|样式",
        RegexOption.IGNORE_CASE,
    )
    private val headerNameRegex = Regex("项目名称|检验项目|检查项目|测量结果|参考范围|参考区间|结果单位|缩写")
    private val whitespaceRegex = Regex("\\s+")
    private val trailingMarkerRegex = Regex("[↑↓*+\\-:：\\s]+$")
    private val nonNumericRegex = Regex("[^0-9.\\-]")
    private val plausibleNumericRegex = Regex("[<>≤≥]?-?\\d+(?:\\.\\d+)?")
    private val obviousUiRegex = Regex(
        "^\\s*\\d{1,2}:\\d{2}\\b|^\\s*[0-9.]+\\s*mV\\b|KB/S|MB/S|OPPO|Discovery\\s*Wi|S/N|查看pdf|保存整页|报告详情|QTc|RV5|SV1|P-R|HR:|RR:|PR:|QT:|糖尿病.*(?:诊|标准)|断标准|(?:[A-Z0-9]{12,}\\s*){2,}",
        RegexOption.IGNORE_CASE,
    )
    private val narrativeValueRegex = Regex(
        "TIRADS|C-TIRADS|结节|大小约|长径|厚约|实质|回声|位于|可见|影|建议|较前|cmx|mmx",
        RegexOption.IGNORE_CASE,
    )
    private val medicalNameRegex = Regex(
        "细胞|蛋白|转移酶|转氨酶|磷酸酶|氢酶|酯酶|胆红|胆固醇|甘油|葡萄糖|血糖|肌酐|尿素|尿酸|滤过率|白球比|比重|酸碱度|血沉|抗体|抗原|激素|活性|计数|比积|压积|容积|宽度|浓度|比率|指数|凝血|D-?二聚体|钠|钾|氯|钙|磷|镁|铁|颜色|性状|清晰度|透明度|C肽|胰岛素|ALT|AST|TSH|FT[34]|HbA1c|eGFR",
        RegexOption.IGNORE_CASE,
    )
    private val zeroLikeRangeStartRegex = Regex("(?<![A-Za-z0-9])O(?=\\s*-{1,2}\\s*\\d)", RegexOption.IGNORE_CASE)

    fun parse(raw: String): ParsedLine {
        val text = prepare(raw)
        val rangeMatch = findRange(text)
        val oneSidedReference = if (rangeMatch == null) oneSidedReferenceRegex.findAll(text).lastOrNull() else null
        val referenceMatch = rangeMatch ?: oneSidedReference
        val beforeReference = referenceMatch?.let { text.substring(0, it.range.first) } ?: text
        val afterReference = referenceMatch?.let { text.substring(it.range.last + 1) }.orEmpty()
        val unitBeforeReference = unitRegex.find(beforeReference)
        val unitAfterReference = if (unitBeforeReference == null) unitRegex.find(afterReference) else null
        val measurementText = unitBeforeReference?.let { beforeReference.substring(0, it.range.first) }
            ?: beforeReference
        val qualitativeMatch = qualitativeRegex.find(measurementText)
        val numberMatches = numberRegex.findAll(measurementText).toList()
        val numericResultMatch = numberMatches.lastOrNull()
        val duplicateNumericMatch = numberMatches.takeLast(2).takeIf { matches ->
            matches.size == 2 && normalizedNumber(matches[0].value) == normalizedNumber(matches[1].value)
        }?.first()
        val resultRange = qualitativeMatch?.range ?: duplicateNumericMatch?.range ?: numericResultMatch?.range
        val result = qualitativeMatch?.value?.replace(" ", "")
            ?: numericResultMatch?.value?.replace(" ", "").orEmpty()
        val name = resultRange?.let { measurementText.substring(0, it.first) }
            ?.replace(trailingMarkerRegex, "")
            ?.trim()
            ?.trim('|', '丨', '¦')
            ?.trimEnd('.', '。', ',', '，', ';', '；')
            ?.trim()
            .orEmpty()
        val qualitativeReference = qualitativeMatch?.let { match ->
            measurementText.substring(match.range.last + 1)
                .trim(' ', '|', '丨', '¦', ':', '：')
                .takeIf { it.isNotBlank() }
        }.orEmpty()
        val referenceText = referenceMatch?.value.orEmpty().replace(" ", "")
            .ifBlank { qualitativeReference }
        val oneSidedValue = oneSidedReference?.value
            ?.replace(nonNumericRegex, "")
            ?.toDoubleOrNull()
        return ParsedLine(
            originalName = name,
            result = result,
            unit = unitBeforeReference?.value ?: unitAfterReference?.value.orEmpty(),
            referenceText = referenceText,
            referenceLow = rangeMatch?.groupValues?.getOrNull(1)?.replace(nonNumericRegex, "")?.toDoubleOrNull()
                ?: oneSidedValue.takeIf { oneSidedReference?.value?.trimStart()?.startsWithAny(">", "≥") == true },
            referenceHigh = rangeMatch?.groupValues?.getOrNull(2)?.toDoubleOrNull()
                ?: oneSidedValue.takeIf { oneSidedReference?.value?.trimStart()?.startsWithAny("<", "≤") == true },
        )
    }

    fun parseColumns(name: String, result: String, unit: String, reference: String): ParsedLine {
        val cleanName = cleanName(name)
        val cleanResultText = prepare(result).trim('|', '丨', '¦', ':')
        val resultValue = qualitativeRegex.find(cleanResultText)?.value?.replace(" ", "")
            ?: numberRegex.find(cleanResultText)?.value?.replace(" ", "").orEmpty()
        val combinedTrailingCells = prepare("$unit $reference")
        val cleanUnit = unitRegex.find(combinedTrailingCells)?.value.orEmpty()
        val cleanReference = extractReferenceText(combinedTrailingCells)
        val (low, high) = parseReferenceBounds(cleanReference)
        return ParsedLine(
            originalName = cleanName,
            result = resultValue,
            unit = cleanUnit,
            referenceText = cleanReference,
            referenceLow = low,
            referenceHigh = high,
        )
    }

    fun parseReference(raw: String): Pair<Double?, Double?> {
        return parseReferenceBounds(prepare(raw))
    }

    fun isLikelyMeasurement(raw: String, parsed: ParsedLine = parse(raw)): Boolean {
        if (parsed.originalName.isBlank() || parsed.result.isBlank()) return false
        if (parsed.originalName.length > 32 || metadataNameRegex.containsMatchIn(parsed.originalName)) return false
        if (headerNameRegex.containsMatchIn(parsed.originalName)) return false
        if (obviousUiRegex.containsMatchIn(raw) || narrativeValueRegex.containsMatchIn(raw)) return false
        if (dateRegex.containsMatchIn(raw) && parsed.unit.isBlank() && parsed.referenceText.isBlank()) return false
        val hasReadableName = parsed.originalName.any { it.isLetter() }
        val medicalName = medicalNameRegex.containsMatchIn(parsed.originalName)
        return hasReadableName && when {
            parsed.unit.isNotBlank() || parsed.referenceText.isNotBlank() -> true
            medicalName && numberRegex.findAll(raw).count() <= 3 -> true
            qualitativeRegex.matches(parsed.result) && medicalName -> true
            else -> false
        }
    }

    fun isPlausibleResult(value: String): Boolean {
        val normalized = value.replace(" ", "")
        return qualitativeRegex.matches(normalized) ||
            plausibleNumericRegex.matches(normalized)
    }

    fun looksLikeUnit(value: String): Boolean = unitRegex.matches(value.trim().trim('|', '丨', '¦'))

    fun looksLikeReference(value: String): Boolean {
        val prepared = prepare(value)
        return findRange(prepared) != null || oneSidedReferenceRegex.matches(prepared) ||
            qualitativeRegex.containsMatchIn(prepared)
    }

    fun isMedicalName(value: String): Boolean = medicalNameRegex.containsMatchIn(value)

    fun isObviousNonMeasurement(value: String): Boolean =
        obviousUiRegex.containsMatchIn(value) || narrativeValueRegex.containsMatchIn(value) ||
            metadataNameRegex.containsMatchIn(value)

    private fun findRange(text: String): MatchResult? = rangeRegex.findAll(text).firstOrNull { match ->
        val leadingWhitespace = match.value.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        val trailingWhitespace = match.value.indexOfLast { !it.isWhitespace() }.coerceAtLeast(0)
        val before = text.getOrNull(match.range.first + leadingWhitespace - 1)
        val after = text.getOrNull(match.range.first + trailingWhitespace + 1)
        before !in setOf('-', '/', '.') && after !in setOf('-', '/', '.')
    }

    private fun normalizedNumber(value: String): String = value.replace(nonNumericRegex, "")

    private fun prepare(value: String): String = value
        .replace('：', ':')
        .replace(zeroLikeRangeStartRegex, "0")
        .replace(whitespaceRegex, " ")
        .trim()

    private fun cleanName(value: String): String = value
        .replace(trailingMarkerRegex, "")
        .trim()
        .trim('|', '丨', '¦')
        .trimEnd('.', '。', ',', '，', ';', '；')
        .trim()

    private fun parseReferenceBounds(value: String): Pair<Double?, Double?> {
        val range = findRange(value)
        if (range != null) {
            return range.groupValues[1].replace(nonNumericRegex, "").toDoubleOrNull() to
                range.groupValues[2].toDoubleOrNull()
        }
        val oneSided = oneSidedReferenceRegex.find(value) ?: return null to null
        val number = oneSided.value.replace(nonNumericRegex, "").toDoubleOrNull()
        return when {
            oneSided.value.trimStart().startsWithAny(">", "≥") -> number to null
            oneSided.value.trimStart().startsWithAny("<", "≤") -> null to number
            else -> null to null
        }
    }

    private fun extractReferenceText(value: String): String {
        val prepared = prepare(value)
        findRange(prepared)?.let { return it.value.replace(" ", "") }
        oneSidedReferenceRegex.find(prepared)?.let { return it.value.replace(" ", "") }
        val qualitative = qualitativeRegex.findAll(prepared).toList()
        return if (qualitative.isEmpty()) "" else prepared
            .substring(qualitative.first().range.first, qualitative.last().range.last + 1)
            .trim()
    }

    private fun String.startsWithAny(vararg prefixes: String): Boolean = prefixes.any(::startsWith)
}
