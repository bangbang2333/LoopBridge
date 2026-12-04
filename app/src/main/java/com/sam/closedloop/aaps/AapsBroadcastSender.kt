package com.sam.closedloop.aaps

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.edit
import com.sam.closedloop.data.BridgeEventStore
import com.sam.closedloop.data.BridgeStateStore
import com.sam.closedloop.data.GlucoseMeasurement
import com.sam.closedloop.data.GlucoseSourceStore
import com.sam.closedloop.notification.GlucoseNotification
import java.io.File
import java.io.RandomAccessFile

internal object AapsDispatchContract {
    const val INTERNATIONAL_ACTION = "info.nightscout.androidaps.action.OTTAI_APP"
    const val CHINA_ACTION = "cn.diyaps.sharing.OT_APP"
    val COMPATIBLE_ACTIONS = listOf(INTERNATIONAL_ACTION, CHINA_ACTION)

    fun isProcessingTerminal(
        dispatchRequired: Boolean,
        broadcastSubmitted: Boolean
    ): Boolean = !dispatchRequired || broadcastSubmitted

    fun directionForArrow(arrowText: String?): String = when (arrowText) {
        "→" -> "Flat"
        "↗" -> "FortyFiveUp"
        "↑" -> "SingleUp"
        "↘" -> "FortyFiveDown"
        "↓" -> "SingleDown"
        else -> "NONE"
    }
}

internal object AapsEnablementPolicy {
    fun defaultEnabled(firstInstallTime: Long, lastUpdateTime: Long): Boolean =
        lastUpdateTime > firstInstallTime
}

enum class AapsDispatchResult(val processingTerminal: Boolean) {
    SUBMITTED(true),
    DISABLED_BY_USER(true),
    BLOCKED_BY_POLICY(true),
    SOURCE_SUPERSEDED(true),
    SKIPPED_INVALID(true),
    RETRYABLE_FAILURE(false)
}

internal data class AapsPayloadContract(
    val timestampMillis: Long,
    val entriesJson: String,
    val cacheKey: String,
    val direction: String
)

internal enum class AapsDedupMigrationKind {
    NONE,
    PER_SOURCE_PREFERENCE,
    PER_SOURCE_LEGACY_PAYLOAD_KEY,
    GLOBAL_SOURCE_KEY,
    GLOBAL_LEGACY_PAYLOAD_KEY,
    GLOBAL_LEGACY_KEY,
    LEGACY_TIMESTAMP
}

internal data class AapsDedupResolution(
    val lastSentKey: String?,
    val migrationKind: AapsDedupMigrationKind
)

internal enum class AapsMonotonicDecision {
    ACCEPT_NEWER,
    ACCEPT_SAME_MEASUREMENT_REVISION,
    REJECT_OLDER
}

internal enum class AapsSourceContinuityDecision {
    CURRENT,
    SOURCE_AUTHORITY_UNAVAILABLE,
    SOURCE_SUPERSEDED
}

/**
 * Pure policy for migrating the former single global cache entry to a source-scoped entry.
 *
 * A source-scoped value always wins. The old source-qualified global value can be safely
 * attributed to its package. The two source-less legacy formats were only ever produced by the
 * original SiSensing integration, so they must never suppress another vendor's reading.
 */
internal object AapsPerSourceDedupPolicy {
    private const val STATE_PREFIX = "aaps.last_sent_data_key.source."
    private const val PREFERENCE_PREFIX = "last_sent_data_key.source."
    private const val ACTION_STATE_PREFIX = "aaps.last_submitted_action."
    private const val ACTION_PREFERENCE_PREFIX = "last_submitted_action."
    private const val MEASURED_AT_STATE_PREFIX = "aaps.last_submitted_measured_at.source."
    private const val MEASURED_AT_PREFERENCE_PREFIX = "last_submitted_measured_at.source."
    private const val LEGACY_SOURCE_PACKAGE = "com.sisensing.eco"

    fun stateKey(sourcePackage: String): String = "$STATE_PREFIX$sourcePackage"

    fun preferenceKey(sourcePackage: String): String = "$PREFERENCE_PREFIX$sourcePackage"

    fun actionStateKey(sourcePackage: String, action: String): String =
        "$ACTION_STATE_PREFIX${actionToken(action)}.source.$sourcePackage"

    fun actionPreferenceKey(sourcePackage: String, action: String): String =
        "$ACTION_PREFERENCE_PREFIX${actionToken(action)}.source.$sourcePackage"

    fun measuredAtStateKey(sourcePackage: String): String =
        "$MEASURED_AT_STATE_PREFIX$sourcePackage"

    fun measuredAtPreferenceKey(sourcePackage: String): String =
        "$MEASURED_AT_PREFERENCE_PREFIX$sourcePackage"

    fun completedActionStateValues(
        sourcePackage: String,
        payloadCacheKey: String
    ): Map<String, String> = AapsDispatchContract.COMPATIBLE_ACTIONS.associate { action ->
        actionStateKey(sourcePackage, action) to payloadCacheKey
    }

    fun resolve(
        sourcePackage: String,
        existingPerSourceKey: String?,
        legacyPerSourcePreference: String?,
        legacyGlobalKey: String?,
        legacyLastSentTimestamp: Long,
        notificationPostTimeMillis: Long,
        payloadCacheKey: String,
        legacyRawCacheKey: String,
        legacyEffectiveCacheKey: String,
        legacySourceRawCacheKey: String = "$sourcePackage|$legacyRawCacheKey"
    ): AapsDedupResolution {
        existingPerSourceKey?.let {
            if (it == legacySourceRawCacheKey) {
                return AapsDedupResolution(
                    payloadCacheKey,
                    AapsDedupMigrationKind.PER_SOURCE_LEGACY_PAYLOAD_KEY
                )
            }
            return AapsDedupResolution(it, AapsDedupMigrationKind.NONE)
        }
        legacyPerSourcePreference?.let {
            if (it == legacySourceRawCacheKey) {
                return AapsDedupResolution(
                    payloadCacheKey,
                    AapsDedupMigrationKind.PER_SOURCE_LEGACY_PAYLOAD_KEY
                )
            }
            return AapsDedupResolution(it, AapsDedupMigrationKind.PER_SOURCE_PREFERENCE)
        }
        if (legacyGlobalKey == legacySourceRawCacheKey) {
            return AapsDedupResolution(
                payloadCacheKey,
                AapsDedupMigrationKind.GLOBAL_LEGACY_PAYLOAD_KEY
            )
        }
        legacyGlobalKey
            ?.takeIf { it.startsWith("$sourcePackage|") }
            ?.let {
                return AapsDedupResolution(it, AapsDedupMigrationKind.GLOBAL_SOURCE_KEY)
            }
        if (sourcePackage == LEGACY_SOURCE_PACKAGE &&
            (legacyGlobalKey == legacyRawCacheKey ||
                legacyGlobalKey == legacyEffectiveCacheKey)
        ) {
            return AapsDedupResolution(
                payloadCacheKey,
                AapsDedupMigrationKind.GLOBAL_LEGACY_KEY
            )
        }
        if (sourcePackage == LEGACY_SOURCE_PACKAGE &&
            legacyGlobalKey == null &&
            legacyLastSentTimestamp == notificationPostTimeMillis
        ) {
            return AapsDedupResolution(
                payloadCacheKey,
                AapsDedupMigrationKind.LEGACY_TIMESTAMP
            )
        }
        return AapsDedupResolution(null, AapsDedupMigrationKind.NONE)
    }

