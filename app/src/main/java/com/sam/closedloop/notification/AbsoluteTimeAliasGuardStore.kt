package com.sam.closedloop.notification

import android.content.Context
import com.sam.closedloop.data.BridgeStateStore
import com.sam.closedloop.data.GlucoseSourceStore
import org.json.JSONObject
import java.security.MessageDigest

/** Persists only a SHA-256 measurement identity and timing metadata, never notification text. */
internal object AbsoluteTimeAliasGuardStore {
    internal data class Assessment(
        val outcome: String,
        val hold: Boolean,
        val stateCommitted: Boolean,
        val longGapMillis: Long? = null,
        val confirmationAdvanceMillis: Long? = null
    )

    internal fun assess(
        context: Context,
        sourcePackage: String,
        notificationKey: String,
        measurementTimeText: String?,
        measurementTimeKind: AbsoluteTimeAliasPolicy.MeasurementTimeKind,
        inferredMeasuredAtMillis: Long,
        observedAtMillis: Long,
        previousCanonicalMeasuredAtMillis: Long?,
        connectionGeneration: Long,
        rawValueMmolL: Double,
        trend: String?
    ): Assessment {
        val key = stateKey(sourcePackage)
        val inferredMeasurementMinute = measurementIdentityMinute(
            sourcePackage = sourcePackage,
            measurementTimeKind = measurementTimeKind,
            inferredMeasuredAtMillis = inferredMeasuredAtMillis
        )
        val token = measurementTokenSha256(
            sourcePackage = sourcePackage,
            measurementTimeText = measurementTimeText,
            rawValueMmolL = rawValueMmolL,
            trend = trend,
            inferredMeasurementMinute = inferredMeasurementMinute
        )
        val notificationKeyHash = sha256(notificationKey)
        val input = AbsoluteTimeAliasPolicy.Input(
            measurementTimeKind = measurementTimeKind,
            measurementTokenSha256 = token,
            notificationKeySha256 = notificationKeyHash,
            inferredMeasuredAtMillis = inferredMeasuredAtMillis,
            observedAtMillis = observedAtMillis,
            previousCanonicalMeasuredAtMillis = previousCanonicalMeasuredAtMillis,
            connectionGeneration = connectionGeneration,
            minimumConfirmationObservationSeparationMillis =
                minimumConfirmationObservationSeparationMillis(
                    sourcePackage,
                    measurementTimeKind
                )
        )
        val read = BridgeStateStore.readStringResult(context, key)
        if (read == BridgeStateStore.ReadResult.Failure) {
            val withoutBaseline = AbsoluteTimeAliasPolicy.decide(input, baseline = null)
            return if (withoutBaseline.hold) {
                stateFailure("HOLD_STATE_READ_FAILED")
            } else {
                withoutBaseline.toAssessment(stateCommitted = true)
            }
        }
        val rawBaseline = (read as? BridgeStateStore.ReadResult.Value)?.value
        val decodedBaseline = rawBaseline?.let(::decode)
        val corruptBaseline = rawBaseline != null && decodedBaseline == null
        val decision = AbsoluteTimeAliasPolicy.decide(
            input = input,
            baseline = decodedBaseline
        )
        // A malformed row must never permanently brick a source. Replace it with the current
        // long-gap baseline, or clear it when this candidate does not require the guard.
        val stateMutationRequired = corruptBaseline || decision.nextBaseline != decodedBaseline
        if (!stateMutationRequired) {
            return decision.toAssessment(stateCommitted = true)
        }
        val updatedRaw = decision.nextBaseline?.let(::encode)
        return when (
            BridgeStateStore.compareAndSetString(
                context = context,
                key = key,
                expectedValue = rawBaseline,
                updatedValue = updatedRaw
            )
        ) {
            BridgeStateStore.CompareAndSetResult.UPDATED ->
                decision.toAssessment(stateCommitted = true)
            BridgeStateStore.CompareAndSetResult.MISMATCH ->
                stateFailure("HOLD_STATE_CHANGED_CONCURRENTLY")
            BridgeStateStore.CompareAndSetResult.FAILED ->
                stateFailure("HOLD_STATE_COMMIT_FAILED")
        }
    }

    internal fun measurementTokenSha256(
        sourcePackage: String,
        measurementTimeText: String?,
        rawValueMmolL: Double,
        trend: String?,
        inferredMeasurementMinute: Long? = null
    ): String {
        val identity = buildString {
            append(if (inferredMeasurementMinute == null) "v1\u001f" else "v2\u001f")
            append(sourcePackage)
            append('\u001f').append(measurementTimeText.orEmpty().trim())
            append('\u001f').append(java.lang.Double.doubleToLongBits(rawValueMmolL))
            append('\u001f').append(trend.orEmpty())
            inferredMeasurementMinute?.let { append('\u001f').append(it) }
        }
        return sha256(identity)
    }

