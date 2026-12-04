package com.sam.closedloop.permission

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationManagerCompat
import com.sam.closedloop.data.BridgeEventStore

object AppPermissionState {
    enum class MediaAccess {
        FULL,
        PARTIAL,
        DENIED
    }

    fun mediaRequestPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES
        )
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    fun hasFullImageAccess(context: Context): Boolean = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) ==
                PackageManager.PERMISSION_GRANTED
        else -> ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun hasFullMediaAccess(context: Context): Boolean =
        hasFullImageAccess(context)

    fun hasSelectedMediaAccess(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            ) == PackageManager.PERMISSION_GRANTED

    fun mediaAccess(context: Context): MediaAccess = when {
        hasFullMediaAccess(context) -> MediaAccess.FULL
        hasFullImageAccess(context) || hasSelectedMediaAccess(context) ->
            MediaAccess.PARTIAL
        else -> MediaAccess.DENIED
    }

    fun canOpenMediaPicker(access: MediaAccess): Boolean = access != MediaAccess.DENIED

    fun ignoringBatteryOptimizations(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
            context.getSystemService(PowerManager::class.java)
                .isIgnoringBatteryOptimizations(context.packageName)

    fun exactAlarmAllowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun fullScreenIntentAllowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            NotificationManagerCompat.from(context).canUseFullScreenIntent()

    fun notificationPolicyAccessGranted(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted

    fun promotedNotificationsAllowed(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 36 && runCatching {
            promotedNotificationsAllowedApi36(context)
        }.getOrDefault(false)

    @RequiresApi(36)
    private fun promotedNotificationsAllowedApi36(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java)
            .canPostPromotedNotifications()
}

object PermissionDiagnostics {
    fun record(
        context: Context,
        permission: String,
        stage: String,
        outcome: String,
        source: String,
        beforeState: String? = null,
        afterState: String? = null,
        extra: Map<String, Any?> = emptyMap()
    ) {
        BridgeEventStore.recordDetailed(
            context = context.applicationContext,
            category = "permission",
            stage = stage,
            outcome = outcome,
            summary = permissionSummary(permission, stage, outcome),
            details = linkedMapOf<String, Any?>(
                "permission" to permission,
                "source" to source,
                "beforeState" to beforeState,
                "afterState" to afterState
            ).apply { putAll(extra) }
        )
    }

    private fun permissionSummary(permission: String, stage: String, outcome: String): String {
        val label = when (permission) {
            "BATTERY_OPTIMIZATION" -> "忽略电池优化"
            "EXACT_ALARM" -> "闹钟和提醒"
            "FULL_SCREEN_INTENT" -> "锁屏显示紧急报警"
            "NOTIFICATION_POLICY" -> "勿扰模式下响铃"
            "PROMOTED_NOTIFICATIONS" -> "顶部实时状态"
            "FULL_IMAGE_ACCESS" -> "完整图片访问"
            else -> permission
        }
        val action = when (stage) {
            "request_started" -> "已发起设置"
            "settings_opened" -> "已打开系统设置"
            "return_checked" -> "返回应用后已复检"
            "request_result" -> "申请结果已返回"
            "already_granted" -> "已授权，无需再次申请"
            "continue_blocked" -> "未授权，已阻止继续"
            else -> "状态已记录"
        }
        return "$label：$action（$outcome）"
    }
}