    fun isDuplicate(lastSentKey: String?, payloadCacheKey: String): Boolean =
        lastSentKey == payloadCacheKey

    fun monotonicDecision(
        lastSubmittedMeasuredAt: Long?,
        incomingMeasuredAt: Long
    ): AapsMonotonicDecision = when {
        lastSubmittedMeasuredAt == null || incomingMeasuredAt > lastSubmittedMeasuredAt ->
            AapsMonotonicDecision.ACCEPT_NEWER
        incomingMeasuredAt == lastSubmittedMeasuredAt ->
            AapsMonotonicDecision.ACCEPT_SAME_MEASUREMENT_REVISION
        else -> AapsMonotonicDecision.REJECT_OLDER
    }

    fun sourceContinuityDecision(
        payloadSourcePackage: String,
        selectedSourcePackage: String?
    ): AapsSourceContinuityDecision = when {
        selectedSourcePackage == null -> AapsSourceContinuityDecision.SOURCE_AUTHORITY_UNAVAILABLE
        payloadSourcePackage == selectedSourcePackage -> AapsSourceContinuityDecision.CURRENT
        else -> AapsSourceContinuityDecision.SOURCE_SUPERSEDED
    }

    fun measuredAtFromCacheKey(sourcePackage: String, cacheKey: String?): Long? = cacheKey
        ?.takeIf { it.startsWith("$sourcePackage|") }
        ?.removePrefix("$sourcePackage|")
        ?.substringBefore('|')
        ?.toLongOrNull()

    private fun actionToken(action: String): String = when (action) {
        AapsDispatchContract.INTERNATIONAL_ACTION -> "international"
        AapsDispatchContract.CHINA_ACTION -> "china"
        else -> "unknown_${action.hashCode().toUInt().toString(16)}"
    }
}

/**
 * The listener and UI processes can both reach durable state. SQLite makes values coherent, but
 * a read-check-broadcast-write sequence still needs one lock around the whole operation or two
 * processes could submit the same payload concurrently. The local monitor avoids JVM-level
 * overlapping-file-lock errors; the file lock serializes different Android processes.
 */
private object AapsDispatchStateLock {
    private val localMonitor = Any()

    fun <T> withLock(context: Context, block: () -> T): T = synchronized(localMonitor) {
        val lockFile = File(context.applicationContext.noBackupFilesDir, "aaps_dispatch_state.lock")
        RandomAccessFile(lockFile, "rw").use { randomAccessFile ->
            randomAccessFile.channel.use { channel ->
                channel.lock().use { block() }
            }
        }
    }
}

private sealed interface AapsMeasuredAtRead {
    data class Ready(val measuredAtMillis: Long?) : AapsMeasuredAtRead
    data object Failure : AapsMeasuredAtRead
}

object AapsBroadcastSender {
    private const val TAG = "AapsBroadcast"
    private const val PREFS = "aaps_broadcast"
    private const val KEY_ENABLED = "enabled"
    // Raw-only global keys are read/written solely for upgrade/downgrade compatibility. Current
    // de-duplication uses full-wire per-source and per-action keys from AapsPerSourceDedupPolicy.
    private const val KEY_LAST_SENT_DATA_KEY = "last_sent_data_key"
    private const val KEY_LEGACY_LAST_SENT_TIMESTAMP = "last_sent_timestamp_mengmeng"
    private const val KEY_LAST_STATUS = "last_status"
    private const val KEY_LAST_STATUS_AT = "last_status_at"
    private const val STATE_ENABLED = "aaps.enabled"
    private const val STATE_LAST_SENT_DATA_KEY = "aaps.last_sent_data_key"
    private const val STATE_LEGACY_LAST_SENT_TIMESTAMP = "aaps.legacy_last_sent_timestamp"
    private const val STATE_LAST_STATUS = "aaps.last_status"
    private const val STATE_LAST_STATUS_AT = "aaps.last_status_at"
    private const val TARGET_AAPS_PACKAGE = "info.nightscout.androidaps"
    private val TARGET_AAPS_PACKAGES = listOf(
        TARGET_AAPS_PACKAGE,
        "info.nightscout.goldenaaps"
    )
    private const val TARGET_AAPS_RECEIVER_CLASS = "app.aaps.receivers.DataReceiver"
    private const val MAX_DATA_AGE_MILLIS = 10 * 60 * 1_000L
    private const val MAX_FUTURE_SKEW_MILLIS = 2 * 60 * 1_000L

    fun isEnabled(context: Context): Boolean {
        BridgeStateStore.getBoolean(context, STATE_ENABLED)?.let { return it }
        val legacy = prefs(context)
        if (legacy.contains(KEY_ENABLED)) {
            return legacy.getBoolean(KEY_ENABLED, false).also {
                BridgeStateStore.putBoolean(context, STATE_ENABLED, it)
            }
        }
        val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
        val enabled = AapsEnablementPolicy.defaultEnabled(
            firstInstallTime = packageInfo.firstInstallTime,
            lastUpdateTime = packageInfo.lastUpdateTime
        )
        // Persist the migration decision once so a later app update cannot change it.
        BridgeStateStore.putBoolean(context, STATE_ENABLED, enabled)
        legacy.edit { putBoolean(KEY_ENABLED, enabled) }
        return enabled
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        BridgeStateStore.putBoolean(context, STATE_ENABLED, enabled)
        prefs(context).edit { putBoolean(KEY_ENABLED, enabled) }
        saveStatus(context, if (enabled) "AAPS 广播已开启，等待下一条有效血糖数据" else "AAPS 广播已关闭")
    }

