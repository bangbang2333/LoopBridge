package com.sam.closedloop.overlay

import kotlin.math.roundToInt
import kotlin.math.sin

internal object FloatingOverlayMotionPolicy {
    const val EDGE_HIDE_DURATION_MS = 440L
    const val EDGE_EXPAND_DURATION_MS = 300L
    const val DRAG_SETTLE_DURATION_MS = 110L
    private const val DRAG_FOLLOW_RATIO = 0.82f
    private const val EDGE_ARRIVAL_FRACTION = 0.48f
    private const val EDGE_REBOUND_FRACTION = 0.64f
    private const val EDGE_SETTLE_FRACTION = 0.76f
    private const val COLLAPSE_START_FRACTION = EDGE_SETTLE_FRACTION

    fun follow(current: Int, target: Int): Int {
        if (current == target) return target
        val next = current + ((target - current) * DRAG_FOLLOW_RATIO).roundToInt()
        return if (next == current) target else next
    }

    /**
     * 0..1 moves toward the edge; 1..2 is the short inward rebound.
     */
    fun edgeSnapProgress(fraction: Float): Float {
        val value = fraction.coerceIn(0f, 1f)
        return when {
            value <= EDGE_ARRIVAL_FRACTION ->
                easeOutCubic(value / EDGE_ARRIVAL_FRACTION)
            value <= EDGE_REBOUND_FRACTION ->
                1f + easeInOut((value - EDGE_ARRIVAL_FRACTION) /
                    (EDGE_REBOUND_FRACTION - EDGE_ARRIVAL_FRACTION))
            value <= EDGE_SETTLE_FRACTION ->
                2f - easeOutCubic((value - EDGE_REBOUND_FRACTION) /
                    (EDGE_SETTLE_FRACTION - EDGE_REBOUND_FRACTION))
            else -> 1f
        }
    }

    fun collapseProgress(fraction: Float): Float {
        val value = fraction.coerceIn(0f, 1f)
        if (value <= COLLAPSE_START_FRACTION) return 0f
        return easeOutCubic((value - COLLAPSE_START_FRACTION) /
            (1f - COLLAPSE_START_FRACTION))
    }

    fun expandProgress(fraction: Float): Float = easeOutCubic(fraction.coerceIn(0f, 1f))

    fun elasticScale(fraction: Float): Float =
        1f - 0.055f * sin(Math.PI.toFloat() * fraction.coerceIn(0f, 1f))

    fun expandScale(fraction: Float): Float {
        val value = fraction.coerceIn(0f, 1f)
        return 1f + 0.06f * sin(Math.PI.toFloat() * value) * (1f - value * 0.35f)
    }

    private fun easeOutCubic(value: Float): Float {
        val inverse = 1f - value.coerceIn(0f, 1f)
        return 1f - inverse * inverse * inverse
    }

    private fun easeInOut(value: Float): Float {
        val clamped = value.coerceIn(0f, 1f)
        return clamped * clamped * (3f - 2f * clamped)
    }
}
