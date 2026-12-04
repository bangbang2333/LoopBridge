package com.sam.closedloop.album.data

data class AlbumMonth(val key: String, val title: String, val reports: List<ReportRecord>)

/** Search and grouping use document metadata only, never inferred medical results. */
object AlbumPresentation {
    private val cameraFileName = Regex("^(?:(?:img|dsc|pxl|screenshot|mmexport|微信图片|屏幕截图)[ _-]*\\d.*|[\\d _.\\-]+)$",
        RegexOption.IGNORE_CASE)

    internal fun listTitle(report: ReportRecord, verifiedCategories: List<String>): String {
        val name = report.originalDisplayName.substringBeforeLast('.').trim()
        return verifiedCategories.singleOrNull()
            ?: name.takeIf { it.isNotEmpty() && !cameraFileName.matches(it) }
            ?: report.reportKind.displayName
    }

    fun dayTitle(day: String): String {
        if (day == "undated") return "日期待确认"
        val parts = day.split('-')
        return if (parts.size == 3) "${parts[0]}年${parts[1].toIntOrNull() ?: parts[1]}月${parts[2].toIntOrNull() ?: parts[2]}日" else day
    }

    /** Compare exactly the visible result set, ordered oldest to newest; unknown dates stay separate. */
    fun comparisonReports(reports: List<ReportRecord>): List<ReportRecord> = reports.distinctBy { it.id }
        .sortedWith(compareBy<ReportRecord> { !AlbumOrganization.hasReliableReportDate(it) }
            .thenBy { if (AlbumOrganization.hasReliableReportDate(it)) it.examDate else "" }
            .thenBy { it.addedAt })

    fun groups(report: ReportRecord, state: VaultState): List<String> =
        GalleryOrganization.groupsForReport(report.id, state.categories, state.categoryAssignments)
            .map { it.name }.ifEmpty { listOf("其他检查") }

    fun filter(reports: List<ReportRecord>, state: VaultState, query: String, group: String): List<ReportRecord> {
        val needle = query.trim()
        return reports.filter { report ->
            val categoryIds = state.categoryAssignments.filter { it.reportId == report.id }.map { it.categoryId }.toSet()
            val labels = groups(report, state) + state.categories.filter { it.id in categoryIds }.map { it.name }
            (group.isEmpty() || group in groups(report, state)) &&
                (needle.isEmpty() ||
                    listOf(report.originalDisplayName, report.hospital, report.personName, report.examDate)
                        .plus(labels).any { it.contains(needle, ignoreCase = true) })
        }
    }

    fun months(reports: List<ReportRecord>): List<AlbumMonth> {
        val dated = reports.filter(AlbumOrganization::hasReliableReportDate)
            .groupBy { it.examDate.take(7) }.toSortedMap(compareByDescending { it })
            .map { (month, items) ->
                AlbumMonth(month, month.substringBefore("-") + "年" +
                    (month.substringAfter("-").toIntOrNull()?.toString() ?: month.substringAfter("-")) + "月",
                    items.sortedWith(compareByDescending<ReportRecord> { it.examDate }.thenByDescending { it.addedAt }))
            }
        val undated = reports.filterNot(AlbumOrganization::hasReliableReportDate).sortedByDescending { it.addedAt }
        return if (undated.isEmpty()) dated else dated + AlbumMonth("undated", "日期待确认", undated)
    }
}
