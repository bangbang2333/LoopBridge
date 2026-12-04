package com.sam.closedloop.notification

import com.sam.closedloop.concurrent.LatestWorkDispatcher
import java.util.concurrent.Executors
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.sam.closedloop.MainActivity
import com.sam.closedloop.BuildConfig
import com.sam.closedloop.ProcessUtils
import com.sam.closedloop.R
import com.sam.closedloop.data.BridgeEventStore
import com.sam.closedloop.data.GlucoseMeasurement
import com.sam.closedloop.data.GlucoseSourceStore
import com.sam.closedloop.data.UserPreferencesStore
import com.sam.closedloop.health.BridgeHealthEvaluator
import com.sam.closedloop.widget.GlucoseWidgetUpdater
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The visible foreground-service status card. It intentionally contains only the
 * current bridge state and, only while it is fresh, the latest glucose and its time.
 * Delayed or abnormal states never display an old glucose value as if it were current.
 */
object AssistantPersistentStatusNotification {
    private const val CHANNEL_ID = "assistant_background_status"
    private const val CHANNEL_NAME = "闭环助手后台运行"
    private const val NOTIFICATION_ID = 30_200
    private val refreshGapTracker = StatusRefreshGapTracker()

    @Volatile private var lastSignature: String? = null
    private var lastStableOmronShortCriticalText: String? = null
    private var lastStableOmronMeasuredAtMillis = 0L
    private var omronCompactProblemConfirmed = false
    private var omronCompactTransitionStartedElapsed = 0L

