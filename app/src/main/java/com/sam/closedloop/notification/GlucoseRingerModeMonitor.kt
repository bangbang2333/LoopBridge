package com.sam.closedloop.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.core.content.ContextCompat

/** Stops an active alarm immediately if the user switches the phone to silent or vibrate. */
object GlucoseRingerModeMonitor {
    @Volatile
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            if (intent?.action == AudioManager.RINGER_MODE_CHANGED_ACTION) {
                GlucoseAlertManager.onRingerModeChanged(context)
            }
        }
    }

    @Synchronized
    fun register(context: Context) {
        if (registered) return
        ContextCompat.registerReceiver(
            context.applicationContext,
            receiver,
            IntentFilter(AudioManager.RINGER_MODE_CHANGED_ACTION),
            ContextCompat.RECEIVER_EXPORTED
        )
        registered = true
    }
}