    internal fun measurementIdentityMinute(
        sourcePackage: String,
        measurementTimeKind: AbsoluteTimeAliasPolicy.MeasurementTimeKind,
        inferredMeasuredAtMillis: Long
    ): Long? = if (
        // AidexX (the second-generation MicroTech source) publishes a real reading every minute,
        // even when its relative-time label, value and trend are unchanged. The first-generation
        // MicroTech package remains on its existing five-minute behavior.
        sourcePackage == GlucoseSourceStore.MICROTECH_PACKAGE &&
        measurementTimeKind == AbsoluteTimeAliasPolicy.MeasurementTimeKind.RELATIVE
    ) {
        Math.floorDiv(inferredMeasuredAtMillis, MINUTE_MILLIS)
    } else {
        null
    }

    internal fun minimumConfirmationObservationSeparationMillis(
        sourcePackage: String,
        measurementTimeKind: AbsoluteTimeAliasPolicy.MeasurementTimeKind
    ): Long = if (
        // Distinct inferred minutes already separate genuine AidexX revisions from rereads of the
        // same active notification, so delayed one-minute callbacks need no second wall-clock wait.
        sourcePackage == GlucoseSourceStore.MICROTECH_PACKAGE &&
        measurementTimeKind == AbsoluteTimeAliasPolicy.MeasurementTimeKind.RELATIVE
    ) {
        0L
    } else {
        AbsoluteTimeAliasPolicy.MIN_CONFIRMATION_OBSERVATION_SEPARATION_MILLIS
    }

    private fun AbsoluteTimeAliasPolicy.Decision.toAssessment(
        stateCommitted: Boolean
    ) = Assessment(
        outcome = outcome.name,
        hold = hold,
        stateCommitted = stateCommitted,
        longGapMillis = longGapMillis,
        confirmationAdvanceMillis = confirmationAdvanceMillis
    )

    private fun stateFailure(outcome: String) = Assessment(
        outcome = outcome,
        hold = true,
        stateCommitted = false
    )

    private fun encode(baseline: AbsoluteTimeAliasPolicy.Baseline): String = JSONObject().apply {
        put("measurementTokenSha256", baseline.measurementTokenSha256)
        put("notificationKeySha256", baseline.notificationKeySha256)
        put("measurementTimeKind", baseline.measurementTimeKind.name)
        put("inferredMeasuredAtMillis", baseline.inferredMeasuredAtMillis)
        put("baselineObservedAtMillis", baseline.baselineObservedAtMillis)
        put(
            "previousCanonicalMeasuredAtMillis",
            baseline.previousCanonicalMeasuredAtMillis ?: JSONObject.NULL
        )
        put("connectionGeneration", baseline.connectionGeneration)
    }.toString()

    private fun decode(raw: String): AbsoluteTimeAliasPolicy.Baseline? = runCatching {
        val json = JSONObject(raw)
        val token = json.getString("measurementTokenSha256")
        val notificationKeyHash = json.getString("notificationKeySha256")
        require(SHA_256_PATTERN.matches(token) && SHA_256_PATTERN.matches(notificationKeyHash))
        AbsoluteTimeAliasPolicy.Baseline(
            measurementTokenSha256 = token,
            notificationKeySha256 = notificationKeyHash,
            measurementTimeKind = AbsoluteTimeAliasPolicy.MeasurementTimeKind.valueOf(
                json.getString("measurementTimeKind")
            ),
            inferredMeasuredAtMillis = json.getLong("inferredMeasuredAtMillis"),
            baselineObservedAtMillis = json.getLong("baselineObservedAtMillis"),
            previousCanonicalMeasuredAtMillis = if (
                json.isNull("previousCanonicalMeasuredAtMillis")
            ) {
                null
            } else {
                json.getLong("previousCanonicalMeasuredAtMillis")
            },
            connectionGeneration = json.getLong("connectionGeneration")
        )
    }.getOrNull()

    private fun stateKey(sourcePackage: String): String {
        val sourceHash = sha256(sourcePackage).take(24)
        return "notification.absolute_time_alias.$sourceHash"
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString(separator = "") { byte -> "%02x".format(byte.toInt() and 0xff) }

    private val SHA_256_PATTERN = Regex("^[0-9a-f]{64}$")
    private const val MINUTE_MILLIS = 60_000L
}
