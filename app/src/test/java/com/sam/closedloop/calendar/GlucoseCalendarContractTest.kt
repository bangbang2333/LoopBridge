package com.sam.closedloop.calendar

import com.sam.closedloop.notification.GlucoseNotification
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseCalendarContractTest {

    @Test
    fun `fresh installation defaults calendar writing on`() {
        assertTrue(
            GlucoseCalendarEnablementPolicy.defaultEnabled(
                firstInstallTimeMillis = 10_000L,
                lastUpdateTimeMillis = 10_000L
            )
        )
    }

    @Test
    fun `in place update without a stored choice defaults calendar writing off`() {
        assertFalse(
            GlucoseCalendarEnablementPolicy.defaultEnabled(
                firstInstallTimeMillis = 10_000L,
                lastUpdateTimeMillis = 20_000L
            )
        )
    }

    @Test
    fun `fresh ready installation requests missing calendar permission once`() {
        assertTrue(
            GlucoseCalendarPermissionPromptPolicy.shouldRequest(
                activityResumed = true,
                privacyAccepted = true,
                onboardingRequired = false,
                mainContentVisible = true,
                freshInstall = true,
                calendarEnabled = true,
                permissionsGranted = false,
                alreadyRequested = false
            )
        )
        assertFalse(
            GlucoseCalendarPermissionPromptPolicy.shouldRequest(
                activityResumed = true,
                privacyAccepted = true,
                onboardingRequired = false,
                mainContentVisible = true,
                freshInstall = true,
                calendarEnabled = true,
                permissionsGranted = false,
                alreadyRequested = true
            )
        )
    }

    @Test
    fun `updates and incomplete onboarding never auto request calendar permission`() {
        assertFalse(
            GlucoseCalendarPermissionPromptPolicy.shouldRequest(
                activityResumed = true,
                privacyAccepted = true,
                onboardingRequired = false,
                mainContentVisible = true,
                freshInstall = false,
                calendarEnabled = true,
                permissionsGranted = false,
                alreadyRequested = false
            )
        )
        assertFalse(
            GlucoseCalendarPermissionPromptPolicy.shouldRequest(
                activityResumed = true,
                privacyAccepted = true,
                onboardingRequired = true,
                mainContentVisible = false,
                freshInstall = true,
                calendarEnabled = true,
                permissionsGranted = false,
                alreadyRequested = false
            )
        )
    }

    @Test
    fun `event is a five minute display window after the measurement offset`() {
        val measuredAt = localMillis(2026, Calendar.AUGUST, 9, 9, 30)

        val payload = GlucoseCalendarContract.payload(notification(measuredAt))

        assertNotNull(payload)
        assertEquals(measuredAt, payload!!.measuredAtMillis)
        assertEquals("5.6→ 测于09:30", payload.title)
        assertEquals(measuredAt + 5 * 60_000L, payload.startsAtMillis)
        assertEquals(measuredAt + 10 * 60_000L, payload.endsAtMillis)
    }

    @Test
    fun `title keeps the glucose value and supported trend compact`() {
        val payload = GlucoseCalendarContract.payload(
            notification(1_800_000_000_000L, valueText = "6.8 mmol/L", arrow = "↗")
        )

        val expectedTime = localTimeText(payload!!.measuredAtMillis)
        assertEquals("6.8↗ 测于$expectedTime", payload.title)
    }

    @Test
    fun `unsupported trend text is not written into the calendar title`() {
        val payload = GlucoseCalendarContract.payload(
            notification(1_800_000_000_000L, valueText = "5.9 mmol/L", arrow = "上升")
        )

        val expectedTime = localTimeText(payload!!.measuredAtMillis)
        assertEquals("5.9 测于$expectedTime", payload.title)
    }

    @Test
    fun `birthday anniversary countdown and service calendars are special purpose`() {
        assertTrue(
            GlucoseCalendarSelectionPolicy.isSpecialPurpose(
                name = null,
                displayName = "birthday@localhost",
                accountType = "com.heytap"
            )
        )
        assertTrue(
            GlucoseCalendarSelectionPolicy.isSpecialPurpose(
                name = null,
                displayName = "oplus_anniversary_default_calendar",
                accountType = "com.heytap"
            )
        )
        assertTrue(
            GlucoseCalendarSelectionPolicy.isSpecialPurpose(
                name = null,
                displayName = "倒数日",
                accountType = "LOCAL"
            )
        )
        assertTrue(
            GlucoseCalendarSelectionPolicy.isSpecialPurpose(
                name = null,
                displayName = "service@localhost",
                accountType = "com.heytap"
            )
        )
    }

    @Test
    fun `ordinary local and cloud calendars remain eligible`() {
        assertFalse(
            GlucoseCalendarSelectionPolicy.isSpecialPurpose(
                name = null,
                displayName = "local account",
                accountType = "LOCAL"
            )
        )
        assertFalse(
            GlucoseCalendarSelectionPolicy.isSpecialPurpose(
                name = "我的日程",
                displayName = "个人日历",
                accountType = "com.google"
            )
        )
    }

    @Test
    fun `eligible system calendar can be local or account synced`() {
        val policy = GlucoseCalendarSelectionPolicy
        assertTrue(policy.isWritableCandidate(writable = true, visible = true, local = true, syncEvents = false))
        assertTrue(policy.isWritableCandidate(writable = true, visible = true, local = false, syncEvents = true))
        assertFalse(policy.isWritableCandidate(writable = true, visible = true, local = false, syncEvents = false))
        assertFalse(policy.isWritableCandidate(writable = false, visible = true, local = false, syncEvents = true))
        assertFalse(policy.isWritableCandidate(writable = true, visible = false, local = true, syncEvents = true))
    }

    private fun notification(
        measuredAt: Long,
        valueText: String = "5.6 mmol/L",
        arrow: String? = "→"
    ) = GlucoseNotification(
        rawTitle = null,
        rawText = null,
        valueText = valueText,
        arrowText = arrow,
        glucoseTimeText = null,
        sourcePackage = "com.sisensing.eco",
        postTimeMillis = measuredAt,
        readAtMillis = measuredAt
    )

    private fun localMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance().apply {
            set(year, month, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun localTimeText(value: Long): String = Calendar.getInstance().run {
        timeInMillis = value
        String.format(
            java.util.Locale.US,
            "%02d:%02d",
            get(Calendar.HOUR_OF_DAY),
            get(Calendar.MINUTE)
        )
    }
}
