package com.sam.closedloop.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.SystemClock

/**
 * Small cross-process state store shared by the UI/network process and the notification bridge.
 *
 * Android SharedPreferences does not provide coherent multi-process reads. The glucose listener
 * lives in :bridge, so state that participates in notification parsing, AAPS de-duplication, or
 * status presentation must use a store with real cross-process locking and visibility.
 */
object BridgeStateStore {
    sealed interface ReadResult {
        data class Value(val value: String, val updatedAt: Long) : ReadResult
        data object Missing : ReadResult
        data object Failure : ReadResult
    }

    enum class CompareAndSetResult {
        UPDATED,
        MISMATCH,
        FAILED
    }

    private const val DATABASE_NAME = "bridge_state.db"
    private const val DATABASE_VERSION = 1
    private const val TABLE = "bridge_state"

    @Volatile private var databaseHelper: StateDatabase? = null

    fun putString(context: Context, key: String, value: String?) {
        if (value == null) {
            remove(context, key)
            return
        }
        write(context, key, value)
    }

    fun putLong(context: Context, key: String, value: Long) = write(context, key, value.toString())

    fun putBoolean(context: Context, key: String, value: Boolean) =
        write(context, key, if (value) "1" else "0")

    /**
     * Atomically flips a boolean shared by the main and :bridge processes.
     * Widget layout variants use this to avoid relying on incoherent multi-process preferences.
     */
    fun toggleBoolean(context: Context, key: String, defaultValue: Boolean = false): Boolean {
        return executeWrite(context, "toggle_boolean", keyDetails(key)) {
            val database = helper(context).writableDatabase
            database.beginTransaction()
            try {
                val current = database.query(
                    TABLE,
                    arrayOf("state_value"),
                    "state_key = ?",
                    arrayOf(key),
                    null,
                    null,
                    null,
                    "1"
                ).use { cursor ->
                    if (!cursor.moveToFirst()) defaultValue else when (cursor.getString(0)) {
                        "1", "true" -> true
                        "0", "false" -> false
                        else -> defaultValue
                    }
                }
                val next = !current
                val rowId = database.insertWithOnConflict(
                    TABLE,
                    null,
                    ContentValues().apply {
                        put("state_key", key)
                        put("state_value", if (next) "1" else "0")
                        put("updated_at", System.currentTimeMillis())
                    },
                    SQLiteDatabase.CONFLICT_REPLACE
                )
                check(rowId != -1L) { "bridge state toggle failed" }
                database.setTransactionSuccessful()
                next
            } finally {
                database.endTransaction()
            }
        }.getOrDefault(!defaultValue)
    }

    /**
     * Atomically replaces a related group of cross-process values. Null removes a key.
     * Authorization state uses this so status, reason and expiry can never be half-written.
     */
    fun putAll(context: Context, values: Map<String, String?>): Boolean {
        return executeWrite(
            context = context,
            operation = "put_all",
            details = mapOf("keyCount" to values.size, "stateKeys" to values.keys.take(20))
        ) {
            val database = helper(context).writableDatabase
            database.beginTransaction()
            try {
                values.forEach { (key, value) ->
                    if (value == null) {
                        database.delete(TABLE, "state_key = ?", arrayOf(key))
                    } else {
                        val rowId = database.insertWithOnConflict(
                            TABLE,
                            null,
                            ContentValues().apply {
                                put("state_key", key)
                                put("state_value", value)
                                put("updated_at", System.currentTimeMillis())
                            },
                            SQLiteDatabase.CONFLICT_REPLACE
                        )
                        check(rowId != -1L) { "bridge state insert failed for $key" }
                    }
                }
                database.setTransactionSuccessful()
            } finally {
                database.endTransaction()
            }
            true
        }.getOrDefault(false)
    }

    /**
     * Initializes a related cross-process state group exactly once.
     *
     * The marker check and every value write share one SQLite transaction, so two application
     * processes starting together cannot overwrite a newer activation decision with a stale
     * SharedPreferences migration snapshot. Returns true both when this call initialized the
     * group and when another process had already completed initialization.
     */
    fun putAllIfMarkerMissing(
        context: Context,
        markerKey: String,
        values: Map<String, String?>
    ): Boolean {
        require(values[markerKey] != null) { "initialization marker must be present" }
        return executeWrite(
            context = context,
            operation = "put_all_if_marker_missing",
            details = mapOf(
                "markerKey" to markerKey.take(128),
                "keyCount" to values.size,
                "stateKeys" to values.keys.take(20)
            )
        ) {
            val database = helper(context).writableDatabase
            database.beginTransaction()
            try {
                val markerPresent = database.query(
                    TABLE,
                    arrayOf("state_value"),
                    "state_key = ?",
                    arrayOf(markerKey),
                    null,
                    null,
                    null,
                    "1"
                ).use { cursor -> cursor.moveToFirst() }
                if (!markerPresent) {
                    values.forEach { (key, value) ->
                        if (value == null) {
                            database.delete(TABLE, "state_key = ?", arrayOf(key))
                        } else {
                            val rowId = database.insertWithOnConflict(
                                TABLE,
                                null,
                                ContentValues().apply {
                                    put("state_key", key)
                                    put("state_value", value)
                                    put("updated_at", System.currentTimeMillis())
                                },
                                SQLiteDatabase.CONFLICT_REPLACE
                            )
                            check(rowId != -1L) {
                                "bridge state initialization failed for $key"
                            }
                        }
                    }
                }
                database.setTransactionSuccessful()
            } finally {
                database.endTransaction()
            }
            true
        }.getOrDefault(false)
    }