    private fun promoteForeground(service: Service, notification: Notification) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            service.startForeground(NOTIFICATION_ID, notification)
            return
        }
        service.startForeground(
            NOTIFICATION_ID, notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )
    }

    /**
     * Main path used by the notification-listener foreground service. The notification is
     * promoted to foreground here; the separate worker path below only updates the existing
     * card and therefore does not try to start a service from the background.
     */
    fun refresh(
        service: Service,
        trigger: String = "listener_service",
        listenerInitializationGraceMillis: Long = 0L,
        refreshWidgets: Boolean = true
    ) {
        refreshInternal(
            service,
            trigger,
            // A validated reading is the one event where the visible card must be re-submitted
            // even if our in-process signature cache already matches. Android may still display
            // an older registration after process/service races, and the accepted-reading path
            // is infrequent enough that one explicit submission per reading is inexpensive.
            forcePublish = assistantPersistentStatusForcePublish(trigger),
            listenerInitializationGraceMillis = listenerInitializationGraceMillis,
            refreshWidgets = refreshWidgets
        ) { notification ->
            promoteForeground(service, notification)
        }
    }

    /** Promotes a newly started bridge service even if the visible status did not change. */
    fun ensureForeground(
        service: Service,
        trigger: String,
        listenerInitializationGraceMillis: Long = 0L
    ) {
        refreshInternal(
            service,
            trigger,
            forcePublish = true,
            listenerInitializationGraceMillis = listenerInitializationGraceMillis,
            refreshWidgets = true
        ) { notification ->
            promoteForeground(service, notification)
        }
    }

    /**
     * A best-effort watchdog path. The main process must never publish [NOTIFICATION_ID]
     * itself: its previous-reading snapshot can otherwise overtake a fresh bridge update.
     * Route main-process calls through the receiver that Android hosts in :bridge, while
     * preserving direct bridge-process refreshes for that receiver and other bridge callers.
     */
    @SuppressLint("MissingPermission")
    fun refreshFromWatchdog(context: Context, trigger: String = "health_check_worker") {
        if (!ProcessUtils.isBridgeProcess(context)) {
            PersistentStatusRefreshReceiver.request(context, trigger)
            return
        }
        refreshInternal(
            context.applicationContext,
            trigger,
            forcePublish = false,
            listenerInitializationGraceMillis = 0L,
            refreshWidgets = true
        ) { notification ->
            NotificationManagerCompat.from(context.applicationContext)
                .notify(NOTIFICATION_ID, notification)
        }
    }

    private val acceptedStatusDispatcher = LatestWorkDispatcher(Executors.newSingleThreadExecutor { task ->
        Thread(task, "glucose-status-publish").apply { isDaemon = true }
    })

    /** Display-only publication must not delay the accepted reading's AAPS/alert/history work. */
    fun requestAcceptedRefresh(
        context: Context, trigger: String, sourcePackage: String
    ) {
        val appContext = context.applicationContext
        acceptedStatusDispatcher.submit { current ->
            try {
                fun stillSelected() = current() &&
                    GlucoseSourceStore.selectedPackageForOutput(appContext) == sourcePackage
                if (!stillSelected()) return@submit
                refreshInternal(
                    appContext, trigger, forcePublish = true, listenerInitializationGraceMillis = 0L,
                    refreshWidgets = false, reconcileAlerts = false, publicationAllowed = ::stillSelected
                ) { notification ->
                    NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID, notification)
                }
            } catch (error: Exception) {
                BridgeEventStore.recordSubsystemFailureThrottled(appContext, "persistent_notification",
                    "async_accepted_refresh", error)
            }
        }
    }

    @Synchronized
    private fun refreshInternal(
        context: Context,
        trigger: String,
        forcePublish: Boolean,
        listenerInitializationGraceMillis: Long,
        refreshWidgets: Boolean,
        reconcileAlerts: Boolean = true,
        publicationAllowed: () -> Boolean = { true },
        publish: (android.app.Notification) -> Unit
    ) {
        // Sound monitoring is independent from whether Android lets us render notifications.
        // Keep it ahead of the notification-permission early return, but isolate every failure
        // so it can never block foreground promotion or glucose processing.
        val evaluatedHealth = runCatching {
            val sourcePackage = GlucoseSourceStore.selectedPackage(context)
            val health = BridgeHealthEvaluator.evaluate(
                context = context,
                listenerInitializationGraceMillis = listenerInitializationGraceMillis
            )
            if (reconcileAlerts) GlucoseDataLossAlertManager.evaluate(context, health, trigger)
            // Reuse this refresh's sample for its presentation, never across refreshes. A source
            // change during evaluation must force a fresh sample instead of mixing two sources.
            if (sourcePackage == GlucoseSourceStore.selectedPackage(context)) {
                RefreshHealth(sourcePackage, health)
            } else {
                null
            }
        }.onFailure { error ->
            BridgeEventStore.recordSubsystemFailureThrottled(
                context = context.applicationContext,
                subsystem = "persistent_notification",
                operation = "evaluate_data_loss_sound_alert",
                error = error,
                safeDetails = mapOf(
                    "trigger" to trigger,
                    "glucoseContentIncluded" to false
                )
            )
        }.getOrNull()
        // Android still allows a foreground service when the user hides app notifications;
        // the mandatory card then remains visible only in the system's active-app surface.
        // Keep promoting the real listener service, while a watchdog update may be skipped.
        if (!AssistantNotificationManager.isEnabled(context) && context !is Service) {
            if (refreshWidgets) {
                runCatching {
                    GlucoseWidgetUpdater.refreshAll(
                        context,
                        trigger = "persistent_notification_disabled:$trigger"
                    )
                }
            }
            BridgeEventStore.recordDetailed(
                context = context,
                category = "persistent_notification",
                stage = "publish_skipped",
                outcome = "NOTIFICATIONS_DISABLED",
                summary = "常驻状态通知未发布：通知权限已关闭",
                details = mapOf(
                    "trigger" to trigger,
                    "refreshWidgets" to refreshWidgets,
                    "contextIsService" to false
                )
            )
            return
        }
        val presentation = presentation(context, listenerInitializationGraceMillis, evaluatedHealth)
        val shortCriticalText = compactShortCriticalText(context, presentation)
        if (reconcileAlerts) presentation.health?.let { health ->
            runCatching {
                AssistantNotificationManager.refreshNoDataProblemIfActive(context, health)
            }.onFailure { error ->
                BridgeEventStore.recordSubsystemFailureThrottled(
                    context = context.applicationContext,
                    subsystem = "persistent_notification",
                    operation = "reconcile_no_data_alert",
                    error = error,
                    safeDetails = mapOf(
                        "trigger" to trigger,
                        "glucoseState" to health.glucoseState.name,
                        "sourceNotificationPresent" to health.sourceNotificationPresent
                    )
                )
            }
        }
        val avatarSignature = notificationAvatarFile(context)?.let {
            "${it.lastModified()}|${it.length()}"
        }.orEmpty()
        val signature = "${presentation.sourceName}|${presentation.status}|${presentation.content}|${presentation.accentColorRes}|$shortCriticalText|$avatarSignature"
        val changed = signature != lastSignature
        recordRefreshAttempt(context, trigger)
        if (changed && refreshWidgets) {
            runCatching {
                GlucoseWidgetUpdater.refreshAll(
                    context,
                    trigger = "persistent_notification_changed:$trigger"
                )
            }
        }
        if (!changed && !forcePublish) return
        try {
            createChannel(context)
            val title = "${presentation.sourceName} · ${presentation.status}"
            val contentIntent = PendingIntent.getActivity(
                context,
                NOTIFICATION_ID,
                Intent(context, MainActivity::class.java)
                    .addFlags(
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    ),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                // ColorOS island experiment: keep Android's mandatory small-icon slot, but point
                // it at the full-color launcher logo instead of the monochrome notification mask.
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(presentation.content)
                .setColor(ContextCompat.getColor(context, presentation.accentColorRes))
                .setContentIntent(contentIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                // The content already includes the measurement time. Keep this quiet service
                // notification compact instead of showing an extra, visually intrusive timer.
                .setShowWhen(false)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setPriority(NotificationCompat.PRIORITY_LOW)
            val liveUpdateRequested = Build.VERSION.SDK_INT >= 36
            if (liveUpdateRequested) {
                builder.extras.putBoolean(
                    AssistantLiveUpdatePlatform.EXTRA_REQUEST_PROMOTED_ONGOING,
                    true
                )
            }
            notificationAvatar(context)?.let(builder::setLargeIcon)
            val notification = AssistantLiveUpdatePlatform.withShortCriticalText(
                context = context,
                notification = builder.build(),
                shortCriticalText = shortCriticalText
            )
            if (!publicationAllowed()) return
            publish(notification)
            lastSignature = signature
        } catch (error: Exception) {
            // The listener and all glucose logic keep running even if the system rejects
            // foreground promotion on a device-specific build.
            BridgeEventStore.recordDetailedThrottled(
                context = context.applicationContext,
                category = "persistent_notification",
                throttleKey = "publish_failure_${error.javaClass.name}",
                stage = "publish",
                outcome = "FAILED",
                summary = "常驻状态通知发布失败，血糖链路继续运行",
                details = mapOf(
                    "errorClass" to error.javaClass.name,
                    "trigger" to trigger,
                    "status" to presentation.status,
                    "notificationContentIncluded" to false
                ),
                minIntervalMillis = 5 * 60_000L
            )
        }
    }

    /**
     * Keep the ordinary notification authoritative and immediate. Android 16's compact live card
     * alone confirms a first UNRESPONSIVE snapshot when an alarm wakes the keep-alive service just
     * before the next CGM callback. Accepted glucose replaces it immediately; a persistent problem
     * is exposed by the next refresh after the short grace. No timer publishes an intermediate
     * error between those two events.
     */
    private fun compactShortCriticalText(
        context: Context,
        presentation: Presentation
    ): String? {
        val selectedPackage = GlucoseSourceStore.selectedPackage(context)
        if (
            Build.VERSION.SDK_INT < 36 ||
            selectedPackage != GlucoseSourceStore.OMRON_DYNAMIC_PACKAGE
        ) {
            resetOmronCompactTransitionState()
            return presentation.shortCriticalText
        }
        val health = presentation.health ?: run {
            resetOmronCompactTransitionState()
            return presentation.shortCriticalText
        }
        if (health.healthy) {
            lastStableOmronShortCriticalText = presentation.shortCriticalText
            lastStableOmronMeasuredAtMillis = presentation.measuredAtMillis ?: 0L
            omronCompactProblemConfirmed = false
            omronCompactTransitionStartedElapsed = 0L
            return presentation.shortCriticalText
        }
        val stableReading = omronStableCompactReading(context, selectedPackage)
        val stableAgeMillis = stableReading?.second?.let { measuredAt ->
            System.currentTimeMillis() - measuredAt
        }
        val nowElapsed = SystemClock.elapsedRealtime()
        if (!omronCompactProblemConfirmed && omronCompactTransitionStartedElapsed == 0L) {
            omronCompactTransitionStartedElapsed = nowElapsed
        }
        val transitionAgeMillis = omronCompactTransitionStartedElapsed
            .takeIf { it > 0L }
            ?.let { started -> (nowElapsed - started).coerceAtLeast(0L) }
        val decision = assistantPersistentCompactTransitionDecision(
            currentShortCriticalText = presentation.shortCriticalText,
            stableShortCriticalText = stableReading?.first,
            stableMeasurementAgeMillis = stableAgeMillis,
            transitionAgeMillis = transitionAgeMillis,
            transitionEligible = health.listenerState ==
                BridgeHealthEvaluator.ListenerState.UNRESPONSIVE,
            problemAlreadyConfirmed = omronCompactProblemConfirmed
        )
        omronCompactProblemConfirmed = decision.problemConfirmed
        if (decision.problemConfirmed) {
            omronCompactTransitionStartedElapsed = 0L
        }
        return decision.shortCriticalText
    }

    private fun omronStableCompactReading(
        context: Context,
        selectedPackage: String
    ): Pair<String, Long>? {
        val inMemoryText = lastStableOmronShortCriticalText
        if (inMemoryText != null && lastStableOmronMeasuredAtMillis > 0L) {
            return inMemoryText to lastStableOmronMeasuredAtMillis
        }
        val latest = GlucoseNotificationStore.getLatest(context, selectedPackage) ?: return null
        val value = GlucoseMeasurement.valueMmolL(latest) ?: return null
        val shortText = AssistantLiveUpdateText.shortCriticalText(value, latest.arrowText)
            ?: return null
        return shortText to GlucoseMeasurement.measuredAtMillis(latest)
    }

    private fun resetOmronCompactTransitionState() {
        lastStableOmronShortCriticalText = null
        lastStableOmronMeasuredAtMillis = 0L
        omronCompactProblemConfirmed = false
        omronCompactTransitionStartedElapsed = 0L
    }

    fun stop(service: Service) {
        lastSignature = null
        runCatching { service.stopForeground(Service.STOP_FOREGROUND_REMOVE) }
    }

    fun cancel(context: Context) {
        lastSignature = null
        NotificationManagerCompat.from(context.applicationContext).cancel(NOTIFICATION_ID)
    }

    private fun notificationAvatarFile(context: Context): File? =
        UserPreferencesStore.profile(context).avatarPath
            .takeIf(String::isNotBlank)
            ?.let(::File)
            ?.takeIf { it.isFile && it.length() > 0L }

    private fun notificationAvatar(context: Context) = runCatching {
        val avatar = notificationAvatarFile(context) ?: return@runCatching null
        BitmapFactory.decodeFile(avatar.absolutePath)?.let { bitmap ->
            NotificationCompat.reduceLargeIconSize(context, bitmap)
        }
    }.getOrNull()

    private fun presentation(
        context: Context,
        listenerInitializationGraceMillis: Long,
        evaluatedHealth: RefreshHealth?
    ): Presentation {
        val selectedSource = GlucoseSourceStore.selected(context)
        val latest = GlucoseNotificationStore.getLatestRealtime(context, selectedSource.packageName)
        val measuredAtMillis = latest?.let(GlucoseMeasurement::measuredAtMillis)
        val health = evaluatedHealth?.takeIf {
            canReuseRefreshHealth(
                it.sourcePackage, selectedSource.packageName, it.health.lastGlucoseAt,
                it.health.glucoseState == BridgeHealthEvaluator.GlucoseState.FRESH,
                measuredAtMillis
            )
        }?.health
            ?: BridgeHealthEvaluator.evaluate(
                context,
                listenerInitializationGraceMillis = listenerInitializationGraceMillis
            )
        var shortCriticalText: String? = null
        val freshReading = latest?.let {
            val time = SimpleDateFormat("HH:mm", Locale.getDefault())
                .format(Date(measuredAtMillis ?: System.currentTimeMillis()))
            val effectiveValue = GlucoseMeasurement.valueMmolL(it)
            val valueText = effectiveValue?.let { value -> String.format(Locale.US, "%.1f", value) }
                ?: it.valueText.substringBefore(' ').takeIf(String::isNotBlank)
            if (health.glucoseState == BridgeHealthEvaluator.GlucoseState.FRESH) {
                shortCriticalText = effectiveValue?.let { value ->
                    AssistantLiveUpdateText.shortCriticalText(value, it.arrowText)
                }
            }
            val reading = listOfNotNull(
                valueText?.let { value -> "$value mmol/L" },
                it.arrowText?.takeIf(String::isNotBlank)
            ).joinToString(" ").ifBlank { "暂无血糖" }
            AssistantGlucoseNotificationText.format(
                reading = reading,
                time = time,
                correctionApplied = it.correctionApplied
            )
        }
        shortCriticalText = assistantLiveUpdateShortCriticalText(
            glucoseState = health.glucoseState,
            freshGlucoseText = shortCriticalText,
            statusLabel = health.statusLabel
        )
        val accent = when (health.overallState) {
            BridgeHealthEvaluator.OverallState.NORMAL -> R.color.glucose_normal_base
            BridgeHealthEvaluator.OverallState.WAITING,
            BridgeHealthEvaluator.OverallState.DELAYED -> R.color.glucose_high_base
            BridgeHealthEvaluator.OverallState.PROBLEM -> R.color.glucose_critical_base
        }
        return Presentation(
            sourceName = selectedSource.name,
            status = health.statusLabel,
            content = if (health.healthy && freshReading != null) {
                freshReading
            } else {
                assistantPersistentCompactStatusHint(health)
            },
            measuredAtMillis = measuredAtMillis,
            accentColorRes = accent,
            shortCriticalText = shortCriticalText,
            health = health
        )
    }

    /** Observe existing refreshes in memory; normal refreshes perform no diagnostic I/O. */
    private fun recordRefreshAttempt(context: Context, trigger: String) {
        val gap = refreshGapTracker.record(
            SystemClock.elapsedRealtime(), expectedStatusRefreshGapMillis(trigger)
        ) ?: return
        recordExecutionGap(context, trigger, gap)
    }

    private fun recordExecutionGap(context: Context, trigger: String, gap: StatusRefreshGap) {
        BridgeEventStore.recordDetailed(
            context = context.applicationContext,
            category = "runtime",
            stage = "background_execution_gap",
            outcome = "EXECUTION_STALLED",
            summary = "后台状态检查出现较长执行间隔",
            details = mapOf(
                "gapDurationMillis" to gap.durationMillis,
                "expectedGapMillis" to gap.expectedMillis,
                "excessDelayMillis" to gap.excessMillis,
                "trigger" to trigger
            )
        )
    }

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "血糖读取状态"
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private data class RefreshHealth(
        val sourcePackage: String,
        val health: BridgeHealthEvaluator.Snapshot
    )

    private data class Presentation(
        val sourceName: String,
        val status: String,
        val content: String,
        val measuredAtMillis: Long?,
        val accentColorRes: Int,
        val shortCriticalText: String?,
        val health: BridgeHealthEvaluator.Snapshot?
    )

}

internal fun assistantPersistentStatusAcceptedReadingTrigger(trigger: String): Boolean = when (trigger) {
    "accepted_glucose",
    "accepted_glucose_source_recovered" -> true
    else -> false
}

internal fun assistantPersistentStatusForcePublish(trigger: String): Boolean =
    assistantPersistentStatusAcceptedReadingTrigger(trigger)

internal data class AssistantCompactTransitionDecision(
    val shortCriticalText: String?,
    val problemConfirmed: Boolean
)

internal const val OMRON_COMPACT_CONFIRMATION_GRACE_MILLIS = 5_000L

/**
 * Coalesces the first compact-only UNRESPONSIVE transition while a recent glucose is still on
 * time. The ordinary notification remains immediate, and any repeat after the short confirmation
 * grace becomes authoritative. This avoids maintaining a fragile allow-list of refresh triggers.
 */
internal fun assistantPersistentCompactTransitionDecision(
    currentShortCriticalText: String?,
    stableShortCriticalText: String?,
    stableMeasurementAgeMillis: Long?,
    transitionAgeMillis: Long?,
    transitionEligible: Boolean,
    problemAlreadyConfirmed: Boolean
): AssistantCompactTransitionDecision {
    if (!transitionEligible || problemAlreadyConfirmed) {
        return AssistantCompactTransitionDecision(
            shortCriticalText = currentShortCriticalText,
            problemConfirmed = true
        )
    }
    val stableReadingStillOnTime = stableShortCriticalText != null &&
        stableMeasurementAgeMillis != null &&
        stableMeasurementAgeMillis in 0L..BridgeHealthEvaluator.GLUCOSE_ON_TIME_MILLIS
    val transitionStillSettling = transitionAgeMillis != null &&
        transitionAgeMillis < OMRON_COMPACT_CONFIRMATION_GRACE_MILLIS
    if (!stableReadingStillOnTime || !transitionStillSettling) {
        return AssistantCompactTransitionDecision(
            shortCriticalText = currentShortCriticalText,
            problemConfirmed = true
        )
    }
    return AssistantCompactTransitionDecision(
        shortCriticalText = stableShortCriticalText,
        problemConfirmed = false
    )
}

internal fun assistantPersistentCompactStatusHint(
    health: BridgeHealthEvaluator.Snapshot
): String = when {
    !health.sourceSelected -> "请在闭环助手中选择动态来源"
    health.listenerState == BridgeHealthEvaluator.ListenerState.DISABLED ->
        "请开启通知使用权"
    health.listenerState == BridgeHealthEvaluator.ListenerState.STARTING ->
        "正在连接血糖数据"
    health.listenerState == BridgeHealthEvaluator.ListenerState.UNRESPONSIVE ->
        "请打开助手并点击去修复"
    health.assistantAwaitingFreshReading ->
        "已看到来源应用通知，尚未读到新血糖"
    health.glucoseState == BridgeHealthEvaluator.GlucoseState.SOURCE_DISCONNECTED ->
        "动态血糖仪报告连接中断，请检查传感器"
    health.glucoseState == BridgeHealthEvaluator.GlucoseState.SOURCE_UNAVAILABLE ->
        "动态血糖仪通知没有可用血糖，请检查血糖仪软件"
    health.glucoseState == BridgeHealthEvaluator.GlucoseState.DELAYED ||
        health.glucoseState == BridgeHealthEvaluator.GlucoseState.INTERRUPTED ->
        "闭环助手尚未读到新血糖，请检查血糖通知"
    else -> "正在读取最新血糖"
}

internal object AssistantLiveUpdateText {
    fun shortCriticalText(valueMmolL: Double, arrowText: String?): String? {
        if (!valueMmolL.isFinite() || valueMmolL !in 0.1..99.9) return null
        return String.format(Locale.US, "%.1f", valueMmolL) + compactTrend(arrowText)
    }

    private fun compactTrend(arrowText: String?): String = when (arrowText?.trim()) {
        "→", "Flat" -> "→"
        "↗", "FortyFiveUp" -> "↗"
        "↑", "SingleUp" -> "↑"
        "↘", "FortyFiveDown" -> "↘"
        "↓", "SingleDown" -> "↓"
        else -> ""
    }
}

internal fun assistantLiveUpdateShortCriticalText(
    glucoseState: BridgeHealthEvaluator.GlucoseState,
    freshGlucoseText: String?,
    statusLabel: String
): String = freshGlucoseText
    ?.takeIf {
        glucoseState == BridgeHealthEvaluator.GlucoseState.FRESH && it.isNotBlank()
    }
    ?: statusLabel

private object AssistantLiveUpdatePlatform {
    const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"

    fun withShortCriticalText(
        context: Context,
        notification: Notification,
        shortCriticalText: String?
    ): Notification {
        val result = if (Build.VERSION.SDK_INT >= 36 && shortCriticalText != null) {
            Api36.withShortCriticalText(context, notification, shortCriticalText)
        } else {
            notification
        }
        if (Build.VERSION.SDK_INT >= 36) {
            result.extras.putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true)
        }
        return result
    }

    @RequiresApi(36)
    private object Api36 {
        fun withShortCriticalText(
            context: Context,
            notification: Notification,
            shortCriticalText: String
        ): Notification = Notification.Builder.recoverBuilder(context, notification)
            .setShortCriticalText(shortCriticalText)
            .build()

    }
}

