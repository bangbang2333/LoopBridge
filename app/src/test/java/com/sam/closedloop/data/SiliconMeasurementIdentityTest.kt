package com.sam.closedloop.data

import com.sam.closedloop.notification.GlucoseNotification
import java.util.Calendar
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test

class SiliconMeasurementIdentityTest {
    private lateinit var originalTimeZone: TimeZone
    private val sources = listOf(
        GlucoseSourceStore.SILICON_Q_PACKAGE,
        GlucoseSourceStore.SILICON_DYNAMIC_PACKAGE,
        GlucoseSourceStore.SILICON_HEALTH_PACKAGE
    )

    @Before fun setUp() {
        originalTimeZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Taipei"))
    }

    @After fun tearDown() { TimeZone.setDefault(originalTimeZone) }

    @Test fun aheadMinuteIsStableAcrossCallbackAndRecoveryScan() {
        sources.forEach { source ->
            val original = notification(source, "08:32", time(3, 8, 31, 42))
            val recovered = original.copy(readAtMillis = time(3, 8, 32, 47))
            assertEquals(source, time(3, 8, 31, 0), GlucoseMeasurement.measuredAtMillis(original))
            assertEquals(source, GlucoseMeasurement.measuredAtMillis(original), GlucoseMeasurement.measuredAtMillis(recovered))
        }
    }

    @Test fun delayedFirstProcessingUsesOriginalPostTime() {
        sources.forEach { source ->
            val delayed = notification(source, "08:32", time(3, 8, 31, 42))
                .copy(readAtMillis = time(3, 8, 33, 5))
            assertEquals(source, time(3, 8, 31, 0), GlucoseMeasurement.measuredAtMillis(delayed))
        }
    }

    @Test fun midnightRereadKeepsOriginalMeasurementDayAndMinute() {
        sources.forEach { source ->
            val original = notification(source, "00:00", time(2, 23, 59, 42))
            val recovered = original.copy(readAtMillis = time(3, 0, 1, 10))
            assertEquals(source, time(2, 23, 59, 0), GlucoseMeasurement.measuredAtMillis(original))
            assertEquals(source, GlucoseMeasurement.measuredAtMillis(original), GlucoseMeasurement.measuredAtMillis(recovered))
        }
    }

    @Test fun staleNotificationDoesNotBecomeTodaysReading() {
        sources.forEach { source ->
            val original = notification(source, "08:32", time(2, 8, 32, 42))
            val recovered = original.copy(readAtMillis = time(3, 8, 33, 10))
            assertEquals(source, time(2, 8, 32, 0), GlucoseMeasurement.measuredAtMillis(recovered))
        }
    }

    @Test fun nextMeasurementWithSameValueKeepsDistinctIdentity() {
        sources.forEach { source ->
            val original = notification(source, "08:32", time(3, 8, 31, 42))
            val next = notification(source, "08:37", time(3, 8, 36, 42))
            assertEquals(source, original.valueText, next.valueText)
            assertNotEquals(source, GlucoseMeasurement.measuredAtMillis(original), GlucoseMeasurement.measuredAtMillis(next))
            assertEquals(source, 300_000L, GlucoseMeasurement.measuredAtMillis(next) - GlucoseMeasurement.measuredAtMillis(original))
        }
    }

    @Test fun displayedMinuteBehindPostTimeRemainsUnchanged() {
        sources.forEach { source ->
            val original = notification(source, "08:30", time(3, 8, 31, 42))
            assertEquals(source, time(3, 8, 30, 0), GlucoseMeasurement.measuredAtMillis(original))
        }
    }

    @Test fun signedProfileEntryUsesTheSameStableIdentity() {
        sources.forEach { source ->
            val original = notification(source, "08:32", time(3, 8, 31, 42))
            val profileMeasurement = GlucoseMeasurement.measuredAtMillis(
                displayTime = original.glucoseTimeText,
                postTimeMillis = original.postTimeMillis,
                readAtMillis = time(3, 8, 32, 47),
                relativeTimeSupported = false,
                sourcePackage = source
            )
            assertEquals(source, GlucoseMeasurement.measuredAtMillis(original), profileMeasurement)
        }
    }

    private fun notification(source: String, displayTime: String, postedAt: Long) = GlucoseNotification(
        rawTitle = null, rawText = null, valueText = "4.6", arrowText = "→",
        glucoseTimeText = displayTime, sourcePackage = source,
        postTimeMillis = postedAt, readAtMillis = postedAt
    )

    private fun time(day: Int, hour: Int, minute: Int, second: Int) = Calendar.getInstance().apply {
        clear()
        set(2026, Calendar.OCTOBER, day, hour, minute, second)
    }.timeInMillis
}
