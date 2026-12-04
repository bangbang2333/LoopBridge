package com.sam.closedloop.notification

import org.junit.Assert.*
import org.junit.Test

class SiliconHealthCardContractTest {
    private val profile = SiliconNotificationCardContract.Profile.HEALTH

    private fun card(
        value: String = "5.8 mmol/L",
        time: String = "09:48",
        arrow: String? = "→",
        name: String = "contentView"
    ) = SiliconNotificationCardContract.Slot(
        name, SiliconNotificationCardContract.HEALTH_LAYOUT, true, value, time,
        true, true, true, arrow
    )

    private fun read(vararg slots: SiliconNotificationCardContract.Slot) =
        SiliconNotificationCardContract.read(8888, profile.channel, true, true, slots.toList(), profile)

    private fun input(reading: SiliconNotificationCardContract.Reading) = ProfileNotificationInput(
        packageName = profile.packageName,
        raw = "历史低血糖报警 3.2 mmol/L 08:00",
        hasCustomViewText = true,
        isGroupSummary = false,
        notificationId = 8888,
        isForegroundService = true,
        customViewRaw = "硅基动感健康 | 5.8 | mmol/L | 09:48",
        notificationChannelId = profile.channel,
        sisensingCard = reading
    )

    @Test fun versionContractIsPinnedToTheInspectedHealthPackage() {
        assertEquals(profile, SiliconNotificationCardContract.forVersion(profile.packageName, 16, "01.14.00.00"))
        assertEquals(profile, SiliconNotificationCardContract.forVersion(profile.packageName, 17, "01.15.00.00"))
        assertEquals(profile, SiliconNotificationCardContract.forVersion(profile.packageName, 18, "01.15.01.00"))
        assertNull(SiliconNotificationCardContract.forVersion(profile.packageName, 18, "01.15.00.00"))
        assertNull(SiliconNotificationCardContract.forVersion(profile.packageName, 17, "01.15.01.00"))
        assertNull(SiliconNotificationCardContract.forVersion(profile.packageName, 19, "01.15.01.00"))
        assertNull(SiliconNotificationCardContract.forVersion(profile.packageName, 18, "01.15.02.00"))
        assertNull(SiliconNotificationCardContract.forVersion(profile.packageName, 18, null))
        assertNull(SiliconNotificationCardContract.forVersion(profile.packageName, 17, "01.16.00.00"))
        assertNull(SiliconNotificationCardContract.forVersion(profile.packageName, 17, "01.14.00.00"))
        assertNull(SiliconNotificationCardContract.forVersion(profile.packageName, 16, "01.15.00.00"))
        assertNull(SiliconNotificationCardContract.forVersion(SiliconNotificationCardContract.PACKAGE, 16, "01.14.00.00"))
        assertNull(SiliconNotificationCardContract.forVersion(SiliconNotificationCardContract.PACKAGE, 18, "01.15.01.00"))
    }

    @Test fun readsHealthValueUnitMeasurementTimeAndSameSlotTrend() {
        val reading = read(card())
        assertTrue(reading.classification.isLiveReading)
        assertEquals(profile.packageName, reading.sourcePackage)
        assertEquals("当前血糖:5.8 mmol/L | 09:48", reading.canonicalContent)
        assertEquals("09:48", reading.classification.measurementTimeText)
        assertEquals("→", reading.trend)
        val classified = ProfileGlucoseNotificationClassifier.classify(input(reading))
        assertTrue(classified.isLiveReading)
        assertEquals(reading.canonicalContent, classified.canonicalContent)
        assertEquals(classified, GlucoseNotificationClassifier.classify(
            profile.packageName, input(reading).raw, true, false,
            notificationId = 8888, isForegroundService = true,
            notificationChannelId = profile.channel,
            customViewRaw = input(reading).customViewRaw, sisensingCard = reading
        ))
    }

    @Test fun prefixedMeasurementClockIsAcceptedOnlyAsAWholeVerifiedField() {
        assertEquals("09:48", read(card(time = "更新时间 09:48")).classification.measurementTimeText)
        assertEquals("09:48", read(card(time = "更新时间：09:48")).classification.measurementTimeText)
        listOf("", "9:48", "24:00", "09:48 10:00", "手机时间09:48", "2分钟前", "2026-11-05 09:48")
            .forEach { assertFalse(it, read(card(time = it)).classification.isLiveReading) }
    }

