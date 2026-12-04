package com.sam.closedloop

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Process

object ProcessUtils {
    private const val BRIDGE_PROCESS_SUFFIX = ":bridge"

    fun currentProcessName(context: Context): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return Application.getProcessName()
        }
        val pid = Process.myPid()
        return (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)
            ?.runningAppProcesses
            ?.firstOrNull { it.pid == pid }
            ?.processName
    }

    fun isBridgeProcess(context: Context): Boolean =
        currentProcessName(context)?.endsWith(BRIDGE_PROCESS_SUFFIX) == true
}
