package com.sam.closedloop.ui.home

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import com.sam.closedloop.R
import com.sam.closedloop.data.GlucoseReading
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

/** Fixed axes stay visible while the chart contents scroll horizontally. */
open class AxisCanvasCore @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.chart_axis_label)
        textSize = 9f.sp
    }
    private var readings: List<GlucoseReading> = emptyList()
    private var rangeHours = 6
    private var targetLow = 4.0
    private var targetHigh = 10.0
    private var timelineWindowEndMillis: Long? = null
    private var photoBackgroundEnabled = false
    private var photoAccentColor = Color.parseColor("#72C6A6")
    private var photoOutlineColor = Color.parseColor("#15231D")
    private var xAxisAccentColor = photoAccentColor
    private var xAxisOutlineColor = photoOutlineColor
    private var photoBounds: RectF? = null
    private var inspectionActive = false
    private var inspectionProgress = 0f
    private var inspectionAnimator: ValueAnimator? = null
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val Float.dp: Float get() = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, this, resources.displayMetrics)
    private val Float.sp: Float get() = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, this, resources.displayMetrics)

    fun setData(
        history: List<GlucoseReading>,
        hours: Int,
        low: Double,
        high: Double,
        timelineWindowEndMillis: Long? = null
    ) {
        inspectionAnimator?.cancel()
        inspectionActive = false
        inspectionProgress = 0f
        readings = history
        rangeHours = hours
        targetLow = low
        targetHigh = high
        this.timelineWindowEndMillis = timelineWindowEndMillis
        invalidate()
    }

    fun setPhotoBackgroundStyle(
        enabled: Boolean,
        accentColor: Int,
        outlineColor: Int,
        bounds: RectF?,
        bottomAccentColor: Int = accentColor,
        bottomOutlineColor: Int = outlineColor
    ) {
        if (photoBackgroundEnabled == enabled && photoAccentColor == accentColor &&
            photoOutlineColor == outlineColor && photoBounds == bounds &&
            xAxisAccentColor == bottomAccentColor && xAxisOutlineColor == bottomOutlineColor
        ) return
        photoBackgroundEnabled = enabled
        photoAccentColor = accentColor
        photoOutlineColor = outlineColor
        xAxisAccentColor = bottomAccentColor
        xAxisOutlineColor = bottomOutlineColor
        photoBounds = bounds?.let(::RectF)
        invalidate()
    }

    fun setInspectionActive(active: Boolean) {
        if (inspectionActive == active) return
        inspectionActive = active
        inspectionAnimator?.cancel()
        val target = if (active) 1f else 0f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ValueAnimator.areAnimatorsEnabled()) {
            inspectionProgress = target
            invalidate()
            return
        }
        inspectionAnimator = ValueAnimator.ofFloat(inspectionProgress, target).apply {
            duration = if (active) AXIS_REVEAL_DURATION_MILLIS else AXIS_HIDE_DURATION_MILLIS
            interpolator = DecelerateInterpolator(1.4f)
            addUpdateListener { animator ->
                inspectionProgress = animator.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        paint.color = if (photoBackgroundEnabled) {
            Color.parseColor("#D9E8E1")
        } else {
            ContextCompat.getColor(context, R.color.chart_axis_label)
        }
        val chartTop = 10f.dp
        val chartBottom = height - 34f.dp
        fun y(value: Double): Float {
            val chartHeight = chartBottom - chartTop
            return chartBottom - (value.toFloat().coerceIn(0f, 15f) / 15f * chartHeight)
        }
        val yTicks = listOf(15, 12, 9, 6, 3, 0)
        yTicks.forEach { value ->
            val alphaScale = when {
                !photoBackgroundEnabled || value == 15 || value == 0 -> 1f
                else -> PHOTO_RESTING_TICK_ALPHA +
                    (1f - PHOTO_RESTING_TICK_ALPHA) * inspectionProgress
            }
            if (alphaScale <= 0.01f) return@forEach
            // The axis view spans the whole chart card so enlarged event animation can use the
            // surrounding whitespace. Keep labels at their original screen coordinates.
            paint.textAlign = Paint.Align.LEFT
            val labelX = AXIS_LABEL_LEFT_INSET_DP.dp
            val labelY = y(value.toDouble()) + paint.textSize / 2f
            val onPhoto = isPhotoAt(labelX, labelY)
            drawContrastText(
                canvas,
                value.toString(),
                labelX,
                labelY,
                if (onPhoto) photoAccentColor else ContextCompat.getColor(context, R.color.text_muted),
                onPhoto,
                alphaScale = alphaScale
            )
        }

        val halfHourMillis = 30 * 60 * 1_000L
        val end = timelineWindowEndMillis ?: run {
            val latest = readings.lastOrNull()?.measuredAtMillis ?: System.currentTimeMillis()
            (ceil(latest.toDouble() / halfHourMillis) * halfHourMillis).toLong()
        }
        val start = end - rangeHours * 60L * 60L * 1_000L
        val stepMinutes = when {
            rangeHours <= 3 -> 30
            rangeHours <= 6 -> 60
            rangeHours <= 12 -> 120
            else -> 240
        }
        val ticks = generateSequence(start) { current ->
            (current + stepMinutes * 60L * 1_000L).takeIf { it <= end }
        }.toList()
        val restingTickIndices = setOf(0, ticks.lastIndex / 2, ticks.lastIndex)
        ticks.forEachIndexed { index, time ->
            val alphaScale = if (!photoBackgroundEnabled || index in restingTickIndices) {
                1f
            } else {
                inspectionProgress
            }
            if (alphaScale <= 0.01f) return@forEachIndexed
            val progress = (time - start).toFloat() / (end - start).toFloat()
            // The plot stays at exactly the same screen coordinates even though the animation
            // canvas now spans the full card width.
            val x = PLOT_LEFT_INSET_DP.dp +
                (width - (PLOT_LEFT_INSET_DP + PLOT_RIGHT_INSET_DP).dp) * progress
            paint.textAlign = when (index) {
                0 -> Paint.Align.LEFT
                ticks.lastIndex -> Paint.Align.RIGHT
                else -> Paint.Align.CENTER
            }
            val labelY = height - 7f.dp
            val onPhoto = isPhotoAt(x, labelY)
            drawContrastText(
                canvas,
                timeFormat.format(Date(time)),
                x,
                labelY,
                if (onPhoto) xAxisAccentColor else ContextCompat.getColor(context, R.color.text_muted),
                onPhoto,
                xAxisOutlineColor,
                alphaScale
            )
        }

        paint.textAlign = Paint.Align.RIGHT
        val highY = y(targetHigh) - 4f.dp
        drawContrastText(
            canvas,
            String.format(Locale.US, "%.1f", targetHigh),
            width - TARGET_LABEL_RIGHT_INSET_DP.dp,
            highY,
            if (isPhotoAt(width - TARGET_LABEL_RIGHT_INSET_DP.dp, highY)) {
                Color.parseColor("#E9B868")
            } else {
                ContextCompat.getColor(context, R.color.glucose_high_ink)
            },
            isPhotoAt(width - TARGET_LABEL_RIGHT_INSET_DP.dp, highY)
        )
        val lowY = y(targetLow) + paint.textSize + 2f.dp
        drawContrastText(
            canvas,
            String.format(Locale.US, "%.1f", targetLow),
            width - TARGET_LABEL_RIGHT_INSET_DP.dp,
            lowY,
            if (isPhotoAt(width - TARGET_LABEL_RIGHT_INSET_DP.dp, lowY)) {
                Color.parseColor("#E9828B")
            } else {
                ContextCompat.getColor(context, R.color.glucose_low_ink)
            },
            isPhotoAt(width - TARGET_LABEL_RIGHT_INSET_DP.dp, lowY)
        )
        paint.color = if (photoBackgroundEnabled) {
            Color.parseColor("#D9E8E1")
        } else {
            ContextCompat.getColor(context, R.color.chart_axis_label)
        }
    }

    private fun drawContrastText(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        fillColor: Int,
        onPhoto: Boolean,
        outlineColor: Int = photoOutlineColor,
        alphaScale: Float = 1f
    ) {
        if (onPhoto) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = ChartAxisTextOutlinePolicy.WIDTH_DP.dp
            paint.color = withAlpha(
                outlineColor,
                (ChartAxisTextOutlinePolicy.ALPHA * alphaScale).toInt()
            )
            canvas.drawText(text, x, y, paint)
        }
        paint.style = Paint.Style.FILL
        paint.color = withAlpha(fillColor, (255 * alphaScale).toInt())
        canvas.drawText(text, x, y, paint)
    }

    private fun withAlpha(color: Int, alpha: Int): Int = Color.argb(
        alpha.coerceIn(0, 255),
        Color.red(color),
        Color.green(color),
        Color.blue(color)
    )

    private fun isPhotoAt(x: Float, y: Float): Boolean =
        photoBackgroundEnabled && (photoBounds?.contains(x, y) ?: true)

    override fun onDetachedFromWindow() {
        inspectionAnimator?.cancel()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val AXIS_LABEL_LEFT_INSET_DP = 20f
        const val PLOT_LEFT_INSET_DP = 30f
        const val PLOT_RIGHT_INSET_DP = 34f
        const val TARGET_LABEL_RIGHT_INSET_DP = 38f
        const val PHOTO_RESTING_TICK_ALPHA = 0.34f
        const val AXIS_REVEAL_DURATION_MILLIS = 180L
        const val AXIS_HIDE_DURATION_MILLIS = 200L
    }
}

internal object ChartAxisTextOutlinePolicy {
    // Axis labels are only 9sp. A wider, darker stroke reads as a blurred duplicate at this size.
    const val WIDTH_DP = 0.28f
    const val ALPHA = 96
}
