package com.sam.closedloop.permission

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import com.sam.closedloop.notification.ColorOsBackgroundSupport

internal object SourceAppAccessSettings {
    fun backgroundPopupCandidates(context: Context): List<Intent> = buildList {
        if (ColorOsBackgroundSupport.isAffectedDevice(context)) {
            // Verified in the Android 16 settings manifest: these are exported routes gated by
            // the normal LAUNCH_FOR_EXPORT permission. The popup child itself is NOT exported.
            // This opens settings only; it cannot grant the underlying permission.
            add(Intent("oplus.intent.action.settings.APP_SPECIAL_ACCESS_SETTINGS",
                Uri.parse("package:${context.packageName}")).setPackage("com.android.settings"))
            add(Intent("oplus.intent.action.settings.SPECIAL_ACCESS_SETTINGS")
                .setPackage("com.android.settings"))
        }
        add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")))
        add(Intent(Settings.ACTION_SETTINGS))
    }

    fun overlayCandidates(context: Context): List<Intent> = listOf(
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
    )
}
