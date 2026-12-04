package com.sam.closedloop.ui.home

import kotlin.math.abs

/** Deterministic timing for ambient constellation motion without changing chart data. */
internal object TrendAmbientMotionPolicy {
    const val CYCLE_DURATION_MILLIS = 12_000L
    private const val CRUISE_PASSES_PER_CYCLE = 5f
    private const val AMBIENT_VISITORS_PER_CYCLE = 4

    enum class CelestialVisitor(val displayName: String) {
        METEOR_SHOWER("流星雨"),
        COMET("彗星"),
        ULTRAMAN("奥特曼"),
        ASTEROID("小行星"),
        RINGED_PLANET("环形行星"),
        SATELLITE("卫星"),
        PULSAR("脉冲星"),
        SUPERNOVA("超新星"),
        SPIRAL_GALAXY("旋涡星系"),
        STARSHIP("星际飞船")
    }

    data class CelestialVisitorState(
        val kind: CelestialVisitor,
        val progress: Float
    )

    fun cruisePhase(cycleProgress: Float): Float =
        (cycleProgress.coerceIn(0f, 1f) * CRUISE_PASSES_PER_CYCLE) % 1f

    fun starBoost(
        timestampMillis: Long,
        windowStartMillis: Long,
        windowEndMillis: Long,
        cruisePhase: Float
    ): Float {
        if (windowEndMillis <= windowStartMillis) return 0f
        val pointPhase = ((timestampMillis - windowStartMillis).toDouble() /
            (windowEndMillis - windowStartMillis).toDouble()).toFloat().coerceIn(0f, 1f)
        val proximity = (1f - abs(pointPhase - cruisePhase.coerceIn(0f, 1f)) / 0.06f)
            .coerceIn(0f, 1f)
        return proximity * proximity
    }

    /**
     * Picks four distinct visitors from the complete ambient pool. Four separated slots mean
     * roughly one appearance every three seconds, with no simultaneous visitors and clear rests.
     */
    fun ambientVisitors(cycleProgress: Float, cycleIndex: Int): List<CelestialVisitorState> {
        val normalized = cycleProgress.coerceIn(0f, 1f)
        val selected = CelestialVisitor.values()
            .sortedBy { kind -> sample(cycleIndex, kind.ordinal, 101) }
            .take(AMBIENT_VISITORS_PER_CYCLE)
        val baseStarts = floatArrayOf(0.08f, 0.32f, 0.56f, 0.8f)
        return selected.mapIndexedNotNull { slot, kind ->
            val start = baseStarts[slot] + (sample(cycleIndex, slot, 102) - 0.5f) * 0.07f
            val duration = 0.11f + sample(cycleIndex, slot, 103) * 0.04f
            activeProgress(normalized, start, duration)?.let { progress ->
                CelestialVisitorState(kind, progress)
            }
        }
    }

    fun sample(cycleIndex: Int, itemIndex: Int, salt: Int): Float {
        var value = cycleIndex * 1_103_515_245 + itemIndex * 12_345 + salt * 97_531
        value = value xor (value ushr 16)
        value *= 0x45D9F3B
        value = value xor (value ushr 16)
        return ((value ushr 8) and 0xFFFF) / 65_535f
    }

    private fun activeProgress(cycleProgress: Float, start: Float, duration: Float): Float? {
        val progress = (cycleProgress.coerceIn(0f, 1f) - start) / duration
        return progress.takeIf { it in 0f..1f }
    }
}