    /** Atomically updates one value only while it still matches the caller's read snapshot. */
    fun compareAndSetString(
        context: Context,
        key: String,
        expectedValue: String?,
        updatedValue: String?
    ): CompareAndSetResult = executeWrite(
        context = context,
        operation = "compare_and_set_string",
        details = keyDetails(key)
    ) {
        val database = helper(context).writableDatabase
        database.beginTransaction()
        try {
            val currentValue = database.query(
                TABLE,
                arrayOf("state_value"),
                "state_key = ?",
                arrayOf(key),
                null,
                null,
                null,
                "1"
            ).use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            val result = if (currentValue != expectedValue) {
                CompareAndSetResult.MISMATCH
            } else {
                if (updatedValue == null) {
                    database.delete(TABLE, "state_key = ?", arrayOf(key))
                } else {
                    val rowId = database.insertWithOnConflict(
                        TABLE,
                        null,
                        ContentValues().apply {
                            put("state_key", key)
                            put("state_value", updatedValue)
                            put("updated_at", System.currentTimeMillis())
                        },
                        SQLiteDatabase.CONFLICT_REPLACE
                    )
                    check(rowId != -1L) { "bridge state compare-and-set failed for $key" }
                }
                CompareAndSetResult.UPDATED
            }
            database.setTransactionSuccessful()
            result
        } finally {
            database.endTransaction()
        }
    }.getOrDefault(CompareAndSetResult.FAILED)

    fun getString(context: Context, key: String): String? = read(context, key)

    /**
     * Authorization gates must distinguish a genuinely absent migration key from an unreadable
     * cross-process store. Ordinary callers retain the nullable convenience API above; security
     * policy callers use this lossless result and fail closed on [ReadResult.Failure].
     */
    fun readStringResult(context: Context, key: String): ReadResult = try {
        helper(context).readableDatabase.query(
            TABLE,
            arrayOf("state_value", "updated_at"),
            "state_key = ?",
            arrayOf(key),
            null,
            null,
            null,
            "1"
        ).use { cursor ->
            if (cursor.moveToFirst()) ReadResult.Value(cursor.getString(0), cursor.getLong(1))
            else ReadResult.Missing
        }
    } catch (error: Throwable) {
        reportFailure(context, "read", error, keyDetails(key))
        ReadResult.Failure
    }

    fun getLong(context: Context, key: String): Long? {
        val raw = read(context, key) ?: return null
        return raw.toLongOrNull() ?: run {
            reportFailure(context, "decode_long", IllegalStateException("invalid long"), keyDetails(key))
            null
        }
    }

    fun getBoolean(context: Context, key: String): Boolean? {
        val raw = read(context, key) ?: return null
        return when (raw) {
            "1", "true" -> true
            "0", "false" -> false
            else -> {
                reportFailure(
                    context,
                    "decode_boolean",
                    IllegalStateException("invalid boolean"),
                    keyDetails(key)
                )
                null
            }
        }
    }

    fun remove(context: Context, key: String) {
        executeWrite(context, "remove", keyDetails(key)) {
            helper(context).writableDatabase.delete(TABLE, "state_key = ?", arrayOf(key))
        }
    }

    fun getStringWithLegacy(
        context: Context,
        key: String,
        legacyPrefsName: String,
        legacyKey: String,
        defaultValue: String? = null
    ): String? {
        getString(context, key)?.let { return it }
        val legacy = context.applicationContext
            .getSharedPreferences(legacyPrefsName, Context.MODE_PRIVATE)
        if (!legacy.contains(legacyKey)) return defaultValue
        return legacy.getString(legacyKey, defaultValue)?.also { putString(context, key, it) }
    }

    fun getLongWithLegacy(
        context: Context,
        key: String,
        legacyPrefsName: String,
        legacyKey: String,
        defaultValue: Long = 0L
    ): Long {
        getLong(context, key)?.let { return it }
        val legacy = context.applicationContext
            .getSharedPreferences(legacyPrefsName, Context.MODE_PRIVATE)
        if (!legacy.contains(legacyKey)) return defaultValue
        return legacy.getLong(legacyKey, defaultValue).also { putLong(context, key, it) }
    }

    fun getBooleanWithLegacy(
        context: Context,
        key: String,
        legacyPrefsName: String,
        legacyKey: String,
        defaultValue: Boolean
    ): Boolean {
        getBoolean(context, key)?.let { return it }
        val legacy = context.applicationContext
            .getSharedPreferences(legacyPrefsName, Context.MODE_PRIVATE)
        if (!legacy.contains(legacyKey)) return defaultValue
        return legacy.getBoolean(legacyKey, defaultValue).also { putBoolean(context, key, it) }
    }

