package com.sam.closedloop.sync

import android.app.ApplicationExitInfo

/** Adds operational meaning to Android's historical process-exit records without dropping any. */
object ProcessExitImpactPolicy {
    private const val CACHED_IMPORTANCE = 400
    private const val FOREGROUND_SERVICE_IMPORTANCE = 125

    enum class ProcessRole {
        MAIN,
        BRIDGE,
        OTHER
    }

    enum class Impact {
        CACHED_PROCESS_RECLAIM,
        CORE_FOREGROUND_PROCESS_EXIT,
        CORE_PROCESS_EXIT,
        FORCE_STOP,
        CRASH_OR_ANR,
        MEMORY_PRESSURE_EXIT,
        OTHER_PROCESS_EXIT
    }

    data class Assessment(
        val processRole: ProcessRole,
        val impact: Impact,
        val requiresAttention: Boolean,
        val summary: String
    )

    fun assess(
        appPackage: String,
        processName: String?,
        reason: Int,
        importance: Int,
        description: String?
    ): Assessment {
        val role = when (processName) {
            appPackage -> ProcessRole.MAIN
            "$appPackage:bridge" -> ProcessRole.BRIDGE
            else -> ProcessRole.OTHER
        }
        val normalizedDescription = description.orEmpty().lowercase()
        val forceStop = reason == ApplicationExitInfo.REASON_USER_REQUESTED ||
            reason == ApplicationExitInfo.REASON_USER_STOPPED ||
            listOf("force stop", "swipeup", "stop by app").any(normalizedDescription::contains)
        val crashOrAnr = reason == ApplicationExitInfo.REASON_CRASH ||
            reason == ApplicationExitInfo.REASON_CRASH_NATIVE ||
            reason == ApplicationExitInfo.REASON_ANR ||
            reason == ApplicationExitInfo.REASON_INITIALIZATION_FAILURE

        return when {
            crashOrAnr -> Assessment(
                role,
                Impact.CRASH_OR_ANR,
                requiresAttention = true,
                summary = "检测到闭环助手进程崩溃或无响应退出"
            )
            forceStop -> Assessment(
                role,
                Impact.FORCE_STOP,
                requiresAttention = true,
                summary = "检测到闭环助手被用户或系统清理停止"
            )
            role == ProcessRole.BRIDGE && importance <= FOREGROUND_SERVICE_IMPORTANCE ->
                Assessment(
                    role,
                    Impact.CORE_FOREGROUND_PROCESS_EXIT,
                    requiresAttention = true,
                    summary = "检测到闭环助手前台桥接进程退出"
                )
            role == ProcessRole.BRIDGE -> Assessment(
                role,
                Impact.CORE_PROCESS_EXIT,
                requiresAttention = true,
                summary = "检测到闭环助手桥接进程退出"
            )
            importance >= CACHED_IMPORTANCE -> Assessment(
                role,
                Impact.CACHED_PROCESS_RECLAIM,
                requiresAttention = false,
                summary = "检测到缓存进程被系统回收，不代表血糖桥接中断"
            )
            reason == ApplicationExitInfo.REASON_LOW_MEMORY -> Assessment(
                role,
                Impact.MEMORY_PRESSURE_EXIT,
                requiresAttention = true,
                summary = "检测到非缓存进程因内存压力退出"
            )
            else -> Assessment(
                role,
                Impact.OTHER_PROCESS_EXIT,
                requiresAttention = false,
                summary = "检测到闭环助手历史进程退出"
            )
        }
    }
}
