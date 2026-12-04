package com.sam.closedloop.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Process
import android.os.SystemClock
import com.google.gson.Gson
import com.sam.closedloop.AppVersion
import com.sam.closedloop.ProcessUtils
import com.sam.closedloop.sync.RuntimeDiagnosticsStore
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.ThreadPoolExecutor

/** Small local incident journal. It never schedules or supplies a network upload. */
object BridgeEventStore {
    private const val DATABASE_NAME = "bridge_diagnostics.db"
    private const val DATABASE_VERSION = 4
    private const val TABLE = "diagnostic_event"
    private const val WRITER_QUEUE_CAPACITY = 64
    private data class PendingEvent(
        val eventId: String,
        val occurredAt: Long,
        val category: String,
        val stage: String,
        val outcome: String,
        val summary: String,
        val details: LinkedHashMap<String, Any?>
    )

    /** Ordinary callbacks never run SQLite. Explicit crash hooks alone persist synchronously. */
    private val writer = ThreadPoolExecutor(
        0,
        1,
        30L,
        TimeUnit.SECONDS,
        LinkedBlockingQueue(WRITER_QUEUE_CAPACITY),
        { runnable -> Thread(runnable, "bridge-diagnostic-writer").apply { isDaemon = true } }
    )
    private val gson = Gson()
    @Volatile private var lastCleanupAt = 0L
    @Volatile private var databaseHelper: DiagnosticDatabase? = null

    @Suppress("UNUSED_PARAMETER")
    fun record(context: Context, category: String, message: String) = Unit

    fun recordDetailed(
        context: Context,
        category: String,
        stage: String,
        outcome: String,
        summary: String,
        details: Map<String, Any?> = emptyMap(),
        occurredAt: Long = 0L
    ) {
        recordDetailedInternal(context, category, stage, outcome, summary, details, occurredAt)
    }

    private val recentIncidents = linkedMapOf<String, Long>()
    private val maintenanceQueued = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun recordDetailedInternal(
        context: Context, category: String, stage: String, outcome: String,
        summary: String, details: Map<String, Any?>, occurredAt: Long,
        minIntervalMillis: Long = LOCAL_DIAGNOSTIC_MIN_INTERVAL_MILLIS
    ) {
        if (!shouldRetainLocalDiagnostic(category, stage, outcome, details)) return
        val incidentAt = occurredAt.takeIf { it > 0L } ?: System.currentTimeMillis()
        val key = "$category|$stage|$outcome|${details["sourcePackage"]}"
        if (!claimIncident(key, incidentAt, minIntervalMillis)) return
        enqueue(context.applicationContext, PendingEvent(
            eventId = UUID.randomUUID().toString(), occurredAt = incidentAt,
            category = category.take(64), stage = stage.take(64),
            outcome = normalizeDiagnosticOutcome(outcome),
            summary = localDiagnosticSummary(category),
            details = sanitizeLocalDiagnosticDetails(details)
        ))
    }

    @Synchronized
    private fun claimIncident(key: String, at: Long, interval: Long): Boolean {
        if (!shouldRecordThrottledEvent(at, recentIncidents[key] ?: 0L,
                interval.coerceAtLeast(LOCAL_DIAGNOSTIC_MIN_INTERVAL_MILLIS))) return false
        recentIncidents.remove(key)
        recentIncidents[key] = at
        while (recentIncidents.size > 256) recentIncidents.remove(recentIncidents.keys.first())
        return true
    }

    /** Flushes the event before a crashing process is handed back to Android. */
    fun recordCriticalSync(
        context: Context,
        category: String,
        stage: String,
        outcome: String,
        summary: String,
        details: Map<String, Any?> = emptyMap()
    ): Boolean {
        // Normal package updates / intentional exits still advance the caller's checkpoint,
        // but do not become incident rows merely because the hook persists synchronously.
        if (stage == "previous_process_exit" && details["requiresAttention"] == false) return true
        return persist(context.applicationContext, PendingEvent(
            eventId = UUID.randomUUID().toString(), occurredAt = System.currentTimeMillis(),
            category = category.take(64), stage = stage.take(64),
            outcome = normalizeDiagnosticOutcome(outcome),
            summary = localDiagnosticSummary(category),
            details = sanitizeLocalDiagnosticDetails(details)
        ))
    }

