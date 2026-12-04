package com.sam.closedloop.notification

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import com.sam.closedloop.MainActivity
import com.sam.closedloop.R
import com.sam.closedloop.SystemPermissionActivity
import com.sam.closedloop.data.BridgeStateStore
import com.sam.closedloop.data.BridgeEventStore
import com.sam.closedloop.health.BridgeHealthEvaluator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Sends only user-actionable listener/data-gap alerts and suppresses repeats. */
object AssistantNotificationManager {
    private const val PREFS = "assistant_notifications"
    private const val KEY_LISTENER_ALERT = "listener_alert_active"
    private const val KEY_NO_DATA_ALERT = "no_data_alert_active"
    private const val KEY_NO_DATA_ALERT_VARIANT = "no_data_alert_variant"
    private const val STATE_LISTENER_ALERT = "alerts.listener_active"
    private const val STATE_NO_DATA_ALERT = "alerts.no_data_active"
    private const val STATE_NO_DATA_ALERT_VARIANT = "alerts.no_data_variant"
    private const val CHANNEL_ID = "assistant_alerts"
    private const val CHANNEL_NAME = "血糖异常提醒"
    private const val LISTENER_NOTIFICATION_ID = 30_101
    private const val NO_DATA_NOTIFICATION_ID = 30_102
    private const val DELAYED_RECOVERY_NOTIFICATION_ID = 30_103
    private const val REQUIRED_UPDATE_CHANNEL_ID = "assistant_required_update"
    private const val REQUIRED_UPDATE_CHANNEL_NAME = "闭环助手更新"
    private const val UNSUPPORTED_VERSION_NOTIFICATION_ID = 30_104
    private const val CLOSED_LOOP_STOPPED_NOTIFICATION_ID = 30_105
    private const val LISTENER_ALERT_STARTUP_GRACE_MILLIS = 30_000L

