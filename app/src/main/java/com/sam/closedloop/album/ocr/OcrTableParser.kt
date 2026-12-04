package com.sam.closedloop.album.ocr

import kotlin.math.abs

/** Uses the x positions retained by OCR to parse table columns before falling back to text regexes. */
object OcrTableParser {
    fun parse(candidates: List<OcrCandidate>): Map<String, ParsedLine> {
        val layout = headerLayout(candidates) ?: clusteredLayout(candidates) ?: return emptyMap()
        return candidates.mapNotNull { candidate ->
            parseCandidate(candidate, layout)?.let { candidate.id to it }
        }.toMap()
    }

    private fun parseCandidate(candidate: OcrCandidate, layout: ColumnLayout): ParsedLine? {
        if (candidate.topFraction <= layout.headerBottom || candidate.tokens.size < 2) return null
        if (OcrLineParser.isObviousNonMeasurement(candidate.text)) return null
        val cells = linkedMapOf<ColumnRole, MutableList<OcrToken>>()
        candidate.tokens.forEach { token ->
            val role = layout.anchors.minByOrNull { anchor -> abs(anchor.center - token.centerFraction) }?.role
                ?: return@forEach
            cells.getOrPut(role) { mutableListOf() } += token
        }
        fun cell(role: ColumnRole): String = cells[role].orEmpty()
            .sortedBy { it.leftFraction }
            .joinToString(" ") { it.text }
            .trim()
        val name = cell(ColumnRole.NAME)
        val result = cell(ColumnRole.RESULT)
        if (name.isBlank() || result.isBlank()) return null
        return OcrLineParser.parseColumns(
            name = name,
            result = result,
            unit = cell(ColumnRole.UNIT),
            reference = cell(ColumnRole.REFERENCE),
        ).takeIf { parsed -> OcrLineParser.isLikelyMeasurement(candidate.text, parsed) }
    }

    private fun headerLayout(candidates: List<OcrCandidate>): ColumnLayout? = candidates.asSequence()
        .mapNotNull { candidate ->
            val roleTokens = candidate.tokens.mapNotNull { token -> headerRole(token.text)?.let { it to token } }
            val distinctRoles = roleTokens.map { it.first }.distinct()
            if (distinctRoles.size < 3 || ColumnRole.NAME !in distinctRoles || ColumnRole.RESULT !in distinctRoles) {
                return@mapNotNull null
            }
            val anchors = roleTokens.groupBy({ it.first }, { it.second.centerFraction })
                .map { (role, centers) -> ColumnAnchor(role, centers.average().toFloat()) }
                .sortedBy { it.center }
            ColumnLayout(candidate.bottomFraction, anchors).takeIf(::isOrderedLayout)
        }
        .maxByOrNull { it.anchors.size }

    private fun clusteredLayout(candidates: List<OcrCandidate>): ColumnLayout? {
        val usableRows = candidates.filter { candidate ->
            candidate.tokens.size >= 3 && !OcrLineParser.isObviousNonMeasurement(candidate.text)
        }
        if (usableRows.size < MIN_CLUSTER_ROWS) return null
        val centers = usableRows.flatMap { row -> row.tokens.map(OcrToken::centerFraction) }
        return listOf(5, 4).firstNotNullOfOrNull { clusterCount ->
            if (centers.size < clusterCount * MIN_CLUSTER_ROWS) return@firstNotNullOfOrNull null
            val clustered = kMeans(centers, clusterCount)
            val roles = if (clusterCount == 5) {
                listOf(ColumnRole.NAME, ColumnRole.ABBREVIATION, ColumnRole.RESULT, ColumnRole.UNIT, ColumnRole.REFERENCE)
            } else {
                listOf(ColumnRole.NAME, ColumnRole.RESULT, ColumnRole.UNIT, ColumnRole.REFERENCE)
            }
            val layout = ColumnLayout(
                headerBottom = 0f,
                anchors = clustered.zip(roles) { center, role -> ColumnAnchor(role, center) },
            )
            layout.takeIf { isOrderedLayout(it) && validatesClusterRoles(usableRows, it) }
        }
    }

