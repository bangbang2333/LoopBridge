package com.sam.closedloop.sync

import android.content.Context
import android.app.ActivityManager
import android.os.Build
import android.os.Process
import android.os.SystemClock
import androidx.annotation.RequiresApi
import com.sam.closedloop.ProcessUtils
import com.sam.closedloop.data.BridgeEventStore
import com.sam.closedloop.data.BridgeStateStore
import java.io.File
import java.util.UUID

/** Stores only the latest local crash and lifecycle summary for next-sync diagnostics. */
object RuntimeDiagnosticsStore {
    private const val PREFS = "runtime_diagnostics"
    private const val KEY_PROCESS_STARTED_AT = "process_started_at"
    private const val KEY_PROCESS_STARTED_ELAPSED = "process_started_elapsed"
    private const val KEY_PROCESS_SESSION_ID = "process_session_id"
    private const val KEY_BOOT_SESSION_ID = "boot_session_id"
    private const val KEY_FOREGROUND_AT = "foreground_at"
    private const val KEY_BACKGROUND_AT = "background_at"
    private const val KEY_LAST_CRASH_AT = RuntimeCrashCachePolicy.AT
    private const val KEY_LAST_CRASH_TYPE = RuntimeCrashCachePolicy.TYPE
    private const val KEY_LAST_CRASH_MESSAGE = RuntimeCrashCachePolicy.MESSAGE
    private const val KEY_LAST_CRASH_STACK = RuntimeCrashCachePolicy.STACK
    private const val KEY_LAST_CRASH_STARTUP_STAGE = RuntimeCrashCachePolicy.STARTUP_STAGE
    private const val KEY_STARTUP_STAGE = "startup_stage"
    private const val KEY_STARTUP_STAGE_AT = "startup_stage_at"
    private const val KEY_STARTUP_FAILURE_STAGE = "startup_failure_stage"
    private const val KEY_STARTUP_FAILURE_AT = "startup_failure_at"
    private const val KEY_STARTUP_FAILURE_TYPE = "startup_failure_type"
    private const val KEY_LAST_EXIT_REASON_TIMESTAMP = "last_exit_reason_timestamp"
    private const val KEY_LAST_EXIT_REASON_SIGNATURES = "last_exit_reason_signatures"
    private const val STATE_APP_FOREGROUND = "runtime.app_foreground"
    private val crashCacheLock = Any()

