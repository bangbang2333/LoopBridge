package com.sam.closedloop.ui.home

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

data class AdaptiveChromePalette(
    val surfaceColor: Int,
    val activeColor: Int,
    val inactiveColor: Int,
    val useDarkSystemIcons: Boolean
)

/** Generates stable app chrome from a photo region while enforcing readable tab contrast. */
object AdaptiveChromePalettePolicy {
    private const val MIN_LABEL_CONTRAST = 4.5
    private const val LIGHT_LUMINANCE_THRESHOLD = 0.42

    private val lightActiveCandidates = intArrayOf(0xFF277B5F.toInt(), 0xFF1F6C53.toInt(), 0xFF175540.toInt())
    private val lightInactiveCandidates = intArrayOf(0xFF68736F.toInt(), 0xFF59645F.toInt(), 0xFF48534F.toInt())
    private val darkActiveCandidates = intArrayOf(0xFF70D8AB.toInt(), 0xFF8BE7C0.toInt(), 0xFFB0F2D5.toInt())
    private val darkInactiveCandidates = intArrayOf(0xFFD4DEDA.toInt(), 0xFFE4ECE8.toInt(), 0xFFF2F7F4.toInt())

    fun resolve(colors: IntArray): AdaptiveChromePalette {
        if (colors.isEmpty()) return darkFallback()
        val samples = colors.map(::opaque).sortedBy(::relativeLuminance)
        val luminances = samples.map(::relativeLuminance)
        val trim = (samples.size * 0.08).roundToInt().coerceAtMost((samples.size - 1) / 2)
        val retained = samples.subList(trim, samples.size - trim)
        val sampledTone = average(retained)
        val medianLuminance = if (luminances.size % 2 == 0) {
            val upper = luminances.size / 2
            (luminances[upper - 1] + luminances[upper]) / 2.0
        } else {
            luminances[luminances.size / 2]
        }
        val meanLuminance = luminances.average()
        val lightPixelRatio = luminances.count { it >= LIGHT_LUMINANCE_THRESHOLD }.toDouble() /
            luminances.size
        val isLight = medianLuminance >= LIGHT_LUMINANCE_THRESHOLD ||
            (meanLuminance >= 0.48 && lightPixelRatio >= 0.45)

        val surface = if (isLight) {
            mix(sampledTone, 0xFFF5F8F6.toInt(), 0.66)
        } else {
            mix(sampledTone, 0xFF111923.toInt(), 0.68)
        }
        val active = pickReadable(
            if (isLight) lightActiveCandidates else darkActiveCandidates,
            surface
        )
        val inactive = pickReadable(
            if (isLight) lightInactiveCandidates else darkInactiveCandidates,
            surface
        )
        return AdaptiveChromePalette(
            surfaceColor = surface,
            activeColor = active,
            inactiveColor = inactive,
            useDarkSystemIcons = isLight
        )
    }

    fun darkFallback(): AdaptiveChromePalette = AdaptiveChromePalette(
        surfaceColor = 0xFF151B2B.toInt(),
        activeColor = 0xFF70D8AB.toInt(),
        inactiveColor = 0xFFD4DEDA.toInt(),
        useDarkSystemIcons = false
    )

    fun contrastRatio(first: Int, second: Int): Double {
        val firstLuminance = relativeLuminance(first)
        val secondLuminance = relativeLuminance(second)
        return (max(firstLuminance, secondLuminance) + 0.05) /
            (min(firstLuminance, secondLuminance) + 0.05)
    }

    private fun pickReadable(candidates: IntArray, surface: Int): Int =
        candidates.firstOrNull { contrastRatio(it, surface) >= MIN_LABEL_CONTRAST }
            ?: candidates.maxBy { contrastRatio(it, surface) }

    private fun average(colors: List<Int>): Int {
        if (colors.isEmpty()) return 0xFF111923.toInt()
        var red = 0L
        var green = 0L
        var blue = 0L
        colors.forEach { color ->
            red += red(color)
            green += green(color)
            blue += blue(color)
        }
        return argb(
            red = (red / colors.size).toInt(),
            green = (green / colors.size).toInt(),
            blue = (blue / colors.size).toInt()
        )
    }

    private fun mix(first: Int, second: Int, secondWeight: Double): Int {
        val weight = secondWeight.coerceIn(0.0, 1.0)
        return argb(
            red = (red(first) * (1.0 - weight) + red(second) * weight).roundToInt(),
            green = (green(first) * (1.0 - weight) + green(second) * weight).roundToInt(),
            blue = (blue(first) * (1.0 - weight) + blue(second) * weight).roundToInt()
        )
    }

    private fun relativeLuminance(color: Int): Double {
        fun linear(channel: Int): Double {
            val value = channel / 255.0
            return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linear(red(color)) +
            0.7152 * linear(green(color)) +
            0.0722 * linear(blue(color))
    }

    private fun opaque(color: Int): Int = color or 0xFF000000.toInt()
    private fun red(color: Int): Int = color ushr 16 and 0xFF
    private fun green(color: Int): Int = color ushr 8 and 0xFF
    private fun blue(color: Int): Int = color and 0xFF
    private fun argb(red: Int, green: Int, blue: Int): Int =
        0xFF000000.toInt() or (red.coerceIn(0, 255) shl 16) or
            (green.coerceIn(0, 255) shl 8) or blue.coerceIn(0, 255)
}