internal object AssistantGlucoseNotificationText {
    fun format(reading: String, time: String, correctionApplied: Boolean): String =
        listOfNotNull(
            reading,
            "已校准".takeIf { correctionApplied },
            time
        ).joinToString(" · ")
}

/**
 * The foreground listener should refresh promptly, while the WorkManager watchdog normally
 * arrives roughly every seven minutes. Treating that planned watchdog cadence as a 90-second
 * failure produced hundreds of false GAP_DETECTED events on otherwise healthy devices.
 */
internal fun expectedStatusRefreshGapMillis(trigger: String): Long =
    if (trigger == "health_check_worker") {
        8 * 60_000L
    } else {
        90_000L
    }

internal data class StatusRefreshGap(
    val durationMillis: Long,
    val expectedMillis: Long,
    val excessMillis: Long
)

/** Each process starts a new baseline; delayed callers cannot rewind the paired sample. */
internal class StatusRefreshGapTracker {
    private var lastElapsed = -1L
    private var lastExpectedMillis = 0L

    @Synchronized
    fun record(nowElapsed: Long, expectedMillis: Long): StatusRefreshGap? {
        if (nowElapsed < 0L || (lastElapsed >= 0L && nowElapsed < lastElapsed)) return null
        val previousElapsed = lastElapsed
        val previousExpected = lastExpectedMillis
        lastElapsed = nowElapsed
        lastExpectedMillis = expectedMillis
        if (previousElapsed < 0L) return null
        val duration = nowElapsed - previousElapsed
        if (duration < 10 * 60_000L) return null
        return StatusRefreshGap(duration, previousExpected,
            (duration - previousExpected).coerceAtLeast(0L))
    }
}