    fun getLastStatus(context: Context): String = BridgeStateStore.getStringWithLegacy(
        context, STATE_LAST_STATUS, PREFS, KEY_LAST_STATUS
    ) ?: "AAPS 广播尚未启用"

    fun getLastStatusAt(context: Context): Long = BridgeStateStore.getLongWithLegacy(
        context, STATE_LAST_STATUS_AT, PREFS, KEY_LAST_STATUS_AT, 0L
    )

    /** Returns a structured outcome; policy blocks are terminal but never reported as healthy. */
    fun sendIfEnabled(context: Context, glucose: GlucoseNotification): AapsDispatchResult {
        val payload = createPayload(glucose) ?: run {
            saveStatus(context, "AAPS 广播未发送：血糖数据格式无效")
            BridgeEventStore.recordDetailed(
                context, "aaps", "prepare_broadcast", "FAILED",
                "AAPS 广播未发送：血糖数据格式无效",
                mapOf("sourcePackage" to glucose.sourcePackage)
            )
            return AapsDispatchResult.SKIPPED_INVALID
        }

        if (!isEnabled(context)) {
            saveStatus(context, "待发送到 AAPS：${payload.summary}", recordEvent = false)
            BridgeEventStore.recordDetailedThrottled(
                context = context,
                category = "aaps",
                throttleKey = "prepare_disabled_${glucose.sourcePackage}",
                stage = "prepare_broadcast",
                outcome = "DISABLED",
                summary = "AAPS 广播开关未开启（重复事件聚合）",
                details = payload.diagnosticDetails(glucose),
                minIntervalMillis = 6 * 60 * 60_000L
            )
            return AapsDispatchResult.DISABLED_BY_USER
        }

        val now = System.currentTimeMillis()
        val age = now - payload.timestampMillis
        if (age > MAX_DATA_AGE_MILLIS || age < -MAX_FUTURE_SKEW_MILLIS) {
            saveStatus(context, "AAPS 广播未发送：数据时间异常，当前延迟 ${age / 1_000}s")
            BridgeEventStore.recordDetailed(
                context, "aaps", "prepare_broadcast", "SKIPPED",
                "AAPS 广播未发送：血糖时间异常",
                mapOf(
                    "sourcePackage" to glucose.sourcePackage,
                    "ageMillis" to age
                )
            )
            return AapsDispatchResult.SKIPPED_INVALID
        }

        return runCatching {
            AapsDispatchStateLock.withLock(context) {
                dispatchIfNotDuplicateLocked(context, glucose, payload)
            }
        }.getOrElse { error ->
            Log.e(TAG, "AAPS serialized dispatch failed: ${error.javaClass.simpleName}")
            saveStatus(context, "AAPS 广播未发送：去重或提交状态暂不可用")
            BridgeEventStore.recordDetailedThrottled(
                context = context,
                category = "aaps",
                throttleKey = "dispatch_critical_section_failure_${glucose.sourcePackage}",
                stage = "dispatch_critical_section",
                outcome = "RETRYABLE_FAILURE",
                summary = "AAPS 串行提交临界区异常，已阻止不确定的重复提交",
                details = mapOf(
                    "sourcePackage" to glucose.sourcePackage,
                    "errorType" to error.javaClass.simpleName,
                    "stateValueIncluded" to false
                ),
                minIntervalMillis = 30 * 60_000L
            )
            AapsDispatchResult.RETRYABLE_FAILURE
        }
    }

