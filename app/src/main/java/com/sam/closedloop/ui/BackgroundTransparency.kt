package com.sam.closedloop.ui

import kotlin.math.roundToInt

/** User-facing background transparency: 0 is solid and 100 is fully transparent. */
internal object BackgroundTransparency {
    const val DEFAULT_PERCENT = 0
    const val MIN_PERCENT = 0
    const val MAX_PERCENT = 100

    fun clamp(percent: Int): Int = percent.coerceIn(MIN_PERCENT, MAX_PERCENT)

    fun opacityAlpha(percent: Int): Int =
        (255f * (MAX_PERCENT - clamp(percent)) / MAX_PERCENT).roundToInt()

    fun scaleAlpha(alpha: Int, percent: Int): Int =
        (alpha.coerceIn(0, 255) * opacityAlpha(percent) / 255f).roundToInt()
}
