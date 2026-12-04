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
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.min

/**
 * Read-only daily footprint for the selected report window. Every column is one calendar day;
 * its stacked colors show low, target, and high proportions. Empty columns make local-history
 * gaps explicit, which is especially important for 30- and 90-day reports.
 */
class GlucosePeriodFootprintView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private val density = resources.displayMetrics.density
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.report_track_bg)
        style = Paint.Style.FILL
    }
    private val lowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.report_very_low)
        style = Paint.Style.FILL
    }
    private val targetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.report_target)
        style = Paint.Style.FILL
    }
    private val highPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.report_high)
        style = Paint.Style.FILL
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_muted)
        textSize = 10f * resources.displayMetrics.scaledDensity
    }

    private var periodStartMillis = 0L
    private var periodDays = 0
    private var series: List<GlucoseDaySeries> = emptyList()
    private var targetLow = 4.0
    private var targetHigh = 10.0

    fun setData(
        value: List<GlucoseDaySeries>,
        startMillis: Long,
        days: Int,
        lowMmolL: Double,
        highMmolL: Double
    ) {
        series = value
        periodStartMillis = startMillis
        periodDays = days.coerceAtLeast(0)
        targetLow = lowMmolL
        targetHigh = highMmolL
        contentDescription = "${periodDays} 天数据足迹，${series.size} 天有本地记录"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (periodStartMillis <= 0L || periodDays <= 0) return
        val plot = RectF(0f, 8f * density, width - 10f * density, height - 25f * density)
        if (plot.width() <= 0f || plot.height() <= 0f) return

        val gap = when {
            periodDays <= 14 -> 4f * density
            periodDays <= 30 -> 2f * density
            else -> 1f * density
        }
        val cellWidth = ((plot.width() - gap * (periodDays - 1)) / periodDays).coerceAtLeast(1f)
        val corner = min(3f * density, cellWidth / 2f)
        val valuesByDay = series.associateBy(GlucoseDaySeries::dayStartMillis)
        val calendar = Calendar.getInstance().apply { timeInMillis = periodStartMillis }

        repeat(periodDays) { dayIndex ->
            val dayStart = calendar.timeInMillis
            val left = plot.left + dayIndex * (cellWidth + gap)
            val right = left + cellWidth
            val cell = RectF(left, plot.top, right, plot.bottom)
            canvas.drawRoundRect(cell, corner, corner, emptyPaint)

            val points = valuesByDay[dayStart]?.points.orEmpty()
            if (points.isNotEmpty()) {
                val total = points.size.toFloat()
                val lowFraction = points.count { it.valueMmolL < targetLow } / total
                val targetFraction = points.count { it.valueMmolL in targetLow..targetHigh } / total
                val lowTop = plot.bottom - plot.height() * lowFraction
                val targetTop = lowTop - plot.height() * targetFraction
                val cellClip = Path().apply {
                    addRoundRect(cell, corner, corner, Path.Direction.CW)
                }
                canvas.save()
                canvas.clipPath(cellClip)
                if (lowTop < plot.bottom) {
                    canvas.drawRect(left, lowTop, right, plot.bottom, lowPaint)
                }
                if (targetTop < lowTop) {
                    canvas.drawRect(left, targetTop, right, lowTop, targetPaint)
                }
                if (targetTop > plot.top) {
                    canvas.drawRect(left, plot.top, right, targetTop, highPaint)
                }
                canvas.restore()
            }
            calendar.add(Calendar.DAY_OF_YEAR, 1)
        }

        val formatter = SimpleDateFormat("M/d", Locale.CHINA)
        labelPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(formatter.format(Date(periodStartMillis)), plot.left, height - 5f * density, labelPaint)
        labelPaint.textAlign = Paint.Align.RIGHT
        val periodEnd = Calendar.getInstance().apply {
            timeInMillis = periodStartMillis
            add(Calendar.DAY_OF_YEAR, periodDays - 1)
        }.timeInMillis
        canvas.drawText(formatter.format(Date(periodEnd)), plot.right, height - 5f * density, labelPaint)
    }
}