    private fun dispatchIfNotDuplicateLocked(
        context: Context,
        glucose: GlucoseNotification,
        payload: AapsPayload
    ): AapsDispatchResult {
        sourceContinuityFailureLocked(
            context = context,
            payloadSourcePackage = glucose.sourcePackage,
            phase = "critical_section_entry"
        )?.let { return it }
        val preferences = prefs(context)
        val sourceStateKey = AapsPerSourceDedupPolicy.stateKey(glucose.sourcePackage)
        val sourcePreferenceKey = AapsPerSourceDedupPolicy.preferenceKey(glucose.sourcePackage)
        val resolution = resolveLastSentKeyLocked(
            context = context,
            glucose = glucose,
            payload = payload,
            preferences = preferences,
            sourceStateKey = sourceStateKey,
            sourcePreferenceKey = sourcePreferenceKey
        ) ?: return AapsDispatchResult.RETRYABLE_FAILURE
        val lastSubmittedMeasuredAt = when (val read = readLastSubmittedMeasuredAtLocked(
            context = context,
            preferences = preferences,
            sourcePackage = glucose.sourcePackage,
            fallbackCacheKey = resolution.lastSentKey
        )) {
            is AapsMeasuredAtRead.Ready -> read.measuredAtMillis
            AapsMeasuredAtRead.Failure -> return AapsDispatchResult.RETRYABLE_FAILURE
        }
        val monotonicDecision = AapsPerSourceDedupPolicy.monotonicDecision(
            lastSubmittedMeasuredAt = lastSubmittedMeasuredAt,
            incomingMeasuredAt = payload.timestampMillis
        )
        if (monotonicDecision == AapsMonotonicDecision.REJECT_OLDER) {
            saveStatus(context, "AAPS 广播未发送：旧血糖不能回退已提交时间", recordEvent = false)
            BridgeEventStore.recordDetailedThrottled(
                context = context,
                category = "aaps",
                throttleKey = "older_than_submitted_${glucose.sourcePackage}",
                stage = "deduplicate",
                outcome = "REJECTED_OLDER",
                summary = "已阻止旧血糖在来源切换或补扫后重新提交 Android 广播",
                details = mapOf(
                    "sourcePackage" to glucose.sourcePackage,
                    "incomingMeasuredAt" to payload.timestampMillis,
                    "lastSubmittedMeasuredAt" to lastSubmittedMeasuredAt,
                    "stateValueIncluded" to false
                ),
                minIntervalMillis = 60 * 60_000L
            )
            return AapsDispatchResult.SKIPPED_INVALID
        }

        if (AapsPerSourceDedupPolicy.isDuplicate(resolution.lastSentKey, payload.cacheKey)) {
            sourceContinuityFailureLocked(
                context = context,
                payloadSourcePackage = glucose.sourcePackage,
                phase = "overall_duplicate_completion"
            )?.let { return it }
            // The overall key is written only below, after both action calls returned and their
            // individual markers were durably advanced. It is therefore authoritative evidence
            // of historical Android submission even if an action-marker read is temporarily
            // unavailable. Attempt marker repair, but never turn that read failure into a resend.
            val completedActionMarkersPresent = AapsDispatchContract.COMPATIBLE_ACTIONS.all { action ->
                wasActionSubmittedLocked(
                    context = context,
                    preferences = preferences,
                    sourcePackage = glucose.sourcePackage,
                    action = action,
                    payloadCacheKey = payload.cacheKey
                ) == true
            }
            if (!completedActionMarkersPresent) {
                migrateCompletedActionsLocked(
                    context = context,
                    preferences = preferences,
                    sourcePackage = glucose.sourcePackage,
                    payloadCacheKey = payload.cacheKey,
                    measuredAtMillis = payload.timestampMillis,
                    migrationKind = resolution.migrationKind
                )
            }
            saveStatus(context, "AAPS 广播跳过：同一条血糖数据已发送", recordEvent = false)
            BridgeEventStore.recordDetailedThrottled(
                context = context,
                category = "aaps",
                throttleKey = "duplicate_${glucose.sourcePackage}",
                stage = "deduplicate",
                outcome = "DUPLICATE",
                summary = "AAPS 广播跳过：同一来源的相同血糖数据已发送（重复事件聚合）",
                details = mapOf(
                    "sourcePackage" to glucose.sourcePackage,
                    "migrationKind" to resolution.migrationKind.name,
                    "stateValueIncluded" to false
                ),
                minIntervalMillis = 6 * 60 * 60_000L
            )
            return AapsDispatchResult.SKIPPED_INVALID
        }

        val resolvedTargets = TARGET_AAPS_PACKAGES.mapNotNull { pkg ->
            val component = ComponentName(pkg, TARGET_AAPS_RECEIVER_CLASS)
            val info = runCatching { context.packageManager.getReceiverInfo(component, 0) }.getOrNull()
                ?: return@mapNotNull null
            component to info
        }
        if (resolvedTargets.isEmpty()) {
            BridgeEventStore.recordDetailed(
                context, "aaps", "receiver_preflight", "UNAVAILABLE",
                "AAPS 接收器不可用，广播未提交",
                payload.diagnosticDetails(glucose) + mapOf(
                    "targetComponent" to ComponentName(TARGET_AAPS_PACKAGE, TARGET_AAPS_RECEIVER_CLASS).flattenToShortString()
                )
            )
            saveStatus(context, "AAPS 广播未发送：接收器不可用")
            return AapsDispatchResult.RETRYABLE_FAILURE
        }
        val activeTargets = resolvedTargets.filter { (_, info) -> info.enabled && info.applicationInfo.enabled }
        if (activeTargets.isEmpty()) {
            val (firstComponent, firstInfo) = resolvedTargets.first()
            BridgeEventStore.recordDetailed(
                context, "aaps", "receiver_preflight", "DISABLED",
                "AAPS 接收器或应用已停用，广播未提交",
                payload.diagnosticDetails(glucose) + mapOf(
                    "receiverEnabled" to firstInfo.enabled,
                    "applicationEnabled" to firstInfo.applicationInfo.enabled,
                    "targetComponent" to firstComponent.flattenToShortString()
                )
            )
            saveStatus(context, "AAPS 广播未发送：接收器已停用")
            return AapsDispatchResult.RETRYABLE_FAILURE
        }
        val submittedActions = mutableListOf<String>()
        val previouslySubmittedActions = mutableListOf<String>()
        for (action in AapsDispatchContract.COMPATIBLE_ACTIONS) {
            val actionAlreadySubmitted = wasActionSubmittedLocked(
                context = context,
                preferences = preferences,
                sourcePackage = glucose.sourcePackage,
                action = action,
                payloadCacheKey = payload.cacheKey
            ) ?: return AapsDispatchResult.RETRYABLE_FAILURE
            if (actionAlreadySubmitted) {
                previouslySubmittedActions += action
                continue
            }
            sourceContinuityFailureLocked(
                context = context,
                payloadSourcePackage = glucose.sourcePackage,
                phase = "action_before_send",
                action = action,
                submittedActionCount = submittedActions.size,
                previouslySubmittedActionCount = previouslySubmittedActions.size
            )?.let { return it }
            for ((targetComponent, receiverInfo) in activeTargets) {
                val targetIntent = Intent(action)
                    .setComponent(targetComponent)
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND or Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                    .putExtra("collection", "entries")
                    .putExtra("data", payload.entriesJson)
                try {
                    context.sendBroadcast(targetIntent)
                } catch (error: Exception) {
                    Log.e(TAG, "AAPS broadcast dispatch failed: ${error.javaClass.simpleName}")
                    saveStatus(context, "AAPS 广播发送异常：${error.javaClass.simpleName}")
                    BridgeEventStore.recordDetailed(
                        context, "aaps", "dispatch_broadcast", "FAILED",
                        "AAPS 广播分发异常：${error.javaClass.simpleName}",
                        payload.diagnosticDetails(glucose) + mapOf(
                            "submittedActions" to submittedActions,
                            "previouslySubmittedActions" to previouslySubmittedActions,
                            "failedAction" to action,
                            "targetComponent" to targetComponent.flattenToShortString(),
                            "receiverEnabled" to receiverInfo.enabled,
                            "receiverExported" to receiverInfo.exported,
                            "errorType" to error.javaClass.simpleName,
                            "message" to error.message
                        )
                    )
                    return AapsDispatchResult.RETRYABLE_FAILURE
                }
            }
            submittedActions += action
            val actionStateKey = AapsPerSourceDedupPolicy.actionStateKey(
                glucose.sourcePackage,
                action
            )
            val actionPreferenceKey = AapsPerSourceDedupPolicy.actionPreferenceKey(
                glucose.sourcePackage,
                action
            )
            val actionStatePersisted = BridgeStateStore.putAll(
                context,
                mapOf(
                    actionStateKey to payload.cacheKey,
                    AapsPerSourceDedupPolicy.measuredAtStateKey(glucose.sourcePackage) to
                        payload.timestampMillis.toString()
                )
            )
            val actionPreferencePersisted = preferences.edit()
                .putString(actionPreferenceKey, payload.cacheKey)
                .putLong(
                    AapsPerSourceDedupPolicy.measuredAtPreferenceKey(glucose.sourcePackage),
                    payload.timestampMillis
                )
                .commit()
            if (!actionStatePersisted) {
                saveStatus(context, "AAPS 广播部分已提交：等待安全补发其余兼容通道")
                BridgeEventStore.recordDetailedThrottled(
                    context = context,
                    category = "aaps",
                    throttleKey = "action_progress_commit_failure_${glucose.sourcePackage}",
                    stage = "dispatch_broadcast",
                    outcome = "PARTIAL_SUBMISSION_PROGRESS_UNAVAILABLE",
                    summary = "兼容广播已提交 Android，但逐通道去重进度无法持久化",
                    details = mapOf(
                        "sourcePackage" to glucose.sourcePackage,
                        "submittedAction" to action,
                        "submittedActionCount" to submittedActions.size,
                        "previouslySubmittedActionCount" to previouslySubmittedActions.size,
                        "crossProcessStatePersisted" to false,
                        "legacyMirrorPersisted" to actionPreferencePersisted,
                        "submissionSemantics" to "SUBMITTED_TO_ANDROID_NOT_AAPS_STORAGE_ACK",
                        "stateValueIncluded" to false
                    ),
                    minIntervalMillis = 30 * 60_000L
                )
                return AapsDispatchResult.RETRYABLE_FAILURE
            }
            if (!actionPreferencePersisted) {
                BridgeEventStore.recordDetailedThrottled(
                    context = context,
                    category = "aaps",
                    throttleKey = "action_legacy_mirror_failure_${glucose.sourcePackage}",
                    stage = "deduplicate",
                    outcome = "LEGACY_MIRROR_FAILED",
                    summary = "逐通道去重进度已跨进程保存，但兼容镜像写入失败",
                    details = mapOf(
                        "sourcePackage" to glucose.sourcePackage,
                        "submittedAction" to action,
                        "crossProcessStatePersisted" to true,
                        "legacyMirrorPersisted" to false,
                        "stateValueIncluded" to false
                    ),
                    minIntervalMillis = 30 * 60_000L
                )
            }
        }
        val statePersisted = BridgeStateStore.putAll(
            context,
            mapOf(
                sourceStateKey to payload.cacheKey,
                STATE_LAST_SENT_DATA_KEY to payload.legacySourceRawCacheKey,
                AapsPerSourceDedupPolicy.measuredAtStateKey(glucose.sourcePackage) to
                    payload.timestampMillis.toString()
            )
        )
        val preferencePersisted = preferences.edit()
            .putString(sourcePreferenceKey, payload.cacheKey)
            // Keep the former raw-only format for an intentional downgrade. The current build
            // never treats this global mirror as its primary de-duplication key.
            .putString(KEY_LAST_SENT_DATA_KEY, payload.legacySourceRawCacheKey)
            .putLong(
                AapsPerSourceDedupPolicy.measuredAtPreferenceKey(glucose.sourcePackage),
                payload.timestampMillis
            )
            .commit()
        if (!statePersisted || !preferencePersisted) {
            BridgeEventStore.recordDetailedThrottled(
                context = context,
                category = "aaps",
                throttleKey = "dedup_commit_failure_${glucose.sourcePackage}",
                stage = "deduplicate",
                outcome = "CACHE_COMMIT_FAILED_AFTER_SUBMISSION",
                summary = "AAPS 广播已提交，但去重状态未完全持久化",
                details = mapOf(
                    "sourcePackage" to glucose.sourcePackage,
                    "crossProcessStatePersisted" to statePersisted,
                    "legacyMirrorPersisted" to preferencePersisted,
                    "submissionSemantics" to "SUBMITTED_TO_ANDROID_NOT_AAPS_STORAGE_ACK",
                    "stateValueIncluded" to false
                ),
                minIntervalMillis = 30 * 60_000L
            )
        }
        return if (submittedActions.isNotEmpty()) {
            saveStatus(
                context,
                "已提交 AAPS 兼容广播（Android 系统分发）：${payload.summary}",
                recordEvent = false
            )
            val (primaryComponent, primaryReceiverInfo) = activeTargets.first()
            BridgeEventStore.recordDetailedThrottled(
                context = context,
                category = "aaps",
                throttleKey = "dispatch_broadcast_complete_${glucose.sourcePackage}",
                stage = "dispatch_broadcast",
                outcome = "COMPLETE",
                summary = "两种 AAPS 兼容广播均已提交 Android 系统分发（健康采样）",
                details = payload.diagnosticDetails(glucose) + mapOf(
                    "actions" to AapsDispatchContract.COMPATIBLE_ACTIONS.joinToString(","),
                    "submittedNowCount" to submittedActions.size,
                    "resumedPreviouslySubmittedCount" to previouslySubmittedActions.size,
                    "targetPackage" to activeTargets.joinToString(",") { it.first.packageName },
                    "targetComponent" to primaryComponent.flattenToShortString(),
                    "receiverEnabled" to primaryReceiverInfo.enabled,
                    "receiverExported" to primaryReceiverInfo.exported,
                    "submissionSemantics" to "SUBMITTED_TO_ANDROID_NOT_AAPS_STORAGE_ACK"
                ),
                minIntervalMillis = HEALTHY_DISPATCH_SAMPLE_INTERVAL_MILLIS
            )
            AapsDispatchResult.SUBMITTED
        } else {
            saveStatus(context, "AAPS 广播跳过：同一条血糖数据已发送", recordEvent = false)
            BridgeEventStore.recordDetailedThrottled(
                context = context,
                category = "aaps",
                throttleKey = "action_progress_duplicate_${glucose.sourcePackage}",
                stage = "deduplicate",
                outcome = "DUPLICATE",
                summary = "逐通道记录显示兼容广播均已提交 Android，未重复提交",
                details = mapOf(
                    "sourcePackage" to glucose.sourcePackage,
                    "previouslySubmittedActionCount" to previouslySubmittedActions.size,
                    "submissionSemantics" to "SUBMITTED_TO_ANDROID_NOT_AAPS_STORAGE_ACK",
                    "stateValueIncluded" to false
                ),
                minIntervalMillis = 6 * 60 * 60_000L
            )
            AapsDispatchResult.SKIPPED_INVALID
        }
    }

