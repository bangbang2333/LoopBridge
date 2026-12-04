package com.sam.closedloop.data

import android.content.Context
import android.util.AtomicFile
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * A tiny, independent last-resort journal for failures of the primary diagnostic database.
 *
 * This file is touched only after diagnostic persistence/dispatch itself has failed. It contains
 * no glucose values, notification text, credentials, request bodies, or user-authored content.
 * Records are imported into [BridgeEventStore] on the next healthy process start and are removed
 * after the corresponding SQLite event has been persisted, or when local retention expires.
 */
internal object DiagnosticEmergencyJournal {
    private const val DIRECTORY = "diagnostic_emergency"
    private const val FILE_NAME = "journal.json"
    private const val LOCK_FILE_NAME = "journal.lock"
    private const val FALLBACK_PREFS = "diagnostic_emergency_fallback"
    private const val KEY_ACCESS_FAILURE_COUNT = "access_failure_count"
    private const val KEY_LAST_ACCESS_FAILURE_AT = "last_access_failure_at"
    private const val KEY_LAST_ACCESS_FAILURE_OPERATION = "last_access_failure_operation"
    private const val KEY_LAST_ACCESS_FAILURE_CLASS = "last_access_failure_class"
    private const val MAX_RECORDS = 64
    private const val MAX_SAFE_FIELD_LENGTH = 160
    private val gson = Gson()
    private val recovering = ThreadLocal<Boolean>()

    internal data class Record(
        @field:SerializedName(value = "id", alternate = ["a"])
        val id: String,
        @field:SerializedName(value = "occurredAt", alternate = ["b"])
        val occurredAt: Long,
        @field:SerializedName(value = "failureStage", alternate = ["c"])
        val failureStage: String,
        @field:SerializedName(value = "errorClass", alternate = ["d"])
        val errorClass: String,
        @field:SerializedName(value = "rootCauseClass", alternate = ["e"])
        val rootCauseClass: String?,
        @field:SerializedName(value = "originalEventId", alternate = ["f"])
        val originalEventId: String?,
        @field:SerializedName(value = "originalCategory", alternate = ["g"])
        val originalCategory: String?,
        @field:SerializedName(value = "originalStage", alternate = ["h"])
        val originalStage: String?,
        @field:SerializedName(value = "originalOutcome", alternate = ["i"])
        val originalOutcome: String?
    )

    internal data class State(
        @field:SerializedName(value = "records", alternate = ["a"])
        val records: MutableList<Record> = mutableListOf(),
        @field:SerializedName(value = "coalescedCount", alternate = ["b"])
        var coalescedCount: Long = 0L,
        @field:SerializedName(value = "coalescedFirstAt", alternate = ["c"])
        var coalescedFirstAt: Long? = null,
        @field:SerializedName(value = "coalescedLastAt", alternate = ["d"])
        var coalescedLastAt: Long? = null,
        @field:SerializedName(value = "lastCoalescedFailureStage", alternate = ["e"])
        var lastCoalescedFailureStage: String? = null,
        @field:SerializedName(value = "lastCoalescedErrorClass", alternate = ["f"])
        var lastCoalescedErrorClass: String? = null
    )

    internal data class Snapshot(
        val records: List<Record>,
        val coalescedCount: Long,
        val coalescedFirstAt: Long?,
        val coalescedLastAt: Long?,
        val lastCoalescedFailureStage: String?,
        val lastCoalescedErrorClass: String?,
        val fallbackWriteFailureCount: Long,
        val fallbackLastWriteFailureAt: Long?,
        val accessFailureCount: Long,
        val lastAccessFailureAt: Long?,
        val lastAccessFailureOperation: String?,
        val lastAccessFailureClass: String?
    )

    fun record(
        context: Context,
        failureStage: String,
        error: Throwable,
        originalEventId: String? = null,
        originalCategory: String? = null,
        originalStage: String? = null,
        originalOutcome: String? = null
    ) {
        if (recovering.get() == true) return
        val appContext = context.applicationContext
        val now = System.currentTimeMillis()
        val rootCause = generateSequence(error) { current ->
            current.cause?.takeUnless { it === current }
        }.take(16).lastOrNull()
        val record = Record(
            id = UUID.randomUUID().toString(),
            occurredAt = now,
            failureStage = safe(failureStage) ?: "unknown",
            errorClass = safe(error.javaClass.name) ?: "unknown",
            rootCauseClass = safe(rootCause?.javaClass?.name),
            originalEventId = canonicalUuid(originalEventId),
            originalCategory = safe(originalCategory),
            originalStage = safe(originalStage),
            originalOutcome = safe(originalOutcome)
        )
        runCatching {
            withFileLock(appContext) {
                val state = readState(appContext)
                appendBounded(state, record)
                writeState(appContext, state)
            }
        }.onFailure {
            val prefs = appContext.getSharedPreferences(FALLBACK_PREFS, Context.MODE_PRIVATE)
            prefs.edit()
                .putLong(
                    "write_failure_count",
                    prefs.getLong("write_failure_count", 0L) + 1L
                )
                .putLong("last_write_failure_at", now)
                .putString("last_failure_stage", record.failureStage)
                .putString("last_error_class", record.errorClass)
                .commit()
        }
    }

