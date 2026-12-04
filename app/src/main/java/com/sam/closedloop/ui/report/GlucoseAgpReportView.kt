package com.sam.closedloop.ui.report

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.sam.closedloop.R
import com.sam.closedloop.report.GlucoseAgpPoint
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

class GlucoseAgpReportView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private val density = resources.displayMetrics.density
    private val verticalGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.report_metric_border)
        strokeWidth = 0.8f * density
        style = Paint.Style.STROKE
    }
    private val horizontalGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.report_card_border)
        strokeWidth = density
        style = Paint.Style.STROKE
    }
    private val targetBoundaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.chart_dash)
        strokeWidth = 1.35f * density
        style = Paint.Style.STROKE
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
    private val outerBandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.report_chip_bg)
        style = Paint.Style.FILL
    }
    private val innerBandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.green_divider)
        style = Paint.Style.FILL
    }
    private val medianPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.report_target)
        strokeWidth = 2.2f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        style = Paint.Style.STROKE
    }
    private val comparisonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_muted)
        strokeWidth = 1.7f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        pathEffect = DashPathEffect(floatArrayOf(6f * density, 5f * density), 0f)
        style = Paint.Style.STROKE
    }
    private val targetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.green_wash)
        style = Paint.Style.FILL
    }
    private var points: List<GlucoseAgpPoint> = emptyList()
    private var comparisonPoints: List<GlucoseAgpPoint> = emptyList()
    private var targetLow = 4.0
    private var targetHigh = 10.0

    fun setData(
        value: List<GlucoseAgpPoint>,
        comparisonValue: List<GlucoseAgpPoint>,
        lowMmolL: Double,
        highMmolL: Double
    ) {
        points = value
        comparisonPoints = comparisonValue
        targetLow = lowMmolL
        targetHigh = highMmolL
        contentDescription = "24 小时血糖分布，共 ${value.size} 个时间区间，上一周期 ${comparisonValue.size} 个时间区间"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val plot = RectF(0f, 12f * density, width - 10f * density, height - 28f * density)
        if (plot.width() <= 0f || plot.height() <= 0f) return
        val highestBand = (points + comparisonPoints).maxOfOrNull(GlucoseAgpPoint::p95)
        val rawMaxValue = max(18.0, highestBand?.plus(1.0) ?: 18.0)
        val maxValue = (ceil(rawMaxValue / 2.0) * 2.0).coerceAtMost(25.0)
        val minValue = 2.0
        fun x(minute: Int) = plot.left + minute / 1440f * plot.width()
        fun y(value: Double) = plot.bottom - ((value - minValue) / (maxValue - minValue)).toFloat() * plot.height()

        canvas.drawRect(plot.left, y(targetHigh), plot.right, y(targetLow), targetPaint)
        val horizontalTicks = targetRangeTicks(minValue, maxValue)
        horizontalTicks.forEach { value ->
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
        if (points.size < 2) {
            drawYAxisLabels(canvas, plot, axisLabelTicks(minValue, maxValue), ::y)
            return
        }
        drawBand(canvas, plot, points, ::x, ::y, GlucoseAgpPoint::p05, GlucoseAgpPoint::p95, outerBandPaint)
        drawBand(canvas, plot, points, ::x, ::y, GlucoseAgpPoint::p25, GlucoseAgpPoint::p75, innerBandPaint)
        if (comparisonPoints.size >= 2) {
            canvas.drawPath(medianPath(comparisonPoints, ::x, ::y, minValue, maxValue), comparisonPaint)
        }
        canvas.drawPath(medianPath(points, ::x, ::y, minValue, maxValue), medianPaint)
        drawYAxisLabels(canvas, plot, axisLabelTicks(minValue, maxValue), ::y)
    }

    private fun drawYAxisLabels(
        canvas: Canvas,
        plot: RectF,
        labelTicks: List<Double>,
        y: (Double) -> Float
    ) {
        labelTicks.forEach { value ->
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

    private fun medianPath(
        values: List<GlucoseAgpPoint>,
        x: (Int) -> Float,
        y: (Double) -> Float,
        minValue: Double,
        maxValue: Double
    ): Path = Path().apply {
        values.forEachIndexed { index, point ->
            val xx = x(point.minuteOfDay)
            val yy = y(point.median.coerceIn(minValue, maxValue))
            if (index == 0 || point.minuteOfDay - values[index - 1].minuteOfDay > 30) {
                moveTo(xx, yy)
            } else {
                lineTo(xx, yy)
            }
        }
    }

    private fun drawBand(
        canvas: Canvas,
        plot: RectF,
        values: List<GlucoseAgpPoint>,
        x: (Int) -> Float,
        y: (Double) -> Float,
        lower: (GlucoseAgpPoint) -> Double,
        upper: (GlucoseAgpPoint) -> Double,
        paint: Paint
    ) {
        val path = Path()
        values.forEachIndexed { index, point ->
            val xx = x(point.minuteOfDay)
            val yy = y(upper(point)).coerceIn(plot.top, plot.bottom)
            if (index == 0) path.moveTo(xx, yy) else path.lineTo(xx, yy)
        }
        values.asReversed().forEach { point ->
            path.lineTo(x(point.minuteOfDay), y(lower(point)).coerceIn(plot.top, plot.bottom))
        }
        path.close()
        canvas.drawPath(path, paint)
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
}