    /** Called only while [AapsDispatchStateLock] is held. Null authority always fails closed. */
    private fun sourceContinuityFailureLocked(
        context: Context,
        payloadSourcePackage: String,
        phase: String,
        action: String? = null,
        submittedActionCount: Int = 0,
        previouslySubmittedActionCount: Int = 0
    ): AapsDispatchResult? {
        val selectedSourcePackage = runCatching {
            GlucoseSourceStore.selectedPackageForOutput(context)
        }.getOrNull()
        val continuityDecision = AapsPerSourceDedupPolicy.sourceContinuityDecision(
            payloadSourcePackage = payloadSourcePackage,
            selectedSourcePackage = selectedSourcePackage
        )
        if (continuityDecision == AapsSourceContinuityDecision.SOURCE_AUTHORITY_UNAVAILABLE) {
            saveStatus(context, "AAPS 广播未发送：无法确认当前血糖来源")
            BridgeEventStore.recordDetailedThrottled(
                context = context,
                category = "aaps",
                throttleKey = "source_recheck_failure_${payloadSourcePackage}_$phase",
                stage = "dispatch_broadcast",
                outcome = "RETRYABLE_FAILURE",
                summary = "AAPS 广播提交前无法读取权威血糖来源，已失败关闭",
                details = mapOf(
                    "payloadSourcePackage" to payloadSourcePackage,
                    "phase" to phase,
                    "blockedAction" to action,
                    "sourceAuthorityAvailable" to false,
                    "stateValueIncluded" to false
                ),
                minIntervalMillis = 30 * 60_000L
            )
            return AapsDispatchResult.RETRYABLE_FAILURE
        }
        if (continuityDecision == AapsSourceContinuityDecision.CURRENT) {
            return null
        }

        saveStatus(context, "AAPS 广播未发送：血糖来源已切换", recordEvent = false)
        BridgeEventStore.recordDetailed(
            context = context,
            category = "aaps",
            stage = "dispatch_broadcast",
            outcome = "SOURCE_SUPERSEDED",
            summary = "提交前发现血糖来源已切换，旧来源广播已终止",
            details = mapOf(
                "payloadSourcePackage" to payloadSourcePackage,
                "selectedSourcePackage" to selectedSourcePackage,
                "phase" to phase,
                "blockedAction" to action,
                "submittedActionCount" to submittedActionCount,
                "previouslySubmittedActionCount" to previouslySubmittedActionCount,
                "stateValueIncluded" to false
            )
        )
        // Do not write this payload's action marker or overall key. The caller must also
        // terminate the superseded pipeline before alerts, history, or cloud side effects.
        return AapsDispatchResult.SOURCE_SUPERSEDED
    }

