package com.sam.closedloop.album.ocr

import com.sam.closedloop.album.data.ReportDateSource
import com.sam.closedloop.album.util.DateSuggestion

/** Resolves the persisted report date without promoting an arbitrary timestamp from the image. */
object ReportDateResolver {
    private const val RELIABLE_BODY_DATE_SCORE = 60

    fun resolve(
        fileSuggestion: DateSuggestion.Suggestion,
        recognizedDate: RecognizedReportDate?,
    ): DateSuggestion.Suggestion = if (
        recognizedDate != null &&
        recognizedDate.score >= RELIABLE_BODY_DATE_SCORE &&
        DateSuggestion.isValid(recognizedDate.isoDate)
    ) {
        DateSuggestion.Suggestion(recognizedDate.isoDate, ReportDateSource.OCR)
    } else {
        fileSuggestion
    }
}
