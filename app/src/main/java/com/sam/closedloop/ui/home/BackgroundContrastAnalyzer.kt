package com.sam.closedloop.ui.home

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import kotlin.math.max
import kotlin.math.min

enum class GlucoseContrastFamily { STRUCTURAL, NORMAL, LOW, HIGH, VERY_HIGH }

enum class PhotoContrastPalette { LEGACY, LOCAL_POLARITY }

data class PhotoContrastStyle(
    val foreground: Int,
    val outline: Int,
    val score: Double
)

data class PhotoTextOutline(
    val radiusDp: Float,
    val alpha: Int
)

/** Keeps high-contrast text crisp and reserves a very thin halo for difficult photo regions. */
object PhotoTextOutlinePolicy {
    fun resolve(style: PhotoContrastStyle, requestedRadiusDp: Float): PhotoTextOutline = when {
        style.score >= 4.8 -> PhotoTextOutline(radiusDp = 0f, alpha = 0)
        style.score >= 3.6 -> PhotoTextOutline(
            radiusDp = min(requestedRadiusDp, 0.28f),
            alpha = 96
        )
        else -> PhotoTextOutline(
            radiusDp = min(requestedRadiusDp, 0.42f),
            alpha = 128
        )
    }
}

class PhotoContrastProfile internal constructor(
    private val styles: Map<GlucoseContrastFamily, PhotoContrastStyle>,
    private val samples: BackgroundSamples,
    val sampledPixelCount: Int,
    val analysisMillis: Long
) {
    fun styleFor(family: GlucoseContrastFamily): PhotoContrastStyle =
        styles.getValue(family)

    fun styleFor(
        family: GlucoseContrastFamily,
        palette: PhotoContrastPalette
    ): PhotoContrastStyle = if (palette == PhotoContrastPalette.LEGACY) {
        styleFor(family)
    } else {
        BackgroundContrastAnalyzer.selectStyle(family, samples.colors, palette)
    }

    fun styleFor(family: GlucoseContrastFamily, regions: List<RectF>): PhotoContrastStyle {
        return styleFor(family, regions, PhotoContrastPalette.LEGACY)
    }

    fun styleFor(
        family: GlucoseContrastFamily,
        regions: List<RectF>,
        palette: PhotoContrastPalette
    ): PhotoContrastStyle {
        if (regions.isEmpty()) return styleFor(family, palette)
        val regionalColors = samples.colorsIn(regions)
        return if (regionalColors.size >= 24) {
            BackgroundContrastAnalyzer.selectStyle(family, regionalColors, palette)
        } else if (samples.regionIsMatte(regions)) {
            BackgroundContrastAnalyzer.selectStyle(family, intArrayOf(Color.BLACK), palette)
        } else {
            styleFor(family, palette)
        }
    }
}

internal data class BackgroundSamples(
    val colors: IntArray,
    val normalizedX: FloatArray,
    val normalizedY: FloatArray,
    val contentBounds: RectF
) {
    fun colorsIn(regions: List<RectF>): IntArray {
        val selected = ArrayList<Int>()
        colors.indices.forEach { index ->
            if (regions.any { it.contains(normalizedX[index], normalizedY[index]) }) {
                selected += colors[index]
            }
        }
        return selected.toIntArray()
    }

    fun regionIsMatte(regions: List<RectF>): Boolean = regions.all { region ->
        !RectF.intersects(contentBounds, region)
    }
}

/** Chooses one coherent, non-white foreground/outline pair for each glucose state. */
object BackgroundContrastAnalyzer {
    internal data class Candidate(val foreground: Int, val outline: Int)

    private val legacyCandidates = mapOf(
        GlucoseContrastFamily.NORMAL to listOf(
            Candidate(Color.parseColor("#73C2A4"), Color.parseColor("#20372E")),
            Candidate(Color.parseColor("#315E4E"), Color.parseColor("#172B24")),
            Candidate(Color.parseColor("#9DB45C"), Color.parseColor("#25301F"))
        ),
        GlucoseContrastFamily.LOW to listOf(
            Candidate(Color.parseColor("#F07878"), Color.parseColor("#2A1518")),
            Candidate(Color.parseColor("#842A35"), Color.parseColor("#2A1518")),
            Candidate(Color.parseColor("#C94D5A"), Color.parseColor("#251417"))
        ),
        GlucoseContrastFamily.HIGH to listOf(
            Candidate(Color.parseColor("#F0B44C"), Color.parseColor("#2B2013")),
            Candidate(Color.parseColor("#8A5417"), Color.parseColor("#2B2013")),
            Candidate(Color.parseColor("#D78932"), Color.parseColor("#261B12"))
        ),
        GlucoseContrastFamily.VERY_HIGH to listOf(
            Candidate(Color.parseColor("#E66D89"), Color.parseColor("#2B151D")),
            Candidate(Color.parseColor("#7C2348"), Color.parseColor("#2B151D")),
            Candidate(Color.parseColor("#B83D68"), Color.parseColor("#28141D"))
        )
    )

