package com.sam.closedloop.notification

/** Monotonic latest-reading policy shared by storage and its regression tests. */
object GlucoseLatestPolicy {
    enum class Decision { SAVE_NEWER, UPDATE_SAME_MEASUREMENT, REJECT_OLDER }

    fun decide(existingMeasuredAt: Long?, incomingMeasuredAt: Long): Decision = when {
        existingMeasuredAt == null || incomingMeasuredAt > existingMeasuredAt -> Decision.SAVE_NEWER
        incomingMeasuredAt == existingMeasuredAt -> Decision.UPDATE_SAME_MEASUREMENT
        else -> Decision.REJECT_OLDER
    }
}
