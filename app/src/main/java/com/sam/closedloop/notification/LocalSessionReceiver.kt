package com.sam.closedloop.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Reopens the notification session in its owning process after local consent is accepted. */
class LocalSessionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        NotificationPipelineService.restoreLocalSession(context, "privacy_accepted")
    }
}