    /**
     * V2 keeps a stable visual language while adding a true light/dark pole for every role.
     * Structural copy is neutral; glucose values keep their medical state hue.
     */
    private val localPolarityCandidates = mapOf(
        GlucoseContrastFamily.STRUCTURAL to listOf(
            Candidate(Color.parseColor("#17352D"), Color.parseColor("#F1FFF9")),
            Candidate(Color.parseColor("#E9FFF6"), Color.parseColor("#10261F"))
        ),
        GlucoseContrastFamily.NORMAL to listOf(
            Candidate(Color.parseColor("#1B5A46"), Color.parseColor("#E8FFF5")),
            Candidate(Color.parseColor("#9DE8CB"), Color.parseColor("#123A2E"))
        ),
        GlucoseContrastFamily.LOW to listOf(
            Candidate(Color.parseColor("#7A1F2B"), Color.parseColor("#FFF0F2")),
            Candidate(Color.parseColor("#FFADB7"), Color.parseColor("#451019"))
        ),
        GlucoseContrastFamily.HIGH to listOf(
            Candidate(Color.parseColor("#744406"), Color.parseColor("#FFF4D6")),
            Candidate(Color.parseColor("#FFD27A"), Color.parseColor("#3A2509"))
        ),
        GlucoseContrastFamily.VERY_HIGH to listOf(
            Candidate(Color.parseColor("#72153C"), Color.parseColor("#FFF0F6")),
            Candidate(Color.parseColor("#FFA0BE"), Color.parseColor("#451126"))
        )
    )

    fun analyze(bitmap: Bitmap): PhotoContrastProfile {
        val startedAt = System.nanoTime()
        val samples = sample(bitmap)
        val styles = legacyCandidates.mapValues { (_, familyCandidates) ->
            familyCandidates
                .map { candidate ->
                    PhotoContrastStyle(candidate.foreground, candidate.outline, score(candidate, samples.colors))
                }
                .maxBy { it.score }
        }
        return PhotoContrastProfile(
            styles = styles,
            samples = samples,
            sampledPixelCount = samples.colors.size,
            analysisMillis = (System.nanoTime() - startedAt) / 1_000_000L
        )
    }

    fun contentBounds(bitmap: Bitmap): RectF = detectContentBounds(bitmap)

    internal fun selectStyle(family: GlucoseContrastFamily, backgrounds: IntArray): PhotoContrastStyle =
        selectStyle(family, backgrounds, PhotoContrastPalette.LEGACY)

    internal fun selectStyle(
        family: GlucoseContrastFamily,
        backgrounds: IntArray,
        palette: PhotoContrastPalette
    ): PhotoContrastStyle = candidatesFor(family, palette)
            .map { PhotoContrastStyle(it.foreground, it.outline, score(it, backgrounds)) }
            .maxBy { it.score }

    private fun candidatesFor(
        family: GlucoseContrastFamily,
        palette: PhotoContrastPalette
    ): List<Candidate> = when (palette) {
        PhotoContrastPalette.LEGACY -> legacyCandidates.getValue(family)
        PhotoContrastPalette.LOCAL_POLARITY -> localPolarityCandidates.getValue(family)
    }