    /** Imports bounded, content-free storage failures without extending their original lifetime. */
    fun recoverEmergencyJournal(context: Context) {
        val appContext = context.applicationContext
        val cutoff = localDiagnosticRetentionCutoff(System.currentTimeMillis())
        DiagnosticEmergencyJournal.recover(
            context = appContext,
            persist = { record ->
                if (record.occurredAt < cutoff) true else persist(appContext, PendingEvent(
                    eventId = UUID.randomUUID().toString(), occurredAt = record.occurredAt,
                    category = "diagnostic_internal", stage = record.failureStage,
                    outcome = "RECOVERED_FAILURE", summary = "本机日志存储异常",
                    details = sanitizeLocalDiagnosticDetails(mapOf(
                        "errorClass" to record.errorClass, "rootCauseClass" to record.rootCauseClass))
                ))
            },
            persistCoalesced = { state ->
                val at = state.coalescedLastAt ?: 0L
                if (at < cutoff) true else persist(appContext, PendingEvent(
                    eventId = UUID.randomUUID().toString(), occurredAt = at,
                    category = "diagnostic_internal", stage = "emergency_storage_pressure",
                    outcome = "RECOVERED_FAILURE", summary = "本机日志存储异常",
                    details = sanitizeLocalDiagnosticDetails(mapOf("errorClass" to state.lastCoalescedErrorClass))
                ))
            }
        )
        requestMaintenance(appContext)
    }

    @Suppress("UNUSED_PARAMETER")
    fun recordThrottled(context: Context, category: String, throttleKey: String,
        message: String, minIntervalMillis: Long = 60_000L) = Unit

    @Suppress("UNUSED_PARAMETER")
    fun recordDetailedThrottled(context: Context, category: String, throttleKey: String,
        stage: String, outcome: String, summary: String, details: Map<String, Any?> = emptyMap(),
        minIntervalMillis: Long = 5 * 60_000L) {
        recordDetailedInternal(context, category, stage, outcome, summary, details,
            0L, minIntervalMillis)
    }

    fun recordSubsystemFailureThrottled(context: Context, subsystem: String, operation: String,
        error: Throwable, safeDetails: Map<String, Any?> = emptyMap(),
        minIntervalMillis: Long = 5 * 60_000L) {
        recordDetailedInternal(context, subsystem, operation, "FAILED", "",
            safeDetails + mapOf("errorClass" to error.javaClass.name),
            System.currentTimeMillis(), minIntervalMillis)
    }

