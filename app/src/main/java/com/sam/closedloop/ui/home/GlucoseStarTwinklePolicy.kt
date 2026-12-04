package com.sam.closedloop.ui.home

import kotlin.math.max
import kotlin.math.sin

/** Produces stable, desynchronised night-sky twinkle without changing data coordinates. */
internal object GlucoseStarTwinklePolicy {
    data class State(
        val brightness: Float,
        val flash: Float,
        val scale: Float
    )

    fun state(cycleProgress: Float, stableSeed: Long, selected: Boolean): State {
        val seed = Math.floorMod(stableSeed, 997L)
        val phase = seed / 997f
        val cycles = 4 + (seed % 4L).toInt()
        val angle = (cycleProgress.coerceIn(0f, 1f) * cycles + phase) * TWO_PI
        val wave = 0.5f + 0.5f * sin(angle)
        val flashWave = max(0f, sin(angle + 0.34f * TWO_PI))
        val flash = flashWave * flashWave * flashWave * flashWave
        return if (selected) {
            State(
                brightness = 0.94f + wave * 0.06f,
                flash = 0.72f + flash * 0.28f,
                scale = 1.12f + wave * 0.08f
            )
        } else {
            State(
                brightness = 0.4f + wave * 0.36f + flash * 0.08f,
                flash = flash,
                scale = 0.9f + wave * 0.14f
            )
        }
    }

    private const val TWO_PI = (Math.PI * 2.0).toFloat()
}
