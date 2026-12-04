package com.sam.closedloop.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

enum class TrendUserEventKind {
    SOURCE_SWITCH,
    CORRECTION
}

data class TrendUserEvent(
    val id: String,
    val kind: TrendUserEventKind,
    val occurredAtMillis: Long,
    val previousValue: String,
    val currentValue: String
)

/**
 * A deliberately small, device-local history of actions confirmed by the user.
 * Runtime health, listener and diagnostic events never enter this store.
 */
object TrendUserEventStore {
    private const val PREFS = "trend_user_events"
    private const val KEY_EVENTS = "confirmed_events_v1"
    private const val RETENTION_MILLIS = 7L * 24L * 60L * 60L * 1_000L
    private const val MAX_EVENTS = 64
    private val lock = Any()

    fun recordSourceSwitch(
        context: Context,
        previousSourceName: String,
        currentSourceName: String,
        occurredAtMillis: Long = System.currentTimeMillis()
    ) {
        if (previousSourceName == currentSourceName) return
        append(
            context,
            TrendUserEvent(
                id = UUID.randomUUID().toString(),
                kind = TrendUserEventKind.SOURCE_SWITCH,
                occurredAtMillis = occurredAtMillis,
                previousValue = previousSourceName,
                currentValue = currentSourceName
            )
        )
    }

    fun recordCorrectionChange(
        context: Context,
        previousEnabled: Boolean,
        previousOffsetMmolL: Double,
        currentEnabled: Boolean,
        currentOffsetMmolL: Double,
        occurredAtMillis: Long = System.currentTimeMillis()
    ) {
        val previous = correctionLabel(previousEnabled, previousOffsetMmolL)
        val current = correctionLabel(currentEnabled, currentOffsetMmolL)
        if (previous == current) return
        append(
            context,
            TrendUserEvent(
                id = UUID.randomUUID().toString(),
                kind = TrendUserEventKind.CORRECTION,
                occurredAtMillis = occurredAtMillis,
                previousValue = previous,
                currentValue = current
            )
        )
    }

    fun eventsBetween(context: Context, fromMillis: Long, toMillis: Long): List<TrendUserEvent> =
        synchronized(lock) {
            read(context).filter { it.occurredAtMillis in fromMillis..toMillis }
        }

    internal fun correctionLabel(enabled: Boolean, offsetMmolL: Double): String {
        val normalized = (offsetMmolL * 10.0).roundToInt() / 10.0
        return if (!enabled || normalized == 0.0) {
            "已关闭"
        } else {
            String.format(Locale.US, "%+.1f mmol/L", normalized)
        }
    }

    private fun append(context: Context, event: TrendUserEvent) = synchronized(lock) {
        val cutoff = event.occurredAtMillis - RETENTION_MILLIS
        val retained = (read(context).filter { it.occurredAtMillis >= cutoff } + event)
            .sortedBy { it.occurredAtMillis }
            .takeLast(MAX_EVENTS)
        val array = JSONArray()
        retained.forEach { stored -> array.put(stored.toJson()) }
        val committed = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_EVENTS, array.toString())
            .commit()
        if (!committed) {
            BridgeEventStore.recordSubsystemFailureThrottled(
                context = context.applicationContext,
                subsystem = "trend_user_events",
                operation = "persist_confirmed_event",
                error = IllegalStateException("SharedPreferences commit returned false"),
                safeDetails = mapOf("eventCount" to retained.size, "eventContentIncluded" to false)
            )
        }
    }

    private fun read(context: Context): List<TrendUserEvent> {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_EVENTS, null)
            ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            val decoded = buildList {
                repeat(array.length()) { index ->
                    array.optJSONObject(index)?.toEventOrNull()?.let(::add)
                }
            }.sortedBy { it.occurredAtMillis }
            val skipped = array.length() - decoded.size
            if (skipped > 0) {
                BridgeEventStore.recordDetailedThrottled(
                    context = context.applicationContext,
                    category = "local_state",
                    throttleKey = "trend_user_events_skipped",
                    stage = "decode_confirmed_events",
                    outcome = "PARTIAL",
                    summary = "部分已确认趋势事件无法解析",
                    details = mapOf(
                        "storedCount" to array.length(),
                        "decodedCount" to decoded.size,
                        "skippedCount" to skipped,
                        "storedContentIncluded" to false
                    ),
                    minIntervalMillis = 30 * 60_000L
                )
            }
            decoded
        }.onFailure { error ->
            BridgeEventStore.recordSubsystemFailureThrottled(
                context = context.applicationContext,
                subsystem = "trend_user_events",
                operation = "decode_confirmed_events",
                error = error,
                safeDetails = mapOf(
                    "storedUtf8Length" to raw.toByteArray(Charsets.UTF_8).size,
                    "storedContentIncluded" to false
                )
            )
        }.getOrDefault(emptyList())
    }

    private fun TrendUserEvent.toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("kind", kind.name)
        .put("occurredAtMillis", occurredAtMillis)
        .put("previousValue", previousValue)
        .put("currentValue", currentValue)

    private fun JSONObject.toEventOrNull(): TrendUserEvent? = runCatching {
        val kind = TrendUserEventKind.valueOf(getString("kind"))
        TrendUserEvent(
            id = getString("id"),
            kind = kind,
            occurredAtMillis = getLong("occurredAtMillis"),
            previousValue = getString("previousValue"),
            currentValue = getString("currentValue")
        )
    }.getOrNull()
}
