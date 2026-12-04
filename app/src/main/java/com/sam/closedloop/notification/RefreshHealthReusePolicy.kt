package com.sam.closedloop.notification

/** Reuse only within one refresh; a concurrent new reading or expiry needs a new assessment. */
internal fun canReuseRefreshHealth(
    sampledSource: String,
    currentSource: String,
    sampledMeasuredAt: Long,
    sampledFresh: Boolean,
    currentRealtimeMeasuredAt: Long?
): Boolean = sampledSource == currentSource && if (currentRealtimeMeasuredAt != null) {
    sampledMeasuredAt == currentRealtimeMeasuredAt
} else {
    !sampledFresh
}