    private fun readLastSubmittedMeasuredAtLocked(
        context: Context,
        preferences: android.content.SharedPreferences,
        sourcePackage: String,
        fallbackCacheKey: String?
    ): AapsMeasuredAtRead {
        val stateKey = AapsPerSourceDedupPolicy.measuredAtStateKey(sourcePackage)
        val preferenceKey = AapsPerSourceDedupPolicy.measuredAtPreferenceKey(sourcePackage)
        when (val state = BridgeStateStore.readStringResult(context, stateKey)) {
            is BridgeStateStore.ReadResult.Value -> {
                val measuredAt = state.value.toLongOrNull()
                if (measuredAt == null) {
                    recordDedupStateUnavailable(context, sourcePackage, "decode_measured_at")
                    return AapsMeasuredAtRead.Failure
                }
                return AapsMeasuredAtRead.Ready(measuredAt)
            }
            BridgeStateStore.ReadResult.Failure -> {
                recordDedupStateUnavailable(context, sourcePackage, "read_measured_at")
                return AapsMeasuredAtRead.Failure
            }
            BridgeStateStore.ReadResult.Missing -> Unit
        }

        val mirroredMeasuredAt = if (preferences.contains(preferenceKey)) {
            runCatching { preferences.getLong(preferenceKey, -1L) }
                .getOrElse {
                    recordDedupStateUnavailable(context, sourcePackage, "decode_measured_at_mirror")
                    return AapsMeasuredAtRead.Failure
                }
                .takeIf { it >= 0L }
        } else {
            null
        }
        val migratedMeasuredAt = mirroredMeasuredAt
            ?: AapsPerSourceDedupPolicy.measuredAtFromCacheKey(sourcePackage, fallbackCacheKey)
            ?: return AapsMeasuredAtRead.Ready(null)
        val statePersisted = BridgeStateStore.putAll(
            context,
            mapOf(stateKey to migratedMeasuredAt.toString())
        )
        val preferencePersisted = preferences.edit()
            .putLong(preferenceKey, migratedMeasuredAt)
            .commit()
        if (!statePersisted) {
            recordDedupStateUnavailable(context, sourcePackage, "persist_measured_at_migration")
            return AapsMeasuredAtRead.Failure
        }
        if (!preferencePersisted) {
            BridgeEventStore.recordDetailedThrottled(
                context = context,
                category = "aaps",
                throttleKey = "measured_at_mirror_failure_$sourcePackage",
                stage = "deduplicate",
                outcome = "LEGACY_MIRROR_FAILED",
                summary = "AAPS 提交时间单调标记已跨进程保存，但兼容镜像写入失败",
                details = mapOf(
                    "sourcePackage" to sourcePackage,
                    "crossProcessStatePersisted" to true,
                    "legacyMirrorPersisted" to false,
                    "stateValueIncluded" to false
                ),
                minIntervalMillis = 30 * 60_000L
            )
        }
        return AapsMeasuredAtRead.Ready(migratedMeasuredAt)
    }

