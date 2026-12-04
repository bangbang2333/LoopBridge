package com.sam.closedloop

import android.content.Context
import android.content.Intent
import com.sam.closedloop.data.BridgeEventStore
import java.security.MessageDigest

/**
 * Starts one of the explicitly queryable source packages through its resolved front-door
 * activity. Some ColorOS builds cannot resolve a package-restricted implicit MAIN intent even
 * though PackageManager can return the concrete launcher component.
 */
internal fun Context.launchExternalPackage(packageName: String): Boolean {
    if (packageName.isBlank()) return false
    var explicitLookupFailed = false
    val explicitLaunchIntent = runCatching {
        packageManager.getLaunchIntentForPackage(packageName)
    }.onFailure { error ->
        explicitLookupFailed = true
        recordExternalPackageLaunchFailure(packageName, "EXPLICIT_LOOKUP", error)
    }.getOrNull()
    if (explicitLaunchIntent != null) {
        val explicitStarted = runCatching {
            explicitLaunchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(explicitLaunchIntent)
        }.onFailure { error ->
            recordExternalPackageLaunchFailure(packageName, "EXPLICIT_START", error)
        }.isSuccess
        if (explicitStarted) return true
    } else if (!explicitLookupFailed) {
        recordExternalPackageLaunchFailure(
            packageName = packageName,
            launchPath = "EXPLICIT_LOOKUP",
            error = null
        )
    }

    // Controlled compatibility fallback for packages or platform builds that do not expose a
    // front-door intent through PackageManager. It remains package-restricted and cannot launch
    // another app's activity.
    val fallbackIntent = Intent(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_LAUNCHER)
        .setPackage(packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return runCatching { startActivity(fallbackIntent) }
        .onFailure { error ->
            recordExternalPackageLaunchFailure(packageName, "IMPLICIT_FALLBACK", error)
        }
        .isSuccess
}

private fun Context.recordExternalPackageLaunchFailure(
    packageName: String,
    launchPath: String,
    error: Throwable?
) {
    val packageNameHash = MessageDigest.getInstance("SHA-256")
        .digest(packageName.toByteArray(Charsets.UTF_8))
        .joinToString(separator = "") { byte -> "%02x".format(byte.toInt() and 0xff) }
        .take(24)
    runCatching {
        BridgeEventStore.recordDetailedThrottled(
            context = applicationContext,
            category = "source_app",
            throttleKey = "external_package_launch_${launchPath}_$packageNameHash",
            stage = "external_package_launch",
            outcome = if (error == null) "UNRESOLVED" else "FAILED",
            summary = "动态血糖来源应用启动路径失败，准备或完成受控回退",
            details = mapOf(
                "packageNameHash" to packageNameHash,
                "launchPath" to launchPath,
                "errorClass" to (error?.javaClass?.name ?: "NONE"),
                "packageNameIncluded" to false,
                "notificationContentIncluded" to false,
                "glucoseValueIncluded" to false
            ),
            minIntervalMillis = 15 * 60_000L
        )
    }
}
