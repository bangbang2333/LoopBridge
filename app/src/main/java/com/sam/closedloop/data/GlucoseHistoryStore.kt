package com.sam.closedloop.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.sam.closedloop.notification.GlucoseNotification
import kotlin.math.abs

internal data class CanonicalHistoryContent(
    val valueMmolL: Double,
    val valueMgDl: Int,
    val originalValueMmolL: Double,
    val originalValueMgDl: Int,
    val correctionOffsetMmolL: Double,
    val trend: String?
)

internal enum class CanonicalHistorySaveResult {
    INSERTED,
    UPDATED,
    UNCHANGED
}

internal fun canonicalHistorySaveDecision(
    existing: CanonicalHistoryContent?,
    incoming: CanonicalHistoryContent
): CanonicalHistorySaveResult = when {
    existing == null -> CanonicalHistorySaveResult.INSERTED
    abs(existing.valueMmolL - incoming.valueMmolL) >= 0.0001 ->
        CanonicalHistorySaveResult.UPDATED
    existing.valueMgDl != incoming.valueMgDl -> CanonicalHistorySaveResult.UPDATED
    abs(existing.originalValueMmolL - incoming.originalValueMmolL) >= 0.0001 ->
        CanonicalHistorySaveResult.UPDATED
    existing.originalValueMgDl != incoming.originalValueMgDl ->
        CanonicalHistorySaveResult.UPDATED
    abs(existing.correctionOffsetMmolL - incoming.correctionOffsetMmolL) >= 0.0001 ->
        CanonicalHistorySaveResult.UPDATED
    existing.trend != incoming.trend -> CanonicalHistorySaveResult.UPDATED
    else -> CanonicalHistorySaveResult.UNCHANGED
}

/** Stores one canonical local timeline. Future CGM adapters append to this same history. */
object GlucoseHistoryStore {
    private const val DATABASE_NAME = "closed_loop_history.db"
    private const val DATABASE_VERSION = 2
    private const val TABLE = "glucose_history"
    private const val RETENTION_MILLIS = 90L * 24 * 60 * 60 * 1_000L
    @Volatile private var databaseHelper: HistoryDatabase? = null

    internal fun saveCanonical(
        context: Context,
        notification: GlucoseNotification
    ): CanonicalHistorySaveResult {
        val mmol = requireNotNull(GlucoseMeasurement.valueMmolL(notification)) {
            "canonical glucose value is unavailable"
        }
        val mgdl = requireNotNull(GlucoseMeasurement.valueMgDl(notification)) {
            "canonical glucose mg/dL value is unavailable"
        }
        val originalMmol = requireNotNull(GlucoseMeasurement.rawValueMmolL(notification)) {
            "original glucose value is unavailable"
        }
        val originalMgdl = requireNotNull(GlucoseMeasurement.rawValueMgDl(notification)) {
            "original glucose mg/dL value is unavailable"
        }
        val measuredAt = GlucoseMeasurement.measuredAtMillis(notification)
        val content = CanonicalHistoryContent(
            valueMmolL = mmol,
            valueMgDl = mgdl,
            originalValueMmolL = originalMmol,
            originalValueMgDl = originalMgdl,
            correctionOffsetMmolL = notification.correctionOffsetMmolL,
            trend = notification.arrowText
        )
        val values = ContentValues().apply {
            put("source_package", notification.sourcePackage)
            put("value_mmol", mmol)
            put("value_mgdl", mgdl)
            put("original_value_mmol", originalMmol)
            put("original_value_mgdl", originalMgdl)
            put("correction_offset_mmol", notification.correctionOffsetMmolL)
            put("measured_at", measuredAt)
            put("received_at", notification.readAtMillis)
            put("trend", notification.arrowText)
        }
        val database = helper(context).writableDatabase
        database.beginTransaction()
        return try {
            val identitySelection =
                "source_package = ? AND measured_at = ? AND original_value_mgdl = ?"
            val identityArgs = arrayOf(
                notification.sourcePackage,
                measuredAt.toString(),
                originalMgdl.toString()
            )
            val existing = database.query(
                TABLE,
                historyContentColumns,
                identitySelection,
                identityArgs,
                null,
                null,
                null,
                "1"
            ).use { cursor ->
                cursor.takeIf(Cursor::moveToFirst)?.toCanonicalHistoryContent()
            }
            val result = canonicalHistorySaveDecision(existing, content)
            when (result) {
                CanonicalHistorySaveResult.INSERTED -> {
                    val inserted = database.insertWithOnConflict(
                        TABLE,
                        null,
                        values,
                        SQLiteDatabase.CONFLICT_IGNORE
                    )
                    check(inserted != -1L) {
                        "canonical history insert conflicted without a matching source event"
                    }
                }
                CanonicalHistorySaveResult.UPDATED -> {
                    val updated = database.update(TABLE, values, identitySelection, identityArgs)
                    check(updated == 1) { "canonical history update matched $updated rows" }
                }
                CanonicalHistorySaveResult.UNCHANGED -> Unit
            }
            if (result != CanonicalHistorySaveResult.UNCHANGED) {
                database.delete(
                    TABLE,
                    "measured_at < ?",
                    arrayOf((System.currentTimeMillis() - RETENTION_MILLIS).toString())
                )
            }
            database.setTransactionSuccessful()
            result
        } finally {
            database.endTransaction()
        }
    }

