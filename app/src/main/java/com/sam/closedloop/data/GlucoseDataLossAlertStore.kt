package com.sam.closedloop.data

import android.content.Context
import org.json.JSONObject

/** Runtime state for the independent missing/invalid glucose sound alert. */
data class GlucoseDataLossAlertState(
    val sourcePackage: String? = null,
    val monitoringStartedAt: Long = 0L,
    val incidentStartedAt: Long = 0L,
    val problemKind: String? = null,
    val lastEvaluatedAt: Long = 0L,
    val lastEvaluatedElapsed: Long = 0L,
    val lastSoundAttemptAt: Long = 0L,
    val alertedAt: Long = 0L
)

object GlucoseDataLossAlertStore {
    private const val STATE_RUNTIME = "glucose_data_loss_alert.runtime"

    fun state(context: Context): GlucoseDataLossAlertState =
        BridgeStateStore.getString(context, STATE_RUNTIME)?.toStateOrNull(context)
            ?: GlucoseDataLossAlertState()

    fun save(context: Context, state: GlucoseDataLossAlertState) {
        BridgeStateStore.putString(context, STATE_RUNTIME, state.toJson())
    }

    fun clear(context: Context) {
        BridgeStateStore.remove(context, STATE_RUNTIME)
    }

    private fun GlucoseDataLossAlertState.toJson(): String = JSONObject()
        .put("sourcePackage", sourcePackage)
        .put("monitoringStartedAt", monitoringStartedAt)
        .put("incidentStartedAt", incidentStartedAt)
        .put("problemKind", problemKind)
        .put("lastEvaluatedAt", lastEvaluatedAt)
        .put("lastEvaluatedElapsed", lastEvaluatedElapsed)
        .put("lastSoundAttemptAt", lastSoundAttemptAt)
        .put("alertedAt", alertedAt)
        .toString()

    private fun String.toStateOrNull(context: Context): GlucoseDataLossAlertState? = runCatching {
        val json = JSONObject(this)
        GlucoseDataLossAlertState(
            sourcePackage = json.nullableString("sourcePackage"),
            monitoringStartedAt = json.optLong("monitoringStartedAt", 0L),
            incidentStartedAt = json.optLong("incidentStartedAt", 0L),
            problemKind = json.nullableString("problemKind"),
            lastEvaluatedAt = json.optLong("lastEvaluatedAt", 0L),
            lastEvaluatedElapsed = json.optLong("lastEvaluatedElapsed", 0L),
            lastSoundAttemptAt = json.optLong("lastSoundAttemptAt", 0L),
            alertedAt = json.optLong("alertedAt", 0L)
        )
    }.getOrElse { error ->
        BridgeEventStore.recordSubsystemFailureThrottled(
            context = context,
            subsystem = "glucose_data_loss_alert_state",
            operation = "decode",
            error = error,
            safeDetails = mapOf("payloadIncluded" to false)
        )
        null
    }

    private fun JSONObject.nullableString(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).trim().takeIf(String::isNotBlank)
}
