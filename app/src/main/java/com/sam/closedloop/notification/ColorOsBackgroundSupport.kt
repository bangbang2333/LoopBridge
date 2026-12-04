package com.sam.closedloop.notification

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings

/** OEM listener recovery plus ColorOS-specific settings routing. */
object ColorOsBackgroundSupport {
    @Suppress("UNUSED_PARAMETER")
    fun isAffectedDevice(context: Context): Boolean =
        isColorOsVendor(Build.MANUFACTURER, Build.BRAND)

    @Suppress("UNUSED_PARAMETER")
    fun isListenerRecoveryAffectedDevice(context: Context): Boolean =
        isListenerRecoveryAffectedVendor(Build.MANUFACTURER, Build.BRAND)

    private fun isColorOsVendor(manufacturer: String, brand: String): Boolean {
        val vendor = "$manufacturer $brand".lowercase()
        // Android 11 package visibility can hide com.oplus.battery even on genuine ColorOS.
        return vendor.contains("oppo") || vendor.contains("oneplus")
    }

    internal fun isListenerRecoveryAffectedVendor(
        manufacturer: String,
        brand: String
    ): Boolean {
        val vendor = "$manufacturer $brand".lowercase()
        // Manufacturer/brand is stable system information and does not require package queries.
        // Both ColorOS and OriginOS can keep permission while ignoring requestRebind().
        return vendor.contains("oppo") ||
            vendor.contains("oneplus") ||
            vendor.contains("vivo") ||
            vendor.contains("iqoo")
    }

    fun refreshListenerComponent(context: Context, component: ComponentName): Boolean {
        val packageManager = context.packageManager
        var disabled = false
        return runCatching {
            packageManager.setComponentEnabledSetting(
                component,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
            disabled = true
            packageManager.setComponentEnabledSetting(
                component,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            disabled = false
            true
        }.getOrElse {
            // A partial toggle must never leave the glucose listener disabled.
            if (disabled) {
                runCatching {
                    packageManager.setComponentEnabledSetting(
                        component,
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        PackageManager.DONT_KILL_APP
                    )
                }
            }
            false
        }
    }

    fun openAutoStartSettings(activity: Activity): Boolean {
        val candidates = listOf(
            Intent("com.oplus.battery.permission.startup.StartupAppListActivity"),
            Intent(Settings.ACTION_APPLICATION_SETTINGS)
        )
        return candidates.any { intent ->
            intent.resolveActivity(activity.packageManager) != null &&
                runCatching {
                    activity.startActivity(intent)
                    true
                }.getOrDefault(false)
        }
    }
}
