package com.sam.closedloop.notification

import android.content.Context
import androidx.core.content.edit
import com.sam.closedloop.AppVersion

/**
 * Detects an in-place APK replacement even when an OEM delays or drops MY_PACKAGE_REPLACED.
 *
 * BUILD_ID includes the source fingerprint, so reinstalling a changed APK with the same
 * versionCode is still recognized. The marker is consumed only by the default process.
 */
object AppBuildRecoveryMarker {
    private const val PREFS = "app_build_recovery"
    private const val KEY_LAST_BUILD_ID = "last_build_id"
    private const val INSTALL_TIME_TOLERANCE_MILLIS = 1_000L

    data class Result(
        val currentBuildId: String,
        val previousBuildId: String?,
        val updatedInPlace: Boolean
    )

    fun consume(context: Context): Result {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val previousBuildId = prefs.getString(KEY_LAST_BUILD_ID, null)
        val currentBuildId = AppVersion.buildId(appContext)
        val packageInfo = runCatching {
            appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        }.getOrNull()
        val updatedInPlace = isUpdatedInPlace(
            previousBuildId = previousBuildId,
            currentBuildId = currentBuildId,
            firstInstallTime = packageInfo?.firstInstallTime ?: 0L,
            lastUpdateTime = packageInfo?.lastUpdateTime ?: 0L
        )
        prefs.edit(commit = true) {
            putString(KEY_LAST_BUILD_ID, currentBuildId)
        }
        return Result(
            currentBuildId = currentBuildId,
            previousBuildId = previousBuildId,
            updatedInPlace = updatedInPlace
        )
    }

    internal fun isUpdatedInPlace(
        previousBuildId: String?,
        currentBuildId: String,
        firstInstallTime: Long,
        lastUpdateTime: Long
    ): Boolean {
        if (!previousBuildId.isNullOrBlank()) return previousBuildId != currentBuildId
        return firstInstallTime > 0L &&
            lastUpdateTime - firstInstallTime > INSTALL_TIME_TOLERANCE_MILLIS
    }
}
