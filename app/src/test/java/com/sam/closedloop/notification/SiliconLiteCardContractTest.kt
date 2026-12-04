package com.sam.closedloop.notification

import com.sam.closedloop.data.GlucoseMeasurement
import org.junit.Assert.*
import org.junit.Test

class SiliconLiteCardContractTest {
    private val profile = SiliconNotificationCardContract.Profile.LITE
    private fun card(
        value: String = "当前血糖:5.6mmol/L",
        time: String = "09:30",
        visible: Boolean = true,
        arrow: String? = "↗",
        name: String = "contentView"
    ) = SiliconNotificationCardContract.Slot(
        name, SiliconNotificationCardContract.LAYOUT, true, value, time,
        true, visible, visible, arrow
    )

    private fun read(vararg slots: SiliconNotificationCardContract.Slot) =
        SiliconNotificationCardContract.read(8888, profile.channel, true, true, slots.toList(), profile)

    private fun input(reading: SiliconNotificationCardContract.Reading) = ProfileNotificationInput(
        packageName = profile.packageName,
        raw = "历史报警 3.2 mmol/L 08:00 | 探头数据同步中，请稍候",
        hasCustomViewText = true,
        isGroupSummary = false,
        notificationId = 8888,
        isForegroundService = true,
        customViewRaw = "5.6 mmol/L | 08:00 | 09:30 | 硅基轻享",
        notificationChannelId = profile.channel,
        sisensingCard = reading
    )

    @Test fun installedLiteVersionHasItsOwnChannelAndDoesNotMatchOtherPackages() {
        assertEquals(profile, SiliconNotificationCardContract.forVersion("com.sisensing.eco", 39, "02.26.01.00"))
        assertNull(SiliconNotificationCardContract.forVersion("com.sisensing.eco", 38, "02.26.01.00"))
        assertNull(SiliconNotificationCardContract.forVersion("com.sisensing.eco", 39, "02.25.00.00"))
        assertNull(SiliconNotificationCardContract.forVersion("com.sisensing.sisensingcgm", 39, "02.26.01.00"))
        assertFalse(SiliconNotificationCardContract.read(8888, "cgm_bs_foreground_channel", true,
            true, listOf(card()), profile).classification.isLiveReading)
        assertTrue(read(card()).classification.isLiveReading)
    }

    @Test fun liteFloatIntegerMgDlIsDecodedOnceThroughBothEngines() {
        val reading = read(card("当前血糖:101.0mg/dL"))
        val classifier = ProfileGlucoseNotificationClassifier.classify(input(reading))
        assertTrue(classifier.isLiveReading)
        assertEquals("09:30", classifier.measurementTimeText)
        val parsed = GlucoseNotificationParser.parse(classifier.canonicalContent!!, reading.trend, true)!!
        val signedProfile = BuiltInGlucoseProfiles.forPackage(profile.packageName)!!
        assertEquals(parsed, DeclarativeGlucoseEngine.parse(classifier.canonicalContent!!, reading.trend, signedProfile))
        val notification = GlucoseNotification(null, reading.displayedValue, parsed.valueText,
            parsed.arrowText, classifier.measurementTimeText, profile.packageName, 1L, 1L)
        assertEquals(101.0 / 18.016, GlucoseMeasurement.rawValueMmolL(notification)!!, 1e-10)
        assertEquals(101, GlucoseMeasurement.rawValueMgDl(notification))
        assertEquals("当前血糖:101.0mg/dL", notification.rawText)
        val legacy = GlucoseNotificationClassifier.classify(profile.packageName, input(reading).raw,
            true, false, customViewRaw = input(reading).customViewRaw, sisensingCard = reading)
        assertEquals(classifier, legacy)
    }

    @Test fun fractionalMgDlIsRejectedRatherThanRoundedOrMisreadAsMmol() {
        listOf("101.5mg/dL", "101.00mg/dL", "101mg", "-101.0mg/dL", "101.0mmol/L 5.6mmol/L")
            .forEach { value ->
                val reading = read(card("当前血糖:$value"))
                assertFalse(reading.classification.isLiveReading)
                assertFalse(ProfileGlucoseNotificationClassifier.classify(input(reading)).isLiveReading)
            }
        // Do not loosen Dynamic's separately verified integer-only display contract.
        assertFalse(SiliconNotificationCardContract.read(8888, SiliconNotificationCardContract.CHANNEL,
            true, true, listOf(card("当前血糖:101.0mg/dL"))).classification.isLiveReading)
    }

