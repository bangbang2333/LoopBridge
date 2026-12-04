package com.sam.closedloop.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.sam.closedloop.R
import com.sam.closedloop.data.GlucoseReading
import com.sam.closedloop.data.GlucoseTargetRange
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

internal object GlucoseWidgetChartRenderer {
    private const val WIDTH = 480
    private const val HEIGHT = 288
    private const val HOUR_MILLIS = 60 * 60_000L
    private const val RANGE_MILLIS = 3 * HOUR_MILLIS
    private const val MAX_VISIBLE_DOTS = 6
    private const val LINE_GAP_MILLIS = 15 * 60_000L

    fun render(
        context: Context,
        readings: List<GlucoseReading>,
        targetRange: GlucoseTargetRange,
        now: Long,
        colors: GlucoseWidgetChartColors? = null
    ): Bitmap {
        val resolvedColors = colors ?: GlucoseWidgetChartColors(
            secondaryInk = ContextCompat.getColor(context, R.color.widget_secondary_ink),
            divider = ContextCompat.getColor(context, R.color.widget_secondary_ink),
            normal = ContextCompat.getColor(context, R.color.widget_status_normal)
        )
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val targetLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = resolvedColors.secondaryInk
            textSize = 18f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val targetLowLabel = formatTargetValue(targetRange.lowMmolL)
        val targetHighLabel = formatTargetValue(targetRange.highMmolL)
        val axisY = HEIGHT - 32f
        val plot = RectF(8f, 8f, WIDTH - 8f, axisY)
        val from = now - RANGE_MILLIS
        val axisTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ColorUtils.setAlphaComponent(
                resolvedColors.secondaryInk,
                190
            )
            textSize = 21f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val axisLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ColorUtils.setAlphaComponent(
                resolvedColors.divider,
                70
            )
            strokeWidth = 1f
            style = Paint.Style.STROKE
        }
        val visible = readings.filter { it.measuredAtMillis in from..now }
        val verticalRange = GlucoseWidgetChartScale.verticalRange(
            values = visible.map(GlucoseReading::valueMmolL),
            targetLow = targetRange.lowMmolL,
            targetHigh = targetRange.highMmolL
        )

