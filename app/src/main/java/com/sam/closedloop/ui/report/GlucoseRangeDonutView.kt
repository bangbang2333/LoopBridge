package com.sam.closedloop.ui.report

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.sam.closedloop.R
import com.sam.closedloop.report.GlucoseRangeMetric
import com.sam.closedloop.report.GlucoseReportBand
import kotlin.math.min
import kotlin.math.roundToInt

class GlucoseRangeDonutView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = ContextCompat.getColor(context, R.color.text_primary)
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
    }
    private val captionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = ContextCompat.getColor(context, R.color.text_muted)
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
    }
    private var metrics: List<GlucoseRangeMetric> = emptyList()

    fun setMetrics(value: List<GlucoseRangeMetric>) {
        metrics = value
        contentDescription = "目标范围内 ${targetPercent().roundToInt()}%"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        val stroke = size * 0.105f
        ringPaint.strokeWidth = stroke
        val inset = stroke / 2f + size * 0.06f
        val bounds = RectF(
            (width - size) / 2f + inset,
            (height - size) / 2f + inset,
            (width + size) / 2f - inset,
            (height + size) / 2f - inset
        )
        ringPaint.color = ContextCompat.getColor(context, R.color.report_track_bg)
        canvas.drawArc(bounds, -90f, 360f, false, ringPaint)
        val nonEmpty = metrics.filter { it.percent > 0.0 }
        val gap = if (nonEmpty.size > 1) 2.4f else 0f
        var start = -90f
        metrics.forEach { metric ->
            val rawSweep = (metric.percent * 3.6f).toFloat()
            if (rawSweep > 0f) {
                ringPaint.color = colorFor(metric.band)
                canvas.drawArc(bounds, start + gap / 2f, (rawSweep - gap).coerceAtLeast(0.7f), false, ringPaint)
                start += rawSweep
            }
        }
        val centerX = width / 2f
        val centerY = height / 2f
        textPaint.textSize = size * 0.235f
        canvas.drawText("${targetPercent().roundToInt()}%", centerX, centerY + size * 0.04f, textPaint)
        captionPaint.textSize = size * 0.085f
        canvas.drawText("目标范围内", centerX, centerY + size * 0.18f, captionPaint)
    }

    private fun targetPercent(): Double =
        metrics.firstOrNull { it.band == GlucoseReportBand.TARGET }?.percent ?: 0.0

    private fun colorFor(band: GlucoseReportBand): Int = ContextCompat.getColor(
        context,
        when (band) {
            GlucoseReportBand.VERY_HIGH -> R.color.report_very_high
            GlucoseReportBand.HIGH -> R.color.report_high
            GlucoseReportBand.TARGET -> R.color.report_target
            GlucoseReportBand.LOW -> R.color.report_low
            GlucoseReportBand.VERY_LOW -> R.color.report_very_low
        }
    )
}
