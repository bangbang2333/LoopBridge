package com.sam.closedloop.notification

import android.app.Notification
import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.sam.closedloop.BuildConfig
import com.sam.closedloop.aaps.AapsBroadcastSender
import com.sam.closedloop.aaps.AapsDispatchResult
import com.sam.closedloop.calendar.GlucoseCalendarWriter
import com.sam.closedloop.data.BridgeEventStore
import com.sam.closedloop.data.shouldRetainLocalDiagnostic
import com.sam.closedloop.data.BridgeStateStore
import com.sam.closedloop.data.CriticalLowAlarmStore
import com.sam.closedloop.data.GlucoseHistoryStore
import com.sam.closedloop.data.GlucoseCorrectionStore
import com.sam.closedloop.data.GlucoseMeasurement
import com.sam.closedloop.data.GlucoseSourceStore
import com.sam.closedloop.data.NotificationListenerHealthStore
import com.sam.closedloop.data.PrivacyConsentStore
import com.sam.closedloop.data.SiliconConnectionStore
import com.sam.closedloop.data.SourceNotificationObservationStore
import com.sam.closedloop.health.BridgeHealthEvaluator
import com.sam.closedloop.widget.GlucoseWidgetUpdater
import java.util.UUID
import kotlin.math.abs

open class NotificationPipelineService : NotificationListenerService() {

    private fun completeAcceptedPipeline(completion: AcceptedPipelineCompletion) {
        fun terminal(outcome: String, reason: String, details: Map<String, Any?>) =
            recordCallbackProcessingTerminal(
                sbn = completion.sbn,
                trigger = completion.trigger,
                processingId = completion.processingId,
                callbackReceivedAt = completion.callbackReceivedAt,
                processingStartedAt = completion.processingStartedAt,
                outcome = outcome,
                terminalReason = reason,
                extraDetails = details
            )

        val aapsTerminal = completion.aapsDispatch.processingTerminal
        val processingComplete = completion.canonicalLatestSaved &&
            completion.sourceFreshnessUpdated &&
            completion.historyCompleted &&
            aapsTerminal
        if (processingComplete) {
            val completionOutcome = when (completion.aapsDispatch) {
                AapsDispatchResult.SUBMITTED -> "SUCCESS"
                AapsDispatchResult.BLOCKED_BY_POLICY -> "LOCAL_SAFETY_ONLY"
                AapsDispatchResult.DISABLED_BY_USER -> "AAPS_DISABLED"
                AapsDispatchResult.SOURCE_SUPERSEDED -> "SOURCE_SUPERSEDED"
                AapsDispatchResult.SKIPPED_INVALID -> "AAPS_SKIPPED"
                AapsDispatchResult.RETRYABLE_FAILURE -> "RETRY_PENDING"
            }
            val completionSummary = when (completion.aapsDispatch) {
                AapsDispatchResult.SUBMITTED ->
                    "血糖读取、本地保存、AAPS 与同步入队正常（聚合采样）"
                AapsDispatchResult.BLOCKED_BY_POLICY ->
                    "血糖解析、本地保存与严重低血糖安全链路正常，闭环输出已被策略封锁"
                AapsDispatchResult.DISABLED_BY_USER ->
                    "血糖解析与本地安全链路正常，AAPS 广播由用户关闭"
                AapsDispatchResult.SOURCE_SUPERSEDED ->
                    "用户已切换动态血糖来源，本次旧来源输出已终止"
                AapsDispatchResult.SKIPPED_INVALID ->
                    "血糖解析与本地安全链路正常，本次 AAPS 广播已安全跳过"
                AapsDispatchResult.RETRYABLE_FAILURE ->
                    "血糖本地安全链路正常，AAPS 广播等待重试"
            }
            val terminalOutcome = when (completion.aapsDispatch) {
                AapsDispatchResult.SUBMITTED -> "ACCEPTED"
                AapsDispatchResult.BLOCKED_BY_POLICY -> "ACCEPTED_LOCAL_SAFETY_ONLY"
                AapsDispatchResult.DISABLED_BY_USER -> "ACCEPTED_AAPS_DISABLED"
                AapsDispatchResult.SOURCE_SUPERSEDED -> "ACCEPTED_SOURCE_SUPERSEDED"
                AapsDispatchResult.SKIPPED_INVALID -> "ACCEPTED_AAPS_SKIPPED"
                AapsDispatchResult.RETRYABLE_FAILURE -> "PIPELINE_RETRY_PENDING"
            }
            BridgeEventStore.recordDetailedThrottled(
                context = this,
                category = "pipeline",
                throttleKey =
                    "healthy_reading_pipeline_${completion.latest.sourcePackage}_" +
                        completion.aapsDispatch.name,
                stage = "complete_notification_processing",
                outcome = completionOutcome,
                summary = completionSummary,
                details = mapOf(
                    "readingId" to "${completion.latest.sourcePackage}:${completion.measuredAtMillis}",
                    "trigger" to completion.trigger,
                    "sourceId" to completion.sourceId,
                    "sourcePackage" to completion.latest.sourcePackage,
                    "measuredAt" to completion.measuredAtMillis,
                    "readAt" to completion.latest.readAtMillis,
                    "readDelayMillis" to
                        (completion.latest.readAtMillis - completion.measuredAtMillis),
                    "latestSaved" to true,
                    "sourceFreshnessUpdated" to completion.sourceFreshnessUpdated,
                    "historyInserted" to completion.historyInserted,
                    "historyWriteResult" to completion.historyWriteResultName,
                    "historyCompleted" to true,
                    "queueInserted" to completion.queueInserted,
                    "queueCompleted" to completion.queueCompleted,
                    "aapsTerminal" to true,
                    "aapsSubmitted" to
                        (completion.aapsDispatch == AapsDispatchResult.SUBMITTED),
                    "aapsDispatchResult" to completion.aapsDispatch.name,
                    "canonicalConsistency" to completion.canonicalConsistency,
                    "rawContentIncluded" to false
                ),
                minIntervalMillis = HEALTHY_PIPELINE_SAMPLE_INTERVAL_MILLIS
            )
            markContentProcessed(completion.sbn.key, completion.contentVersion)
            clearTransientCardRetriesForNotification(completion.sbn.key, "RECOVERED")
            lastFailedVersion = null
            lastFailedAttemptAt = 0L
            terminal(
                terminalOutcome,
                "accepted_glucose_pipeline_completed",
                mapOf(
                    "readingId" to "${completion.latest.sourcePackage}:${completion.measuredAtMillis}",
                    "measuredAt" to completion.measuredAtMillis,
                    "historyWriteResult" to completion.historyWriteResultName,
                    "queueInserted" to completion.queueInserted,
                    "aapsTerminal" to true,
                    "aapsSubmitted" to
                        (completion.aapsDispatch == AapsDispatchResult.SUBMITTED),
                    "aapsDispatchResult" to completion.aapsDispatch.name
                )
            )
            return
        }

        lastFailedVersion = completion.contentVersion
        lastFailedAttemptAt = System.currentTimeMillis()
        BridgeEventStore.recordDetailedThrottled(
            this,
            category = "consistency",
            throttleKey =
                "notification_retry_${completion.sbn.key.hashCode()}_" +
                    completion.contentVersion.hashCode(),
            stage = "complete_notification_processing",
            outcome = "RETRY_PENDING",
            summary = "血糖本地闭环处理尚未全部完成，将保留通知重试",
            details = mapOf(
                "notificationKey" to completion.sbn.key,
                "latestSaved" to completion.canonicalLatestSaved,
                "sourceFreshnessUpdated" to completion.sourceFreshnessUpdated,
                "historyCompleted" to completion.historyCompleted,
                "queueCompleted" to completion.queueCompleted,
                "aapsTerminal" to aapsTerminal,
                "aapsDispatchResult" to completion.aapsDispatch.name,
                "measuredAt" to completion.measuredAtMillis
            ),
            minIntervalMillis = POLL_DIAGNOSTIC_LOG_INTERVAL_MILLIS
        )
        terminal(
            "PIPELINE_RETRY_PENDING",
            "accepted_glucose_downstream_work_incomplete",
            mapOf(
                "measuredAt" to completion.measuredAtMillis,
                "latestSaved" to completion.canonicalLatestSaved,
                "sourceFreshnessUpdated" to completion.sourceFreshnessUpdated,
                "historyCompleted" to completion.historyCompleted,
                "queueCompleted" to completion.queueCompleted,
                "aapsTerminal" to aapsTerminal,
                "aapsDispatchResult" to completion.aapsDispatch.name
            )
        )
    }