    fun snapshot(context: Context): Snapshot {
        val appContext = context.applicationContext
        val state = runCatching { withFileLock(appContext) { readState(appContext) } }
            .onFailure { recordAccessFailure(appContext, "snapshot_read", it) }
            .getOrDefault(State())
        val prefs = appContext.getSharedPreferences(FALLBACK_PREFS, Context.MODE_PRIVATE)
        return Snapshot(
            records = state.records.toList(),
            coalescedCount = state.coalescedCount,
            coalescedFirstAt = state.coalescedFirstAt,
            coalescedLastAt = state.coalescedLastAt,
            lastCoalescedFailureStage = state.lastCoalescedFailureStage,
            lastCoalescedErrorClass = state.lastCoalescedErrorClass,
            fallbackWriteFailureCount = prefs.getLong("write_failure_count", 0L),
            fallbackLastWriteFailureAt = prefs.getLong("last_write_failure_at", 0L)
                .takeIf { it > 0L },
            accessFailureCount = prefs.getLong(KEY_ACCESS_FAILURE_COUNT, 0L),
            lastAccessFailureAt = prefs.getLong(KEY_LAST_ACCESS_FAILURE_AT, 0L)
                .takeIf { it > 0L },
            lastAccessFailureOperation = prefs.getString(
                KEY_LAST_ACCESS_FAILURE_OPERATION,
                null
            ),
            lastAccessFailureClass = prefs.getString(KEY_LAST_ACCESS_FAILURE_CLASS, null)
        )
    }

    fun acknowledgeFallback(context: Context, acknowledgedCount: Long) {
        if (acknowledgedCount <= 0L) return
        val prefs = context.applicationContext.getSharedPreferences(
            FALLBACK_PREFS,
            Context.MODE_PRIVATE
        )
        val remaining = (prefs.getLong("write_failure_count", 0L) - acknowledgedCount)
            .coerceAtLeast(0L)
        prefs.edit().apply {
            putLong("write_failure_count", remaining)
            if (remaining == 0L) {
                remove("last_write_failure_at")
                remove("last_failure_stage")
                remove("last_error_class")
            }
        }.commit()
    }

    fun discardForPolicy(context: Context): Boolean {
        val appContext = context.applicationContext
        val fileCleared = runCatching {
            withFileLock(appContext) { atomicFile(appContext).delete() }
            true
        }.getOrDefault(false)
        val fallbackCleared = appContext.getSharedPreferences(
            FALLBACK_PREFS,
            Context.MODE_PRIVATE
        ).edit().clear().commit()
        return fileCleared && fallbackCleared
    }

    /** Reuses local diagnostic maintenance; no separate job or timer is created. */
    fun pruneBefore(context: Context, cutoffMillis: Long) {
        val appContext = context.applicationContext
        runCatching {
            withFileLock(appContext) {
                val state = readState(appContext)
                if (removeExpired(state, cutoffMillis)) writeState(appContext, state)
            }
        }.onFailure { recordAccessFailure(appContext, "retention", it) }
        val prefs = appContext.getSharedPreferences(FALLBACK_PREFS, Context.MODE_PRIVATE)
        val lastFailure = prefs.getLong("last_write_failure_at", 0L)
        val lastAccessFailure = prefs.getLong(KEY_LAST_ACCESS_FAILURE_AT, 0L)
        if (lastFailure in 1 until cutoffMillis || lastAccessFailure in 1 until cutoffMillis) {
            prefs.edit().apply {
                if (lastFailure in 1 until cutoffMillis) {
                    remove("write_failure_count")
                    remove("last_write_failure_at")
                    remove("last_failure_stage")
                    remove("last_error_class")
                }
                if (lastAccessFailure in 1 until cutoffMillis) {
                    remove(KEY_ACCESS_FAILURE_COUNT)
                    remove(KEY_LAST_ACCESS_FAILURE_AT)
                    remove(KEY_LAST_ACCESS_FAILURE_OPERATION)
                    remove(KEY_LAST_ACCESS_FAILURE_CLASS)
                }
            }.apply()
        }
    }

    internal fun removeExpired(state: State, cutoffMillis: Long): Boolean {
        var changed = state.records.removeAll { it.occurredAt < cutoffMillis }
        if (state.coalescedLastAt?.let { it < cutoffMillis } == true) {
            state.coalescedCount = 0L
            state.coalescedFirstAt = null
            state.coalescedLastAt = null
            state.lastCoalescedFailureStage = null
            state.lastCoalescedErrorClass = null
            changed = true
        }
        return changed
    }

