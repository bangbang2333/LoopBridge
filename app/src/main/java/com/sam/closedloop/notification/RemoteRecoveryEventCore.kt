package com.sam.closedloop.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.sam.closedloop.data.BridgeEventStore

/**
 * API 24-33 bridge-process endpoint for NotificationListenerService.requestUnbind().
 *
 * The default process persists and schedules requestRebind before sending this explicit,
 * app-private broadcast because Android may terminate :bridge during requestUnbind().
 */
open class RemoteRecoveryEventCore : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_REQUEST_UNBIND) return
        val trigger = intent.getStringExtra(EXTRA_TRIGGER) ?: "durable_coordinator"
        if (!ListenerRecoveryCoordinator.acceptsControlledUnbind(context, trigger)) {
            BridgeEventStore.recordDetailedThrottled(
                context,
                category = "listener",
                throttleKey = "stale_controlled_unbind",
                stage = "listener_controlled_unbind",
                outcome = "IGNORED_STALE",
                summary = "已忽略过期的监听解绑请求",
                details = mapOf("trigger" to trigger),
                minIntervalMillis = 5 * 60_000L
            )
            return
        }
        val requested = NotificationPipelineService.requestControlledUnbind(trigger)
        if (!requested) {
            BridgeEventStore.recordDetailed(
                context,
                category = "listener",
                stage = "listener_controlled_unbind",
                outcome = "UNAVAILABLE",
                summary = "当前没有可主动解绑的监听实例，将按计划直接请求重绑",
                details = mapOf("trigger" to trigger)
            )
        }
    }

    companion object {
        const val ACTION_REQUEST_UNBIND =
            "com.sam.closedloop.action.LISTENER_RECOVERY_REQUEST_UNBIND"
        const val EXTRA_TRIGGER = "trigger"
    }
}
