package com.sam.closedloop.album.data

/** Bundled illustrative originals. These are a presentation layer, never saved as user records. */
object AlbumExamples {
    private data class ExampleSpec(val legacyId: String, val file: String, val hash: String, val date: String, val category: String)
    private val examples = listOf(
        ExampleSpec("album-demo-1", "album-demo-1.png", "18c28685a58e871de7edefc98a00e313847a23ac0ef176e61691bc4ce76cadbb", "2026-09-06", "糖化血红蛋白"),
        ExampleSpec("album-demo-2", "album-demo-2.png", "b9388502b954f593aaa6991d2fbdcbccfa3e1af2ac6cd811e94ed4f9710367d5", "2026-09-06", "肾功能"),
        ExampleSpec("album-demo-3", "album-demo-3.png", "1aa7e0b63cb28da59a3418866a39d68811a2139dab00cf5a2bcc37727995483f", "2026-09-06", "血脂"),
        ExampleSpec("album-demo-4", "album-demo-4.png", "d9fe799a224b6917f43e222079f19dea57ce4f9622237e915fc997ef828ea3d8", "2026-06-12", "糖化血红蛋白"),
        ExampleSpec("album-demo-5", "album-demo-5.png", "6dc3caff91c1c7ce0cfc18df3c12b3f41b6481a54d8c3b88faf9a021461cec1f", "2026-06-12", "肾功能")
    )
    val state: VaultState by lazy {
        VaultState(
            reports = examples.mapIndexed { index, item -> ReportRecord(
                id = "preview-example-${index + 1}", imageFileName = item.file,
                originalDisplayName = "示例·${item.category}", examDate = item.date,
                addedAt = index.toLong(), reportKind = ReportKind.LAB_REPORT,
                contentHash = item.hash, dateSource = ReportDateSource.USER,
                dateNeedsReview = false, personNeedsReview = false,
            ) },
            categories = examples.mapIndexed { index, item -> ProjectCategory(
                "preview-category-${index + 1}", item.category, false, ProjectTaxonomy.groupFor(item.category)
            ) },
            categoryAssignments = examples.mapIndexed { index, _ -> ReportCategoryAssignment(
                "preview-example-${index + 1}", "preview-category-${index + 1}",
                CategoryAssignmentSource.MANUAL, 100, false, 0
            ) },
        )
    }

    fun isPreview(report: ReportRecord): Boolean = state.reports.any {
        it.id == report.id && it.imageFileName == report.imageFileName && it.contentHash == report.contentHash
    }

    /** Match the exact previously installed demo originals, never a user title or name. */
    fun isLegacyExample(report: ReportRecord): Boolean = examples.any {
        it.legacyId == report.id && it.file == report.imageFileName && it.hash == report.contentHash
    }

    fun withoutLegacyExamples(value: VaultState): VaultState {
        val removedIds = value.reports.filter(::isLegacyExample).mapTo(hashSetOf()) { it.id }
        if (removedIds.isEmpty()) return value
        val links = value.categoryAssignments.filterNot { it.reportId in removedIds }
        val remainingCategoryIds = links.mapTo(hashSetOf()) { it.categoryId }
        return value.copy(
            reports = value.reports.filterNot { it.id in removedIds },
            categoryAssignments = links,
            measurements = value.measurements.filterNot { it.reportId in removedIds },
            categories = value.categories.filterNot { it.id.startsWith("demo-category-") && it.id !in remainingCategoryIds },
        )
    }

    fun afterSave(previous: VaultState, next: VaultState): VaultState {
        val clean = withoutLegacyExamples(next)
        return clean.copy(hasImportedReports = previous.hasImportedReports || next.hasImportedReports ||
            previous.reports.any { !isLegacyExample(it) } || clean.reports.isNotEmpty())
    }

    fun presentation(stored: VaultState, hasImported: Boolean = stored.hasImportedReports, loadFailed: Boolean = false): VaultState =
        if (stored.reports.isEmpty() && !hasImported && !loadFailed) state else stored
}
