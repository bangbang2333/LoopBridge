package com.sam.closedloop.notification

import com.sam.closedloop.data.GlucoseMeasurement
import org.junit.Assert.*
import org.junit.Test

class SiliconDynamicCardContractTest {
    private fun card(
        value: String = "当前血糖:5.6mmol/L",
        time: String = "09:30",
        timeVisible: Boolean = true,
        trendVisible: Boolean = true,
        trend: String? = "↗",
        name: String = "contentView"
    ) = SiliconNotificationCardContract.Slot(
        name, SiliconNotificationCardContract.LAYOUT, true, value, time,
        true, timeVisible, trendVisible, trend
    )

    private fun read(vararg slots: SiliconNotificationCardContract.Slot) =
        SiliconNotificationCardContract.read(8888, SiliconNotificationCardContract.CHANNEL, true, true, slots.toList())

    private fun input(reading: SiliconNotificationCardContract.Reading) = ProfileNotificationInput(
        packageName = SiliconNotificationCardContract.PACKAGE,
        raw = "历史报警 3.2 mmol/L 08:00 | 蓝牙连接断开",
        hasCustomViewText = true,
        isGroupSummary = false,
        notificationId = 8888,
        isForegroundService = true,
        customViewRaw = "陪伴文案 86 | 旧时间 08:00 | 当前血糖:5.6mmol/L 09:30",
        notificationChannelId = SiliconNotificationCardContract.CHANNEL,
        sisensingCard = reading
    )

    @Test fun verifiedVersionDoesNotImposeNewIdentityOnOlderVersions() {
        assertTrue(SiliconNotificationCardContract.supports(86, "02.25.00.00"))
        assertFalse(SiliconNotificationCardContract.supports(85, "02.25.00.00"))
        assertFalse(SiliconNotificationCardContract.supports(86, "02.24.00.00"))
    }

    @Test fun readsExactValueAndTimeDespiteConflictingOuterExtras() {
        val reading = read(card())
        val profile = BuiltInGlucoseProfiles.forPackage(SiliconNotificationCardContract.PACKAGE)!!
        val result = ProfileGlucoseNotificationClassifier.classify(input(reading), profile)
        assertTrue(result.isLiveReading)
        assertEquals("09:30", result.measurementTimeText)
        assertEquals("当前血糖:5.6 mmol/L | 09:30", result.canonicalContent)
        assertEquals("↗", reading.trend)
        val legacy = GlucoseNotificationClassifier.classify(
            SiliconNotificationCardContract.PACKAGE, input(reading).raw, true, false,
            customViewRaw = input(reading).customViewRaw, sisensingCard = reading
        )
        assertEquals(result, legacy)
    }

    @Test fun mgDlIsNormalizedOnceAndRetainsTheDisplayedIntegerAtOutput() {
        val reading = read(card(value = "当前血糖:101 mg/dL"))
        val profile = BuiltInGlucoseProfiles.forPackage(SiliconNotificationCardContract.PACKAGE)!!
        val classification = ProfileGlucoseNotificationClassifier.classify(input(reading), profile)
        val parsed = DeclarativeGlucoseEngine.parse(classification.canonicalContent!!, reading.trend, profile)!!
        val notification = GlucoseNotification(null, reading.displayedValue, parsed.valueText,
            parsed.arrowText, classification.measurementTimeText, SiliconNotificationCardContract.PACKAGE,
            1L, 1L)
        assertEquals(101.0 / 18.016, GlucoseMeasurement.rawValueMmolL(notification)!!, 1e-10)
        assertEquals(101, GlucoseMeasurement.rawValueMgDl(notification))
        assertEquals("当前血糖:101 mg/dL", notification.rawText)
        assertEquals(parsed, GlucoseNotificationParser.parse(classification.canonicalContent!!, reading.trend, true))
    }

    @Test fun allFiveKnownDirectionsAndUnknownTrendRetainAValidMeasurement() {
        listOf("↓", "↘", "→", "↗", "↑", null).forEach { arrow ->
            val reading = read(card(trend = arrow))
            assertTrue(reading.classification.isLiveReading)
            assertEquals(arrow, reading.trend)
        }
    }

    @Test fun hiddenTrendIsNeverBorrowedFromAnOldDrawable() {
        val reading = read(card(trendVisible = false, trend = "↓"))
        assertTrue(reading.classification.isLiveReading)
        assertNull(reading.trend)
    }

    @Test fun normalToStatusKeepsHiddenOldTimeOutOfTheMeasurementChain() {
        val reading = read(card("传感器数据同步中，请稍候", "09:30", false, false, "↑"))
        assertEquals(GlucoseNotificationClassifier.Kind.SOURCE_STATUS, reading.classification.kind)
        assertEquals(SiliconNotificationCardContract.SourceStatus.SYNCING, reading.status)
        assertNull(reading.classification.measurementTimeText)
        assertNull(reading.trend)
        assertFalse(ProfileGlucoseNotificationClassifier.classify(input(reading)).isLiveReading)
    }

