package com.sam.closedloop

import android.content.Context
import android.os.Build

/**
 * Reads the installed package identity at runtime.
 *
 * Kotlin can inline BuildConfig version constants into previously compiled classes during an
 * incremental release build. The package manifest and this runtime snapshot remain authoritative.
 */
object AppVersion {
    data class Snapshot(
        val name: String,
        val code: Long,
        val buildId: String
    )

    @Volatile
    private var cached: Snapshot? = null

    fun snapshot(context: Context): Snapshot = cached ?: synchronized(this) {
        cached ?: load(context.applicationContext).also { cached = it }
    }

    fun name(context: Context): String = snapshot(context).name

    fun code(context: Context): Long = snapshot(context).code

    fun buildId(context: Context): String = snapshot(context).buildId

    @Suppress("DEPRECATION")
    private fun load(context: Context): Snapshot {
        val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageInfo.longVersionCode
        } else {
            packageInfo.versionCode.toLong()
        }
        return Snapshot(
            name = packageInfo.versionName?.takeIf(String::isNotBlank) ?: "未知",
            code = versionCode,
            buildId = context.getString(R.string.loopbridge_build_id)
        )
    }
}