    fun isEnabled(context: Context): Boolean {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    fun notifyListenerProblem(context: Context) {
        val appContext = context.applicationContext
        if (!isEnabled(appContext)) return
        val installedAt = runCatching {
            appContext.packageManager.getPackageInfo(appContext.packageName, 0).firstInstallTime
        }.getOrDefault(System.currentTimeMillis())
        if (System.currentTimeMillis() - installedAt < LISTENER_ALERT_STARTUP_GRACE_MILLIS) return
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (BridgeStateStore.getBooleanWithLegacy(
                appContext, STATE_LISTENER_ALERT, PREFS, KEY_LISTENER_ALERT, false
            )
        ) return
        createChannel(appContext)
        post(
            appContext,
            LISTENER_NOTIFICATION_ID,
            "血糖读取异常",
            "助手暂时无法读取血糖通知，请点击检查通知使用权和后台运行设置。",
            includeRepairAction = true
        )
        BridgeStateStore.putBoolean(appContext, STATE_LISTENER_ALERT, true)
        prefs.edit { putBoolean(KEY_LISTENER_ALERT, true) }
    }

    fun notifyNoDataProblem(
        context: Context,
        health: BridgeHealthEvaluator.Snapshot = BridgeHealthEvaluator.evaluate(context)
    ) {
        reconcileNoDataProblem(context, health, createIfMissing = true)
    }

    /**
     * Keeps an already-visible alert aligned with current evidence without creating a new alert.
     * A fresh parsed measurement is the only state that clears the warning as recovered.
     */
    fun refreshNoDataProblemIfActive(
        context: Context,
        health: BridgeHealthEvaluator.Snapshot
    ) {
        reconcileNoDataProblem(context, health, createIfMissing = false)
    }

    private fun reconcileNoDataProblem(
        context: Context,
        health: BridgeHealthEvaluator.Snapshot,
        createIfMissing: Boolean
    ) {
        val appContext = context.applicationContext
        if (!isEnabled(appContext)) return
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val active = BridgeStateStore.getBooleanWithLegacy(
            appContext, STATE_NO_DATA_ALERT, PREFS, KEY_NO_DATA_ALERT, false
        )
        if (shouldClearNoDataAlert(health.glucoseState)) {
            if (active) {
                val previousVariant = currentNoDataAlertVariant(appContext, prefs)
                clearNoDataProblem(appContext)
                BridgeEventStore.recordDetailed(
                    context = appContext,
                    category = "notification_delivery",
                    stage = "no_data_alert_state",
                    outcome = "CLEARED_AFTER_FRESH_READING",
                    summary = "收到新的有效血糖后，数据中断提醒已撤销",
                    details = noDataAlertDiagnosticDetails(health) + mapOf(
                        "previousVariant" to previousVariant,
                        "freshParsedMeasurementRequired" to true
                    )
                )
            }
            return
        }
        if (!active && !createIfMissing) return
        val text = assistantNoDataNotificationText(
            // The count is historical state. Only a recent active-notification scan can support
            // the stronger claim that the assistant currently sees the source notification.
            sourceNotificationRecentlyConfirmed = health.sourceNotificationRecentlyConfirmed,
            sourceNotificationAbsenceRecentlyConfirmed =
                health.sourceNotificationAbsenceRecentlyConfirmed,
            sourceDisconnected =
                health.glucoseState == BridgeHealthEvaluator.GlucoseState.SOURCE_DISCONNECTED,
            sourceUnavailable =
                health.glucoseState == BridgeHealthEvaluator.GlucoseState.SOURCE_UNAVAILABLE
        )
        val previousVariant = currentNoDataAlertVariant(appContext, prefs)
        if (!shouldSubmitNoDataAlert(active, previousVariant, text.variant)) return
        createChannel(appContext)
        post(
            appContext,
            NO_DATA_NOTIFICATION_ID,
            text.title,
            text.message
        )
        val statePersisted = BridgeStateStore.putAll(
            appContext,
            mapOf(
                STATE_NO_DATA_ALERT to "1",
                STATE_NO_DATA_ALERT_VARIANT to text.variant.name
            )
        )
        prefs.edit {
            putBoolean(KEY_NO_DATA_ALERT, true)
            putString(KEY_NO_DATA_ALERT_VARIANT, text.variant.name)
        }
        BridgeEventStore.recordDetailed(
            context = appContext,
            category = "notification_delivery",
            stage = "no_data_alert_state",
            outcome = if (active) "UPDATED_FOR_NEW_EVIDENCE" else "POSTED",
            summary = if (active) {
                "数据中断提醒已按当前读取证据更新"
            } else {
                "数据中断提醒已发布"
            },
            details = noDataAlertDiagnosticDetails(health) + mapOf(
                "previousVariant" to previousVariant,
                "variant" to text.variant.name,
                "statePersisted" to statePersisted,
                "notificationContentIncluded" to false
            )
        )
    }

    private fun currentNoDataAlertVariant(
        context: Context,
        prefs: android.content.SharedPreferences
    ): String? = BridgeStateStore.getString(context, STATE_NO_DATA_ALERT_VARIANT)
        ?: prefs.getString(KEY_NO_DATA_ALERT_VARIANT, null)

    private fun noDataAlertDiagnosticDetails(
        health: BridgeHealthEvaluator.Snapshot
    ): Map<String, Any?> = mapOf(
        "listenerState" to health.listenerState.name,
        "glucoseState" to health.glucoseState.name,
        "sourceNotificationState" to health.sourceNotificationState.name,
        "sourceNotificationPresent" to health.sourceNotificationPresent,
        "sourceNotificationScanRecent" to health.sourceNotificationScanRecent,
        "sourceNotificationRecentlyConfirmed" to health.sourceNotificationRecentlyConfirmed,
        "sourceNotificationAbsenceRecentlyConfirmed" to
            health.sourceNotificationAbsenceRecentlyConfirmed,
        "assistantAwaitingFreshReading" to health.assistantAwaitingFreshReading,
        "glucoseAgeMillis" to health.glucoseAgeMillis
    )

    fun notifyDelayedRecoverySettings(context: Context): Boolean {
        val appContext = context.applicationContext
        if (!isEnabled(appContext)) return false
        createChannel(appContext)
        post(
            appContext,
            DELAYED_RECOVERY_NOTIFICATION_ID,
            "后台恢复被系统延迟",
            "请允许“闹钟和提醒”，并确认闭环助手可在后台运行，避免血糖读取长时间断开。",
            includeRepairAction = true
        )
        return true
    }

    fun clearDelayedRecoverySettings(context: Context) {
        cancel(context, DELAYED_RECOVERY_NOTIFICATION_ID, "clear_delayed_recovery")
    }

    @SuppressLint("MissingPermission")
    fun clearRetiredServiceNotifications(context: Context) {
        cancel(context, UNSUPPORTED_VERSION_NOTIFICATION_ID, "retire_unsupported_version")
        cancel(context, CLOSED_LOOP_STOPPED_NOTIFICATION_ID, "retire_output_restriction")
    }

    fun clearListenerProblem(context: Context) {
        cancel(context, LISTENER_NOTIFICATION_ID, "clear_listener_problem")
        BridgeStateStore.putBoolean(context, STATE_LISTENER_ALERT, false)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_LISTENER_ALERT, false) }
    }

    fun clearNoDataProblem(context: Context) {
        cancel(context, NO_DATA_NOTIFICATION_ID, "clear_no_data_problem")
        BridgeStateStore.putAll(
            context,
            mapOf(
                STATE_NO_DATA_ALERT to "0",
                STATE_NO_DATA_ALERT_VARIANT to null
            )
        )
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit {
                putBoolean(KEY_NO_DATA_ALERT, false)
                remove(KEY_NO_DATA_ALERT_VARIANT)
            }
    }

    fun clearAll(context: Context) {
        clearListenerProblem(context)
        clearNoDataProblem(context)
        clearDelayedRecoverySettings(context)
    }

    @SuppressLint("MissingPermission")
    private fun post(
        context: Context,
        id: Int,
        title: String,
        text: String,
        includeRepairAction: Boolean = false
    ) {
        try {
            val intent = repairIntent(context)
            val pendingIntent = PendingIntent.getActivity(
                context,
                id,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_activity)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
            if (includeRepairAction) {
                val repairIntent = repairIntent(context)
                val repairPendingIntent = PendingIntent.getActivity(
                    context,
                    id + 1_000,
                    repairIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(R.drawable.ic_activity, "去修复", repairPendingIntent)
            }
            val notification = builder.build()
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (error: Exception) {
            recordNotificationFailure(context, "post_actionable_alert", error, id)
            throw error
        }
    }

    private fun repairIntent(context: Context): Intent =
        Intent(context, SystemPermissionActivity::class.java)

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "血糖读取提醒"
                setShowBadge(true)
            }
            context.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        } catch (error: Exception) {
            recordNotificationFailure(context, "create_alert_channel", error, null)
            throw error
        }
    }

    private fun cancel(context: Context, id: Int, operation: String) {
        try {
            NotificationManagerCompat.from(context.applicationContext).cancel(id)
        } catch (error: Exception) {
            recordNotificationFailure(context, operation, error, id)
            throw error
        }
    }

    private fun recordNotificationFailure(
        context: Context,
        operation: String,
        error: Throwable,
        notificationId: Int?
    ) {
        BridgeEventStore.recordDetailedThrottled(
            context = context.applicationContext,
            category = "notification_delivery",
            throttleKey = "${operation}_${notificationId}_${error.javaClass.name}",
            stage = operation,
            outcome = "FAILED",
            summary = "系统通知操作失败：$operation",
            details = mapOf(
                "notificationId" to notificationId,
                "errorClass" to error.javaClass.name,
                "rootCauseClass" to generateSequence(error) { current ->
                    current.cause?.takeUnless { it === current }
                }.take(16).lastOrNull()?.javaClass?.name,
                "notificationContentIncluded" to false
            ),
            minIntervalMillis = 5 * 60_000L
        )
    }
}