    private fun sample(bitmap: Bitmap): BackgroundSamples {
        val contentBounds = detectContentBounds(bitmap)
        val xStep = max(1, bitmap.width / 72)
        val yStep = max(1, bitmap.height / 96)
        val result = ArrayList<Int>(7_000)
        val normalizedX = ArrayList<Float>(7_000)
        val normalizedY = ArrayList<Float>(7_000)
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val color = bitmap.getPixel(x, y)
                val normalizedPixelX = x.toFloat() / bitmap.width.coerceAtLeast(1)
                val normalizedPixelY = y.toFloat() / bitmap.height.coerceAtLeast(1)
                if (Color.alpha(color) >= 200 && contentBounds.contains(normalizedPixelX, normalizedPixelY)) {
                    result += Color.rgb(Color.red(color), Color.green(color), Color.blue(color))
                    normalizedX += normalizedPixelX
                    normalizedY += normalizedPixelY
                }
                x += xStep
            }
            y += yStep
        }
        return BackgroundSamples(
            result.toIntArray(),
            normalizedX.toFloatArray(),
            normalizedY.toFloatArray(),
            contentBounds
        )
    }

    private fun detectContentBounds(bitmap: Bitmap): RectF {
        val rowStep = max(1, bitmap.height / 240)
        val columnStep = max(1, bitmap.width / 160)
        var top = 0
        while (top < bitmap.height / 2 && edgeRowIsMatte(bitmap, top, columnStep)) top += rowStep
        var bottom = bitmap.height - 1
        while (bottom > bitmap.height / 2 && edgeRowIsMatte(bitmap, bottom, columnStep)) bottom -= rowStep
        var left = 0
        while (left < bitmap.width / 2 && edgeColumnIsMatte(bitmap, left, rowStep)) left += columnStep
        var right = bitmap.width - 1
        while (right > bitmap.width / 2 && edgeColumnIsMatte(bitmap, right, rowStep)) right -= columnStep

        val minimumVerticalBand = bitmap.height * 0.025f
        val minimumHorizontalBand = bitmap.width * 0.025f
        if (top < minimumVerticalBand) top = 0
        if (bitmap.height - 1 - bottom < minimumVerticalBand) bottom = bitmap.height - 1
        if (left < minimumHorizontalBand) left = 0
        if (bitmap.width - 1 - right < minimumHorizontalBand) right = bitmap.width - 1

        return RectF(
            left.toFloat() / bitmap.width,
            top.toFloat() / bitmap.height,
            (right + 1f) / bitmap.width,
            (bottom + 1f) / bitmap.height
        )
    }

    private fun edgeRowIsMatte(bitmap: Bitmap, y: Int, step: Int): Boolean {
        var sampled = 0
        var matte = 0
        var x = 0
        while (x < bitmap.width) {
            sampled++
            if (isNearBlackMatte(bitmap.getPixel(x, y))) matte++
            x += step
        }
        return sampled > 0 && matte.toFloat() / sampled >= 0.70f
    }

    private fun edgeColumnIsMatte(bitmap: Bitmap, x: Int, step: Int): Boolean {
        var sampled = 0
        var matte = 0
        var y = 0
        while (y < bitmap.height) {
            sampled++
            if (isNearBlackMatte(bitmap.getPixel(x, y))) matte++
            y += step
        }
        return sampled > 0 && matte.toFloat() / sampled >= 0.70f
    }

    private fun isNearBlackMatte(color: Int): Boolean =
        Color.alpha(color) >= 200 && max(Color.red(color), max(Color.green(color), Color.blue(color))) <= 32

    private fun score(candidate: Candidate, backgrounds: IntArray): Double {
        if (backgrounds.isEmpty()) return 0.0
        val foregroundOutline = ColorUtils.calculateContrast(candidate.foreground, candidate.outline)
        val backgroundLuminance = DoubleArray(backgrounds.size) { index ->
            ColorUtils.calculateLuminance(backgrounds[index])
        }.apply { sort() }
        val medianBackgroundLuminance = backgroundLuminance[backgroundLuminance.lastIndex / 2]
        val foregroundLuminance = ColorUtils.calculateLuminance(candidate.foreground)
        val localScores = DoubleArray(backgrounds.size) { index ->
            val background = backgrounds[index]
            val direct = ColorUtils.calculateContrast(candidate.foreground, background)
            val outlineSupport = min(
                foregroundOutline,
                ColorUtils.calculateContrast(candidate.outline, background)
            )
            // The fill carries the information. A thin outline can assist it, but must never
            // make a low-contrast fill look acceptable to the scorer.
            direct * 0.82 + min(outlineSupport, 4.5) * 0.18
        }
        localScores.sort()
        val lowerPercentile = localScores[(localScores.lastIndex * 0.12).toInt()]
        val median = localScores[localScores.lastIndex / 2]
        val polarityAdjustment = when {
            medianBackgroundLuminance >= 0.42 && foregroundLuminance <= 0.22 -> 2.4
            medianBackgroundLuminance >= 0.42 && foregroundLuminance >= 0.38 -> -2.4
            medianBackgroundLuminance <= 0.20 && foregroundLuminance >= 0.38 -> 2.4
            medianBackgroundLuminance <= 0.20 && foregroundLuminance <= 0.22 -> -2.4
            else -> 0.0
        }
        return lowerPercentile * 0.72 + median * 0.28 + polarityAdjustment
    }
}
