package com.sam.closedloop.album.data

data class AlbumDaySection(
    val key: String,
    val title: String,
    val reports: List<ReportRecord>,
)

/** Groups the album only by a report date read from the document or confirmed by the user. */
object AlbumOrganization {
    fun sections(reports: List<ReportRecord>): List<AlbumDaySection> {
        val reliable = reports.filter(::hasReliableReportDate)
            .groupBy(ReportRecord::examDate)
            .toSortedMap(compareByDescending(String::toString))
            .map { (date, items) ->
                AlbumDaySection(
                    key = date,
                    title = date,
                    reports = items.sortedByDescending(ReportRecord::addedAt),
                )
            }
        val undated = reports.filterNot(::hasReliableReportDate)
            .sortedByDescending(ReportRecord::addedAt)
        return if (undated.isEmpty()) reliable else reliable + AlbumDaySection(
            key = "undated",
            title = "日期待定",
            reports = undated,
        )
    }

    fun hasReliableReportDate(report: ReportRecord): Boolean =
        !report.dateNeedsReview && report.dateSource in setOf(ReportDateSource.OCR, ReportDateSource.USER)
}
