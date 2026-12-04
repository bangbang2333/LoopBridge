package com.sam.closedloop.notification

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.text.TextUtils

fun isNotificationListenerEnabled(context: Context): Boolean {
    val component = android.content.ComponentName(
        context,
        GlucoseNotificationListenerService::class.java
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && context
            .getSystemService(android.app.NotificationManager::class.java)
            ?.isNotificationListenerAccessGranted(component) == true
    ) return true
    // 部分厂商系统在刚从设置页返回时，NotificationManager 的结果会延迟刷新；
    // 此时回退读取系统已启用服务列表，避免引导页误判为未开启。
    val flat = Settings.Secure.getString(
        context.contentResolver,
        "enabled_notification_listeners"
    ) ?: return false
    val serviceName = component.flattenToString()
    return flat.split(":").any { TextUtils.equals(it, serviceName) }
}
