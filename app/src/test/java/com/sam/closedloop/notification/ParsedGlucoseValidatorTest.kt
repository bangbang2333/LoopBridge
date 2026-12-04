package com.sam.closedloop.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ParsedGlucoseValidatorTest {
    private val now = 1_784_686_000_000L

    @Test
    fun acceptsFreshPlausibleRealtimeReading() {
        val result = ParsedGlucoseValidator.validate(7.4, now - 60_000L, now)

        assertTrue(result.accepted)
    }

    @Test
    fun rejectsMissingAndOutOfRangeValues() {
        assertEquals(
            ParsedGlucoseValidator.RejectionReason.MISSING_VALUE,
            ParsedGlucoseValidator.validate(null, now, now).rejectionReason
        )
        assertEquals(
            ParsedGlucoseValidator.RejectionReason.VALUE_OUT_OF_RANGE,
            ParsedGlucoseValidator.validate(1.9, now, now).rejectionReason
        )
        assertEquals(
            ParsedGlucoseValidator.RejectionReason.VALUE_OUT_OF_RANGE,
            ParsedGlucoseValidator.validate(30.1, now, now).rejectionReason
        )
    }

    @Test
    fun rejectsStaleNotificationThatOnlyLooksLikeRealtimeGlucose() {
        val result = ParsedGlucoseValidator.validate(7.4, now - 10 * 60_000L - 1L, now)

        assertEquals(
            ParsedGlucoseValidator.RejectionReason.MEASUREMENT_TOO_OLD,
            result.rejectionReason
        )
    }

    @Test
    fun staleMeasurementDoesNotScheduleUnproductiveCardReread() {
        assertFalse(
            NotificationValidationRetryPolicy.shouldRetry(
                ParsedGlucoseValidator.RejectionReason.MEASUREMENT_TOO_OLD
            )
        )
        assertTrue(
            NotificationValidationRetryPolicy.shouldRetry(
                ParsedGlucoseValidator.RejectionReason.MEASUREMENT_IN_FUTURE
            )
        )
    }

    @Test
    fun rejectsImplausiblyFutureMeasurement() {
        val result = ParsedGlucoseValidator.validate(7.4, now + 5 * 60_000L + 1L, now)

        assertEquals(
            ParsedGlucoseValidator.RejectionReason.MEASUREMENT_IN_FUTURE,
            result.rejectionReason
        )
    }
}
