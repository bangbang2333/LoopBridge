package com.sam.closedloop.notification

import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import androidx.core.content.ContextCompat
import com.sam.closedloop.data.BridgeEventStore
import com.sam.closedloop.data.GlucoseSourceStore
import com.sam.closedloop.data.NotificationListenerHealthStore
import com.sam.closedloop.data.PrivacyConsentStore
import com.sam.closedloop.overlay.FloatingGlucoseOverlayController
import com.sam.closedloop.overlay.FloatingGlucoseOverlayStore
import com.sam.closedloop.sync.RuntimeDiagnosticsStore

/**
 * Keeps the small :bridge process alive independently from UI and network work.
 *
 * Runtime listener recovery follows Android's documented sequence: request an explicit unbind,
 * wait for NotificationManager to release the old connection, request a rebind, then require a
 * new listener heartbeat before declaring recovery successful. This deliberately never changes
 * the user's notification-access grant or the component enabled state.
 */
open class RuntimeService : Service() {
    private lateinit var controlThread: HandlerThread
    private lateinit var controlHandler: Handler
    private val mainHandler = Handler(Looper.getMainLooper())
    private var floatingOverlayController: FloatingGlucoseOverlayController? = null
    private var floatingOverlayReceiverRegistered = false
    private var serviceStartedElapsed = 0L
    private var recoveryInProgress = false
    private var recoveryAttempt = 0
    private var recoveryStartedAt = 0L
    private var recoveryBaselineHeartbeat = 0L
    private var recoveryReason = ""
    private var recoveryConfirmationPending = false