    /** Compatibility for callers that only need to know whether a new row was created. */
    fun appendIfNew(context: Context, notification: GlucoseNotification): Boolean =
        saveCanonical(context, notification) == CanonicalHistorySaveResult.INSERTED

    fun latest(context: Context): GlucoseReading? = helper(context).readableDatabase.query(
        TABLE,
        columns,
        null,
        null,
        null,
        null,
        "measured_at DESC, id DESC",
        "1"
    ).use { cursor -> cursor.takeIf(Cursor::moveToFirst)?.toReading() }

    fun latest(context: Context, sourcePackage: String): GlucoseReading? =
        helper(context).readableDatabase.query(
            TABLE,
            columns,
            "source_package = ?",
            arrayOf(sourcePackage),
            null,
            null,
            "measured_at DESC, id DESC",
            "1"
        ).use { cursor -> cursor.takeIf(Cursor::moveToFirst)?.toReading() }

    fun queryRange(context: Context, fromMillis: Long, toMillis: Long): List<GlucoseReading> =
        helper(context).readableDatabase.query(
            TABLE,
            columns,
            "measured_at BETWEEN ? AND ?",
            arrayOf(fromMillis.toString(), toMillis.toString()),
            null,
            null,
            "measured_at ASC, id ASC"
        ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.toReading()) } }

    fun getHistory(context: Context, hours: Int): List<GlucoseReading> {
        val now = System.currentTimeMillis()
        return queryRange(context, now - hours * 3600_000L, now)
    }

    fun count(context: Context): Int = helper(context).readableDatabase.compileStatement(
        "SELECT COUNT(*) FROM $TABLE"
    ).simpleQueryForLong().toInt()

    private fun helper(context: Context): HistoryDatabase {
        databaseHelper?.let { return it }
        return synchronized(this) {
            databaseHelper ?: HistoryDatabase(context.applicationContext).also { databaseHelper = it }
        }
    }

    private fun Cursor.toReading() = GlucoseReading(
        id = getLong(getColumnIndexOrThrow("id")),
        sourcePackage = getString(getColumnIndexOrThrow("source_package")),
        valueMmolL = getDouble(getColumnIndexOrThrow("value_mmol")),
        valueMgDl = getInt(getColumnIndexOrThrow("value_mgdl")),
        measuredAtMillis = getLong(getColumnIndexOrThrow("measured_at")),
        receivedAtMillis = getLong(getColumnIndexOrThrow("received_at")),
        trend = getString(getColumnIndexOrThrow("trend")),
        originalValueMmolL = getDouble(getColumnIndexOrThrow("original_value_mmol")),
        originalValueMgDl = getInt(getColumnIndexOrThrow("original_value_mgdl")),
        correctionOffsetMmolL = getDouble(getColumnIndexOrThrow("correction_offset_mmol"))
    )

    private fun Cursor.toCanonicalHistoryContent() = CanonicalHistoryContent(
        valueMmolL = getDouble(getColumnIndexOrThrow("value_mmol")),
        valueMgDl = getInt(getColumnIndexOrThrow("value_mgdl")),
        originalValueMmolL = getDouble(getColumnIndexOrThrow("original_value_mmol")),
        originalValueMgDl = getInt(getColumnIndexOrThrow("original_value_mgdl")),
        correctionOffsetMmolL = getDouble(getColumnIndexOrThrow("correction_offset_mmol")),
        trend = getString(getColumnIndexOrThrow("trend"))
    )

    private class HistoryDatabase(context: Context) : SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {
        init {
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
                    source_package TEXT NOT NULL,
                    value_mmol REAL NOT NULL,
                    value_mgdl INTEGER NOT NULL,
                    original_value_mmol REAL NOT NULL,
                    original_value_mgdl INTEGER NOT NULL,
                    correction_offset_mmol REAL NOT NULL DEFAULT 0,
                    measured_at INTEGER NOT NULL,
                    received_at INTEGER NOT NULL,
                    trend TEXT,
                    UNIQUE(source_package, measured_at, value_mgdl)
                )
                """.trimIndent()
            )
            database.execSQL("CREATE INDEX idx_glucose_history_measured_at ON $TABLE(measured_at)")
            database.execSQL(
                "CREATE UNIQUE INDEX idx_glucose_history_original_event " +
                    "ON $TABLE(source_package, measured_at, original_value_mgdl)"
            )
        }

        override fun onUpgrade(database: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) {
                database.execSQL("ALTER TABLE $TABLE ADD COLUMN original_value_mmol REAL NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE $TABLE ADD COLUMN original_value_mgdl INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE $TABLE ADD COLUMN correction_offset_mmol REAL NOT NULL DEFAULT 0")
                database.execSQL("UPDATE $TABLE SET original_value_mmol = value_mmol, original_value_mgdl = value_mgdl")
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS idx_glucose_history_original_event " +
                        "ON $TABLE(source_package, measured_at, original_value_mgdl)"
                )
            }
        }
    }

    private val columns = arrayOf(
        "id", "source_package", "value_mmol", "value_mgdl", "measured_at", "received_at", "trend",
        "original_value_mmol", "original_value_mgdl", "correction_offset_mmol"
    )
    private val historyContentColumns = arrayOf(
        "value_mmol",
        "value_mgdl",
        "original_value_mmol",
        "original_value_mgdl",
        "correction_offset_mmol",
        "trend"
    )
}
