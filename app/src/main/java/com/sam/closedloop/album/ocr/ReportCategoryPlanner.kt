package com.sam.closedloop.album.ocr

import com.sam.closedloop.album.data.CategoryAssignmentSource
import com.sam.closedloop.album.data.ImportCategorySuggestion
import com.sam.closedloop.album.data.ProjectTaxonomy
import com.sam.closedloop.album.data.ReportKind

/** Converts background row checks into image-category suggestions; parsed values stay backstage. */
object ReportCategoryPlanner {
    private val explicitProjectLabel = Regex("[项顶][目日].{0,3}[称祢名]|检验项目|检查项目")
    private val standaloneProject = Regex("糖化血红蛋白|HBA?1C|A1C比率", RegexOption.IGNORE_CASE)
    fun suggestions(
        analysis: ReportAnalysis,
        candidates: List<OcrCandidate> = emptyList(),
    ): List<ImportCategorySuggestion> {
        val acceptedRows = analysis.rows.filter { it.status != RowCheckStatus.REJECTED }
        val rowSuggestions = acceptedRows
            .groupBy { it.categoryName }
            .map { (name, rows) ->
            val verified = rows.any { it.status == RowCheckStatus.VERIFIED }
            ImportCategorySuggestion(
                name = name,
                groupName = rows.first().groupName,
                confidence = if (verified) 90 else 55,
                needsReview = !verified,
                source = if (verified) CategoryAssignmentSource.AUTO_HIGH else CategoryAssignmentSource.AUTO_LOW,
            )
        }
        val textSuggestions = if (analysis.kind == ReportKind.LAB_REPORT && candidates.isNotEmpty()) {
            val rowNames = rowSuggestions.mapTo(hashSetOf()) { it.name }
            candidates.asSequence()
                .filter {
                    it.text.length in 2..160 && (
                        explicitProjectLabel.containsMatchIn(it.text) || standaloneProject.containsMatchIn(it.text)
                    )
                }
                .mapNotNull { candidate ->
                    val taxonomy = ProjectTaxonomy.suggest(candidate.text)
                    if (!taxonomy.exactAlias || taxonomy.categoryName in rowNames) return@mapNotNull null
                    ImportCategorySuggestion(
                        name = taxonomy.categoryName,
                        groupName = taxonomy.groupName,
                        confidence = 80,
                        needsReview = false,
                        source = CategoryAssignmentSource.AUTO_HIGH,
                    )
                }
                .groupBy { it.name }
                .map { (_, matches) -> matches.maxBy { it.confidence } }
        } else {
            emptyList()
        }

        val combined = (rowSuggestions + textSuggestions + reportLevelSuggestions(analysis.kind, candidates))
            .distinctBy { it.name }
            .sortedBy { it.name }
        val allowedGroups = ProjectTaxonomy.mutuallyExclusiveGroups(combined.map(ImportCategorySuggestion::groupName))
        return combined.filter { ProjectTaxonomy.canonicalGroup(it.groupName) in allowedGroups }
            .groupBy { ProjectTaxonomy.canonicalGroup(it.groupName) }
            .map { (group, suggestions) ->
                suggestions.maxBy { it.confidence }.copy(
                    name = group, groupName = group,
                    needsReview = suggestions.all { it.needsReview },
                )
            }
    }

    private fun reportLevelSuggestions(
        kind: ReportKind,
        candidates: List<OcrCandidate>,
    ): List<ImportCategorySuggestion> {
        if (kind == ReportKind.NON_REPORT || kind == ReportKind.LAB_REPORT || kind == ReportKind.UNKNOWN) {
            return emptyList()
        }
        val text = candidates.joinToString("\n", transform = OcrCandidate::text)
        val primaryGroup = when {
            text.containsAny("眼底", "视网膜", "眼科", "OCT") -> "眼底"
            text.containsAny("糖尿病足", "足部") -> "足部检查"
            text.containsAny("心电图", "动态心电", "HOLTER", "ECG") -> "心电图"
            text.containsAny("超声", "起声", "彩超", "B超", "多普勒") -> "超声"
            text.contains("骨密度", ignoreCase = true) -> "骨密度"
            text.containsAny("肺功能", "肺活量") -> "肺功能检查"
            text.containsAny("磁共振", "核磁", "MRI", "X线", "X光", "放射", "影像") ||
                standaloneAbbreviation("CT").containsMatchIn(text) ||
                standaloneAbbreviation("DR").containsMatchIn(text) -> "X线 / CT / MRI"
            kind == ReportKind.PHYSICAL_EXAM -> "体格检查"
            kind == ReportKind.MEDICAL_REPORT -> "其他检查"
            else -> return emptyList()
        }
        val needsReview = kind == ReportKind.UNCERTAIN
        return listOf(
            ImportCategorySuggestion(
                name = primaryGroup,
                groupName = primaryGroup,
                confidence = if (needsReview) 60 else 90,
                needsReview = needsReview,
                source = if (needsReview) CategoryAssignmentSource.AUTO_LOW else CategoryAssignmentSource.AUTO_HIGH,
            ),
        )
    }

    private fun standaloneAbbreviation(value: String) =
        Regex("(^|[^A-Z])${Regex.escape(value)}([^A-Z]|$)", RegexOption.IGNORE_CASE)

    private fun String.containsAny(vararg values: String): Boolean =
        values.any { contains(it, ignoreCase = true) }

}
