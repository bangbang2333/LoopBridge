package com.sam.closedloop.calendar

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseCalendarIntegrationContractTest {

    @Test
    fun `calendar permissions and settings row remain wired`() {
        val manifest = sourceFile("app/src/main/AndroidManifest.xml", "src/main/AndroidManifest.xml")
            .readText()
        val layout = sourceFile(
            "app/src/main/res/layout/activity_main.xml",
            "src/main/res/layout/activity_main.xml"
        ).readText()

        assertTrue(manifest.contains("android.permission.READ_CALENDAR"))
        assertTrue(manifest.contains("android.permission.WRITE_CALENDAR"))
        assertTrue(layout.contains("android:id=\"@+id/calendarWritingSwitch\""))
        assertTrue(layout.contains("android:text=\"写入日历\""))
        assertTrue(layout.contains("android:id=\"@+id/calendarWritingGuideButton\""))
    }

    @Test
    fun `calendar output stays optional and follows canonical glucose completion`() {
        val source = sourceFile(
            "app/src/main/java/com/sam/closedloop/notification/NotificationPipelineService.kt",
            "src/main/java/com/sam/closedloop/notification/NotificationPipelineService.kt"
        ).readText()
        val aaps = source.indexOf("AapsBroadcastSender.sendIfEnabled(this, latest)")
        val history = source.indexOf("GlucoseHistoryStore.saveCanonical(this, latest)")
        val calendar = source.indexOf("GlucoseCalendarWriter.requestWrite(this, latest)")

        assertTrue(aaps >= 0)
        assertTrue(history > aaps)
        assertTrue(calendar > history)
    }

    @Test
    fun `writer updates one owned display event and removes reminders`() {
        val source = sourceFile(
            "app/src/main/java/com/sam/closedloop/calendar/GlucoseCalendarWriter.kt",
            "src/main/java/com/sam/closedloop/calendar/GlucoseCalendarWriter.kt"
        ).readText()

        assertTrue(source.contains("resolver.update("))
        assertTrue(source.contains("Events.UID_2445"))
        assertTrue(source.contains("owned.filter { it != selected }"))
        assertTrue(source.contains("payload.startsAtMillis"))
        assertTrue(source.contains("payload.endsAtMillis"))
        assertTrue(source.contains("removeOwnedReminders(resolver, eventId)"))
        assertTrue(source.contains("resolver.delete("))
        assertTrue(source.contains("CalendarContract.Reminders.CONTENT_URI"))
        assertFalse(source.contains("resolver.insert(CalendarContract.Reminders.CONTENT_URI"))
    }

    private fun sourceFile(vararg candidates: String): File =
        candidates.asSequence().map(::File).firstOrNull(File::isFile)
            ?: error("Cannot locate ${candidates.joinToString()}")
}
