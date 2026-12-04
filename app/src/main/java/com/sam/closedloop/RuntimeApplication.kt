package com.sam.closedloop

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import com.sam.closedloop.data.BridgeEventStore
import com.sam.closedloop.sync.RuntimeDiagnosticsStore
import com.sam.closedloop.notification.AssistantNotificationManager
import com.sam.closedloop.notification.BridgeRecoveryScheduler
import com.sam.closedloop.notification.AppBuildRecoveryMarker
import com.sam.closedloop.notification.GlucoseRingerModeMonitor
import com.sam.closedloop.notification.GlucoseAlertManager
import com.sam.closedloop.data.NotificationListenerHealthStore
import com.sam.closedloop.data.PrivacyConsentStore
import com.sam.closedloop.ui.ThemePreferenceStore

open class RuntimeApplication : Application() {
    private var crashRecorderInstalled = false

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        val bridgeProcess = runCatching { ProcessUtils.isBridgeProcess(base) }.getOrDefault(false)
        // Application.attachBaseContext runs before Android installs AndroidX Startup providers.
        // Keep this hook database-free so provider initialization failures remain observable.
        installCrashRecorder(bridgeProcess)
        RuntimeDiagnosticsStore.recordStartupStage(
            base,
            if (bridgeProcess) "BRIDGE_ATTACH_BASE_CONTEXT" else "MAIN_ATTACH_BASE_CONTEXT"
        )
    }

    override fun onCreate() {
        super.onCreate()
        RuntimeDiagnosticsStore.recordStartupStage(this, "APPLICATION_ON_CREATE_ENTER")
        try {
            initializeApplication()
        } catch (error: Exception) {
            // Persisted diagnostics and optional Android integrations must never make every app
            // entry point unavailable. Stop this initialization pass and fail closed; the Activity
            // or framework component can still start and expose the recorded failure.
            RuntimeDiagnosticsStore.recordStartupFailure(
                this,
                "APPLICATION_INITIALIZATION_FAILED",
                error
            )
        }
    }

    private fun initializeApplication() {
        val themeFailure = try {
            ThemePreferenceStore.apply(this)
            null
        } catch (error: Exception) {
            error
        }
        val bridgeProcess = ProcessUtils.isBridgeProcess(this)
        try {
            BridgeEventStore.recoverEmergencyJournal(this)
        } catch (error: Exception) {
            RuntimeDiagnosticsStore.recordStartupFailure(
                this,
                "EMERGENCY_JOURNAL_RECOVERY_FAILED",
                error
            )
        }
        if (themeFailure != null) {
            // The manifest theme remains a safe fallback. Appearance failure must never make the
            // glucose bridge or the main Activity unavailable.
            RuntimeDiagnosticsStore.recordStartupFailure(this, "THEME_APPLY_FAILED", themeFailure)
        }
        if (bridgeProcess) {
            // Never initialize network callbacks or WorkManager scheduling here. The bridge
            // process owns only the local notification, glucose, alarm, and AAPS safety lane.
            // A newly created bridge process cannot inherit the previous process's "connected"
            // result. Android may preserve that preference across an APK replacement even when
            // the NotificationListenerService has not actually rebound yet.
            NotificationListenerHealthStore.markProcessStarted(this)
            BridgeEventStore.recordDetailed(
                this,
                "lifecycle",
                "bridge_process_created",
                "OK",
                "血糖桥接独立进程已启动",
                mapOf("processName" to ProcessUtils.currentProcessName(this))
            )
            if (!PrivacyConsentStore.isAccepted(this)) {
                RuntimeDiagnosticsStore.recordStartupStage(this, "BRIDGE_APPLICATION_READY")
                return
            }
            GlucoseRingerModeMonitor.register(this)
            GlucoseAlertManager.restoreCriticalLowAlarmIfNeeded(this)
            RuntimeDiagnosticsStore.recordStartupStage(this, "BRIDGE_APPLICATION_READY")
            return
        }
        AssistantNotificationManager.clearRetiredServiceNotifications(this)
        com.sam.closedloop.inventory.InventoryForeground.install(this)
        RuntimeDiagnosticsStore.recordProcessStart(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var startedActivities = 0

            override fun onActivityStarted(activity: Activity) {
                startedActivities++
                if (startedActivities == 1) {
                    RuntimeDiagnosticsStore.setAppForegroundState(this@RuntimeApplication, true)
                }
            }

            override fun onActivityStopped(activity: Activity) {
                startedActivities = (startedActivities - 1).coerceAtLeast(0)
                if (startedActivities == 0 && !activity.isChangingConfigurations) {
                    RuntimeDiagnosticsStore.setAppForegroundState(this@RuntimeApplication, false)
                }
            }

            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        if (PrivacyConsentStore.isAccepted(this)) {
            GlucoseRingerModeMonitor.register(this)
            val buildRecovery = AppBuildRecoveryMarker.consume(this)
            BridgeRecoveryScheduler.restoreIfConsented(
                this,
                if (buildRecovery.updatedInPlace) {
                    "process_created_after_package_replaced"
                } else {
                    "process_created"
                }
            )

        }
        RuntimeDiagnosticsStore.recordStartupStage(this, "MAIN_APPLICATION_READY")
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level !in REPORTED_MEMORY_PRESSURE_LEVELS) return
        BridgeEventStore.recordDetailedThrottled(
            context = this,
            category = "lifecycle",
            throttleKey = "memory_pressure_${ProcessUtils.currentProcessName(this)}_$level",
            stage = "memory_pressure",
            outcome = "MEMORY_PRESSURE",
            summary = "系统通知闭环助手释放内存",
            details = mapOf(
                "processName" to ProcessUtils.currentProcessName(this),
                "trimLevel" to level,
                "runtimeFreeBytes" to Runtime.getRuntime().freeMemory(),
                "runtimeTotalBytes" to Runtime.getRuntime().totalMemory(),
                "runtimeMaxBytes" to Runtime.getRuntime().maxMemory()
            ),
            minIntervalMillis = 30 * 60_000L
        )
    }

    override fun onLowMemory() {
        super.onLowMemory()
        BridgeEventStore.recordCriticalSync(
            context = this,
            category = "lifecycle",
            stage = "memory_pressure",
            outcome = "LOW_MEMORY_CRITICAL",
            summary = "系统报告闭环助手处于严重低内存状态",
            details = mapOf(
                "processName" to ProcessUtils.currentProcessName(this),
                "runtimeFreeBytes" to Runtime.getRuntime().freeMemory(),
                "runtimeTotalBytes" to Runtime.getRuntime().totalMemory(),
                "runtimeMaxBytes" to Runtime.getRuntime().maxMemory()
            )
        )
    }

    private fun installCrashRecorder(bridgeProcess: Boolean) {
        if (crashRecorderInstalled) return
        crashRecorderInstalled = true
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                if (bridgeProcess) {
                    BridgeEventStore.recordCriticalSync(
                        this,
                        "lifecycle",
                        "bridge_process_crash",
                        "FAILED",
                        "血糖桥接进程异常：${error.javaClass.simpleName}",
                        mapOf(
                            "thread" to thread.name,
                            "errorClass" to error.javaClass.name,
                            "message" to error.message,
                            "stackTrace" to error.stackTraceToString().take(16_000)
                        )
                    )
                } else {
                    RuntimeDiagnosticsStore.recordCrash(this, thread, error)
                }
            }
            previousHandler?.uncaughtException(thread, error)
        }
    }

    private companion object {
        val REPORTED_MEMORY_PRESSURE_LEVELS = setOf(
            android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW,
            android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,
            android.content.ComponentCallbacks2.TRIM_MEMORY_MODERATE,
            android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE
        )
    }
}
