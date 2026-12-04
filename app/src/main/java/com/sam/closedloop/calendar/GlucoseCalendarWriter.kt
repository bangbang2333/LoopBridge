package com.sam.closedloop.calendar

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.sam.closedloop.data.BridgeStateStore
import com.sam.closedloop.data.GlucoseMeasurement
import com.sam.closedloop.notification.GlucoseNotification
import com.sam.closedloop.notification.GlucoseNotificationStore
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors

internal data class GlucoseCalendarPayload(
    val title: String,
    val measuredAtMillis: Long,
    val startsAtMillis: Long,
    val endsAtMillis: Long
)

internal object GlucoseCalendarContract {
    const val START_OFFSET_MILLIS = 5 * 60_000L
    const val DISPLAY_WINDOW_MILLIS = 5 * 60_000L

    fun payload(glucose: GlucoseNotification): GlucoseCalendarPayload? {
        val value = GlucoseMeasurement.valueMmolL(glucose) ?: return null
        val measuredAt = GlucoseMeasurement.measuredAtMillis(glucose)
        // This is a calendar display window, not a claim that the glucose was re-measured
        // throughout the interval. It keeps the latest value visible while the next CGM
        // notification is expected to arrive and update this same owned event.
        val displayWindowStartsAt = measuredAt + START_OFFSET_MILLIS
        return GlucoseCalendarPayload(
            title = String.format(
                Locale.US,
                "%.1f%s 测于%s",
                value,
                normalizedArrow(glucose.arrowText),
                measuredTimeText(measuredAt)
            ),
            measuredAtMillis = measuredAt,
            startsAtMillis = displayWindowStartsAt,
            endsAtMillis = displayWindowStartsAt + DISPLAY_WINDOW_MILLIS
        )
    }

    private fun measuredTimeText(measuredAtMillis: Long): String {
        val measuredAt = Calendar.getInstance().apply { timeInMillis = measuredAtMillis }
        return String.format(
            Locale.US,
            "%02d:%02d",
            measuredAt.get(Calendar.HOUR_OF_DAY),
            measuredAt.get(Calendar.MINUTE)
        )
    }

    private fun normalizedArrow(arrow: String?): String = when (arrow?.trim()) {
        "→", "↗", "↑", "↘", "↓" -> arrow.trim()
        else -> ""
    }
}

internal object GlucoseCalendarSelectionPolicy {
    private val specialPurposeMarkers = listOf(
        "birthday",
        "birthdays",
        "生日",
        "anniversary",
        "纪念日",
        "countdown",
        "倒数",
        "倒计时",
        "holiday",
        "holidays",
        "节假日",
        "假日",
        "节日",
        "contact",
        "contacts",
        "联系人",
        "lunar",
        "农历",
        "almanac",
        "黄历",
        "weather",
        "天气",
        "subscription",
        "订阅",
        "service@localhost"
    )

    fun isWritableCandidate(
        writable: Boolean,
        visible: Boolean,
        local: Boolean,
        syncEvents: Boolean
    ): Boolean = writable && visible && (local || syncEvents)

    fun isSpecialPurpose(
        name: String?,
        displayName: String?,
        accountType: String?
    ): Boolean {
        val metadata = listOfNotNull(name, displayName, accountType)
            .joinToString(separator = " ")
            .lowercase(Locale.ROOT)
        return specialPurposeMarkers.any(metadata::contains)
    }
}

internal object GlucoseCalendarEnablementPolicy {
    private const val FRESH_INSTALL_TIME_TOLERANCE_MILLIS = 1_000L

    fun isFreshInstall(firstInstallTimeMillis: Long, lastUpdateTimeMillis: Long): Boolean =
        firstInstallTimeMillis > 0L &&
            lastUpdateTimeMillis >= firstInstallTimeMillis &&
            lastUpdateTimeMillis - firstInstallTimeMillis <=
            FRESH_INSTALL_TIME_TOLERANCE_MILLIS

    fun defaultEnabled(firstInstallTimeMillis: Long, lastUpdateTimeMillis: Long): Boolean =
        isFreshInstall(firstInstallTimeMillis, lastUpdateTimeMillis)
}

