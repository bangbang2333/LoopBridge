package com.sam.closedloop.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Internal bridge-process control only. Formal server restrictions never clear a local alarm;
 * only the user's explicit acknowledgement or a local settings change can mutate alarm state.
 */
open class AlertEventCore : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_CONFIG_CHANGED) {
            GlucoseAlertManager.stopAlarmForConfigChange(context)
            GlucoseDataLossAlertManager.onConfigChanged(
                context,
                previouslyEnabled = intent.getBooleanExtra(
                    EXTRA_DATA_LOSS_ALERT_PREVIOUSLY_ENABLED,
                    false
                )
            )
        } else if (intent.action == ACTION_FOREGROUND_ACKNOWLEDGED) {
            GlucoseAlertManager.stopAlarmForForegroundAcknowledgement(context)
        } else if (intent.action == ACTION_CRITICAL_LOW_ACKNOWLEDGED) {
            GlucoseAlertManager.acknowledgeCriticalLowAlarm(context)
        }
    }

    companion object {
        const val ACTION_CONFIG_CHANGED = "com.sam.closedloop.action.GLUCOSE_ALERT_CONFIG_CHANGED"
        const val EXTRA_DATA_LOSS_ALERT_PREVIOUSLY_ENABLED =
            "data_loss_alert_previously_enabled"
        const val ACTION_FOREGROUND_ACKNOWLEDGED =
            "com.sam.closedloop.action.GLUCOSE_ALERT_FOREGROUND_ACKNOWLEDGED"
        const val ACTION_CRITICAL_LOW_ACKNOWLEDGED =
            "com.sam.closedloop.action.CRITICAL_LOW_ALARM_ACKNOWLEDGED"
    }
}