        val targetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ColorUtils.setAlphaComponent(
                resolvedColors.normal,
                30
            )
            style = Paint.Style.FILL
        }
        val targetTop = yFor(targetRange.highMmolL, plot, verticalRange)
        val targetBottom = yFor(targetRange.lowMmolL, plot, verticalRange)
        canvas.drawRoundRect(
            RectF(plot.left, targetTop, plot.right, targetBottom),
            18f,
            18f,
            targetPaint
        )
        val targetLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ColorUtils.setAlphaComponent(
                resolvedColors.normal,
                88
            )
            strokeWidth = 1.5f
            style = Paint.Style.STROKE
        }
        canvas.drawLine(plot.left, targetTop, plot.right, targetTop, targetLinePaint)
        canvas.drawLine(plot.left, targetBottom, plot.right, targetBottom, targetLinePaint)
        val labelX = plot.right - 8f
        canvas.drawText(
            targetHighLabel,
            labelX,
            targetTop + targetLabelPaint.textSize + 4f,
            targetLabelPaint
        )
        canvas.drawText(
            targetLowLabel,
            labelX,
            targetBottom - 6f,
            targetLabelPaint
        )

        canvas.drawLine(plot.left, axisY, plot.right, axisY, axisLinePaint)
        val axisTimeFormatter = SimpleDateFormat("HH:mm", Locale.getDefault())
        axisTimestamps(from, now).forEach { timestamp ->
            val x = xFor(timestamp, from, now, plot)
            canvas.drawLine(x, axisY, x, axisY + 5f, axisLinePaint)
            axisTextPaint.textAlign = when (timestamp) {
                from -> Paint.Align.LEFT
                now -> Paint.Align.RIGHT
                else -> Paint.Align.CENTER
            }
            canvas.drawText(
                axisTimeFormatter.format(Date(timestamp)),
                x,
                HEIGHT - 5f,
                axisTextPaint
            )
        }

        if (visible.isEmpty()) return bitmap

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = resolvedColors.normal
            strokeWidth = 4f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            style = Paint.Style.STROKE
        }
        val path = Path()
        var previousTime: Long? = null
        visible.forEachIndexed { index, reading ->
            val x = xFor(reading.measuredAtMillis, from, now, plot)
            val y = yFor(reading.valueMmolL, plot, verticalRange)
            val continuesLine = previousTime?.let { reading.measuredAtMillis - it <= LINE_GAP_MILLIS }
                ?: false
            if (index == 0 || !continuesLine) path.moveTo(x, y) else path.lineTo(x, y)
            previousTime = reading.measuredAtMillis
        }
        canvas.drawPath(path, linePaint)

        val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = resolvedColors.normal
            style = Paint.Style.FILL
        }
        val latestHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ColorUtils.setAlphaComponent(
                resolvedColors.normal,
                38
            )
            style = Paint.Style.FILL
        }
        dotIndices(visible.size).forEach { index ->
            val reading = visible[index]
            val x = xFor(reading.measuredAtMillis, from, now, plot)
            val y = yFor(reading.valueMmolL, plot, verticalRange)
            val isLatest = index == visible.lastIndex
            if (isLatest) canvas.drawCircle(x, y, 11f, latestHaloPaint)
            canvas.drawCircle(x, y, if (isLatest) 6.5f else 5f, markerPaint)
        }
        return bitmap
    }

    private fun dotIndices(size: Int): List<Int> {
        if (size <= MAX_VISIBLE_DOTS) return (0 until size).toList()
        return (0 until MAX_VISIBLE_DOTS)
            .map { slot -> (slot * (size - 1).toFloat() / (MAX_VISIBLE_DOTS - 1)).roundToInt() }
            .distinct()
    }

    internal fun formatTargetValue(valueMmolL: Double): String {
        val integerValue = valueMmolL.roundToInt()
        return if (kotlin.math.abs(valueMmolL - integerValue) < 0.0001) {
            integerValue.toString()
        } else {
            String.format(Locale.US, "%.1f", valueMmolL)
        }
    }

    internal fun axisTimestamps(from: Long, to: Long): List<Long> {
        val firstWholeHour = ((from + HOUR_MILLIS - 1) / HOUR_MILLIS) * HOUR_MILLIS
        if (firstWholeHour > to) return emptyList()
        val count = ((to - firstWholeHour) / HOUR_MILLIS).toInt()
        return (0..count).map { offset -> firstWholeHour + offset * HOUR_MILLIS }
    }

    private fun xFor(time: Long, from: Long, to: Long, plot: RectF): Float {
        val fraction = ((time - from).toDouble() / (to - from).toDouble()).coerceIn(0.0, 1.0)
        return plot.left + plot.width() * fraction.toFloat()
    }

    private fun yFor(
        valueMmolL: Double,
        plot: RectF,
        verticalRange: GlucoseWidgetChartScale.Range
    ): Float {
        val fraction = (
            (valueMmolL - verticalRange.minimum) /
                (verticalRange.maximum - verticalRange.minimum)
            ).coerceIn(0.0, 1.0)
        return plot.bottom - plot.height() * fraction.toFloat()
    }
}

internal object GlucoseWidgetChartScale {
    private const val MINIMUM_PADDING_MMOL_L = 0.35
    private const val PADDING_FRACTION = 0.06

    data class Range(val minimum: Double, val maximum: Double)

    fun verticalRange(
        values: List<Double>,
        targetLow: Double,
        targetHigh: Double
    ): Range {
        val minimumValue = minOf(targetLow, values.minOrNull() ?: targetLow)
        val maximumValue = maxOf(targetHigh, values.maxOrNull() ?: targetHigh)
        val span = max(1.0, maximumValue - minimumValue)
        val padding = max(MINIMUM_PADDING_MMOL_L, span * PADDING_FRACTION)
        val minimum = (minimumValue - padding).coerceAtLeast(0.0)
        return Range(minimum = minimum, maximum = maximumValue + padding)
    }
}
