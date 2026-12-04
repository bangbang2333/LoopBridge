package com.sam.closedloop.notification

import android.content.Context
import androidx.core.content.edit
import com.sam.closedloop.data.BridgeEventStore
import com.sam.closedloop.data.BridgeStateStore
import com.sam.closedloop.data.GlucoseMeasurement
import com.sam.closedloop.data.GlucoseSourceStore
import org.json.JSONObject

object GlucoseNotificationStore {
    private const val PREFS = "glucose_notifications"
    private const val KEY_LATEST = "latest"
    private const val STATE_KEY_LATEST = "glucose.latest"

    enum class SaveResult {
        SAVED_NEWER,
        UPDATED_SAME_MEASUREMENT,
        REJECTED_OLDER,
        STORAGE_FAILED
    }

    private sealed interface ExistingRead {
        data class Value(val notification: GlucoseNotification) : ExistingRead
        data object Missing : ExistingRead
        data object Failure : ExistingRead
    }

    @Synchronized
    fun saveIfNotOlder(context: Context, notification: GlucoseNotification): SaveResult {
        val incomingMeasuredAt = com.sam.closedloop.data.GlucoseMeasurement
            .measuredAtMillis(notification)
        val existing = when (val read = readExistingForSave(context, notification.sourcePackage)) {
            is ExistingRead.Value -> read.notification
            ExistingRead.Missing -> null
            ExistingRead.Failure -> return SaveResult.STORAGE_FAILED
        }
        val existingMeasuredAt = existing?.let(
            com.sam.closedloop.data.GlucoseMeasurement::measuredAtMillis
        )
        val decision = GlucoseLatestPolicy.decide(existingMeasuredAt, incomingMeasuredAt)
        if (decision == GlucoseLatestPolicy.Decision.REJECT_OLDER) {
            return SaveResult.REJECTED_OLDER
        }
        val encoded = encode(notification)
        val committed = BridgeStateStore.putAll(
            context,
            mapOf(
                sourceStateKey(notification.sourcePackage) to encoded,
                STATE_KEY_LATEST to encoded
            )
        )
        if (!committed) return SaveResult.STORAGE_FAILED
        // Keep the old value during migration and as a best-effort fallback for older builds.
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
                putString(KEY_LATEST, encoded)
            }
        }.onFailure { error ->
            BridgeEventStore.recordSubsystemFailureThrottled(
                context = context.applicationContext,
                subsystem = "latest_glucose_notification",
                operation = "legacy_mirror",
                error = error,
                safeDetails = mapOf(
                    "canonicalStatePersisted" to true,
                    "glucoseContentIncluded" to false
                )
            )
        }
        return when (decision) {
            GlucoseLatestPolicy.Decision.SAVE_NEWER -> SaveResult.SAVED_NEWER
            GlucoseLatestPolicy.Decision.UPDATE_SAME_MEASUREMENT ->
                SaveResult.UPDATED_SAME_MEASUREMENT
            GlucoseLatestPolicy.Decision.REJECT_OLDER -> SaveResult.REJECTED_OLDER
        }
    }

    /**
     * The overwrite guard must fail closed when the cross-process authority is unreadable.
     * Treating a read failure as a first measurement could overwrite a newer durable value.
     */
    private fun readExistingForSave(context: Context, sourcePackage: String): ExistingRead {
        val sourceRead = BridgeStateStore.readStringResult(
            context,
            sourceStateKey(sourcePackage)
        )
        when (sourceRead) {
            is BridgeStateStore.ReadResult.Value -> {
                val decoded = decode(context, sourceRead.value, "source_latest_for_save")
                    ?: return ExistingRead.Failure
                return if (decoded.sourcePackage == sourcePackage) {
                    ExistingRead.Value(decoded)
                } else {
                    ExistingRead.Failure
                }
            }
            BridgeStateStore.ReadResult.Failure -> return ExistingRead.Failure
            BridgeStateStore.ReadResult.Missing -> Unit
        }

        // During migration a source-specific row may legitimately be absent. The global row is
        // still authoritative if it belongs to this source; its read failure remains fatal.
        when (val globalRead = BridgeStateStore.readStringResult(context, STATE_KEY_LATEST)) {
            is BridgeStateStore.ReadResult.Value -> {
                val decoded = decode(context, globalRead.value, "global_latest_for_save")
                    ?: return ExistingRead.Failure
                return if (decoded.sourcePackage == sourcePackage) {
                    ExistingRead.Value(decoded)
                } else {
                    ExistingRead.Missing
                }
            }
            BridgeStateStore.ReadResult.Failure -> return ExistingRead.Failure
            BridgeStateStore.ReadResult.Missing -> Unit
        }

        val legacyRaw = runCatching {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_LATEST, null)
        }.getOrElse { return ExistingRead.Failure } ?: return ExistingRead.Missing
        val legacy = decode(context, legacyRaw, "legacy_latest_for_save")
            ?: return ExistingRead.Failure
        return if (legacy.sourcePackage == sourcePackage) {
            ExistingRead.Value(legacy)
        } else {
            ExistingRead.Missing
        }
    }

    fun getLatest(context: Context): GlucoseNotification? {
        return getLatest(context, GlucoseSourceStore.selectedPackage(context))
    }

    /** Cached latest is retained for ordering; realtime surfaces must recheck its measurement age. */
    fun getLatestRealtime(
        context: Context,
        sourcePackage: String = GlucoseSourceStore.selectedPackage(context),
        nowMillis: Long = System.currentTimeMillis()
    ): GlucoseNotification? = realtimeReading(getLatest(context, sourcePackage), nowMillis)

    internal fun realtimeReading(
        notification: GlucoseNotification?,
        nowMillis: Long
    ): GlucoseNotification? = notification?.takeIf {
        GlucoseMeasurement.valueMmolL(it) != null &&
            ParsedGlucoseValidator.validate(
                rawValueMmolL = GlucoseMeasurement.rawValueMmolL(it),
                measuredAtMillis = GlucoseMeasurement.measuredAtMillis(it),
                observedAtMillis = nowMillis
            ).accepted
    }

    fun getLatest(context: Context, sourcePackage: String): GlucoseNotification? {
        if (sourcePackage.isBlank()) return null
        BridgeStateStore.getString(context, sourceStateKey(sourcePackage))
            ?.let { decode(context, it, "source_latest") }
            ?.takeIf { it.sourcePackage == sourcePackage }
            ?.let { return it }

        // Older builds kept one global latest value. Only migrate it when it belongs to the
        // requested source, otherwise switching sources could briefly display the wrong sensor.
        val legacyRaw = BridgeStateStore.getStringWithLegacy(
            context, STATE_KEY_LATEST, PREFS, KEY_LATEST
        ) ?: return null
        return decode(context, legacyRaw, "legacy_latest")
            ?.takeIf { it.sourcePackage == sourcePackage }
            ?.also { BridgeStateStore.putString(context, sourceStateKey(sourcePackage), legacyRaw) }
    }

    private fun sourceStateKey(sourcePackage: String): String =
        "$STATE_KEY_LATEST.${sourcePackage.replace('.', '_')}"

    private fun encode(notification: GlucoseNotification): String {
        return JSONObject().apply {
            put("rawTitle", notification.rawTitle)
            put("rawText", notification.rawText)
            put("valueText", notification.valueText)
            put("arrowText", notification.arrowText)
            put("glucoseTimeText", notification.glucoseTimeText)
            put("sourcePackage", notification.sourcePackage)
            put("postTimeMillis", notification.postTimeMillis)
            put("readAtMillis", notification.readAtMillis)
            put("correctionApplied", notification.correctionApplied)
            put("correctionOffsetMmolL", notification.correctionOffsetMmolL)
        }.toString()
    }

    private fun decode(context: Context, raw: String, storageSlot: String): GlucoseNotification? {
        return runCatching {
            val obj = JSONObject(raw)
            GlucoseNotification(
                rawTitle = obj.optString("rawTitle").takeUnless { it == "null" },
                rawText = obj.optString("rawText").takeUnless { it == "null" },
                valueText = obj.optString("valueText"),
                arrowText = obj.optString("arrowText").takeUnless { it == "null" },
                glucoseTimeText = obj.optString("glucoseTimeText").takeUnless { it == "null" },
                sourcePackage = obj.optString("sourcePackage"),
                postTimeMillis = obj.optLong("postTimeMillis"),
                readAtMillis = obj.optLong("readAtMillis"),
                correctionApplied = obj.optBoolean("correctionApplied", false),
                correctionOffsetMmolL = obj.optDouble("correctionOffsetMmolL", 0.0)
            )
        }.onFailure { error ->
            BridgeEventStore.recordSubsystemFailureThrottled(
                context = context.applicationContext,
                subsystem = "latest_glucose_notification",
                operation = "decode_$storageSlot",
                error = error,
                safeDetails = mapOf(
                    "storedUtf8Length" to raw.toByteArray(Charsets.UTF_8).size,
                    "glucoseContentIncluded" to false
                )
            )
        }.getOrNull()
    }
}
