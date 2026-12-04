package com.sam.closedloop.data

import android.content.Context
import org.json.JSONObject

const val BUILT_IN_LOW_ALERT_SOUND_URI =
    "android.resource://com.sam.closedloop/raw/glucose_alert_low_default"
const val BUILT_IN_LOW_ALERT_SOUND_TITLE = "梁博 - 私奔"
const val BUILT_IN_HIGH_ALERT_SOUND_URI =
    "android.resource://com.sam.closedloop/raw/glucose_alert_high_default"
const val BUILT_IN_HIGH_ALERT_SOUND_TITLE = "消逝的光芒"
val GLUCOSE_DATA_LOSS_ALERT_DELAY_OPTIONS = listOf(20, 25, 30)

data class GlucoseAlertConfig(
    val enabled: Boolean = true,
    val lowMmolL: Double = 3.9,
    val highMmolL: Double = 13.9,
    val repeatMinutes: Int = 15,
    val dataLossAlertEnabled: Boolean = true,
    val dataLossAlertDelayMinutes: Int = 20,
    val forceAlarmSound: Boolean = false,
    val quietHoursEnabled: Boolean = false,
    val quietStartMinutes: Int = 22 * 60,
    val quietEndMinutes: Int = 7 * 60,
    val lowSoundUri: String? = BUILT_IN_LOW_ALERT_SOUND_URI,
    val lowSoundTitle: String? = BUILT_IN_LOW_ALERT_SOUND_TITLE,
    val highSoundUri: String? = BUILT_IN_HIGH_ALERT_SOUND_URI,
    val highSoundTitle: String? = BUILT_IN_HIGH_ALERT_SOUND_TITLE
)

enum class GlucoseAlertZone { NORMAL, LOW, HIGH }

data class GlucoseAlertState(
    val zone: GlucoseAlertZone = GlucoseAlertZone.NORMAL,
    val lastMeasurementAt: Long = 0L,
    val lastAlertAt: Long = 0L,
    val alarmSoundUntil: Long = 0L,
    val warningAnimationUntil: Long = 0L,
    val lastValueMmolL: Double? = null
)

/** Cross-process configuration and state for critical glucose alarms. */
object GlucoseAlertStore {
    private const val STATE_CONFIG = "glucose_alert.config"
    private const val STATE_RUNTIME = "glucose_alert.runtime"

    fun config(context: Context): GlucoseAlertConfig =
        BridgeStateStore.getString(context, STATE_CONFIG)?.toConfigOrNull(context)
            ?: GlucoseAlertConfig()

    fun saveConfig(context: Context, config: GlucoseAlertConfig): Boolean {
        val normalized = config.copy(
            lowMmolL = config.lowMmolL.coerceIn(2.0, 10.0),
            highMmolL = config.highMmolL.coerceIn(4.0, 25.0),
            repeatMinutes = config.repeatMinutes.coerceIn(5, 60),
            dataLossAlertDelayMinutes = normalizeDataLossAlertDelay(
                config.dataLossAlertDelayMinutes
            ),
            quietStartMinutes = config.quietStartMinutes.coerceIn(0, 1439),
            quietEndMinutes = config.quietEndMinutes.coerceIn(0, 1439)
        )
        if (normalized.lowMmolL >= normalized.highMmolL) return false
        if (normalized.quietHoursEnabled &&
            normalized.quietStartMinutes == normalized.quietEndMinutes
        ) return false
        BridgeStateStore.putString(context, STATE_CONFIG, normalized.toJson())
        // Editing thresholds, sounds, quiet hours, or the repeat interval must not turn an
        // already abnormal zone into a new entry on the next CGM reading. Only disabling the
        // configurable ordinary alarm clears its runtime state.
        if (shouldClearRuntimeStateAfterConfigSave(normalized)) {
            saveState(context, GlucoseAlertState())
        }
        return true
    }

    fun state(context: Context): GlucoseAlertState =
        BridgeStateStore.getString(context, STATE_RUNTIME)?.toStateOrNull(context)
            ?: GlucoseAlertState()

    fun saveState(context: Context, state: GlucoseAlertState) {
        BridgeStateStore.putString(context, STATE_RUNTIME, state.toJson())
    }

    private fun GlucoseAlertConfig.toJson() = JSONObject()
        .put("enabled", enabled)
        .put("lowMmolL", lowMmolL)
        .put("highMmolL", highMmolL)
        .put("repeatMinutes", repeatMinutes)
        .put("dataLossAlertEnabled", dataLossAlertEnabled)
        .put("dataLossAlertDelayMinutes", dataLossAlertDelayMinutes)
        .put("forceAlarmSound", forceAlarmSound)
        .put("quietHoursEnabled", quietHoursEnabled)
        .put("quietStartMinutes", quietStartMinutes)
        .put("quietEndMinutes", quietEndMinutes)
        .put("lowSoundUri", lowSoundUri)
        .put("lowSoundTitle", lowSoundTitle)
        .put("highSoundUri", highSoundUri)
        .put("highSoundTitle", highSoundTitle)
        .toString()