    @Test fun initializationMinutesAndExtremeStatesNeverBecomeNumericReadings() {
        val texts = mapOf(
            "连接传感器以查看血糖数据" to SiliconNotificationCardContract.SourceStatus.WAITING_SENSOR,
            "传感器初始化中，剩余 51 分钟" to SiliconNotificationCardContract.SourceStatus.INITIALIZING,
            "蓝牙连接断开，请及时处理" to SiliconNotificationCardContract.SourceStatus.DISCONNECTED,
            "传感器异常，请稍后再看" to SiliconNotificationCardContract.SourceStatus.SENSOR_ABNORMAL,
            "传感器已过期" to SiliconNotificationCardContract.SourceStatus.EXPIRED,
            "传感器已失效" to SiliconNotificationCardContract.SourceStatus.INVALID,
            "血糖极高" to SiliconNotificationCardContract.SourceStatus.EXTREME_HIGH,
            "血糖极低" to SiliconNotificationCardContract.SourceStatus.EXTREME_LOW,
            "未知状态 86" to SiliconNotificationCardContract.SourceStatus.UNKNOWN
        )
        texts.forEach { (text, status) ->
            val reading = read(card(text, "09:30", false, false))
            assertEquals(status, reading.status)
            assertEquals(GlucoseNotificationClassifier.Kind.SOURCE_STATUS, reading.classification.kind)
            assertNull(reading.classification.measurementTimeText)
        }
    }

    @Test fun incompleteOrMalformedFieldsNeverFallBackToExtras() {
        listOf(
            card(timeVisible = false), card(time = "9:30"), card(time = "24:00"),
            card(value = "当前血糖:101.5 mg/dL"), card(value = "5.6"),
            card(value = "当前血糖:-5.6 mmol/L"), card(value = "NaN mmol/L"),
            card(value = "5.6 mmol/L 6.7 mmol/L"),
            card().copy(valueVisible = false),
            card().copy(controlsPresent = false), card().copy(layoutName = "other")
        ).forEach { slot ->
            val reading = read(slot)
            assertFalse(reading.classification.isLiveReading)
            assertFalse(ProfileGlucoseNotificationClassifier.classify(input(reading)).isLiveReading)
        }
    }

    @Test fun slotsCannotSupplyOneAnothersMissingFields() {
        val reading = read(card(time = ""), card(value = "", name = "bigContentView"))
        assertFalse(reading.classification.isLiveReading)
    }

    @Test fun completeBigSlotSuppliesItsOwnTrendWhenSmallSlotIsIncomplete() {
        val reading = read(card(time = "", trend = "↓"), card(name = "bigContentView", trend = "↗"))
        assertTrue(reading.classification.isLiveReading)
        assertEquals("bigContentView", reading.slot)
        assertEquals("↗", reading.trend)
    }

    @Test fun conflictingValuesTimesTrendsOrStatusAndValueAreRejected() {
        listOf(
            card(value = "6.7 mmol/L"), card(time = "09:35"), card(trend = "↓"),
            card("血糖极低", timeVisible = false, trendVisible = false)
        ).forEach { big ->
            val reading = read(card(), big.copy(name = "bigContentView"))
            assertEquals("silicon_slot_conflict", reading.classification.reason)
            assertFalse(reading.classification.isLiveReading)
        }
    }

    @Test fun wrongNotificationIdentityAndGroupSummaryCannotPublish() {
        assertFalse(SiliconNotificationCardContract.read(1, SiliconNotificationCardContract.CHANNEL,
            true, true, listOf(card())).classification.isLiveReading)
        assertFalse(SiliconNotificationCardContract.read(8888, "alarm", true, true,
            listOf(card())).classification.isLiveReading)
        assertFalse(SiliconNotificationCardContract.read(8888, SiliconNotificationCardContract.CHANNEL,
            true, false, listOf(card())).classification.isLiveReading)
        assertTrue(SiliconNotificationCardContract.read(8888, null, false, true,
            listOf(card())).classification.isLiveReading)
        assertEquals(GlucoseNotificationClassifier.Kind.GROUP_SUMMARY,
            ProfileGlucoseNotificationClassifier.classify(input(read(card())).copy(isGroupSummary = true)).kind)
    }

    @Test fun signedProfileShapeRemainsAnAdditionalGate() {
        val profile = BuiltInGlucoseProfiles.forPackage(SiliconNotificationCardContract.PACKAGE)!!
            .copy(liveShapeMode = ProfileLiveShapeMode.NEVER)
        assertFalse(ProfileGlucoseNotificationClassifier.classify(input(read(card())), profile).isLiveReading)
    }

    @Test fun existingDateResolverStillHandlesMidnightAndDoesNotUseExtractionTime() {
        val calendar = java.util.Calendar.getInstance().apply {
            set(2026, 9, 12, 0, 1, 0); set(java.util.Calendar.MILLISECOND, 0)
        }
        val observed = calendar.timeInMillis
        val reading = read(card(time = "23:59"))
        val n = GlucoseNotification(null, null, "5.6 mmol/L", reading.trend,
            reading.classification.measurementTimeText, SiliconNotificationCardContract.PACKAGE,
            observed, observed + 60_000L)
        assertEquals(observed - 2 * 60_000L, GlucoseMeasurement.measuredAtMillis(n))
    }
}
