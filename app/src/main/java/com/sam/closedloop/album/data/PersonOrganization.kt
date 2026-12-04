package com.sam.closedloop.album.data

data class PersonSummary(
    val key: String,
    val displayName: String,
    val reportCount: Int,
    val needsReview: Boolean,
)

/** Local-only grouping of reports by the person name printed on the source document. */
object PersonOrganization {
    const val PENDING_DISPLAY_NAME = "未指定"

    fun normalizeName(value: String): String = value
        .replace(Regex("\\s+"), "")
        .trim('：', ':', '，', ',', '；', ';')

    fun keyFor(report: ReportRecord): String = normalizeName(report.personName)

    fun displayName(key: String): String = normalizeName(key).ifBlank { PENDING_DISPLAY_NAME }

    fun summaries(reports: List<ReportRecord>): List<PersonSummary> = reports
        .groupBy(::keyFor)
        .map { (key, items) ->
            PersonSummary(
                key = key,
                displayName = displayName(key),
                reportCount = items.size,
                needsReview = key.isBlank() || items.any(ReportRecord::personNeedsReview),
            )
        }
        .sortedWith(
            compareByDescending<PersonSummary>(PersonSummary::reportCount)
                .thenBy { it.key.isBlank() }
                .thenBy(PersonSummary::displayName),
        )

    fun defaultKey(reports: List<ReportRecord>): String = summaries(reports).firstOrNull()?.key.orEmpty()

    fun resolveSelectedKey(reports: List<ReportRecord>, savedKey: String, hasSavedSelection: Boolean): String {
        val normalizedSaved = normalizeName(savedKey)
        val available = summaries(reports)
        return if (hasSavedSelection && available.any { it.key == normalizedSaved }) {
            normalizedSaved
        } else {
            available.firstOrNull()?.key.orEmpty()
        }
    }

    fun reportsFor(reports: List<ReportRecord>, selectedKey: String): List<ReportRecord> {
        val normalized = normalizeName(selectedKey)
        return reports.filter { keyFor(it) == normalized }
    }
}