    private fun String.toConfigOrNull(context: Context) = runCatching {
        val json = JSONObject(this)
        val lowSoundWasNeverConfigured = !json.has("lowSoundUri")
        val highSoundWasNeverConfigured = !json.has("highSoundUri")
        val config = GlucoseAlertConfig(
            enabled = json.optBoolean("enabled", true),
            lowMmolL = json.optDouble("lowMmolL", 3.9).coerceIn(2.0, 10.0),
            highMmolL = json.optDouble("highMmolL", 13.9).coerceIn(4.0, 25.0),
            repeatMinutes = json.optInt("repeatMinutes", 15).coerceIn(5, 60),
            dataLossAlertEnabled = json.optBoolean("dataLossAlertEnabled", true),
            dataLossAlertDelayMinutes = normalizeDataLossAlertDelay(
                json.optInt("dataLossAlertDelayMinutes", 20)
            ),
            forceAlarmSound = json.optBoolean("forceAlarmSound", false),
            quietHoursEnabled = json.optBoolean("quietHoursEnabled", false),
            quietStartMinutes = json.optInt("quietStartMinutes", 22 * 60).coerceIn(0, 1439),
            quietEndMinutes = json.optInt("quietEndMinutes", 7 * 60).coerceIn(0, 1439),
            lowSoundUri = if (lowSoundWasNeverConfigured) {
                BUILT_IN_LOW_ALERT_SOUND_URI
            } else {
                json.nullableString("lowSoundUri")
            },
            lowSoundTitle = when {
                json.has("lowSoundTitle") -> json.nullableString("lowSoundTitle")
                lowSoundWasNeverConfigured -> BUILT_IN_LOW_ALERT_SOUND_TITLE
                else -> null
            },
            highSoundUri = if (highSoundWasNeverConfigured) {
                BUILT_IN_HIGH_ALERT_SOUND_URI
            } else {
                json.nullableString("highSoundUri")
            },
            highSoundTitle = when {
                json.has("highSoundTitle") -> json.nullableString("highSoundTitle")
                highSoundWasNeverConfigured -> BUILT_IN_HIGH_ALERT_SOUND_TITLE
                else -> null
            }
        )
        check(config.lowMmolL < config.highMmolL) { "invalid alert threshold ordering" }
        config
    }.getOrElse { error ->
        BridgeEventStore.recordSubsystemFailureThrottled(
            context = context,
            subsystem = "glucose_alert_config",
            operation = "decode",
            error = error,
            safeDetails = mapOf("payloadIncluded" to false)
        )
        null
    }

    private fun JSONObject.nullableString(key: String): String? =
        if (isNull(key)) null else optString(key).trim().takeIf { it.isNotBlank() }

    private fun GlucoseAlertState.toJson() = JSONObject()
        .put("zone", zone.name)
        .put("lastMeasurementAt", lastMeasurementAt)
        .put("lastAlertAt", lastAlertAt)
        .put("alarmSoundUntil", alarmSoundUntil)
        .put("warningAnimationUntil", warningAnimationUntil)
        .put("lastValueMmolL", lastValueMmolL)
        .toString()

    private fun String.toStateOrNull(context: Context) = runCatching {
        val json = JSONObject(this)
        GlucoseAlertState(
            zone = GlucoseAlertZone.valueOf(
                json.optString("zone", GlucoseAlertZone.NORMAL.name)
            ),
            lastMeasurementAt = json.optLong("lastMeasurementAt", 0L),
            lastAlertAt = json.optLong("lastAlertAt", 0L),
            alarmSoundUntil = json.optLong("alarmSoundUntil", 0L),
            warningAnimationUntil = json.optLong("warningAnimationUntil", 0L),
            lastValueMmolL = if (json.isNull("lastValueMmolL")) null else json.optDouble("lastValueMmolL")
        )
    }.getOrElse { error ->
        BridgeEventStore.recordSubsystemFailureThrottled(
            context = context,
            subsystem = "glucose_alert_state",
            operation = "decode",
            error = error,
            safeDetails = mapOf("payloadIncluded" to false)
        )
        null
    }
}

internal fun shouldClearRuntimeStateAfterConfigSave(config: GlucoseAlertConfig): Boolean =
    !config.enabled

internal fun normalizeDataLossAlertDelay(minutes: Int): Int =
    minutes.takeIf { it in GLUCOSE_DATA_LOSS_ALERT_DELAY_OPTIONS } ?: 20
