package com.sam.closedloop.data

import com.sam.closedloop.notification.GlucoseNotification
import com.sam.closedloop.notification.GlucoseNotificationClassifier
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class GlucoseMeasurementTest {
    private lateinit var originalTimeZone: TimeZone

    @Before
    fun setUp() {
        originalTimeZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(originalTimeZone)
    }

    @Test
    fun staleEveningNotificationIsAssignedToPreviousDay() {
        val readAt = localMillis(2026, Calendar.JULY, 17, 11, 18, 56)

        val measuredAt = GlucoseMeasurement.measuredAtMillis(notification("19:18", readAt))

        assertEquals(localMillis(2026, Calendar.JULY, 16, 19, 18, 0), measuredAt)
    }

    @Test
    fun normalRecentNotificationStaysOnCurrentDay() {
        val readAt = localMillis(2026, Calendar.JULY, 17, 11, 20, 0)

        val measuredAt = GlucoseMeasurement.measuredAtMillis(notification("11:18", readAt))

        assertEquals(localMillis(2026, Calendar.JULY, 17, 11, 18, 0), measuredAt)
    }

    @Test
    fun outaiChineseAfternoonTimeReachesMeasurementAsTwentyFourHourTime() {
        val readAt = localMillis(2026, Calendar.AUGUST, 8, 13, 20, 0)
        val classification = GlucoseNotificationClassifier.classify(
            packageName = GlucoseSourceStore.OUTAI_PACKAGE,
            raw = "欧态健康 | 更新时间：下午1:19 | 5.2 | mmol/L",
            hasCustomViewText = true,
            isGroupSummary = false,
            notificationId = 0x2187,
            isOngoing = true
        )

        val measuredAt = GlucoseMeasurement.measuredAtMillis(
            notification(
                displayTime = requireNotNull(classification.measurementTimeText),
                referenceTime = readAt,
                sourcePackage = GlucoseSourceStore.OUTAI_PACKAGE
            )
        )

        assertEquals(localMillis(2026, Calendar.AUGUST, 8, 13, 19, 0), measuredAt)
    }

    @Test
    fun smallClockSkewAcrossMidnightCanUseNextDay() {
        val readAt = localMillis(2026, Calendar.JULY, 17, 23, 59, 0)

        val measuredAt = GlucoseMeasurement.measuredAtMillis(notification("00:01", readAt))

        assertEquals(localMillis(2026, Calendar.JULY, 18, 0, 1, 0), measuredAt)
    }

    @Test
    fun siliconSourcesRetainV1083AheadMinuteNormalization() {
        val readAt = localMillis(2026, Calendar.JULY, 17, 11, 17, 13)
        val expected = localMillis(2026, Calendar.JULY, 17, 11, 17, 0)

        listOf(
            GlucoseSourceStore.SILICON_Q_PACKAGE,
            GlucoseSourceStore.SILICON_DYNAMIC_PACKAGE,
            GlucoseSourceStore.SILICON_HEALTH_PACKAGE
        ).forEach { sourcePackage ->
            val measuredAt = GlucoseMeasurement.measuredAtMillis(
                notification(
                    displayTime = "11:18",
                    referenceTime = readAt,
                    sourcePackage = sourcePackage
                )
            )

            assertEquals(sourcePackage, expected, measuredAt)
        }
    }

    @Test
    fun omronDisplayedNextMinuteIsPreservedAcrossReread() {
        val displayedMinute = localMillis(2026, Calendar.JULY, 17, 11, 18, 0)
        val firstCallback = notification(
            displayTime = "11:18",
            referenceTime = localMillis(2026, Calendar.JULY, 17, 11, 17, 58),
            sourcePackage = GlucoseSourceStore.OMRON_DYNAMIC_PACKAGE
        )
        val backgroundReread = firstCallback.copy(
            readAtMillis = localMillis(2026, Calendar.JULY, 17, 11, 18, 51)
        )

        val firstMeasuredAt = GlucoseMeasurement.measuredAtMillis(firstCallback)
        val rereadMeasuredAt = GlucoseMeasurement.measuredAtMillis(backgroundReread)

        assertEquals(displayedMinute, firstMeasuredAt)
        assertEquals(firstMeasuredAt, rereadMeasuredAt)
    }

    @Test
    fun microtechRelativeTimeUsesStableMeasurementMinute() {
        val justNow = notification(
            displayTime = "刚刚",
            referenceTime = localMillis(2026, Calendar.JULY, 31, 18, 28, 42),
            sourcePackage = GlucoseSourceStore.MICROTECH_DONGTAI_PACKAGE
        )
        val threeMinutesLater = notification(
            displayTime = "3 分钟前",
            referenceTime = localMillis(2026, Calendar.JULY, 31, 18, 31, 32),
            sourcePackage = GlucoseSourceStore.MICROTECH_DONGTAI_PACKAGE
        )

        val firstMeasuredAt = GlucoseMeasurement.measuredAtMillis(justNow)
        val laterMeasuredAt = GlucoseMeasurement.measuredAtMillis(threeMinutesLater)

        assertEquals(localMillis(2026, Calendar.JULY, 31, 18, 28, 0), firstMeasuredAt)
        assertEquals(firstMeasuredAt, laterMeasuredAt)
    }

    @Test
    fun nonMicrotechRelativeTimeKeepsExistingFallbackBehavior() {
        val referenceTime = localMillis(2026, Calendar.JULY, 31, 18, 31, 32)
        val measuredAt = GlucoseMeasurement.measuredAtMillis(
            notification(
                displayTime = "3 分钟前",
                referenceTime = referenceTime,
                sourcePackage = GlucoseSourceStore.SILICON_DYNAMIC_PACKAGE
            )
        )

        assertEquals(referenceTime, measuredAt)
    }

    @Test
    fun outOfRangeReadingIsRejected() {
        assertNull(GlucoseMeasurement.valueMmolL(notification(valueText = "31.0 mmol/L")))
    }

    @Test
    fun authorizedCorrectionChangesEffectiveButNotRawValue() {
        val notification = notification(valueText = "5.6 mmol/L").copy(
            correctionApplied = true,
            correctionOffsetMmolL = -0.8
        )

        assertEquals(5.6, GlucoseMeasurement.rawValueMmolL(notification)!!, 0.0)
        assertEquals(4.8, GlucoseMeasurement.valueMmolL(notification)!!, 0.0)
    }

    @Test
    fun correctedValueOutsideCanonicalRangeIsRejected() {
        val notification = notification(valueText = "2.1 mmol/L").copy(
            correctionApplied = true,
            correctionOffsetMmolL = -0.2
        )

        assertNull(GlucoseMeasurement.valueMmolL(notification))
    }

    private fun notification(
        displayTime: String = "11:18",
        referenceTime: Long = 1_784_686_000_000L,
        valueText: String = "5.6 mmol/L",
        sourcePackage: String = "com.sisensing.eco"
    ) = GlucoseNotification(
        rawTitle = null,
        rawText = null,
        valueText = valueText,
        arrowText = "→",
        glucoseTimeText = displayTime,
        sourcePackage = sourcePackage,
        postTimeMillis = referenceTime,
        readAtMillis = referenceTime
    )

    private fun localMillis(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int
    ): Long = Calendar.getInstance().apply {
        clear()
        set(year, month, day, hour, minute, second)
    }.timeInMillis
}
