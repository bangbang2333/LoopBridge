package com.sam.closedloop.ui.home

/** Keeps every timeline layer on a window whose right edge is the real current time. */
object TrendTimelineWindowPolicy {
    fun currentEndMillis(nowMillis: Long): Long = nowMillis
}
