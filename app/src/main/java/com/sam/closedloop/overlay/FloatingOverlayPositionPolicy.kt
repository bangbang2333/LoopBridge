package com.sam.closedloop.overlay

internal object FloatingOverlayPositionPolicy {
    enum class Edge { LEFT, RIGHT }

    fun edgeForRelease(x: Int, maxX: Int, snapDistance: Int): Edge? = when {
        x <= snapDistance -> Edge.LEFT
        x >= maxX - snapDistance -> Edge.RIGHT
        else -> null
    }

    fun clamp(value: Int, max: Int): Int = value.coerceIn(0, max.coerceAtLeast(0))
}