    /**
     * Synchronous and database-free by design. This is called from Application.attachBaseContext,
     * before AndroidX Startup providers and before the normal diagnostic database are available.
     */
    fun recordStartupStage(context: Context, stage: String): Boolean {
        val safeStage = stage.take(96)
        return runCatching {
            val appContext = context.applicationContext ?: context
            appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_STARTUP_STAGE, safeStage)
                .putLong(KEY_STARTUP_STAGE_AT, System.currentTimeMillis())
                .commit()
        }.getOrDefault(false)
    }

    /** Persists the failure before attempting the richer database-backed diagnostic event. */
    fun recordStartupFailure(context: Context, stage: String, error: Throwable) {
        val appContext = context.applicationContext ?: context
        val safeStage = stage.take(96)
        runCatching {
            appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_STARTUP_STAGE, safeStage)
                .putLong(KEY_STARTUP_STAGE_AT, System.currentTimeMillis())
                .putString(KEY_STARTUP_FAILURE_STAGE, safeStage)
                .putLong(KEY_STARTUP_FAILURE_AT, System.currentTimeMillis())
                .putString(KEY_STARTUP_FAILURE_TYPE, error.javaClass.name.take(256))
                .commit()
        }
        runCatching {
            BridgeEventStore.recordSubsystemFailureThrottled(
                context = appContext,
                subsystem = "startup",
                operation = safeStage.lowercase(),
                error = error,
                safeDetails = mapOf(
                    "startupStage" to safeStage,
                    "failureContentIncluded" to false
                ),
                minIntervalMillis = 30 * 60_000L
            )
        }
    }

    fun recordProcessStart(context: Context) {
        val appContext = context.applicationContext
        recordPreviousExitReasons(appContext)
        recordCurrentStartReason(appContext)
        setAppForegroundState(appContext, false)
        val processSessionId = UUID.randomUUID().toString()
        val bootSessionId = bootSessionId()
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_PROCESS_STARTED_AT, System.currentTimeMillis())
            .putLong(KEY_PROCESS_STARTED_ELAPSED, SystemClock.elapsedRealtime())
            .putString(KEY_PROCESS_SESSION_ID, processSessionId)
            .putString(KEY_BOOT_SESSION_ID, bootSessionId)
            .commit()
        BridgeEventStore.recordDetailedThrottled(
            context = appContext,
            category = "lifecycle",
            throttleKey = "main_process_created",
            stage = "main_process_created",
            outcome = "OK",
            summary = "闭环助手主进程启动正常（聚合采样）",
            details = mapOf(
                "processName" to ProcessUtils.currentProcessName(appContext),
                "processSessionId" to processSessionId,
                "bootSessionId" to bootSessionId
            ),
            minIntervalMillis = 6 * 60 * 60_000L
        )
    }

    private fun recordCurrentStartReason(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        runCatching {
            context.getSystemService(ActivityManager::class.java)
                .getHistoricalProcessStartReasons(10)
                .firstOrNull { it.pid == Process.myPid() }
        }.onSuccess { start ->
            if (start == null) return@onSuccess
            val details = mapOf(
                "reason" to start.reason,
                "startType" to start.startType,
                "startupState" to start.startupState,
                "processName" to start.processName,
                "wasForceStopped" to start.wasForceStopped(),
                "intentAction" to start.intent?.action
            )
            if (start.wasForceStopped()) {
                BridgeEventStore.recordCriticalSync(
                    context,
                    category = "lifecycle",
                    stage = "process_start_reason",
                    outcome = "FORCE_STOP_RECOVERY",
                    summary = "闭环助手从系统停止状态恢复启动",
                    details = details
                )
            } else {
                BridgeEventStore.recordDetailedThrottled(
                    context = context,
                    category = "lifecycle",
                    throttleKey = "process_start_reason_${start.reason}_${start.startType}",
                    stage = "process_start_reason",
                    outcome = "RECORDED",
                    summary = "已记录闭环助手启动来源（聚合采样）",
                    details = details,
                    minIntervalMillis = 6 * 60 * 60_000L
                )
            }
        }.onFailure { error ->
            BridgeEventStore.recordDetailed(
                context,
                category = "lifecycle",
                stage = "process_start_reason",
                outcome = "INSPECTION_FAILED",
                summary = "本次启动来源读取失败：${error.javaClass.simpleName}",
                details = mapOf("message" to error.message)
            )
        }
    }

    private fun recordPreviousExitReasons(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val lastRecorded = preferences.getLong(KEY_LAST_EXIT_REASON_TIMESTAMP, 0L)
        val hasSignatureCheckpoint = preferences.contains(KEY_LAST_EXIT_REASON_SIGNATURES)
        val signaturesAtCheckpoint = preferences
            .getStringSet(KEY_LAST_EXIT_REASON_SIGNATURES, emptySet())
            .orEmpty()
            .toMutableSet()
        val exits = runCatching {
            context.getSystemService(ActivityManager::class.java)
                .getHistoricalProcessExitReasons(context.packageName, 0, 50)
                .filter { exit ->
                    exit.timestamp > lastRecorded ||
                        (hasSignatureCheckpoint && exit.timestamp == lastRecorded &&
                            exitSignature(exit) !in signaturesAtCheckpoint)
                }
                .sortedBy { it.timestamp }
        }.getOrElse { error ->
            BridgeEventStore.recordDetailed(
                context,
                "lifecycle",
                "previous_process_exit",
                "INSPECTION_FAILED",
                "上次进程退出原因读取失败：${error.javaClass.simpleName}",
                mapOf("message" to error.message)
            )
            return
        }
        var newestPersisted = lastRecorded
        val newestSignatures = signaturesAtCheckpoint
        for ((index, exit) in exits.withIndex()) {
            val signature = exitSignature(exit)
            val reasonLabel = exitReasonLabel(exit.reason)
            val impact = ProcessExitImpactPolicy.assess(
                appPackage = context.packageName,
                processName = exit.processName,
                reason = exit.reason,
                importance = exit.importance,
                description = exit.description
            )
            val trace = readExitTrace(context, exit)
            val persisted = BridgeEventStore.recordCriticalSync(
                context,
                "lifecycle",
                "previous_process_exit",
                "EXIT_${reasonLabel}",
                impact.summary,
                mapOf(
                    "exitClassificationVersion" to 1,
                    "exitTimestamp" to exit.timestamp,
                    "processName" to exit.processName,
                    "processRole" to impact.processRole.name,
                    "exitImpact" to impact.impact.name,
                    "requiresAttention" to impact.requiresAttention,
                    "reason" to exit.reason,
                    "status" to exit.status,
                    "importance" to exit.importance,
                    "pssKb" to exit.pss,
                    "rssKb" to exit.rss,
                    "description" to exit.description?.take(500),
                    "reasonLabel" to reasonLabel,
                    "exitTrace" to trace,
                    "exitTraceAvailable" to (trace != null),
                    "exitIndexInInspection" to index,
                    "exitCountInInspection" to exits.size,
                    "inspectionStartedAfterTimestamp" to lastRecorded
                )
            )
            if (!persisted) break
            if (exit.timestamp > newestPersisted) {
                newestPersisted = exit.timestamp
                newestSignatures.clear()
            }
            newestSignatures += signature
            val checkpointCommitted = preferences.edit()
                .putLong(KEY_LAST_EXIT_REASON_TIMESTAMP, newestPersisted)
                .putStringSet(KEY_LAST_EXIT_REASON_SIGNATURES, newestSignatures.toSet())
                .commit()
            if (!checkpointCommitted) {
                BridgeEventStore.recordSubsystemFailureThrottled(
                    context = context,
                    subsystem = "runtime_diagnostics",
                    operation = "persist_exit_checkpoint",
                    error = IllegalStateException("SharedPreferences commit returned false"),
                    safeDetails = mapOf(
                        "exitTimestamp" to exit.timestamp,
                        "exitSignatureCount" to newestSignatures.size
                    )
                )
                break
            }
        }
    }

    fun recordForeground(context: Context) {
        val appContext = context.applicationContext
        setAppForegroundState(appContext, true)
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_FOREGROUND_AT, System.currentTimeMillis()).apply()
        BridgeEventStore.recordDetailedThrottled(
            appContext,
            category = "lifecycle",
            throttleKey = "app_foreground",
            stage = "app_foreground",
            outcome = "OK",
            summary = "闭环助手进入前台（健康采样）",
            minIntervalMillis = 6 * 60 * 60_000L
        )
    }

    fun recordBackground(context: Context) {
        val appContext = context.applicationContext
        setAppForegroundState(appContext, false)
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_BACKGROUND_AT, System.currentTimeMillis()).apply()
        BridgeEventStore.recordDetailedThrottled(
            appContext,
            category = "lifecycle",
            throttleKey = "app_background",
            stage = "app_background",
            outcome = "OK",
            summary = "闭环助手进入后台（健康采样）",
            minIntervalMillis = 6 * 60 * 60_000L
        )
    }

    fun recordCrash(context: Context, thread: Thread, error: Throwable) {
        val appContext = context.applicationContext ?: context
        val preferences = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val startupStage = preferences.getString(KEY_STARTUP_STAGE, null)
        val stack = RuntimeCrashCachePolicy.stackSummary(error)
        val rootCause = generateSequence(error) { current ->
            current.cause?.takeUnless { cause -> cause === current }
        }.take(16).last()
        synchronized(crashCacheLock) {
            preferences.edit()
                .putLong(KEY_LAST_CRASH_AT, System.currentTimeMillis())
                .putString(KEY_LAST_CRASH_TYPE, error.javaClass.name.take(256))
                .remove(KEY_LAST_CRASH_MESSAGE)
                .putString(KEY_LAST_CRASH_STACK, stack)
                .putString(KEY_LAST_CRASH_STARTUP_STAGE, startupStage)
                .commit()
        }
        // Cross-process state is useful but not allowed to precede the database-free crash marker.
        runCatching { setAppForegroundState(appContext, false) }
        BridgeEventStore.recordCriticalSync(
            appContext,
            category = "lifecycle",
            stage = "main_process_crash",
            outcome = "FAILED",
            summary = "闭环助手主进程异常：${error.javaClass.simpleName}",
            details = mapOf(
                "crashThread" to thread.name,
                "errorClass" to error.javaClass.name,
                "rootCauseClass" to rootCause.javaClass.name,
                "startupStage" to startupStage,
                "stackTrace" to stack
            )
        )
    }

    /** Called from existing local-log maintenance, never from an additional timer/worker. */
    fun pruneExpired(context: Context, now: Long = System.currentTimeMillis()) {
        synchronized(crashCacheLock) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val expiredKeys = RuntimeCrashCachePolicy.expiredKeys(prefs.getLong(KEY_LAST_CRASH_AT, 0L), now)
            val presentExpiredKeys = expiredKeys.filter(prefs::contains)
            if (presentExpiredKeys.isNotEmpty()) {
                prefs.edit().apply { presentExpiredKeys.forEach { remove(it) } }.commit()
                return
            }
            // Also compact any in-window legacy crash without retaining its raw message.
            val oldStack = prefs.getString(KEY_LAST_CRASH_STACK, null)
            val safeStack = RuntimeCrashCachePolicy.sanitizedStack(oldStack)
            if (prefs.contains(KEY_LAST_CRASH_MESSAGE) || oldStack != safeStack) {
                prefs.edit().remove(KEY_LAST_CRASH_MESSAGE).apply {
                    if (safeStack == null) remove(KEY_LAST_CRASH_STACK)
                    else putString(KEY_LAST_CRASH_STACK, safeStack)
                }.commit()
            }
        }
    }

    fun lifecycle(context: Context): Map<String, Any?> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val startedElapsed = prefs.getLong(KEY_PROCESS_STARTED_ELAPSED, 0L)
        val nowElapsed = SystemClock.elapsedRealtime()
        val sameBoot = prefs.getString(KEY_BOOT_SESSION_ID, null) == bootSessionId()
        return linkedMapOf(
            "processStartedAt" to prefs.getLong(KEY_PROCESS_STARTED_AT, 0L).takeIf { it > 0L },
            "processUptimeMs" to (nowElapsed - startedElapsed)
                .takeIf { sameBoot && startedElapsed in 1..nowElapsed },
            "processSessionId" to prefs.getString(KEY_PROCESS_SESSION_ID, null),
            "bootSessionId" to prefs.getString(KEY_BOOT_SESSION_ID, null),
            "lastForegroundAt" to prefs.getLong(KEY_FOREGROUND_AT, 0L).takeIf { it > 0L },
            "lastBackgroundAt" to prefs.getLong(KEY_BACKGROUND_AT, 0L).takeIf { it > 0L },
            "startupStage" to prefs.getString(KEY_STARTUP_STAGE, null),
            "startupStageAt" to prefs.getLong(KEY_STARTUP_STAGE_AT, 0L).takeIf { it > 0L },
            "startupFailureStage" to prefs.getString(KEY_STARTUP_FAILURE_STAGE, null),
            "startupFailureAt" to prefs.getLong(KEY_STARTUP_FAILURE_AT, 0L).takeIf { it > 0L },
            "startupFailureType" to prefs.getString(KEY_STARTUP_FAILURE_TYPE, null)
        )
    }

    fun lastCrash(context: Context): Map<String, Any?> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return linkedMapOf(
            "at" to prefs.getLong(KEY_LAST_CRASH_AT, 0L).takeIf { it > 0L },
            "type" to prefs.getString(KEY_LAST_CRASH_TYPE, null),
            "message" to prefs.getString(KEY_LAST_CRASH_MESSAGE, null),
            "stack" to prefs.getString(KEY_LAST_CRASH_STACK, null),
            "startupStage" to prefs.getString(KEY_LAST_CRASH_STARTUP_STAGE, null)
        )
    }

    fun setAppForegroundState(context: Context, foreground: Boolean) {
        BridgeStateStore.putBoolean(context.applicationContext, STATE_APP_FOREGROUND, foreground)
    }

    fun isAppForeground(context: Context): Boolean =
        BridgeStateStore.getBoolean(context.applicationContext, STATE_APP_FOREGROUND) == true

    private fun bootSessionId(): String = runCatching {
        File("/proc/sys/kernel/random/boot_id").readText().trim().takeIf { it.isNotBlank() }
    }.getOrNull() ?: "boot-${(System.currentTimeMillis() - SystemClock.elapsedRealtime()) / 60_000L}"

    @RequiresApi(Build.VERSION_CODES.R)
    private fun exitSignature(exit: android.app.ApplicationExitInfo): String = listOf(
        exit.timestamp,
        exit.processName.orEmpty(),
        exit.reason,
        exit.status,
        exit.importance,
        exit.description.orEmpty().hashCode()
    ).joinToString(":")

    @RequiresApi(Build.VERSION_CODES.R)
    private fun readExitTrace(
        context: Context,
        exit: android.app.ApplicationExitInfo
    ): String? = runCatching {
        exit.traceInputStream?.use { input ->
            val bytes = ByteArray(MAX_EXIT_TRACE_BYTES)
            var total = 0
            while (total < bytes.size) {
                val count = input.read(bytes, total, bytes.size - total)
                if (count <= 0) break
                total += count
            }
            String(bytes, 0, total, Charsets.UTF_8).takeIf { it.isNotBlank() }
        }
    }.onFailure { error ->
        BridgeEventStore.recordSubsystemFailureThrottled(
            context = context,
            subsystem = "runtime_diagnostics",
            operation = "read_exit_trace",
            error = error,
            safeDetails = mapOf(
                "exitTimestamp" to exit.timestamp,
                "exitReason" to exit.reason,
                "traceContentIncluded" to false
            )
        )
    }.getOrNull()

    private fun exitReasonLabel(reason: Int): String = when (reason) {
        android.app.ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
        android.app.ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
        android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
        android.app.ApplicationExitInfo.REASON_CRASH -> "CRASH"
        android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
        android.app.ApplicationExitInfo.REASON_ANR -> "ANR"
        android.app.ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INITIALIZATION_FAILURE"
        android.app.ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
        android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE"
        android.app.ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
        android.app.ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
        android.app.ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
        android.app.ApplicationExitInfo.REASON_OTHER -> "OTHER"
        else -> "UNKNOWN_$reason"
    }

    private const val MAX_EXIT_TRACE_BYTES = 16_000
}