    /**
     * Android N+ invokes notification-listener callbacks on the main thread.  Keep that
     * callback intentionally tiny: notification rendering, SQLite and AAPS dispatch all run
     * on this private serial thread so a slow custom RemoteViews layout cannot stall the next
     * system callback.
     */
    private lateinit var bridgeThread: HandlerThread
    private lateinit var bridgeHandler: Handler
    private data class CallbackEntryTiming(val wallAt: Long, val elapsedAt: Long, val uptimeAt: Long)
    private data class ProcessingTiming(val id: String, val queuedElapsed: Long,
        val startedElapsed: Long, val startedCpu: Long,
        val callbackEntry: CallbackEntryTiming? = null,
        val queuedUptime: Long? = null, val startedUptime: Long? = null)
    // Read/written only on the serial bridge thread; never used to decide treatment output.
    private var activeProcessingTiming: ProcessingTiming? = null
    /** Active-notification Binder queries are isolated from both callbacks and parsing. */
    private lateinit var pollingThread: HandlerThread
    private lateinit var pollingHandler: Handler
    /** Foreground status and wake signals must survive a slow notification query. */
    private lateinit var controlThread: HandlerThread
    private lateinit var controlHandler: Handler
    /** One fingerprint per active notification prevents A/B/C notifications alternating forever. */
    private val processedContentVersions = object : LinkedHashMap<String, String>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > MAX_TRACKED_NOTIFICATION_KEYS
    }
    /**
     * Some CGM apps update a foreground RemoteViews card in two phases: the listener first sees
     * an incomplete card, while SystemUI shows the completed glucose a moment later.  Keep a
     * very small, per-card retry budget so that transient rendering never flips a healthy bridge
     * to "waiting" or "source unavailable".
     */
    private enum class TransientRetryKind {
        INCOMPLETE_CARD,
        FRESH_METADATA_STALE_CONTENT
    }

    private enum class TransientRetryScheduleResult {
        SCHEDULED,
        SCHEDULE_FAILED,
        EXHAUSTED,
        NOT_ELIGIBLE
    }

    private data class RejectedValidationTerminal(
        val outcome: String,
        val reason: String,
        val details: Map<String, Any?>
    )

    private data class CanonicalStorageFailSafeResult(
        val eligible: Boolean,
        val attempted: Boolean,
        val completed: Boolean,
        val evaluatedAtMillis: Long
    )

    private data class CanonicalLatestSaveAttempt(
        val result: GlucoseNotificationStore.SaveResult?,
        val failureClass: String?
    )

    private data class AcceptedPipelineCompletion(
        val sbn: StatusBarNotification,
        val trigger: String,
        val processingId: String,
        val callbackReceivedAt: Long,
        val processingStartedAt: Long,
        val latest: GlucoseNotification,
        val sourceId: String,
        val measuredAtMillis: Long,
        val contentVersion: String,
        val canonicalLatestSaved: Boolean,
        val sourceFreshnessUpdated: Boolean,
        val historyInserted: Boolean,
        val historyWriteResultName: String?,
        val historyCompleted: Boolean,
        val queueInserted: Boolean,
        val queueCompleted: Boolean,
        val aapsDispatch: AapsDispatchResult,
        val canonicalConsistency: Boolean?
    )

    private enum class OutputSourceGate(val terminalOutcome: String) {
        CURRENT("CURRENT"),
        SOURCE_SUPERSEDED("QUEUE_CANCELED_SOURCE_CHANGED"),
        AUTHORITY_UNAVAILABLE("PROCESSING_CANCELED_SOURCE_AUTHORITY_UNAVAILABLE")
    }

    private data class TransientRetryState(
        val correlationId: String,
        val sourcePackage: String,
        val notificationKey: String,
        val startedAt: Long,
        val attempt: Int,
        val kind: TransientRetryKind
    )
    private val transientReadRetries =
        object : LinkedHashMap<String, TransientRetryState>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, TransientRetryState>?
        ): Boolean =
            size > MAX_TRANSIENT_READ_RETRIES
    }
    private var lastFailedVersion: String? = null
    private var lastFailedAttemptAt = 0L
    private var lastReportedSourceFailureSignature: String? = null
    private var sourceFailureStartedAt = 0L
    private var consecutivePollingFailures = 0
    @Volatile private var listenerConnected = false
    @Volatile private var connectionGeneration = 0L
    @Volatile private var controlledRestartRequested = false
    private var serviceStartedElapsed = 0L
    private data class SourceAppRecoveryWindow(
        val id: String,
        val requestId: String,
        val trigger: String,
        val sourcePackage: String,
        val requestedAtMillis: Long,
        val startedAtMillis: Long,
        val expectedGeneration: Long,
        val baselineMeasuredAtMillis: Long,
        var staleContentContradictionCount: Int = 0,
        var lastContradictionMetadataAtMillis: Long? = null,
        var queryFailureCount: Int = 0,
        var noSourceNotificationCount: Int = 0,
        var observedSourceNotificationCount: Int = 0,
        val activeScanKeyHashesByAttempt: MutableMap<Int, Set<Int>> = mutableMapOf()
    )
    private data class ActiveSourceNotificationQuery(
        val activeNotificationCount: Int,
        val sourceNotifications: List<StatusBarNotification>
    )
    private data class SourceAppRecoveryAttemptRef(
        val recoveryWindowId: String,
        val attempt: Int
    )
    private val sourceAppRecoveryWindowLock = Any()
    private val contentRecoveryClaimLock = Any()
    @Volatile private var sourceAppRecoveryWindow: SourceAppRecoveryWindow? = null
    private var lastContentRecoveryRequestAt = 0L
    private var lastContentRecoveryRequestElapsed = 0L
    private var authorizedSessionGeneration = 0L
    private val authorizedSessionRetryLock = Any()
    private var authorizedSessionRetrySequence = 0L
    private var authorizedSessionRetryToken = 0L
    private var authorizedSessionRetryGeneration = 0L
    private val statusTicker = object : Runnable {
        override fun run() {
            if (!localCoreBootstrapAllowed(this@NotificationPipelineService)) return
            try {
                BridgePeriodicStatusRefresh.runIfDue {
                    AssistantPersistentStatusNotification.refresh(
                        this@NotificationPipelineService,
                        "bridge_control_tick",
                        listenerInitializationGraceMillis = remainingStartupGraceMillis()
                    )
                }

            } catch (error: Throwable) {
                recordLoopFailure("control_tick", error)
            } finally {
                if (::controlHandler.isInitialized &&
                    localCoreBootstrapAllowed(this@NotificationPipelineService)
                ) {
                    controlHandler.postDelayed(this, STATUS_CHECK_INTERVAL_MILLIS)
                }
            }
        }
    }
    private val currentNotificationPoller = object : Runnable {
        override fun run() {
            if (!localCoreBootstrapAllowed(this@NotificationPipelineService)) return
            val expectedGeneration = connectionGeneration
            try {
                if (!isCurrentConnection(expectedGeneration)) return
                val active = activeNotifications.orEmpty()
                if (!isCurrentConnection(expectedGeneration)) return
                if (!NotificationListenerHealthStore.markHeartbeat(
                        this@NotificationPipelineService,
                        expectedGeneration
                    )
                ) return
                consecutivePollingFailures = 0
                val selectedPackage = GlucoseSourceStore.selectedPackageForOutput(
                    this@NotificationPipelineService
                ) ?: run {

                    return
                }
                val sourceNotifications = active.filter {
                    it.packageName == selectedPackage
                }
                recordSelectedSourceActiveScan(
                    sourcePackage = selectedPackage,
                    sourceNotifications = sourceNotifications,
                    trigger = "poll_30s"
                )
                sourceNotifications.forEach {
                    enqueueNotificationProcessing(it, "poll_30s", expectedGeneration)
                }

            } catch (error: Throwable) {
                // requestUnbind() invalidates the framework listener token immediately. A poll
                // already in flight can then receive SecurityException before the disconnect
                // callback removes it. This is an expected controlled-recovery transition, not
                // a fresh bridge failure and must not trigger another recovery attempt.
                if (error is SecurityException &&
                    (controlledRestartRequested ||
                        ListenerRecoveryCoordinator.isActive(
                            this@NotificationPipelineService
                        ))
                ) {
                    consecutivePollingFailures = 0
                    return
                }
                consecutivePollingFailures++
                recordLoopFailure(
                    "active_notification_scan",
                    error,
                    mapOf("consecutiveFailures" to consecutivePollingFailures)
                )
                if (consecutivePollingFailures >= REBIND_AFTER_POLL_FAILURES) {
                    requestListenerRecovery("poll_failure")
                    consecutivePollingFailures = 0
                }
            } finally {
                if (::pollingHandler.isInitialized && listenerConnected &&
                    !controlledRestartRequested &&
                    localCoreBootstrapAllowed(this@NotificationPipelineService)
                ) {
                    pollingHandler.postDelayed(this, POLL_INTERVAL_MILLIS)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        serviceStartedElapsed = SystemClock.elapsedRealtime()
        currentInstance = this
        getSharedPreferences(SOURCE_FAILURE_PREFS, Context.MODE_PRIVATE).let { prefs ->
            sourceFailureStartedAt = prefs.getLong(KEY_SOURCE_FAILURE_STARTED_AT, 0L)
            lastReportedSourceFailureSignature =
                prefs.getString(KEY_SOURCE_FAILURE_SIGNATURE, null)
        }

        // Do not trust a connection flag left by a previous bridge process.
        NotificationListenerHealthStore.markDisconnected(this)
        bridgeThread = HandlerThread("glucose-notification-bridge").also { it.start() }
        bridgeHandler = Handler(bridgeThread.looper)
        pollingThread = HandlerThread("glucose-notification-poller").also { it.start() }
        pollingHandler = Handler(pollingThread.looper)
        controlThread = HandlerThread("glucose-bridge-control").also { it.start() }
        controlHandler = Handler(controlThread.looper)
        BridgeEventStore.recordDetailed(
            this, "listener", "service_created", "OK", "通知监听服务已创建"
        )
        if (!localCoreBootstrapAllowed(this)) return
        AssistantPersistentStatusNotification.refresh(
            this,
            "service_created",
            listenerInitializationGraceMillis = STARTUP_GRACE_MILLIS
        )
        controlHandler.post(statusTicker)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        // Capture Health's entry before source/state reads. Existing terminal events carry
        // these clocks; no extra wakeup, polling, or diagnostic event is scheduled.
        val callbackEntry = if (sbn.packageName == GlucoseSourceStore.SILICON_HEALTH_PACKAGE) {
            CallbackEntryTiming(System.currentTimeMillis(), SystemClock.elapsedRealtime(),
                SystemClock.uptimeMillis())
        } else null
        enqueueNotificationProcessing(
            sbn,
            "onNotificationPosted",
            connectionGeneration,
            callbackEntry
        )
        scheduleSelectedSourceActiveScan(sbn.packageName)
    }

    /**
     * Some CGM apps post an alert immediately before updating their persistent custom card.
     * Treat the selected-source callback only as a wake-up signal, then read the canonical
     * active notifications after their RemoteViews have had a brief chance to settle.
     */
    private fun scheduleSelectedSourceActiveScan(postedPackage: String) {
        if (postedPackage != GlucoseSourceStore.selectedPackage(this)) return
        if (!listenerConnected || !::pollingHandler.isInitialized) return
        val expectedGeneration = connectionGeneration
        pollingHandler.post {
            if (!listenerConnected || controlledRestartRequested ||
                !isCurrentConnection(expectedGeneration) ||
                !localCoreBootstrapAllowed(this@NotificationPipelineService)
            ) return@post
            // Run on the polling thread so an in-flight poll first installs its next deadline;
            // then replace that deadline with one debounced near-term scan.
            pollingHandler.removeCallbacks(currentNotificationPoller)
            pollingHandler.postDelayed(
                currentNotificationPoller,
                SOURCE_CALLBACK_ACTIVE_SCAN_DELAY_MILLIS
            )
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        super.onNotificationRemoved(sbn)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        currentInstance = this
        controlledRestartRequested = false
        val health = NotificationListenerHealthStore.markConnected(this) ?: run {
            // The framework callback proves that Android invoked this instance, but without a
            // durable generation every queued callback could be mistaken for work owned by an
            // older binding. Keep the live-instance flag only so the recovery coordinator can
            // request a clean unbind; generation 0 prevents parsing or output in the meantime.
            listenerConnected = true
            connectionGeneration = 0L
            BridgeEventStore.recordDetailed(
                this,
                category = "listener",
                stage = "connected",
                outcome = "HEALTH_STATE_COMMIT_FAILED",
                summary = "通知监听已回调连接，但连接代次无法可靠保存，已停止处理并请求重连",
                details = mapOf(
                    "process" to "bridge",
                    "connectionGeneration" to 0L,
                    "callbackProcessingAllowed" to false,
                    "controlledRecoveryRequested" to true,
                    "notificationContentIncluded" to false
                )
            )
            requestListenerRecovery("listener_connected_health_state_commit_failed", force = true)
            return
        }
        connectionGeneration = health.connectionGeneration
        listenerConnected = true
        Log.d(TAG, "Notification listener connected")
        BridgeEventStore.recordDetailed(
            this,
            category = "listener",
            stage = "connected",
            outcome = "OK",
            summary = "通知监听已连接",
            details = mapOf(
                "process" to "bridge",
                "connectionGeneration" to connectionGeneration
            )
        )
        ensureAuthorizedListenerSession("listener_connected")
    }

    private fun ensureAuthorizedListenerSession(trigger: String): Boolean {
        if (startAuthorizedListenerSession(trigger)) {
            cancelAuthorizedListenerSessionRetry()
            return true
        }
        val expectedGeneration = connectionGeneration
        recordAuthorizedSessionGate(
            outcome = "START_DEFERRED",
            trigger = trigger,
            expectedGeneration = expectedGeneration,
            attempt = 0
        )
        val retryToken = synchronized(authorizedSessionRetryLock) {
            if (authorizedSessionRetryToken != 0L &&
                authorizedSessionRetryGeneration == expectedGeneration
            ) {
                return false
            }
            authorizedSessionRetrySequence += 1L
            if (authorizedSessionRetrySequence <= 0L) authorizedSessionRetrySequence = 1L
            authorizedSessionRetryToken = authorizedSessionRetrySequence
            authorizedSessionRetryGeneration = expectedGeneration
            authorizedSessionRetryToken
        }
        scheduleAuthorizedListenerSessionRetry(
            trigger = trigger,
            expectedGeneration = expectedGeneration,
            retryToken = retryToken,
            retryIndex = 0
        )
        return false
    }

    private fun scheduleAuthorizedListenerSessionRetry(
        trigger: String,
        expectedGeneration: Long,
        retryToken: Long,
        retryIndex: Int
    ) {
        if (!::controlHandler.isInitialized ||
            retryIndex !in AUTHORIZED_SESSION_RETRY_DELAYS_MILLIS.indices
        ) {
            finishAuthorizedListenerSessionRetry(
                trigger,
                expectedGeneration,
                retryToken,
                "CONTROL_HANDLER_UNAVAILABLE"
            )
            return
        }
        val posted = controlHandler.postDelayed(
            {
                val stillCurrent = synchronized(authorizedSessionRetryLock) {
                    authorizedSessionRetryToken == retryToken &&
                        authorizedSessionRetryGeneration == expectedGeneration
                }
                if (!stillCurrent || authorizedSessionGeneration == expectedGeneration) return@postDelayed
                val retryTrigger = "${trigger.take(60)}_retry_${retryIndex + 1}"
                if (startAuthorizedListenerSession(retryTrigger)) {
                    synchronized(authorizedSessionRetryLock) {
                        if (authorizedSessionRetryToken == retryToken) {
                            authorizedSessionRetryToken = 0L
                            authorizedSessionRetryGeneration = 0L
                        }
                    }
                    BridgeEventStore.recordDetailed(
                        this,
                        category = "listener",
                        stage = "authorized_listener_session",
                        outcome = "START_RECOVERED",
                        summary = "通知监听授权会话经短时重试后已完整启动",
                        details = authorizedSessionGateDetails(
                            trigger = trigger,
                            expectedGeneration = expectedGeneration,
                            attempt = retryIndex + 1
                        )
                    )
                    return@postDelayed
                }
                recordAuthorizedSessionGate(
                    outcome = "START_RETRY_FAILED",
                    trigger = trigger,
                    expectedGeneration = expectedGeneration,
                    attempt = retryIndex + 1
                )
                if (retryIndex + 1 < AUTHORIZED_SESSION_RETRY_DELAYS_MILLIS.size) {
                    scheduleAuthorizedListenerSessionRetry(
                        trigger,
                        expectedGeneration,
                        retryToken,
                        retryIndex + 1
                    )
                } else {
                    finishAuthorizedListenerSessionRetry(
                        trigger,
                        expectedGeneration,
                        retryToken,
                        "RETRY_BUDGET_EXHAUSTED"
                    )
                }
            },
            AUTHORIZED_SESSION_RETRY_DELAYS_MILLIS[retryIndex]
        )
        if (!posted) {
            finishAuthorizedListenerSessionRetry(
                trigger,
                expectedGeneration,
                retryToken,
                "CONTROL_HANDLER_REJECTED"
            )
        }
    }

    private fun finishAuthorizedListenerSessionRetry(
        trigger: String,
        expectedGeneration: Long,
        retryToken: Long,
        reason: String
    ) {
        val ownsRetry = synchronized(authorizedSessionRetryLock) {
            (authorizedSessionRetryToken == retryToken).also { owns ->
                if (owns) {
                    authorizedSessionRetryToken = 0L
                    authorizedSessionRetryGeneration = 0L
                }
            }
        }
        if (!ownsRetry) return
        val bootstrapAllowed = localCoreBootstrapAllowed(this)
        val canRequestListenerRecovery = bootstrapAllowed &&
            listenerConnected &&
            !controlledRestartRequested &&
            connectionGeneration == expectedGeneration
        BridgeEventStore.recordDetailed(
            this,
            category = "listener",
            stage = "authorized_listener_session",
            outcome = if (canRequestListenerRecovery) {
                "START_EXHAUSTED_RECOVERY_REQUESTED"
            } else {
                "START_EXHAUSTED_WAITING_GATE"
            },
            summary = if (canRequestListenerRecovery) {
                "通知监听已连接但授权会话未完整启动，已交由受控恢复处理"
            } else {
                "通知监听授权会话重试已耗尽，等待启动条件恢复"
            },
            details = authorizedSessionGateDetails(
                trigger = trigger,
                expectedGeneration = expectedGeneration,
                attempt = AUTHORIZED_SESSION_RETRY_DELAYS_MILLIS.size
            ) + mapOf(
                "terminalReason" to reason,
                "recoveryRequested" to canRequestListenerRecovery
            )
        )
        if (canRequestListenerRecovery) {
            requestListenerRecovery("authorized_listener_session_start_exhausted", force = true)
        }
    }

    private fun recordAuthorizedSessionGate(
        outcome: String,
        trigger: String,
        expectedGeneration: Long,
        attempt: Int
    ) {
        BridgeEventStore.recordDetailed(
            this,
            category = "listener",
            stage = "authorized_listener_session",
            outcome = outcome,
            summary = "通知监听已连接，但授权会话启动条件尚未全部满足",
            details = authorizedSessionGateDetails(trigger, expectedGeneration, attempt)
        )
    }

    private fun authorizedSessionGateDetails(
        trigger: String,
        expectedGeneration: Long,
        attempt: Int
    ): Map<String, Any?> = mapOf(
        "trigger" to trigger.take(80),
        "attempt" to attempt,
        "maxRetryAttempts" to AUTHORIZED_SESSION_RETRY_DELAYS_MILLIS.size,
        "bootstrapAllowed" to localCoreBootstrapAllowed(this),
        "listenerConnected" to listenerConnected,
        "controlledRestartRequested" to controlledRestartRequested,
        "expectedConnectionGeneration" to expectedGeneration,
        "connectionGeneration" to connectionGeneration,
        "bridgeHandlerInitialized" to ::bridgeHandler.isInitialized,
        "pollingHandlerInitialized" to ::pollingHandler.isInitialized,
        "controlHandlerInitialized" to ::controlHandler.isInitialized,
        "bridgeThreadAlive" to (::bridgeThread.isInitialized && bridgeThread.isAlive),
        "pollingThreadAlive" to (::pollingThread.isInitialized && pollingThread.isAlive),
        "controlThreadAlive" to (::controlThread.isInitialized && controlThread.isAlive),
        "notificationContentIncluded" to false
    )

    private fun cancelAuthorizedListenerSessionRetry() {
        synchronized(authorizedSessionRetryLock) {
            authorizedSessionRetrySequence += 1L
            if (authorizedSessionRetrySequence <= 0L) authorizedSessionRetrySequence = 1L
            authorizedSessionRetryToken = 0L
            authorizedSessionRetryGeneration = 0L
        }
    }

    private fun startAuthorizedListenerSession(trigger: String): Boolean {
        if (!localCoreBootstrapAllowed(this) ||
            !listenerConnected ||
            controlledRestartRequested ||
            connectionGeneration <= 0L ||
            !::bridgeThread.isInitialized ||
            !bridgeThread.isAlive ||
            !::bridgeHandler.isInitialized ||
            !::pollingThread.isInitialized ||
            !pollingThread.isAlive ||
            !::pollingHandler.isInitialized ||
            !::controlThread.isInitialized ||
            !controlThread.isAlive ||
            !::controlHandler.isInitialized
        ) {
            return false
        }
        val firstStartForGeneration = authorizedSessionGeneration != connectionGeneration
        // Reassert on every authorized-session entry, not only the first callback for a
        // generation. Activation/privacy recovery may arrive after the framework connection and
        // this idempotent call also repairs a cadence alarm lost independently of the listener.
        runCatching { BridgeCadenceRecoveryAlarm.restoreAfterListenerConnected(this) }
            .onFailure { recordLoopFailure("restore_cadence_for_authorized_session", it) }
        runCatching {
            BridgeRecoveryScheduler.refreshRecoveryAlarm(
                this,
                reason = trigger,
                force = firstStartForGeneration
            )
        }.onFailure { recordLoopFailure("restore_recovery_alarm_for_authorized_session", it) }
        // A framework reconnect must re-read the current card even when its notification key
        // and timestamp are unchanged from the previous connection. Storage/history guards
        // still prevent duplicate business data.
        clearProcessedContentVersions()
        lastFailedVersion = null
        lastFailedAttemptAt = 0L
        pollingHandler.removeCallbacks(currentNotificationPoller)
        val pollingScheduled = pollingHandler.post(currentNotificationPoller)
        controlHandler.removeCallbacks(statusTicker)
        val controlTickerScheduled = controlHandler.post(statusTicker)
        if (!pollingScheduled || !controlTickerScheduled) {
            BridgeEventStore.recordDetailed(
                this,
                category = "listener",
                stage = "authorized_listener_session",
                outcome = "START_QUEUE_REJECTED",
                summary = "通知监听授权会话未能进入后台执行队列",
                details = mapOf(
                    "trigger" to trigger.take(80),
                    "connectionGeneration" to connectionGeneration,
                    "pollingScheduled" to pollingScheduled,
                    "controlTickerScheduled" to controlTickerScheduled,
                    "notificationContentIncluded" to false
                )
            )
            return false
        }
        val pendingSourceAppRecovery = SourceAppRecoveryRequestStore.read(this)
        if (pendingSourceAppRecovery != null) {
            startSourceAppRecoveryWindow(pendingSourceAppRecovery)
        }
        // The immediate poll above reads the current notification and refreshes the visible
        // card after parsing. Do not publish an intermediate "waiting" state here.
        runCatching {
        }.onFailure { recordLoopFailure("authorized_session_maintenance_signal", it) }
        runCatching { AssistantNotificationManager.clearListenerProblem(this) }
            .onFailure { recordLoopFailure("authorized_session_clear_listener_problem", it) }
        authorizedSessionGeneration = connectionGeneration
        if (firstStartForGeneration && GlucoseSourceStore.selected(this).id == GlucoseSourceStore.SILICON_HEALTH_ID) {
            // Preflight queues behind the authorized scan; only a newly parsed reading can
            // resolve the incident. No source-app launch is inferred from a rebind request.
            SourceAppAutoRecovery.requestCheck(this, "listener_connected_source_recovery")
        }
        BridgeEventStore.recordDetailed(
            this,
            category = "listener",
            stage = "authorized_listener_session",
            outcome = if (firstStartForGeneration) "STARTED" else "REASSERTED",
            summary = "通知监听授权会话已启动并确认后台扫描",
            details = mapOf(
                "trigger" to trigger.take(80),
                "connectionGeneration" to connectionGeneration,
                "firstStartForGeneration" to firstStartForGeneration,
                "pollingScheduled" to pollingScheduled,
                "controlTickerScheduled" to controlTickerScheduled,
                "notificationContentIncluded" to false
            )
        )
        return true
    }

    override fun onListenerDisconnected() {
        val controlledRestart = controlledRestartRequested
        cancelAuthorizedListenerSessionRetry()

        listenerConnected = false
        controlledRestartRequested = false
        if (::pollingHandler.isInitialized) pollingHandler.removeCallbacks(currentNotificationPoller)
        NotificationListenerHealthStore.markDisconnected(
            this,
            expectedConnectionGeneration = connectionGeneration.takeIf { it > 0L }
        )
        BridgeEventStore.recordDetailed(
            this,
            "listener",
            "disconnected",
            "WARNING",
            "通知监听服务已断开",
            mapOf("trigger" to "listener_disconnected")
        )
        AssistantPersistentStatusNotification.refresh(this)
        // Android 在重绑、切换设置页等场景会短暂回调断开；这里只自动重绑，
        // 不立即打扰用户。是否真正异常由延迟健康检查统一确认。
        super.onListenerDisconnected()
        if (!localCoreBootstrapAllowed(this)) return
        // A controlled recovery already has a delayed rebind scheduled by the keep-alive
        // service. Do not race it with a second immediate request.
        if (!controlledRestart && !ListenerRecoveryCoordinator.isActive(this)) {
            requestListenerRecovery("listener_disconnected")
        }
    }

    override fun onDestroy() {
        cancelAuthorizedListenerSessionRetry()

        listenerConnected = false
        controlledRestartRequested = false
        NotificationListenerHealthStore.markDisconnected(
            this,
            expectedConnectionGeneration = connectionGeneration.takeIf { it > 0L }
        )
        if (currentInstance === this) currentInstance = null
        if (::pollingHandler.isInitialized) pollingHandler.removeCallbacks(currentNotificationPoller)
        if (::controlHandler.isInitialized) controlHandler.removeCallbacks(statusTicker)
        if (::bridgeThread.isInitialized) bridgeThread.quitSafely()
        if (::pollingThread.isInitialized) pollingThread.quitSafely()
        if (::controlThread.isInitialized) controlThread.quitSafely()
        if (!RuntimeService.isRunning) {
            AssistantPersistentStatusNotification.stop(this)
        }
        BridgeEventStore.recordDetailed(
            this,
            "listener",
            "service_destroyed",
            "WARNING",
            "通知监听服务已销毁",
            mapOf("trigger" to "service_destroyed")
        )
        if (localCoreBootstrapAllowed(this)) {
        }
        super.onDestroy()
    }

    private fun enqueueNotificationProcessing(
        sbn: StatusBarNotification,
        trigger: String,
        expectedGeneration: Long,
        callbackEntry: CallbackEntryTiming? = null
    ) {
        val callbackReceivedAt = System.currentTimeMillis()
        val processingId = buildString {
            append(expectedGeneration)
            append(':').append(sbn.key.hashCode())
            append(':').append(sbn.postTime)
            append(':').append(SystemClock.elapsedRealtimeNanos())
        }
        val selectedSourcePackageAtEnqueue = GlucoseSourceStore.selectedPackageForOutput(this)
        if (selectedSourcePackageAtEnqueue == null) return
        val selectedSource = NotificationSourceSelectionPolicy.remainsSelected(
            notificationSourcePackage = sbn.packageName,
            selectedSourcePackageAtEnqueue = selectedSourcePackageAtEnqueue,
            currentlySelectedSourcePackage = selectedSourcePackageAtEnqueue
        )
        if (!selectedSource) return
        if (!localCoreBootstrapAllowed(this)) return
        if (!isCurrentConnection(expectedGeneration)) return
        if (!::bridgeHandler.isInitialized) return
        val selectedForHandoff = GlucoseSourceStore.selected(this)
        val handoffLease = if (((sbn.packageName == GlucoseSourceStore.SILICON_DYNAMIC_PACKAGE &&
            selectedForHandoff.id == GlucoseSourceStore.SILICON_DYNAMIC_ID) ||
            (sbn.packageName == GlucoseSourceStore.SILICON_HEALTH_PACKAGE &&
                selectedForHandoff.id == GlucoseSourceStore.SILICON_HEALTH_ID)) &&
            trigger == "onNotificationPosted") {
            runCatching {
                BridgeCpuWakeLock.acquireLease(this, "silicon_callback_handoff", processingId,
                    RECOVERY_TRANSACTION_WAKE_LOCK_MILLIS)
            }.getOrNull()
        } else null
        // Sample at the actual handoff, after synchronous source/lease work.
        val queuedElapsed = SystemClock.elapsedRealtime()
        val queuedUptime = callbackEntry?.let { SystemClock.uptimeMillis() }
        val queued = bridgeHandler.post {
            try {
                val processingStartedAt = System.currentTimeMillis()
                activeProcessingTiming = ProcessingTiming(processingId, queuedElapsed,
                    SystemClock.elapsedRealtime(), android.os.Debug.threadCpuTimeNanos(),
                    callbackEntry, queuedUptime, callbackEntry?.let { SystemClock.uptimeMillis() })
                if (!isCurrentConnection(expectedGeneration)) {
                    recordCallbackProcessingTerminal(
                        sbn, trigger, processingId, callbackReceivedAt, processingStartedAt,
                        "QUEUE_CANCELED", "connection_generation_changed"
                    )
                    return@post
                }
                // A source switch may happen while an old-source task is queued.
                val sourceGate = assessOutputSourceGate(
                    sbn.packageName,
                    selectedSourcePackageAtEnqueue
                )
                if (sourceGate != OutputSourceGate.CURRENT) {
                    recordCallbackProcessingTerminal(
                        sbn, trigger, processingId, callbackReceivedAt, processingStartedAt,
                        sourceGate.terminalOutcome,
                        "source_guard_${sourceGate.name.lowercase()}_before_processing"
                    )
                    return@post
                }
                val notification = sbn.notification
                val version = "${sbn.key}|${sbn.postTime}|${notification?.`when` ?: 0L}"
                val process = {
                    processNotificationOnBridgeThread(
                        sbn,
                        trigger,
                        expectedGeneration,
                        processingId,
                        callbackReceivedAt,
                        processingStartedAt,
                        selectedSourcePackageAtEnqueue
                    )
                }
                runCatching {
                    if (trigger == "onNotificationPosted" ||
                        trigger.startsWith(TRANSIENT_CARD_RETRY_TRIGGER_PREFIX) ||
                        trigger.startsWith(SOURCE_APP_RECOVERY_ATTEMPT_TRIGGER_PREFIX) ||
                        trigger.startsWith(ONE_SHOT_SOURCE_REFRESH_TRIGGER_PREFIX)
                    ) {
                        BridgeCpuWakeLock.withLock(
                            this,
                            trigger = when {
                                trigger == "onNotificationPosted" -> "notification_callback"
                                trigger.startsWith(SOURCE_APP_RECOVERY_ATTEMPT_TRIGGER_PREFIX) ->
                                    "source_app_recovery_processing"
                                trigger.startsWith(ONE_SHOT_SOURCE_REFRESH_TRIGGER_PREFIX) ->
                                    "one_shot_source_refresh_processing"
                                else -> "notification_snapshot_reread"
                            },
                            timeoutMillis = RECOVERY_TRANSACTION_WAKE_LOCK_MILLIS
                        ) { process() }
                    } else {
                        process()
                    }
                }
                    .onFailure { error ->
                        // Never allow one malformed RemoteViews payload, disk error, or unexpected
                        // framework exception to terminate the serial bridge thread permanently.
                        lastFailedVersion = version
                        lastFailedAttemptAt = System.currentTimeMillis()
                        Log.e(
                            TAG,
                            "Notification bridge task failed: ${error.javaClass.simpleName}"
                        )
                        runCatching {
                            recordCallbackProcessingTerminal(
                                sbn = sbn,
                                trigger = trigger,
                                processingId = processingId,
                                callbackReceivedAt = callbackReceivedAt,
                                processingStartedAt = processingStartedAt,
                                outcome = "FAILED_EXCEPTION",
                                terminalReason = error.javaClass.name,
                                extraDetails = mapOf("message" to error.message)
                            )
                            BridgeEventStore.recordDetailed(
                                this,
                                "notification",
                                "process_notification",
                                "FAILED",
                                "血糖通知处理异常：${error.javaClass.simpleName}",
                                mapOf(
                                    "trigger" to trigger,
                                    "notificationKey" to sbn.key,
                                    "notificationPostTime" to sbn.postTime,
                                    "processingId" to processingId,
                                    "errorClass" to error.javaClass.name,
                                    "message" to error.message
                                )
                            )
                        }
                    }
            } finally {
                activeProcessingTiming = null
                handoffLease?.release("CALLBACK_TASK_FINISHED")
            }
        }
        if (!queued) {
            handoffLease?.release("CALLBACK_POST_REJECTED")

            return
        }

    }

    /** Constant-time, content-free evidence captured before any source filtering or parsing. */




    private fun processNotificationOnBridgeThread(
        sbn: StatusBarNotification,
        trigger: String,
        expectedGeneration: Long,
        processingId: String,
        callbackReceivedAt: Long,
        processingStartedAt: Long,
        selectedSourcePackageAtEnqueue: String
    ) {
        fun terminal(
            outcome: String,
            reason: String,
            details: Map<String, Any?> = emptyMap()
        ) = recordCallbackProcessingTerminal(
            sbn = sbn,
            trigger = trigger,
            processingId = processingId,
            callbackReceivedAt = callbackReceivedAt,
            processingStartedAt = processingStartedAt,
            outcome = outcome,
            terminalReason = reason,
            extraDetails = details
        )
        fun sourceSelectionCurrent(checkpoint: String): Boolean {
            val gate = assessOutputSourceGate(
                notificationSourcePackage = sbn.packageName,
                selectedSourcePackageAtEnqueue = selectedSourcePackageAtEnqueue
            )
            if (gate == OutputSourceGate.CURRENT) return true
            terminal(
                gate.terminalOutcome,
                "source_guard_${gate.name.lowercase()}_$checkpoint",
                mapOf("notificationContentIncluded" to false)
            )
            return false
        }
        if (!localCoreBootstrapAllowed(this)) {
            terminal("PROCESSING_CANCELED", "local_bootstrap_incomplete_before_processing")
            return
        }
        if (!isCurrentConnection(expectedGeneration)) {
            terminal("PROCESSING_CANCELED", "connection_generation_changed_before_processing")
            return
        }
        if (!sourceSelectionCurrent("before_content_processing")) return
        if (!NotificationListenerHealthStore.markHeartbeat(this, expectedGeneration)) {
            terminal("PROCESSING_CANCELED", "listener_heartbeat_generation_rejected")
            return
        }
        val notification = sbn.notification ?: run {
            terminal("CONTENT_UNAVAILABLE", "notification_payload_missing")
            return
        }
        val isForegroundService =
            notification.flags and Notification.FLAG_FOREGROUND_SERVICE != 0
        val now = System.currentTimeMillis()
        val extras = notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val infoText = extras.getCharSequence(Notification.EXTRA_INFO_TEXT)?.toString()
        val summaryText = extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString()
        val ticker = notification.tickerText?.toString()
        val declarativeProfile = BuiltInGlucoseProfiles.forPackage(sbn.packageName)
        val customViews = extractCustomViews(
            sbn.packageName,
            notification.contentView,
            notification.bigContentView,
            declarativeProfile
        )
        val notificationChannelId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notification.channelId
        } else {
            null
        }
        val sisensingCard = customViews.siliconCardProfile?.let { profile ->
            SiliconNotificationCardContract.read(
                profile = profile,
                notificationId = sbn.id,
                channelId = notificationChannelId,
                channelSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O,
                foreground = isForegroundService,
                slots = listOfNotNull(
                    customViews.content.sisensingSlot?.copy(name = "contentView"),
                    customViews.bigContent.sisensingSlot?.copy(name = "bigContentView")
                )
            )
        }
        val customContentText = customViews.content.text
        val customBigContentText = customViews.bigContent.text
        val customContentTrend = customViews.content.trend
        val customBigContentTrend = customViews.bigContent.trend
        val customContentProfileTrend = customViews.content.profileTrend
        val customBigContentProfileTrend = customViews.bigContent.profileTrend
        val raw = listOfNotNull(
            title, text, subText, bigText, infoText, summaryText, ticker,
            customContentText, customBigContentText
        ).joinToString(" | ").ifBlank { null }
        val relativeTimeSupported = sbn.packageName == GlucoseSourceStore.MICROTECH_PACKAGE ||
            sbn.packageName == GlucoseSourceStore.MICROTECH_DONGTAI_PACKAGE
        val hasRelativeTime = relativeTimeSupported &&
            GlucoseTimeText.containsRelative(raw.orEmpty())
        val relativeTimeReference = sbn.postTime.takeIf { it > 0L } ?: now
        val fingerprintRaw = if (sisensingCard != null) {
            "${raw.orEmpty()}|${sisensingCard.classification.reason}|" +
                "${sisensingCard.canonicalContent}|${sisensingCard.trend}"
        } else {
            raw.orEmpty()
        }
        val versionRaw = if (hasRelativeTime) {
            GlucoseTimeText.normalizeRelativeForFingerprint(
                raw.orEmpty(),
                relativeTimeReference
            )
        } else {
            fingerprintRaw
        }
        val notificationVersion = if (hasRelativeTime) {
            "${sbn.key}|relative-time"
        } else {
            "${sbn.key}|${sbn.postTime}|${notification.`when`}"
        }
        val hasCustomViewText = !customContentText.isNullOrBlank() ||
            !customBigContentText.isNullOrBlank()
        val hasStandardExtrasText = listOf(
            title,
            text,
            subText,
            bigText,
            infoText,
            summaryText,
            ticker
        ).any { !it.isNullOrBlank() }
        val readableTextSource = when {
            hasCustomViewText -> "CUSTOM_REMOTE_VIEWS"
            hasStandardExtrasText -> "STANDARD_EXTRAS"
            else -> "NONE"
        }
        val isGroupSummary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
        val remoteViewsOutcome = customViews.observationOutcome()
        if (shouldRecordCustomViewExtractionIssue(isGroupSummary)) {
            recordCustomViewExtractionIssue(
                sbn = sbn,
                trigger = trigger,
                hasStandardExtrasText = hasStandardExtrasText,
                extraction = customViews
            )
        }
        val trackContentChange = !isGroupSummary &&
            (sisensingCard?.classification?.isLiveReading == true ||
            listOfNotNull(customContentText, customBigContentText).any { candidate ->
                candidate.contains("mmol", ignoreCase = true) &&
                    if (relativeTimeSupported) {
                        GlucoseTimeText.contains(candidate, allowRelative = true)
                    } else {
                        NOTIFICATION_TIME_PATTERN.containsMatchIn(candidate)
                    }
            })
        val sourceContentFingerprint = buildString {
            append(versionRaw.hashCode())
            append('|').append(customContentTrend)
            append('|').append(customBigContentTrend)
        }
        val sourceObservation = runCatching {
            SourceNotificationObservationStore.recordObserved(
                context = this,
                sourcePackage = sbn.packageName,
                trigger = trigger,
                contentFingerprint = sourceContentFingerprint,
                notificationId = sbn.id,
                notificationKey = sbn.key,
                notificationPostTime = sbn.postTime,
                notificationWhen = notification.`when`,
                channelId = notificationChannelId,
                flags = notification.flags,
                ongoing = sbn.isOngoing,
                foregroundService = isForegroundService,
                trackContentChange = trackContentChange,
                readableTextSource = readableTextSource,
                remoteViewsOutcome = remoteViewsOutcome,
                observedAt = now
            )
        }.onFailure { recordLoopFailure("record_source_notification_observation", it) }.getOrNull()
        // Some apps update the existing StatusBarNotification/RemoteViews without changing
        // its key or postTime. Include rendered content and trend in the fingerprint; otherwise
        // a fresh glucose value can be mistaken for the already-processed notification.
        val legacyContentVersion = buildString {
            append(notificationVersion)
            append('|').append(versionRaw.hashCode())
            append('|').append(customContentTrend)
            append('|').append(customBigContentTrend)
        }
        val profileContentVersion = declarativeProfile?.let { profile ->
            DeclarativeGlucoseEngine.contentFingerprint(
                profile,
                ProfileFingerprintInput(
                    notificationKey = sbn.key,
                    postTimeMillis = sbn.postTime,
                    notificationWhenMillis = notification.`when`,
                    readAtMillis = now,
                    raw = fingerprintRaw,
                    contentTrend = customContentProfileTrend,
                    bigContentTrend = customBigContentProfileTrend
                )
            )
        } ?: legacyContentVersion
        val legacyContentDuplicate = isContentAlreadyProcessed(sbn.key, legacyContentVersion)
        val profileContentDuplicate = isContentAlreadyProcessed(sbn.key, profileContentVersion)
        if (declarativeProfile != null) {
            ProfileEndToEndShadowAudit.observeFingerprintAndDeduplication(
                context = this,
                sourcePackage = sbn.packageName,
                legacyFingerprint = legacyContentVersion,
                shadowFingerprint = profileContentVersion,
                legacyDuplicate = legacyContentDuplicate,
                shadowDuplicate = profileContentDuplicate
            )
        }
        val contentVersion = legacyContentVersion
        val contentDuplicate = legacyContentDuplicate
        if (contentDuplicate) {
            terminal("ALREADY_PROCESSED", "content_fingerprint_already_processed")
            return
        }
        if (contentVersion == lastFailedVersion &&
            now - lastFailedAttemptAt < FAILED_PARSE_RETRY_MILLIS
        ) {
            terminal("RETRY_DEFERRED", "failed_content_retry_backoff_active")
            return
        }

        val canonicalCustomViewText = listOf(customContentText, customBigContentText)
            .firstOrNull { candidate ->
                !candidate.isNullOrBlank() &&
                    candidate.contains("mmol", ignoreCase = true) &&
                    if (relativeTimeSupported) {
                        GlucoseTimeText.contains(candidate, allowRelative = true)
                    } else {
                        NOTIFICATION_TIME_PATTERN.containsMatchIn(candidate)
                    }
            }
            ?: customContentText?.takeIf { it.isNotBlank() }
            ?: customBigContentText?.takeIf { it.isNotBlank() }
        val sourceId = GlucoseSourceStore.idForPackage(sbn.packageName)
        val sourceDisplayName = GlucoseSourceStore.displayNameForPackage(sbn.packageName)
        val profileInput = ProfileNotificationInput(
            packageName = sbn.packageName,
            raw = raw,
            hasCustomViewText = hasCustomViewText,
            isGroupSummary = isGroupSummary,
            notificationId = sbn.id,
            isOngoing = sbn.isOngoing,
            isForegroundService = isForegroundService,
            customViewRaw = canonicalCustomViewText,
            notificationChannelId = notificationChannelId,
            sisensingCard = sisensingCard
        )
        val classification = GlucoseNotificationClassifier.classify(
            packageName = sbn.packageName,
            raw = raw,
            hasCustomViewText = hasCustomViewText,
            isGroupSummary = isGroupSummary,
            notificationId = sbn.id,
            isOngoing = sbn.isOngoing,
            isForegroundService = isForegroundService,
            customViewRaw = canonicalCustomViewText,
            notificationChannelId = notificationChannelId,
            sisensingCard = sisensingCard
        )
        if (classification.kind == GlucoseNotificationClassifier.Kind.SOURCE_STATUS) {
            val sourceStateUpdate = SiliconConnectionStore.markNotificationUnavailable(
                this,
                sbn.packageName,
                sisensingCard?.displayedValue ?: raw,
                sisensingCard?.status
            )
            val sourceState = sourceStateUpdate.state
            if (!sourceStateUpdate.committed) {
                lastFailedVersion = contentVersion
                lastFailedAttemptAt = now
                BridgeEventStore.recordDetailed(
                    this,
                    category = "consistency",
                    stage = "save_source_notification_state",
                    outcome = "SOURCE_STATUS_STATE_COMMIT_FAILED",
                    summary = "动态血糖源状态未能写入跨进程存储，已保留通知等待重试",
                    details = mapOf(
                        "sourcePackage" to sbn.packageName,
                        "sourceNotificationState" to sourceState.name,
                        "notificationRetainedForRetry" to true,
                        "notificationContentIncluded" to false
                    )
                )
                terminal(
                    "SOURCE_STATUS_STORAGE_FAILED",
                    "source_notification_state_not_durable",
                    mapOf(
                        "sourceNotificationState" to sourceState.name,
                        "notificationRetainedForRetry" to true,
                        "notificationContentIncluded" to false
                    )
                )
                return
            }
            markContentProcessed(sbn.key, contentVersion)
            val summarizedRaw = summarizeDiagnosticRaw(raw)
            val failureSignature =
                "${sbn.packageName}|${sourceState.name}|$summarizedRaw"
            if (failureSignature != lastReportedSourceFailureSignature) {
                persistSourceFailure(now, failureSignature)
            }
            sendBroadcast(
                android.content.Intent(ACTION_SOURCE_HEALTH_CHANGED).setPackage(packageName)
            )
            BridgeEventStore.recordDetailedThrottled(
                this,
                category = "parse",
                throttleKey = "source_status_${sbn.key.hashCode()}_${contentVersion.hashCode()}",
                stage = "classify_notification",
                outcome = "SOURCE_STATUS",
                summary = "已识别血糖源状态通知，不进入血糖记录和上报链路",
                details = mapOf(
                    "trigger" to trigger,
                    "notificationKey" to sbn.key,
                    "notificationPostTime" to sbn.postTime,
                    "sourceId" to sourceId,
                    "sourcePackage" to sbn.packageName,
                    "sourceDisplayName" to sourceDisplayName,
                    "sourceNotificationState" to sourceState.name,
                    "classificationReason" to classification.reason,
                    "failureStartedAt" to sourceFailureStartedAt,
                    "raw" to summarizedRaw
                ),
                minIntervalMillis = POLL_DIAGNOSTIC_LOG_INTERVAL_MILLIS
            )
            runCatching {
                AssistantPersistentStatusNotification.refresh(this, "source_status_notification")
            }.onFailure { recordLoopFailure("refresh_source_status", it) }
            terminal(
                "SOURCE_STATUS",
                classification.reason,
                mapOf("sourceNotificationState" to sourceState.name)
            )
            return
        }
        if (!classification.isLiveReading) {
            if (shouldRetryIncompleteCard(classification, isForegroundService) &&
                scheduleTransientCardRetry(
                    sbn = sbn,
                    contentVersion = contentVersion,
                    expectedGeneration = expectedGeneration,
                    reason = classification.reason,
                    raw = raw,
                    kind = TransientRetryKind.INCOMPLETE_CARD
                ) == TransientRetryScheduleResult.SCHEDULED
            ) {
                terminal("RETRY_SCHEDULED", classification.reason)
                return
            }
            val activeSnapshotContentUnavailable =
                trigger != "onNotificationPosted" &&
                    isForegroundService &&
                    !hasCustomViewText &&
                    (classification.reason == "empty_content" ||
                        classification.reason == "missing_canonical_content")
            markContentProcessed(sbn.key, contentVersion)
            BridgeEventStore.recordDetailedThrottled(
                this,
                category = "parse",
                throttleKey = "classified_${sbn.key.hashCode()}_${contentVersion.hashCode()}",
                stage = "classify_notification",
                outcome = if (activeSnapshotContentUnavailable) {
                    "SNAPSHOT_CONTENT_UNAVAILABLE"
                } else {
                    "SKIPPED"
                },
                summary = when {
                    activeSnapshotContentUnavailable ->
                        "主动扫描已看到来源应用通知，但系统未提供可读取的通知卡片内容"
                    classification.kind == GlucoseNotificationClassifier.Kind.HISTORICAL_ALERT ->
                        "已识别历史血糖报警，不进入实时链路"
                    classification.kind == GlucoseNotificationClassifier.Kind.GROUP_SUMMARY ->
                        "已跳过血糖通知分组"
                    classification.kind == GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE ->
                        "疑似血糖通知缺少实时测量特征，已安全跳过"
                    else -> "跳过非实时血糖通知"
                },
                details = mapOf(
                    "trigger" to trigger,
                    "notificationKey" to sbn.key,
                    "notificationPostTime" to sbn.postTime,
                    "sourceId" to sourceId,
                    "sourcePackage" to sbn.packageName,
                    "sourceDisplayName" to sourceDisplayName,
                    "notificationKind" to classification.kind.name,
                    "rejectionReason" to classification.reason,
                    "activeSnapshotContentUnavailable" to
                        activeSnapshotContentUnavailable,
                    "requiresFreshNotificationCallback" to
                        activeSnapshotContentUnavailable,
                    "raw" to summarizeDiagnosticRaw(raw)
                ) + customViews.diagnosticDetails(),
                minIntervalMillis = POLL_DIAGNOSTIC_LOG_INTERVAL_MILLIS
            )
            terminal(
                "CLASSIFICATION_SKIPPED",
                classification.reason,
                mapOf("notificationKind" to classification.kind.name)
            )
            return
        }
        val canonicalContent = classification.canonicalContent ?: run {
            BridgeEventStore.recordDetailed(
                context = this,
                category = "parse",
                stage = "classification_invariant",
                outcome = "INVALID",
                summary = "实时血糖分类缺少规范内容，已停止本次处理并保留证据",
                details = mapOf(
                    "trigger" to trigger,
                    "notificationKey" to sbn.key,
                    "sourceId" to sourceId,
                    "sourcePackage" to sbn.packageName,
                    "classificationKind" to classification.kind.name,
                    "classificationReason" to classification.reason,
                    "raw" to summarizeDiagnosticRaw(raw)
                )
            )
            terminal("CLASSIFICATION_INVALID", "canonical_content_missing")
            return
        }
        val parsed = GlucoseNotificationParser.parse(
            raw = canonicalContent,
            imageTrend = if (sisensingCard != null) {
                sisensingCard.trend
            } else {
                customContentTrend ?: customBigContentTrend
            },
            hasCustomViewText = hasCustomViewText
        ) ?: run {
            if (scheduleTransientCardRetry(
                    sbn = sbn,
                    contentVersion = contentVersion,
                    expectedGeneration = expectedGeneration,
                    reason = "parser_returned_null",
                    raw = raw,
                    kind = TransientRetryKind.INCOMPLETE_CARD
                ) == TransientRetryScheduleResult.SCHEDULED
            ) {
                terminal("RETRY_SCHEDULED", "parser_returned_null")
                return
            }
            lastFailedVersion = contentVersion
            lastFailedAttemptAt = now
            // The source notification exists; a local parser failure is evidence about the
            // assistant, not evidence that the CGM app or sensor is unavailable.
            val sourceState = SiliconConnectionStore.notificationState(this, sbn.packageName)
            sendBroadcast(
                android.content.Intent(ACTION_SOURCE_HEALTH_CHANGED).setPackage(packageName)
            )
            Log.w(TAG, "Glucose notification parse failed")
            val summarizedRaw = summarizeDiagnosticRaw(raw)
            val failureSignature = "${sbn.packageName}|${sourceState.name}|$summarizedRaw"
            val failureChanged = failureSignature != lastReportedSourceFailureSignature
            if (failureChanged) {
                persistSourceFailure(now, failureSignature)
                BridgeEventStore.recordDetailed(
                    this,
                    category = "parse",
                    stage = "extract_glucose",
                    outcome = "FAILED",
                    summary = "闭环助手未能解析当前血糖通知，血糖源状态保持不变",
                    details = mapOf(
                        "trigger" to trigger,
                        "notificationKey" to sbn.key,
                        "notificationPostTime" to sbn.postTime,
                        "sourceId" to sourceId,
                        "sourcePackage" to sbn.packageName,
                        "sourceDisplayName" to sourceDisplayName,
                        "raw" to summarizedRaw,
                        "hasCustomViewText" to hasCustomViewText,
                        "sourceNotificationState" to sourceState.name,
                        "failureChanged" to true,
                        "failureStartedAt" to sourceFailureStartedAt
                    ) + customViews.diagnosticDetails()
                )
            } else {
                BridgeEventStore.recordDetailedThrottled(
                    this,
                    category = "parse",
                    throttleKey = "parser_failure_${failureSignature.hashCode()}",
                    stage = "extract_glucose",
                    outcome = "STILL_FAILED",
                    summary = "闭环助手仍未能解析当前血糖通知",
                    details = mapOf(
                        "trigger" to trigger,
                        "notificationKey" to sbn.key,
                        "notificationPostTime" to sbn.postTime,
                        "sourceId" to sourceId,
                        "sourcePackage" to sbn.packageName,
                        "sourceDisplayName" to sourceDisplayName,
                        "raw" to summarizedRaw,
                        "sourceNotificationState" to sourceState.name,
                        "failureChanged" to false,
                        "failureStartedAt" to sourceFailureStartedAt,
                        "failureDurationMillis" to (now - sourceFailureStartedAt).coerceAtLeast(0L)
                    ) + customViews.diagnosticDetails(),
                    minIntervalMillis = SOURCE_FAILURE_LOG_INTERVAL_MILLIS
                )
            }
            runCatching {
                AssistantPersistentStatusNotification.refresh(this, "source_notification_unavailable")
            }.onFailure { recordLoopFailure("refresh_source_problem", it) }
            terminal("PARSE_FAILED", "parser_returned_null_after_retries")
            return
        }
        val candidate = GlucoseNotification(
            rawTitle = title,
            rawText = raw,
            valueText = parsed.valueText,
            arrowText = parsed.arrowText,
            glucoseTimeText = classification.measurementTimeText,
            sourcePackage = sbn.packageName,
            postTimeMillis = sbn.postTime,
            readAtMillis = System.currentTimeMillis(),
            notificationKey = sbn.key
        )
        val measuredAt = GlucoseMeasurement.measuredAtMillis(candidate)
        val rawValue = GlucoseMeasurement.rawValueMmolL(candidate)
        val validation = ParsedGlucoseValidator.validate(
            rawValueMmolL = rawValue,
            measuredAtMillis = measuredAt,
            observedAtMillis = candidate.readAtMillis
        )
        if (!validation.accepted) {
            val rejected = handleRejectedParsedGlucose(
                sbn = sbn,
                trigger = trigger,
                expectedGeneration = expectedGeneration,
                contentVersion = contentVersion,
                rejectionReason = validation.rejectionReason,
                rawValue = rawValue,
                measuredAt = measuredAt,
                observedAt = candidate.readAtMillis,
                isForegroundService = isForegroundService,
                sourceId = sourceId,
                sourceDisplayName = sourceDisplayName,
                raw = raw,
                notificationWhen = notification.`when`
            )
            terminal(rejected.outcome, rejected.reason, rejected.details)
            return
        }
        val acceptedRawValue = checkNotNull(rawValue)
        val correctionConfig = GlucoseCorrectionStore.configFor(this, candidate.sourcePackage)
        val correctionRequested = correctionConfig.isEnabled()
        val requestedCorrectedValue = if (correctionRequested) {
            (acceptedRawValue + correctionConfig.offsetMmolL).let {
                kotlin.math.round(it * 10.0) / 10.0
            }
        } else {
            acceptedRawValue
        }
        val correctionApplied = correctionRequested &&
            ParsedGlucoseValidator.isValueInRange(requestedCorrectedValue)
        if (correctionRequested && !correctionApplied) {
            BridgeEventStore.recordDetailed(
                this,
                category = "correction",
                stage = "validate_corrected_glucose",
                outcome = "REJECTED_FALLBACK_RAW",
                summary = "校准后血糖未通过范围校验，已改用原始实时血糖",
                details = mapOf(
                    "sourcePackage" to candidate.sourcePackage,
                    "rawValue" to acceptedRawValue,
                    "requestedOffsetMmolL" to correctionConfig.offsetMmolL,
                    "requestedCorrectedValue" to requestedCorrectedValue
                )
            )
        }
        val latest = candidate.copy(
            correctionApplied = correctionApplied,
            correctionOffsetMmolL = if (correctionApplied) {
                correctionConfig.offsetMmolL
            } else {
                0.0
            }
        )
        val effectiveValue = GlucoseMeasurement.valueMmolL(latest) ?: acceptedRawValue
        val sourceRecoveryDetails = sourceFailureStartedAt.takeIf { it > 0L }?.let { startedAt ->
            mapOf(
                "sourceRecovered" to true,
                "sourceFailureStartedAt" to startedAt,
                "sourceFailureDurationMillis" to
                    (latest.readAtMillis - startedAt).coerceAtLeast(0L),
                "previousSourceFailureSignature" to lastReportedSourceFailureSignature
            )
        }.orEmpty()
        val parsedSuccessDetails = mapOf(
                "trigger" to trigger,
                "notificationKey" to sbn.key,
                "notificationPostTime" to latest.postTimeMillis,
                "sourceId" to sourceId,
                "sourcePackage" to latest.sourcePackage,
                "sourceDisplayName" to sourceDisplayName,
                "displayTime" to latest.glucoseTimeText,
                "measuredAt" to measuredAt,
                "readAt" to latest.readAtMillis,
                "readDelayMillis" to latest.readAtMillis - measuredAt,
                "value" to effectiveValue,
                "rawValue" to acceptedRawValue,
                "correctionApplied" to latest.correctionApplied,
                "correctionOffsetMmolL" to latest.correctionOffsetMmolL,
                "trend" to latest.arrowText,
                "raw" to summarizeDiagnosticRaw(raw)
            ) + sourceRecoveryDetails
        // RemoteViews inflation and parsing can be slow. The user may switch sources while this
        // task is running, so revalidate the source captured at enqueue immediately before the
        // first durable or external output. A superseded task remains unprocessed and harmless.
        if (!sourceSelectionCurrent("before_canonical_commit")) return
        val previouslyStored = GlucoseNotificationStore.getLatest(this, latest.sourcePackage)
        val previouslyStoredMeasuredAt = previouslyStored?.let(GlucoseMeasurement::measuredAtMillis)
        val measurementTimeContinuityAssessment =
            assessMeasurementTimeContinuityBeforeCanonicalCommit(
                sourcePackage = latest.sourcePackage,
                notificationKey = sbn.key,
                measurementTimeText = latest.glucoseTimeText,
                inferredMeasuredAtMillis = measuredAt,
                observedAtMillis = latest.readAtMillis,
                previousCanonicalMeasuredAtMillis = previouslyStoredMeasuredAt,
                expectedGeneration = expectedGeneration,
                rawValueMmolL = acceptedRawValue,
                trend = latest.arrowText
            )
        if (measurementTimeContinuityAssessment.hold) {
            lastFailedVersion = contentVersion
            lastFailedAttemptAt = now
            terminal(
                "MEASUREMENT_TIME_CONTINUITY_HELD",
                "measurement_time_continuity_" +
                    measurementTimeContinuityAssessment.outcome.lowercase(),
                mapOf(
                    "guardOutcome" to measurementTimeContinuityAssessment.outcome,
                    "stateCommitted" to measurementTimeContinuityAssessment.stateCommitted,
                    "measurementTokenIncluded" to false,
                    "notificationContentIncluded" to false
                )
            )
            return
        }
        val latestSaveAttempt = saveCanonicalLatest(latest)
        val latestSaveResult = latestSaveAttempt.result
        if (!sourceSelectionCurrent("after_canonical_commit")) return
        if (latestSaveResult == GlucoseNotificationStore.SaveResult.REJECTED_OLDER) {
            BridgeEventStore.recordDetailedThrottled(
                context = this,
                category = "consistency",
                throttleKey = "rejected_older_${latest.sourcePackage}",
                stage = "latest_glucose_guard",
                outcome = "REJECTED_OLDER",
                summary = "已阻止旧血糖覆盖当前实时血糖（重复事件聚合）",
                details = mapOf(
                    "trigger" to trigger,
                    "notificationKey" to sbn.key,
                    "sourceId" to sourceId,
                    "sourcePackage" to latest.sourcePackage,
                    "incomingMeasuredAt" to measuredAt,
                    "storedMeasuredAt" to previouslyStoredMeasuredAt,
                    "incomingValue" to effectiveValue,
                    "storedValue" to previouslyStored?.let(GlucoseMeasurement::valueMmolL),
                    "raw" to summarizeDiagnosticRaw(raw)
                ),
                minIntervalMillis = 60 * 60_000L
            )
            markContentProcessed(sbn.key, contentVersion)
            lastFailedVersion = null
            lastFailedAttemptAt = 0L
            terminal(
                "OLDER_THAN_CURRENT",
                "incoming_reading_older_than_latest",
                mapOf(
                    "incomingMeasuredAt" to measuredAt,
                    "storedMeasuredAt" to previouslyStoredMeasuredAt
                )
            )
            return
        }
        if (latestSaveResult == null ||
            latestSaveResult == GlucoseNotificationStore.SaveResult.STORAGE_FAILED
        ) {
            val failureDetails = recordCanonicalStorageFailure(
                trigger = trigger,
                contentVersion = contentVersion,
                effectiveValueMmolL = effectiveValue,
                measuredAtMillis = measuredAt,
                expectedSourcePackage = sbn.packageName,
                saveAttempt = latestSaveAttempt
            )
            terminal(
                "CANONICAL_STORAGE_FAILED",
                "canonical_latest_not_durable",
                failureDetails
            )
            return
        }
        // Data clearing can invalidate privacy/invitation bootstrap while parsing is in flight.
        // Re-check that one-time bootstrap boundary, but never couple local medical outputs to a
        // renewable server entitlement or to server availability.
        if (!localCoreBootstrapAllowed(this)) {
            terminal("PROCESSING_CANCELED", "local_bootstrap_incomplete_before_output")
            return
        }
        val canonicalLatestSaved =
            latestSaveResult == GlucoseNotificationStore.SaveResult.SAVED_NEWER ||
                latestSaveResult ==
                GlucoseNotificationStore.SaveResult.UPDATED_SAME_MEASUREMENT
        if (canonicalLatestSaved && sourceRecoveryDetails.isNotEmpty()) {
            BridgeEventStore.recordDetailed(
                this,
                category = "parse",
                stage = "extract_glucose",
                outcome = "SUCCESS",
                summary = "血糖解析链路已恢复",
                details = parsedSuccessDetails
            )
            clearPersistedSourceFailure()
        }
        // Commit source health before dispatch. All accepted sources publish their card
        // after the AAPS attempt and severe-low evaluation.
        val sourceFreshnessUpdated = commitAcceptedSourceFreshness(
            sourcePackage = sbn.packageName,
            notificationKey = sbn.key,
            measuredAtMillis = measuredAt,
            observedAtMillis = latest.readAtMillis,
            canonicalLatestSaved = canonicalLatestSaved
        )
        if (!sourceSelectionCurrent("before_cadence_and_aaps_dispatch")) return
        if (latestSaveResult == GlucoseNotificationStore.SaveResult.SAVED_NEWER) {
            runCatching {
                BridgeCadenceRecoveryAlarm.scheduleAfterNewReading(
                    context = this,
                    sourcePackage = sbn.packageName,
                    measuredAtMillis = measuredAt,
                    observedAtMillis = latest.readAtMillis,
                    reason = "accepted_new_reading"
                )
            }.onFailure { recordLoopFailure("schedule_cadence_after_new_reading", it) }
        }
        // AAPS is the primary product output, but it is not part of the permanent safety core.
        // Every accepted source reaches the sender; the sender performs the final cross-process
        // policy check immediately before constructing and submitting the broadcast.
        val aapsDispatch = runCatching { AapsBroadcastSender.sendIfEnabled(this, latest) }
            .onFailure { error ->
                recordLoopFailure(
                    "aaps_dispatch",
                    error,
                    mapOf(
                        "value" to effectiveValue,
                        "measuredAt" to measuredAt
                    )
                )
            }
            .getOrDefault(AapsDispatchResult.RETRYABLE_FAILURE)
        if (aapsDispatch == AapsDispatchResult.SOURCE_SUPERSEDED) {
            terminal(
                "QUEUE_CANCELED_SOURCE_CHANGED",
                "aaps_source_superseded_before_broadcast",
                mapOf(
                    "aapsDispatchResult" to aapsDispatch.name,
                    "notificationContentIncluded" to false
                )
            )
            return
        }
        if (!sourceSelectionCurrent("after_aaps_before_glucose_alert")) return
        val aapsTerminal = aapsDispatch.processingTerminal

        // Critical alerts consume the already accepted canonical value. Keep this isolated
        // after AAPS delivery so an audio/notification failure can never block core output.
        val criticalEvaluationAt = System.currentTimeMillis()
        val previousCriticalLow = CriticalLowAlarmStore.state(this)
        val legacyCriticalLowDecision = CriticalLowAlarmPolicy.evaluate(
            previous = previousCriticalLow,
            valueMmolL = effectiveValue,
            measuredAt = measuredAt,
            now = criticalEvaluationAt
        )
        // Execute the real safety output before any shadow/audit work. Shadow evaluation is
        // intentionally downstream so malformed profiles, logging, or future audit growth can
        // never delay the severe-low alarm.
        runCatching {
            GlucoseAlertManager.handleReadingAt(
                this,
                valueMmolL = effectiveValue,
                measuredAt = measuredAt,
                now = criticalEvaluationAt,
                expectedSourcePackage = selectedSourcePackageAtEnqueue
            )
        }.onFailure { error ->
            recordLoopFailure(
                "glucose_alert",
                error,
                mapOf("value" to effectiveValue, "measuredAt" to measuredAt)
            )
        }
        if (sourceFreshnessUpdated) {
            runCatching {
                AssistantPersistentStatusNotification.requestAcceptedRefresh(
                    this, trigger = "accepted_glucose_source_recovered", sourcePackage = latest.sourcePackage
                )
            }.onFailure { recordLoopFailure("refresh_persistent_notification", it) }
        }
        if (declarativeProfile != null) {
            runCatching {
                val shadow = DeclarativeGlucoseEngine.evaluate(
                    profile = declarativeProfile,
                    input = profileInput,
                    rawTitle = title,
                    rawText = raw,
                    postTimeMillis = sbn.postTime,
                    readAtMillis = latest.readAtMillis,
                    notificationKey = sbn.key,
                    profileImageTrend = if (sisensingCard != null) {
                        sisensingCard.trend
                    } else {
                        customContentProfileTrend ?: customBigContentProfileTrend
                    },
                    contentFingerprint = profileContentVersion,
                    duplicate = profileContentDuplicate,
                    correctionEnabled = correctionRequested,
                    correctionOffsetMmolL = correctionConfig.offsetMmolL,
                    previousCriticalLow = previousCriticalLow,
                    criticalEvaluationAt = criticalEvaluationAt
                )
                ProfileEndToEndShadowAudit.observeAccepted(
                    context = this,
                    sourcePackage = sbn.packageName,
                    profileSource = if (
                        declarativeProfile == null
                    ) "MIGRATION" else "SIGNED",
                    legacy = ProfileShadowEvaluation(
                        classification = classification,
                        measuredAtMillis = measuredAt,
                        rawValueMmolL = acceptedRawValue,
                        trend = latest.arrowText,
                        contentFingerprint = legacyContentVersion,
                        duplicate = legacyContentDuplicate,
                        correctedValueMmolL = effectiveValue,
                        notification = latest,
                        aapsPayload = AapsBroadcastSender.payloadForAudit(latest),
                        criticalLowDecision = legacyCriticalLowDecision
                    ),
                    shadow = shadow
                )
            }.onFailure { error -> recordLoopFailure("profile_end_to_end_shadow", error) }
        }

        if (!sourceSelectionCurrent("after_alert_before_history_and_cloud")) return
        val historyResult = runCatching { GlucoseHistoryStore.saveCanonical(this, latest) }
            .onFailure { recordLoopFailure("append_local_history", it) }
        val historySaveResult = historyResult.getOrNull()
        val inserted = historySaveResult ==
            com.sam.closedloop.data.CanonicalHistorySaveResult.INSERTED
        val historyDetails = mapOf(
            "measuredAt" to measuredAt,
            "sourceId" to sourceId,
            "sourcePackage" to latest.sourcePackage,
            "sourceDisplayName" to sourceDisplayName,
            "value" to effectiveValue,
            "trend" to latest.arrowText
        )
        if (historyResult.isFailure) {
            BridgeEventStore.recordDetailed(
                this, "history", "append_local_history", "FAILED",
                "血糖写入本地历史失败", historyDetails
            )
        }
        runCatching {
            GlucoseWidgetUpdater.refreshAll(
                this,
                trigger = "accepted_glucose:$processingId"
            )
        }
            .onFailure { recordLoopFailure("refresh_home_widgets", it) }
        val canonicalConsistent = auditCanonicalConsistency(latest, measuredAt, effectiveValue)
        sendBroadcast(android.content.Intent(ACTION_GLUCOSE_UPDATED).setPackage(packageName))
        // Calendar display is optional and asynchronous. It must never delay AAPS, alerts,
        // local history or network queueing on the canonical glucose path.
        GlucoseCalendarWriter.requestWrite(this, latest)
        completeAcceptedPipeline(
            AcceptedPipelineCompletion(
                sbn = sbn,
                trigger = trigger,
                processingId = processingId,
                callbackReceivedAt = callbackReceivedAt,
                processingStartedAt = processingStartedAt,
                latest = latest,
                sourceId = sourceId,
                measuredAtMillis = measuredAt,
                contentVersion = contentVersion,
                canonicalLatestSaved = canonicalLatestSaved,
                sourceFreshnessUpdated = sourceFreshnessUpdated,
                historyInserted = inserted,
                historyWriteResultName = historySaveResult?.name,
                historyCompleted = historyResult.isSuccess,
                queueInserted = false,
                queueCompleted = true, // Developer-cloud queue retired; no upload is required.
                aapsDispatch = aapsDispatch,
                canonicalConsistency = canonicalConsistent
            )
        )
    }

    /**
     * A validated severe low is the sole output allowed when canonical storage is unavailable.
     * The caller always returns immediately afterwards, so this fail-safe can never fall through
     * into AAPS, ordinary alerts, history, cloud work, cadence, or user-visible freshness state.
     */
    private fun saveCanonicalLatest(
        latest: GlucoseNotification
    ): CanonicalLatestSaveAttempt {
        var failureClass: String? = null
        val result = runCatching {
            GlucoseNotificationStore.saveIfNotOlder(this, latest)
        }.onFailure { error ->
            failureClass = error.javaClass.name
            recordLoopFailure("save_latest_glucose", error)
        }.getOrNull()
        return CanonicalLatestSaveAttempt(result, failureClass)
    }

    private fun assessMeasurementTimeContinuityBeforeCanonicalCommit(
        sourcePackage: String,
        notificationKey: String,
        measurementTimeText: String?,
        inferredMeasuredAtMillis: Long,
        observedAtMillis: Long,
        previousCanonicalMeasuredAtMillis: Long?,
        expectedGeneration: Long,
        rawValueMmolL: Double,
        trend: String?
    ): AbsoluteTimeAliasGuardStore.Assessment {
        val assessment = AbsoluteTimeAliasGuardStore.assess(
            context = this,
            sourcePackage = sourcePackage,
            notificationKey = notificationKey,
            measurementTimeText = measurementTimeText,
            measurementTimeKind = AbsoluteTimeAliasPolicy.measurementTimeKind(
                measurementTimeText
            ),
            inferredMeasuredAtMillis = inferredMeasuredAtMillis,
            observedAtMillis = observedAtMillis,
            previousCanonicalMeasuredAtMillis = previousCanonicalMeasuredAtMillis,
            connectionGeneration = expectedGeneration,
            rawValueMmolL = rawValueMmolL,
            trend = trend
        )
        if (assessment.hold ||
            assessment.outcome ==
            AbsoluteTimeAliasPolicy.Outcome.ALLOW_AFTER_CONFIRMATION.name
        ) {
            BridgeEventStore.recordDetailedThrottled(
                context = this,
                category = "consistency",
                throttleKey =
                    "measurement_time_continuity_${sourcePackage}_${assessment.outcome}",
                stage = "measurement_time_continuity_guard",
                outcome = if (assessment.hold) "HELD" else "ALLOW_AFTER_CONFIRMATION",
                summary = if (assessment.hold) {
                    "测量时间缺少可靠连续性基线或跨越长中断，已等待下一条连续读数确认"
                } else {
                    "测量时间已由同一通知连接中的下一条连续读数确认"
                },
                details = mapOf(
                    "sourcePackage" to sourcePackage,
                    "guardOutcome" to assessment.outcome,
                    "stateCommitted" to assessment.stateCommitted,
                    "connectionGeneration" to expectedGeneration,
                    "longGapMillis" to assessment.longGapMillis,
                    "confirmationAdvanceMillis" to assessment.confirmationAdvanceMillis,
                    "measurementTokenIncluded" to false,
                    "notificationContentIncluded" to false
                ),
                minIntervalMillis = 5 * 60_000L
            )
        }
        return assessment
    }

    private fun commitAcceptedSourceFreshness(
        sourcePackage: String,
        notificationKey: String,
        measuredAtMillis: Long,
        observedAtMillis: Long,
        canonicalLatestSaved: Boolean
    ): Boolean {
        val sourceFreshnessUpdated = canonicalLatestSaved && runCatching {
            SiliconConnectionStore.markDataReceived(
                this,
                sourcePackage,
                measuredAtMillis,
                observedAtMillis
            )
        }.onFailure { recordLoopFailure("save_source_status", it) }.getOrDefault(false)
        if (canonicalLatestSaved && !sourceFreshnessUpdated) {
            BridgeEventStore.recordDetailed(
                this,
                category = "consistency",
                stage = "save_source_freshness",
                outcome = "SOURCE_FRESHNESS_STATE_COMMIT_FAILED",
                summary = "有效血糖已保存，但来源新鲜度状态提交失败，将保留通知重试",
                details = mapOf(
                    "sourcePackage" to sourcePackage,
                    "notificationRetainedForRetry" to true,
                    "notificationContentIncluded" to false
                )
            )
        }
        if (canonicalLatestSaved) {
            clearTransientCardRetriesForNotification(notificationKey, "RECOVERED")
        }
        val acceptedHealth = if (
            sourceFreshnessUpdated &&
            GlucoseSourceStore.selectedPackageForOutput(this) == sourcePackage
        ) {
            runCatching { BridgeHealthEvaluator.evaluate(this) }
                .onFailure { recordLoopFailure("evaluate_accepted_glucose_health", it) }
                .getOrNull()
        } else {
            null
        }
        val acceptedReadingFresh = acceptedHealth?.glucoseState ==
            BridgeHealthEvaluator.GlucoseState.FRESH
        if (acceptedReadingFresh) {
            runCatching { AssistantNotificationManager.clearNoDataProblem(this) }
                .onFailure { recordLoopFailure("clear_no_data_problem", it) }
            completeSourceAppRecoveryWindowIfFresh(
                sourcePackage = sourcePackage,
                measuredAtMillis = measuredAtMillis,
                observedAtMillis = observedAtMillis
            )
        }
        if (sourceFreshnessUpdated && GlucoseSourceStore.selectedPackageForOutput(this) == sourcePackage) {
            val health = acceptedHealth ?: runCatching { BridgeHealthEvaluator.evaluate(this) }
                .onFailure { recordLoopFailure("evaluate_accepted_glucose_health", it) }
                .getOrNull()
            if (health != null) {
                runCatching {
                    GlucoseDataLossAlertManager.evaluate(this, health, "accepted_glucose_source_recovered")
                }.onFailure { recordLoopFailure("evaluate_data_loss_alert", it) }
                if (!acceptedReadingFresh) {
                    runCatching { AssistantNotificationManager.refreshNoDataProblemIfActive(this, health) }
                        .onFailure { recordLoopFailure("reconcile_no_data_alert", it) }
                }
            }
        }
        return sourceFreshnessUpdated
    }

    private fun recordCanonicalStorageFailure(
        trigger: String,
        contentVersion: String,
        effectiveValueMmolL: Double,
        measuredAtMillis: Long,
        expectedSourcePackage: String,
        saveAttempt: CanonicalLatestSaveAttempt
    ): Map<String, Any?> {
        val failSafe = runCanonicalStorageFailureCriticalLowFailSafe(
            effectiveValueMmolL = effectiveValueMmolL,
            measuredAtMillis = measuredAtMillis,
            expectedSourcePackage = expectedSourcePackage
        )
        lastFailedVersion = contentVersion
        lastFailedAttemptAt = System.currentTimeMillis()
        val terminalDetails = mapOf(
            "saveResult" to saveAttempt.result?.name,
            "failureClass" to saveAttempt.failureClass,
            "criticalLowFailSafeEligible" to failSafe.eligible,
            "criticalLowFailSafeAttempted" to failSafe.attempted,
            "criticalLowFailSafeCompleted" to failSafe.completed,
            "criticalLowFailSafeEvaluatedAt" to failSafe.evaluatedAtMillis,
            "notificationRetainedForRetry" to true,
            "glucoseContentIncluded" to false
        )
        BridgeEventStore.recordDetailed(
            this,
            category = "consistency",
            stage = "save_canonical_latest",
            outcome = "STORAGE_FAILED",
            summary = "有效血糖未能写入跨进程权威存储，已保留通知等待重试",
            details = terminalDetails + ("trigger" to trigger)
        )
        return terminalDetails
    }

    private fun runCanonicalStorageFailureCriticalLowFailSafe(
        effectiveValueMmolL: Double,
        measuredAtMillis: Long,
        expectedSourcePackage: String
    ): CanonicalStorageFailSafeResult {
        val evaluatedAtMillis = System.currentTimeMillis()
        val previousCriticalLow = runCatching { CriticalLowAlarmStore.state(this) }
            .onFailure { recordLoopFailure("read_critical_low_state_for_storage_fail_safe", it) }
            .getOrDefault(com.sam.closedloop.data.CriticalLowAlarmState())
        val eligible = CanonicalStorageFailurePolicy.shouldRunCriticalLowFailSafe(
            parsedGlucoseValidated = true,
            effectiveValueMmolL = effectiveValueMmolL,
            measuredAtMillis = measuredAtMillis,
            evaluatedAtMillis = evaluatedAtMillis,
            previousCriticalLow = previousCriticalLow
        )
        if (!eligible) {
            return CanonicalStorageFailSafeResult(
                eligible = false,
                attempted = false,
                completed = false,
                evaluatedAtMillis = evaluatedAtMillis
            )
        }
        val attempt = runCatching {
            GlucoseAlertManager.handleReadingAt(
                this,
                valueMmolL = effectiveValueMmolL,
                measuredAt = measuredAtMillis,
                now = evaluatedAtMillis,
                expectedSourcePackage = expectedSourcePackage
            )
        }.onFailure { error ->
            recordLoopFailure("canonical_storage_failure_critical_low_fail_safe", error)
        }
        return CanonicalStorageFailSafeResult(
            eligible = true,
            attempted = true,
            completed = attempt.isSuccess,
            evaluatedAtMillis = evaluatedAtMillis
        )
    }

    private fun recordCallbackProcessingTerminal(
        sbn: StatusBarNotification,
        trigger: String,
        processingId: String,
        callbackReceivedAt: Long,
        processingStartedAt: Long,
        outcome: String,
        terminalReason: String,
        extraDetails: Map<String, Any?> = emptyMap()
    ) {
        if (!shouldRetainLocalDiagnostic("notification", "callback_processing_terminal", outcome, extraDetails)) return
        val completedAt = System.currentTimeMillis()
        val callbackTerminal = trigger == "onNotificationPosted"
        val pollRecoveredReading = trigger == "poll_30s" && outcome.startsWith("ACCEPTED")
        val transientCardRecoveredReading =
            trigger.startsWith(TRANSIENT_CARD_RETRY_TRIGGER_PREFIX) &&
                outcome.startsWith("ACCEPTED")
        val sourceAppWindowRecoveredReading =
            trigger.startsWith(SOURCE_APP_RECOVERY_ATTEMPT_TRIGGER_PREFIX) &&
                outcome.startsWith("ACCEPTED")
        val oneShotSourceRefreshTerminal =
            trigger.startsWith(ONE_SHOT_SOURCE_REFRESH_TRIGGER_PREFIX)
        if (!callbackTerminal &&
            !pollRecoveredReading &&
            !transientCardRecoveredReading &&
            !sourceAppWindowRecoveredReading &&
            !oneShotSourceRefreshTerminal
        ) return
        runCatching {
            val timingDetails = linkedMapOf<String, Any?>(
                "trigger" to trigger,
                "notificationPostTime" to sbn.postTime,
                "callbackReceivedAt" to callbackReceivedAt,
                "processingStartedAt" to processingStartedAt,
                "processingCompletedAt" to completedAt,
                "queueWaitMillis" to
                    (processingStartedAt - callbackReceivedAt).coerceAtLeast(0L),
                "processingDurationMillis" to
                    (completedAt - processingStartedAt).coerceAtLeast(0L),
                "terminalReason" to terminalReason
            )
            activeProcessingTiming?.takeIf { it.id == processingId }?.let { timing ->
                timing.callbackEntry?.let { entry ->
                    timingDetails["callbackEntryAt"] = entry.wallAt
                    timingDetails["callbackEntryElapsedRealtime"] = entry.elapsedAt
                    timingDetails["callbackEntryUptimeMillis"] = entry.uptimeAt
                    timingDetails["callbackPreQueueElapsedMillis"] =
                        (timing.queuedElapsed - entry.elapsedAt).coerceAtLeast(0L)
                    timingDetails["callbackPreQueueUptimeMillis"] = timing.queuedUptime?.let {
                        (it - entry.uptimeAt).coerceAtLeast(0L)
                    }
                    timingDetails["callbackQueueUptimeMillis"] = timing.startedUptime?.let { started ->
                        timing.queuedUptime?.let { (started - it).coerceAtLeast(0L) }
                    }
                }
                timingDetails["queueElapsedMillis"] = timing.startedElapsed - timing.queuedElapsed
                timingDetails["processingElapsedMillis"] = SystemClock.elapsedRealtime() - timing.startedElapsed
                timingDetails["processingThreadCpuMillis"] = (android.os.Debug.threadCpuTimeNanos() - timing.startedCpu) / 1_000_000
            }
            if (oneShotSourceRefreshTerminal) {
                timingDetails["requestId"] = trigger.removePrefix(ONE_SHOT_SOURCE_REFRESH_TRIGGER_PREFIX)
                timingDetails["notificationContentIncluded"] = false
            }
            val callbackDetails = if (callbackTerminal) {
                linkedMapOf<String, Any?>(
                    "processingId" to processingId,
                    "sourcePackage" to sbn.packageName,
                    "notificationKey" to sbn.key,
                    "notificationWhen" to sbn.notification?.`when`
                ) + extraDetails
            } else {
                // Recovery breadcrumbs intentionally exclude package identity, notification keys,
                // rendered content, glucose values, rule data, and downstream payload details.
                emptyMap()
            }
            BridgeEventStore.recordDetailed(
                context = this,
                category = "notification",
                stage = if (callbackTerminal) {
                    "callback_processing_terminal"
                } else {
                    "recovery_processing_terminal"
                },
                outcome = outcome,
                summary = when {
                    pollRecoveredReading -> "N4102"
                    transientCardRecoveredReading -> "N4103"
                    sourceAppWindowRecoveredReading -> "N4104"
                    oneShotSourceRefreshTerminal ->
                        "一次性动态血糖通知扫描已完成卡片处理"
                    outcome == "ACCEPTED" -> "通知回调已完成并形成可接收血糖"
                    outcome == "FAILED_EXCEPTION" -> "通知回调处理因助手内部异常终止"
                    outcome == "PIPELINE_RETRY_PENDING" ->
                        "通知已解析，但后续处理尚未全部完成"
                    else -> "通知回调已完成，但没有形成新的可接收血糖"
                },
                details = timingDetails + callbackDetails
            )
            if (oneShotSourceRefreshTerminal) {
                BridgeEventStore.recordDetailed(
                    context = this,
                    category = "notification",
                    stage = "source_refresh_transaction",
                    outcome = "PROCESS_TERMINAL_$outcome",
                    summary = "一次性动态血糖通知扫描已完成卡片处理",
                    details = mapOf(
                        "requestId" to
                            trigger.removePrefix(ONE_SHOT_SOURCE_REFRESH_TRIGGER_PREFIX),
                        "processingStartedAt" to processingStartedAt,
                        "processingCompletedAt" to completedAt,
                        "processingDurationMillis" to
                            (completedAt - processingStartedAt).coerceAtLeast(0L),
                        "terminalReason" to terminalReason,
                        "notificationContentIncluded" to false
                    )
                )
            }
        }.onFailure { error ->
            Log.e(TAG, "Failed to persist callback terminal: ${error.javaClass.simpleName}")
        }
    }

    /**
     * Periodic, low-volume proof of where the source-to-cloud pipeline currently stops.
     * Healthy snapshots are sparse; a state transition is always recorded immediately.
     */




    /** Records only framework metadata; notification text and RemoteViews content are excluded. */
    private fun recordSelectedSourceActiveScan(
        sourcePackage: String,
        sourceNotifications: List<StatusBarNotification>,
        trigger: String
    ): Boolean {
        val previousObservation = SourceNotificationObservationStore.snapshot(this, sourcePackage)
        val preferredKeyHash = previousObservation.lastCallbackNotificationKeyHash
            ?: previousObservation.lastActivePollNotificationKeyHash
            ?: previousObservation.lastScannedNotificationKeyHash
        val latestSourceNotification = sourceNotifications.firstOrNull {
            preferredKeyHash != null && it.key.hashCode() == preferredKeyHash
        } ?: sourceNotifications.maxWithOrNull(
            compareBy<StatusBarNotification>(
                {
                    if (((it.notification?.flags ?: 0) and
                            Notification.FLAG_FOREGROUND_SERVICE) != 0
                    ) 1 else 0
                },
                { if (it.isOngoing) 1 else 0 },
                { it.postTime }
            )
        )
        return runCatching {
            SourceNotificationObservationStore.recordScan(
                context = this,
                sourcePackage = sourcePackage,
                sourceNotificationCount = sourceNotifications.size,
                latestNotification = latestSourceNotification?.scannedMetadata(),
                scannedNotifications = sourceNotifications
                    .take(MAX_SCANNED_SOURCE_NOTIFICATIONS)
                    .map { it.scannedMetadata() }
            )
        }.onFailure { error ->
            recordLoopFailure(
                "record_source_notification_scan",
                error,
                mapOf(
                    "trigger" to trigger.take(80),
                    "sourceNotificationCount" to sourceNotifications.size,
                    "notificationContentIncluded" to false
                )
            )
        }.isSuccess
    }

    private fun StatusBarNotification.scannedMetadata() =
        SourceNotificationObservationStore.ScannedNotification(
            notificationId = id,
            notificationKeyHash = key.hashCode(),
            notificationPostTime = postTime,
            notificationWhen = notification?.`when` ?: 0L,
            flags = notification?.flags ?: 0,
            ongoing = isOngoing,
            foregroundService = ((notification?.flags ?: 0) and
                Notification.FLAG_FOREGROUND_SERVICE) != 0
        )

    /** Runs on the serial bridge queue after every notification selected by the active scan. */
    private fun publishActiveSourceScanCompletion(
        trigger: String,
        activeNotificationCount: Int,
        expectedGeneration: Long
    ) {
        if (!isCurrentConnection(expectedGeneration)) return
        runCatching {
            val health = BridgeHealthEvaluator.evaluate(this)
            AssistantNotificationManager.refreshNoDataProblemIfActive(this, health)
        }.onFailure { recordLoopFailure("refresh_recovery_no_data_alert_evidence", it) }
        runCatching {
            AssistantPersistentStatusNotification.refresh(
                this,
                trigger = trigger,
                listenerInitializationGraceMillis = remainingStartupGraceMillis(),
                refreshWidgets = false
            )
        }.onFailure { recordLoopFailure("refresh_after_recovery_active_scan", it) }
    }

    private fun startSourceAppRecoveryWindow(
        request: SourceAppRecoveryRequestStore.Request
    ): Boolean {
        if (!localCoreBootstrapAllowed(this) ||
            !listenerConnected ||
            !::pollingHandler.isInitialized ||
            !::bridgeHandler.isInitialized
        ) {
            return false
        }
        val now = System.currentTimeMillis()
        if (!NotificationContentRecoveryPolicy.requestStillUsable(
                request.requestedAtMillis,
                now
            )
        ) {
            SourceAppRecoveryRequestStore.clear(this, request.id)
            return false
        }
        val sourcePackage = GlucoseSourceStore.selectedPackageForOutput(this) ?: run {
            BridgeEventStore.recordDetailed(
                this,
                category = "notification",
                stage = "source_app_recovery_window",
                outcome = "START_FAILED_SOURCE_AUTHORITY_UNAVAILABLE",
                summary = "血糖来源权威状态暂不可读，未启动通知恢复扫描",
                details = mapOf("notificationContentIncluded" to false)
            )
            return false
        }
        val window = SourceAppRecoveryWindow(
            id = UUID.randomUUID().toString(),
            requestId = request.id,
            trigger = request.trigger,
            sourcePackage = sourcePackage,
            requestedAtMillis = request.requestedAtMillis,
            startedAtMillis = now,
            expectedGeneration = connectionGeneration,
            baselineMeasuredAtMillis = SiliconConnectionStore.getLastDataTime(
                this,
                sourcePackage
            )
        )
        val superseded = synchronized(sourceAppRecoveryWindowLock) {
            sourceAppRecoveryWindow.also { sourceAppRecoveryWindow = window }
        }
        clearProcessedContentVersions()
        lastFailedVersion = null
        lastFailedAttemptAt = 0L
        BridgeEventStore.recordDetailed(
            this,
            category = "notification",
            stage = "source_app_recovery_window",
            outcome = "STARTED",
            summary = "已请求打开动态血糖仪，开始有界扫描当前通知",
            details = mapOf(
                "recoveryWindowId" to window.id,
                "requestId" to window.requestId,
                "trigger" to window.trigger,
                "requestedAt" to window.requestedAtMillis,
                "requestAgeMillis" to (now - window.requestedAtMillis).coerceAtLeast(0L),
                "startedAt" to window.startedAtMillis,
                "connectionGeneration" to window.expectedGeneration,
                "baselineMeasuredAt" to window.baselineMeasuredAtMillis.takeIf { it > 0L },
                "attemptCount" to
                    NotificationContentRecoveryPolicy.sourceAppRecoveryOffsetsMillis().size,
                "scheduledWindowDurationMillis" to
                    NotificationContentRecoveryPolicy.sourceAppRecoveryOffsetsMillis()
                        .lastOrNull(),
                "supersededWindowId" to superseded?.id,
                "notificationContentIncluded" to false
            )
        )
        val offsets = NotificationContentRecoveryPolicy.sourceAppRecoveryOffsetsMillis()
        offsets.forEachIndexed { index, delayMillis ->
            val posted = pollingHandler.postDelayed(
                {
                    // Acquire at execution time for every attempt. A lease acquired while the
                    // 1/3/6/12/25/45-second delay is pending would waste most of its bounded
                    // lifetime before the active-notification Binder query even starts.
                    val transactionLease = BridgeCpuWakeLock.acquireLease(
                        this,
                        trigger = "source_app_recovery_attempt_transaction",
                        correlationId = "${window.id}:${index + 1}",
                        timeoutMillis = RECOVERY_TRANSACTION_WAKE_LOCK_MILLIS
                    )
                    runCatching {
                        runSourceAppRecoveryAttempt(
                            recoveryWindowId = window.id,
                            attempt = index + 1,
                            totalAttempts = offsets.size,
                            scheduledOffsetMillis = delayMillis,
                            transactionLease = transactionLease
                        )
                    }.onFailure { error ->
                        transactionLease?.release("UNEXPECTED_ATTEMPT_EXCEPTION")
                        recordLoopFailure(
                            "source_app_recovery_attempt",
                            error,
                            mapOf(
                                "attempt" to (index + 1),
                                "recoveryWindowId" to window.id
                            )
                        )
                        if (index == offsets.lastIndex) {
                            finishSourceAppRecoveryWindowExhausted(window.id)
                        }
                    }
                },
                delayMillis
            )
            if (!posted) {
                BridgeEventStore.recordDetailed(
                    this,
                    category = "notification",
                    stage = "source_app_recovery_window",
                    outcome = "ATTEMPT_SCHEDULE_FAILED",
                    summary = "动态血糖仪恢复扫描未能进入查询队列",
                    details = mapOf(
                        "recoveryWindowId" to window.id,
                        "attempt" to (index + 1),
                        "totalAttempts" to offsets.size,
                        "scheduledOffsetMillis" to delayMillis,
                        "notificationContentIncluded" to false
                    )
                )
                if (index == offsets.lastIndex) {
                    finishSourceAppRecoveryWindowExhausted(window.id)
                }
            }
        }
        return true
    }

    private fun scheduleOneShotSelectedSourceScan(trigger: String): Boolean {
        if (!localCoreBootstrapAllowed(this) ||
            !listenerConnected ||
            !::pollingHandler.isInitialized ||
            !::bridgeHandler.isInitialized
        ) {
            return false
        }
        val requestId = UUID.randomUUID().toString()
        val expectedGeneration = connectionGeneration
        BridgeEventStore.recordDetailed(
            this,
            category = "notification",
            stage = "source_refresh_transaction",
            outcome = "REQUESTED",
            summary = "已请求一次受保护的动态血糖活动通知扫描",
            details = mapOf(
                "requestId" to requestId,
                "trigger" to trigger.take(80),
                "connectionGeneration" to expectedGeneration,
                "notificationContentIncluded" to false
            )
        )
        val transactionLease = BridgeCpuWakeLock.acquireLease(
            this,
            trigger = "one_shot_source_refresh_transaction",
            correlationId = requestId,
            timeoutMillis = RECOVERY_TRANSACTION_WAKE_LOCK_MILLIS
        )
        val posted = pollingHandler.post {
            runCatching {
                runOneShotSelectedSourceScan(
                    requestId,
                    trigger,
                    expectedGeneration,
                    transactionLease
                )
            }.onFailure { error ->
                transactionLease?.release("UNEXPECTED_TRANSACTION_EXCEPTION")
                recordLoopFailure(
                    "one_shot_source_refresh_transaction",
                    error,
                    mapOf("requestId" to requestId, "trigger" to trigger.take(80))
                )
                recordOneShotSourceScanTerminal(
                    requestId,
                    trigger,
                    "PROCESS_TERMINAL_UNEXPECTED_EXCEPTION"
                )
            }
        }
        if (!posted) {
            transactionLease?.release("POLLING_HANDLER_REJECTED")
            recordOneShotSourceScanTerminal(
                requestId,
                trigger,
                "PROCESS_TERMINAL_POLLING_HANDLER_REJECTED"
            )
        }
        return posted
    }

    private fun runOneShotSelectedSourceScan(
        requestId: String,
        trigger: String,
        expectedGeneration: Long,
        transactionLease: BridgeCpuWakeLock.Lease?
    ) {
        if (!isCurrentConnection(expectedGeneration)) {
            transactionLease?.release("CONNECTION_SUPERSEDED")
            recordOneShotSourceScanTerminal(
                requestId,
                trigger,
                "PROCESS_TERMINAL_CONNECTION_SUPERSEDED"
            )
            return
        }
        val queryStartedAt = System.currentTimeMillis()
        val sourcePackage = GlucoseSourceStore.selectedPackageForOutput(this) ?: run {
            transactionLease?.release("SOURCE_AUTHORITY_UNAVAILABLE")
            recordOneShotSourceScanTerminal(
                requestId,
                trigger,
                "PROCESS_TERMINAL_SOURCE_AUTHORITY_UNAVAILABLE"
            )
            return
        }
        val query = runCatching {
            val readActiveSourceNotifications = {
                val active = activeNotifications.orEmpty()
                ActiveSourceNotificationQuery(
                    activeNotificationCount = active.size,
                    sourceNotifications = active.filter { it.packageName == sourcePackage }
                )
            }
            if (transactionLease != null) {
                readActiveSourceNotifications()
            } else {
                BridgeCpuWakeLock.withLock(
                    this,
                    trigger = "one_shot_source_refresh_query",
                    timeoutMillis = RECOVERY_TRANSACTION_WAKE_LOCK_MILLIS,
                    block = readActiveSourceNotifications
                )
            }
        }
        val completedAt = System.currentTimeMillis()
        val querySnapshot = query.getOrDefault(
            ActiveSourceNotificationQuery(0, emptyList())
        )
        val sourceNotifications = querySnapshot.sourceNotifications
        BridgeEventStore.recordDetailed(
            this,
            category = "notification",
            stage = "source_refresh_transaction",
            outcome = if (query.isSuccess) "QUERY" else "QUERY_FAILED",
            summary = if (query.isSuccess) {
                "一次性动态血糖活动通知查询已完成"
            } else {
                "一次性动态血糖活动通知查询失败"
            },
            details = mapOf(
                "requestId" to requestId,
                "trigger" to trigger.take(80),
                "queryStartedAt" to queryStartedAt,
                "queryCompletedAt" to completedAt,
                "queryDurationMillis" to (completedAt - queryStartedAt).coerceAtLeast(0L),
                "querySucceeded" to query.isSuccess,
                "sourceNotificationCount" to sourceNotifications.size,
                "errorClass" to query.exceptionOrNull()?.javaClass?.name,
                "notificationContentIncluded" to false
            )
        )
        query.exceptionOrNull()?.let { error ->
            recordLoopFailure(
                "one_shot_source_refresh_query",
                error,
                mapOf("requestId" to requestId, "trigger" to trigger.take(80))
            )
            transactionLease?.release("QUERY_FAILED")
            recordOneShotSourceScanTerminal(requestId, trigger, "PROCESS_TERMINAL_QUERY_FAILED")
            return
        }
        if (!isCurrentConnection(expectedGeneration) ||
            sourcePackage != GlucoseSourceStore.selectedPackageForOutput(this)
        ) {
            transactionLease?.release("QUERY_CONTEXT_SUPERSEDED")
            recordOneShotSourceScanTerminal(
                requestId,
                trigger,
                "PROCESS_TERMINAL_QUERY_CONTEXT_SUPERSEDED"
            )
            return
        }
        if (!NotificationListenerHealthStore.markHeartbeat(this, expectedGeneration)) {
            transactionLease?.release("HEARTBEAT_REJECTED")
            recordOneShotSourceScanTerminal(
                requestId,
                trigger,
                "PROCESS_TERMINAL_HEARTBEAT_REJECTED"
            )
            return
        }
        recordSelectedSourceActiveScan(
            sourcePackage = sourcePackage,
            sourceNotifications = sourceNotifications,
            trigger = "one_shot_source_refresh:$requestId"
        )
        if (sourceNotifications.isEmpty()) {
            val markerPosted = bridgeHandler.post {
                try {
                    publishActiveSourceScanCompletion(
                        trigger = "one_shot_source_refresh_no_card",
                        activeNotificationCount = querySnapshot.activeNotificationCount,
                        expectedGeneration = expectedGeneration
                    )
                    recordOneShotSourceScanTerminal(
                        requestId,
                        trigger,
                        "PROCESS_TERMINAL_NO_SOURCE_NOTIFICATION",
                        sourceNotificationCount = 0
                    )
                } finally {
                    transactionLease?.release("PROCESSING_MARKER_REACHED_NO_CARD")
                }
            }
            if (!markerPosted) {
                transactionLease?.release("BRIDGE_HANDLER_REJECTED_NO_CARD_MARKER")

                recordOneShotSourceScanTerminal(
                    requestId,
                    trigger,
                    "PROCESS_TERMINAL_BRIDGE_HANDLER_REJECTED"
                )
            }
            return
        }
        sourceNotifications.forEach { notification ->
            enqueueNotificationProcessing(
                notification,
                "$ONE_SHOT_SOURCE_REFRESH_TRIGGER_PREFIX$requestId",
                expectedGeneration
            )
        }
        val markerPosted = bridgeHandler.post {
            try {
                publishActiveSourceScanCompletion(
                    trigger = "one_shot_source_refresh_complete",
                    activeNotificationCount = querySnapshot.activeNotificationCount,
                    expectedGeneration = expectedGeneration
                )
                recordOneShotSourceScanTerminal(
                    requestId = requestId,
                    trigger = trigger,
                    outcome = "PROCESS_TERMINAL_QUEUE_DRAINED",
                    sourceNotificationCount = sourceNotifications.size
                )
            } finally {
                transactionLease?.release("PROCESSING_MARKER_REACHED")
            }
        }
        if (!markerPosted) {
            transactionLease?.release("BRIDGE_HANDLER_REJECTED_MARKER")
            recordOneShotSourceScanTerminal(
                requestId,
                trigger,
                "PROCESS_TERMINAL_BRIDGE_HANDLER_REJECTED"
            )
        }
    }

    private fun recordOneShotSourceScanTerminal(
        requestId: String,
        trigger: String,
        outcome: String,
        sourceNotificationCount: Int? = null
    ) {
        BridgeEventStore.recordDetailed(
            this,
            category = "notification",
            stage = "source_refresh_transaction",
            outcome = outcome,
            summary = if (outcome == "PROCESS_TERMINAL_QUEUE_DRAINED") {
                "一次性动态血糖通知扫描已完成串行卡片处理"
            } else {
                "一次性动态血糖通知扫描已结束，未进入卡片处理"
            },
            details = mapOf(
                "requestId" to requestId,
                "trigger" to trigger.take(80),
                "sourceNotificationCount" to sourceNotificationCount,
                "notificationContentIncluded" to false
            )
        )
    }

    private fun runSourceAppRecoveryAttempt(
        recoveryWindowId: String,
        attempt: Int,
        totalAttempts: Int,
        scheduledOffsetMillis: Long,
        transactionLease: BridgeCpuWakeLock.Lease? = null
    ) {
        val window = synchronized(sourceAppRecoveryWindowLock) {
            sourceAppRecoveryWindow?.takeIf { it.id == recoveryWindowId }
        } ?: run {
            transactionLease?.release("WINDOW_ALREADY_TERMINAL")
            return
        }
        if (!isCurrentConnection(window.expectedGeneration)) {
            transactionLease?.release("CONNECTION_SUPERSEDED")
            return
        }
        val currentOutputSource = GlucoseSourceStore.selectedPackageForOutput(this)
        if (window.sourcePackage != currentOutputSource) {
            transactionLease?.release(
                if (currentOutputSource == null) {
                    "SOURCE_AUTHORITY_UNAVAILABLE"
                } else {
                    "SOURCE_SELECTION_SUPERSEDED"
                }
            )
            finishSourceAppRecoveryWindowExhausted(window.id)
            return
        }
        val queryStartedAt = System.currentTimeMillis()
        val sourcePackage = window.sourcePackage
        val queryResult = runCatching {
            val readActiveSourceNotifications = {
                val active = activeNotifications.orEmpty()
                ActiveSourceNotificationQuery(
                    activeNotificationCount = active.size,
                    sourceNotifications = active.filter { it.packageName == sourcePackage }
                )
            }
            if (transactionLease != null) {
                readActiveSourceNotifications()
            } else {
                BridgeCpuWakeLock.withLock(
                    this,
                    trigger = "source_app_recovery_query",
                    timeoutMillis = RECOVERY_TRANSACTION_WAKE_LOCK_MILLIS,
                    block = readActiveSourceNotifications
                )
            }
        }
        val querySnapshot = queryResult.getOrDefault(
            ActiveSourceNotificationQuery(0, emptyList())
        )
        val sourceNotifications = querySnapshot.sourceNotifications
        val queryGenerationCurrent = queryResult.isSuccess &&
            isCurrentConnection(window.expectedGeneration) &&
            sourcePackage == GlucoseSourceStore.selectedPackageForOutput(this)
        val heartbeatRecorded = queryGenerationCurrent &&
            NotificationListenerHealthStore.markHeartbeat(
                this,
                window.expectedGeneration
            )
        val queryContextCurrent = queryGenerationCurrent && heartbeatRecorded
        val activeScanEvidenceRecorded = queryContextCurrent &&
            recordSelectedSourceActiveScan(
                sourcePackage = sourcePackage,
                sourceNotifications = sourceNotifications,
                trigger = "source_app_recovery:${window.id}:$attempt"
            )
        synchronized(sourceAppRecoveryWindowLock) {
            sourceAppRecoveryWindow?.takeIf { it.id == window.id }?.let { current ->
                when {
                    queryResult.isFailure -> current.queryFailureCount += 1
                    sourceNotifications.isEmpty() -> current.noSourceNotificationCount += 1
                    else -> current.observedSourceNotificationCount += sourceNotifications.size
                }
                if (activeScanEvidenceRecorded) {
                    current.activeScanKeyHashesByAttempt[attempt] =
                        sourceNotifications.mapTo(mutableSetOf()) { it.key.hashCode() }
                }
            }
        }
        val completedAt = System.currentTimeMillis()
        BridgeEventStore.recordDetailed(
            this,
            category = "notification",
            stage = "source_app_recovery_window",
            outcome = "ATTEMPT",
            summary = if (queryResult.isSuccess) {
                "已扫描本次请求打开的动态血糖仪通知"
            } else {
                "请求打开动态血糖仪后的通知扫描失败"
            },
            details = mapOf(
                "recoveryWindowId" to window.id,
                "trigger" to window.trigger,
                "attempt" to attempt,
                "totalAttempts" to totalAttempts,
                "scheduledOffsetMillis" to scheduledOffsetMillis,
                "actualOffsetMillis" to
                    (queryStartedAt - window.startedAtMillis).coerceAtLeast(0L),
                "queryDurationMillis" to (completedAt - queryStartedAt).coerceAtLeast(0L),
                "querySucceeded" to queryResult.isSuccess,
                "queryContextCurrent" to queryContextCurrent,
                "heartbeatRecorded" to heartbeatRecorded,
                "activeScanEvidenceRecorded" to activeScanEvidenceRecorded,
                "sourceNotificationCount" to sourceNotifications.size,
                "errorClass" to queryResult.exceptionOrNull()?.javaClass?.name,
                "notificationContentIncluded" to false
            )
        )
        queryResult.exceptionOrNull()?.let { error ->
            recordLoopFailure(
                "source_app_recovery_query",
                error,
                mapOf("attempt" to attempt, "recoveryWindowId" to window.id)
            )
        }
        if (queryResult.isSuccess && !queryContextCurrent) {
            transactionLease?.release("QUERY_CONTEXT_SUPERSEDED")
            return
        }
        if (queryResult.isFailure) {
            transactionLease?.release("QUERY_FAILED")
        }
        sourceNotifications.forEach { notification ->
            enqueueNotificationProcessing(
                notification,
                "$SOURCE_APP_RECOVERY_ATTEMPT_TRIGGER_PREFIX${window.id}:$attempt",
                window.expectedGeneration
            )
        }
        if (queryResult.isSuccess || attempt == totalAttempts) {
            // enqueueNotificationProcessing posts to the same serial bridge handler. This terminal
            // therefore runs only after every card from the last scan was parsed or rejected.
            val markerPosted = bridgeHandler.post {
                try {
                    if (queryResult.isSuccess) {
                        publishActiveSourceScanCompletion(
                            trigger = "source_app_recovery_attempt_complete",
                            activeNotificationCount = querySnapshot.activeNotificationCount,
                            expectedGeneration = window.expectedGeneration
                        )
                    }
                    if (attempt == totalAttempts) {
                        finishSourceAppRecoveryWindowExhausted(window.id)
                    }
                } finally {
                    transactionLease?.release("PROCESSING_MARKER_REACHED")
                }
            }
            if (!markerPosted) {
                transactionLease?.release("BRIDGE_HANDLER_REJECTED_MARKER")
                if (attempt == totalAttempts) {
                    finishSourceAppRecoveryWindowExhausted(window.id)
                }
            }
        }
    }

    private fun finishSourceAppRecoveryWindowExhausted(recoveryWindowId: String) {
        val window = synchronized(sourceAppRecoveryWindowLock) {
            sourceAppRecoveryWindow
                ?.takeIf { it.id == recoveryWindowId }
                ?.also { sourceAppRecoveryWindow = null }
        } ?: return
        SourceAppRecoveryRequestStore.clear(this, window.requestId)
        val now = System.currentTimeMillis()
        val recoveryOffsets =
            NotificationContentRecoveryPolicy.sourceAppRecoveryOffsetsMillis()
        val totalDurationMillis = (now - window.startedAtMillis).coerceAtLeast(0L)
        val sourceNotificationState = SiliconConnectionStore.notificationState(
            this,
            window.sourcePackage
        )
        val currentOutputSource = GlucoseSourceStore.selectedPackageForOutput(this)
        val sourceSelectionStillCurrent = currentOutputSource == window.sourcePackage
        val sourceExplicitlyUnavailable =
            sourceNotificationState == SiliconConnectionStore.NotificationState.DISCONNECTED ||
                sourceNotificationState == SiliconConnectionStore.NotificationState.UNAVAILABLE
        val listenerSessionStillCurrent = isCurrentConnection(window.expectedGeneration)
        val listenerRecoveryEligible = NotificationContentRecoveryPolicy
            .shouldRequestListenerRecoveryAfterSourceAppWindow(
                confirmedFreshMetadataStaleContent =
                    window.staleContentContradictionCount > 0,
                sourceExplicitlyUnavailable = sourceExplicitlyUnavailable
            ) && listenerSessionStillCurrent && sourceSelectionStillCurrent
        BridgeEventStore.recordDetailed(
            this,
            category = "notification",
            stage = "source_app_recovery_window",
            outcome = "EXHAUSTED",
            summary = if (listenerRecoveryEligible) {
                "动态血糖活动通知内容持续陈旧，已结束有界扫描并进入受控监听恢复"
            } else {
                "请求打开动态血糖仪后仍未读取到新鲜血糖，证据不足以重绑健康监听"
            },
            details = mapOf(
                "recoveryWindowId" to window.id,
                "requestId" to window.requestId,
                "trigger" to window.trigger,
                "startedAt" to window.startedAtMillis,
                "durationMillis" to totalDurationMillis,
                "totalDurationMillis" to totalDurationMillis,
                "baselineMeasuredAt" to window.baselineMeasuredAtMillis.takeIf { it > 0L },
                "attemptCount" to recoveryOffsets.size,
                "totalAttempts" to recoveryOffsets.size,
                "scheduledWindowDurationMillis" to recoveryOffsets.lastOrNull(),
                "queryFailureCount" to window.queryFailureCount,
                "noSourceNotificationCount" to window.noSourceNotificationCount,
                "observedSourceNotificationCount" to
                    window.observedSourceNotificationCount,
                "staleContentContradictionCount" to
                    window.staleContentContradictionCount,
                "lastContradictionMetadataAt" to
                    window.lastContradictionMetadataAtMillis,
                "sourceNotificationState" to sourceNotificationState.name,
                "sourceSelectionStillCurrent" to
                    sourceSelectionStillCurrent,
                "sourceAuthorityAvailable" to (currentOutputSource != null),
                "listenerSessionStillCurrent" to listenerSessionStillCurrent,
                "listenerRecoveryEligible" to listenerRecoveryEligible,
                "listenerRecoveryEvidenceRequired" to
                    "FRESH_METADATA_MEASUREMENT_TOO_OLD_ACTIVE_SCAN",
                "notificationContentIncluded" to false
            )
        )
        if (listenerRecoveryEligible) {
            requestControlledListenerRecoveryAfterContentExhaustion(
                trigger = "source_app_recovery_window_exhausted_confirmed_stale_content",
                metadataAtMillis = window.lastContradictionMetadataAtMillis
            )
        }
    }

    private fun completeSourceAppRecoveryWindowIfFresh(
        sourcePackage: String,
        measuredAtMillis: Long,
        observedAtMillis: Long
    ) {
        if (SiliconConnectionStore.connectionState(this, sourcePackage) !=
            SiliconConnectionStore.ConnectionState.CONNECTED
        ) {
            return
        }
        val window = synchronized(sourceAppRecoveryWindowLock) {
            sourceAppRecoveryWindow
                ?.takeIf { it.sourcePackage == sourcePackage }
                ?.also { sourceAppRecoveryWindow = null }
        } ?: return
        SourceAppRecoveryRequestStore.clear(this, window.requestId)
        BridgeEventStore.recordDetailed(
            this,
            category = "notification",
            stage = "source_app_recovery_window",
            outcome = "RECOVERED",
            summary = "请求打开动态血糖仪后已读取到新鲜血糖",
            details = mapOf(
                "recoveryWindowId" to window.id,
                "requestId" to window.requestId,
                "trigger" to window.trigger,
                "startedAt" to window.startedAtMillis,
                "recoveredAt" to observedAtMillis,
                "durationMillis" to
                    (observedAtMillis - window.startedAtMillis).coerceAtLeast(0L),
                "measuredAt" to measuredAtMillis,
                "measurementAdvanced" to
                    (measuredAtMillis > window.baselineMeasuredAtMillis),
                "notificationContentIncluded" to false
            )
        )
    }

    private fun isCurrentConnection(expectedGeneration: Long): Boolean =
        expectedGeneration > 0L &&
            listenerConnected &&
            !controlledRestartRequested &&
            connectionGeneration == expectedGeneration

    private fun assessOutputSourceGate(
        notificationSourcePackage: String,
        selectedSourcePackageAtEnqueue: String
    ): OutputSourceGate {
        val currentSourcePackage = GlucoseSourceStore.selectedPackageForOutput(this)
            ?: return OutputSourceGate.AUTHORITY_UNAVAILABLE
        return if (NotificationSourceSelectionPolicy.remainsSelected(
                notificationSourcePackage = notificationSourcePackage,
                selectedSourcePackageAtEnqueue = selectedSourcePackageAtEnqueue,
                currentlySelectedSourcePackage = currentSourcePackage
            )
        ) {
            OutputSourceGate.CURRENT
        } else {
            OutputSourceGate.SOURCE_SUPERSEDED
        }
    }

    private fun requestListenerRecovery(trigger: String, force: Boolean = false): Boolean {
        val durableRecoveryRequested = ListenerRecoveryCoordinator.request(this, trigger, force)
        if (!durableRecoveryRequested) RuntimeService.start(this, trigger)
        BridgeEventStore.recordDetailed(
            this,
            "listener",
            "listener_recovery_signal",
            "REQUESTED",
            "通知监听状态异常，已通知常驻桥接服务执行恢复",
            mapOf(
                "trigger" to trigger,
                "force" to force,
                "durableRecoveryRequested" to durableRecoveryRequested
            )
        )
        return durableRecoveryRequested
    }

    private fun requestControlledListenerRecoveryAfterContentExhaustion(
        trigger: String,
        notificationKeyHash: Int? = null,
        metadataAtMillis: Long? = null,
        metadataAgeMillis: Long? = null
    ) {
        val nowWall = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        var cooldownClaimDurablyCommitted: Boolean? = null
        val decision = synchronized(contentRecoveryClaimLock) {
            val storedLastWall = BridgeStateStore.getLong(
                this,
                STATE_LAST_CONTENT_RECOVERY_REQUEST_AT
            ) ?: 0L
            val storedLastElapsed = BridgeStateStore.getLong(
                this,
                STATE_LAST_CONTENT_RECOVERY_REQUEST_ELAPSED
            ) ?: 0L
            NotificationContentRecoveryPolicy.listenerRecoveryCooldownDecision(
                nowWallMillis = nowWall,
                nowElapsedMillis = nowElapsed,
                lastRequestedWallMillis = maxOf(
                    storedLastWall,
                    lastContentRecoveryRequestAt
                ),
                lastRequestedElapsedMillis = maxOf(
                    storedLastElapsed,
                    lastContentRecoveryRequestElapsed
                )
            ).also { evaluated ->
                if (evaluated.requestRecovery) {
                    lastContentRecoveryRequestAt = nowWall
                    lastContentRecoveryRequestElapsed = nowElapsed
                    cooldownClaimDurablyCommitted = BridgeStateStore.putAll(
                        this,
                        mapOf(
                            STATE_LAST_CONTENT_RECOVERY_REQUEST_AT to nowWall.toString(),
                            STATE_LAST_CONTENT_RECOVERY_REQUEST_ELAPSED to nowElapsed.toString()
                        )
                    )
                }
            }
        }
        val safeDetails = mapOf(
            "trigger" to trigger,
            "notificationKeyHash" to notificationKeyHash,
            "metadataAt" to metadataAtMillis,
            "metadataAgeMillis" to metadataAgeMillis,
            "cooldownMillis" to
                NotificationContentRecoveryPolicy.LISTENER_RECOVERY_COOLDOWN_MILLIS,
            "ageSinceLastRecoveryRequestMillis" to decision.ageSinceLastRequestMillis,
            "remainingCooldownMillis" to decision.remainingCooldownMillis,
            "cooldownClaimDurablyCommitted" to cooldownClaimDurablyCommitted,
            "cooldownSurvivesProcessRestart" to
                (cooldownClaimDurablyCommitted == true),
            "notificationContentIncluded" to false
        )
        if (!decision.requestRecovery) {
            BridgeEventStore.recordDetailed(
                this,
                category = "listener",
                stage = "stale_notification_content_recovery",
                outcome = "LISTENER_RECOVERY_COOLDOWN_SUPPRESSED",
                summary = "通知内容恢复重试已耗尽，但监听重绑仍在冷却期内",
                details = safeDetails
            )
            return
        }
        val durableRecoveryRequested = requestListenerRecovery(trigger, force = true)
        BridgeEventStore.recordDetailed(
            this,
            category = "listener",
            stage = "stale_notification_content_recovery",
            outcome = if (cooldownClaimDurablyCommitted == true) {
                "LISTENER_RECOVERY_REQUESTED"
            } else {
                "LISTENER_RECOVERY_REQUESTED_VOLATILE_COOLDOWN"
            },
            summary = if (cooldownClaimDurablyCommitted == true) {
                "通知内容恢复重试已耗尽，已请求系统重建通知监听连接"
            } else {
                "已请求系统重建通知监听连接，但冷却状态仅在当前进程有效"
            },
            details = safeDetails + mapOf(
                "forced" to true,
                "durableRecoveryRequested" to durableRecoveryRequested
            )
        )
    }

    private fun recordLoopFailure(
        stage: String,
        error: Throwable,
        extra: Map<String, Any?> = emptyMap()
    ) {
        Log.e(TAG, "Bridge loop failed at $stage", error)
        runCatching {
            BridgeEventStore.recordDetailed(
                this,
                "listener",
                stage,
                "FAILED",
                "血糖桥接后台循环异常：${error.javaClass.simpleName}",
                extra + mapOf(
                    "errorClass" to error.javaClass.name,
                    "message" to error.message,
                    "thread" to Thread.currentThread().name
                )
            )
        }
    }

    /**
     * The card, chart and AAPS must all originate from the same canonical measurement.
     * Keep a sampled proof while healthy and emit an unsampled error as soon as the latest
     * card snapshot diverges from the canonical history.
     */
    private fun auditCanonicalConsistency(
        incoming: GlucoseNotification,
        incomingMeasuredAt: Long,
        incomingValue: Double?
    ): Boolean? = runCatching {
            val stored = GlucoseNotificationStore.getLatest(this, incoming.sourcePackage)
            val history = GlucoseHistoryStore.latest(this, incoming.sourcePackage)
            val storedMeasuredAt = stored?.let(GlucoseMeasurement::measuredAtMillis)
            val storedValue = stored?.let(GlucoseMeasurement::valueMmolL)
            val consistent = storedMeasuredAt == incomingMeasuredAt &&
                history?.measuredAtMillis == incomingMeasuredAt &&
                storedValue != null && incomingValue != null &&
                abs(storedValue - incomingValue) < 0.05 &&
                abs(history.valueMmolL - incomingValue) < 0.05
            val details = mapOf(
                "sourcePackage" to incoming.sourcePackage,
                "incomingMeasuredAt" to incomingMeasuredAt,
                "incomingValue" to incomingValue,
                "storedMeasuredAt" to storedMeasuredAt,
                "storedValue" to storedValue,
                "historyMeasuredAt" to history?.measuredAtMillis,
                "historyValue" to history?.valueMmolL,
                "historySourcePackage" to history?.sourcePackage
            )
            if (!consistent) {
                BridgeEventStore.recordDetailed(
                    this,
                    category = "consistency",
                    stage = "canonical_pipeline_audit",
                    outcome = "MISMATCH",
                    summary = "发现顶部血糖与实时历史不一致",
                    details = details
                )
            }
            consistent
        }.getOrElse {
            recordLoopFailure("canonical_pipeline_audit", it)
            null
        }

    private fun isContentAlreadyProcessed(notificationKey: String, contentVersion: String): Boolean =
        synchronized(processedContentVersions) {
            processedContentVersions[notificationKey] == contentVersion
        }

    private fun markContentProcessed(notificationKey: String, contentVersion: String) {
        synchronized(processedContentVersions) {
            processedContentVersions[notificationKey] = contentVersion
        }
    }

    private fun clearProcessedContentVersions() {
        synchronized(processedContentVersions) { processedContentVersions.clear() }
        val cancelled = synchronized(transientReadRetries) {
            transientReadRetries.values.toList().also { transientReadRetries.clear() }
        }
        if (cancelled.isNotEmpty()) {
            BridgeEventStore.recordDetailed(
                this,
                category = "parse",
                stage = "defer_incomplete_source_card",
                outcome = "RETRIES_CANCELLED",
                summary = "通知监听会话重置，旧卡片重读任务已统一取消",
                details = mapOf(
                    "cancelledCount" to cancelled.size,
                    "retryCorrelationIds" to cancelled.map { it.correlationId },
                    "sourcePackages" to cancelled.map { it.sourcePackage }.distinct()
                )
            )
        }
    }

    private fun shouldRetryIncompleteCard(
        classification: GlucoseNotificationClassifier.Result,
        isForegroundService: Boolean
    ): Boolean = isForegroundService && when (classification.kind) {
        // A known source's foreground card can briefly be empty or lack its time/value while it
        // is being redrawn. Alerts and explicit source-status messages must still be handled
        // immediately and are deliberately excluded.
        GlucoseNotificationClassifier.Kind.NOT_GLUCOSE,
        GlucoseNotificationClassifier.Kind.AMBIGUOUS_GLUCOSE -> true
        else -> false
    }

    private fun sourceAppRecoveryAttemptRef(
        trigger: String
    ): SourceAppRecoveryAttemptRef? {
        if (!trigger.startsWith(SOURCE_APP_RECOVERY_ATTEMPT_TRIGGER_PREFIX)) return null
        val encoded = trigger.removePrefix(SOURCE_APP_RECOVERY_ATTEMPT_TRIGGER_PREFIX)
        val separator = encoded.lastIndexOf(':')
        if (separator <= 0 || separator >= encoded.lastIndex) return null
        val recoveryWindowId = encoded.substring(0, separator)
        val attempt = encoded.substring(separator + 1).toIntOrNull() ?: return null
        return SourceAppRecoveryAttemptRef(recoveryWindowId, attempt)
    }

    private fun recordSourceAppStaleContentContradiction(
        attemptRef: SourceAppRecoveryAttemptRef,
        sbn: StatusBarNotification,
        expectedGeneration: Long,
        assessment: NotificationContentRecoveryPolicy.FreshMetadataAssessment
    ) {
        val evidenceCount = synchronized(sourceAppRecoveryWindowLock) {
            val window = sourceAppRecoveryWindow?.takeIf {
                it.id == attemptRef.recoveryWindowId &&
                    it.expectedGeneration == expectedGeneration &&
                    it.sourcePackage == sbn.packageName &&
                    it.activeScanKeyHashesByAttempt[attemptRef.attempt]
                        ?.contains(sbn.key.hashCode()) == true
            } ?: return@synchronized null
            window.staleContentContradictionCount += 1
            window.lastContradictionMetadataAtMillis = assessment.newestMetadataAtMillis
            window.staleContentContradictionCount
        }
        if (evidenceCount == null) {
            BridgeEventStore.recordDetailedThrottled(
                context = this,
                category = "notification",
                throttleKey = "source_app_stale_content_without_scan_evidence",
                stage = "source_app_recovery_window",
                outcome = "CONTRADICTION_NOT_CONFIRMED",
                summary = "通知内容虽陈旧，但缺少同次活动通知扫描证据，未据此重绑监听",
                details = mapOf(
                    "recoveryWindowId" to attemptRef.recoveryWindowId,
                    "attempt" to attemptRef.attempt,
                    "notificationKeyHash" to sbn.key.hashCode(),
                    "metadataAt" to assessment.newestMetadataAtMillis,
                    "notificationContentIncluded" to false
                ),
                minIntervalMillis = 5 * 60_000L
            )
            return
        }
        BridgeEventStore.recordDetailed(
            this,
            category = "notification",
            stage = "source_app_recovery_window",
            outcome = "STALE_CONTENT_CONTRADICTION_CONFIRMED",
            summary = "活动通知元数据已更新，但同一卡片仍只暴露陈旧血糖内容",
            details = mapOf(
                "recoveryWindowId" to attemptRef.recoveryWindowId,
                "attempt" to attemptRef.attempt,
                "notificationKeyHash" to sbn.key.hashCode(),
                "metadataAt" to assessment.newestMetadataAtMillis,
                "metadataAgeMillis" to assessment.metadataAgeMillis,
                "metadataLeadOverMeasurementMillis" to
                    assessment.metadataLeadOverMeasurementMillis,
                "contradictionCount" to evidenceCount,
                "activeScanEvidenceRequired" to true,
                "notificationContentIncluded" to false
            )
        )
    }

    private fun handleRejectedParsedGlucose(
        sbn: StatusBarNotification,
        trigger: String,
        expectedGeneration: Long,
        contentVersion: String,
        rejectionReason: ParsedGlucoseValidator.RejectionReason?,
        rawValue: Double?,
        measuredAt: Long,
        observedAt: Long,
        isForegroundService: Boolean,
        sourceId: String,
        sourceDisplayName: String,
        raw: String?,
        notificationWhen: Long
    ): RejectedValidationTerminal {
        val validationRetryAllowed = NotificationValidationRetryPolicy.shouldRetry(rejectionReason)
        val staleContentAssessment =
            NotificationContentRecoveryPolicy.assessFreshMetadataWithStaleMeasurement(
                rejectionReason = rejectionReason,
                notificationPostTimeMillis = sbn.postTime,
                notificationWhenMillis = notificationWhen,
                measuredAtMillis = measuredAt,
                observedAtMillis = observedAt,
                ongoing = sbn.isOngoing,
                foregroundService = isForegroundService
            )
        val validationRetryReason = "validation_${rejectionReason?.name ?: "rejected"}"
        val sourceAppAttemptRef = sourceAppRecoveryAttemptRef(trigger)
        val sourceAppWindowAttempt = sourceAppAttemptRef != null
        if (staleContentAssessment.eligible && sourceAppAttemptRef != null) {
            recordSourceAppStaleContentContradiction(
                attemptRef = sourceAppAttemptRef,
                sbn = sbn,
                expectedGeneration = expectedGeneration,
                assessment = staleContentAssessment
            )
        }
        val retryScheduleResult = when {
            staleContentAssessment.eligible && !sourceAppWindowAttempt ->
                scheduleTransientCardRetry(
                    sbn = sbn,
                    contentVersion = contentVersion,
                    retryKey = freshMetadataStaleContentRetryKey(sbn),
                    expectedGeneration = expectedGeneration,
                    reason = validationRetryReason,
                    raw = null,
                    kind = TransientRetryKind.FRESH_METADATA_STALE_CONTENT
                )
            staleContentAssessment.eligible -> TransientRetryScheduleResult.NOT_ELIGIBLE
            validationRetryAllowed -> scheduleTransientCardRetry(
                sbn = sbn,
                contentVersion = contentVersion,
                expectedGeneration = expectedGeneration,
                reason = validationRetryReason,
                raw = raw,
                kind = TransientRetryKind.INCOMPLETE_CARD
            )
            else -> TransientRetryScheduleResult.NOT_ELIGIBLE
        }
        if (retryScheduleResult == TransientRetryScheduleResult.SCHEDULED) {
            return RejectedValidationTerminal(
                outcome = "RETRY_SCHEDULED",
                reason = validationRetryReason,
                details = mapOf(
                    "freshMetadataStaleContent" to staleContentAssessment.eligible,
                    "metadataAgeMillis" to staleContentAssessment.metadataAgeMillis,
                    "metadataLeadMillis" to
                        staleContentAssessment.metadataLeadOverMeasurementMillis
                )
            )
        }
        if (staleContentAssessment.eligible &&
            retryScheduleResult == TransientRetryScheduleResult.EXHAUSTED
        ) {
            requestControlledListenerRecoveryAfterContentExhaustion(
                trigger = "fresh_metadata_stale_content_exhausted",
                notificationKeyHash = sbn.key.hashCode(),
                metadataAtMillis = staleContentAssessment.newestMetadataAtMillis,
                metadataAgeMillis = staleContentAssessment.metadataAgeMillis
            )
        }
        // Validation rejection must not turn a visible CGM notification into a source outage.
        // Preserve the last explicit source status and report this parser stage.
        val sourceState = SiliconConnectionStore.notificationState(this, sbn.packageName)
        sendBroadcast(Intent(ACTION_SOURCE_HEALTH_CHANGED).setPackage(packageName))
        BridgeEventStore.recordDetailed(
            this,
            category = "validation",
            stage = "validate_parsed_glucose",
            outcome = "REJECTED",
            summary = "解析结果未通过实时血糖校验，已作为无效数据忽略",
            details = mapOf(
                "trigger" to trigger,
                "notificationKey" to sbn.key,
                "sourcePackage" to sbn.packageName,
                "sourceId" to sourceId,
                "sourceDisplayName" to sourceDisplayName,
                "rejectionReason" to rejectionReason?.name,
                "rawValue" to rawValue,
                "measuredAt" to measuredAt,
                "observedAt" to observedAt,
                "ageMillis" to (observedAt - measuredAt),
                "transientRereadAllowed" to
                    (validationRetryAllowed || staleContentAssessment.eligible),
                "transientRereadResult" to retryScheduleResult.name,
                "freshMetadataStaleContent" to staleContentAssessment.eligible,
                "sourceAppRecoveryWindowAttempt" to sourceAppWindowAttempt,
                "freshMetadataAssessment" to staleContentAssessment.reason,
                "metadataAt" to staleContentAssessment.newestMetadataAtMillis,
                "metadataAgeMillis" to staleContentAssessment.metadataAgeMillis,
                "metadataLeadOverMeasurementMillis" to
                    staleContentAssessment.metadataLeadOverMeasurementMillis,
                "transientRereadSkippedReason" to if (
                    !validationRetryAllowed && !staleContentAssessment.eligible
                ) {
                    "STALE_MEASUREMENT_WITHOUT_FRESH_NOTIFICATION_METADATA"
                } else {
                    null
                },
                "sourceNotificationState" to sourceState.name,
                "raw" to summarizeDiagnosticRaw(raw)
            )
        )
        runCatching {
            AssistantPersistentStatusNotification.refresh(this, "parsed_glucose_rejected")
        }.onFailure { recordLoopFailure("refresh_rejected_glucose", it) }
        markContentProcessed(sbn.key, contentVersion)
        clearTransientCardRetriesForNotification(sbn.key, "VALIDATION_REJECTED")
        lastFailedVersion = null
        lastFailedAttemptAt = 0L
        return RejectedValidationTerminal(
            outcome = "VALIDATION_REJECTED",
            reason = rejectionReason?.name ?: "unknown_validation_rejection",
            details = mapOf("measuredAt" to measuredAt, "rawValue" to rawValue)
        )
    }

    /**
     * Re-queries the active notification rather than reusing this StatusBarNotification: the
     * source app may have replaced the RemoteViews payload after the original callback.
     */
    private fun scheduleTransientCardRetry(
        sbn: StatusBarNotification,
        contentVersion: String,
        retryKey: String = contentVersion,
        expectedGeneration: Long,
        reason: String,
        raw: String?,
        kind: TransientRetryKind
    ): TransientRetryScheduleResult {
        val isForegroundService =
            sbn.notification.flags and Notification.FLAG_FOREGROUND_SERVICE != 0
        if ((!sbn.isOngoing && !isForegroundService) || !::pollingHandler.isInitialized) {
            return TransientRetryScheduleResult.NOT_ELIGIBLE
        }
        val maxAttempts = when (kind) {
            TransientRetryKind.INCOMPLETE_CARD -> MAX_TRANSIENT_CARD_READ_ATTEMPTS
            TransientRetryKind.FRESH_METADATA_STALE_CONTENT ->
                NotificationContentRecoveryPolicy.staleContentRetryAttemptCount()
        }
        var exhaustedState: TransientRetryState? = null
        val retryState = synchronized(transientReadRetries) {
            val previous = transientReadRetries[retryKey]?.takeIf { it.kind == kind }
            val next = (previous?.attempt ?: 0) + 1
            if (next > maxAttempts) {
                exhaustedState = previous
                transientReadRetries.remove(retryKey)
                return@synchronized null
            }
            TransientRetryState(
                correlationId = previous?.correlationId ?: UUID.randomUUID().toString(),
                sourcePackage = sbn.packageName,
                notificationKey = sbn.key,
                startedAt = previous?.startedAt ?: System.currentTimeMillis(),
                attempt = next,
                kind = kind
            ).also { transientReadRetries[retryKey] = it }
        }
        if (retryState == null) {
            BridgeEventStore.recordDetailed(
                this,
                category = "parse",
                stage = "defer_incomplete_source_card",
                outcome = "RETRY_EXHAUSTED",
                summary = if (kind == TransientRetryKind.FRESH_METADATA_STALE_CONTENT) {
                    "通知元数据已更新但可读内容仍陈旧，有界重读已耗尽"
                } else {
                    "动态血糖通知卡片重读已耗尽，转入明确分类或解析失败处理"
                },
                details = mapOf(
                    "sourcePackage" to sbn.packageName,
                    "notificationKeyHash" to sbn.key.hashCode(),
                    "retryCorrelationId" to exhaustedState?.correlationId,
                    "contentVersionHash" to contentVersion.hashCode(),
                    "retryKind" to kind.name,
                    "reason" to reason,
                    "maxAttempts" to maxAttempts,
                    "retryStartedAt" to exhaustedState?.startedAt,
                    "durationMillis" to exhaustedState?.startedAt?.let {
                        (System.currentTimeMillis() - it).coerceAtLeast(0L)
                    }
                )
            )
            return TransientRetryScheduleResult.EXHAUSTED
        }
        val attempt = retryState.attempt
        val delayMillis = when (kind) {
            TransientRetryKind.INCOMPLETE_CARD -> if (attempt == 1) {
                TRANSIENT_CARD_RETRY_FIRST_DELAY_MILLIS
            } else {
                TRANSIENT_CARD_RETRY_SECOND_DELAY_MILLIS
            }
            TransientRetryKind.FRESH_METADATA_STALE_CONTENT ->
                checkNotNull(
                    NotificationContentRecoveryPolicy.staleContentRetryDelayMillis(attempt)
                )
        }
        val retryDetails = mapOf(
            "notificationKeyHash" to sbn.key.hashCode(),
            "sourcePackage" to sbn.packageName,
            "retryCorrelationId" to retryState.correlationId,
            "contentVersionHash" to contentVersion.hashCode(),
            "retryKind" to kind.name,
            "retryStartedAt" to retryState.startedAt,
            "attempt" to attempt,
            "delayMillis" to delayMillis,
            "reason" to reason,
            "contentIncluded" to false
        ) + if (kind == TransientRetryKind.INCOMPLETE_CARD) {
            mapOf("raw" to summarizeDiagnosticRaw(raw))
        } else {
            emptyMap()
        }
        val posted = pollingHandler.postDelayed({
            if (!isCurrentConnection(expectedGeneration)) {
                recordTransientRetryTerminal(retryKey, "CONNECTION_SUPERSEDED")
                return@postDelayed
            }
            val sourceGateBeforeQuery = assessOutputSourceGate(
                sbn.packageName,
                retryState.sourcePackage
            )
            if (sourceGateBeforeQuery != OutputSourceGate.CURRENT) {
                recordTransientRetryTerminal(
                    retryKey,
                    if (sourceGateBeforeQuery == OutputSourceGate.AUTHORITY_UNAVAILABLE) {
                        "SOURCE_AUTHORITY_UNAVAILABLE"
                    } else {
                        "SOURCE_SELECTION_SUPERSEDED"
                    }
                )
                return@postDelayed
            }
            val activeNotificationResult = runCatching {
                BridgeCpuWakeLock.withLock(
                    this,
                    trigger = "notification_snapshot_reread_query",
                    timeoutMillis = RECOVERY_TRANSACTION_WAKE_LOCK_MILLIS
                ) {
                    activeNotifications.orEmpty().firstOrNull { current ->
                        current.key == sbn.key && current.packageName == sbn.packageName
                    }
                }
            }.onFailure { error ->
                recordLoopFailure("transient_source_card_retry", error)
            }
            if (activeNotificationResult.isFailure) {
                recordTransientRetryTerminal(retryKey, "ACTIVE_QUERY_FAILED")
                return@postDelayed
            }
            val sourceGateAfterQuery = assessOutputSourceGate(
                sbn.packageName,
                retryState.sourcePackage
            )
            if (sourceGateAfterQuery != OutputSourceGate.CURRENT) {
                recordTransientRetryTerminal(
                    retryKey,
                    if (sourceGateAfterQuery == OutputSourceGate.AUTHORITY_UNAVAILABLE) {
                        "SOURCE_AUTHORITY_UNAVAILABLE"
                    } else {
                        "SOURCE_SELECTION_SUPERSEDED"
                    }
                )
                return@postDelayed
            }
            val refreshed = activeNotificationResult.getOrNull()
            if (refreshed == null) {
                recordTransientRetryTerminal(retryKey, "NOTIFICATION_REMOVED")
                return@postDelayed
            }
            enqueueNotificationProcessing(
                refreshed,
                "$TRANSIENT_CARD_RETRY_TRIGGER_PREFIX${kind.name.lowercase()}_$attempt",
                expectedGeneration
            )
        }, delayMillis)
        if (!posted) {
            synchronized(transientReadRetries) {
                transientReadRetries[retryKey]
                    ?.takeIf {
                        it.correlationId == retryState.correlationId &&
                            it.attempt == retryState.attempt
                    }
                    ?.let { transientReadRetries.remove(retryKey) }
            }
            BridgeEventStore.recordDetailed(
                this,
                category = "parse",
                stage = "defer_incomplete_source_card",
                outcome = "RETRY_SCHEDULE_FAILED",
                summary = "动态血糖通知重读未能进入查询队列",
                details = retryDetails + mapOf("terminalReason" to "HANDLER_REJECTED")
            )
            return TransientRetryScheduleResult.SCHEDULE_FAILED
        }
        BridgeEventStore.recordDetailedThrottled(
            context = this,
            category = "parse",
            throttleKey = "incomplete_card_retry_${sbn.packageName}_$reason",
            stage = "defer_incomplete_source_card",
            outcome = "RETRY_SCHEDULED",
            summary = if (kind == TransientRetryKind.FRESH_METADATA_STALE_CONTENT) {
                "通知元数据已更新但可读内容仍陈旧，已安排安全重读（重复事件聚合）"
            } else {
                "动态血糖通知正在刷新，已安排有界重读（重复事件聚合）"
            },
            details = retryDetails,
            minIntervalMillis = 30 * 60_000L
        )
        return TransientRetryScheduleResult.SCHEDULED
    }

    private fun freshMetadataStaleContentRetryKey(sbn: StatusBarNotification): String =
        buildString {
            append("fresh_metadata_stale|")
            append(sbn.key)
            append('|').append(sbn.postTime)
            append('|').append(sbn.notification?.`when` ?: 0L)
        }

    private fun clearTransientCardRetriesForNotification(
        notificationKey: String,
        outcome: String
    ) {
        val removed = synchronized(transientReadRetries) {
            transientReadRetries.entries
                .filter { it.value.notificationKey == notificationKey }
                .map { it.key to it.value }
                .also { entries -> entries.forEach { transientReadRetries.remove(it.first) } }
        }
        removed.forEach { (retryKey, state) ->
            recordTransientRetryTerminalState(retryKey, state, outcome)
        }
    }

    private fun recordTransientRetryTerminal(retryKey: String, outcome: String) {
        val state = synchronized(transientReadRetries) {
            transientReadRetries.remove(retryKey)
        } ?: return
        recordTransientRetryTerminalState(retryKey, state, outcome)
    }

    private fun recordTransientRetryTerminalState(
        retryKey: String,
        state: TransientRetryState,
        outcome: String
    ) {
        BridgeEventStore.recordDetailed(
            this,
            category = "parse",
            stage = "defer_incomplete_source_card",
            outcome = outcome,
            summary = when (outcome) {
                "NOTIFICATION_REMOVED" -> "动态血糖通知在重读前已移除"
                "ACTIVE_QUERY_FAILED" -> "系统活动通知查询失败，无法确认动态血糖通知是否仍存在"
                "CONNECTION_SUPERSEDED" -> "通知监听会话已变化，旧卡片重读已取消"
                "SOURCE_SELECTION_SUPERSEDED" -> "用户已切换动态血糖来源，旧来源卡片重读已取消"
                "SOURCE_AUTHORITY_UNAVAILABLE" ->
                    "血糖来源权威状态暂不可读，通知卡片重读已安全取消"
                "VALIDATION_REJECTED" -> "动态血糖通知卡片重读完成，但结果未通过实时血糖校验"
                "RECOVERED" -> "动态血糖通知重读已获得有效实时数据"
                else -> "动态血糖通知卡片重读后已恢复完整处理"
            },
            details = mapOf(
                "sourcePackage" to state.sourcePackage,
                "notificationKeyHash" to state.notificationKey.hashCode(),
                "retryCorrelationId" to state.correlationId,
                "retryKeyHash" to retryKey.hashCode(),
                "retryKind" to state.kind.name,
                "attempts" to state.attempt,
                "retryStartedAt" to state.startedAt,
                "durationMillis" to
                    (System.currentTimeMillis() - state.startedAt).coerceAtLeast(0L)
            )
        )
    }

    private fun persistSourceFailure(startedAt: Long, signature: String) {
        sourceFailureStartedAt = startedAt
        lastReportedSourceFailureSignature = signature
        getSharedPreferences(SOURCE_FAILURE_PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_SOURCE_FAILURE_STARTED_AT, startedAt)
            .putString(KEY_SOURCE_FAILURE_SIGNATURE, signature)
            .commit()
    }

    private fun clearPersistedSourceFailure() {
        sourceFailureStartedAt = 0L
        lastReportedSourceFailureSignature = null
        getSharedPreferences(SOURCE_FAILURE_PREFS, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun summarizeRaw(raw: String?): String {
        val summary = raw?.replace("\n", " ")?.trim().orEmpty().ifBlank { "无文本内容" }
        return if (summary.length <= RAW_SUMMARY_MAX_LENGTH) summary else summary.take(RAW_SUMMARY_MAX_LENGTH) + "…"
    }

    private fun summarizeDiagnosticRaw(raw: String?): String {
        val summary = raw?.replace("\n", " ")?.trim().orEmpty().ifBlank { "无文本内容" }
        return if (summary.length <= DIAGNOSTIC_RAW_MAX_LENGTH) summary else summary.take(DIAGNOSTIC_RAW_MAX_LENGTH) + "…"
    }

    private data class RemoteViewSlotExtraction(
        val present: Boolean,
        val applySucceeded: Boolean,
        val textCount: Int,
        val text: String?,
        val trend: String?,
        val profileTrend: String?,
        val outcome: String,
        val failureStage: String? = null,
        val errorClass: String? = null,
        val errorMessage: String? = null,
        val durationMillis: Long = 0L,
        val sisensingSlot: SiliconNotificationCardContract.Slot? = null,
        val cpuDurationMillis: Long? = null,
        val readerStrategy: String = "GENERIC"
    )

    private data class CustomViewsExtraction(
        val packageContextCreated: Boolean,
        val packageContextErrorClass: String? = null,
        val packageContextErrorMessage: String? = null,
        val packageContextDurationMillis: Long = 0L,
        val content: RemoteViewSlotExtraction,
        val bigContent: RemoteViewSlotExtraction,
        val siliconCardProfile: SiliconNotificationCardContract.Profile? = null
    ) {
        fun diagnosticDetails(): Map<String, Any?> = linkedMapOf(
            "packageContextCreated" to packageContextCreated,
            "siliconCardProfile" to siliconCardProfile?.name,
            "packageContextOutcome" to when {
                packageContextCreated -> "SUCCESS"
                packageContextErrorClass != null -> "FAILED"
                else -> "NOT_REQUIRED"
            },
            "packageContextErrorClass" to packageContextErrorClass,
            "packageContextErrorMessage" to packageContextErrorMessage,
            "packageContextDurationMillis" to packageContextDurationMillis,
            "contentViewPresent" to content.present,
            "contentViewApplySucceeded" to content.applySucceeded,
            "contentViewTextCount" to content.textCount,
            "contentViewOutcome" to content.outcome,
            "contentViewValueVisible" to content.sisensingSlot?.valueVisible,
            "contentViewTimeVisible" to content.sisensingSlot?.timeVisible,
            "contentViewTrendVisible" to content.sisensingSlot?.trendVisible,
            "contentViewFailureStage" to content.failureStage,
            "contentViewErrorClass" to content.errorClass,
            "contentViewErrorMessage" to content.errorMessage,
            "contentViewExtractionMillis" to content.durationMillis,
            "contentViewExtractionCpuMillis" to content.cpuDurationMillis,
            "contentViewReaderStrategy" to content.readerStrategy,
            "bigContentViewPresent" to bigContent.present,
            "bigContentViewApplySucceeded" to bigContent.applySucceeded,
            "bigContentViewTextCount" to bigContent.textCount,
            "bigContentViewOutcome" to bigContent.outcome,
            "bigContentViewValueVisible" to bigContent.sisensingSlot?.valueVisible,
            "bigContentViewTimeVisible" to bigContent.sisensingSlot?.timeVisible,
            "bigContentViewTrendVisible" to bigContent.sisensingSlot?.trendVisible,
            "bigContentViewFailureStage" to bigContent.failureStage,
            "bigContentViewErrorClass" to bigContent.errorClass,
            "bigContentViewErrorMessage" to bigContent.errorMessage,
            "bigContentViewExtractionMillis" to bigContent.durationMillis,
            "bigContentViewExtractionCpuMillis" to bigContent.cpuDurationMillis,
            "bigContentViewReaderStrategy" to bigContent.readerStrategy
        )

        fun observationOutcome(): String = buildString {
            append("packageContext=")
            append(
                when {
                    packageContextCreated -> "SUCCESS"
                    packageContextErrorClass != null -> "FAILED"
                    else -> "NOT_REQUIRED"
                }
            )
            append(";content=").append(content.outcome)
            append(";bigContent=").append(bigContent.outcome)
        }

        fun diagnosticIssue(hasStandardExtrasText: Boolean): String? {
            if (packageContextErrorClass != null) return "PACKAGE_CONTEXT_FAILED"
            val slots = listOf(content, bigContent)
            val failedStage = slots.firstNotNullOfOrNull { it.failureStage }
            if (failedStage != null) {
                val hasReadableFallback = hasStandardExtrasText ||
                    slots.any { !it.text.isNullOrBlank() }
                return if (hasReadableFallback) {
                    "REMOTE_VIEWS_PARTIAL_FAILURE"
                } else {
                    when (failedStage) {
                        "APPLY" -> "REMOTE_VIEWS_APPLY_FAILED"
                        "TEXT_COLLECTION" -> "REMOTE_VIEWS_TEXT_FAILED"
                        "TREND" -> "REMOTE_VIEWS_TREND_FAILED"
                        else -> "REMOTE_VIEWS_FAILED"
                    }
                }
            }
            if (!hasStandardExtrasText && slots.none { !it.text.isNullOrBlank() }) {
                return if (slots.none { it.present }) {
                    "REMOTE_VIEWS_MISSING"
                } else {
                    "REMOTE_VIEWS_NO_TEXT"
                }
            }
            return null
        }
    }

    // Only immutable resources are retained. A notification's mutable View tree is always new.
    // All accesses are on the serial bridge handler. Recheck installed identity/configuration
    // before reuse so an app update, locale or night-mode change cannot retain old resources.
    private var healthResourceIdentity: String? = null
    private var healthPackageContext: Context? = null
    private var healthTrendViewId = 0
    private val healthTrendTemplates = linkedMapOf<String, IntArray>()

    private fun healthContext(info: android.content.pm.PackageInfo): Context {
        val app = info.applicationInfo
        val identity = "${info.lastUpdateTime}|${app?.sourceDir}|" +
            "${app?.splitSourceDirs?.joinToString()}|${resources.configuration}"
        healthPackageContext?.takeIf { identity == healthResourceIdentity }?.let { return it }
        val context = createPackageContext(GlucoseSourceStore.SILICON_HEALTH_PACKAGE,
            Context.CONTEXT_IGNORE_SECURITY)
        healthResourceIdentity = identity
        healthPackageContext = context
        healthTrendViewId = context.resources.getIdentifier("iv_trend", "id", context.packageName)
        healthTrendTemplates.clear()
        return context
    }

    private fun extractCustomViews(
        packageName: String,
        contentView: RemoteViews?,
        bigContentView: RemoteViews?,
        resourceProfile: DeclarativeGlucoseProfile?
    ): CustomViewsExtraction {
        val installedInfo = if (SiliconNotificationCardContract.isSupportedPackage(packageName)) {
            runCatching { packageManager.getPackageInfo(packageName, 0) }.getOrNull()
        } else null
        val siliconCardProfile = installedInfo?.let { info ->
                val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    info.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    info.versionCode.toLong()
                }
                SiliconNotificationCardContract.forVersion(packageName, code, info.versionName)
        }
        if (contentView == null && bigContentView == null) {
            return CustomViewsExtraction(
                packageContextCreated = false,
                content = missingRemoteViewSlot(),
                bigContent = missingRemoteViewSlot(),
                siliconCardProfile = siliconCardProfile
            )
        }

        val contextStartedAt = SystemClock.elapsedRealtime()
        val packageContext = try {
            if (siliconCardProfile == SiliconNotificationCardContract.Profile.HEALTH && installedInfo != null) {
                healthContext(installedInfo)
            } else {
                createPackageContext(packageName, Context.CONTEXT_IGNORE_SECURITY)
            }
        } catch (error: Throwable) {
            val durationMillis = SystemClock.elapsedRealtime() - contextStartedAt
            return CustomViewsExtraction(
                packageContextCreated = false,
                packageContextErrorClass = error.javaClass.name,
                packageContextErrorMessage = diagnosticErrorMessage(error),
                packageContextDurationMillis = durationMillis,
                content = packageContextUnavailableSlot(contentView, durationMillis, error),
                bigContent = packageContextUnavailableSlot(bigContentView, durationMillis, error),
                siliconCardProfile = siliconCardProfile
            )
        }
        val contextDurationMillis = SystemClock.elapsedRealtime() - contextStartedAt
        return CustomViewsExtraction(
            packageContextCreated = true,
            packageContextDurationMillis = contextDurationMillis,
            content = extractRemoteViewSlot(packageName, packageContext, contentView, siliconCardProfile, resourceProfile),
            bigContent = extractRemoteViewSlot(packageName, packageContext, bigContentView, siliconCardProfile, resourceProfile),
            siliconCardProfile = siliconCardProfile
        )
    }

    private fun extractRemoteViewSlot(
        packageName: String,
        packageContext: Context,
        remoteViews: RemoteViews?,
        profile: SiliconNotificationCardContract.Profile? = null,
        resourceProfile: DeclarativeGlucoseProfile? = null
    ): RemoteViewSlotExtraction {
        remoteViews ?: return missingRemoteViewSlot()
        val startedAt = SystemClock.elapsedRealtime()
        val cpuStartedAt = android.os.Debug.threadCpuTimeNanos()
        val root = try {
            remoteViews.apply(packageContext, FrameLayout(this))
        } catch (error: Throwable) {
            return RemoteViewSlotExtraction(
                present = true,
                applySucceeded = false,
                textCount = 0,
                text = null,
                trend = null,
                profileTrend = null,
                outcome = "APPLY_FAILED",
                failureStage = "APPLY",
                errorClass = error.javaClass.name,
                errorMessage = diagnosticErrorMessage(error),
                durationMillis = SystemClock.elapsedRealtime() - startedAt
            )
        }
        if (profile == SiliconNotificationCardContract.Profile.HEALTH) {
            return extractHealthRemoteViewSlot(packageContext, remoteViews, root, startedAt, cpuStartedAt, resourceProfile)
        }
        val values = mutableListOf<String>()
        try {
            val layout = knownNotificationTextLayout(packageContext, remoteViews)
            if (!collectKnownReadingFields(packageContext, root, layout, values)) {
                collectText(
                    root,
                    values,
                    visibleOnly = layout != null ||
                        SiliconNotificationCardContract.isSupportedPackage(packageName)
                )
            }
        } catch (error: Throwable) {
            return RemoteViewSlotExtraction(
                present = true,
                applySucceeded = true,
                textCount = values.size,
                text = values.joinToString(" | ").ifBlank { null },
                trend = null,
                profileTrend = null,
                outcome = "TEXT_COLLECTION_FAILED",
                failureStage = "TEXT_COLLECTION",
                errorClass = error.javaClass.name,
                errorMessage = diagnosticErrorMessage(error),
                durationMillis = SystemClock.elapsedRealtime() - startedAt
            )
        }
        val text = values.joinToString(" | ").ifBlank { null }
        val trendResult = runCatching { extractTrendArrow(packageName, packageContext, root) }
        val profileTrendResult = runCatching {
            extractProfileTrendArrow(packageName, packageContext, root)
        }
        val siliconSnapshotResult = runCatching {
            if (SiliconNotificationCardContract.isSupportedPackage(packageName)) {
                SiliconNotificationRemoteViewsReader.snapshot(
                    packageContext, remoteViews, root,
                    trendResult.getOrNull()
                )
            } else {
                null
            }
        }
        val trendError = trendResult.exceptionOrNull() ?: profileTrendResult.exceptionOrNull()
        val snapshotError = siliconSnapshotResult.exceptionOrNull()
        val extractionError = snapshotError ?: trendError
        return RemoteViewSlotExtraction(
            present = true,
            applySucceeded = true,
            textCount = values.size,
            text = text,
            trend = trendResult.getOrNull(),
            profileTrend = profileTrendResult.getOrNull(),
            outcome = when {
                snapshotError != null -> "SNAPSHOT_FAILED"
                trendError != null -> "TREND_FAILED"
                text == null -> "NO_TEXT"
                else -> "SUCCESS"
            },
            failureStage = if (snapshotError != null) "SNAPSHOT" else trendError?.let { "TREND" },
            errorClass = extractionError?.javaClass?.name,
            errorMessage = extractionError?.let(::diagnosticErrorMessage),
            durationMillis = SystemClock.elapsedRealtime() - startedAt,
            sisensingSlot = siliconSnapshotResult.getOrNull()
        )
    }

    private fun extractHealthRemoteViewSlot(
        packageContext: Context,
        remoteViews: RemoteViews,
        root: View,
        startedAt: Long,
        cpuStartedAt: Long,
        resourceProfile: DeclarativeGlucoseProfile?
    ): RemoteViewSlotExtraction {
        // Exact fields from this verified APK replace generic whole-tree collection and two
        // separate trend scans. Each notification still gets its own applied RemoteViews.
        val result = runCatching {
            val trend = extractCachedHealthTrend(packageContext, root, resourceProfile)
            SiliconNotificationRemoteViewsReader.snapshot(packageContext, remoteViews, root, trend)
        }
        val slot = result.getOrNull()
        val values = listOfNotNull(slot?.valueText, slot?.timeText).filter { it.isNotBlank() }
        val error = result.exceptionOrNull()
        return RemoteViewSlotExtraction(
            present = true,
            applySucceeded = true,
            textCount = values.size,
            text = values.joinToString(" | ").ifBlank { null },
            trend = slot?.trend,
            profileTrend = slot?.trend,
            outcome = if (error != null) "SNAPSHOT_FAILED" else if (values.isEmpty()) "NO_TEXT" else "SUCCESS",
            failureStage = error?.let { "SNAPSHOT" },
            errorClass = error?.javaClass?.name,
            errorMessage = error?.let(::diagnosticErrorMessage),
            durationMillis = SystemClock.elapsedRealtime() - startedAt,
            sisensingSlot = slot,
            cpuDurationMillis = ((android.os.Debug.threadCpuTimeNanos() - cpuStartedAt) / 1_000_000L).coerceAtLeast(0L),
            readerStrategy = "SILICON_HEALTH_FIXED_FIELDS"
        )
    }

    private fun extractCachedHealthTrend(context: Context, root: View,
        resourceProfile: DeclarativeGlucoseProfile?): String? {
        if (healthTrendViewId == 0) return null
        val image = root.findViewById<ImageView>(healthTrendViewId) ?: return null
        if (!SiliconNotificationRemoteViewsReader.isEffectivelyVisible(image)) return null
        val actual = image.drawable ?: return null
        val pixels = drawablePixels(actual)
        // Formal mode uses only the currently authenticated rule's mappings. A later rule
        // change can remap/remove directions without retaining an old cached interpretation.
        val candidates = resourceProfile?.trendResourceMap?.mapNotNull { (name, trend) ->
            trend.toArrow()?.let { name to it }
        } ?: TREND_ICONS
        return candidates.firstNotNullOfOrNull { (name, arrow) ->
            val candidate = healthTrendTemplates[name] ?: run {
                val id = context.resources.getIdentifier(name, "mipmap", context.packageName)
                if (id == 0) return@firstNotNullOfOrNull null
                val drawable = context.getDrawable(id) ?: return@firstNotNullOfOrNull null
                drawablePixels(drawable).also { healthTrendTemplates[name] = it }
            }
            arrow.takeIf { pixels.contentEquals(candidate) || TrendIconSilhouetteMatcher.matches(pixels, candidate) }
        }
    }

    private fun drawablePixels(drawable: Drawable): IntArray {
        val bounds = android.graphics.Rect(drawable.bounds)
        val bitmap = try { renderDrawable(drawable, 48) } finally { drawable.bounds = bounds }
        return try { bitmap.argbPixels() } finally { bitmap.recycle() }
    }

    private fun missingRemoteViewSlot(): RemoteViewSlotExtraction = RemoteViewSlotExtraction(
        present = false,
        applySucceeded = false,
        textCount = 0,
        text = null,
        trend = null,
        profileTrend = null,
        outcome = "MISSING"
    )

    private fun packageContextUnavailableSlot(
        remoteViews: RemoteViews?,
        durationMillis: Long,
        error: Throwable
    ): RemoteViewSlotExtraction = if (remoteViews == null) {
        missingRemoteViewSlot()
    } else {
        RemoteViewSlotExtraction(
            present = true,
            applySucceeded = false,
            textCount = 0,
            text = null,
            trend = null,
            profileTrend = null,
            outcome = "PACKAGE_CONTEXT_FAILED",
            failureStage = "PACKAGE_CONTEXT",
            errorClass = error.javaClass.name,
            errorMessage = diagnosticErrorMessage(error),
            durationMillis = durationMillis
        )
    }

    private fun recordCustomViewExtractionIssue(
        sbn: StatusBarNotification,
        trigger: String,
        hasStandardExtrasText: Boolean,
        extraction: CustomViewsExtraction
    ) {
        val issue = extraction.diagnosticIssue(hasStandardExtrasText) ?: return
        BridgeEventStore.recordDetailedThrottled(
            context = this,
            category = "notification",
            throttleKey = "remote_views_${sbn.packageName}_${issue}",
            stage = "extract_remote_views",
            outcome = issue,
            summary = "血糖通知卡片内容提取异常，已记录具体失败阶段",
            details = mapOf(
                "trigger" to trigger,
                "notificationKey" to sbn.key,
                "notificationId" to sbn.id,
                "notificationPostTime" to sbn.postTime,
                "notificationWhen" to sbn.notification?.`when`,
                "notificationChannelId" to if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    sbn.notification?.channelId
                } else {
                    null
                },
                "isOngoing" to sbn.isOngoing,
                "notificationFlags" to sbn.notification?.flags,
                "sourceId" to GlucoseSourceStore.idForPackage(sbn.packageName),
                "sourcePackage" to sbn.packageName,
                "hasStandardExtrasText" to hasStandardExtrasText
            ) + extraction.diagnosticDetails(),
            minIntervalMillis = REMOTE_VIEWS_FAILURE_LOG_INTERVAL_MILLIS
        )
    }

    private fun diagnosticErrorMessage(error: Throwable): String? = error.message
        ?.replace('\n', ' ')
        ?.replace('\r', ' ')
        ?.take(DIAGNOSTIC_ERROR_MESSAGE_MAX_LENGTH)

    private fun extractTrendArrow(packageName: String, packageContext: Context, root: View): String? {
        if (packageName == GlucoseSourceStore.OUTAI_PACKAGE ||
            packageName == GlucoseSourceStore.COFOE_OUTAI_PACKAGE
        ) {
            return OUTAI_TREND_VIEWS.firstNotNullOfOrNull { (viewName, arrow) ->
                val viewId = packageContext.resources.getIdentifier(viewName, "id", packageName)
                if (viewId == 0) return@firstNotNullOfOrNull null
                arrow.takeIf { root.findViewById<View>(viewId)?.visibility == View.VISIBLE }
            }
        }
        if (packageName == GlucoseSourceStore.SANNUO_PACKAGE) {
            val trendImage = SANNUO_TREND_VIEW_NAMES.firstNotNullOfOrNull { viewName ->
                val viewId = packageContext.resources.getIdentifier(viewName, "id", packageName)
                if (viewId == 0) return@firstNotNullOfOrNull null
                root.findViewById<ImageView>(viewId)
            } ?: return null
            val actual = trendImage.drawable ?: return null
            return SANNUO_TREND_ICONS.firstNotNullOfOrNull { (resourceName, arrow) ->
                val resourceId = packageContext.resources.getIdentifier(resourceName, "mipmap", packageName)
                if (resourceId == 0) return@firstNotNullOfOrNull null
                val candidate = packageContext.getDrawable(resourceId) ?: return@firstNotNullOfOrNull null
                arrow.takeIf { drawablesMatch(actual, candidate) }
            }
        }
        val trendViewId = packageContext.resources.getIdentifier("iv_trend", "id", packageName)
        if (trendViewId == 0) return null
        val trendImage = root.findViewById<ImageView>(trendViewId) ?: return null
        if (SiliconNotificationCardContract.isSupportedPackage(packageName) &&
            !SiliconNotificationRemoteViewsReader.isEffectivelyVisible(trendImage)
        ) return null
        val actual = trendImage.drawable ?: return null
        return TREND_ICONS.firstNotNullOfOrNull { (resourceName, arrow) ->
            arrow.takeIf {
                matchesTrendResource(packageContext, packageName, "mipmap", resourceName, actual)
            }
        }
    }

    private fun extractProfileTrendArrow(
        packageName: String,
        packageContext: Context,
        root: View
    ): String? {
        val profile = BuiltInGlucoseProfiles.forPackage(packageName) ?: return null
        profile.trendViewMap.entries.firstNotNullOfOrNull { (viewName, trend) ->
            val viewId = packageContext.resources.getIdentifier(viewName, "id", packageName)
            if (viewId == 0) return@firstNotNullOfOrNull null
            trend.toArrow().takeIf { root.findViewById<View>(viewId)?.visibility == View.VISIBLE }
        }?.let { return it }
        if (profile.trendResourceViewNames.isEmpty() || profile.trendResourceMap.isEmpty()) {
            return null
        }
        val trendImage = profile.trendResourceViewNames.firstNotNullOfOrNull { viewName ->
            val viewId = packageContext.resources.getIdentifier(viewName, "id", packageName)
            if (viewId == 0) return@firstNotNullOfOrNull null
            root.findViewById<ImageView>(viewId)
        } ?: return null
        if (SiliconNotificationCardContract.isSupportedPackage(packageName) &&
            !SiliconNotificationRemoteViewsReader.isEffectivelyVisible(trendImage)
        ) return null
        val actual = trendImage.drawable ?: return null
        val resourceType = profile.trendResourceType ?: return null
        return profile.trendResourceMap.entries.firstNotNullOfOrNull { (resourceName, trend) ->
            trend.toArrow().takeIf {
                matchesTrendResource(packageContext, packageName, resourceType, resourceName, actual)
            }
        }
    }

    private fun matchesTrendResource(
        packageContext: Context,
        packageName: String,
        resourceType: String,
        resourceName: String,
        actual: Drawable
    ): Boolean = SiliconNotificationCardContract.trendResourceNames(packageName, resourceName)
        .any { name ->
            val id = packageContext.resources.getIdentifier(name, resourceType, packageName)
            if (id == 0) return@any false
            val candidate = packageContext.getDrawable(id) ?: return@any false
            drawablesMatch(actual, candidate)
        }

    private fun StandardTrend.toArrow(): String? = when (this) {
        StandardTrend.RISING_FAST -> "↑"
        StandardTrend.RISING -> "↗"
        StandardTrend.FLAT -> "→"
        StandardTrend.FALLING -> "↘"
        StandardTrend.FALLING_FAST -> "↓"
        StandardTrend.UNKNOWN -> null
    }

    private fun drawablesMatch(first: Drawable, second: Drawable): Boolean {
        val size = 48
        val firstBitmap = renderDrawable(first, size)
        val secondBitmap = renderDrawable(second, size)
        if (firstBitmap.sameAs(secondBitmap)) return true
        return TrendIconSilhouetteMatcher.matches(
            firstBitmap.argbPixels(),
            secondBitmap.argbPixels()
        )
    }

    private fun Bitmap.argbPixels(): IntArray = IntArray(width * height).also { pixels ->
        getPixels(pixels, 0, width, 0, 0, width, height)
    }

    private fun renderDrawable(drawable: Drawable, size: Int): Bitmap {
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, size, size)
            drawable.draw(canvas)
        }
    }

    private fun knownNotificationTextLayout(context: Context, remoteViews: RemoteViews): String? {
        val packageName = context.packageName
        val layouts = VISIBLE_TEXT_NOTIFICATION_LAYOUTS[packageName] ?: return null
        if (remoteViews.`package` != packageName) return null
        return runCatching { context.resources.getResourceEntryName(remoteViews.layoutId) }
            .getOrNull()?.takeIf { it in layouts }
    }

    private fun collectKnownReadingFields(
        context: Context,
        root: View,
        layout: String?,
        values: MutableList<String>
    ): Boolean {
        val fieldNames = NOTIFICATION_READING_FIELDS[layout] ?: return false
        val fields = fieldNames.map { name ->
            val id = context.resources.getIdentifier(name, "id", context.packageName)
            (if (id == 0) null else root.findViewById<View>(id)) as? TextView ?: return false
        }
        fields.forEach { field ->
            if (SiliconNotificationRemoteViewsReader.isEffectivelyVisible(field)) {
                collectText(field, values)
            }
        }
        return true
    }

    private fun collectText(view: View, values: MutableList<String>, visibleOnly: Boolean = false) {
        if (visibleOnly && view.visibility != View.VISIBLE) return
        if (view is TextView) {
            view.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let(values::add)
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                collectText(view.getChildAt(index), values, visibleOnly)
            }
        }
    }

    private fun remainingStartupGraceMillis(): Long =
        (STARTUP_GRACE_MILLIS -
            (SystemClock.elapsedRealtime() - serviceStartedElapsed)).coerceAtLeast(0L)

    companion object {
        private const val TAG = "ClosedLoop"
        // These cards can retain hidden labels or previous readings in their view hierarchy.
        private val VISIBLE_TEXT_NOTIFICATION_LAYOUTS = mapOf(
            GlucoseSourceStore.MICROTECH_PACKAGE to setOf("remoteviews_notification"),
            GlucoseSourceStore.MICROTECH_DONGTAI_PACKAGE to setOf("remoteviews_notification"),
            GlucoseSourceStore.BEIWEN_PACKAGE to setOf("remoteviews_notification"),
            GlucoseSourceStore.SANNUO_PACKAGE to
                setOf("cgm_notify_layout", "cgm_notify_layout_small", "sdk_cgm_notify_layout_new")
        )
        private val NOTIFICATION_READING_FIELDS = mapOf(
            "remoteviews_notification" to listOf("tv_glucose", "tv_unit", "tv_time"),
            "sdk_cgm_notify_layout_new" to listOf("tv_cgm_value", "tv_cgm_unit", "tv_cgm_time")
        )
        private const val POLL_INTERVAL_MILLIS = 30_000L
        private const val SOURCE_CALLBACK_ACTIVE_SCAN_DELAY_MILLIS = 250L
        private const val FAILED_PARSE_RETRY_MILLIS = 60_000L
        private const val TRANSIENT_CARD_RETRY_TRIGGER_PREFIX = "transient_card_retry_"
        private const val SOURCE_APP_RECOVERY_ATTEMPT_TRIGGER_PREFIX =
            "source_app_recovery_attempt_"
        private const val ONE_SHOT_SOURCE_REFRESH_TRIGGER_PREFIX =
            "one_shot_source_refresh_"
        private const val SOURCE_APP_RECOVERY_REQUEST_REASON_PREFIX =
            "source_app_recovery_window:"
        private const val RECOVERY_TRANSACTION_WAKE_LOCK_MILLIS = 20_000L


        private val AUTHORIZED_SESSION_RETRY_DELAYS_MILLIS =
            longArrayOf(250L, 1_000L, 3_000L, 8_000L)
        private const val TRANSIENT_CARD_RETRY_FIRST_DELAY_MILLIS = 1_500L
        private const val TRANSIENT_CARD_RETRY_SECOND_DELAY_MILLIS = 3_500L
        private const val MAX_TRANSIENT_CARD_READ_ATTEMPTS = 2
        private const val MAX_TRANSIENT_READ_RETRIES = 32
        private const val SOURCE_FAILURE_LOG_INTERVAL_MILLIS = 5 * 60_000L
        private const val REMOTE_VIEWS_FAILURE_LOG_INTERVAL_MILLIS = 5 * 60_000L
        private const val POLL_DIAGNOSTIC_LOG_INTERVAL_MILLIS = 2 * 60 * 60_000L
        private const val PIPELINE_HEALTHY_LOG_INTERVAL_MILLIS = 6 * 60 * 60_000L
        private const val PIPELINE_UNHEALTHY_LOG_INTERVAL_MILLIS = 15 * 60_000L
        private const val HEALTHY_PIPELINE_SAMPLE_INTERVAL_MILLIS = 6 * 60 * 60_000L
        private const val STATUS_CHECK_INTERVAL_MILLIS = 30_000L
        private const val STARTUP_GRACE_MILLIS = 15_000L
        private const val REBIND_AFTER_POLL_FAILURES = 3
        private const val RAW_SUMMARY_MAX_LENGTH = 80
        private const val DIAGNOSTIC_RAW_MAX_LENGTH = 1_200
        private const val DIAGNOSTIC_ERROR_MESSAGE_MAX_LENGTH = 300
        private const val SOURCE_FAILURE_PREFS = "source_failure_diagnostics"
        private const val KEY_SOURCE_FAILURE_STARTED_AT = "failure_started_at"
        private const val KEY_SOURCE_FAILURE_SIGNATURE = "failure_signature"
        private const val STATE_LAST_CONTENT_RECOVERY_REQUEST_AT =
            "notification.stale_content_recovery.last_requested_at"
        private const val STATE_LAST_CONTENT_RECOVERY_REQUEST_ELAPSED =
            "notification.stale_content_recovery.last_requested_elapsed"
        private const val MAX_TRACKED_NOTIFICATION_KEYS = 64
        private const val MAX_SCANNED_SOURCE_NOTIFICATIONS = 16
        private val HEALTHY_CONTENT_DETAIL_KEYS = setOf(
            "title",
            "text",
            "subText",
            "bigText",
            "customContentText",
            "customBigContentText",
            "raw"
        )
        private val NOTIFICATION_TIME_PATTERN =
            Regex("(?<!\\d)(?:[01]?\\d|2[0-3]):[0-5]\\d(?!\\d)")
        const val ACTION_GLUCOSE_UPDATED = "com.sam.closedloop.GLUCOSE_UPDATED"
        const val ACTION_SOURCE_HEALTH_CHANGED = "com.sam.closedloop.SOURCE_HEALTH_CHANGED"
        @Volatile
        private var currentInstance: NotificationPipelineService? = null

        /** Called only on the auto-recovery executor, never on a listener/parse thread.
         * Main-process callers defer to the bridge process. Failure or timeout never launches.
         */
        fun preflightSiliconHealthAutoRecovery(): Boolean {
            val service = currentInstance ?: return false
            val generation = service.connectionGeneration
            fun eligible(): Boolean {
                val source = GlucoseSourceStore.selected(service)
                return source.id == GlucoseSourceStore.SILICON_HEALTH_ID &&
                    source.packageName == GlucoseSourceStore.SILICON_HEALTH_PACKAGE &&
                    service.isCurrentConnection(generation) && localCoreBootstrapAllowed(service)
            }
            if (!eligible() || !service::pollingHandler.isInitialized ||
                !service::bridgeHandler.isInitialized
            ) return false
            val done = java.util.concurrent.CountDownLatch(1)
            val completed = java.util.concurrent.atomic.AtomicBoolean(false)
            val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
            val lease = BridgeCpuWakeLock.acquireLease(service, "guiji_health_launch_preflight",
                UUID.randomUUID().toString(), 6_000L)
            try {
                val posted = service.pollingHandler.post {
                    try {
                        if (cancelled.get() || !eligible()) return@post
                        val notifications = service.activeNotifications.orEmpty().filter {
                            it.packageName == GlucoseSourceStore.SILICON_HEALTH_PACKAGE
                        }
                        if (cancelled.get() || !eligible()) return@post
                        notifications.forEach {
                            service.enqueueNotificationProcessing(it, "poll_30s", generation)
                        }
                        // Ordered after both pending callbacks and the newly queried cards.
                        if (!service.bridgeHandler.post {
                            completed.set(!cancelled.get() && eligible())
                            done.countDown()
                        }) done.countDown()
                    } catch (_: Exception) {
                        done.countDown()
                    }
                }
                return posted && done.await(5, java.util.concurrent.TimeUnit.SECONDS) &&
                    completed.get() && eligible()
            } finally {
                cancelled.set(true)
                lease?.release("PREFLIGHT_FINISHED")
            }
        }

        fun prepareForControlledSystemRestart(): Boolean {
            val service = currentInstance ?: return false
            service.controlledRestartRequested = true
            return service.listenerConnected
        }

        fun cancelControlledSystemRestart() {
            currentInstance?.controlledRestartRequested = false
        }

        fun requestSelectedSourceRefresh(trigger: String): Boolean {
            val service = currentInstance ?: return false
            if (trigger.startsWith(SOURCE_APP_RECOVERY_REQUEST_REASON_PREFIX)) {
                val requestId = trigger.removePrefix(SOURCE_APP_RECOVERY_REQUEST_REASON_PREFIX)
                val request = SourceAppRecoveryRequestStore.read(
                    service,
                    expectedId = requestId
                ) ?: run {
                    BridgeEventStore.recordDetailed(
                        service,
                        category = "notification",
                        stage = "source_app_recovery_window",
                        outcome = "START_FAILED_STATE_READ",
                        summary = "通知进程未读取到完整的动态血糖仪恢复窗口状态",
                        details = mapOf(
                            "requestedWindowId" to requestId.take(80),
                            "notificationContentIncluded" to false
                        )
                    )
                    return false
                }
                return service.startSourceAppRecoveryWindow(request)
            }
            service.clearProcessedContentVersions()
            service.lastFailedVersion = null
            service.lastFailedAttemptAt = 0L
            return service.scheduleOneShotSelectedSourceScan(trigger)
        }

        /**
         * Opens a bounded recovery window around a user action that launches the selected CGM app.
         *
         * The UI runs in the default process while the listener lives in :bridge, so this method
         * persists a short-lived request and sends it to the existing explicit bridge receiver.
         * It never reuses or forwards a stale glucose value.
         */
        fun beginSourceAppRecoveryWindow(context: Context, trigger: String): Boolean {
            val appContext = context.applicationContext
            if (!localCoreBootstrapAllowed(appContext)) return false
            val request = SourceAppRecoveryRequestStore.create(appContext, trigger) ?: run {
                BridgeEventStore.recordDetailed(
                    appContext,
                    category = "notification",
                    stage = "source_app_recovery_window",
                    outcome = "START_FAILED_STATE_COMMIT",
                    summary = "无法可靠保存动态血糖仪恢复窗口，已停止本次启动",
                    details = mapOf(
                        "trigger" to trigger.take(80),
                        "notificationContentIncluded" to false
                    )
                )
                return false
            }
            return runCatching {
                appContext.sendBroadcast(
                    Intent(appContext, GlucoseSourceChangedReceiver::class.java)
                        .putExtra(
                            SourceEventCore.EXTRA_REASON,
                            SOURCE_APP_RECOVERY_REQUEST_REASON_PREFIX + request.id
                        )
                )
                true
            }.getOrElse { error ->
                SourceAppRecoveryRequestStore.clear(appContext, request.id)
                BridgeEventStore.recordDetailed(
                    appContext,
                    category = "notification",
                    stage = "source_app_recovery_window",
                    outcome = "REQUEST_FAILED",
                    summary = "无法把动态血糖仪恢复请求交给通知进程",
                    details = mapOf(
                        "recoveryWindowId" to request.id,
                        "trigger" to request.trigger,
                        "errorClass" to error.javaClass.name,
                        "notificationContentIncluded" to false
                    )
                )
                false
            }
        }

        /**
         * Starts Android's documented listener restart sequence from the live service instance.
         * requestRebind(ComponentName) is documented for use after requestUnbind(), so runtime
         * recovery first asks the currently connected listener to unbind cleanly.
         */
        fun requestControlledUnbind(trigger: String): Boolean {
            val service = currentInstance ?: return false
            if (!service.listenerConnected || service.controlledRestartRequested) return false
            service.controlledRestartRequested = true
            val request = Runnable {
                runCatching {
                    BridgeEventStore.recordDetailed(
                        service,
                        category = "listener",
                        stage = "listener_controlled_unbind",
                        outcome = "REQUESTED",
                        summary = "已请求系统主动解绑通知监听",
                        details = mapOf("trigger" to trigger)
                    )
                    service.requestUnbind()
                }.onFailure { error ->
                    service.controlledRestartRequested = false
                    BridgeEventStore.recordDetailed(
                        service,
                        category = "listener",
                        stage = "listener_controlled_unbind",
                        outcome = "FAILED",
                        summary = "通知监听主动解绑失败：${error.javaClass.simpleName}",
                        details = mapOf(
                            "trigger" to trigger,
                            "errorClass" to error.javaClass.name,
                            "message" to error.message
                        )
                    )
                }
            }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                request.run()
            } else {
                Handler(Looper.getMainLooper()).post(request)
            }
            return true
        }

        fun restoreLocalSession(context: Context, trigger: String) {
            currentInstance?.ensureAuthorizedListenerSession(trigger)
            GlucoseAlertManager.restoreCriticalLowAlarmIfNeeded(context)
            RuntimeService.start(context, trigger)
        }

        private fun localCoreBootstrapAllowed(context: Context): Boolean =
            PrivacyConsentStore.isAccepted(context)

        private val TREND_ICONS = listOf(
            "arrow_bs_rr" to "↑",
            "arrow_bs_rd" to "↓",
            "arrow_bs_sd" to "↘",
            "arrow_bs_stable" to "→",
            "arrow_bs_syrg" to "↗"
        )
        private val OUTAI_TREND_VIEWS = listOf(
            "trend_up_large" to "↑",
            "trend_up" to "↑",
            "trend_up_little" to "↗",
            "trend_normal" to "→",
            "trend_down_little" to "↘",
            "trend_down" to "↓",
            "trend_down_large" to "↓"
        )
        private val SANNUO_TREND_VIEW_NAMES = listOf("iv_cgm_trend", "arrow_iv")
        private val SANNUO_TREND_ICONS = listOf(
            "sdk_home_ic_angle_180" to "↑",
            "cgm_home_ic_angle_180" to "↑",
            "sdk_home_ic_angle_90" to "↑",
            "cgm_home_ic_angle_90" to "↑",
            "sdk_home_ic_angle_45" to "↗",
            "cgm_home_ic_angle_45" to "↗",
            "sdk_home_ic_angle_0" to "→",
            "cgm_home_ic_angle_0" to "→",
            "sdk_home_ic_angle_45_n" to "↘",
            "cgm_home_ic_angle_45_n" to "↘",
            "sdk_home_ic_angle_90_n" to "↓",
            "cgm_home_ic_angle_90_n" to "↓",
            "sdk_home_ic_angle_180_n" to "↓",
            "cgm_home_ic_angle_180_n" to "↓"
        )
    }
}

internal fun shouldRecordCustomViewExtractionIssue(isGroupSummary: Boolean): Boolean =
    !isGroupSummary