    /** Reuses existing startup/maintenance work; never creates a timer or wakeup. */
    fun requestMaintenance(context: Context) {
        if (!localDiagnosticCleanupDue(SystemClock.elapsedRealtime(), lastCleanupAt) ||
            !maintenanceQueued.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        try {
            writer.execute {
                try {
                    prune(helper(appContext).writableDatabase, force = false)
                    DiagnosticEmergencyJournal.pruneBefore(appContext,
                        localDiagnosticRetentionCutoff(System.currentTimeMillis()))
                    RuntimeDiagnosticsStore.pruneExpired(appContext)
                } catch (error: Throwable) {
                    recordWriteFailure(appContext, error)
                } finally {
                    maintenanceQueued.set(false)
                }
            }
        } catch (_: RejectedExecutionException) {
            maintenanceQueued.set(false)
        }
    }

    // Retained for old authorization callers; a local journal is no longer an upload backlog.
    @Suppress("UNUSED_PARAMETER")
    fun discardPendingUploadsForPolicy(context: Context): Int = 0
    @Suppress("UNUSED_PARAMETER")
    fun discardEmergencyUploadsForPolicy(context: Context): Boolean = true

    private fun enqueue(context: Context, event: PendingEvent) {
        try {
            writer.execute { persist(context, event) }
        } catch (_: RejectedExecutionException) {
            // Optional local logs never fall back to synchronous storage on a callback thread.
        }
    }

    private fun persist(context: Context, event: PendingEvent): Boolean = runCatching {
        val persistedAt = System.currentTimeMillis()
        val database = helper(context).writableDatabase
        val localDetails = LinkedHashMap(event.details).apply {
            put("appBuildId", AppVersion.buildId(context))
            put("processName", ProcessUtils.currentProcessName(context))
            put("pid", Process.myPid())
            put("persistedAt", persistedAt)
            put("storageMode", "LOCAL_ONLY")
        }
        database.insertOrThrow(TABLE, null, ContentValues().apply {
            put("event_id", event.eventId)
            put("occurred_at", event.occurredAt)
            put("persisted_at", persistedAt)
            put("category", event.category)
            put("stage", event.stage)
            put("outcome", event.outcome)
            put("summary", event.summary)
            put("details_json", gson.toJson(localDetails))
        })
        prune(database, force = false)
    }.onFailure { error -> recordWriteFailure(context, error, event) }.isSuccess

    @Synchronized
    private fun prune(database: SQLiteDatabase, force: Boolean) {
        val nowElapsed = SystemClock.elapsedRealtime()
        if (!force && !localDiagnosticCleanupDue(nowElapsed, lastCleanupAt)) return
        pruneRows(database, System.currentTimeMillis())
        lastCleanupAt = nowElapsed
    }

    private fun pruneRows(database: SQLiteDatabase, now: Long) {
        database.delete(TABLE, "occurred_at < ?", arrayOf(localDiagnosticRetentionCutoff(now).toString()))
        database.execSQL("DELETE FROM $TABLE WHERE id IN " +
            "(SELECT id FROM $TABLE ORDER BY id DESC LIMIT -1 OFFSET $LOCAL_DIAGNOSTIC_MAX_ROWS)")
    }

    private fun recordWriteFailure(context: Context, error: Throwable, event: PendingEvent? = null) {
        DiagnosticEmergencyJournal.record(context, "diagnostic_sqlite_write", error,
            event?.eventId, event?.category, event?.stage, event?.outcome)
    }

    private fun helper(context: Context): DiagnosticDatabase {
        databaseHelper?.let { return it }
        return synchronized(this) {
            databaseHelper ?: DiagnosticDatabase(context.applicationContext).also { databaseHelper = it }
        }
    }

    private class DiagnosticDatabase(context: Context) : SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {
        val applicationContext: Context = context.applicationContext
        init {
            // The bridge and default process share the small local incident journal.
            setWriteAheadLoggingEnabled(true)
        }

        override fun onConfigure(database: SQLiteDatabase) {
            super.onConfigure(database)
            database.rawQuery("PRAGMA busy_timeout=3000", null).close()
        }

        override fun onCreate(database: SQLiteDatabase) {
            database.execSQL(
                """
                CREATE TABLE $TABLE (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    event_id TEXT NOT NULL UNIQUE,
                    occurred_at INTEGER NOT NULL,
                    persisted_at INTEGER NOT NULL,
                    category TEXT NOT NULL,
                    stage TEXT NOT NULL,
                    outcome TEXT NOT NULL,
                    summary TEXT NOT NULL,
                    details_json TEXT NOT NULL,
                    uploaded_at INTEGER,
                    upload_attempts INTEGER NOT NULL DEFAULT 0,
                    last_upload_attempt_at INTEGER,
                    next_upload_attempt_at INTEGER,
                    last_upload_error TEXT
                )
                """.trimIndent()
            )
            database.execSQL("CREATE INDEX idx_diagnostic_occurred_at ON $TABLE(occurred_at)")
        }

        override fun onUpgrade(database: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) {
                database.execSQL("ALTER TABLE $TABLE ADD COLUMN persisted_at INTEGER")
                database.execSQL(
                    "UPDATE $TABLE SET persisted_at = occurred_at WHERE persisted_at IS NULL"
                )
                database.execSQL("DROP INDEX IF EXISTS idx_diagnostic_pending")
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS idx_diagnostic_pending_order " +
                        "ON $TABLE(uploaded_at, occurred_at, id)"
                )
                database.delete(TABLE, "uploaded_at IS NOT NULL", null)
            }
            if (oldVersion < 3) {
                database.execSQL("ALTER TABLE $TABLE ADD COLUMN next_upload_attempt_at INTEGER")
                database.execSQL("ALTER TABLE $TABLE ADD COLUMN last_upload_error TEXT")
            }
            if (oldVersion < 4) {
                database.delete(TABLE, "occurred_at < ?", arrayOf(
                    localDiagnosticRetentionCutoff(System.currentTimeMillis()).toString()))
                database.execSQL("DELETE FROM $TABLE WHERE outcome NOT LIKE '%FAILED%' " +
                    "AND outcome NOT LIKE '%FAILURE%' AND outcome NOT LIKE '%ERROR%' " +
                    "AND outcome NOT LIKE '%CRASH%' AND outcome NOT LIKE '%ANR%' " +
                    "AND outcome NOT IN ('LOW_MEMORY', 'DISCONNECTED', 'GAP_DETECTED', 'EXECUTION_STALLED')")
                pruneRows(database, System.currentTimeMillis())
                database.execSQL("UPDATE $TABLE SET summary = '已保留的本机异常记录', details_json = '{}', " +
                    "uploaded_at = NULL, upload_attempts = 0, last_upload_attempt_at = NULL, " +
                    "next_upload_attempt_at = NULL, last_upload_error = NULL")
                database.execSQL("DROP INDEX IF EXISTS idx_diagnostic_pending")
                database.execSQL("DROP INDEX IF EXISTS idx_diagnostic_pending_order")
            }
        }
    }

}