    private fun validatesClusterRoles(rows: List<OcrCandidate>, layout: ColumnLayout): Boolean {
        val assigned = linkedMapOf<ColumnRole, MutableList<String>>()
        rows.flatMap(OcrCandidate::tokens).forEach { token ->
            val role = layout.anchors.minByOrNull { abs(it.center - token.centerFraction) }?.role ?: return@forEach
            assigned.getOrPut(role) { mutableListOf() } += token.text.trim()
        }
        fun rate(role: ColumnRole, predicate: (String) -> Boolean): Float {
            val values = assigned[role].orEmpty()
            if (values.isEmpty()) return 0f
            return values.count(predicate).toFloat() / values.size
        }
        return rate(ColumnRole.RESULT, OcrLineParser::isPlausibleResult) >= MIN_RESULT_RATE &&
            rate(ColumnRole.UNIT, OcrLineParser::looksLikeUnit) >= MIN_UNIT_RATE &&
            rate(ColumnRole.REFERENCE, OcrLineParser::looksLikeReference) >= MIN_REFERENCE_RATE
    }

    private fun kMeans(values: List<Float>, count: Int): List<Float> {
        val sorted = values.sorted()
        var centers = List(count) { index ->
            sorted[((index + 0.5f) * sorted.size / count).toInt().coerceIn(sorted.indices)]
        }
        repeat(MAX_KMEANS_ITERATIONS) {
            val buckets = List(count) { mutableListOf<Float>() }
            sorted.forEach { value ->
                val nearest = centers.indices.minByOrNull { index -> abs(centers[index] - value) } ?: 0
                buckets[nearest] += value
            }
            val next = centers.indices.map { index ->
                buckets[index].takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: centers[index]
            }.sorted()
            if (centers.zip(next).all { (old, new) -> abs(old - new) < 0.0001f }) return next
            centers = next
        }
        return centers
    }

    private fun isOrderedLayout(layout: ColumnLayout): Boolean {
        val anchors = layout.anchors.sortedBy { it.center }
        if (anchors.size < 3 || anchors.zipWithNext().any { (left, right) -> right.center - left.center < MIN_COLUMN_GAP }) {
            return false
        }
        val name = anchors.firstOrNull { it.role == ColumnRole.NAME } ?: return false
        val result = anchors.firstOrNull { it.role == ColumnRole.RESULT } ?: return false
        val reference = anchors.firstOrNull { it.role == ColumnRole.REFERENCE }
        return name.center < result.center && (reference == null || result.center < reference.center)
    }

    private fun headerRole(value: String): ColumnRole? {
        val text = value.replace(" ", "")
        return when {
            listOf("项目名称", "检验项目", "检查项目", "测定项目").any(text::contains) -> ColumnRole.NAME
            listOf("缩写", "简称", "英文名").any(text::contains) -> ColumnRole.ABBREVIATION
            listOf("测量结果", "检验结果", "检查结果", "结果").any(text::contains) -> ColumnRole.RESULT
            text.contains("单位") -> ColumnRole.UNIT
            listOf("参考范围", "参考区间", "参孝范围").any(text::contains) -> ColumnRole.REFERENCE
            else -> null
        }
    }

    private data class ColumnLayout(
        val headerBottom: Float,
        val anchors: List<ColumnAnchor>,
    )

    private data class ColumnAnchor(val role: ColumnRole, val center: Float)

    private enum class ColumnRole { NAME, ABBREVIATION, RESULT, UNIT, REFERENCE }

    private const val MIN_CLUSTER_ROWS = 4
    private const val MIN_COLUMN_GAP = 0.055f
    private const val MIN_RESULT_RATE = 0.40f
    private const val MIN_UNIT_RATE = 0.30f
    private const val MIN_REFERENCE_RATE = 0.30f
    private const val MAX_KMEANS_ITERATIONS = 24
}