    fun recover(context: Context, persist: (Record) -> Boolean, persistCoalesced: (State) -> Boolean) {
        val appContext = context.applicationContext
        if (recovering.get() == true) return
        recovering.set(true)
        try {
            val initialResult = runCatching {
                withFileLock(appContext) { readState(appContext) }
            }
            if (initialResult.isFailure) {
                val error = initialResult.exceptionOrNull() ?: return
                recordAccessFailure(appContext, "recovery_read", error)
                persist(
                    Record(
                        id = UUID.randomUUID().toString(),
                        occurredAt = System.currentTimeMillis(),
                        failureStage = "emergency_journal_recovery_read",
                        errorClass = safe(error.javaClass.name) ?: "unknown",
                        rootCauseClass = generateSequence(error) { current ->
                            current.cause?.takeUnless { it === current }
                        }.take(16).lastOrNull()?.javaClass?.name,
                        originalEventId = null,
                        originalCategory = "diagnostic_internal",
                        originalStage = "emergency_journal_recovery",
                        originalOutcome = "FAILED"
                    )
                )
                return
            }
            val initial = initialResult.getOrThrow()
            initial.records.forEach { record ->
                if (!persist(record)) return
                runCatching {
                    withFileLock(appContext) {
                        val current = readState(appContext)
                        current.records.removeAll { it.id == record.id }
                        writeState(appContext, current)
                    }
                }.getOrElse { return }
            }
            if (initial.coalescedCount > 0L && persistCoalesced(initial)) {
                runCatching {
                    withFileLock(appContext) {
                        val current = readState(appContext)
                        // Clear only the coalesced observations represented by this snapshot. Any
                        // later failures keep their remaining count and time range.
                        current.coalescedCount =
                            (current.coalescedCount - initial.coalescedCount).coerceAtLeast(0L)
                        if (current.coalescedCount == 0L) {
                            current.coalescedFirstAt = null
                            current.coalescedLastAt = null
                            current.lastCoalescedFailureStage = null
                            current.lastCoalescedErrorClass = null
                        }
                        writeState(appContext, current)
                    }
                }
            }
        } finally {
            recovering.remove()
        }
    }

    internal fun appendBounded(state: State, record: Record) {
        if (state.records.size < MAX_RECORDS) {
            state.records += record
            return
        }
        state.coalescedCount += 1L
        state.coalescedFirstAt = state.coalescedFirstAt ?: record.occurredAt
        state.coalescedLastAt = record.occurredAt
        state.lastCoalescedFailureStage = record.failureStage
        state.lastCoalescedErrorClass = record.errorClass
    }

    private fun recordAccessFailure(context: Context, operation: String, error: Throwable) {
        val prefs = context.applicationContext.getSharedPreferences(
            FALLBACK_PREFS,
            Context.MODE_PRIVATE
        )
        prefs.edit()
            .putLong(
                KEY_ACCESS_FAILURE_COUNT,
                prefs.getLong(KEY_ACCESS_FAILURE_COUNT, 0L) + 1L
            )
            .putLong(KEY_LAST_ACCESS_FAILURE_AT, System.currentTimeMillis())
            .putString(KEY_LAST_ACCESS_FAILURE_OPERATION, safe(operation))
            .putString(KEY_LAST_ACCESS_FAILURE_CLASS, safe(error.javaClass.name))
            .commit()
    }

    private fun readState(context: Context): State {
        val file = atomicFile(context)
        if (!file.baseFile.exists()) return State()
        return file.openRead().bufferedReader(StandardCharsets.UTF_8).use { reader ->
            gson.fromJson(reader, State::class.java) ?: State()
        }
    }

    private fun writeState(context: Context, state: State) {
        val file = atomicFile(context)
        val output = file.startWrite()
        try {
            output.write(gson.toJson(state).toByteArray(StandardCharsets.UTF_8))
            file.finishWrite(output)
        } catch (error: Throwable) {
            file.failWrite(output)
            throw error
        }
    }

    private fun atomicFile(context: Context): AtomicFile {
        val directory = File(context.filesDir, DIRECTORY).apply { mkdirs() }
        return AtomicFile(File(directory, FILE_NAME))
    }

    private inline fun <T> withFileLock(context: Context, block: () -> T): T {
        val directory = File(context.filesDir, DIRECTORY).apply { mkdirs() }
        return RandomAccessFile(File(directory, LOCK_FILE_NAME), "rw").use { lockFile ->
            lockFile.channel.lock().use { block() }
        }
    }

    private fun canonicalUuid(value: String?): String? = runCatching {
        UUID.fromString(value?.trim()).toString()
    }.getOrNull()

    private fun safe(value: String?): String? = value
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.take(MAX_SAFE_FIELD_LENGTH)
}