    private fun write(context: Context, key: String, value: String) {
        executeWrite(context, "write", keyDetails(key)) {
            val rowId = helper(context).writableDatabase.insertWithOnConflict(
                TABLE,
                null,
                ContentValues().apply {
                    put("state_key", key)
                    put("state_value", value)
                    put("updated_at", System.currentTimeMillis())
                },
                SQLiteDatabase.CONFLICT_REPLACE
            )
            check(rowId != -1L) { "bridge state insert failed" }
        }
    }

    /**
     * Cross-process WAL still permits a short writer collision. Retry that one transient class
     * once, synchronously, so an older asynchronous write can never overtake a newer state.
     * All other failures remain immediately visible to diagnostics.
     */
    private inline fun <T> executeWrite(
        context: Context,
        operation: String,
        details: Map<String, Any?>,
        block: () -> T
    ): Result<T> {
        val startedElapsed = SystemClock.elapsedRealtime()
        var attempt = 1
        while (true) {
            try {
                val value = block()
                if (attempt > 1) {
                    reportLockRetryRecovered(
                        context = context,
                        operation = operation,
                        attempts = attempt,
                        elapsedMillis = SystemClock.elapsedRealtime() - startedElapsed,
                        details = details
                    )
                }
                return Result.success(value)
            } catch (error: Throwable) {
                if (!BridgeStateWriteRetryPolicy.shouldRetry(attempt, error)) {
                    reportFailure(
                        context,
                        operation,
                        error,
                        details + mapOf(
                            "writeAttempts" to attempt,
                            "lockRetryAttempted" to (attempt > 1),
                            "elapsedMillis" to
                                (SystemClock.elapsedRealtime() - startedElapsed).coerceAtLeast(0L)
                        )
                    )
                    return Result.failure(error)
                }
                SystemClock.sleep(BridgeStateWriteRetryPolicy.RETRY_DELAY_MILLIS)
                attempt += 1
            }
        }
    }

    private fun read(context: Context, key: String): String? =
        when (val result = readStringResult(context, key)) {
            is ReadResult.Value -> result.value
            ReadResult.Missing, ReadResult.Failure -> null
        }

    private fun keyDetails(key: String): Map<String, Any?> = mapOf(
        "stateKey" to key.take(128),
        "stateValueIncluded" to false
    )

    private fun reportFailure(
        context: Context,
        operation: String,
        error: Throwable,
        details: Map<String, Any?>
    ) {
        runCatching {
            BridgeEventStore.recordSubsystemFailureThrottled(
                context = context.applicationContext,
                subsystem = "bridge_state",
                operation = operation,
                error = error,
                safeDetails = details
            )
        }
    }

    private fun reportLockRetryRecovered(
        context: Context,
        operation: String,
        attempts: Int,
        elapsedMillis: Long,
        details: Map<String, Any?>
    ) {
        runCatching {
            BridgeEventStore.recordDetailedThrottled(
                context = context.applicationContext,
                category = "storage",
                throttleKey = "bridge_state_lock_retry_recovered_$operation",
                stage = "bridge_state_write",
                outcome = "LOCK_RETRY_RECOVERED",
                summary = "跨进程状态写入遇到数据库锁后重试成功",
                details = details + mapOf(
                    "operation" to operation,
                    "writeAttempts" to attempts,
                    "retryDelayMillis" to BridgeStateWriteRetryPolicy.RETRY_DELAY_MILLIS,
                    "elapsedMillis" to elapsedMillis.coerceAtLeast(0L),
                    "stateValueIncluded" to false
                ),
                minIntervalMillis = 30 * 60_000L
            )
        }
    }

    private fun helper(context: Context): StateDatabase {
        databaseHelper?.let { return it }
        return synchronized(this) {
            databaseHelper ?: StateDatabase(context.applicationContext).also { databaseHelper = it }
        }
    }

    private class StateDatabase(context: Context) :
        SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {

        init {
            // WAL allows the bridge and default process to read while the other is writing.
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
                    state_key TEXT PRIMARY KEY NOT NULL,
                    state_value TEXT NOT NULL,
                    updated_at INTEGER NOT NULL
                )
                """.trimIndent()
            )
        }

        override fun onUpgrade(database: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }
}

internal object BridgeStateWriteRetryPolicy {
    const val MAX_ATTEMPTS = 2
    const val RETRY_DELAY_MILLIS = 50L

    fun shouldRetry(completedAttempts: Int, error: Throwable): Boolean =
        completedAttempts < MAX_ATTEMPTS && generateSequence(error) { it.cause }
            .take(8)
            .any { isRetryableClassName(it.javaClass.name) }

    fun isRetryableClassName(className: String): Boolean =
        className == "android.database.sqlite.SQLiteDatabaseLockedException" ||
            className == "android.database.sqlite.SQLiteBusyException"
}
