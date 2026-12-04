package com.sam.closedloop.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GlucoseNotificationParserTest {
    @Test
    fun parsesYuwellStableTrendText() {
        val parsed = GlucoseNotificationParser.parse(
            raw = "鱼跃安耐糖 | 19:55 8.3mmol/L 维持稳定状态",
            imageTrend = null,
            hasCustomViewText = false
        )

        assertEquals("8.3 mmol/L", parsed?.valueText)
        assertEquals("→", parsed?.arrowText)
    }

    @Test
    fun parsesYuwellRapidDownTrendText() {
        val parsed = GlucoseNotificationParser.parse(
            raw = "鱼跃安耐糖 | 19:55 3.1mmol/L 快速下降并靠近临界值",
            imageTrend = null,
            hasCustomViewText = false
        )

        assertEquals("3.1 mmol/L", parsed?.valueText)
        assertEquals("↓", parsed?.arrowText)
    }

    @Test
    fun parsesYuwellProductionRapidTrendSynonyms() {
        val rising = GlucoseNotificationParser.parse(
            raw = "鱼跃安耐糖 | 19:55 8.3mmol/L 迅速升高",
            imageTrend = null,
            hasCustomViewText = false
        )
        val falling = GlucoseNotificationParser.parse(
            raw = "鱼跃安耐糖 | 19:58 4.8mmol/L 迅速下降",
            imageTrend = null,
            hasCustomViewText = false
        )

        assertEquals("↑", rising?.arrowText)
        assertEquals("↓", falling?.arrowText)
    }

    @Test
    fun unknownYuwellTrendStillKeepsValue() {
        val parsed = GlucoseNotificationParser.parse(
            raw = "鱼跃安耐糖 | 20:01 6.1mmol/L 趋势更新中",
            imageTrend = null,
            hasCustomViewText = false
        )

        assertEquals("6.1 mmol/L", parsed?.valueText)
        assertNull(parsed?.arrowText)
    }

    @Test
    fun parsesOutaiCustomViewTextOrderFromScreenshot() {
        val parsed = GlucoseNotificationParser.parse(
            raw = "欧态健康 | 更新时间：19:53 | 8.3 | → | mmol/L",
            imageTrend = null,
            hasCustomViewText = true
        )

        assertEquals("8.3 mmol/L", parsed?.valueText)
        assertEquals("→", parsed?.arrowText)
    }

    @Test
    fun unrelatedTimeOnlyTextDoesNotBecomeGlucose() {
        val parsed = GlucoseNotificationParser.parse(
            raw = "设备持续监测中 | 19:53",
            imageTrend = null,
            hasCustomViewText = false
        )

        assertNull(parsed)
    }

    @Test
    fun customViewVersionAndTimeWithoutUnitDoNotBecomeGlucose() {
        val parsed = GlucoseNotificationParser.parse(
            raw = "设备持续监测 | 09:03 | 固件版本 3.2",
            imageTrend = null,
            hasCustomViewText = true
        )

        assertNull(parsed)
    }

    @Test
    fun parserDoesNotTakeTailDigitsFromOversizedUnitBoundNumber() {
        val parsed = GlucoseNotificationParser.parse(
            raw = "当前血糖 123.4 mmol/L | 09:03",
            imageTrend = null,
            hasCustomViewText = true
        )

        assertNull(parsed)
    }

    @Test
    fun parsesUnitRenderedInSeparateSpacedViews() {
        val parsed = GlucoseNotificationParser.parse(
            raw = "当前血糖 | 6.2 | → | mmol ／ L | 09:03",
            imageTrend = null,
            hasCustomViewText = true
        )

        assertEquals("6.2 mmol/L", parsed?.valueText)
        assertEquals("→", parsed?.arrowText)
    }

    @Test
    fun parsesSiliconHealthSeparatedUnitAndImageTrend() {
        val parsed = GlucoseNotificationParser.parse(
            raw = "硅基动感健康 | 6.2 | mmol/L | 09:03",
            imageTrend = "↗",
            hasCustomViewText = true
        )

        assertEquals("6.2 mmol/L", parsed?.valueText)
        assertEquals("↗", parsed?.arrowText)
    }

    @Test
    fun parsesSiliconHealthGs1ProCardWithoutInventingTrend() {
        val parsed = GlucoseNotificationParser.parse(
            raw = "14.8 | mmol/L | 12:33",
            imageTrend = null,
            hasCustomViewText = true
        )

        assertEquals("14.8 mmol/L", parsed?.valueText)
        assertNull(parsed?.arrowText)
    }

    @Test
    fun parsesMicrotechSeparatedValueUnitAndTimeWithoutInventingTrend() {
        val parsed = GlucoseNotificationParser.parse(
            raw = "微泰动态 | 6.2 | mmol/L | 09:03",
            imageTrend = null,
            hasCustomViewText = true
        )

        assertEquals("6.2 mmol/L", parsed?.valueText)
        assertNull(parsed?.arrowText)
    }

    @Test
    fun parsesMicrotechDongtaiCardWithoutInventingTrend() {
        val parsed = GlucoseNotificationParser.parse(
            raw = "6.2 | mmol/L | 09:03",
            imageTrend = null,
            hasCustomViewText = true
        )

        assertEquals("6.2 mmol/L", parsed?.valueText)
        assertNull(parsed?.arrowText)
    }

    @Test
    fun parsesSannorNewRemoteViewWithImageTrend() {
        val parsed = GlucoseNotificationParser.parse(
            raw = "8.3 | mmol/L | 爱看健康 | 19:53",
            imageTrend = "↘",
            hasCustomViewText = true
        )

        assertEquals("8.3 mmol/L", parsed?.valueText)
        assertEquals("↘", parsed?.arrowText)
    }
}
