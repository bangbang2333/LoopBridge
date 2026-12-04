package com.sam.closedloop.ui.report

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.sam.closedloop.R
import com.sam.closedloop.report.GlucoseDaySeries
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

class MultiDayGlucoseReportView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private val density = resources.displayMetrics.density
    private val verticalGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.report_metric_border)
        strokeWidth = 0.8f * density
    }
    private val horizontalGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.report_card_border)
        strokeWidth = density
    }
    private val targetBoundaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.chart_dash)
        strokeWidth = 1.35f * density
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_muted)
        textSize = 11f * resources.displayMetrics.scaledDensity
    }
    private val axisLabelHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.report_note_bg)
        textSize = 11f * resources.displayMetrics.scaledDensity
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        strokeJoin = Paint.Join.ROUND
    }
    private val targetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.green_wash)
        style = Paint.Style.FILL
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1.35f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        style = Paint.Style.STROKE
    }
    private var series: List<GlucoseDaySeries> = emptyList()
    private var periodDays = 14
    private var targetLow = 4.0
    private var targetHigh = 10.0

    fun setData(
        value: List<GlucoseDaySeries>,
        days: Int,
        lowMmolL: Double,
        highMmolL: Double
    ) {
        series = value
        periodDays = days.coerceAtLeast(1)
        targetLow = lowMmolL
        targetHigh = highMmolL
        contentDescription = "多日血糖曲线，${periodDays} 天内显示 ${series.size} 个有效日"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val plot = RectF(0f, 12f * density, width - 10f * density, height - 28f * density)
        if (plot.width() <= 0f || plot.height() <= 0f) return
        val highestValue = series.flatMap(GlucoseDaySeries::points).maxOfOrNull { it.valueMmolL }
        val rawMaxValue = max(18.0, highestValue?.plus(1.0) ?: 18.0)
        val maxValue = (ceil(rawMaxValue / 2.0) * 2.0).coerceAtMost(25.0)
        val minValue = 2.0
        fun y(value: Double) =
            plot.bottom - ((value - minValue) / (maxValue - minValue)).toFloat() * plot.height()

        canvas.drawRect(plot.left, y(targetHigh), plot.right, y(targetLow), targetPaint)
        val horizontalTicks = targetRangeTicks(minValue, maxValue)
        drawYAxisGrid(canvas, plot, horizontalTicks, ::y)
        drawDailyOverlays(canvas, plot, minValue, maxValue, ::y)
        drawYAxisLabels(canvas, plot, axisLabelTicks(minValue, maxValue), ::y)
    }

    private fun drawYAxisGrid(
        canvas: Canvas,
        plot: RectF,
        labelTicks: List<Double>,
        y: (Double) -> Float
    ) {
        labelTicks.forEach { value ->
            val yy = y(value)
            val isTargetBoundary = value == targetLow || value == targetHigh
            canvas.drawLine(
                plot.left,
                yy,
                plot.right,
                yy,
                if (isTargetBoundary) targetBoundaryPaint else horizontalGridPaint
            )
        }
    }

    private fun drawYAxisLabels(
        canvas: Canvas,
        plot: RectF,
        horizontalTicks: List<Double>,
        y: (Double) -> Float
    ) {
        horizontalTicks.forEach { value ->
            val yy = y(value)
            val isTargetBoundary = value == targetLow || value == targetHigh
            labelPaint.textAlign = Paint.Align.LEFT
            labelPaint.color = if (isTargetBoundary) {
                ContextCompat.getColor(context, R.color.green_ink)
            } else {
                ContextCompat.getColor(context, R.color.text_muted)
            }
            labelPaint.isFakeBoldText = isTargetBoundary
            axisLabelHaloPaint.isFakeBoldText = isTargetBoundary
            axisLabelHaloPaint.textAlign = Paint.Align.LEFT
            axisLabelHaloPaint.color = if (value in targetLow..targetHigh) {
                ContextCompat.getColor(context, R.color.report_note_bg)
            } else {
                ContextCompat.getColor(context, R.color.surface)
            }
            val centeredBaseline = yy - (labelPaint.ascent() + labelPaint.descent()) / 2f
            val labelBaseline = centeredBaseline.coerceIn(
                plot.top - labelPaint.ascent(),
                plot.bottom - labelPaint.descent()
            )
            val label = formatAxis(value)
            val labelLeft = plot.left + 5f * density
            canvas.drawText(label, labelLeft, labelBaseline, axisLabelHaloPaint)
            canvas.drawText(label, labelLeft, labelBaseline, labelPaint)
        }
        labelPaint.isFakeBoldText = false
        axisLabelHaloPaint.isFakeBoldText = false
        labelPaint.color = ContextCompat.getColor(context, R.color.text_muted)
    }

    private fun drawDailyOverlays(
        canvas: Canvas,
        plot: RectF,
        minValue: Double,
        maxValue: Double,
        y: (Double) -> Float
    ) {
        fun x(minute: Int) = plot.left + minute / 1440f * plot.width()
        listOf(0, 360, 720, 1080, 1440).forEach { minute ->
            val xx = x(minute)
            canvas.drawLine(xx, plot.top, xx, plot.bottom, verticalGridPaint)
            labelPaint.textAlign = when (minute) {
                0 -> Paint.Align.LEFT
                1440 -> Paint.Align.RIGHT
                else -> Paint.Align.CENTER
            }
            val timeLabel = if (minute == 1440) "24:00" else "%02d:00".format(minute / 60)
            canvas.drawText(timeLabel, xx, height - 7f * density, labelPaint)
        }
        series.forEachIndexed { seriesIndex, day ->
            linePaint.color = SERIES_COLORS[seriesIndex % SERIES_COLORS.size]
            val path = Path()
            day.points.forEachIndexed { pointIndex, point ->
                val xx = x(point.minuteOfDay)
                val yy = y(point.valueMmolL.coerceIn(minValue, maxValue))
                val previous = day.points.getOrNull(pointIndex - 1)
                if (previous == null || point.minuteOfDay - previous.minuteOfDay > 30) {
                    path.moveTo(xx, yy)
                } else {
                    path.lineTo(xx, yy)
                }
            }
            canvas.drawPath(path, linePaint)
        }
    }

    private fun formatAxis(value: Double): String =
        if (value % 1.0 == 0.0) value.toInt().toString() else "%.1f".format(value)

    private fun targetRangeTicks(minValue: Double, maxValue: Double): List<Double> = buildList {
        if (targetLow in minValue..maxValue) add(targetLow)
        val firstWholeValue = ceil(targetLow).toInt()
        val lastWholeValue = floor(targetHigh).toInt()
        if (firstWholeValue <= lastWholeValue) {
            for (wholeValue in firstWholeValue..lastWholeValue) {
                val value = wholeValue.toDouble()
                if (value > targetLow && value < targetHigh && value in minValue..maxValue) add(value)
            }
        }
        if (targetHigh in minValue..maxValue) add(targetHigh)
    }.distinct().sorted()

    private fun axisLabelTicks(minValue: Double, maxValue: Double): List<Double> = buildList {
        if (3.0 in minValue..maxValue && 3.0 < targetLow) add(3.0)
        addAll(targetRangeTicks(minValue, maxValue))
        var upperValue = (floor(targetHigh / 2.0).toInt() + 1) * 2
        while (upperValue.toDouble() <= maxValue) {
            add(upperValue.toDouble())
            upperValue += 2
        }
        if (maxValue > targetHigh && none { it == maxValue }) add(maxValue)
    }.distinct().sorted()

    companion object {
        private val SERIES_COLORS = intArrayOf(
            Color.parseColor("#19A78C"),
            Color.parseColor("#3B82F6"),
            Color.parseColor("#8B5CF6"),
            Color.parseColor("#EF4444"),
            Color.parseColor("#D69E00"),
            Color.parseColor("#10B981"),
            Color.parseColor("#6366F1"),
            Color.parseColor("#EC4899"),
            Color.parseColor("#F97316"),
            Color.parseColor("#14B8A6"),
            Color.parseColor("#84CC16"),
            Color.parseColor("#0EA5E9"),
            Color.parseColor("#A855F7"),
            Color.parseColor("#E11D48")
        )
    }
}
