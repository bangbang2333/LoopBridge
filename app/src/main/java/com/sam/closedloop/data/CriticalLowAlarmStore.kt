package com.sam.closedloop.data

import android.content.Context
import org.json.JSONObject

data class CriticalLowAlarmState(
    val active: Boolean = false,
    val acknowledged: Boolean = false,
    val triggeredAt: Long = 0L,
    val acknowledgedAt: Long = 0L,
    val lastMeasurementAt: Long = 0L,
    val lastValueMmolL: Double? = null
)

/** Cross-process state for the non-configurable severe-low safety alarm. */
object CriticalLowAlarmStore {
    private const val STATE_RUNTIME = "critical_low_alarm.runtime"

    fun state(context: Context): CriticalLowAlarmState =
        BridgeStateStore.getString(context, STATE_RUNTIME)?.toStateOrNull(context)
            ?: CriticalLowAlarmState()

    fun save(context: Context, state: CriticalLowAlarmState) {
        BridgeStateStore.putString(context, STATE_RUNTIME, state.toJson())
    }

    fun clear(context: Context) = save(context, CriticalLowAlarmState())

    private fun CriticalLowAlarmState.toJson() = JSONObject()
        .put("active", active)
        .put("acknowledged", acknowledged)
        .put("triggeredAt", triggeredAt)
        .put("acknowledgedAt", acknowledgedAt)
        .put("lastMeasurementAt", lastMeasurementAt)
        .put("lastValueMmolL", lastValueMmolL)
        .toString()

    private fun String.toStateOrNull(context: Context) = runCatching {
        val json = JSONObject(this)
        CriticalLowAlarmState(
            active = json.optBoolean("active", false),
            acknowledged = json.optBoolean("acknowledged", false),
            triggeredAt = json.optLong("triggeredAt", 0L),
            acknowledgedAt = json.optLong("acknowledgedAt", 0L),
            lastMeasurementAt = json.optLong("lastMeasurementAt", 0L),
            lastValueMmolL = if (json.isNull("lastValueMmolL")) {
                null
            } else {
                json.optDouble("lastValueMmolL")
            }
        )
    }.getOrElse { error ->
        BridgeEventStore.recordSubsystemFailureThrottled(
            context = context,
            subsystem = "critical_low_alarm_state",
            operation = "decode",
            error = error,
            safeDetails = mapOf("payloadIncluded" to false)
        )
        null
    }
}
