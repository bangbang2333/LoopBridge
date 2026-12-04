package com.sam.closedloop.notification

import com.sam.closedloop.data.GlucoseSourceStore
import java.util.Calendar
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class GlucoseRealtimeCacheTest {
    private lateinit var originalTimeZone: TimeZone

    @Before fun setUp() {
        originalTimeZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
    }

    @After fun tearDown() { TimeZone.setDefault(originalTimeZone) }

    @Test fun julyLightEnjoyCacheCannotBeShownAsCurrentGlucoseInOctober() {
        val cached = reading(time(Calendar.JULY, 17, 11, 17), "11:17")
        val now = time(Calendar.OCTOBER, 14, 11, 17)
        assertNull(GlucoseNotificationStore.realtimeReading(cached, now))
        // A recovery scan must not turn the same HH:mm into today's measurement.
        assertNull(GlucoseNotificationStore.realtimeReading(cached.copy(readAtMillis = now), now))
    }

    @Test fun recentCachedMeasurementCanStillBeShownAfterSwitchOrRestart() {
        val now = time(Calendar.OCTOBER, 14, 11, 20)
        val cached = reading(time(Calendar.OCTOBER, 14, 11, 17), "11:17")
        assertEquals(cached, GlucoseNotificationStore.realtimeReading(cached, now))
    }

    @Test fun cacheExpiresWithoutAnotherNotificationBeingPosted() {
        val cached = reading(time(Calendar.OCTOBER, 14, 11, 17), "11:17")
        assertEquals(cached, GlucoseNotificationStore.realtimeReading(
            cached, cached.postTimeMillis + 10 * 60_000L
        ))
        assertNull(GlucoseNotificationStore.realtimeReading(
            cached, cached.postTimeMillis + 10 * 60_000L + 1
        ))
    }

    @Test fun newReadingReplacesExpiredPresentationWithoutDeletingCache() {
        val now = time(Calendar.OCTOBER, 14, 11, 20)
        val old = reading(time(Calendar.JULY, 17, 11, 17), "11:17")
        val fresh = reading(now, "11:20").copy(valueText = "6.5 mmol/L")
        assertNull(GlucoseNotificationStore.realtimeReading(old, now))
        assertEquals("10.9 mmol/L", old.valueText)
        assertEquals(fresh, GlucoseNotificationStore.realtimeReading(fresh, now))
    }

    @Test fun missingInvalidOrFutureCacheCannotSupplyRealtimeDisplay() {
        val now = time(Calendar.OCTOBER, 14, 11, 20)
        val cached = reading(now, null)
        assertNull(GlucoseNotificationStore.realtimeReading(null, now))
        assertNull(GlucoseNotificationStore.realtimeReading(cached.copy(valueText = "--"), now))
        assertNull(GlucoseNotificationStore.realtimeReading(cached.copy(valueText = "99"), now))
        assertNull(GlucoseNotificationStore.realtimeReading(cached.copy(
            correctionApplied = true, correctionOffsetMmolL = 30.0
        ), now))
        assertNull(GlucoseNotificationStore.realtimeReading(cached.copy(
            postTimeMillis = now + 5 * 60_000L + 1
        ), now))
    }

    @Test fun staleCacheIsRejectedForEverySupportedSource() {
        val now = time(Calendar.OCTOBER, 14, 11, 20)
        GlucoseSourceStore.supported().forEach { source ->
            val old = reading(time(Calendar.JULY, 17, 11, 17), "11:17")
                .copy(sourcePackage = source.packageName)
            assertNull(source.name, GlucoseNotificationStore.realtimeReading(old, now))
        }
    }

    private fun reading(postedAt: Long, displayTime: String?) = GlucoseNotification(
        rawTitle = null, rawText = null, valueText = "10.9 mmol/L", arrowText = "→",
        glucoseTimeText = displayTime, sourcePackage = GlucoseSourceStore.SILICON_Q_PACKAGE,
        postTimeMillis = postedAt, readAtMillis = postedAt
    )

    private fun time(month: Int, day: Int, hour: Int, minute: Int) = Calendar.getInstance().apply {
        clear()
        set(2026, month, day, hour, minute, 0)
    }.timeInMillis
}
