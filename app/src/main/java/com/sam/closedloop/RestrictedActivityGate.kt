package com.sam.closedloop

import android.app.Activity
import android.content.Intent
import com.sam.closedloop.data.PrivacyConsentStore

fun redirectIfFormallyRestricted(activity: Activity): Boolean {
    if (PrivacyConsentStore.isAccepted(activity)) return false
    activity.startActivity(Intent(activity, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK))
    activity.finish()
    return true
}
