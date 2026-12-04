package com.sam.closedloop.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.sam.closedloop.data.BridgeEventStore
import com.sam.closedloop.data.GlucoseSourceStore

/** Runs in :bridge so a UI source switch can trigger an immediate active-notification scan. */
open class SourceEventCore : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val source = GlucoseSourceStore.selected(context)
        val reason = intent?.getStringExtra(EXTRA_REASON) ?: REASON_SOURCE_CHANGED
        val cadenceWatchdog = reason == REASON_CADENCE_WATCHDOG
        BridgeEventStore.recordDetailed(
            context,
            category = "source",
            stage = if (reason == REASON_SOURCE_CHANGED) "selection_changed" else "source_refresh_requested",
            outcome = "APPLIED",
            summary = when {
                reason == REASON_SOURCE_CHANGED -> "已切换动态血糖来源：${source.name}"
                cadenceWatchdog -> "N4203"
                else -> "已请求重新扫描${source.name}通知"
            },
            details = if (cadenceWatchdog) {
                mapOf("reason" to reason)
            } else {
                mapOf(
                    "sourceId" to source.id,
                    "sourcePackage" to source.packageName,
                    "reason" to reason
                )
            }
        )
        if (reason == REASON_SOURCE_CHANGED) {
            GlucoseAlertManager.resetForSourceChange(context)
            GlucoseDataLossAlertManager.resetForSourceChange(context)
            AssistantNotificationManager.clearNoDataProblem(context)
            // A listener can already be connected before the first explicit source selection.
            // Arm the source watchdog now; do not wait for a reconnect or first valid reading.
            BridgeCadenceRecoveryAlarm.restoreAfterListenerConnected(context)
        }
        val refreshed = NotificationPipelineService.requestSelectedSourceRefresh(reason)
        if (!refreshed && !RuntimeService.requestForegroundRefresh(context, reason)) {
            RuntimeService.start(context, reason)
        }
        AssistantPersistentStatusNotification.refreshFromWatchdog(context, reason)
    }

    companion object {
        const val EXTRA_REASON = "reason"
        const val REASON_SOURCE_CHANGED = "source_changed"
        const val REASON_HEALTH_CHECK = "health_check_source_rescan"
        const val REASON_CADENCE_WATCHDOG = "cadence_watchdog_source_rescan"
    }
}