    private val floatingOverlayReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                NotificationPipelineService.ACTION_GLUCOSE_UPDATED,
                FloatingGlucoseOverlayStore.ACTION_SETTINGS_CHANGED,
                Intent.ACTION_SCREEN_OFF,
                Intent.ACTION_SCREEN_ON,
                Intent.ACTION_CONFIGURATION_CHANGED ->
                    floatingOverlayController?.refresh()
            }
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            try {
                if (!localCoreBootstrapAllowed(this@RuntimeService)) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return
                }
                if (!isNotificationListenerEnabled(this@RuntimeService)) {
                    BridgeEventStore.recordDetailed(
                        this@RuntimeService,
                        category = "listener",
                        stage = "bridge_keep_alive",
                        outcome = "STOPPED",
                        summary = "通知使用权已关闭，桥接常驻服务停止"
                    )
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return
                }

                SourceAppAutoRecovery.requestCheck(this@RuntimeService, "keep_alive_tick")
                BridgePeriodicStatusRefresh.runIfDue {
                    AssistantPersistentStatusNotification.refresh(
                        this@RuntimeService,
                        "keep_alive_tick",
                        listenerInitializationGraceMillis = remainingStartupGraceMillis()
                    )
                }
                mainHandler.post { floatingOverlayController?.refresh() }
                recoverListenerIfNeeded("keep_alive_tick")
            } catch (error: Throwable) {
                BridgeEventStore.recordDetailed(
                    this@RuntimeService,
                    category = "lifecycle",
                    stage = "bridge_keep_alive_tick",
                    outcome = "FAILED",
                    summary = "桥接常驻检查异常：${error.javaClass.simpleName}",
                    details = mapOf(
                        "errorClass" to error.javaClass.name,
                        "message" to error.message,
                        "stackTrace" to error.stackTraceToString().take(8_000)
                    )
                )
            } finally {
                if (::controlHandler.isInitialized) {
                    controlHandler.postDelayed(this, TICK_INTERVAL_MILLIS)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        serviceStartedElapsed = SystemClock.elapsedRealtime()
        controlThread = HandlerThread("bridge-keep-alive-control").also { it.start() }
        controlHandler = Handler(controlThread.looper)
        if (!localCoreBootstrapAllowed(this)) {
            // Satisfy startForegroundService() even if data was cleared between scheduling and
            // creation. Renewable entitlement is intentionally not part of this bootstrap gate.
            AssistantPersistentStatusNotification.ensureForeground(this, "bootstrap_incomplete")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        // Persisted schedule metadata must not masquerade as a live AlarmManager entry. Service
        // creation is infrequent, so concretely reasserting the one-shot recovery alarm here is
        // cheap and independent of the main process's WorkManager lifecycle.
        BridgeRecoveryScheduler.refreshRecoveryAlarm(
            this,
            reason = "bridge_keep_alive_created",
            force = true
        )
        // This must happen immediately after startForegroundService(), even when the visible
        // status text is identical to the notification previously published by the listener.
        AssistantPersistentStatusNotification.ensureForeground(
            this,
            "keep_alive_created",
            listenerInitializationGraceMillis = STARTUP_GRACE_MILLIS
        )
        floatingOverlayController = FloatingGlucoseOverlayController(this)
        ContextCompat.registerReceiver(
            this,
            floatingOverlayReceiver,
            IntentFilter().apply {
                addAction(NotificationPipelineService.ACTION_GLUCOSE_UPDATED)
                addAction(FloatingGlucoseOverlayStore.ACTION_SETTINGS_CHANGED)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_CONFIGURATION_CHANGED)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        floatingOverlayReceiverRegistered = true
        floatingOverlayController?.refresh()
        GlucoseAlertManager.restoreCriticalLowAlarmIfNeeded(this)
        BridgeEventStore.recordDetailed(
            this,
            category = "lifecycle",
            stage = "bridge_keep_alive_created",
            outcome = "OK",
            summary = "血糖桥接常驻服务已启动"
        )
        controlHandler.post(ticker)
        controlHandler.postDelayed(
            { recoverListenerIfNeeded("keep_alive_initial_check") },
            STARTUP_GRACE_MILLIS
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!localCoreBootstrapAllowed(this)) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val reason = intent?.getStringExtra(EXTRA_REASON) ?: "system_restart"
        val forceRecovery = intent?.getBooleanExtra(EXTRA_FORCE_RECOVERY, false) == true
        val foregroundRefresh = intent?.getBooleanExtra(EXTRA_FOREGROUND_REFRESH, false) == true
        val sourceRecoveryCheck = intent?.getBooleanExtra(EXTRA_SOURCE_RECOVERY_CHECK, false) == true
        val expectedSourcePackage = intent?.getStringExtra(EXTRA_EXPECTED_SOURCE_PACKAGE)
        BridgeEventStore.recordDetailedThrottled(
            this,
            category = "lifecycle",
            throttleKey = "bridge_keep_alive_start_$reason",
            stage = "bridge_keep_alive_start",
            outcome = "STARTED",
            summary = "桥接常驻服务收到启动请求",
            details = mapOf("reason" to reason, "startId" to startId,
                "foregroundRefresh" to foregroundRefresh, "sourceRecoveryCheck" to sourceRecoveryCheck),
            minIntervalMillis = 5 * 60_000L
        )
        if (::controlHandler.isInitialized) {
            // Protect just the explicit UI-to-control handoff. The source scan acquires its
            // own bounded transaction lease; never hold this while waiting for a new reading.
            val foregroundLease = if (foregroundRefresh && explicitRecoveryAllowed(this)) {
                runCatching { BridgeCpuWakeLock.acquireLease(this, "foreground_refresh_handoff",
                    "foreground:$startId:${SystemClock.elapsedRealtime()}", 6_000L) }.getOrNull()
            } else null
            val posted = controlHandler.post {
                try {
                    if (foregroundRefresh && explicitRecoveryAllowed(this)) {
                        // This executes in :bridge. A UI-process static listener instance cannot
                        // query the system, even when the persisted connection is healthy.
                        val scanRequested = NotificationPipelineService.requestSelectedSourceRefresh(reason)
                        if (!scanRequested || ListenerRecoveryCoordinator.isActive(this) ||
                            !NotificationListenerHealthStore.snapshot(this)
                                .isFresh(System.currentTimeMillis(), LISTENER_FRESH_MILLIS)
                        ) {
                            // Join/resume the existing incident, including an overdue step. Never
                            // tear down a healthy connection merely because the app was opened.
                            ListenerRecoveryCoordinator.request(this, reason, force = false)
                        }
                    } else {
                        recoverListenerIfNeeded(reason, forceRecovery)
                    }
                    if (sourceRecoveryCheck && explicitRecoveryAllowed(this) &&
                        expectedSourcePackage != null &&
                        GlucoseSourceStore.selectedPackageForOutput(this) == expectedSourcePackage
                    ) {
                        SourceAppAutoRecovery.requestCheck(this, reason, expectedSourcePackage)
                    }
                } finally {
                    foregroundLease?.release("FOREGROUND_HANDOFF_FINISHED")
                }
            }
            if (!posted) foregroundLease?.release("CONTROL_HANDLER_REJECTED")
        }
        floatingOverlayController?.refresh()
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        if (::controlHandler.isInitialized) controlHandler.removeCallbacksAndMessages(null)
        if (::controlThread.isInitialized) controlThread.quitSafely()
        if (floatingOverlayReceiverRegistered) {
            runCatching { unregisterReceiver(floatingOverlayReceiver) }
            floatingOverlayReceiverRegistered = false
        }
        floatingOverlayController?.destroy()
        floatingOverlayController = null
        BridgeEventStore.recordDetailed(
            this,
            category = "lifecycle",
            stage = "bridge_keep_alive_destroyed",
            outcome = "WARNING",
            summary = "血糖桥接常驻服务已销毁"
        )
        // Do not release the process-wide lock here: if the listener is still bound it owns
        // the same lock. Android releases it automatically when the process itself dies.
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun remainingStartupGraceMillis(): Long =
        (STARTUP_GRACE_MILLIS -
            (SystemClock.elapsedRealtime() - serviceStartedElapsed).coerceAtLeast(0L))
            .coerceAtLeast(0L)

    private fun recoverListenerIfNeeded(
        reason: String,
        force: Boolean = false,
        staleConfirmed: Boolean = false
    ) {
        if (!isNotificationListenerEnabled(this)) return
        val initialHealth = NotificationListenerHealthStore.snapshot(this)
        if (initialHealth.isFresh(System.currentTimeMillis(), LISTENER_FRESH_MILLIS)) return
        if (recoveryInProgress) return
        if (ListenerRecoveryCoordinator.request(this, reason, force)) return
        if (!force && SystemClock.elapsedRealtime() - serviceStartedElapsed < STARTUP_GRACE_MILLIS) return

        val now = System.currentTimeMillis()
        val prefs = getSharedPreferences(RECOVERY_PREFS, Context.MODE_PRIVATE)
        val lastRecoveryAt = prefs.getLong(KEY_LAST_RECOVERY_AT, 0L)
        val lastForcedRecoveryAt = prefs.getLong(KEY_LAST_FORCED_RECOVERY_AT, 0L)
        val explicitlyDisconnected = !initialHealth.connected
        val directDisconnectSignal = explicitlyDisconnected && reason == "listener_disconnected"
        if (force && now - lastForcedRecoveryAt < FORCED_RECOVERY_COOLDOWN_MILLIS) return
        if (!force && !directDisconnectSignal && now - lastRecoveryAt < RECOVERY_COOLDOWN_MILLIS) return
        // A foreground request can race the listener's first successful connection after an
        // install or process restart. Confirm staleness even for a forced request; otherwise
        // the recovery itself can tear down the healthy listener that just connected.
        if (ListenerRecoveryPolicy.needsFreshnessConfirmation(
                directDisconnectSignal = directDisconnectSignal,
                // Package replacement has already killed the old binding. Waiting three minutes
                // for its persisted heartbeat to expire recreates the post-update sync outage.
                staleConfirmed = staleConfirmed || reason.contains("package_replaced")
            )
        ) {
            if (recoveryConfirmationPending) return
            recoveryConfirmationPending = true
            controlHandler.postDelayed({
                recoveryConfirmationPending = false
                val confirmedHealth = NotificationListenerHealthStore.snapshot(this)
                val confirmedAt = System.currentTimeMillis()
                if (confirmedHealth.isFresh(confirmedAt, LISTENER_FRESH_MILLIS)) {
                    BridgeEventStore.recordDetailedThrottled(
                        this,
                        category = "listener",
                        throttleKey = "listener_recovery_race_suppressed",
                        stage = "listener_recovery",
                        outcome = "SUPPRESSED",
                        summary = "复核时监听心跳已恢复，取消系统级重连",
                        details = mapOf(
                            "reason" to reason,
                            "initialHeartbeatAt" to initialHealth.lastHeartbeatMillis,
                            "confirmedHeartbeatAt" to confirmedHealth.lastHeartbeatMillis,
                            "confirmedHeartbeatAgeMillis" to
                                (confirmedAt - confirmedHealth.lastHeartbeatMillis).coerceAtLeast(0L)
                        ),
                        minIntervalMillis = 60_000L
                    )
                } else {
                    recoverListenerIfNeeded(reason, force = force, staleConfirmed = true)
                }
            }, RECOVERY_STALE_CONFIRMATION_MILLIS)
            return
        }

        recoveryInProgress = true
        recoveryAttempt = 1
        recoveryStartedAt = now
        recoveryBaselineHeartbeat = NotificationListenerHealthStore.getLastHeartbeatMillis(this)
        recoveryReason = reason
        prefs.edit()
            .putLong(KEY_LAST_RECOVERY_AT, now)
            .apply { if (force) putLong(KEY_LAST_FORCED_RECOVERY_AT, now) }
            .commit()
        BridgeEventStore.recordDetailed(
            this,
            category = "listener",
            stage = "listener_recovery",
            outcome = "STARTED",
            summary = "通知监听心跳超时，开始系统级重连",
            details = recoveryDetails() + mapOf("forced" to force)
        )
        runOfficialRecoveryAttempt()
    }

    private fun runOfficialRecoveryAttempt() {
        val component = ComponentName(this, GlucoseNotificationListenerService::class.java)
        // Keep the disconnect write bound to the listener generation that this recovery
        // attempt actually observed. A late unbind completion must never mark a newer
        // framework connection as disconnected.
        val expectedConnectionGeneration =
            NotificationListenerHealthStore.snapshot(this).connectionGeneration
        val unbindMode: String
        val unbindRequested = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            NotificationPipelineService.prepareForControlledSystemRestart()
            unbindMode = "static_request_unbind"
            runCatching {
                NotificationListenerService.requestUnbind(component)
                true
            }.onFailure {
                NotificationPipelineService.cancelControlledSystemRestart()
            }.getOrDefault(false)
        } else {
            unbindMode = "listener_instance_request_unbind"
            NotificationPipelineService.requestControlledUnbind(
                "$recoveryReason#$recoveryAttempt"
            )
        }

        if (unbindRequested) {
            NotificationListenerHealthStore.markDisconnected(
                this,
                expectedConnectionGeneration = expectedConnectionGeneration.takeIf { it > 0L }
            )
        }
        BridgeEventStore.recordDetailed(
            this,
            category = "listener",
            stage = "listener_controlled_unbind",
            outcome = if (unbindRequested) "REQUESTED" else "UNAVAILABLE",
            summary = if (unbindRequested) {
                "已按系统接口请求解除旧监听绑定"
            } else {
                "当前没有可主动解绑的监听实例，将直接请求绑定"
            },
            details = recoveryDetails() + mapOf("unbindMode" to unbindMode)
        )

        controlHandler.postDelayed({
            requestSystemRebind(component)
            controlHandler.postDelayed(
                { verifyRecoveryOrRetry() },
                RECOVERY_VERIFY_DELAY_MILLIS
            )
        }, LISTENER_UNBIND_SETTLE_MILLIS)
    }

    private fun requestSystemRebind(component: ComponentName) {
        runCatching { NotificationListenerService.requestRebind(component) }
            .onSuccess {
                BridgeEventStore.recordDetailed(
                    this,
                    category = "listener",
                    stage = "listener_controlled_rebind",
                    outcome = "REQUESTED",
                    summary = "旧绑定释放后已请求系统重新绑定通知监听",
                    details = recoveryDetails()
                )
            }
            .onFailure { error ->
                BridgeEventStore.recordDetailed(
                    this,
                    category = "listener",
                    stage = "listener_controlled_rebind",
                    outcome = "FAILED",
                    summary = "通知监听重绑请求失败：${error.javaClass.simpleName}",
                    details = recoveryDetails() + mapOf(
                        "errorClass" to error.javaClass.name,
                        "message" to error.message
                    )
                )
            }
    }

    private fun verifyRecoveryOrRetry() {
        if (!recoveryInProgress) return
        val currentHeartbeat = NotificationListenerHealthStore.getLastHeartbeatMillis(this)
        val recovered = currentHeartbeat > recoveryBaselineHeartbeat &&
            NotificationListenerHealthStore.isFresh(this, LISTENER_FRESH_MILLIS)
        if (recovered) {
            AssistantNotificationManager.clearListenerProblem(this)
            BridgeEventStore.recordDetailed(
                this,
                category = "listener",
                stage = "listener_recovery",
                outcome = "VERIFIED",
                summary = "通知监听已重新连接并恢复心跳",
                details = recoveryDetails() + mapOf(
                    "newHeartbeatAt" to currentHeartbeat,
                    "recoveryDurationMillis" to
                        (System.currentTimeMillis() - recoveryStartedAt)
                )
            )
            recoveryInProgress = false
            return
        }

        if (recoveryAttempt < MAX_RECOVERY_ATTEMPTS) {
            if (!RuntimeDiagnosticsStore.isAppForeground(this)) {
                // Surface the actionable notification after the first fast verification;
                // the second recovery attempt continues independently in the background.
                AssistantNotificationManager.notifyListenerProblem(this)
            }
            recoveryAttempt++
            recoveryBaselineHeartbeat = currentHeartbeat
            BridgeEventStore.recordDetailed(
                this,
                category = "listener",
                stage = "listener_recovery",
                outcome = "RETRYING",
                summary = "首次系统重连未恢复心跳，执行第二次完整解绑重绑",
                details = recoveryDetails()
            )
            runOfficialRecoveryAttempt()
            return
        }

        BridgeEventStore.recordDetailed(
            this,
            category = "listener",
            stage = "listener_recovery",
            outcome = "FAILED",
            summary = "两次系统级重连后监听心跳仍未恢复",
            details = recoveryDetails() + mapOf(
                "currentHeartbeatAt" to currentHeartbeat,
                "recoveryDurationMillis" to (System.currentTimeMillis() - recoveryStartedAt)
            )
        )
        recoveryInProgress = false
        AssistantPersistentStatusNotification.refresh(this, "listener_recovery_failed")
        if (!RuntimeDiagnosticsStore.isAppForeground(this)) {
            AssistantNotificationManager.notifyListenerProblem(this)
        }
    }

    private fun recoveryDetails(): Map<String, Any?> {
        val health = NotificationListenerHealthStore.snapshot(this)
        return mapOf(
            "reason" to recoveryReason,
            "attempt" to recoveryAttempt,
            "listenerConnected" to health.connected,
            "heartbeatAgeMillis" to health.lastHeartbeatMillis.takeIf { it > 0L }?.let {
                (System.currentTimeMillis() - it).coerceAtLeast(0L)
            },
            "currentHeartbeatAt" to health.lastHeartbeatMillis,
            "baselineHeartbeatAt" to recoveryBaselineHeartbeat,
            "sdkInt" to Build.VERSION.SDK_INT
        )
    }

    companion object {
        private const val EXTRA_REASON = "reason"
        private const val EXTRA_FORCE_RECOVERY = "force_recovery"
        private const val EXTRA_FOREGROUND_REFRESH = "foreground_refresh"
        private const val EXTRA_SOURCE_RECOVERY_CHECK = "source_recovery_check"
        private const val EXTRA_EXPECTED_SOURCE_PACKAGE = "expected_source_package"
        private const val TICK_INTERVAL_MILLIS = 30_000L
        private const val STARTUP_GRACE_MILLIS = 15_000L
        private const val LISTENER_UNBIND_SETTLE_MILLIS = 750L
        private const val RECOVERY_VERIFY_DELAY_MILLIS = 2_000L
        private const val RECOVERY_STALE_CONFIRMATION_MILLIS = 30_000L
        private const val LISTENER_FRESH_MILLIS =
            ListenerRecoveryPolicy.FRESHNESS_THRESHOLD_MILLIS
        private const val RECOVERY_COOLDOWN_MILLIS = 15 * 60_000L
        private const val FORCED_RECOVERY_COOLDOWN_MILLIS = 30_000L
        private const val MAX_RECOVERY_ATTEMPTS = 2
        private const val RECOVERY_PREFS = "bridge_listener_recovery"
        private const val KEY_LAST_RECOVERY_AT = "last_recovery_at"
        private const val KEY_LAST_FORCED_RECOVERY_AT = "last_forced_recovery_at"

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context, reason: String) {
            startInternal(context, reason, forceRecovery = false)
        }

        fun stop(context: Context) {
            runCatching {
                context.applicationContext.stopService(
                    Intent(context.applicationContext, BridgeKeepAliveService::class.java)
                )
            }
        }

        fun requestImmediateRecovery(context: Context, reason: String) {
            startInternal(context, reason, forceRecovery = true)
        }

        fun requestForegroundRefresh(context: Context, reason: String): Boolean =
            explicitRecoveryAllowed(context) && startInternal(context, reason,
                forceRecovery = false, foregroundRefresh = true)

        /** A main-process worker delegates the actual listener preflight to its owner. */
        fun requestSourceRecoveryCheck(context: Context, reason: String,
            expectedSourcePackage: String): Boolean =
            explicitRecoveryAllowed(context) &&
                GlucoseSourceStore.selectedPackageForOutput(context) == expectedSourcePackage &&
                startInternal(context, reason, forceRecovery = false, sourceRecoveryCheck = true,
                    expectedSourcePackage = expectedSourcePackage)

        private fun startInternal(context: Context, reason: String, forceRecovery: Boolean,
            foregroundRefresh: Boolean = false, sourceRecoveryCheck: Boolean = false,
            expectedSourcePackage: String? = null): Boolean {
            val appContext = context.applicationContext
            if (!localCoreBootstrapAllowed(appContext)) return false
            if (!isNotificationListenerEnabled(appContext)) return false
            val appForeground = RuntimeDiagnosticsStore.isAppForeground(appContext)
            return runCatching {
                ContextCompat.startForegroundService(
                    appContext,
                    Intent(appContext, BridgeKeepAliveService::class.java)
                        .putExtra(EXTRA_REASON, reason)
                        .putExtra(EXTRA_FORCE_RECOVERY, forceRecovery)
                        .putExtra(EXTRA_FOREGROUND_REFRESH, foregroundRefresh)
                        .putExtra(EXTRA_SOURCE_RECOVERY_CHECK, sourceRecoveryCheck)
                        .putExtra(EXTRA_EXPECTED_SOURCE_PACKAGE, expectedSourcePackage)
                )
                true
            }.getOrElse { error ->
                val fallbackRecoveryRequested =
                    error.javaClass.name == "android.app.ForegroundServiceStartNotAllowedException" &&
                        ListenerRecoveryCoordinator.request(
                            appContext,
                            "foreground_service_start_denied_$reason",
                            forceRecovery
                        )
                BridgeEventStore.recordDetailed(
                    appContext,
                    category = "lifecycle",
                    stage = "bridge_keep_alive_start",
                    outcome = "FAILED",
                    summary = "桥接常驻服务启动失败：${error.javaClass.simpleName}",
                    details = mapOf(
                        "reason" to reason,
                        "appForeground" to appForeground,
                        "message" to error.message,
                        "fallbackRecoveryRequested" to fallbackRecoveryRequested
                    )
                )
                false
            }
        }

        private fun explicitRecoveryAllowed(context: Context): Boolean =
            localCoreBootstrapAllowed(context) &&
                 isNotificationListenerEnabled(context)

        private fun localCoreBootstrapAllowed(context: Context): Boolean =
            PrivacyConsentStore.isAccepted(context)
    }
}