internal data class AssistantNoDataNotificationText(
    val title: String,
    val message: String,
    val variant: AssistantNoDataAlertVariant
)

internal enum class AssistantNoDataAlertVariant {
    SOURCE_DISCONNECTED,
    SOURCE_UNAVAILABLE,
    SOURCE_VISIBLE_ASSISTANT_STALE,
    SOURCE_NOTIFICATION_MISSING,
    SOURCE_PRESENCE_UNKNOWN
}

internal fun shouldSubmitNoDataAlert(
    active: Boolean,
    previousVariant: String?,
    nextVariant: AssistantNoDataAlertVariant
): Boolean = !active || previousVariant != nextVariant.name

internal fun shouldClearNoDataAlert(
    glucoseState: BridgeHealthEvaluator.GlucoseState
): Boolean = glucoseState == BridgeHealthEvaluator.GlucoseState.FRESH

internal fun assistantNoDataNotificationText(
    sourceNotificationRecentlyConfirmed: Boolean,
    sourceDisconnected: Boolean,
    sourceUnavailable: Boolean = false,
    sourceNotificationAbsenceRecentlyConfirmed: Boolean = false
): AssistantNoDataNotificationText = AssistantNoDataNotificationText(
    title = when {
        sourceDisconnected -> "动态血糖仪数据中断"
        sourceUnavailable -> "动态血糖仪未提供血糖"
        sourceNotificationRecentlyConfirmed -> "闭环助手未读到新血糖"
        sourceNotificationAbsenceRecentlyConfirmed -> "未找到血糖通知"
        else -> "闭环助手未读到新血糖"
    },
    message = when {
        sourceDisconnected ->
            "动态血糖仪已与传感器断开，当前没有新数据。请打开动态血糖仪软件检查传感器连接。"
        sourceUnavailable ->
            "动态血糖仪通知中没有可用血糖数据。请打开动态血糖仪软件检查传感器连接。"
        sourceNotificationRecentlyConfirmed ->
            "闭环助手已看到动态血糖仪通知，但超过 10 分钟没有解析到新的有效血糖，正在继续读取。请以血糖仪软件显示为准。"
        sourceNotificationAbsenceRecentlyConfirmed ->
            "闭环助手未发现所选动态血糖仪的数据通知。请打开动态血糖仪软件，确认传感器已连接并等待新数据。"
        else ->
            "闭环助手已超过 10 分钟没有读取到新的有效血糖，当前尚未获得一次新的通知扫描结果。请以动态血糖仪软件显示为准。"
    },
    variant = when {
        sourceDisconnected -> AssistantNoDataAlertVariant.SOURCE_DISCONNECTED
        sourceUnavailable -> AssistantNoDataAlertVariant.SOURCE_UNAVAILABLE
        sourceNotificationRecentlyConfirmed ->
            AssistantNoDataAlertVariant.SOURCE_VISIBLE_ASSISTANT_STALE
        sourceNotificationAbsenceRecentlyConfirmed ->
            AssistantNoDataAlertVariant.SOURCE_NOTIFICATION_MISSING
        else -> AssistantNoDataAlertVariant.SOURCE_PRESENCE_UNKNOWN
    }
)
