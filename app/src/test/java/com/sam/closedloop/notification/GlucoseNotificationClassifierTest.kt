package com.sam.closedloop.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseNotificationClassifierTest {
    @Test
    fun siliconQLiveNotificationIsAccepted() {
        val result = classify(
            "当前血糖:3.1mmol/L | 09:03 | 硅基轻享，轻松控糖",
            custom = true
        )

        assertTrue(result.isLiveReading)
        assertEquals("09:03", result.measurementTimeText)
    }

    @Test
    fun siliconQForegroundServiceCardDoesNotRequireOngoingEventFlag() {
        val raw = "当前血糖:6.7mmol/L | 13:46 | 硅基轻享，轻松控糖"
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_Q,
            raw = raw,
            hasCustomViewText = true,
            isGroupSummary = false,
            notificationId = 8888,
            isOngoing = false,
            isForegroundService = true,
            customViewRaw = raw,
            notificationChannelId = SILICON_Q_CHANNEL
        )

        assertTrue(result.isLiveReading)
        assertEquals("13:46", result.measurementTimeText)
    }

    @Test
    fun siliconQVerifiedCustomCardKeepsLegacyBehaviorWithoutFrameworkFlags() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_Q,
            raw = "当前血糖:6.7mmol/L | 13:46 | 硅基轻享，轻松控糖",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = false,
            isForegroundService = false,
            notificationChannelId = "vendor_changed_channel"
        )

        assertTrue(result.isLiveReading)
    }

    @Test
    fun historicalLowAlertIsNeverRealtimeData() {
        val result = classify(
            "硅基轻享 | 您的血糖偏低, 当前3.8mmol/L | 您的血糖偏低, 当前3.8mmol/L"
        )

        assertEquals(GlucoseNotificationClassifier.Kind.HISTORICAL_ALERT, result.kind)
    }

    @Test
    fun historicalHighAlertIsNeverRealtimeData() {
        val result = classify("硅基轻享 | 您的血糖偏高, 当前10.2mmol/L")

        assertEquals(GlucoseNotificationClassifier.Kind.HISTORICAL_ALERT, result.kind)
    }

    @Test
    fun mmolValueWithoutMeasurementTimeIsRejectedAsAmbiguous() {
        val result = classify("硅基轻享 | 当前血糖:3.8mmol/L", custom = true)

        assertEquals(GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE, result.kind)
        assertEquals("missing_measurement_time", result.reason)
    }

    @Test
    fun groupSummaryIsNeverRealtimeData() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_Q,
            raw = "硅基轻享 | 4 条通知",
            hasCustomViewText = false,
            isGroupSummary = true
        )

        assertEquals(GlucoseNotificationClassifier.Kind.GROUP_SUMMARY, result.kind)
    }

    @Test
    fun dynamicSourceCustomRealtimeNotificationIsAcceptedBySameRules() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_DYNAMIC,
            raw = "血糖 6.2mmol/L | 09:03 | →",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true,
            notificationChannelId = SILICON_DYNAMIC_CHANNEL
        )

        assertTrue(result.isLiveReading)
    }

    @Test
    fun dynamicSourceHistoricalAlertIsRejectedBySameRules() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_DYNAMIC,
            raw = "硅基动感 | 您的血糖偏低, 当前3.8mmol/L",
            hasCustomViewText = false,
            isGroupSummary = false
        )

        assertEquals(GlucoseNotificationClassifier.Kind.HISTORICAL_ALERT, result.kind)
    }

    @Test
    fun standardNotificationWithoutRealtimeMarkerIsRejected() {
        val result = classify("血糖 3.8mmol/L | 09:03")

        assertEquals(GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE, result.kind)
        assertEquals("missing_canonical_content", result.reason)
    }

    @Test
    fun verifiedSiliconDynamicCustomCardKeepsLegacyNonOngoingBehavior() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_DYNAMIC,
            raw = "当前血糖 6.2mmol/L | 09:03 | →",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = false,
            notificationChannelId = SILICON_DYNAMIC_CHANNEL
        )

        assertTrue(result.isLiveReading)
    }

    @Test
    fun customCardVersionAndTimeWithoutUnitAreNotAcceptedAsGlucose() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_DYNAMIC,
            raw = "设备持续监测 | 09:03 | 固件版本 3.2",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true,
            notificationChannelId = SILICON_DYNAMIC_CHANNEL
        )

        assertEquals(GlucoseNotificationClassifier.Kind.NOT_GLUCOSE, result.kind)
        assertEquals("no_glucose_measurement", result.reason)
    }

    @Test
    fun microtechUnavailablePlaceholderIsAnExplicitSourceStatus() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = MICROTECH,
            raw = "-- | mmol/L | -- | -- | mmol/L | --",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true
        )

        assertEquals(GlucoseNotificationClassifier.Kind.SOURCE_STATUS, result.kind)
        assertEquals("source_status:glucose_unavailable", result.reason)
    }

    @Test
    fun microtechDongtaiUnavailablePlaceholderUsesTheSameSourceStatus() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = MICROTECH_DONGTAI,
            raw = "微泰动泰 | --.- mmol/L | --",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true
        )

        assertEquals(GlucoseNotificationClassifier.Kind.SOURCE_STATUS, result.kind)
        assertEquals("source_status:glucose_unavailable", result.reason)
    }

    @Test
    fun unavailablePlaceholderClassificationIsLimitedToMicrotechProfiles() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_DYNAMIC,
            raw = "硅基动感 | -- | mmol/L | --",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true
        )

        assertEquals(GlucoseNotificationClassifier.Kind.NOT_GLUCOSE, result.kind)
        assertEquals("no_glucose_measurement", result.reason)
    }

    @Test
    fun oversizedUnitBoundNumberCannotBeAcceptedFromItsTailDigits() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_DYNAMIC,
            raw = "当前血糖 123.4 mmol/L | 09:03",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true,
            notificationChannelId = SILICON_DYNAMIC_CHANNEL
        )

        assertEquals(GlucoseNotificationClassifier.Kind.NOT_GLUCOSE, result.kind)
        assertEquals("no_glucose_measurement", result.reason)
    }

    @Test
    fun spacedFullWidthUnitStillCountsAsAnExplicitMeasurement() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_DYNAMIC,
            raw = "当前血糖 | 6.2 | → | mmol ／ L | 09:03",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true,
            notificationChannelId = SILICON_DYNAMIC_CHANNEL
        )

        assertTrue(result.isLiveReading)
    }

    @Test
    fun ongoingSiliconAlarmWithCompleteGlucoseFieldsIsStillRejected() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_DYNAMIC,
            raw = "紧急低血糖 | 3.1 mmol/L | 09:03",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true,
            notificationChannelId = SILICON_DYNAMIC_CHANNEL
        )

        assertEquals(GlucoseNotificationClassifier.Kind.HISTORICAL_ALERT, result.kind)
    }

    @Test
    fun alarmInOuterNotificationCannotBeHiddenByValidCustomCard() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_DYNAMIC,
            raw = "高血糖报警 | 阈值 10.0 mmol/L | 当前卡片 6.2 mmol/L | 09:03",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true,
            customViewRaw = "当前血糖 6.2 mmol/L | 09:03 | →",
            notificationChannelId = SILICON_DYNAMIC_CHANNEL
        )

        assertEquals(GlucoseNotificationClassifier.Kind.HISTORICAL_ALERT, result.kind)
    }

    @Test
    fun canonicalCustomCardIsReturnedWithoutOuterMetadataNumbers() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_DYNAMIC,
            raw = "硅基动感 版本 9.9 | 当前血糖 6.2 mmol/L | 09:03",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true,
            customViewRaw = "当前血糖 6.2 mmol/L | 09:03 | →",
            notificationChannelId = SILICON_DYNAMIC_CHANNEL
        )

        assertTrue(result.isLiveReading)
        assertEquals("当前血糖 6.2 mmol/L | 09:03 | →", result.canonicalContent)
    }

    @Test
    fun siliconDynamicForegroundServiceCardDoesNotRequireOngoingEventFlag() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_DYNAMIC,
            raw = "当前血糖:7.5mmol/L | 10:33 | 硅基动感，控糖陪伴",
            hasCustomViewText = true,
            isGroupSummary = false,
            notificationId = 8888,
            isOngoing = false,
            isForegroundService = true,
            customViewRaw = "当前血糖:7.5mmol/L | 10:33 | 硅基动感，控糖陪伴",
            notificationChannelId = SILICON_DYNAMIC_CHANNEL
        )

        assertTrue(result.isLiveReading)
        assertEquals("10:33", result.measurementTimeText)
    }

    @Test
    fun siliconAlarmChannelWithAlarmTextIsRejected() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_DYNAMIC,
            raw = "高血糖提醒 | 当前血糖 12.2 mmol/L | 09:03 | →",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true,
            customViewRaw = "高血糖提醒 | 当前血糖 12.2 mmol/L | 09:03 | →",
            notificationChannelId = "JPush_3_7"
        )

        assertEquals(GlucoseNotificationClassifier.Kind.HISTORICAL_ALERT, result.kind)
    }

    @Test
    fun multipleGlucoseValuesAreRejectedInsteadOfGuessingCurrentValue() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_DYNAMIC,
            raw = "阈值 3.9 mmol/L | 当前 6.2 mmol/L | 09:03",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true,
            customViewRaw = "阈值 3.9 mmol/L | 当前 6.2 mmol/L | 09:03",
            notificationChannelId = SILICON_DYNAMIC_CHANNEL
        )

        assertEquals(GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE, result.kind)
        assertEquals("multiple_glucose_values", result.reason)
    }

    @Test
    fun multipleMeasurementTimesAreRejectedInsteadOfGuessingNewestTime() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_DYNAMIC,
            raw = "当前血糖 6.2 mmol/L | 测量 09:03 | 提醒 09:04",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true,
            customViewRaw = "当前血糖 6.2 mmol/L | 测量 09:03 | 提醒 09:04",
            notificationChannelId = SILICON_DYNAMIC_CHANNEL
        )

        assertEquals(GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE, result.kind)
        assertEquals("multiple_measurement_times", result.reason)
    }

    @Test
    fun disconnectedNotificationIsKeptOnlyForSourceHealth() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_DYNAMIC,
            raw = "蓝牙连接断开，请及时处理 | 08:48 | 硅基动感，控糖陪伴",
            hasCustomViewText = true,
            isGroupSummary = false
        )

        assertEquals(GlucoseNotificationClassifier.Kind.SOURCE_STATUS, result.kind)
        assertEquals("08:48", result.measurementTimeText)
    }

    @Test
    fun waitingNotificationIsKeptOnlyForSourceHealth() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_DYNAMIC,
            raw = "传感器数据同步中，请稍候 | 08:48 | 硅基动感，控糖陪伴",
            hasCustomViewText = true,
            isGroupSummary = false
        )

        assertEquals(GlucoseNotificationClassifier.Kind.SOURCE_STATUS, result.kind)
    }

    @Test
    fun yuwellForegroundReadingMatchesDecompiledServiceShape() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = YUWELL,
            raw = "鱼跃安耐糖 | 19:55 8.3mmol/L 维持稳定状态",
            hasCustomViewText = false,
            isGroupSummary = false,
            notificationId = 1,
            isOngoing = true
        )

        assertTrue(result.isLiveReading)
        assertEquals("19:55", result.measurementTimeText)
    }

    @Test
    fun yuwellForegroundReadingDoesNotDependOnTrendWording() {
        listOf(
            "鱼跃安耐糖 | 19:55 8.3mmol/L 迅速升高",
            "鱼跃安耐糖 | 19:58 4.8mmol/L 迅速下降",
            "鱼跃安耐糖 | 20:01 6.1mmol/L 趋势更新中"
        ).forEach { raw ->
            val result = GlucoseNotificationClassifier.classify(
                packageName = YUWELL,
                raw = raw,
                hasCustomViewText = false,
                isGroupSummary = false,
                notificationId = 1,
                isOngoing = true
            )

            assertTrue("Expected live reading for: $raw", result.isLiveReading)
        }
    }

    @Test
    fun yuwellForegroundAlertIsStillRejectedBeforeLiveShapeCheck() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = YUWELL,
            raw = "鱼跃安耐糖 | 19:55 3.1mmol/L | 低血糖提醒",
            hasCustomViewText = false,
            isGroupSummary = false,
            notificationId = 1,
            isOngoing = true
        )

        assertEquals(GlucoseNotificationClassifier.Kind.HISTORICAL_ALERT, result.kind)
    }

    @Test
    fun verifiedLiveSourceProfilesDoNotRequireTrend() {
        val results = listOf(
            "silicon-q" to GlucoseNotificationClassifier.classify(
                packageName = SILICON_Q,
                raw = "当前血糖 6.2 mmol/L | 09:03",
                hasCustomViewText = true,
                isGroupSummary = false
            ),
            "silicon-dynamic" to GlucoseNotificationClassifier.classify(
                packageName = SILICON_DYNAMIC,
                raw = "当前血糖 6.2 mmol/L | 09:03",
                hasCustomViewText = true,
                isGroupSummary = false
            ),
            "yuwell" to GlucoseNotificationClassifier.classify(
                packageName = YUWELL,
                raw = "鱼跃安耐糖 | 09:03 6.2mmol/L",
                hasCustomViewText = false,
                isGroupSummary = false,
                notificationId = 1,
                isOngoing = true
            ),
            "outai" to GlucoseNotificationClassifier.classify(
                packageName = OUTAI,
                raw = "欧态健康 | 更新时间：09:03 | 6.2 | mmol/L",
                hasCustomViewText = true,
                isGroupSummary = false,
                notificationId = 0x2187,
                isOngoing = true
            ),
            "cofoe-outai" to GlucoseNotificationClassifier.classify(
                packageName = COFOE_OUTAI,
                raw = "可孚欧态 | 更新时间：09:03 | 6.2 | mmol/L",
                hasCustomViewText = true,
                isGroupSummary = false,
                notificationId = 0x2187,
                isOngoing = true
            ),
            "silicon-health" to GlucoseNotificationClassifier.classify(
                packageName = SILICON_HEALTH,
                raw = "6.2 | mmol/L | 09:03",
                hasCustomViewText = true,
                isGroupSummary = false,
                notificationId = 8888,
                isForegroundService = true,
                notificationChannelId = SILICON_HEALTH_CHANNEL
            ),
            "omron-dynamic" to GlucoseNotificationClassifier.classify(
                packageName = OMRON_DYNAMIC,
                raw = "当前血糖:7.4mmol/L | 10:26 | 欧姆龙动态，控糖陪伴",
                hasCustomViewText = true,
                isGroupSummary = false,
                notificationId = 8888,
                isForegroundService = true,
                customViewRaw = "当前血糖:7.4mmol/L | 10:26 | 欧姆龙动态，控糖陪伴",
                notificationChannelId = SILICON_HEALTH_CHANNEL
            ),
            "microtech" to GlucoseNotificationClassifier.classify(
                packageName = MICROTECH,
                raw = "6.2 | mmol/L | 09:03",
                hasCustomViewText = true,
                isGroupSummary = false,
                isOngoing = true
            ),
            "microtech-dongtai" to GlucoseNotificationClassifier.classify(
                packageName = MICROTECH_DONGTAI,
                raw = "6.2 | mmol/L | 09:03",
                hasCustomViewText = true,
                isGroupSummary = false,
                isOngoing = true
            ),
            "sannuo" to GlucoseNotificationClassifier.classify(
                packageName = SANNUO,
                raw = "6.2 | mmol/L | 09:03",
                hasCustomViewText = true,
                isGroupSummary = false,
                isOngoing = true
            ),
            "beiwen" to GlucoseNotificationClassifier.classify(
                packageName = BEIWEN,
                raw = "6.2 | mmol/L | 09:03",
                hasCustomViewText = true,
                isGroupSummary = false,
                isOngoing = true
            )
        )

        results.forEach { (source, result) ->
            assertTrue("$source must accept value + time without trend", result.isLiveReading)
        }
    }

    @Test
    fun yuwellSameTextFromNonForegroundNotificationIsRejected() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = YUWELL,
            raw = "鱼跃安耐糖 | 19:55 8.3mmol/L 快速下降",
            hasCustomViewText = false,
            isGroupSummary = false,
            notificationId = 7,
            isOngoing = false
        )

        assertEquals(GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE, result.kind)
    }

    @Test
    fun outaiScreenshotShapeIsAcceptedFromCustomView() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = OUTAI,
            raw = "欧态健康 | 更新时间：19:53 | 8.3 | → | mmol/L",
            hasCustomViewText = true,
            isGroupSummary = false,
            notificationId = 0x2187,
            isOngoing = true
        )

        assertTrue(result.isLiveReading)
        assertEquals("19:53", result.measurementTimeText)
    }

    @Test
    fun outaiChineseAfternoonTimeIsAcceptedAndCanonicalized() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = OUTAI,
            raw = "欧态健康 | 更新时间：下午12:19 | 5.2 | mmol/L",
            hasCustomViewText = true,
            isGroupSummary = false,
            notificationId = 0x2187,
            isOngoing = true
        )

        assertTrue(result.isLiveReading)
        assertEquals("12:19", result.measurementTimeText)
        assertEquals(
            "欧态健康 | 更新时间：12:19 | 5.2 | mmol/L",
            result.canonicalContent
        )
    }

    @Test
    fun outaiChineseMidnightTimeIsAcceptedAndCanonicalized() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = OUTAI,
            raw = "欧态健康 | 更新时间：上午12:19 | 5.2 | mmol/L",
            hasCustomViewText = true,
            isGroupSummary = false,
            notificationId = 0x2187,
            isOngoing = true
        )

        assertTrue(result.isLiveReading)
        assertEquals("00:19", result.measurementTimeText)
    }

    @Test
    fun outaiInvalidChineseDayPeriodHourIsRejected() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = OUTAI,
            raw = "欧态健康 | 更新时间：下午19:19 | 5.2 | mmol/L",
            hasCustomViewText = true,
            isGroupSummary = false,
            notificationId = 0x2187,
            isOngoing = true
        )

        assertEquals(GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE, result.kind)
        assertEquals("source_profile_mismatch", result.reason)
    }

    @Test
    fun chineseDayPeriodNormalizationIsLimitedToOutaiProfiles() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_DYNAMIC,
            raw = "硅基动感 | 下午1:19 | 5.2 mmol/L",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true
        )

        assertTrue(result.isLiveReading)
        assertEquals("1:19", result.measurementTimeText)
        assertEquals("硅基动感 | 下午1:19 | 5.2 mmol/L", result.canonicalContent)
    }

    @Test
    fun outaiMmolAlertWithoutUpdateShapeIsRejected() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = OUTAI,
            raw = "欧态健康 | 低血糖提醒 | 19:53 | 3.1 mmol/L",
            hasCustomViewText = true,
            isGroupSummary = false,
            notificationId = 0x2187,
            isOngoing = true
        )

        assertEquals(GlucoseNotificationClassifier.Kind.HISTORICAL_ALERT, result.kind)
    }

    @Test
    fun wondfoForegroundServiceNotificationIsKeptOnlyAsSourceStatus() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = WONDFO,
            raw = "设备持续监测中",
            hasCustomViewText = false,
            isGroupSummary = false,
            notificationId = 0x22,
            isOngoing = true,
            isForegroundService = true,
            notificationChannelId = "0x11"
        )

        assertEquals(GlucoseNotificationClassifier.Kind.SOURCE_STATUS, result.kind)
        assertEquals("source_status:设备持续监测中", result.reason)
    }

    @Test
    fun wondfoAlertValueIsNeverPromotedToLiveReading() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = WONDFO,
            raw = "高血糖提醒 | 19:53 | 12.3 mmol/L",
            hasCustomViewText = false,
            isGroupSummary = false,
            notificationId = 0x1002
        )

        assertEquals(GlucoseNotificationClassifier.Kind.HISTORICAL_ALERT, result.kind)
    }

    @Test
    fun sannuoNewCgmRemoteViewIsAcceptedAsUnverifiedSource() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SANNUO,
            raw = "8.3 | mmol/L | 爱看健康 | 19:53",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true
        )

        assertTrue(result.isLiveReading)
        assertEquals("19:53", result.measurementTimeText)
    }

    @Test
    fun sannuoSimilarNonOngoingNotificationIsRejected() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SANNUO,
            raw = "8.3 | mmol/L | 爱看健康 | 19:53",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = false
        )

        assertEquals(GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE, result.kind)
        assertEquals("source_profile_mismatch", result.reason)
    }

    @Test
    fun sannuoOldRemoteViewWithoutMeasurementTimeIsRejected() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SANNUO,
            raw = "CGM | 当前血糖 | 8.3 | → | mmol/L",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true
        )

        assertEquals(GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE, result.kind)
        assertEquals("missing_measurement_time", result.reason)
    }

    @Test
    fun siliconHealthGs1ProForegroundCardWithoutTrendIsAccepted() {
        val raw = "14.8 | mmol/L | 12:33"
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_HEALTH,
            raw = raw,
            hasCustomViewText = true,
            isGroupSummary = false,
            notificationId = 8888,
            isOngoing = false,
            isForegroundService = true,
            customViewRaw = raw,
            notificationChannelId = SILICON_HEALTH_CHANNEL
        )

        assertTrue(result.isLiveReading)
        assertEquals("12:33", result.measurementTimeText)
    }

    @Test
    fun siliconHealthSimilarNotificationOutsideItsForegroundChannelIsRejected() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_HEALTH,
            raw = "14.8 | mmol/L | 12:33",
            hasCustomViewText = true,
            isGroupSummary = false,
            notificationId = 8888,
            isOngoing = false,
            isForegroundService = true,
            notificationChannelId = "other_channel"
        )

        assertEquals(GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE, result.kind)
        assertEquals("source_profile_mismatch", result.reason)
    }

    @Test
    fun omronInitializationCardIsSourceStatusAndNeverLiveGlucose() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = OMRON_DYNAMIC,
            raw = "传感器初始化中，剩余51分钟",
            hasCustomViewText = true,
            isGroupSummary = false,
            notificationId = 8888,
            isOngoing = false,
            isForegroundService = true,
            customViewRaw = "传感器初始化中，剩余51分钟",
            notificationChannelId = SILICON_HEALTH_CHANNEL
        )

        assertEquals(GlucoseNotificationClassifier.Kind.SOURCE_STATUS, result.kind)
        assertTrue(!result.isLiveReading)
    }

    @Test
    fun omronGlucoseShapeRequiresObservedForegroundIdentity() {
        val liveCard = "当前血糖:7.4mmol/L | 10:26 | 欧姆龙动态，控糖陪伴"
        val accepted = GlucoseNotificationClassifier.classify(
            packageName = OMRON_DYNAMIC,
            raw = liveCard,
            hasCustomViewText = true,
            isGroupSummary = false,
            notificationId = 8888,
            isOngoing = false,
            isForegroundService = true,
            customViewRaw = liveCard,
            notificationChannelId = SILICON_HEALTH_CHANNEL
        )
        val rejected = GlucoseNotificationClassifier.classify(
            packageName = OMRON_DYNAMIC,
            raw = liveCard,
            hasCustomViewText = true,
            isGroupSummary = false,
            notificationId = 7,
            isOngoing = true,
            isForegroundService = false,
            customViewRaw = liveCard,
            notificationChannelId = "JPush_3_7"
        )

        assertTrue(accepted.isLiveReading)
        assertEquals(GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE, rejected.kind)
        assertEquals("source_profile_mismatch", rejected.reason)
    }

    @Test
    fun omronDisplayedGlucoseCardWinsOverConflictingOuterConnectionStatus() {
        val displayedCard = "当前血糖:7.4mmol/L | 10:26 | 欧姆龙动态，控糖陪伴"
        val result = GlucoseNotificationClassifier.classify(
            packageName = OMRON_DYNAMIC,
            raw = "蓝牙连接断开，请及时处理 | $displayedCard",
            hasCustomViewText = true,
            isGroupSummary = false,
            notificationId = 8888,
            isOngoing = false,
            isForegroundService = true,
            customViewRaw = displayedCard,
            notificationChannelId = SILICON_HEALTH_CHANNEL
        )

        assertTrue(result.isLiveReading)
        assertEquals("10:26", result.measurementTimeText)
        assertEquals(displayedCard, result.canonicalContent)
    }

    @Test
    fun omronDisplayedStatusCardRemainsSourceStatus() {
        val statusCard = "蓝牙连接断开，请及时处理 | 10:26 | 欧姆龙动态，控糖陪伴"
        val result = GlucoseNotificationClassifier.classify(
            packageName = OMRON_DYNAMIC,
            raw = statusCard,
            hasCustomViewText = true,
            isGroupSummary = false,
            notificationId = 8888,
            isOngoing = false,
            isForegroundService = true,
            customViewRaw = statusCard,
            notificationChannelId = SILICON_HEALTH_CHANNEL
        )

        assertEquals(GlucoseNotificationClassifier.Kind.SOURCE_STATUS, result.kind)
        assertEquals("10:26", result.measurementTimeText)
    }

    @Test
    fun microtechForegroundRemoteViewIsAcceptedAsUnverifiedSource() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = MICROTECH,
            raw = "微泰动态 | 6.2 | mmol/L | 09:03",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true
        )

        assertTrue(result.isLiveReading)
        assertEquals("09:03", result.measurementTimeText)
    }

    @Test
    fun microtechSimilarNonOngoingNotificationIsRejected() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = MICROTECH,
            raw = "微泰动态 | 6.2 | mmol/L | 09:03",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = false
        )

        assertEquals(GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE, result.kind)
        assertEquals("source_profile_mismatch", result.reason)
    }

    @Test
    fun microtechRemoteViewWithoutMeasurementTimeIsRejected() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = MICROTECH,
            raw = "微泰动态 | 6.2 | mmol/L",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true
        )

        assertEquals(GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE, result.kind)
        assertEquals("missing_measurement_time", result.reason)
    }

    @Test
    fun microtechGlucoseAlertIsNotAcceptedAsLiveReading() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = MICROTECH,
            raw = "微泰动态 | 低血糖提醒 | 3.1 | mmol/L | 09:03",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true
        )

        assertEquals(GlucoseNotificationClassifier.Kind.HISTORICAL_ALERT, result.kind)
    }

    @Test
    fun microtechDongtaiForegroundRemoteViewIsAcceptedAsUnverifiedSource() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = MICROTECH_DONGTAI,
            raw = "微泰动泰 | 版本 1.5.2 | 6.2 | mmol/L | 09:03",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true,
            customViewRaw = "6.2 | mmol/L | 09:03"
        )

        assertTrue(result.isLiveReading)
        assertEquals("09:03", result.measurementTimeText)
    }

    @Test
    fun microtechDongtaiRealRelativeTimeWithNonBreakingSpaceIsAccepted() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = MICROTECH_DONGTAI,
            raw = "微泰动泰 | 6.5 | mmol/L | 3\u00A0分钟前",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true,
            isForegroundService = true,
            customViewRaw = "微泰动泰 | 6.5 | mmol/L | 3\u00A0分钟前",
            notificationChannelId = "com.microtechmd.cgms.foreground"
        )

        assertTrue(result.isLiveReading)
        assertEquals("3 分钟前", result.measurementTimeText)
    }

    @Test
    fun microtechDynamicRealRelativeTimeWithDuplicateRemoteViewsIsAccepted() {
        val raw = "5.5 | mmol/L | 刚刚 | 5.5 | mmol/L | 刚刚"
        val result = GlucoseNotificationClassifier.classify(
            packageName = MICROTECH,
            raw = raw,
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true,
            isForegroundService = true,
            customViewRaw = raw,
            notificationChannelId = "com.microtech.aidexx.foreground.mute"
        )

        assertTrue(result.isLiveReading)
        assertEquals("刚刚", result.measurementTimeText)
    }

    @Test
    fun nonMicrotechSourceStillRejectsRelativeTime() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = SILICON_DYNAMIC,
            raw = "当前血糖 | 6.5 | mmol/L | 3 分钟前",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true,
            notificationChannelId = SILICON_DYNAMIC_CHANNEL
        )

        assertEquals(GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE, result.kind)
        assertEquals("missing_measurement_time", result.reason)
    }

    @Test
    fun microtechDongtaiSimilarNonOngoingNotificationIsRejected() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = MICROTECH_DONGTAI,
            raw = "微泰动泰 | 6.2 | mmol/L | 09:03",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = false
        )

        assertEquals(GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE, result.kind)
        assertEquals("source_profile_mismatch", result.reason)
    }

    @Test
    fun microtechDongtaiGlucoseAlertIsNotAcceptedAsLiveReading() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = MICROTECH_DONGTAI,
            raw = "微泰动泰 | 高血糖提醒 | 11.2 | mmol/L | 09:03",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true
        )

        assertEquals(GlucoseNotificationClassifier.Kind.HISTORICAL_ALERT, result.kind)
    }

    @Test
    fun cofoeReusesDecompiledOutaiForegroundNotificationProfile() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = COFOE_OUTAI,
            raw = "可孚欧态 | 更新时间：19:53 | 8.3 | → | mmol/L",
            hasCustomViewText = true,
            isGroupSummary = false,
            notificationId = 0x2187,
            isOngoing = true
        )

        assertTrue(result.isLiveReading)
        assertEquals("19:53", result.measurementTimeText)
    }

    @Test
    fun cofoeOutaiChineseAfternoonTimeUsesTheSameCanonicalProfile() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = COFOE_OUTAI,
            raw = "可孚欧态 | 更新时间：下午1:19 | 5.2 | mmol/L",
            hasCustomViewText = true,
            isGroupSummary = false,
            notificationId = 0x2187,
            isOngoing = true
        )

        assertTrue(result.isLiveReading)
        assertEquals("13:19", result.measurementTimeText)
    }

    @Test
    fun cofoeSimilarNotificationWithWrongIdIsRejected() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = COFOE_OUTAI,
            raw = "可孚欧态 | 更新时间：19:53 | 8.3 | → | mmol/L",
            hasCustomViewText = true,
            isGroupSummary = false,
            notificationId = 9,
            isOngoing = true
        )

        assertEquals(GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE, result.kind)
        assertEquals("source_profile_mismatch", result.reason)
    }

    @Test
    fun beiwenReusesMicrotechForegroundRemoteViewProfile() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = BEIWEN,
            raw = "倍稳动态 | 6.2 | mmol/L | 09:03",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true
        )

        assertTrue(result.isLiveReading)
        assertEquals("09:03", result.measurementTimeText)
    }

    @Test
    fun beiwenAlertIsNotAcceptedAsLiveReading() {
        val result = GlucoseNotificationClassifier.classify(
            packageName = BEIWEN,
            raw = "倍稳动态 | 低血糖提醒 | 3.1 | mmol/L | 09:03",
            hasCustomViewText = true,
            isGroupSummary = false,
            isOngoing = true
        )

        assertEquals(GlucoseNotificationClassifier.Kind.HISTORICAL_ALERT, result.kind)
    }

    private fun classify(raw: String, custom: Boolean = false) =
        GlucoseNotificationClassifier.classify(
            packageName = SILICON_Q,
            raw = raw,
            hasCustomViewText = custom,
            isGroupSummary = false,
            isOngoing = custom,
            notificationChannelId = SILICON_Q_CHANNEL
        )

    private companion object {
        const val SILICON_Q = "com.sisensing.eco"
        const val SILICON_DYNAMIC = "com.sisensing.sisensingcgm"
        const val YUWELL = "com.yuwell.cgm"
        const val OUTAI = "com.ottai.tag"
        const val SILICON_HEALTH = "com.sibionics.gstoc"
        const val OMRON_DYNAMIC = "com.sisensing.omlgs1"
        const val MICROTECH = "com.microtech.aidexx"
        const val MICROTECH_DONGTAI = "com.microtechmd.cgms"
        const val SANNUO = "com.sino.care"
        const val COFOE_OUTAI = "com.ottai.tag.cofoe"
        const val WONDFO = "com.wondfohealth.cgm"
        const val BEIWEN = "com.microtech.aidexx.bw"
        const val SILICON_Q_CHANNEL = "bs_foreground_channel"
        const val SILICON_DYNAMIC_CHANNEL = "cgm_bs_foreground_channel"
        const val SILICON_HEALTH_CHANNEL = "cgm_bs_foreground_channel"
    }
}
