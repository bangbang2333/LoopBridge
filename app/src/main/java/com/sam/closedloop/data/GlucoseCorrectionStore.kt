package com.sam.closedloop.data

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject

data class GlucoseCorrectionConfig(
    val enabled: Boolean = false,
    val offsetMmolL: Double = 0.0,
    val updatedAtMillis: Long = 0L,
    val grantFingerprint: String = ""
) {
    fun isEnabled(): Boolean = enabled && offsetMmolL != 0.0
}

/** Device-local, source-specific correction settings. */
object GlucoseCorrectionStore {
    const val MIN_OFFSET_MMOL_L = -2.0
    const val MAX_OFFSET_MMOL_L = 2.0
    const val STEP_MMOL_L = 0.1

    const val PREFS = "glucose_correction"
    private const val STATE_PREFIX = "glucose_correction_config:"

    fun configFor(context: Context, sourcePackage: String): GlucoseCorrectionConfig {
        val key = sourcePackage.toPreferenceKey()
        BridgeStateStore.getString(context, stateKey(key))
            ?.toConfigOrNull(context, sourcePackage)
            ?.let { return it }

        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).run {
            val legacy = GlucoseCorrectionConfig(
                enabled = getBoolean("${key}_enabled", false),
                offsetMmolL = getFloat("${key}_offset", 0f).toDouble().roundedToGlucoseTenth(),
                updatedAtMillis = getLong("${key}_updated_at", 0L),
                grantFingerprint = getString("${key}_grant_fingerprint", "").orEmpty()
            )
            if (contains("${key}_enabled") || contains("${key}_offset") || contains("${key}_updated_at")) {
                BridgeStateStore.putString(context, stateKey(key), legacy.toJson())
            }
            legacy
        }
    }

    fun save(
        context: Context,
        sourcePackage: String,
        enabled: Boolean,
        offsetMmolL: Double
    ): GlucoseCorrectionConfig {
        val normalizedOffset = offsetMmolL
            .coerceIn(MIN_OFFSET_MMOL_L, MAX_OFFSET_MMOL_L)
            .roundedToGlucoseTenth()
        val normalizedEnabled = enabled && normalizedOffset != 0.0
        val updatedAt = System.currentTimeMillis()
        val key = sourcePackage.toPreferenceKey()
        val config = GlucoseCorrectionConfig(
            normalizedEnabled,
            normalizedOffset,
            updatedAt,
            ""
        )

        check(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean("${key}_enabled", normalizedEnabled)
                .putFloat("${key}_offset", normalizedOffset.toFloat())
                .putLong("${key}_updated_at", updatedAt)
                .putString("${key}_grant_fingerprint", "")
                .commit()
        ) { "glucose correction preferences commit failed" }
        BridgeStateStore.putString(context, stateKey(key), config.toJson())
        return config
    }

    private fun stateKey(sourceKey: String): String = "$STATE_PREFIX$sourceKey"

    private fun GlucoseCorrectionConfig.toJson(): String = JSONObject()
        .put("enabled", enabled)
        .put("offsetMmolL", offsetMmolL)
        .put("updatedAtMillis", updatedAtMillis)
        .put("grantFingerprint", grantFingerprint)
        .toString()

    private fun String.toConfigOrNull(
        context: Context,
        sourcePackage: String
    ): GlucoseCorrectionConfig? = runCatching {
        val json = JSONObject(this)
        val offset = json.optDouble("offsetMmolL", 0.0)
            .coerceIn(MIN_OFFSET_MMOL_L, MAX_OFFSET_MMOL_L)
            .roundedToGlucoseTenth()
        GlucoseCorrectionConfig(
            enabled = json.optBoolean("enabled", false) && offset != 0.0,
            offsetMmolL = offset,
            updatedAtMillis = json.optLong("updatedAtMillis", 0L),
            grantFingerprint = json.optString("grantFingerprint")
        )
    }.getOrElse { error ->
        BridgeEventStore.recordSubsystemFailureThrottled(
            context = context,
            subsystem = "glucose_correction_config",
            operation = "decode",
            error = error,
            safeDetails = mapOf(
                "sourcePackage" to sourcePackage.take(160),
                "payloadIncluded" to false,
                "grantFingerprintIncluded" to false
            )
        )
        null
    }

    private fun String.toPreferenceKey(): String = replace(Regex("[^A-Za-z0-9_]"), "_")
}
