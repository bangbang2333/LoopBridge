package com.sam.closedloop.data

internal const val LOCAL_DIAGNOSTIC_RETENTION_MILLIS = 7L * 24 * 60 * 60_000L
internal const val LOCAL_DIAGNOSTIC_MAINTENANCE_INTERVAL_MILLIS = 6L * 60 * 60_000L
internal const val LOCAL_DIAGNOSTIC_MIN_INTERVAL_MILLIS = 15L * 60_000L
internal const val LOCAL_DIAGNOSTIC_MAX_ROWS = 1_000
internal const val MAX_DIAGNOSTIC_OUTCOME_LENGTH = 32

internal fun normalizeDiagnosticOutcome(outcome: String): String = when (outcome) {
    "CONTENT_CHANGED_WITHOUT_FRESH_DATA" -> "CONTENT_CHANGED_NO_FRESH_DATA"
    else -> outcome.take(MAX_DIAGNOSTIC_OUTCOME_LENGTH)
}

internal fun shouldRecordThrottledEvent(nowMillis: Long, lastRecordedAtMillis: Long,
    minIntervalMillis: Long): Boolean = lastRecordedAtMillis <= 0L || minIntervalMillis <= 0L ||
    nowMillis < lastRecordedAtMillis || nowMillis - lastRecordedAtMillis >= minIntervalMillis

private val criticalOutcomeTokens = setOf("ERROR", "FAILED", "FAILURE", "CRASH", "FATAL", "ANR", "TIMEOUT", "CORRUPT", "STALLED")
private val simpleIncidentOutcomes = setOf("LOW_MEMORY", "DISCONNECTED")
private val simpleIncidentCategories = setOf("lifecycle", "listener", "source")
private val routineLocalOutcomes = setOf("INFO", "SUCCESS", "ACCEPTED", "ACCEPTED_AAPS_SKIPPED",
    "STARTED", "SCHEDULED", "RECEIVED", "UPDATED", "QUEUED", "COMPLETE", "HEALTHY",
    "OBSERVED_SAMPLED", "ON_TIME", "VALIDATION_REJECTED", "ALREADY_PROCESSED")

/** Routine status/transport traces are not local incidents. Unknown outcomes are not opt-in. */
internal fun shouldRetainLocalDiagnostic(category: String, stage: String, outcome: String,
    details: Map<String, Any?> = emptyMap()): Boolean {
    if (stage == "auto_stop" && outcome == "TIMEOUT") return false
    if (stage == "background_execution_gap") {
        return (details["gapDurationMillis"] as? Number)?.toLong()?.let { it >= 10 * 60_000L } == true
    }
    if (outcome in routineLocalOutcomes) return false
    val tokens = outcome.uppercase().split('_')
    if (tokens.any { it in criticalOutcomeTokens }) return true
    return outcome.uppercase() in simpleIncidentOutcomes && category in simpleIncidentCategories
}

internal fun localDiagnosticSummary(category: String): String = when (category) {
    "lifecycle" -> "应用运行异常"
    "listener" -> "通知监听异常"
    "notification", "parse", "source", "pipeline" -> "血糖读取异常"
    "aaps" -> "本机血糖转发异常"
    "diagnostic_internal" -> "本机日志存储异常"
    else -> "应用功能异常"
}

private val localIdentifier = Regex("[A-Za-z0-9_.$-]{1,160}")
private val safeTextKeys = setOf("errorClass", "exceptionClass", "rootCauseClass", "sourcePackage",
    "trigger", "reason", "reasonCode", "rejectionReason", "terminalReason", "failureStage",
    "subsystem", "operation", "mainThreadState", "processName", "stage", "attribution", "processRole", "exitImpact")
private val safeNumberKeys = setOf("durationMillis", "gapDurationMillis", "expectedGapMillis",
    "delayMillis", "queueWaitMillis", "processingDurationMillis", "processingThreadCpuMillis",
    "callbackPreQueueElapsedMillis", "callbackQueueUptimeMillis", "httpCode", "statusCode",
    "reason", "subReason", "exitReasonCode", "exitTimestamp", "stallDurationMillis", "thresholdMillis")
private val safeBooleanKeys = setOf("listenerConnected", "screenInteractive", "deviceIdleMode",
    "powerSaveMode", "appForeground", "isIgnoringBatteryOptimizations", "exactRecoveryAlarmAllowed",
    "systemCauseConfirmed", "systemAnrConfirmed", "requiresAttention")
private val stackFrame = Regex("(?:at )?[A-Za-z0-9_.$]+\\([A-Za-z0-9_.$ :\\-]{0,120}\\)")

/** Do not retain notification text, glucose values, URLs, credentials, nested snapshots or errors' messages. */
internal fun sanitizeLocalDiagnosticDetails(details: Map<String, Any?>): LinkedHashMap<String, Any?> {
    val safe = linkedMapOf<String, Any?>()
    for ((key, value) in details) {
        if (safe.size >= 24) break
        when {
            key in safeTextKeys && value is String && localIdentifier.matches(value) -> safe[key] = value
            key in safeNumberKeys && value is Number -> {
                val number = value.toDouble()
                if (number.isFinite()) safe[key] = value.toLong()
            }
            key in safeBooleanKeys && value is Boolean -> safe[key] = value
            key in setOf("stackTrace", "mainThreadStack") && value is String -> {
                val frames = value.lineSequence().map(String::trim).filter(stackFrame::matches)
                    .take(8).joinToString("\n")
                if (frames.isNotEmpty()) safe[key] = frames
            }
        }
    }
    return safe
}

internal fun localDiagnosticCleanupDue(nowElapsed: Long, lastElapsed: Long): Boolean =
    lastElapsed <= 0L || nowElapsed < lastElapsed ||
        nowElapsed - lastElapsed >= LOCAL_DIAGNOSTIC_MAINTENANCE_INTERVAL_MILLIS

internal fun localDiagnosticRetentionCutoff(nowMillis: Long): Long =
    (nowMillis - LOCAL_DIAGNOSTIC_RETENTION_MILLIS).coerceAtLeast(0L)
