package com.sam.closedloop.ui.home

/** Visual-only grouping. Every confirmed event remains stored independently. */
object TrendUserEventClusterPolicy {
    data class PositionedEvent(val index: Int, val x: Float)

    fun cluster(events: List<PositionedEvent>, maximumGap: Float): List<List<Int>> {
        if (events.isEmpty()) return emptyList()
        val sorted = events.sortedBy { it.x }
        val groups = mutableListOf<MutableList<Int>>()
        var previousX = Float.NEGATIVE_INFINITY
        sorted.forEach { event ->
            if (groups.isEmpty() || event.x - previousX > maximumGap) {
                groups += mutableListOf(event.index)
            } else {
                groups.last() += event.index
            }
            previousX = event.x
        }
        return groups.map(MutableList<Int>::toList)
    }
}
