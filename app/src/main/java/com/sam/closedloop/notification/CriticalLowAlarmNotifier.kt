package com.sam.closedloop.notification

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.sam.closedloop.CriticalLowAlarmActivity
import com.sam.closedloop.R
import com.sam.closedloop.data.BridgeEventStore
import com.sam.closedloop.data.CriticalLowAlarmState
import java.util.Locale

object CriticalLowAlarmNotifier {
    private const val CHANNEL_ID = "critical_low_alarm_v1"
    private const val CHANNEL_NAME = "严重低血糖安全报警"
    private const val NOTIFICATION_ID = 30_201

    data class Delivery(
        val posted: Boolean,
        val notificationsEnabled: Boolean,
        val fullScreenAllowed: Boolean,
        val dndAccessGranted: Boolean
    )

    @SuppressLint("MissingPermission")
    fun post(context: Context, state: CriticalLowAlarmState): Delivery {
        val appContext = context.applicationContext
        val manager = appContext.getSystemService(NotificationManager::class.java)
        val notificationsEnabled = notificationsEnabled(appContext)
        val fullScreenAllowed = fullScreenAllowed(appContext)
        val dndAccessGranted = manager.isNotificationPolicyAccessGranted
        createChannel(appContext, dndAccessGranted)

        val activityIntent = Intent(appContext, CriticalLowAlarmActivity::class.java)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        val activityPendingIntent = PendingIntent.getActivity(
            appContext,
            NOTIFICATION_ID,
            activityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val valueText = state.lastValueMmolL?.let(::formatGlucose) ?: "--.-"
        val text = "报警会持续响铃和震动。打开闭环助手并确认后停止。"
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_activity)
            .setContentTitle("严重低血糖：$valueText mmol/L")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(activityPendingIntent)
            .setFullScreenIntent(activityPendingIntent, true)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setColor(ContextCompat.getColor(appContext, R.color.glucose_low_base))
            .build()

        val posted = if (!notificationsEnabled) {
            false
        } else {
            runCatching {
                NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID, notification)
            }.onFailure { error ->
                BridgeEventStore.recordDetailedThrottled(
                    context = appContext,
                    category = "glucose_alert",
                    throttleKey = "critical_low_notification_${error.javaClass.name}",
                    stage = "critical_notification",
                    outcome = "FAILED",
                    summary = "严重低血糖警告无法显示",
                    details = mapOf(
                        "errorClass" to error.javaClass.name,
                        "notificationsEnabled" to notificationsEnabled,
                        "fullScreenAllowed" to fullScreenAllowed,
                        "dndAccessGranted" to dndAccessGranted
                    ),
                    minIntervalMillis = 5 * 60_000L
                )
            }.isSuccess
        }
        return Delivery(posted, notificationsEnabled, fullScreenAllowed, dndAccessGranted)
    }

    fun cancel(context: Context) {
        NotificationManagerCompat.from(context.applicationContext).cancel(NOTIFICATION_ID)
    }

    fun notificationsEnabled(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED) &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                context.getSystemService(NotificationManager::class.java)
                    .getNotificationChannel(CHANNEL_ID)
                    ?.importance != NotificationManager.IMPORTANCE_NONE)

    fun fullScreenAllowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            NotificationManagerCompat.from(context).canUseFullScreenIntent()

    fun dndAccessGranted(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted

    private fun createChannel(context: Context, dndAccessGranted: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val alarmAudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "血糖低于 3.0 mmol/L 时显示的持续安全报警"
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            setShowBadge(true)
            setSound(null, alarmAudioAttributes)
            enableVibration(false)
            if (dndAccessGranted) setBypassDnd(true)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun formatGlucose(value: Double): String =
        String.format(Locale.getDefault(), "%.1f", value)
}