    /** Old overall keys were written only after both compatibility sendBroadcast calls returned. */
    private fun migrateCompletedActionsLocked(
        context: Context,
        preferences: android.content.SharedPreferences,
        sourcePackage: String,
        payloadCacheKey: String,
        measuredAtMillis: Long,
        migrationKind: AapsDedupMigrationKind
    ) {
        val actionStates = AapsPerSourceDedupPolicy.completedActionStateValues(
            sourcePackage,
            payloadCacheKey
        ) + mapOf(
            AapsPerSourceDedupPolicy.measuredAtStateKey(sourcePackage) to
                measuredAtMillis.toString()
        )
        val statePersisted = BridgeStateStore.putAll(context, actionStates)
        val editor = preferences.edit()
        AapsDispatchContract.COMPATIBLE_ACTIONS.forEach { action ->
            editor.putString(
                AapsPerSourceDedupPolicy.actionPreferenceKey(sourcePackage, action),
                payloadCacheKey
            )
        }
        editor.putLong(
            AapsPerSourceDedupPolicy.measuredAtPreferenceKey(sourcePackage),
            measuredAtMillis
        )
        val preferencePersisted = editor.commit()
        BridgeEventStore.recordDetailedThrottled(
            context = context,
            category = "aaps",
            throttleKey = "dedup_action_migration_$sourcePackage",
            stage = "deduplicate",
            outcome = if (statePersisted) "ACTION_PROGRESS_MIGRATED" else "ACTION_MIGRATION_FAILED",
            summary = if (statePersisted) {
                "旧版总去重记录已迁移为逐兼容通道记录"
            } else {
                "旧版总去重记录仍可阻止重复，但逐兼容通道迁移失败"
            },
            details = mapOf(
                "sourcePackage" to sourcePackage,
                "migrationKind" to migrationKind.name,
                "actionCount" to AapsDispatchContract.COMPATIBLE_ACTIONS.size,
                "crossProcessStatePersisted" to statePersisted,
                "legacyMirrorPersisted" to preferencePersisted,
                "submissionSemantics" to "HISTORICAL_ANDROID_SUBMISSION_NOT_AAPS_STORAGE_ACK",
                "stateValueIncluded" to false
            ),
            minIntervalMillis = 24 * 60 * 60_000L
        )
    }

    /**
     * Reads one compatibility action's durable progress. A missing SQLite row may be recovered
     * from its downgrade mirror, but the mirror must be promoted before it can suppress a send in
     * another process.
     */
    private fun wasActionSubmittedLocked(
        context: Context,
        preferences: android.content.SharedPreferences,
        sourcePackage: String,
        action: String,
        payloadCacheKey: String
    ): Boolean? {
        val stateKey = AapsPerSourceDedupPolicy.actionStateKey(sourcePackage, action)
        val preferenceKey = AapsPerSourceDedupPolicy.actionPreferenceKey(sourcePackage, action)
        val lastSubmittedKey = when (val state = BridgeStateStore.readStringResult(context, stateKey)) {
            is BridgeStateStore.ReadResult.Value -> state.value
            BridgeStateStore.ReadResult.Failure -> {
                recordDedupStateUnavailable(context, sourcePackage, "read_action_progress")
                return null
            }
            BridgeStateStore.ReadResult.Missing -> {
                val mirroredKey = preferences
                    .takeIf { it.contains(preferenceKey) }
                    ?.getString(preferenceKey, null)
                    ?: return false
                if (!BridgeStateStore.putAll(context, mapOf(stateKey to mirroredKey))) {
                    recordDedupStateUnavailable(context, sourcePackage, "promote_action_progress")
                    return null
                }
                mirroredKey
            }
        }
        return AapsPerSourceDedupPolicy.isDuplicate(lastSubmittedKey, payloadCacheKey)
    }

    private fun resolveLastSentKeyLocked(
        context: Context,
        glucose: GlucoseNotification,
        payload: AapsPayload,
        preferences: android.content.SharedPreferences,
        sourceStateKey: String,
        sourcePreferenceKey: String
    ): AapsDedupResolution? {
        val existingPerSourceKey = when (
            val state = BridgeStateStore.readStringResult(context, sourceStateKey)
        ) {
            is BridgeStateStore.ReadResult.Value -> state.value
            BridgeStateStore.ReadResult.Missing -> null
            BridgeStateStore.ReadResult.Failure -> {
                recordDedupStateUnavailable(context, glucose.sourcePackage, "read_source_state")
                return null
            }
        }
        val legacyPerSourcePreference = if (existingPerSourceKey == null) {
            preferences
                .takeIf { it.contains(sourcePreferenceKey) }
                ?.getString(sourcePreferenceKey, null)
        } else {
            null
        }
        val legacyGlobalKey = if (existingPerSourceKey == null &&
            legacyPerSourcePreference == null
        ) {
            when (val state = BridgeStateStore.readStringResult(context, STATE_LAST_SENT_DATA_KEY)) {
                is BridgeStateStore.ReadResult.Value -> state.value
                BridgeStateStore.ReadResult.Missing -> preferences
                    .takeIf { it.contains(KEY_LAST_SENT_DATA_KEY) }
                    ?.getString(KEY_LAST_SENT_DATA_KEY, null)
                BridgeStateStore.ReadResult.Failure -> {
                    recordDedupStateUnavailable(
                        context,
                        glucose.sourcePackage,
                        "read_global_migration_state"
                    )
                    return null
                }
            }
        } else {
            null
        }
        val legacyLastSentTimestamp = if (
            existingPerSourceKey == null &&
            legacyPerSourcePreference == null &&
            glucose.sourcePackage == GlucoseSourceStore.SILICON_Q_PACKAGE &&
            legacyGlobalKey == null
        ) {
            when (val state = BridgeStateStore.readStringResult(
                context,
                STATE_LEGACY_LAST_SENT_TIMESTAMP
            )) {
                is BridgeStateStore.ReadResult.Value -> state.value.toLongOrNull() ?: -1L
                BridgeStateStore.ReadResult.Missing -> preferences
                    .takeIf { it.contains(KEY_LEGACY_LAST_SENT_TIMESTAMP) }
                    ?.getLong(KEY_LEGACY_LAST_SENT_TIMESTAMP, -1L)
                    ?: -1L
                BridgeStateStore.ReadResult.Failure -> {
                    recordDedupStateUnavailable(
                        context,
                        glucose.sourcePackage,
                        "read_legacy_timestamp"
                    )
                    return null
                }
            }
        } else {
            -1L
        }
        val resolution = AapsPerSourceDedupPolicy.resolve(
            sourcePackage = glucose.sourcePackage,
            existingPerSourceKey = existingPerSourceKey,
            legacyPerSourcePreference = legacyPerSourcePreference,
            legacyGlobalKey = legacyGlobalKey,
            legacyLastSentTimestamp = legacyLastSentTimestamp,
            notificationPostTimeMillis = glucose.postTimeMillis,
            payloadCacheKey = payload.cacheKey,
            legacyRawCacheKey = payload.legacyRawCacheKey,
            legacyEffectiveCacheKey = payload.legacyEffectiveCacheKey,
            legacySourceRawCacheKey = payload.legacySourceRawCacheKey
        )
        if (resolution.migrationKind == AapsDedupMigrationKind.NONE ||
            resolution.lastSentKey == null
        ) {
            return resolution
        }

        val statePersisted = BridgeStateStore.putAll(
            context,
            mapOf(sourceStateKey to resolution.lastSentKey)
        )
        val preferencePersisted = preferences.edit()
            .putString(sourcePreferenceKey, resolution.lastSentKey)
            .commit()
        if (!statePersisted) {
            recordDedupStateUnavailable(context, glucose.sourcePackage, "persist_migration")
            return null
        }
        BridgeEventStore.recordDetailedThrottled(
            context = context,
            category = "aaps",
            throttleKey = "dedup_migrated_${glucose.sourcePackage}",
            stage = "deduplicate",
            outcome = "CACHE_MIGRATED",
            summary = "AAPS 去重缓存已迁移为按血糖来源保存",
            details = mapOf(
                "sourcePackage" to glucose.sourcePackage,
                "migrationKind" to resolution.migrationKind.name,
                "legacyMirrorPersisted" to preferencePersisted,
                "stateValueIncluded" to false
            ),
            minIntervalMillis = 24 * 60 * 60_000L
        )
        return resolution
    }

