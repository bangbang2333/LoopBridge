package com.sam.closedloop.notification

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Receives only system lifecycle broadcasts declared in the manifest. */
open class RecoveryEventCore : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == BridgeCadenceRecoveryAlarm.ACTION_CADENCE_RECOVERY_ALARM) {
            BridgeCadenceRecoveryAlarm.onAlarm(context, intent)
            return
        }
        if (intent.action == BridgeRecoveryScheduler.ACTION_RECOVERY_ALARM) {
            BridgeRecoveryScheduler.onRecoveryAlarm(context, backup = false)
            return
        }
        if (intent.action == BridgeRecoveryScheduler.ACTION_RECOVERY_BACKUP_ALARM) {
            BridgeRecoveryScheduler.onRecoveryAlarm(context, backup = true)
            return
        }
        val reason = when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> "boot_completed"
            Intent.ACTION_USER_UNLOCKED -> "user_unlocked"
            Intent.ACTION_MY_PACKAGE_REPLACED -> "package_replaced"
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED ->
                "exact_alarm_permission_granted"
            else -> "system_broadcast"
        }
        BridgeRecoveryScheduler.restoreIfConsented(context, reason)
    }
}
