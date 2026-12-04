package com.sam.closedloop.notification

/** Bounds cross-process recovery signals; a rejected request never consumes a later retry. */
internal class SourceRecoveryHandoff(private val minimumIntervalMillis: Long = 30_000L) {
    enum class Outcome { REQUESTED, THROTTLED, FAILED }

    private var lastSourcePackage: String? = null
    private var lastRequestedElapsed: Long? = null

    @Synchronized
    fun request(sourcePackage: String, nowElapsed: Long, dispatch: () -> Boolean): Outcome {
        val previous = lastRequestedElapsed
        if (lastSourcePackage == sourcePackage && previous != null &&
            nowElapsed >= previous && nowElapsed - previous < minimumIntervalMillis
        ) return Outcome.THROTTLED
        if (!dispatch()) return Outcome.FAILED
        lastSourcePackage = sourcePackage
        lastRequestedElapsed = nowElapsed
        return Outcome.REQUESTED
    }
}