    @Test fun separateHealthStatusLayoutCannotYieldAMeasurementEvenWithNumericText() {
        val cases = mapOf(
            "连接新的传感器以监测血糖" to SiliconNotificationCardContract.SourceStatus.WAITING_SENSOR,
            "传感器初始化中 剩余51分钟" to SiliconNotificationCardContract.SourceStatus.INITIALIZING,
            "传感器初始化中" to SiliconNotificationCardContract.SourceStatus.INITIALIZING,
            "传感器连接中，请稍候" to SiliconNotificationCardContract.SourceStatus.SYNCING,
            "血糖数据即将显示" to SiliconNotificationCardContract.SourceStatus.SYNCING,
            "蓝牙连接断开，点击进入APP查看" to SiliconNotificationCardContract.SourceStatus.DISCONNECTED,
            "传感器暂时异常，请等待恢复" to SiliconNotificationCardContract.SourceStatus.SENSOR_ABNORMAL,
            "传感器已过期，请更换" to SiliconNotificationCardContract.SourceStatus.EXPIRED,
            "HI" to SiliconNotificationCardContract.SourceStatus.EXTREME_HIGH,
            "LO" to SiliconNotificationCardContract.SourceStatus.EXTREME_LOW,
            "5.8 mmol/L" to SiliconNotificationCardContract.SourceStatus.UNKNOWN
        )
        cases.forEach { (text, expected) ->
            val reading = read(card(text).copy(layoutName = SiliconNotificationCardContract.HEALTH_STATUS_LAYOUT,
                timeVisible = false, trendVisible = false))
            assertEquals(text, expected, reading.status)
            assertEquals(text, GlucoseNotificationClassifier.Kind.SOURCE_STATUS, reading.classification.kind)
            assertNull(reading.classification.measurementTimeText)
            assertNull(reading.trend)
            assertFalse(ProfileGlucoseNotificationClassifier.classify(input(reading)).isLiveReading)
        }
    }

    @Test fun incompleteNumericCardsAndCountdownsNeverFallBackToExtras() {
        listOf(
            card(value = "5.8"), card(value = "mmol/L"), card(value = "剩余51分钟"),
            card(value = "5.8 mmol/L 6.2 mmol/L"), card(value = "NaN mmol/L"),
            card().copy(controlsPresent = false), card().copy(valueVisible = false),
            card().copy(timeVisible = false), card().copy(layoutName = SiliconNotificationCardContract.LAYOUT)
        ).forEach { slot ->
            val reading = read(slot)
            assertFalse(reading.classification.isLiveReading)
            assertFalse(ProfileGlucoseNotificationClassifier.classify(input(reading)).isLiveReading)
        }
    }

    @Test fun healthMgDlKeepsTheExistingBridgeConversion() {
        val reading = read(card(value = "101 mg/dL"))
        assertTrue(reading.classification.isLiveReading)
        val parsed = GlucoseNotificationParser.parse(reading.canonicalContent!!, reading.trend, true)!!
        assertEquals(101.0 / 18.0182, parsed.valueText.substringBefore(' ').toDouble(), 1e-10)
        assertFalse(read(card(value = "101.5 mg/dL")).classification.isLiveReading)
    }

    @Test fun hiddenOrMissingTrendCannotReuseAnOldArrow() {
        assertNull(read(card(arrow = "↓").copy(trendVisible = false)).trend)
        assertNull(read(card(arrow = null)).trend)
        assertTrue(read(card(arrow = null)).classification.isLiveReading)
    }

    @Test fun wholeSlotsMustAgreeAndCannotSupplyOneAnothersMissingFields() {
        assertFalse(read(card(time = ""), card(value = "", name = "bigContentView")).classification.isLiveReading)
        listOf(card(value = "6.0 mmol/L"), card(time = "09:53"), card(arrow = "↓"))
            .forEach { conflicting ->
                assertEquals("silicon_slot_conflict", read(card(), conflicting.copy(name = "bigContentView")).classification.reason)
            }
    }

    @Test fun changedTimeWithTheSameValueRemainsADifferentMeasurement() {
        val previous = read(card())
        assertEquals(previous.classification, read(card()).classification)
        assertNotEquals(previous.classification.measurementTimeText,
            read(card(time = "09:53")).classification.measurementTimeText)
    }

    @Test fun notificationIdentityAndSignedRulesRemainAdditionalGates() {
        assertFalse(SiliconNotificationCardContract.read(1, profile.channel, true, true,
            listOf(card()), profile).classification.isLiveReading)
        assertFalse(SiliconNotificationCardContract.read(8888, "alarm", true, true,
            listOf(card()), profile).classification.isLiveReading)
        assertFalse(SiliconNotificationCardContract.read(8888, profile.channel, true, false,
            listOf(card()), profile).classification.isLiveReading)
        val rules = BuiltInGlucoseProfiles.forPackage(profile.packageName)!!
            .copy(liveShapeMode = ProfileLiveShapeMode.NEVER)
        assertFalse(ProfileGlucoseNotificationClassifier.classify(input(read(card())), rules).isLiveReading)
    }
}
