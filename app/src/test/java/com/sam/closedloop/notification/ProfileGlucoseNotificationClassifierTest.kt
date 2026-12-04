package com.sam.closedloop.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ProfileGlucoseNotificationClassifierTest {
    @Test
    fun `built-in transition profiles cover all twelve supported packages`() {
        assertEquals(12, BuiltInGlucoseProfiles.all().size)
        assertEquals(
            setOf(
                "com.sisensing.eco",
                "com.sisensing.sisensingcgm",
                "com.sibionics.gstoc",
                "com.sisensing.omlgs1",
                "com.ottai.tag",
                "com.yuwell.cgm",
                "com.microtech.aidexx",
                "com.microtechmd.cgms",
                "com.sino.care",
                "com.ottai.tag.cofoe",
                "com.wondfohealth.cgm",
                "com.microtech.aidexx.bw"
            ),
            BuiltInGlucoseProfiles.all().mapTo(linkedSetOf()) { it.packageName }
        )
    }

    @Test
    fun `shadow classifier matches legacy output across every vendor shape`() {
        val cases = listOf(
            input("com.sisensing.eco", custom = "6.2 mmol/L 12:34"),
            input("com.sisensing.sisensingcgm", custom = "6.2 mmol/L 12:34"),
            input(
                "com.sibionics.gstoc",
                custom = "6.2 mmol/L 12:34",
                id = 8888,
                ongoing = false,
                foreground = true,
                channel = "cgm_bs_foreground_channel"
            ),
            input(
                "com.sisensing.omlgs1",
                custom = "当前血糖:7.4mmol/L | 10:26 | 欧姆龙动态，控糖陪伴",
                id = 8888,
                ongoing = false,
                foreground = true,
                channel = "cgm_bs_foreground_channel"
            ),
            input(
                "com.ottai.tag",
                custom = "更新时间：下午1:20 | 6.2 | → | mmol/L",
                id = 0x2187
            ),
            input(
                "com.yuwell.cgm",
                raw = "当前血糖 6.2 mmol/L 12:34",
                custom = null,
                id = 1
            ),
            input("com.microtech.aidexx", custom = "6.2 | mmol/L | 刚刚"),
            input("com.microtechmd.cgms", custom = "6.2 | mmol/L | 3 分钟前"),
            input("com.sino.care", custom = "6.2 | mmol/L | 12:34"),
            input(
                "com.ottai.tag.cofoe",
                custom = "更新时间：下午1:20 | 6.2 | → | mmol/L",
                id = 0x2187
            ),
            input("com.wondfohealth.cgm", custom = "6.2 mmol/L 12:34"),
            input("com.microtech.aidexx.bw", custom = "6.2 | mmol/L | 12:34")
        )
        cases.forEach(::assertSameResult)
    }

    @Test
    fun `shadow classifier preserves global status alert and ambiguity precedence`() {
        listOf(
            input("com.sisensing.eco", raw = "您的血糖偏低 3.2 mmol/L 12:34"),
            input("com.sisensing.eco", raw = "蓝牙连接断开 12:34"),
            input("com.sisensing.eco", custom = "6.2 mmol/L 7.1 mmol/L 12:34"),
            input("com.sisensing.eco", custom = "6.2 mmol/L 12:34 12:35"),
            input("com.microtech.aidexx", custom = "-- mmol/L"),
            input("not.supported", custom = "6.2 mmol/L 12:34"),
            input("com.sisensing.eco", custom = "6.2 mmol/L 12:34", group = true)
        ).forEach(::assertSameResult)
    }

    @Test
    fun `omron displayed live card wins over conflicting outer connection status`() {
        val candidate = input(
            packageName = "com.sisensing.omlgs1",
            raw = "蓝牙连接断开，请及时处理",
            custom = "当前血糖:7.4mmol/L | 10:26 | 欧姆龙动态，控糖陪伴",
            id = 8888,
            ongoing = false,
            foreground = true,
            channel = "cgm_bs_foreground_channel"
        )

        assertSameResult(candidate)
        assertEquals(
            GlucoseNotificationClassifier.Kind.LIVE_READING,
            ProfileGlucoseNotificationClassifier.classify(candidate).kind
        )
    }

    @Test
    fun `no supported profile can emit a live reading without a recognized measurement time`() {
        val cases = listOf(
            input("com.sisensing.eco", custom = "6.2 mmol/L"),
            input("com.sisensing.sisensingcgm", custom = "6.2 mmol/L"),
            input(
                "com.sibionics.gstoc",
                custom = "6.2 mmol/L",
                id = 8888,
                ongoing = false,
                foreground = true,
                channel = "cgm_bs_foreground_channel"
            ),
            input(
                "com.sisensing.omlgs1",
                custom = "6.2 mmol/L",
                id = 8888,
                ongoing = false,
                foreground = true,
                channel = "cgm_bs_foreground_channel"
            ),
            input("com.ottai.tag", custom = "更新时间：-- | 6.2 | → | mmol/L", id = 0x2187),
            input("com.yuwell.cgm", raw = "当前血糖 6.2 mmol/L", custom = null, id = 1),
            input("com.microtech.aidexx", custom = "6.2 mmol/L"),
            input("com.microtechmd.cgms", custom = "6.2 mmol/L"),
            input("com.sino.care", custom = "6.2 mmol/L"),
            input("com.ottai.tag.cofoe", custom = "更新时间：-- | 6.2 | → | mmol/L", id = 0x2187),
            input("com.wondfohealth.cgm", custom = "6.2 mmol/L"),
            input("com.microtech.aidexx.bw", custom = "6.2 mmol/L")
        )

        cases.forEach { candidate ->
            val legacy = GlucoseNotificationClassifier.classify(
                packageName = candidate.packageName,
                raw = candidate.raw,
                hasCustomViewText = candidate.hasCustomViewText,
                isGroupSummary = candidate.isGroupSummary,
                notificationId = candidate.notificationId,
                isOngoing = candidate.isOngoing,
                isForegroundService = candidate.isForegroundService,
                customViewRaw = candidate.customViewRaw,
                notificationChannelId = candidate.notificationChannelId
            )
            val profile = ProfileGlucoseNotificationClassifier.classify(candidate)

            assertFalse("legacy ${candidate.packageName}", legacy.isLiveReading)
            assertFalse("profile ${candidate.packageName}", profile.isLiveReading)
        }
    }

    @Test
    fun `classifier audit records migration and signed profile independently`() {
        assertEquals(
            "classifier_match_migration_com.ottai.tag",
            ProfileClassifierShadowAudit.throttleKey(true, "MIGRATION", "com.ottai.tag")
        )
        assertEquals(
            "classifier_match_signed_com.ottai.tag",
            ProfileClassifierShadowAudit.throttleKey(true, "SIGNED", "com.ottai.tag")
        )
    }

    private fun assertSameResult(input: ProfileNotificationInput) {
        val legacy = GlucoseNotificationClassifier.classify(
            packageName = input.packageName,
            raw = input.raw,
            hasCustomViewText = input.hasCustomViewText,
            isGroupSummary = input.isGroupSummary,
            notificationId = input.notificationId,
            isOngoing = input.isOngoing,
            isForegroundService = input.isForegroundService,
            customViewRaw = input.customViewRaw,
            notificationChannelId = input.notificationChannelId
        )
        val shadow = ProfileGlucoseNotificationClassifier.classify(input)
        assertEquals("kind ${input.packageName}", legacy.kind, shadow.kind)
        assertEquals("reason ${input.packageName}", legacy.reason, shadow.reason)
        assertEquals(
            "time ${input.packageName}",
            legacy.measurementTimeText,
            shadow.measurementTimeText
        )
        assertEquals(
            "canonical ${input.packageName}",
            legacy.canonicalContent,
            shadow.canonicalContent
        )
    }

    private fun input(
        packageName: String,
        raw: String = "notification",
        custom: String? = "6.2 mmol/L 12:34",
        id: Int? = null,
        ongoing: Boolean = true,
        foreground: Boolean = false,
        channel: String? = null,
        group: Boolean = false
    ) = ProfileNotificationInput(
        packageName = packageName,
        raw = raw,
        hasCustomViewText = custom != null,
        isGroupSummary = group,
        notificationId = id,
        isOngoing = ongoing,
        isForegroundService = foreground,
        customViewRaw = custom,
        notificationChannelId = channel
    )
}
