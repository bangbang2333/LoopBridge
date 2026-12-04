package com.sam.closedloop.notification

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BundledAlarmResourceContractTest {
    @Test
    fun releaseShrinkerKeepsBothBundledAlarmSounds() {
        val keepRules = File("src/main/res/raw/keep.xml").readText()

        assertTrue(keepRules.contains("@raw/glucose_alert_low_default"))
        assertTrue(keepRules.contains("@raw/glucose_alert_high_default"))
        assertTrue(File("src/main/res/raw/glucose_alert_low_default.ogg").length() > 0L)
        assertTrue(File("src/main/res/raw/glucose_alert_high_default.mp3").length() > 0L)
    }
}