    @Test fun probeStatusNamesDoNotUseHiddenOldTimeOrArrow() {
        val cases = mapOf(
            "连接探头以查看血糖数据" to SiliconNotificationCardContract.SourceStatus.WAITING_SENSOR,
            "探头初始化中，剩余51分钟" to SiliconNotificationCardContract.SourceStatus.INITIALIZING,
            "探头数据同步中，请稍候" to SiliconNotificationCardContract.SourceStatus.SYNCING,
            "蓝牙连接断开，请及时处理" to SiliconNotificationCardContract.SourceStatus.DISCONNECTED,
            "探头异常，请稍后再看" to SiliconNotificationCardContract.SourceStatus.SENSOR_ABNORMAL,
            "探头已过期" to SiliconNotificationCardContract.SourceStatus.EXPIRED,
            "探头已失效" to SiliconNotificationCardContract.SourceStatus.INVALID
        )
        cases.forEach { (text, expected) ->
            val reading = read(card(text, "09:25", visible = false, arrow = "↓"))
            assertEquals(expected, reading.status)
            assertEquals(GlucoseNotificationClassifier.Kind.SOURCE_STATUS, reading.classification.kind)
            assertNull(reading.trend)
            assertNull(reading.classification.measurementTimeText)
            assertFalse(ProfileGlucoseNotificationClassifier.classify(input(reading)).isLiveReading)
        }
    }

    @Test fun lowAndHighNumericCardsRemainMeasurementsInsteadOfInventedStatusCards() {
        listOf("2.2", "25.0").forEach { value ->
            val reading = read(card("当前血糖:${value}mmol/L"))
            assertTrue(reading.classification.isLiveReading)
            assertNull(reading.status)
        }
    }

    @Test fun lightAndDarkFiveArrowResourcesHaveTheSameDirections() {
        listOf("arrow_bs_rd", "arrow_bs_sd", "arrow_bs_stable", "arrow_bs_syrg", "arrow_bs_rr")
            .forEach { name ->
                assertEquals(listOf("${name}_white", name),
                    SiliconNotificationCardContract.trendResourceNames(profile.packageName, name))
                assertEquals(listOf(name), SiliconNotificationCardContract.trendResourceNames(
                    SiliconNotificationCardContract.PACKAGE, name))
            }
        assertEquals(listOf("unverified_icon"), SiliconNotificationCardContract.trendResourceNames(
            profile.packageName, "unverified_icon"))
        listOf("↓", "↘", "→", "↗", "↑", null).forEach { arrow ->
            val reading = read(card(arrow = arrow))
            assertTrue(reading.classification.isLiveReading)
            assertEquals(arrow, reading.trend)
        }
    }

    @Test fun differingSlotsAreBlockedAndIncompleteSlotsCannotDonateOldFields() {
        val conflict = read(card(), card(time = "09:35", name = "bigContentView"))
        assertEquals("silicon_slot_conflict", conflict.classification.reason)
        assertFalse(ProfileGlucoseNotificationClassifier.classify(input(conflict)).isLiveReading)
        val selected = read(card(time = "", arrow = "↓"), card(name = "bigContentView", arrow = "↑"))
        assertEquals("bigContentView", selected.slot)
        assertEquals("↑", selected.trend)
        assertTrue(selected.classification.isLiveReading)
    }

    @Test fun hiddenValueAndWrongLayoutCannotFallBackToOuterExtras() {
        listOf(card().copy(valueVisible = false), card().copy(layoutName = "alert"),
            card().copy(controlsPresent = false), card(time = "24:00"))
            .forEach { slot ->
                val reading = read(slot)
                assertFalse(ProfileGlucoseNotificationClassifier.classify(input(reading)).isLiveReading)
            }
    }

    @Test fun anotherPackagesSnapshotAndSignedProfileRejectionAreNotBypassed() {
        val reading = read(card())
        val wrong = reading.copy(sourcePackage = SiliconNotificationCardContract.PACKAGE)
        assertEquals("silicon_card_source_mismatch",
            ProfileGlucoseNotificationClassifier.classify(input(wrong)).reason)
        assertEquals("silicon_card_source_mismatch", GlucoseNotificationClassifier.classify(
            profile.packageName, "5.6 mmol/L 09:30", true, false, sisensingCard = wrong).reason)
        val signed = BuiltInGlucoseProfiles.forPackage(profile.packageName)!!
            .copy(liveShapeMode = ProfileLiveShapeMode.NEVER)
        assertFalse(ProfileGlucoseNotificationClassifier.classify(input(reading), signed).isLiveReading)
        assertEquals(GlucoseNotificationClassifier.Kind.GROUP_SUMMARY,
            ProfileGlucoseNotificationClassifier.classify(input(reading).copy(isGroupSummary = true)).kind)
    }

    @Test fun liteKeepsStableDateResolutionAcrossMidnightAndDelayedReread() {
        val calendar = java.util.Calendar.getInstance().apply {
            set(2026, 9, 12, 0, 1, 0); set(java.util.Calendar.MILLISECOND, 0)
        }
        val posted = calendar.timeInMillis
        val reading = read(card(time = "23:59"))
        val notification = GlucoseNotification(null, null, "5.6 mmol/L", reading.trend,
            reading.classification.measurementTimeText, profile.packageName, posted, posted + 5 * 60_000L)
        assertEquals(posted - 2 * 60_000L, GlucoseMeasurement.measuredAtMillis(notification))
    }
}
