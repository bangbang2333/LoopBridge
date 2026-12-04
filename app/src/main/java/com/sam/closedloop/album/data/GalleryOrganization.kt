package com.sam.closedloop.album.data

/**
 * Presentation-only grouping for the original-image album. Fine-grained OCR categories remain in
 * storage for indexing, while the album surfaces the calmer, coarse-grained category groups.
 */
data class ReportGroupLabel(
    val name: String,
    val needsReview: Boolean,
)

data class ProjectGroupSummary(
    val name: String,
    val categories: List<ProjectCategory>,
    val reportIds: Set<String>,
    val needsReview: Boolean,
)

object GalleryOrganization {
    /**
     * Collapses the fine OCR suggestions for one pending image into the coarse groups shown during
     * import. A group is marked for review only when none of its fine suggestions was verified;
     * one uncertain row must not turn an otherwise well-supported blood-count report into a wall
     * of warnings.
     */
    fun groupsForImport(
        suggestions: List<ImportCategorySuggestion>,
        selectedGroups: Set<String> = suggestions.mapTo(linkedSetOf(), ImportCategorySuggestion::groupName),
    ): List<ReportGroupLabel> {
        val suggestionsByGroup = suggestions.groupBy { ProjectTaxonomy.canonicalGroup(it.groupName) }
        return ProjectTaxonomy.mutuallyExclusiveGroups(selectedGroups).asSequence()
            .filter(String::isNotBlank)
            .map { groupName ->
                val groupSuggestions = suggestionsByGroup[groupName].orEmpty()
                ReportGroupLabel(
                    name = groupName,
                    needsReview = groupSuggestions.isNotEmpty() && groupSuggestions.all(ImportCategorySuggestion::needsReview),
                )
            }
            .sortedWith(compareBy({ ProjectTaxonomy.groupRank(it.name) }, ReportGroupLabel::name))
            .toList()
    }

    fun importNeedsReview(
        included: Boolean,
        dateSource: ReportDateSource,
        kind: ReportKind?,
        scanFailed: Boolean,
        groups: List<ReportGroupLabel>,
    ): Boolean {
        if (!included) return false
        return scanFailed ||
            dateSource !in setOf(ReportDateSource.OCR, ReportDateSource.USER) ||
            kind == ReportKind.NON_REPORT ||
            kind == ReportKind.UNCERTAIN ||
            kind == ReportKind.UNKNOWN ||
            groups.isEmpty() ||
            groups.all(ReportGroupLabel::needsReview)
    }

    fun groupsForReport(
        reportId: String,
        categories: List<ProjectCategory>,
        assignments: List<ReportCategoryAssignment>,
    ): List<ReportGroupLabel> {
        val categoryById = categories.associateBy(ProjectCategory::id)
        val labels = assignments.asSequence()
            .filter { it.reportId == reportId }
            .mapNotNull { assignment ->
                val category = categoryById[assignment.categoryId] ?: return@mapNotNull null
                val group = ProjectTaxonomy.canonicalGroup(
                    category.groupName.ifBlank { ProjectTaxonomy.groupFor(category.name) },
                )
                group to assignment.needsReview
            }
            .groupBy({ it.first }, { it.second })
            .map { (name, reviewFlags) -> ReportGroupLabel(name, reviewFlags.any { it }) }
            .sortedWith(compareBy({ ProjectTaxonomy.groupRank(it.name) }, ReportGroupLabel::name))
        val allowed = ProjectTaxonomy.mutuallyExclusiveGroups(labels.map(ReportGroupLabel::name))
        return labels.filter { it.name in allowed }
    }

    fun projectGroups(
        categories: List<ProjectCategory>,
        assignments: List<ReportCategoryAssignment>,
    ): List<ProjectGroupSummary> {
        val categoryById = categories.associateBy(ProjectCategory::id)
        val allowedGroupsByReport = assignments.groupBy(ReportCategoryAssignment::reportId).mapValues { (_, links) ->
            ProjectTaxonomy.mutuallyExclusiveGroups(links.mapNotNull { link ->
                categoryById[link.categoryId]?.let { category ->
                    ProjectTaxonomy.canonicalGroup(
                        category.groupName.ifBlank { ProjectTaxonomy.groupFor(category.name) },
                    )
                }
            })
        }
        val assignmentsByCategory = assignments.filter { assignment ->
            val category = categoryById[assignment.categoryId] ?: return@filter false
            val group = ProjectTaxonomy.canonicalGroup(
                category.groupName.ifBlank { ProjectTaxonomy.groupFor(category.name) },
            )
            group in allowedGroupsByReport[assignment.reportId].orEmpty()
        }.groupBy(ReportCategoryAssignment::categoryId)
        return categories.asSequence()
            .mapNotNull { category ->
                val links = assignmentsByCategory[category.id].orEmpty()
                if (links.isEmpty()) return@mapNotNull null
            val group = ProjectTaxonomy.canonicalGroup(
                category.groupName.ifBlank { ProjectTaxonomy.groupFor(category.name) },
            )
                Triple(group, category, links)
            }
            .groupBy { it.first }
            .map { (name, entries) ->
                ProjectGroupSummary(
                    name = name,
                    categories = entries.map { it.second },
                    reportIds = entries.flatMapTo(linkedSetOf()) { entry ->
                        entry.third.map(ReportCategoryAssignment::reportId)
                    },
                    needsReview = entries.any { entry -> entry.third.any(ReportCategoryAssignment::needsReview) },
                )
            }
            .sortedWith(compareBy({ ProjectTaxonomy.groupRank(it.name) }, ProjectGroupSummary::name))
    }
}
