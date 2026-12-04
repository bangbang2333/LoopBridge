package com.sam.closedloop.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Default-process owner of listener recovery steps.
 *
 * It must not run in :bridge: requestUnbind() is allowed to kill that process before the delayed
 * requestRebind() step executes.
 */
open class RecoveryStepEventCore : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ListenerRecoveryCoordinator.handle(context, intent)
    }
}
