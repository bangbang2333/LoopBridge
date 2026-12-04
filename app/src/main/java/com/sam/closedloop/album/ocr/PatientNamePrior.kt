package com.sam.closedloop.album.ocr

import com.sam.closedloop.album.data.PersonOrganization
import com.sam.closedloop.album.data.ReportRecord

data class EstablishedPatientName(
    val name: String,
    val reportCount: Int,
)

/** Local, explainable prior built only from repeatedly recognized or user-confirmed names. */
object PatientNamePrior {
    fun established(
        reports: List<ReportRecord>,
        persistedNames: Collection<String> = emptyList(),
        additionalConfirmedNames: Collection<String> = emptyList(),
    ): List<EstablishedPatientName> {
        val counts = (reports.asSequence()
            .filter { !it.personNeedsReview }
            .map { it.personName } + additionalConfirmedNames.asSequence())
            .map(PersonOrganization::normalizeName)
            .filter(::isSafePriorName)
            .groupingBy { it }
            .eachCount()
        val persisted = persistedNames.asSequence()
            .map(PersonOrganization::normalizeName)
            .filter(::isSafePriorName)
            .toSet()
        return (counts.filterValues { it >= ESTABLISH_REPORT_COUNT }.keys + persisted)
            .map { name -> EstablishedPatientName(name, counts[name] ?: 0) }
            .sortedWith(
                compareByDescending<EstablishedPatientName>(EstablishedPatientName::reportCount)
                    .thenByDescending { it.name.length }
                    .thenBy(EstablishedPatientName::name),
            )
    }

    fun match(
        candidates: List<OcrCandidate>,
        establishedNames: List<EstablishedPatientName>,
    ): PatientNameResult? {
        if (candidates.isEmpty() || establishedNames.isEmpty()) return null
        val compactRows = candidates.map { it.text.replace(whitespace, "") }
        val matched = establishedNames.mapNotNull { patient ->
            val occurrences = compactRows.count { row -> row.contains(patient.name) }
            patient.takeIf { occurrences > 0 }?.let { Match(it, occurrences) }
        }
        val best = matched.sortedWith(
            compareByDescending<Match>(Match::occurrences)
                .thenByDescending { it.patient.reportCount }
                .thenByDescending { it.patient.name.length }
                .thenBy { it.patient.name },
        ).firstOrNull() ?: return null
        return PatientNameResult(best.patient.name, PRIOR_CONFIDENCE, needsReview = false)
    }

    fun persistedNames(
        reports: List<ReportRecord>,
        existing: Collection<String>,
    ): List<String> = established(reports, existing).map(EstablishedPatientName::name)

    private fun isSafePriorName(name: String): Boolean =
        name.length >= MIN_NAME_LENGTH && name.matches(chineseName)

    private data class Match(
        val patient: EstablishedPatientName,
        val occurrences: Int,
    )

    private val whitespace = Regex("\\s+")
    private val chineseName = Regex("[\\u3400-\\u9FFF·]{2,6}")
    private const val MIN_NAME_LENGTH = 2
    private const val ESTABLISH_REPORT_COUNT = 2
    private const val PRIOR_CONFIDENCE = 86
}
