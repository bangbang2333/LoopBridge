package com.sam.closedloop.sync

import com.sam.closedloop.data.localDiagnosticRetentionCutoff
import com.sam.closedloop.data.sanitizeLocalDiagnosticDetails

/** Only these diagnostic keys may be removed; lifecycle/recovery checkpoints are not included. */
internal object RuntimeCrashCachePolicy {
    const val AT = "last_crash_at"
    const val TYPE = "last_crash_type"
    const val MESSAGE = "last_crash_message"
    const val STACK = "last_crash_stack"
    const val STARTUP_STAGE = "last_crash_startup_stage"
    val keys = setOf(AT, TYPE, MESSAGE, STACK, STARTUP_STAGE)

    fun expiredKeys(lastCrashAt: Long, now: Long): Set<String> =
        if (lastCrashAt <= 0L || lastCrashAt < localDiagnosticRetentionCutoff(now)) keys else emptySet()

    fun stackSummary(error: Throwable): String? = sanitizedStack(
        error.stackTrace.take(8).joinToString("\n") { it.toString() }
    )

    fun sanitizedStack(stack: String?): String? = stack?.let {
        // Bound work for a legacy stack and never keep its exception/message header.
        sanitizeLocalDiagnosticDetails(mapOf("stackTrace" to it.lineSequence().take(40).joinToString("\n")))
            .get("stackTrace") as? String
    }
}
