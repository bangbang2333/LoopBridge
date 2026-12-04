package com.sam.closedloop.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.sam.closedloop.R
import com.sam.closedloop.data.GlucoseTargetRange
import com.sam.closedloop.ui.home.BackgroundContrastAnalyzer
import com.sam.closedloop.ui.home.GlucoseContrastFamily
import com.sam.closedloop.ui.home.PhotoContrastPalette
import com.sam.closedloop.ui.BackgroundTransparency

internal data class GlucoseWidgetAppearance(
    val background: Bitmap?,
    val titleColor: Int,
    val valueColor: Int,
    val secondaryColor: Int,
    val statusColor: Int,
    val dividerColor: Int,
    val scrimColor: Int,
    val scrimAlpha: Int,
    val backgroundAlpha: Int,
    val chartColors: GlucoseWidgetChartColors
) {
    val hasPhoto: Boolean
        get() = background != null
}

internal object GlucoseWidgetAppearanceResolver {
    fun resolve(
        context: Context,
        appWidgetId: Int,
        kind: GlucoseWidgetKind,
        valueMmolL: Double?,
        targetRange: GlucoseTargetRange,
        tone: GlucoseWidgetPolicy.Tone
    ): GlucoseWidgetAppearance {
        val transparencyPercent = GlucoseWidgetBackgroundStore.transparencyPercent(
            context,
            appWidgetId,
            kind
        )
        val backgroundAlpha = BackgroundTransparency.opacityAlpha(transparencyPercent)
        val background = GlucoseWidgetBackgroundStore.load(context, appWidgetId)
            ?: return defaults(context, tone, backgroundAlpha)
        val profile = BackgroundContrastAnalyzer.analyze(background)
        val regions = regions(kind)
        val palette = PhotoContrastPalette.LOCAL_POLARITY
        val title = profile.styleFor(
            GlucoseContrastFamily.STRUCTURAL,
            listOf(regions.header),
            palette
        )
        val value = profile.styleFor(
            glucoseFamily(valueMmolL, targetRange),
            listOf(regions.reading),
            palette
        )
        val secondary = profile.styleFor(
            GlucoseContrastFamily.STRUCTURAL,
            listOf(regions.bottom),
            palette
        )
        val status = profile.styleFor(
            tone.family,
            listOf(regions.status),
            palette
        )
        val chartStructural = profile.styleFor(
            GlucoseContrastFamily.STRUCTURAL,
            listOf(regions.chart),
            palette
        )
        val chartNormal = profile.styleFor(
            GlucoseContrastFamily.NORMAL,
            listOf(regions.chart),
            palette
        )
        val useLightForeground = ColorUtils.calculateLuminance(title.foreground) >= 0.55
        val scrimColor = if (useLightForeground) Color.BLACK else Color.WHITE
        return GlucoseWidgetAppearance(
            background = background,
            titleColor = title.foreground,
            valueColor = value.foreground,
            secondaryColor = secondary.foreground,
            statusColor = status.foreground,
            dividerColor = ColorUtils.setAlphaComponent(chartStructural.foreground, 94),
            scrimColor = scrimColor,
            scrimAlpha = BackgroundTransparency.scaleAlpha(
                if (useLightForeground) 26 else 36,
                transparencyPercent
            ),
            backgroundAlpha = backgroundAlpha,
            chartColors = GlucoseWidgetChartColors(
                secondaryInk = chartStructural.foreground,
                divider = chartStructural.foreground,
                normal = chartNormal.foreground
            )
        )
    }

    private fun defaults(
        context: Context,
        tone: GlucoseWidgetPolicy.Tone,
        backgroundAlpha: Int
    ): GlucoseWidgetAppearance {
        val ink = ContextCompat.getColor(context, R.color.widget_ink)
        val secondary = ContextCompat.getColor(context, R.color.widget_secondary_ink)
        val normal = ContextCompat.getColor(context, R.color.widget_status_normal)
        return GlucoseWidgetAppearance(
            background = null,
            titleColor = ink,
            valueColor = ink,
            secondaryColor = ink,
            statusColor = ContextCompat.getColor(context, tone.colorRes),
            dividerColor = ContextCompat.getColor(context, R.color.widget_divider),
            scrimColor = Color.TRANSPARENT,
            scrimAlpha = 0,
            backgroundAlpha = backgroundAlpha,
            chartColors = GlucoseWidgetChartColors(
                secondaryInk = secondary,
                divider = secondary,
                normal = normal
            )
        )
    }

    private fun glucoseFamily(value: Double?, targetRange: GlucoseTargetRange): GlucoseContrastFamily = when {
        value == null -> GlucoseContrastFamily.NORMAL
        value < targetRange.lowMmolL -> GlucoseContrastFamily.LOW
        value <= targetRange.highMmolL -> GlucoseContrastFamily.NORMAL
        value < targetRange.highMmolL + 3.0 -> GlucoseContrastFamily.HIGH
        else -> GlucoseContrastFamily.VERY_HIGH
    }

    private val GlucoseWidgetPolicy.Tone.family: GlucoseContrastFamily
        get() = when (this) {
            GlucoseWidgetPolicy.Tone.NORMAL -> GlucoseContrastFamily.NORMAL
            GlucoseWidgetPolicy.Tone.WAITING -> GlucoseContrastFamily.HIGH
            GlucoseWidgetPolicy.Tone.PROBLEM -> GlucoseContrastFamily.LOW
        }

    private val GlucoseWidgetPolicy.Tone.colorRes: Int
        get() = when (this) {
            GlucoseWidgetPolicy.Tone.NORMAL -> R.color.widget_status_normal
            GlucoseWidgetPolicy.Tone.WAITING -> R.color.widget_status_waiting
            GlucoseWidgetPolicy.Tone.PROBLEM -> R.color.widget_status_problem
        }

    private fun regions(kind: GlucoseWidgetKind): Regions = when (kind) {
        GlucoseWidgetKind.COMPACT -> Regions(
            header = RectF(0.03f, 0.02f, 0.97f, 0.20f),
            reading = RectF(0.03f, 0.18f, 0.97f, 0.76f),
            bottom = RectF(0.03f, 0.72f, 0.97f, 0.98f),
            status = RectF(0.03f, 0.72f, 0.58f, 0.98f),
            chart = RectF(0.03f, 0.18f, 0.97f, 0.76f)
        )
        GlucoseWidgetKind.WIDE -> Regions(
            header = RectF(0.02f, 0.02f, 0.98f, 0.21f),
            reading = RectF(0.02f, 0.18f, 0.42f, 0.90f),
            bottom = RectF(0.02f, 0.70f, 0.42f, 0.98f),
            status = RectF(0.72f, 0.02f, 0.98f, 0.21f),
            chart = RectF(0.42f, 0.18f, 0.98f, 0.98f)
        )
    }

    private data class Regions(
        val header: RectF,
        val reading: RectF,
        val bottom: RectF,
        val status: RectF,
        val chart: RectF
    )
}

internal data class GlucoseWidgetChartColors(
    val secondaryInk: Int,
    val divider: Int,
    val normal: Int
)