    private fun recordDedupStateUnavailable(
        context: Context,
        sourcePackage: String,
        operation: String
    ) {
        saveStatus(context, "AAPS 广播未发送：去重状态暂不可用")
        BridgeEventStore.recordDetailedThrottled(
            context = context,
            category = "aaps",
            throttleKey = "dedup_state_unavailable_${sourcePackage}_$operation",
            stage = "deduplicate",
            outcome = "RETRYABLE_FAILURE",
            summary = "AAPS 去重状态不可用，已阻止不确定的重复提交",
            details = mapOf(
                "sourcePackage" to sourcePackage,
                "operation" to operation,
                "stateValueIncluded" to false
            ),
            minIntervalMillis = 30 * 60_000L
        )
    }

    internal fun payloadForAudit(glucose: GlucoseNotification): AapsPayloadContract? =
        createPayload(glucose)?.let { payload ->
            AapsPayloadContract(
                timestampMillis = payload.timestampMillis,
                entriesJson = payload.entriesJson,
                cacheKey = payload.cacheKey,
                direction = payload.direction
            )
        }

    private fun createPayload(glucose: GlucoseNotification): AapsPayload? {
        val mgdl = GlucoseMeasurement.valueMgDl(glucose) ?: return null
        val rawMgdl = GlucoseMeasurement.rawValueMgDl(glucose) ?: return null
        val rawMmol = GlucoseMeasurement.rawValueMmolL(glucose) ?: return null
        val measurementTimestampMillis = GlucoseMeasurement.measuredAtMillis(glucose)
        val direction = AapsDispatchContract.directionForArrow(glucose.arrowText)
        val entry = buildString {
            append("{\"type\":\"sgv\",\"date\":")
            append(measurementTimestampMillis)
            append(",\"sgv\":")
            append(mgdl)
            append(",\"direction\":")
            append(jsonString(direction))
            append(",\"bridgeSource\":")
            append(jsonString(glucose.sourcePackage))
            append('}')
        }
        return AapsPayload(
            timestampMillis = measurementTimestampMillis,
            readingId =
                "${GlucoseSourceStore.idForPackage(glucose.sourcePackage)}:$measurementTimestampMillis:$rawMmol",
            // The key mirrors every variable field in the wire entry. A correction that changes
            // effective SGV or a trend-only revision must be eligible for one new submission.
            cacheKey = "${glucose.sourcePackage}|$measurementTimestampMillis|$mgdl|$direction",
            legacyRawCacheKey = "$measurementTimestampMillis|$rawMgdl",
            legacyEffectiveCacheKey = "$measurementTimestampMillis|$mgdl",
            legacySourceRawCacheKey =
                "${glucose.sourcePackage}|$measurementTimestampMillis|$rawMgdl",
            entriesJson = "[$entry]",
            summary = "$mgdl mg/dL $direction，数据时间 ${glucose.glucoseTimeText ?: "未知"}",
            direction = direction
        )
    }

    /** Minimal deterministic JSON string encoder for the fixed AAPS payload contract. */
    private fun jsonString(value: String): String = buildString(value.length + 2) {
        append('"')
        value.forEach { character ->
            when (character) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (character.code < 0x20) {
                    append("\\u")
                    append(character.code.toString(16).padStart(4, '0'))
                } else {
                    append(character)
                }
            }
        }
        append('"')
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private const val HEALTHY_DISPATCH_SAMPLE_INTERVAL_MILLIS = 6 * 60 * 60_000L

    private fun AapsPayload.diagnosticDetails(glucose: GlucoseNotification): Map<String, Any?> =
        mapOf(
            "readingId" to readingId,
            "measuredAt" to timestampMillis,
            "notificationPostTime" to glucose.postTimeMillis,
            "notificationKey" to glucose.notificationKey,
            "sourcePackage" to glucose.sourcePackage,
            "direction" to direction
        )

    private fun saveStatus(context: Context, status: String, recordEvent: Boolean = true) {
        val now = System.currentTimeMillis()
        BridgeStateStore.putString(context, STATE_LAST_STATUS, status)
        BridgeStateStore.putLong(context, STATE_LAST_STATUS_AT, now)
        prefs(context).edit { putString(KEY_LAST_STATUS, status); putLong(KEY_LAST_STATUS_AT, now) }
        if (recordEvent) BridgeEventStore.record(context, "aaps", status)
    }

    private data class AapsPayload(
        val timestampMillis: Long,
        val readingId: String,
        val cacheKey: String,
        val legacyRawCacheKey: String,
        val legacyEffectiveCacheKey: String,
        val legacySourceRawCacheKey: String,
        val entriesJson: String,
        val summary: String,
        val direction: String
    )
}
