package com.sam.closedloop.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Cross-process entry point for status-only refreshes.
 *
 * Android hosts this receiver in :bridge. It deliberately does not rescan or reparse the
 * selected glucose notification, so UI and watchdog refresh requests cannot change canonical
 * glucose, calibration, AAPS delivery, or alert state.
 */
class PersistentStatusRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        AssistantPersistentStatusNotification.refreshFromWatchdog(
            context,
            intent?.getStringExtra(EXTRA_TRIGGER) ?: DEFAULT_TRIGGER
        )
    }

    companion object {
        private const val EXTRA_TRIGGER = "trigger"
        private const val DEFAULT_TRIGGER = "status_refresh_receiver"

        fun request(context: Context, trigger: String) {
            val appContext = context.applicationContext
            appContext.sendBroadcast(
                Intent(appContext, PersistentStatusRefreshReceiver::class.java)
                    .putExtra(EXTRA_TRIGGER, trigger)
            )
        }
    }
}
