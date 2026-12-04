package com.sam.closedloop.notification

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class GlucoseTimeTextTest {
    @Test
    fun chineseDayPeriodsAreNormalizedToTwentyFourHourTime() {
        val normalized = GlucoseTimeText.normalizeChineseDayPeriodTimes(
            "上午12:01 | 上午9:02 | 下午12:03 | 下午1:04 | " +
                "中午1:05 | 晚上11:06 | 凌晨12:07 | 早上7：08"
        )

        assertEquals(
            "00:01 | 09:02 | 12:03 | 13:04 | 13:05 | 23:06 | 00:07 | 07:08",
            normalized
        )
    }

    @Test
    fun invalidChineseDayPeriodHourIsNotInvented() {
        assertEquals(
            "更新时间：下午19:53",
            GlucoseTimeText.normalizeChineseDayPeriodTimes("更新时间：下午19:53")
        )
    }

    @Test
    fun changingRelativeLabelKeepsOneSemanticFingerprint() {
        val justNow = GlucoseTimeText.normalizeRelativeForFingerprint(
            "微泰动泰 | 6.5 | mmol/L | 刚刚",
            localMillis(2026, Calendar.JULY, 31, 18, 28, 42)
        )
        val threeMinutesLater = GlucoseTimeText.normalizeRelativeForFingerprint(
            "微泰动泰 | 6.5 | mmol/L | 3\u00A0分钟前",
            localMillis(2026, Calendar.JULY, 31, 18, 31, 32)
        )

        assertEquals(justNow, threeMinutesLater)
    }

    private fun localMillis(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int
    ): Long = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai")).apply {
        clear()
        set(year, month, day, hour, minute, second)
    }.timeInMillis
}