internal object GlucoseCalendarPermissionPromptPolicy {
    fun shouldRequest(
        activityResumed: Boolean,
        privacyAccepted: Boolean,
        onboardingRequired: Boolean,
        mainContentVisible: Boolean,
        freshInstall: Boolean,
        calendarEnabled: Boolean,
        permissionsGranted: Boolean,
        alreadyRequested: Boolean
    ): Boolean = activityResumed &&
        privacyAccepted &&
        !onboardingRequired &&
        mainContentVisible &&
        freshInstall &&
        calendarEnabled &&
        !permissionsGranted &&
        !alreadyRequested
}

object GlucoseCalendarWriter {
    enum class PrepareResult {
        CREATED,
        UPDATED,
        READY_NO_READING,
        NO_WRITABLE_CALENDAR,
        PERMISSION_MISSING,
        FAILED
    }

    private data class CalendarCandidate(
        val id: Long,
        val primary: Boolean,
        val local: Boolean,
        val specialPurpose: Boolean
    )

    private const val STATE_ENABLED = "calendar_glucose.enabled"
    private const val STATE_EVENT_ID = "calendar_glucose.event_id"
    private const val STATE_CALENDAR_ID = "calendar_glucose.calendar_id"
    private const val STATE_LAST_PAYLOAD = "calendar_glucose.last_payload"
    private const val LOCAL_ACCOUNT_TYPE = CalendarContract.ACCOUNT_TYPE_LOCAL
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "glucose-calendar-writer").apply { isDaemon = true }
    }
    private val operationLock = Any()

    fun isEnabled(context: Context): Boolean {
        val appContext = context.applicationContext
        BridgeStateStore.getBoolean(appContext, STATE_ENABLED)?.let { return it }
        val enabled = packageInstallTimes(appContext)?.let { (firstInstallTime, lastUpdateTime) ->
            GlucoseCalendarEnablementPolicy.defaultEnabled(firstInstallTime, lastUpdateTime)
        } ?: false
        BridgeStateStore.putBoolean(appContext, STATE_ENABLED, enabled)
        return enabled
    }

    fun isFreshInstall(context: Context): Boolean =
        packageInstallTimes(context.applicationContext)?.let { (firstInstallTime, lastUpdateTime) ->
            GlucoseCalendarEnablementPolicy.isFreshInstall(firstInstallTime, lastUpdateTime)
        } ?: false

    fun setEnabled(context: Context, enabled: Boolean) {
        BridgeStateStore.putBoolean(context, STATE_ENABLED, enabled)
    }

    private fun packageInstallTimes(context: Context): Pair<Long, Long>? = runCatching {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0).let {
            it.firstInstallTime to it.lastUpdateTime
        }
    }.getOrNull()

    fun hasPermissions(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    fun prepareAndWriteLatest(context: Context): PrepareResult {
        val appContext = context.applicationContext
        if (!hasPermissions(appContext)) return PrepareResult.PERMISSION_MISSING
        return runCatching {
            synchronized(operationLock) {
                val calendarId = resolveWritableCalendarId(appContext)
                    ?: return@synchronized PrepareResult.NO_WRITABLE_CALENDAR
                val latest = GlucoseNotificationStore.getLatest(appContext)
                    ?: return@synchronized PrepareResult.READY_NO_READING
                val payload = GlucoseCalendarContract.payload(latest)
                    ?: return@synchronized PrepareResult.FAILED
                writePayload(appContext, calendarId, payload)
            }
        }.getOrDefault(PrepareResult.FAILED)
    }

    fun requestWrite(context: Context, glucose: GlucoseNotification) {
        val appContext = context.applicationContext
        if (!isEnabled(appContext) || !hasPermissions(appContext)
        ) return
        val payload = GlucoseCalendarContract.payload(glucose) ?: return
        executor.execute {
            runCatching {
                synchronized(operationLock) {
                    if (!isEnabled(appContext) || !hasPermissions(appContext)) return@synchronized
                    val calendarId = resolveWritableCalendarId(appContext) ?: return@synchronized
                    writePayload(appContext, calendarId, payload)
                }
            }
        }
    }

    fun requestWriteLatest(context: Context) {
        val appContext = context.applicationContext
        if (!isEnabled(appContext) || !hasPermissions(appContext)
        ) return
        executor.execute {
            runCatching {
                synchronized(operationLock) {
                    if (!isEnabled(appContext) || !hasPermissions(appContext)) return@synchronized
                    val calendarId = resolveWritableCalendarId(appContext) ?: return@synchronized
                    val latest = GlucoseNotificationStore.getLatest(appContext)
                        ?: return@synchronized
                    val payload = GlucoseCalendarContract.payload(latest)
                        ?: return@synchronized
                    writePayload(appContext, calendarId, payload)
                }
            }
        }
    }

    fun deleteOwnedEventAsync(context: Context) {
        val appContext = context.applicationContext
        executor.execute {
            synchronized(operationLock) {
                if (!hasPermissions(appContext)) return@synchronized
                runCatching {
                    knownOwnedEventIds(appContext.contentResolver, appContext).forEach { eventId ->
                        appContext.contentResolver.delete(
                            ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId),
                            null,
                            null
                        )
                    }
                    clearEventState(appContext)
                }
            }
        }
    }

    private fun writePayload(
        context: Context,
        calendarId: Long,
        payload: GlucoseCalendarPayload
    ): PrepareResult = runCatching {
        val resolver = context.contentResolver
        val eventId = resolveOwnedEventId(resolver, context)
        val payloadKey = "$calendarId|${payload.measuredAtMillis}|" +
            "${payload.startsAtMillis}|${payload.endsAtMillis}|${payload.title}"
        if (eventId != null &&
            BridgeStateStore.getString(context, STATE_LAST_PAYLOAD) == payloadKey
        ) {
            removeOwnedReminders(resolver, eventId)
            return@runCatching PrepareResult.UPDATED
        }

        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calendarId)
            put(CalendarContract.Events.TITLE, payload.title)
            put(CalendarContract.Events.DTSTART, payload.startsAtMillis)
            put(CalendarContract.Events.DTEND, payload.endsAtMillis)
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            put(CalendarContract.Events.EVENT_END_TIMEZONE, TimeZone.getDefault().id)
            put(CalendarContract.Events.ALL_DAY, 0)
            put(CalendarContract.Events.AVAILABILITY, CalendarContract.Events.AVAILABILITY_FREE)
            put(CalendarContract.Events.ACCESS_LEVEL, CalendarContract.Events.ACCESS_PRIVATE)
            put(CalendarContract.Events.CUSTOM_APP_PACKAGE, context.packageName)
            put(CalendarContract.Events.CUSTOM_APP_URI, CUSTOM_APP_URI)
            put(CalendarContract.Events.UID_2445, eventUid(context))
        }

        val result = if (eventId == null) {
            val inserted = resolver.insert(CalendarContract.Events.CONTENT_URI, values)
                ?: error("calendar provider returned no event URI")
            val insertedId = ContentUris.parseId(inserted)
            BridgeStateStore.putLong(context, STATE_EVENT_ID, insertedId)
            PrepareResult.CREATED
        } else {
            val updated = resolver.update(
                ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId),
                values,
                null,
                null
            )
            if (updated != 1) error("calendar event update count was $updated")
            removeOwnedReminders(resolver, eventId)
            PrepareResult.UPDATED
        }
        BridgeStateStore.putLong(context, STATE_CALENDAR_ID, calendarId)
        BridgeStateStore.putString(context, STATE_LAST_PAYLOAD, payloadKey)
        result
    }.getOrDefault(PrepareResult.FAILED)

    private fun removeOwnedReminders(resolver: ContentResolver, eventId: Long) {
        resolver.delete(
            CalendarContract.Reminders.CONTENT_URI,
            "${CalendarContract.Reminders.EVENT_ID} = ?",
            arrayOf(eventId.toString())
        )
    }

    private fun resolveWritableCalendarId(context: Context): Long? {
        val resolver = context.contentResolver
        val candidates = queryWritableCalendars(resolver).filterNot { it.specialPurpose }
        if (candidates.isEmpty()) return null
        val stored = BridgeStateStore.getLong(context, STATE_CALENDAR_ID)
        candidates.firstOrNull { it.id == stored }?.let { return it.id }
        return candidates.sortedWith(
            compareByDescending<CalendarCandidate> { it.primary }
                .thenBy { it.local }
                .thenBy { it.id }
        ).first().id
    }

    private fun queryWritableCalendars(resolver: ContentResolver): List<CalendarCandidate> {
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
            CalendarContract.Calendars.VISIBLE,
            CalendarContract.Calendars.SYNC_EVENTS,
            CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.NAME,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME
        )
        return resolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            projection,
            null,
            null,
            null
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(CalendarContract.Calendars._ID)
            val accessColumn = cursor.getColumnIndexOrThrow(
                CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL
            )
            val visibleColumn = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.VISIBLE)
            val syncColumn = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.SYNC_EVENTS)
            val primaryColumn = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.IS_PRIMARY)
            val accountTypeColumn = cursor.getColumnIndexOrThrow(
                CalendarContract.Calendars.ACCOUNT_TYPE
            )
            val nameColumn = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.NAME)
            val displayNameColumn = cursor.getColumnIndexOrThrow(
                CalendarContract.Calendars.CALENDAR_DISPLAY_NAME
            )
            buildList {
                while (cursor.moveToNext()) {
                    val local = cursor.getString(accountTypeColumn) == LOCAL_ACCOUNT_TYPE
                    val writable = cursor.getInt(accessColumn) >=
                        CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR
                    if (!GlucoseCalendarSelectionPolicy.isWritableCandidate(
                            writable = writable,
                            visible = cursor.getInt(visibleColumn) != 0,
                            local = local,
                            syncEvents = cursor.getInt(syncColumn) != 0
                        )
                    ) {
                        continue
                    }
                    add(
                        CalendarCandidate(
                            id = cursor.getLong(idColumn),
                            primary = cursor.getInt(primaryColumn) != 0,
                            local = local,
                            specialPurpose = GlucoseCalendarSelectionPolicy.isSpecialPurpose(
                                name = cursor.getString(nameColumn),
                                displayName = cursor.getString(displayNameColumn),
                                accountType = cursor.getString(accountTypeColumn)
                            )
                        )
                    )
                }
            }
        }.orEmpty()
    }

    private fun resolveOwnedEventId(resolver: ContentResolver, context: Context): Long? {
        val owned = knownOwnedEventIds(resolver, context)
        val selected = owned.firstOrNull()
        if (selected != null) {
            BridgeStateStore.putLong(context, STATE_EVENT_ID, selected)
            owned.filter { it != selected }.forEach { duplicateId ->
                resolver.delete(
                    ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, duplicateId),
                    null,
                    null
                )
            }
        }
        return selected
    }

    private fun knownOwnedEventIds(resolver: ContentResolver, context: Context): List<Long> {
        val storedId = BridgeStateStore.getLong(context, STATE_EVENT_ID)
            ?.takeIf { eventExists(resolver, it) }
        return buildList {
            if (storedId != null) add(storedId)
            ownedEventIds(resolver, context).forEach { eventId ->
                if (eventId != storedId) add(eventId)
            }
        }
    }

    private fun eventExists(resolver: ContentResolver, eventId: Long): Boolean =
        resolver.query(
            ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId),
            arrayOf(CalendarContract.Events._ID),
            null,
            null,
            null
        )?.use { it.moveToFirst() } == true

    private fun ownedEventIds(resolver: ContentResolver, context: Context): List<Long> {
        return resolver.query(
            CalendarContract.Events.CONTENT_URI,
            arrayOf(CalendarContract.Events._ID),
            "${CalendarContract.Events.UID_2445} = ? AND " +
                "${CalendarContract.Events.CUSTOM_APP_PACKAGE} = ?",
            arrayOf(eventUid(context), context.packageName),
            "${CalendarContract.Events.DTSTART} DESC"
        )?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.getLong(0))
            }
        }.orEmpty()
    }

    private fun clearEventState(context: Context) {
        BridgeStateStore.remove(context, STATE_EVENT_ID)
        BridgeStateStore.remove(context, STATE_CALENDAR_ID)
        BridgeStateStore.remove(context, STATE_LAST_PAYLOAD)
    }

    private fun eventUid(context: Context): String =
        "loopbridge-latest-glucose@${context.packageName}"

    private const val CUSTOM_APP_URI = "closedloop://latest-glucose"
}
