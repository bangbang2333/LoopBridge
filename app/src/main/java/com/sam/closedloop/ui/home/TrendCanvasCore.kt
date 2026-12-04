package com.sam.closedloop.ui.home

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.os.Build
import android.text.TextUtils
import android.text.TextPaint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import com.sam.closedloop.R
import com.sam.closedloop.data.GlucoseReading
import com.sam.closedloop.data.TrendUserEvent
import com.sam.closedloop.data.TrendUserEventKind
import com.sam.closedloop.ui.home.FoodTrendEvent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** A fixed time-window chart. Horizontal gestures select a point; they never scroll the timeline. */
open class TrendCanvasCore @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f.dp }
    private val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f.dp }
    private val lineHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.4f.dp
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val lineCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.1f.dp
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val defaultSeriesPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.35f.dp
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        color = ContextCompat.getColor(context, R.color.green_ink)
    }
    private val defaultPointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val defaultSelectedRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.25f.dp
    }
    private val lineCruisePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val lineCruiseHeadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ambientTrailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val ambientFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ambientStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val ambientLabelBackgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(220, 5, 18, 31)
    }
    private val ambientLabelStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.75f.dp
        color = Color.argb(218, 133, 240, 249)
    }
    private val ambientLabelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 10f.sp
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val ambientPath = Path()
    private val pointHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pointCoronaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pointGlintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(225, 255, 255, 255)
    }
    private val constellationDustPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val constellationDustRayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 0.38f.dp
    }
    private val constellationLineHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2.1f.dp
    }
    private val constellationLineCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 0.68f.dp
    }
    private val hourlyTracePointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val targetPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 13f.sp
        color = ContextCompat.getColor(context, R.color.text_muted_alt)
        textAlign = Paint.Align.CENTER
    }
    private val observationScrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val backdropEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }
    private val nebulaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val starDustPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val telescopeGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val telescopeRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.8f.dp
    }
    private val orbitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.85f.dp
    }
    private val starRayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 0.9f.dp
    }
    private val starRayGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val cardStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.8f.dp
    }
    private val cardTetherPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 0.9f.dp
    }
    private val cardValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 18f.sp
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val cardUnitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CDE9DE")
        textSize = 8.5f.sp
    }
    private val cardMetaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DCEDE7")
        textSize = 9.5f.sp
    }
    private val cardStatusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 8.5f.sp
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val cardStatusPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val celestialBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val celestialDetailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val celestialAtmospherePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.75f.dp
    }
    private val accretionDiskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val photonRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val tetherPath = Path()
    private val celestialClipPath = Path()
    private val starDust = List(52) { index ->
        val normalizedX = ((index * 37 + 11) % 101) / 100f
        val normalizedY = if (index < 34) {
            ((index * 53 + 7) % 97) / 96f
        } else {
            val jitter = (((index * 29) % 17) - 8) * 0.012f
            (0.12f + normalizedX * 0.62f + jitter).coerceIn(0.04f, 0.96f)
        }
        Triple(normalizedX, normalizedY, 0.32f + ((index * 19) % 8) * 0.07f)
    }
    private val eventGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val eventOrbitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 0.85f.dp
    }
    private val eventCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val eventRayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 0.75f.dp
    }
    private val eventBeamGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 3.2f.dp
    }
    private val eventBeamCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 0.75f.dp
    }
    private val eventEclipsePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val eventShipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        strokeJoin = Paint.Join.ROUND
    }
    private val eventFingerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val eventCountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 7.5f.sp
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val eventGlyphPath = Path()
    private val foodDecorPath = Path()
    private val eventTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 11f.sp
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val eventDetailPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DCEDE7")
        textSize = 9.5f.sp
    }
    private val eventListKindPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 9f.sp
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val eventRailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.75f.dp
    }
    private val foodBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val foodOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 0.8f.dp
    }
    private val foodMouthPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val foodFacePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val foodParticlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    private var readings: List<GlucoseReading> = emptyList()
    private var userEvents: List<TrendUserEvent> = emptyList()
    private var foodEvents: List<FoodTrendEvent> = emptyList()
    private var visibleReadings: List<GlucoseReading> = emptyList()
    private var previousReadings: List<GlucoseReading> = emptyList()
    private var previousVisibleReadings: List<GlucoseReading> = emptyList()
    private var previousRangeHours = 6
    private var rangeTransitionProgress = 1f
    private var rangeTransitionAnimator: ValueAnimator? = null
    private var latestPulseProgress = 1f
    private var latestPulseAnimator: ValueAnimator? = null
    private var starTwinkleProgress = 0f
    private var starTwinkleAnimator: ValueAnimator? = null
    private var ambientCycleIndex = 0
    private val ambientVisitorHits = mutableListOf<AmbientVisitorHit>()
    private var heldAmbientVisitor: AmbientVisitorHit? = null
    private var lastLatestReadingKey: String? = null
    private var inspectionActive = false
    private var observationProgress = 0f
    private var observationAnimator: ValueAnimator? = null
    private var selectionFlareProgress = 1f
    private var selectionFlareAnimator: ValueAnimator? = null
    private var celestialRotationProgress = 0f
    private var celestialRotationAnimator: ValueAnimator? = null
    private var foodMouthProgress = 1f
    private var foodMouthAnimator: ValueAnimator? = null
    private var targetLow = 4.0
    private var targetHigh = 10.0
    private var rangeHours = 6
    private var timelineWindowEndMillis: Long? = null
    private var photoBackgroundEnabled = false
    private var photoAccentColor = Color.parseColor("#88D9BA")
    private var photoOutlineColor = Color.parseColor("#15231D")
    private var photoBounds: RectF? = null
    private var selectedIndex = -1
    private var selectedUserEventIndex = -1
    private var selectedFoodEventIndex = -1
    private val autoDismissRunnable = Runnable { dismissInspection() }

    private val Float.dp: Float get() = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, this, resources.displayMetrics)
    private val Float.sp: Float get() = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, this, resources.displayMetrics)

    fun setData(
        readings: List<GlucoseReading>,
        low: Double,
        high: Double,
        rangeHours: Int,
        userEvents: List<TrendUserEvent> = emptyList(),
        foodEvents: List<FoodTrendEvent> = emptyList(),
        timelineWindowEndMillis: Long? = null
    ) {
        releaseAmbientVisitor()
        removeCallbacks(autoDismissRunnable)
        rangeTransitionAnimator?.cancel()
        rangeTransitionAnimator = null
        val nextReadings = readings.sortedBy { it.measuredAtMillis }
        val shouldTransition = TrendRangeTransitionPolicy.shouldAnimate(
            photoBackgroundEnabled = photoBackgroundEnabled,
            hasExistingReadings = this.readings.isNotEmpty(),
            rangeChanged = this.rangeHours != rangeHours
        )
        if (shouldTransition) {
            previousReadings = this.readings
            previousVisibleReadings = visibleReadings
            previousRangeHours = this.rangeHours
        } else {
            rangeTransitionProgress = 1f
            previousReadings = emptyList()
            previousVisibleReadings = emptyList()
        }
        this.readings = nextReadings
        this.userEvents = userEvents.sortedBy { it.occurredAtMillis }
        this.foodEvents = foodEvents.sortedBy { it.occurredAtMillis }
        this.timelineWindowEndMillis = timelineWindowEndMillis
        visibleReadings = TrendPointDensityPolicy.reduce(nextReadings, rangeHours)
        targetLow = low
        targetHigh = high
        this.rangeHours = rangeHours
        selectedIndex = -1
        selectedUserEventIndex = -1
        selectedFoodEventIndex = -1
        inspectionActive = false
        observationAnimator?.cancel()
        observationProgress = 0f
        selectionFlareAnimator?.cancel()
        selectionFlareProgress = 1f
        celestialRotationAnimator?.cancel()
        celestialRotationProgress = 0f
        foodMouthAnimator?.cancel()
        foodMouthProgress = 1f

        val latestKey = nextReadings.lastOrNull()?.let { "${it.id}:${it.measuredAtMillis}" }
        if (lastLatestReadingKey != null && latestKey != null && latestKey != lastLatestReadingKey) {
            startLatestPulse()
        }
        lastLatestReadingKey = latestKey

        ensureStarTwinkleAnimation()
        if (shouldTransition) startRangeTransition() else invalidate()
    }

    private fun ensureStarTwinkleAnimation() {
        if (readings.isEmpty()) {
            starTwinkleAnimator?.cancel()
            starTwinkleAnimator = null
            return
        }
        if (!animationsEnabled()) {
            starTwinkleAnimator?.cancel()
            starTwinkleAnimator = null
            starTwinkleProgress = STATIC_STAR_TWINKLE_PROGRESS
            invalidate()
            return
        }
        if (starTwinkleAnimator?.isRunning == true) return
        starTwinkleAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = STAR_TWINKLE_CYCLE_DURATION_MILLIS
            interpolator = LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { animator ->
                starTwinkleProgress = animator.animatedValue as Float
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationRepeat(animation: android.animation.Animator) {
                    ambientCycleIndex += 1
                }
            })
            start()
        }
    }

    private fun startRangeTransition() {
        if (!animationsEnabled()) {
            rangeTransitionProgress = 1f
            previousReadings = emptyList()
            previousVisibleReadings = emptyList()
            invalidate()
            return
        }
        rangeTransitionProgress = 0f
        rangeTransitionAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = RANGE_TRANSITION_DURATION_MILLIS
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { animator ->
                rangeTransitionProgress = animator.animatedValue as Float
                invalidate()
            }
            doOnEnd {
                rangeTransitionProgress = 1f
                previousReadings = emptyList()
                previousVisibleReadings = emptyList()
                invalidate()
            }
            start()
        }
    }

    private fun startLatestPulse() {
        latestPulseAnimator?.cancel()
        if (!animationsEnabled()) {
            latestPulseProgress = 1f
            return
        }
        latestPulseProgress = 0f
        latestPulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = LATEST_PULSE_DURATION_MILLIS
            interpolator = DecelerateInterpolator(1.25f)
            addUpdateListener { animator ->
                latestPulseProgress = animator.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun ValueAnimator.doOnEnd(block: () -> Unit) {
        addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) = block()
        })
    }

    private fun animationsEnabled(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled()

    fun setPhotoBackgroundStyle(enabled: Boolean, accentColor: Int, outlineColor: Int, bounds: RectF?) {
        if (photoBackgroundEnabled == enabled && photoAccentColor == accentColor &&
            photoOutlineColor == outlineColor && photoBounds == bounds
        ) return
        if (!enabled) releaseAmbientVisitor()
        photoBackgroundEnabled = enabled
        photoAccentColor = accentColor
        photoOutlineColor = outlineColor
        photoBounds = bounds?.let(::RectF)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val hasTimelineEvents = userEvents.isNotEmpty() || foodEvents.isNotEmpty()
        if (readings.isEmpty() && !hasTimelineEvents) {
            canvas.drawText("暂无血糖数据", width / 2f, height / 2f, labelPaint)
            return
        }

        val left = plotLeft()
        val right = plotRight()
        val top = 10f.dp
        val bottom = height - 34f.dp
        val (windowStart, windowEnd) = windowBounds()

        drawRestingConstellationBackdrop(
            canvas,
            left,
            right,
            top,
            bottom,
            windowStart,
            windowEnd
        )
        drawTargetZone(canvas, left, right, yForValue(targetHigh, top, bottom), yForValue(targetLow, top, bottom))
        drawGrid(canvas, left, right, top, bottom)
        drawObservationBackdrop(canvas, left, right, top, bottom, windowStart, windowEnd)
        drawUserEventBeams(canvas, left, right, top, bottom, windowStart, windowEnd)
        drawFoodEventBeams(canvas, left, right, top, bottom, windowStart, windowEnd)
        drawAmbientSkyVisitors(canvas, left, right, top, bottom)
        drawLine(canvas, left, right, top, bottom, windowStart, windowEnd)
        drawPoints(canvas, left, right, top, bottom, windowStart, windowEnd)
        if (readings.isEmpty()) {
            canvas.drawText("暂无血糖数据", width / 2f, height / 2f, labelPaint)
        }
        drawEventRails(canvas, left, right, bottom)
        drawUserEventMarkers(canvas, left, right, bottom, windowStart, windowEnd)
        drawFoodEventMarkers(canvas, left, right, bottom, windowStart, windowEnd)
        drawSelection(canvas, left, right, top, bottom, windowStart, windowEnd)
    }

    fun selectAt(x: Float, y: Float) {
        val (start, end) = windowBounds()
        val eventIndex = nearestEventIndex(x, y, start, end)
        val foodEventIndex = nearestFoodEventIndex(x, y, start, end)
        when {
            eventIndex != null && foodEventIndex != null -> {
                val bottom = height - 34f.dp
                if (abs(y - foodEventRailY(bottom)) <= abs(y - eventRailY(bottom))) {
                    selectFoodEvent(foodEventIndex)
                } else {
                    selectUserEvent(eventIndex)
                }
            }
            foodEventIndex != null -> selectFoodEvent(foodEventIndex)
            eventIndex != null -> selectUserEvent(eventIndex)
            else -> selectAtX(x)
        }
    }

    fun selectFoodEventById(id: String): Boolean {
        val index = foodEvents.indexOfFirst { it.id == id }
        if (index < 0) return false
        selectFoodEvent(index)
        return true
    }

    fun selectUserEventById(id: String): Boolean {
        val index = userEvents.indexOfFirst { it.id == id }
        if (index < 0) return false
        selectUserEvent(index)
        return true
    }

    private fun selectFoodEvent(index: Int) {
        if (index !in foodEvents.indices) return
        removeCallbacks(autoDismissRunnable)
        if (!inspectionActive || observationProgress < 0.99f) startObservation()
        val changed = selectedFoodEventIndex != index
        selectedIndex = -1
        selectedUserEventIndex = -1
        selectedFoodEventIndex = index
        celestialRotationAnimator?.cancel()
        celestialRotationProgress = 0f
        if (changed) {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            startSelectionFlare()
        }
        if (changed || foodMouthAnimator?.isRunning != true) startFoodMouthAnimation()
        invalidate()
    }

    private fun selectUserEvent(index: Int) {
        if (index !in userEvents.indices) return
        removeCallbacks(autoDismissRunnable)
        if (!inspectionActive || observationProgress < 0.99f) startObservation()
        val changed = selectedUserEventIndex != index
        selectedIndex = -1
        selectedUserEventIndex = index
        selectedFoodEventIndex = -1
        foodMouthAnimator?.cancel()
        foodMouthProgress = 1f
        if (changed) {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            startSelectionFlare()
        }
        if (changed || celestialRotationAnimator?.isRunning != true) startCelestialMotion()
        invalidate()
    }

    fun selectAtX(x: Float) {
        if (readings.isEmpty()) return
        removeCallbacks(autoDismissRunnable)
        if (!inspectionActive || observationProgress < 0.99f) startObservation()
        val (start, end) = windowBounds()
        val left = plotLeft()
        val right = plotRight()
        val previousSelection = selectedIndex
        selectedUserEventIndex = -1
        selectedFoodEventIndex = -1
        foodMouthAnimator?.cancel()
        foodMouthProgress = 1f
        val index = readings.indices.minByOrNull { index ->
            abs(displayXFor(readings[index].measuredAtMillis, left, right, start, end) - x)
        } ?: return
        selectedIndex = index
        if (index != previousSelection) {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            startSelectionFlare()
            startCelestialMotion()
        } else if (celestialRotationAnimator?.isRunning != true) {
            startCelestialMotion()
        }
        // Redraw on every move, including between samples, so the cursor stays under the finger.
        invalidate()
    }

    fun endInspection() {
        if (!inspectionActive) return
        removeCallbacks(autoDismissRunnable)
        val holdMillis = if (selectedFoodEventIndex >= 0 || selectedUserEventIndex >= 0) {
            EVENT_ANIMATION_DURATION_MILLIS
        } else {
            INSPECTION_HOLD_AFTER_RELEASE_MILLIS
        }
        postDelayed(autoDismissRunnable, holdMillis)
    }

    fun isInspectionActive(): Boolean = inspectionActive

    fun holdAmbientVisitorAt(x: Float, y: Float): Boolean {
        if (!photoBackgroundEnabled || isGlucoseDetailActive() || !animationsEnabled()) return false
        val hit = ambientVisitorHits.asReversed().firstOrNull { visitor ->
            hypot(visitor.x - x, visitor.y - y) <= visitor.hitRadius
        } ?: return false
        heldAmbientVisitor = hit
        starTwinkleAnimator?.pause()
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        invalidate()
        return true
    }

    fun releaseAmbientVisitor(): Boolean {
        if (heldAmbientVisitor == null) return false
        heldAmbientVisitor = null
        val animator = starTwinkleAnimator
        if (animator?.isPaused == true) {
            animator.resume()
        } else {
            ensureStarTwinkleAnimation()
        }
        invalidate()
        return true
    }

    fun isBlankAt(x: Float, y: Float): Boolean {
        if (readings.isEmpty() && userEvents.isEmpty() && foodEvents.isEmpty()) return true
        val (start, end) = windowBounds()
        if (nearestEventIndex(x, y, start, end) != null) return false
        if (nearestFoodEventIndex(x, y, start, end) != null) return false
        if (readings.isEmpty()) return true
        val top = 10f.dp
        val bottom = height - 34f.dp
        val nearestDistance = readings.minOf { reading ->
            hypot(
                displayXFor(reading.measuredAtMillis, plotLeft(), plotRight(), start, end) - x,
                yForValue(reading.valueMmolL, top, bottom) - y
            )
        }
        return nearestDistance > EMPTY_TAP_DISTANCE_DP.dp
    }

    fun dismissInspection() {
        if (!inspectionActive) return
        removeCallbacks(autoDismissRunnable)
        observationAnimator?.cancel()
        if (!animationsEnabled()) {
            clearInspection()
            return
        }
        observationAnimator = ValueAnimator.ofFloat(observationProgress, 0f).apply {
            duration = OBSERVATION_EXIT_DURATION_MILLIS
            interpolator = DecelerateInterpolator(1.4f)
            addUpdateListener { animator ->
                observationProgress = animator.animatedValue as Float
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: android.animation.Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (!cancelled) clearInspection()
                }
            })
            start()
        }
    }

    private fun startObservation() {
        inspectionActive = true
        observationAnimator?.cancel()
        if (!animationsEnabled()) {
            observationProgress = 1f
            invalidate()
            return
        }
        observationAnimator = ValueAnimator.ofFloat(observationProgress, 1f).apply {
            duration = OBSERVATION_ENTER_DURATION_MILLIS
            interpolator = DecelerateInterpolator(1.45f)
            addUpdateListener { animator ->
                observationProgress = animator.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun startSelectionFlare() {
        selectionFlareAnimator?.cancel()
        if (!animationsEnabled()) {
            selectionFlareProgress = 1f
            return
        }
        selectionFlareProgress = 0f
        selectionFlareAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = SELECTION_FLARE_DURATION_MILLIS
            interpolator = DecelerateInterpolator(1.15f)
            addUpdateListener { animator ->
                selectionFlareProgress = animator.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun startFoodMouthAnimation() {
        foodMouthAnimator?.cancel()
        if (!animationsEnabled()) {
            foodMouthProgress = FOOD_MOUTH_ACCESSIBLE_SELECTED_PROGRESS
            invalidate()
            return
        }
        foodMouthProgress = 0f
        foodMouthAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = EVENT_ANIMATION_DURATION_MILLIS
            interpolator = LinearInterpolator()
            addUpdateListener { animator ->
                foodMouthProgress = animator.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun startCelestialMotion() {
        celestialRotationAnimator?.cancel()
        celestialRotationProgress = 0f
        val selectedReading = readings.getOrNull(selectedIndex)
        val selectedEvent = userEvents.getOrNull(selectedUserEventIndex)
        if (selectedEvent == null && (photoBackgroundEnabled || selectedReading == null)) {
            ensureStarTwinkleAnimation()
            invalidate()
            return
        }
        if (!animationsEnabled()) {
            celestialRotationProgress = if (selectedEvent != null) {
                EVENT_ACCESSIBLE_SELECTED_PROGRESS
            } else {
                0f
            }
            invalidate()
            return
        }
        val durationMillis = if (selectedEvent != null) {
            EVENT_ANIMATION_DURATION_MILLIS
        } else when (selectedReading?.let { celestialKind(it.valueMmolL) }) {
            CelestialKind.BLACK_HOLE -> BLACK_HOLE_ROTATION_DURATION_MILLIS
            CelestialKind.SUN -> SUN_ROTATION_DURATION_MILLIS
            CelestialKind.MARS -> MARS_ROTATION_DURATION_MILLIS
            CelestialKind.EARTH, null -> EARTH_ROTATION_DURATION_MILLIS
        }
        celestialRotationAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMillis
            interpolator = LinearInterpolator()
            repeatCount = if (selectedEvent != null) 0 else ValueAnimator.INFINITE
            addUpdateListener { animator ->
                celestialRotationProgress = animator.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun clearInspection() {
        removeCallbacks(autoDismissRunnable)
        celestialRotationAnimator?.cancel()
        celestialRotationProgress = 0f
        inspectionActive = false
        observationProgress = 0f
        selectedIndex = -1
        selectedUserEventIndex = -1
        selectedFoodEventIndex = -1
        foodMouthAnimator?.cancel()
        foodMouthProgress = 1f
        invalidate()
    }

    private fun isGlucoseDetailActive(): Boolean =
        inspectionActive && selectedIndex in readings.indices

    private fun drawTargetZone(canvas: Canvas, left: Float, right: Float, top: Float, bottom: Float) {
        val targetFillColor = ContextCompat.getColor(context, R.color.chart_target_zone_fill)
        val startColor = if (photoBackgroundEnabled) 0x184CAC87 else targetFillColor
        val endColor = if (photoBackgroundEnabled) {
            0x084CAC87
        } else {
            withAlpha(targetFillColor, (Color.alpha(targetFillColor) / 3).coerceAtLeast(1))
        }
        targetPaint.shader = LinearGradient(0f, top, 0f, bottom, startColor, endColor, Shader.TileMode.CLAMP)
        canvas.drawRect(left, top, right, bottom, targetPaint)
        targetPaint.shader = null
    }

    private fun drawObservationBackdrop(
        canvas: Canvas,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        start: Long,
        end: Long
    ) {
        if (!photoBackgroundEnabled) return
        if (observationProgress <= 0f) return
        val reading = readings.getOrNull(selectedIndex)
        val selectedEvent = userEvents.getOrNull(selectedUserEventIndex)
        val selectedFoodEvent = foodEvents.getOrNull(selectedFoodEventIndex)
        if (reading == null && selectedEvent == null && selectedFoodEvent == null) return
        val centerX = when {
            reading != null -> displayXFor(reading.measuredAtMillis, left, right, start, end)
            selectedEvent != null -> {
                val selectedCluster = visualEventClusters(left, right, start, end)
                    .firstOrNull { selectedUserEventIndex in it.eventIndices }
                xFor(
                    selectedCluster?.anchorTimeMillis ?: selectedEvent.occurredAtMillis,
                    left,
                    right,
                    start,
                    end
                )
            }
            else -> {
                val selectedCluster = visualFoodEventClusters(left, right, start, end)
                    .firstOrNull { selectedFoodEventIndex in it.eventIndices }
                xFor(
                    selectedCluster?.anchorTimeMillis ?: checkNotNull(selectedFoodEvent).occurredAtMillis,
                    left,
                    right,
                    start,
                    end
                )
            }
        }
        val centerY = when {
            reading != null -> yForValue(reading.valueMmolL, top, bottom)
            selectedFoodEvent != null -> foodEventRailY(bottom)
            else -> eventRailY(bottom)
        }
        val plotWidth = right - left
        val plotHeight = bottom - top
        val deepSpaceRadius = hypot(plotWidth, plotHeight) * 0.66f
        val scrimAlpha = (PHOTO_OBSERVATION_SCRIM_ALPHA * observationProgress).roundToInt()
        val backdropLayer = canvas.saveLayer(left, top, right, bottom, null)

        observationScrimPaint.shader = RadialGradient(
            centerX,
            centerY,
            deepSpaceRadius,
            intArrayOf(
                Color.argb(scrimAlpha, 8, 24, 38),
                Color.argb((scrimAlpha * 0.88f).roundToInt(), 12, 32, 48),
                Color.argb((scrimAlpha * 0.46f).roundToInt(), 18, 44, 62),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.48f, 0.82f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(left, top, right, bottom, observationScrimPaint)
        observationScrimPaint.shader = null

        // A diagonal blue-violet dust lane borrows the depth of a galaxy photograph without
        // replacing the user's portrait with a stock space texture.
        nebulaPaint.shader = LinearGradient(
            left,
            bottom,
            right,
            top,
            intArrayOf(
                Color.TRANSPARENT,
                Color.argb((20 * observationProgress).roundToInt(), 35, 51, 124),
                Color.argb((46 * observationProgress).roundToInt(), 65, 75, 173),
                Color.argb((30 * observationProgress).roundToInt(), 28, 114, 145),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.34f, 0.5f, 0.66f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(left, top, right, bottom, nebulaPaint)

        nebulaPaint.shader = RadialGradient(
            centerX - plotWidth * 0.08f,
            centerY - plotHeight * 0.1f,
            plotWidth * 0.58f,
            intArrayOf(
                Color.argb((42 * observationProgress).roundToInt(), 32, 91, 143),
                Color.argb((24 * observationProgress).roundToInt(), 50, 48, 121),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(
            centerX - plotWidth * 0.08f,
            centerY - plotHeight * 0.1f,
            plotWidth * 0.58f,
            nebulaPaint
        )

        nebulaPaint.shader = RadialGradient(
            right - plotWidth * 0.18f,
            bottom - plotHeight * 0.15f,
            plotWidth * 0.42f,
            intArrayOf(
                Color.argb((24 * observationProgress).roundToInt(), 133, 66, 50),
                Color.argb((10 * observationProgress).roundToInt(), 86, 47, 73),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(
            right - plotWidth * 0.18f,
            bottom - plotHeight * 0.15f,
            plotWidth * 0.42f,
            nebulaPaint
        )
        nebulaPaint.shader = null

        starDust.forEachIndexed { index, dust ->
            val dustX = left + plotWidth * dust.first
            val dustY = top + plotHeight * dust.second
            val distanceFade = (1f - hypot(
                (dustX - centerX) / plotWidth,
                (dustY - centerY) / plotHeight
            ) * 1.16f).coerceIn(0f, 1f)
            val anchorBoost = if (index % 13 == 0) 1.65f else 1f
            val alpha = ((36 + index % 5 * 12) * anchorBoost * distanceFade * observationProgress)
                .roundToInt()
                .coerceIn(0, 150)
            starDustPaint.color = Color.argb(alpha, 201, 235, 244)
            val radius = dust.third.dp * if (index % 13 == 0) 1.45f else 1f
            canvas.drawCircle(dustX, dustY, radius, starDustPaint)
            if (index % 13 == 0) {
                starDustPaint.strokeWidth = 0.45f.dp
                canvas.drawLine(dustX - 2.2f.dp, dustY, dustX + 2.2f.dp, dustY, starDustPaint)
                canvas.drawLine(dustX, dustY - 2.2f.dp, dustX, dustY + 2.2f.dp, starDustPaint)
            }
        }

        val lensRadius = TELESCOPE_VISUAL_RADIUS_DP.dp
        telescopeGlowPaint.shader = RadialGradient(
            centerX,
            centerY,
            lensRadius,
            intArrayOf(
                Color.argb((58 * observationProgress).roundToInt(), 66, 196, 220),
                Color.argb((22 * observationProgress).roundToInt(), 45, 129, 176),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.56f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(centerX, centerY, lensRadius, telescopeGlowPaint)
        telescopeGlowPaint.shader = null

        // Fade the whole cosmic treatment into the portrait on all four sides so observation
        // mode never reads as a rectangular card, including when an edge reading is selected.
        backdropEdgePaint.shader = LinearGradient(
            0f,
            top,
            0f,
            bottom,
            intArrayOf(Color.TRANSPARENT, Color.WHITE, Color.WHITE, Color.TRANSPARENT),
            floatArrayOf(0f, 0.12f, 0.88f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(left, top, right, bottom, backdropEdgePaint)
        backdropEdgePaint.shader = LinearGradient(
            left,
            0f,
            right,
            0f,
            intArrayOf(Color.TRANSPARENT, Color.WHITE, Color.WHITE, Color.TRANSPARENT),
            floatArrayOf(0f, 0.18f, 0.82f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(left, top, right, bottom, backdropEdgePaint)
        backdropEdgePaint.shader = null
        canvas.restoreToCount(backdropLayer)
    }

    private fun drawGrid(canvas: Canvas, left: Float, right: Float, top: Float, bottom: Float) {
        if (photoBackgroundEnabled) {
            gridPaint.color = withAlpha(photoAccentColor, PHOTO_RESTING_GRID_ALPHA)
            gridPaint.pathEffect = DashPathEffect(floatArrayOf(2f.dp, 7f.dp), 0f)
            listOf(3.0, 6.0, 9.0, 12.0).forEach { value ->
                val y = yForValue(value, top, bottom)
                canvas.drawLine(left, y, right, y, gridPaint)
            }
            gridPaint.pathEffect = null
        } else {
            listOf(0.0, 3.0, 6.0, 9.0, 12.0, 15.0).forEach { value ->
                val y = yForValue(value, top, bottom)
                gridPaint.color = ContextCompat.getColor(context, R.color.chart_grid)
                canvas.drawLine(left, y, right, y, gridPaint)
            }
        }
        val plainDashColor = withAlpha(ContextCompat.getColor(context, R.color.chart_dash), 184)
        dashPaint.color = plainDashColor
        dashPaint.pathEffect = DashPathEffect(floatArrayOf(3f.dp, 4f.dp), 0f)
        listOf(targetLow, targetHigh).forEach { target ->
            val y = yForValue(target, top, bottom)
            canvas.drawLine(left, y, right, y, dashPaint)
            photoSegmentAtY(left, right, y)?.let { (photoLeft, photoRight) ->
                dashPaint.color = withAlpha(photoAccentColor, 215)
                canvas.drawLine(photoLeft, y, photoRight, y, dashPaint)
                dashPaint.color = plainDashColor
            }
        }
        dashPaint.pathEffect = null
    }

    private fun drawAmbientSkyVisitors(
        canvas: Canvas,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float
    ) {
        ambientVisitorHits.clear()
        if (!photoBackgroundEnabled || isGlucoseDetailActive() || !animationsEnabled()) return
        val save = canvas.save()
        canvas.clipRect(left, top, right, bottom)
        TrendAmbientMotionPolicy.ambientVisitors(starTwinkleProgress, ambientCycleIndex).forEach { visitor ->
            drawCelestialVisitor(canvas, left, right, top, bottom, visitor)
        }
        drawHeldAmbientVisitorLabel(canvas, left, right, top)
        canvas.restoreToCount(save)
    }

    private fun drawMeteorShower(
        canvas: Canvas,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        visitorProgress: Float
    ) {
        val count = 2 + (TrendAmbientMotionPolicy.sample(ambientCycleIndex, 0, 4) * 3f)
            .toInt().coerceIn(0, 2)
        repeat(count) { index ->
            val start = index * 0.07f
            val progress = ((visitorProgress - start) / (1f - start)).takeIf { it in 0f..1f }
                ?: return@repeat
            val eased = progress * (1.86f - 0.86f * progress)
            val startX = left - 10f.dp +
                (right - left) * 0.72f * TrendAmbientMotionPolicy.sample(ambientCycleIndex, index, 3)
            val startY = top + 7f.dp +
                minOf(54f.dp, (bottom - top) * 0.34f) *
                TrendAmbientMotionPolicy.sample(ambientCycleIndex, index, 4)
            val travelX = 58f.dp + 44f.dp * TrendAmbientMotionPolicy.sample(ambientCycleIndex, index, 5)
            val travelY = 18f.dp + 30f.dp * TrendAmbientMotionPolicy.sample(ambientCycleIndex, index, 6)
            val x = startX + travelX * eased
            val y = startY + travelY * eased
            val distance = hypot(travelX, travelY).coerceAtLeast(1f)
            val tailLength = 18f.dp + 13f.dp * TrendAmbientMotionPolicy.sample(ambientCycleIndex, index, 7)
            val tailX = x - travelX / distance * tailLength
            val tailY = y - travelY / distance * tailLength
            val envelope = sin(Math.PI * progress).toFloat().coerceAtLeast(0f)
            val alpha = (108f * envelope).roundToInt()

            ambientTrailPaint.shader = LinearGradient(
                tailX,
                tailY,
                x,
                y,
                Color.TRANSPARENT,
                Color.argb(alpha, 220, 253, 255),
                Shader.TileMode.CLAMP
            )
            ambientTrailPaint.strokeWidth = (0.42f +
                0.24f * TrendAmbientMotionPolicy.sample(ambientCycleIndex, index, 8)).dp
            canvas.drawLine(tailX, tailY, x, y, ambientTrailPaint)
            ambientTrailPaint.shader = null
            ambientFillPaint.color = Color.argb((156f * envelope).roundToInt(), 240, 255, 255)
            canvas.drawCircle(x, y, 0.48f.dp, ambientFillPaint)
            registerAmbientVisitorHit(
                key = "meteor-$ambientCycleIndex-$index",
                name = "流星",
                x = x,
                y = y,
                visualRadius = 4.5f.dp,
                envelope = envelope
            )
        }
    }

    private fun drawAbstractComet(
        canvas: Canvas,
        left: Float,
        right: Float,
        top: Float,
        progress: Float
    ) {
        val eased = progress * (1.16f - 0.16f * progress)
        val x = left - 22f.dp + (right - left + 44f.dp) * eased
        val y = top + 43f.dp +
            22f.dp * TrendAmbientMotionPolicy.sample(ambientCycleIndex, 0, 12) +
            sin(Math.PI * progress).toFloat() * 12f.dp
        val envelope = (sin(Math.PI * progress).toFloat() * 2.1f).coerceIn(0f, 1f)
        val radius = 1.75f.dp
        val tailLength = 18f.dp
        val save = canvas.save()
        canvas.translate(x, y)
        canvas.rotate(4.5f)

        ambientFillPaint.shader = LinearGradient(
            -tailLength,
            0f,
            radius,
            0f,
            Color.TRANSPARENT,
            Color.argb((154f * envelope).roundToInt(), 204, 249, 255),
            Shader.TileMode.CLAMP
        )
        ambientPath.reset()
        ambientPath.moveTo(-tailLength, -radius * 0.45f)
        ambientPath.quadTo(-tailLength * 0.42f, -radius * 2.1f, radius * 0.9f, -radius * 0.22f)
        ambientPath.quadTo(-tailLength * 0.38f, radius * 1.08f, -tailLength, radius * 0.5f)
        ambientPath.close()
        canvas.drawPath(ambientPath, ambientFillPaint)
        ambientFillPaint.shader = null

        ambientTrailPaint.shader = LinearGradient(
            -tailLength * 1.12f,
            radius * 0.78f,
            radius,
            0f,
            Color.TRANSPARENT,
            Color.argb((205f * envelope).roundToInt(), 169, 244, 255),
            Shader.TileMode.CLAMP
        )
        ambientTrailPaint.strokeWidth = 0.5f.dp
        ambientPath.reset()
        ambientPath.moveTo(-tailLength * 1.12f, radius * 0.78f)
        ambientPath.quadTo(-tailLength * 0.4f, radius * 0.3f, radius, 0f)
        canvas.drawPath(ambientPath, ambientTrailPaint)
        ambientTrailPaint.shader = null

        ambientPath.reset()
        ambientPath.moveTo(radius * 1.15f, 0f)
        ambientPath.lineTo(radius * 0.28f, -radius)
        ambientPath.lineTo(-radius * 0.82f, -radius * 0.5f)
        ambientPath.lineTo(-radius * 0.92f, radius * 0.36f)
        ambientPath.lineTo(radius * 0.1f, radius)
        ambientPath.close()
        ambientFillPaint.color = Color.argb((242f * envelope).roundToInt(), 224, 252, 255)
        canvas.drawPath(ambientPath, ambientFillPaint)
        ambientStrokePaint.color = Color.argb((205f * envelope).roundToInt(), 92, 205, 233)
        ambientStrokePaint.strokeWidth = 0.52f.dp
        canvas.drawPath(ambientPath, ambientStrokePaint)
        canvas.restoreToCount(save)
        registerAmbientVisitorHit(
            key = "comet-$ambientCycleIndex",
            name = "彗星",
            x = x,
            y = y,
            visualRadius = 9f.dp,
            envelope = envelope
        )
    }

    private fun drawAbstractFlyingHero(
        canvas: Canvas,
        left: Float,
        right: Float,
        top: Float,
        progress: Float
    ) {
        val x = left - 15f.dp + (right - left + 30f.dp) * progress
        val y = top + 52f.dp +
            24f.dp * TrendAmbientMotionPolicy.sample(ambientCycleIndex, 0, 40) -
            sin(Math.PI * progress).toFloat() * 12f.dp
        val envelope = (sin(Math.PI * progress).toFloat() * 2.4f).coerceIn(0f, 1f)
        val unit = 0.62f.dp

        ambientTrailPaint.shader = LinearGradient(
            x - 16f.dp,
            y,
            x,
            y,
            Color.TRANSPARENT,
            Color.argb((92f * envelope).roundToInt(), 198, 245, 255),
            Shader.TileMode.CLAMP
        )
        ambientTrailPaint.strokeWidth = 0.55f.dp
        canvas.drawLine(x - 16f.dp, y + unit, x - 3f * unit, y, ambientTrailPaint)
        ambientTrailPaint.shader = null

        val save = canvas.save()
        canvas.translate(x, y)
        canvas.rotate(-6.5f)
        ambientPath.reset()
        ambientPath.moveTo(12f * unit, -2f * unit)
        ambientPath.lineTo(5f * unit, -2f * unit)
        ambientPath.quadTo(4f * unit, -5.2f * unit, 1.7f * unit, -6.5f * unit)
        ambientPath.lineTo(0.7f * unit, -3.7f * unit)
        ambientPath.quadTo(-1.8f * unit, -3f * unit, -3.3f * unit, -1.7f * unit)
        ambientPath.lineTo(-10f * unit, -5f * unit)
        ambientPath.lineTo(-6f * unit, -0.7f * unit)
        ambientPath.lineTo(-12f * unit, 2.6f * unit)
        ambientPath.lineTo(-4.4f * unit, 1.6f * unit)
        ambientPath.lineTo(-9f * unit, 6f * unit)
        ambientPath.lineTo(-1.4f * unit, 3f * unit)
        ambientPath.quadTo(1.8f * unit, 2.2f * unit, 4f * unit, 0.1f * unit)
        ambientPath.close()
        ambientFillPaint.color = Color.argb((242f * envelope).roundToInt(), 233, 246, 248)
        canvas.drawPath(ambientPath, ambientFillPaint)
        ambientStrokePaint.color = Color.argb((205f * envelope).roundToInt(), 105, 190, 222)
        ambientStrokePaint.strokeWidth = 0.45f.dp
        canvas.drawPath(ambientPath, ambientStrokePaint)

        ambientPath.reset()
        ambientPath.moveTo(-5f * unit, -1.5f * unit)
        ambientPath.lineTo(3f * unit, -2.2f * unit)
        ambientPath.lineTo(1.2f * unit, 2.2f * unit)
        ambientPath.lineTo(-4.8f * unit, 1.3f * unit)
        ambientPath.close()
        ambientFillPaint.color = Color.argb((238f * envelope).roundToInt(), 239, 73, 98)
        canvas.drawPath(ambientPath, ambientFillPaint)
        ambientFillPaint.color = Color.argb((255f * envelope).roundToInt(), 115, 234, 255)
        canvas.drawCircle(unit, -0.25f * unit, 0.95f * unit, ambientFillPaint)
        canvas.restoreToCount(save)
        registerAmbientVisitorHit(
            key = "flying-hero-$ambientCycleIndex",
            name = "奥特曼",
            x = x,
            y = y,
            visualRadius = 10f.dp,
            envelope = envelope
        )
    }

    private fun drawCelestialVisitor(
        canvas: Canvas,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        visitor: TrendAmbientMotionPolicy.CelestialVisitorState
    ) {
        val progress = visitor.progress
        val envelope = (sin(Math.PI * progress).toFloat() * 2.25f).coerceIn(0f, 1f)
        val chartWidth = right - left
        val chartHeight = bottom - top
        val pathSeed = visitor.kind.ordinal
        val lane = TrendAmbientMotionPolicy.sample(ambientCycleIndex, pathSeed, 73)
        when (visitor.kind) {
            TrendAmbientMotionPolicy.CelestialVisitor.METEOR_SHOWER -> {
                drawMeteorShower(canvas, left, right, top, bottom, progress)
            }
            TrendAmbientMotionPolicy.CelestialVisitor.COMET -> {
                drawAbstractComet(canvas, left, right, top, progress)
            }
            TrendAmbientMotionPolicy.CelestialVisitor.ULTRAMAN -> {
                drawAbstractFlyingHero(canvas, left, right, top, progress)
            }
            TrendAmbientMotionPolicy.CelestialVisitor.ASTEROID -> {
                val x = left - 11f.dp + (chartWidth + 22f.dp) * progress
                val y = top + chartHeight * (0.18f + lane * 0.2f) +
                    sin(Math.PI * progress).toFloat() * 7f.dp
                drawCompactAsteroid(canvas, x, y, progress, envelope)
                registerAmbientVisitorHit(
                    "celestial-${visitor.kind}-$ambientCycleIndex",
                    visitor.kind.displayName,
                    x,
                    y,
                    7.5f.dp,
                    envelope
                )
            }
            TrendAmbientMotionPolicy.CelestialVisitor.RINGED_PLANET -> {
                val x = right + 14f.dp - (chartWidth + 28f.dp) * progress
                val y = top + chartHeight * (0.29f + lane * 0.19f) -
                    sin(Math.PI * progress).toFloat() * 5f.dp
                drawCompactRingedPlanet(canvas, x, y, progress, envelope)
                registerAmbientVisitorHit(
                    "celestial-${visitor.kind}-$ambientCycleIndex",
                    visitor.kind.displayName,
                    x,
                    y,
                    10f.dp,
                    envelope
                )
            }
            TrendAmbientMotionPolicy.CelestialVisitor.SATELLITE -> {
                val x = left - 14f.dp + (chartWidth + 28f.dp) * progress
                val y = top + chartHeight * (0.45f + lane * 0.18f) -
                    sin(Math.PI * progress).toFloat() * 9f.dp
                drawCompactSatellite(canvas, x, y, progress, envelope)
                registerAmbientVisitorHit(
                    "celestial-${visitor.kind}-$ambientCycleIndex",
                    visitor.kind.displayName,
                    x,
                    y,
                    11f.dp,
                    envelope
                )
            }
            TrendAmbientMotionPolicy.CelestialVisitor.PULSAR -> {
                val x = right + 11f.dp - (chartWidth + 22f.dp) * progress
                val y = top + chartHeight * (0.13f + lane * 0.22f) +
                    sin(Math.PI * progress).toFloat() * 8f.dp
                drawCompactPulsar(canvas, x, y, progress, envelope)
                registerAmbientVisitorHit(
                    "celestial-${visitor.kind}-$ambientCycleIndex",
                    visitor.kind.displayName,
                    x,
                    y,
                    9f.dp,
                    envelope
                )
            }
            TrendAmbientMotionPolicy.CelestialVisitor.SUPERNOVA -> {
                val x = left + chartWidth * (0.24f + lane * 0.5f)
                val y = top + chartHeight * (0.28f +
                    TrendAmbientMotionPolicy.sample(ambientCycleIndex, pathSeed, 74) * 0.34f)
                drawCompactSupernova(canvas, x, y, progress, envelope)
                registerAmbientVisitorHit(
                    "celestial-${visitor.kind}-$ambientCycleIndex",
                    visitor.kind.displayName,
                    x,
                    y,
                    10f.dp,
                    envelope
                )
            }
            TrendAmbientMotionPolicy.CelestialVisitor.SPIRAL_GALAXY -> {
                val x = right + 13f.dp - (chartWidth + 26f.dp) * progress
                val y = top + chartHeight * (0.56f + lane * 0.18f) -
                    sin(Math.PI * progress).toFloat() * 6f.dp
                drawCompactSpiralGalaxy(canvas, x, y, progress, envelope)
                registerAmbientVisitorHit(
                    "celestial-${visitor.kind}-$ambientCycleIndex",
                    visitor.kind.displayName,
                    x,
                    y,
                    10f.dp,
                    envelope
                )
            }
            TrendAmbientMotionPolicy.CelestialVisitor.STARSHIP -> {
                val x = left - 15f.dp + (chartWidth + 30f.dp) * progress
                val y = top + chartHeight * (0.36f + lane * 0.22f) -
                    sin(Math.PI * progress).toFloat() * 7f.dp
                drawCompactStarship(canvas, x, y, progress, envelope)
                registerAmbientVisitorHit(
                    "celestial-${visitor.kind}-$ambientCycleIndex",
                    visitor.kind.displayName,
                    x,
                    y,
                    12f.dp,
                    envelope
                )
            }
        }
    }

    private fun drawCompactAsteroid(
        canvas: Canvas,
        x: Float,
        y: Float,
        progress: Float,
        envelope: Float
    ) {
        val radius = 3.7f.dp
        val save = canvas.save()
        canvas.translate(x, y)
        canvas.rotate(progress * 690f)
        ambientFillPaint.shader = RadialGradient(
            -radius * 0.3f,
            -radius * 0.34f,
            radius * 1.75f,
            intArrayOf(
                Color.argb((245f * envelope).roundToInt(), 190, 174, 145),
                Color.argb((238f * envelope).roundToInt(), 92, 91, 92),
                Color.argb((225f * envelope).roundToInt(), 35, 42, 50)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        ambientPath.reset()
        ambientPath.moveTo(-radius * 0.92f, -radius * 0.24f)
        ambientPath.lineTo(-radius * 0.42f, -radius * 0.96f)
        ambientPath.lineTo(radius * 0.34f, -radius * 0.82f)
        ambientPath.lineTo(radius, -radius * 0.12f)
        ambientPath.lineTo(radius * 0.72f, radius * 0.76f)
        ambientPath.lineTo(-radius * 0.08f, radius)
        ambientPath.lineTo(-radius * 0.86f, radius * 0.48f)
        ambientPath.close()
        canvas.drawPath(ambientPath, ambientFillPaint)
        ambientFillPaint.shader = null
        ambientStrokePaint.color = Color.argb((205f * envelope).roundToInt(), 122, 230, 239)
        ambientStrokePaint.strokeWidth = 0.55f.dp
        canvas.drawPath(ambientPath, ambientStrokePaint)
        ambientFillPaint.color = Color.argb((120f * envelope).roundToInt(), 35, 43, 50)
        canvas.drawCircle(-radius * 0.28f, -radius * 0.2f, radius * 0.23f, ambientFillPaint)
        canvas.drawCircle(radius * 0.35f, radius * 0.32f, radius * 0.16f, ambientFillPaint)
        canvas.restoreToCount(save)
    }

    private fun drawCompactRingedPlanet(
        canvas: Canvas,
        x: Float,
        y: Float,
        progress: Float,
        envelope: Float
    ) {
        val radius = 3.8f.dp
        val save = canvas.save()
        canvas.translate(x, y)
        canvas.rotate(-9f + sin(progress * Math.PI * 2.0).toFloat() * 4f)
        val ring = RectF(-radius * 2f, -radius * 0.55f, radius * 2f, radius * 0.55f)
        ambientStrokePaint.color = Color.argb((206f * envelope).roundToInt(), 145, 240, 247)
        ambientStrokePaint.strokeWidth = 0.72f.dp
        canvas.drawOval(ring, ambientStrokePaint)
        ambientFillPaint.shader = RadialGradient(
            -radius * 0.32f,
            -radius * 0.36f,
            radius * 1.45f,
            intArrayOf(
                Color.argb((255f * envelope).roundToInt(), 255, 221, 133),
                Color.argb((245f * envelope).roundToInt(), 201, 123, 49),
                Color.argb((230f * envelope).roundToInt(), 101, 55, 39)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(0f, 0f, radius, ambientFillPaint)
        ambientFillPaint.shader = null
        ambientStrokePaint.color = Color.argb((222f * envelope).roundToInt(), 201, 250, 250)
        canvas.drawArc(ring, 4f, 172f, false, ambientStrokePaint)
        canvas.restoreToCount(save)
    }

    private fun drawCompactSatellite(
        canvas: Canvas,
        x: Float,
        y: Float,
        progress: Float,
        envelope: Float
    ) {
        val unit = 1f.dp
        val save = canvas.save()
        canvas.translate(x, y)
        canvas.rotate(-7f + progress * 13f)
        ambientFillPaint.color = Color.argb((238f * envelope).roundToInt(), 27, 107, 166)
        canvas.drawRect(-11.2f * unit, -3.7f * unit, -4f * unit, 3.7f * unit, ambientFillPaint)
        canvas.drawRect(4f * unit, -3.7f * unit, 11.2f * unit, 3.7f * unit, ambientFillPaint)
        ambientStrokePaint.color = Color.argb((214f * envelope).roundToInt(), 151, 239, 250)
        ambientStrokePaint.strokeWidth = 0.45f.dp
        listOf(-8.8f, -6.4f, 6.4f, 8.8f).forEach { panelX ->
            canvas.drawLine(panelX * unit, -3.6f * unit, panelX * unit, 3.6f * unit, ambientStrokePaint)
        }
        canvas.drawLine(-11f * unit, 0f, -4f * unit, 0f, ambientStrokePaint)
        canvas.drawLine(4f * unit, 0f, 11f * unit, 0f, ambientStrokePaint)

        ambientFillPaint.color = Color.argb((252f * envelope).roundToInt(), 221, 174, 82)
        canvas.drawRoundRect(
            RectF(-4.1f * unit, -3.2f * unit, 4.1f * unit, 3.2f * unit),
            1f.dp,
            1f.dp,
            ambientFillPaint
        )
        ambientFillPaint.color = Color.argb((250f * envelope).roundToInt(), 231, 246, 248)
        canvas.drawCircle(0f, 0f, 1.55f.dp, ambientFillPaint)
        ambientStrokePaint.color = Color.argb((230f * envelope).roundToInt(), 87, 215, 236)
        canvas.drawLine(0f, -3.1f * unit, 0f, -5.8f * unit, ambientStrokePaint)
        ambientPath.reset()
        ambientPath.moveTo(-3.6f * unit, -7.7f * unit)
        ambientPath.quadTo(0f, -3.9f * unit, 3.6f * unit, -7.7f * unit)
        ambientPath.quadTo(0f, -9f * unit, -3.6f * unit, -7.7f * unit)
        ambientPath.close()
        ambientFillPaint.color = Color.argb((242f * envelope).roundToInt(), 226, 244, 247)
        canvas.drawPath(ambientPath, ambientFillPaint)
        ambientFillPaint.color = Color.argb(
            ((120f + 135f * abs(sin(progress * Math.PI * 12.0)).toFloat()) * envelope).roundToInt(),
            255,
            87,
            111
        )
        canvas.drawCircle(0f, -8.4f * unit, 0.85f.dp, ambientFillPaint)
        canvas.restoreToCount(save)
    }

    private fun drawCompactPulsar(
        canvas: Canvas,
        x: Float,
        y: Float,
        progress: Float,
        envelope: Float
    ) {
        val coreRadius = 2.25f.dp
        val beam = 9f.dp
        val save = canvas.save()
        canvas.translate(x, y)
        canvas.rotate(progress * 740f)
        ambientStrokePaint.color = Color.argb((128f * envelope).roundToInt(), 126, 221, 255)
        ambientStrokePaint.strokeWidth = 1.15f.dp
        canvas.drawLine(-beam, 0f, beam, 0f, ambientStrokePaint)
        ambientStrokePaint.color = Color.argb((86f * envelope).roundToInt(), 183, 143, 255)
        ambientStrokePaint.strokeWidth = 0.62f.dp
        canvas.drawLine(0f, -beam * 0.72f, 0f, beam * 0.72f, ambientStrokePaint)
        ambientFillPaint.shader = RadialGradient(
            0f,
            0f,
            7.5f.dp,
            intArrayOf(
                Color.argb((255f * envelope).roundToInt(), 250, 255, 255),
                Color.argb((176f * envelope).roundToInt(), 74, 205, 255),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.34f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(0f, 0f, 7.5f.dp, ambientFillPaint)
        ambientFillPaint.shader = null
        ambientFillPaint.color = Color.argb((255f * envelope).roundToInt(), 245, 255, 255)
        canvas.drawCircle(0f, 0f, coreRadius, ambientFillPaint)
        canvas.restoreToCount(save)
    }

    private fun drawCompactSupernova(
        canvas: Canvas,
        x: Float,
        y: Float,
        progress: Float,
        envelope: Float
    ) {
        val burst = sin(Math.PI * progress).toFloat().coerceAtLeast(0f)
        val rayLength = (3.5f + burst * 7f).dp
        val save = canvas.save()
        canvas.translate(x, y)
        canvas.rotate(progress * 38f)
        ambientStrokePaint.strokeWidth = (0.42f + burst * 0.42f).dp
        repeat(8) { index ->
            val angle = index * Math.PI / 4.0
            val inner = 2.6f.dp
            ambientStrokePaint.color = Color.argb(
                (205f * envelope).roundToInt(),
                if (index % 2 == 0) 255 else 117,
                if (index % 2 == 0) 218 else 226,
                255
            )
            canvas.drawLine(
                cos(angle).toFloat() * inner,
                sin(angle).toFloat() * inner,
                cos(angle).toFloat() * rayLength,
                sin(angle).toFloat() * rayLength,
                ambientStrokePaint
            )
        }
        ambientFillPaint.shader = RadialGradient(
            0f,
            0f,
            (5.5f + burst * 4f).dp,
            intArrayOf(
                Color.argb((255f * envelope).roundToInt(), 255, 255, 245),
                Color.argb((244f * envelope).roundToInt(), 255, 151, 70),
                Color.argb((110f * envelope).roundToInt(), 117, 95, 255),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.24f, 0.62f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(0f, 0f, (5.5f + burst * 4f).dp, ambientFillPaint)
        ambientFillPaint.shader = null
        canvas.restoreToCount(save)
    }

    private fun drawCompactSpiralGalaxy(
        canvas: Canvas,
        x: Float,
        y: Float,
        progress: Float,
        envelope: Float
    ) {
        val radius = 8.2f.dp
        val save = canvas.save()
        canvas.translate(x, y)
        canvas.rotate(progress * 330f)
        ambientFillPaint.shader = RadialGradient(
            0f,
            0f,
            radius * 1.3f,
            intArrayOf(
                Color.argb((210f * envelope).roundToInt(), 255, 246, 183),
                Color.argb((90f * envelope).roundToInt(), 117, 167, 255),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.32f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(0f, 0f, radius * 1.3f, ambientFillPaint)
        ambientFillPaint.shader = null

        ambientStrokePaint.style = Paint.Style.STROKE
        ambientStrokePaint.strokeWidth = 1.05f.dp
        val colors = intArrayOf(
            Color.argb((225f * envelope).roundToInt(), 129, 235, 255),
            Color.argb((212f * envelope).roundToInt(), 185, 151, 255),
            Color.argb((194f * envelope).roundToInt(), 124, 241, 226)
        )
        repeat(3) { index ->
            val armSave = canvas.save()
            canvas.rotate(index * 120f)
            ambientStrokePaint.color = colors[index]
            ambientPath.reset()
            ambientPath.moveTo(0f, 0f)
            ambientPath.cubicTo(
                radius * 0.18f,
                -radius * 0.07f,
                radius * 0.46f,
                -radius * 0.48f,
                radius,
                -radius * 0.16f
            )
            canvas.drawPath(ambientPath, ambientStrokePaint)
            ambientFillPaint.color = colors[index]
            canvas.drawCircle(radius, -radius * 0.16f, 0.65f.dp, ambientFillPaint)
            canvas.restoreToCount(armSave)
        }
        ambientFillPaint.color = Color.argb((255f * envelope).roundToInt(), 255, 249, 205)
        canvas.drawCircle(0f, 0f, 1.7f.dp, ambientFillPaint)
        canvas.restoreToCount(save)
    }

    private fun drawCompactStarship(
        canvas: Canvas,
        x: Float,
        y: Float,
        progress: Float,
        envelope: Float
    ) {
        val unit = 1f.dp
        val save = canvas.save()
        canvas.translate(x, y)
        canvas.rotate(-4f + sin(progress * Math.PI * 2.0).toFloat() * 3f)

        ambientTrailPaint.shader = LinearGradient(
            -17f * unit,
            0f,
            -6f * unit,
            0f,
            Color.TRANSPARENT,
            Color.argb((195f * envelope).roundToInt(), 98, 228, 255),
            Shader.TileMode.CLAMP
        )
        ambientTrailPaint.strokeWidth = 1.3f.dp
        canvas.drawLine(-17f * unit, -2.25f * unit, -6f * unit, -2.25f * unit, ambientTrailPaint)
        canvas.drawLine(-15f * unit, 2.25f * unit, -6f * unit, 2.25f * unit, ambientTrailPaint)
        ambientTrailPaint.shader = null

        ambientPath.reset()
        ambientPath.moveTo(12.5f * unit, 0f)
        ambientPath.lineTo(2.7f * unit, -4.2f * unit)
        ambientPath.lineTo(-5.8f * unit, -3.1f * unit)
        ambientPath.lineTo(-10.4f * unit, -7.1f * unit)
        ambientPath.lineTo(-8.2f * unit, -1.7f * unit)
        ambientPath.lineTo(-11f * unit, 0f)
        ambientPath.lineTo(-8.2f * unit, 1.7f * unit)
        ambientPath.lineTo(-10.4f * unit, 7.1f * unit)
        ambientPath.lineTo(-5.8f * unit, 3.1f * unit)
        ambientPath.lineTo(2.7f * unit, 4.2f * unit)
        ambientPath.close()
        ambientFillPaint.shader = LinearGradient(
            -10f * unit,
            -5f * unit,
            11f * unit,
            4f * unit,
            intArrayOf(
                Color.argb((240f * envelope).roundToInt(), 111, 139, 164),
                Color.argb((255f * envelope).roundToInt(), 230, 242, 245),
                Color.argb((235f * envelope).roundToInt(), 79, 119, 151)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(ambientPath, ambientFillPaint)
        ambientFillPaint.shader = null
        ambientStrokePaint.color = Color.argb((225f * envelope).roundToInt(), 135, 235, 247)
        ambientStrokePaint.strokeWidth = 0.62f.dp
        canvas.drawPath(ambientPath, ambientStrokePaint)

        ambientPath.reset()
        ambientPath.moveTo(4.9f * unit, -2.25f * unit)
        ambientPath.quadTo(8.4f * unit, 0f, 4.9f * unit, 2.25f * unit)
        ambientPath.lineTo(0.7f * unit, 1.8f * unit)
        ambientPath.quadTo(2.3f * unit, 0f, 0.7f * unit, -1.8f * unit)
        ambientPath.close()
        ambientFillPaint.color = Color.argb((245f * envelope).roundToInt(), 74, 207, 235)
        canvas.drawPath(ambientPath, ambientFillPaint)
        ambientFillPaint.color = Color.argb((255f * envelope).roundToInt(), 218, 255, 255)
        canvas.drawCircle(-8.8f * unit, -2.25f * unit, 1.15f.dp, ambientFillPaint)
        canvas.drawCircle(-8.8f * unit, 2.25f * unit, 1.15f.dp, ambientFillPaint)
        canvas.restoreToCount(save)
    }

    private fun registerAmbientVisitorHit(
        key: String,
        name: String,
        x: Float,
        y: Float,
        visualRadius: Float,
        envelope: Float
    ) {
        if (envelope < 0.22f) return
        val hit = AmbientVisitorHit(
            key = key,
            name = name,
            x = x,
            y = y,
            visualRadius = visualRadius,
            hitRadius = maxOf(18f.dp, visualRadius * 1.7f)
        )
        ambientVisitorHits += hit
        if (heldAmbientVisitor?.key == key) heldAmbientVisitor = hit
    }

    private fun drawHeldAmbientVisitorLabel(
        canvas: Canvas,
        left: Float,
        right: Float,
        top: Float
    ) {
        val visitor = heldAmbientVisitor ?: return
        val horizontalPadding = 9f.dp
        val verticalPadding = 5f.dp
        val textWidth = ambientLabelTextPaint.measureText(visitor.name)
        val labelWidth = textWidth + horizontalPadding * 2f
        val fontMetrics = ambientLabelTextPaint.fontMetrics
        val labelHeight = fontMetrics.descent - fontMetrics.ascent + verticalPadding * 2f
        val centerX = visitor.x.coerceIn(left + labelWidth / 2f, right - labelWidth / 2f)
        val bottom = (visitor.y - visitor.visualRadius - 5f.dp).coerceAtLeast(top + labelHeight)
        val rect = RectF(
            centerX - labelWidth / 2f,
            bottom - labelHeight,
            centerX + labelWidth / 2f,
            bottom
        )
        canvas.drawRoundRect(rect, labelHeight / 2f, labelHeight / 2f, ambientLabelBackgroundPaint)
        canvas.drawRoundRect(rect, labelHeight / 2f, labelHeight / 2f, ambientLabelStrokePaint)
        val baseline = rect.centerY() - (fontMetrics.ascent + fontMetrics.descent) / 2f
        canvas.drawText(visitor.name, centerX, baseline, ambientLabelTextPaint)
    }

    private fun drawRestingConstellationBackdrop(
        canvas: Canvas,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        start: Long,
        end: Long
    ) {
        if (!photoBackgroundEnabled || isGlucoseDetailActive()) return
        canvas.save()
        canvas.clipRect(left, top, right, bottom)
        val anchors = TrendConstellationPolicy.overviewStars(
            readings.filter { it.measuredAtMillis in start..end },
            rangeHours
        )
        repeat(CONSTELLATION_DUST_COUNT) { index ->
            val xFraction = ((index * 37 + 11) % 101) / 100f
            val yFraction = ((index * 53 + 7) % 97) / 96f
            val x = left + (right - left) * xFraction
            val y = top + (bottom - top) * yFraction
            val nearDataStar = anchors.any { anchor ->
                hypot(
                    xFor(anchor.reading.measuredAtMillis, left, right, start, end) - x,
                    yForValue(anchor.reading.valueMmolL, top, bottom) - y
                ) < 13f.dp
            }
            if (nearDataStar) return@repeat
            val alpha = 18 + (index % 5) * 7
            val radius = (0.3f + (index % 4) * 0.11f).dp
            constellationDustPaint.color = Color.argb(alpha, 210, 232, 255)
            canvas.drawCircle(x, y, radius, constellationDustPaint)
            if (index % 17 == 0) {
                val ray = 1.35f.dp
                constellationDustRayPaint.color = Color.argb(alpha + 12, 224, 239, 255)
                canvas.drawLine(x - ray, y, x + ray, y, constellationDustRayPaint)
                canvas.drawLine(x, y - ray, x, y + ray, constellationDustRayPaint)
            }
        }
        canvas.restore()
    }

    private fun drawLine(canvas: Canvas, left: Float, right: Float, top: Float, bottom: Float, start: Long, end: Long) {
        if (readings.size < 2) return
        val observationLineScale = 1f - 0.26f * observationProgress
        val detailed = isGlucoseDetailActive()
        if (rangeTransitionProgress < 1f && previousReadings.size >= 2 &&
            (photoBackgroundEnabled || TrendSeriesPresentationPolicy.drawsDefaultLine(previousRangeHours))
        ) {
            val (previousStart, previousEnd) = windowBounds(previousReadings, previousRangeHours)
            drawLineSet(
                canvas,
                previousReadings,
                left,
                right,
                top,
                bottom,
                previousStart,
                previousEnd,
                (1f - rangeTransitionProgress) * observationLineScale,
                detailed,
                previousRangeHours
            )
        }
        if (photoBackgroundEnabled || TrendSeriesPresentationPolicy.drawsDefaultLine(rangeHours)) {
            drawLineSet(
                canvas,
                readings,
                left,
                right,
                top,
                bottom,
                start,
                end,
                (if (rangeTransitionProgress < 1f) rangeTransitionProgress else 1f) * observationLineScale,
                detailed,
                rangeHours
            )
        }
        if (photoBackgroundEnabled && detailed) {
            drawCruiseLight(canvas, readings, left, right, top, bottom, start, end, observationLineScale)
        }
    }

    private fun drawCruiseLight(
        canvas: Canvas,
        data: List<GlucoseReading>,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        start: Long,
        end: Long,
        alphaScale: Float
    ) {
        if (!animationsEnabled() || end <= start) return
        val inWindow = data.filter { it.measuredAtMillis in start..end }
        if (inWindow.size < 2) return
        val phase = TrendAmbientMotionPolicy.cruisePhase(starTwinkleProgress)
        val beamTime = start + ((end - start) * phase).toLong()
        val tailWindowMillis = ((end - start) * 0.105f).toLong().coerceAtLeast(1L)
        var headX: Float? = null
        var headY: Float? = null

        inWindow.zipWithNext().forEach { (previous, current) ->
            val gap = current.measuredAtMillis - previous.measuredAtMillis
            if (gap <= 0L || gap > MAX_CONNECTED_GAP_MILLIS) return@forEach
            val startX = displayXFor(previous.measuredAtMillis, left, right, start, end)
            val startY = yForValue(previous.valueMmolL, top, bottom)
            val endX = displayXFor(current.measuredAtMillis, left, right, start, end)
            val endY = yForValue(current.valueMmolL, top, bottom)

            if (beamTime in previous.measuredAtMillis..current.measuredAtMillis) {
                val amount = ((beamTime - previous.measuredAtMillis).toFloat() / gap.toFloat())
                    .coerceIn(0f, 1f)
                headX = startX + (endX - startX) * amount
                headY = startY + (endY - startY) * amount
            }

            val midpoint = previous.measuredAtMillis + gap / 2L
            val behind = beamTime - midpoint
            if (behind !in 0L..tailWindowMillis) return@forEach
            val intensity = (1f - behind.toFloat() / tailWindowMillis.toFloat()).coerceIn(0f, 1f)
            lineCruisePaint.color = Color.argb(
                ((48f + intensity * 190f) * alphaScale).roundToInt().coerceIn(0, 255),
                218,
                255,
                255
            )
            lineCruisePaint.strokeWidth = (0.62f + intensity * 1.38f).dp
            canvas.drawLine(startX, startY, endX, endY, lineCruisePaint)
        }

        val resolvedHeadX = headX ?: return
        val resolvedHeadY = headY ?: return
        val glowRadius = 5.8f.dp
        lineCruiseHeadPaint.shader = RadialGradient(
            resolvedHeadX,
            resolvedHeadY,
            glowRadius,
            intArrayOf(
                Color.argb((188f * alphaScale).roundToInt(), 243, 255, 255),
                Color.argb((72f * alphaScale).roundToInt(), 104, 236, 246),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.42f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(resolvedHeadX, resolvedHeadY, glowRadius, lineCruiseHeadPaint)
        lineCruiseHeadPaint.shader = null
        lineCruiseHeadPaint.color = Color.argb((245f * alphaScale).roundToInt(), 250, 255, 255)
        canvas.drawCircle(resolvedHeadX, resolvedHeadY, 0.9f.dp, lineCruiseHeadPaint)
    }

    private fun drawLineSet(
        canvas: Canvas,
        data: List<GlucoseReading>,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        start: Long,
        end: Long,
        alphaScale: Float,
        detailed: Boolean,
        hours: Int
    ) {
        if (!photoBackgroundEnabled) {
            drawDefaultLineLayer(
                canvas,
                data,
                left,
                right,
                top,
                bottom,
                start,
                end,
                alpha = (224 * alphaScale).roundToInt()
            )
            return
        }
        if (!detailed) {
            drawConstellationSkeleton(
                canvas,
                data,
                left,
                right,
                top,
                bottom,
                start,
                end,
                alphaScale,
                hours
            )
            return
        }
        lineHaloPaint.strokeWidth = 2.8f.dp
        lineCorePaint.strokeWidth = 0.92f.dp
        drawLineLayer(
            canvas,
            data,
            lineHaloPaint,
            left,
            right,
            top,
            bottom,
            start,
            end,
            alpha = (24 * alphaScale).roundToInt()
        )
        drawLineLayer(
            canvas,
            data,
            lineCorePaint,
            left,
            right,
            top,
            bottom,
            start,
            end,
            alpha = (136 * alphaScale).roundToInt()
        )
    }

    private fun drawDefaultLineLayer(
        canvas: Canvas,
        data: List<GlucoseReading>,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        start: Long,
        end: Long,
        alpha: Int
    ) {
        defaultSeriesPaint.alpha = alpha.coerceIn(0, 255)
        data.zipWithNext().forEach { (previous, current) ->
            if (current.measuredAtMillis - previous.measuredAtMillis > MAX_CONNECTED_GAP_MILLIS) {
                return@forEach
            }
            canvas.drawLine(
                displayXFor(previous.measuredAtMillis, left, right, start, end),
                yForValue(previous.valueMmolL, top, bottom),
                displayXFor(current.measuredAtMillis, left, right, start, end),
                yForValue(current.valueMmolL, top, bottom),
                defaultSeriesPaint
            )
        }
        defaultSeriesPaint.alpha = 255
    }

    private fun drawConstellationSkeleton(
        canvas: Canvas,
        data: List<GlucoseReading>,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        start: Long,
        end: Long,
        alphaScale: Float,
        hours: Int
    ) {
        drawHourlyPoints(canvas, data, left, right, top, bottom, start, end, alphaScale, hours)
        val stars = TrendConstellationPolicy.overviewStars(
            data.filter { it.measuredAtMillis in start..end },
            hours
        )
        stars.zipWithNext().forEach { (previousStar, currentStar) ->
            val previous = previousStar.reading
            val current = currentStar.reading
            if (!hasContinuousReadings(data, previous.measuredAtMillis, current.measuredAtMillis)) {
                return@forEach
            }
            val startX = displayXFor(previous.measuredAtMillis, left, right, start, end)
            val startY = yForValue(previous.valueMmolL, top, bottom)
            val endX = displayXFor(current.measuredAtMillis, left, right, start, end)
            val endY = yForValue(current.valueMmolL, top, bottom)
            val semanticColor = pointColor(current.valueMmolL)
            val color = if (current.valueMmolL in targetLow..targetHigh) {
                CONSTELLATION_CYAN
            } else {
                blendColors(semanticColor, Color.WHITE, 0.24f)
            }
            constellationLineHaloPaint.color = withAlpha(color, (18 * alphaScale).roundToInt())
            constellationLineCorePaint.color = withAlpha(color, (118 * alphaScale).roundToInt())
            canvas.drawLine(startX, startY, endX, endY, constellationLineHaloPaint)
            canvas.drawLine(startX, startY, endX, endY, constellationLineCorePaint)
        }
    }

    private fun drawHourlyPoints(
        canvas: Canvas,
        data: List<GlucoseReading>,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        start: Long,
        end: Long,
        alphaScale: Float,
        hours: Int
    ) {
        val hourly = TrendHourlyTracePolicy.hourlyReadings(data, start, end, hours)
        if (hourly.isEmpty()) return
        hourlyTracePointPaint.color = withAlpha(
            CONSTELLATION_CYAN,
            (86 * alphaScale).roundToInt()
        )
        hourly.forEach { reading ->
            canvas.drawCircle(
                displayXFor(reading.measuredAtMillis, left, right, start, end),
                yForValue(reading.valueMmolL, top, bottom),
                0.82f.dp,
                hourlyTracePointPaint
            )
        }
    }

    private fun hasContinuousReadings(data: List<GlucoseReading>, start: Long, end: Long): Boolean {
        val segment = data.filter { it.measuredAtMillis in start..end }
        return segment.size >= 2 && segment.zipWithNext().all { (previous, current) ->
            current.measuredAtMillis - previous.measuredAtMillis <= MAX_CONNECTED_GAP_MILLIS
        }
    }

    private fun drawLineLayer(
        canvas: Canvas,
        data: List<GlucoseReading>,
        paint: Paint,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        start: Long,
        end: Long,
        alpha: Int
    ) {
        data.zipWithNext().forEach { (previous, current) ->
            if (current.measuredAtMillis - previous.measuredAtMillis > MAX_CONNECTED_GAP_MILLIS) {
                return@forEach
            }
            val startX = displayXFor(previous.measuredAtMillis, left, right, start, end)
            val startY = yForValue(previous.valueMmolL, top, bottom)
            val endX = displayXFor(current.measuredAtMillis, left, right, start, end)
            val endY = yForValue(current.valueMmolL, top, bottom)
            val semanticColor = pointColor(current.valueMmolL)
            val color = if (photoBackgroundEnabled && current.valueMmolL in targetLow..targetHigh) {
                CONSTELLATION_CYAN
            } else {
                semanticColor
            }
            paint.color = withAlpha(color, alpha)
            canvas.drawLine(startX, startY, endX, endY, paint)
        }
    }

    private fun drawPoints(
        canvas: Canvas,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        start: Long,
        end: Long
    ) {
        if (photoBackgroundEnabled) {
            if (isGlucoseDetailActive()) {
                drawDetailedPoints(canvas, left, right, top, bottom, start, end)
            } else {
                drawOverviewConstellationStars(canvas, left, right, top, bottom, start, end)
            }
            return
        }
        drawDefaultPoints(canvas, left, right, top, bottom, start, end)
    }

    private fun drawDefaultPoints(
        canvas: Canvas,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        start: Long,
        end: Long
    ) {
        val pointReadings = telescopePointReadings(left, right, start, end)
        val selectedReading = readings.getOrNull(selectedIndex)
        val candidates = pointReadings.mapIndexedNotNull { index, reading ->
            val isLatest = reading === readings.lastOrNull()
            val isOutsideTarget = reading.valueMmolL !in targetLow..targetHigh
            if (!TrendSeriesPresentationPolicy.drawsDefaultPoint(rangeHours, isLatest, isOutsideTarget)) {
                return@mapIndexedNotNull null
            }
            TrendPointDensityPolicy.PositionedPoint(
                index = index,
                x = displayXFor(reading.measuredAtMillis, left, right, start, end),
                y = yForValue(reading.valueMmolL, top, bottom),
                priority = when {
                    isLatest -> 4
                    isOutsideTarget -> 2
                    else -> 0
                }
            )
        }
        val visibleIndices = TrendPointDensityPolicy.nonOverlappingIndices(
            candidates,
            TrendPointDensityPolicy.minimumCenterDistanceDp(rangeHours).dp
        ).toSet()
        candidates.forEach { point ->
            if (point.index !in visibleIndices) return@forEach
            val reading = pointReadings[point.index]
            val isLatest = reading === readings.lastOrNull()
            val isOutsideTarget = reading.valueMmolL !in targetLow..targetHigh
            val isUnselectedInObservation = inspectionActive && reading !== selectedReading
            val alphaScale = if (isUnselectedInObservation) 1f - 0.38f * observationProgress else 1f
            val pulse = if (isLatest) {
                sin(Math.PI * latestPulseProgress).toFloat().coerceAtLeast(0f)
            } else {
                0f
            }
            val radius = TrendSeriesPresentationPolicy.defaultPointRadiusDp(
                rangeHours,
                emphasized = isLatest || isOutsideTarget
            ).dp * (1f + pulse * 0.16f)
            defaultPointPaint.color = withAlpha(pointColor(reading.valueMmolL), (238 * alphaScale).roundToInt())
            canvas.drawCircle(point.x, point.y, radius, defaultPointPaint)
        }
    }

    private fun drawOverviewConstellationStars(
        canvas: Canvas,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        start: Long,
        end: Long
    ) {
        val stars = TrendConstellationPolicy.overviewStars(
            readings.filter { it.measuredAtMillis in start..end },
            rangeHours
        )
        val previousStars = if (rangeTransitionProgress < 1f && previousReadings.isNotEmpty()) {
            TrendConstellationPolicy.overviewStars(previousReadings, previousRangeHours)
        } else {
            emptyList()
        }
        val previousByKey = previousStars.associateBy { readingKey(it.reading) }
        val previousBounds = if (previousStars.isNotEmpty()) {
            windowBounds(previousReadings, previousRangeHours)
        } else {
            null
        }
        val pointRadius = TrendPointDensityPolicy.pointRadiusDp(rangeHours).dp
        stars.forEach { star ->
            val reading = star.reading
            val finalX = xFor(reading.measuredAtMillis, left, right, start, end)
            val y = yForValue(reading.valueMmolL, top, bottom)
            val previousStar = previousByKey[readingKey(reading)]
            val previousX = when {
                previousBounds == null -> finalX
                previousStar != null -> xFor(
                    previousStar.reading.measuredAtMillis,
                    left,
                    right,
                    previousBounds.first,
                    previousBounds.second
                )
                reading.measuredAtMillis < previousStars.first().reading.measuredAtMillis -> left
                else -> right
            }
            val x = previousX + (finalX - previousX) * rangeTransitionProgress
            val semanticColor = pointColor(reading.valueMmolL)
            val color = if (photoBackgroundEnabled && reading.valueMmolL in targetLow..targetHigh) {
                CONSTELLATION_CYAN
            } else {
                semanticColor
            }
            val pointOnPhoto = isPhotoAt(x, y)
            val strokeColor = if (pointOnPhoto) {
                blendColors(color, photoOutlineColor, 0.34f)
            } else {
                Color.WHITE
            }
            val magnitudeScale = when (star.magnitude) {
                TrendConstellationPolicy.Magnitude.HERO -> 2.55f
                TrendConstellationPolicy.Magnitude.MAJOR -> 1.65f
                TrendConstellationPolicy.Magnitude.MINOR -> 0.78f
            }
            val prominence = when (star.magnitude) {
                TrendConstellationPolicy.Magnitude.HERO -> 1f
                TrendConstellationPolicy.Magnitude.MAJOR -> 0.68f
                TrendConstellationPolicy.Magnitude.MINOR -> 0.28f
            }
            val isLatest = reading === readings.lastOrNull()
            val pulseStrength = if (isLatest) {
                sin(Math.PI * latestPulseProgress).toFloat().coerceAtLeast(0f)
            } else {
                0f
            }
            val entryScale = if (previousBounds != null && previousStar == null) {
                0.72f + 0.28f * rangeTransitionProgress
            } else {
                1f
            }
            val entryAlpha = if (previousBounds != null && previousStar == null) {
                rangeTransitionProgress
            } else {
                1f
            }
            drawGlucoseConstellationStar(
                canvas = canvas,
                x = x,
                y = y,
                baseRadius = pointRadius * magnitudeScale * entryScale,
                accentColor = color,
                stableSeed = reading.measuredAtMillis xor reading.id.hashCode().toLong(),
                haloAlphaScale = entryAlpha,
                coreAlphaScale = entryAlpha,
                emphasis = star.magnitude != TrendConstellationPolicy.Magnitude.MINOR,
                pulseStrength = pulseStrength,
                selected = false,
                fallbackStrokeColor = strokeColor,
                overviewProminence = prominence
            )
        }
    }

    private fun drawDetailedPoints(canvas: Canvas, left: Float, right: Float, top: Float, bottom: Float, start: Long, end: Long) {
        val pointReadings = telescopePointReadings(left, right, start, end)
        val positioned = pointReadings.mapIndexed { index, reading ->
            val previous = pointReadings.getOrNull(index - 1)?.valueMmolL
            val next = pointReadings.getOrNull(index + 1)?.valueMmolL
            val isExtremum = previous != null && next != null &&
                ((reading.valueMmolL > previous && reading.valueMmolL > next) ||
                    (reading.valueMmolL < previous && reading.valueMmolL < next))
            val priority = when {
                reading === readings.lastOrNull() -> 4
                isExtremum -> 2
                reading.valueMmolL !in targetLow..targetHigh -> 1
                else -> 0
            }
            TrendPointDensityPolicy.PositionedPoint(
                index = index,
                x = displayXFor(reading.measuredAtMillis, left, right, start, end),
                y = yForValue(reading.valueMmolL, top, bottom),
                priority = priority
            )
        }
        val visibleIndices = TrendPointDensityPolicy.nonOverlappingIndices(
            positioned,
            TrendPointDensityPolicy.minimumCenterDistanceDp(rangeHours).dp
        ).toSet()
        val pointRadius = TrendPointDensityPolicy.pointRadiusDp(rangeHours).dp
        val previousByKey = previousVisibleReadings.associateBy(::readingKey)
        val previousBounds = if (rangeTransitionProgress < 1f && previousVisibleReadings.isNotEmpty()) {
            windowBounds(previousReadings, previousRangeHours)
        } else {
            null
        }
        val selectedReading = readings.getOrNull(selectedIndex)
        val ambientMotionEnabled = animationsEnabled()
        val cruisePhase = TrendAmbientMotionPolicy.cruisePhase(starTwinkleProgress)

        pointReadings.forEachIndexed { index, reading ->
            if (index !in visibleIndices) return@forEachIndexed
            val finalX = displayXFor(reading.measuredAtMillis, left, right, start, end)
            val y = yForValue(reading.valueMmolL, top, bottom)
            val previousReading = previousByKey[readingKey(reading)]
            val previousX = when {
                previousBounds == null -> finalX
                previousReading != null -> xFor(
                    previousReading.measuredAtMillis,
                    left,
                    right,
                    previousBounds.first,
                    previousBounds.second
                )
                reading.measuredAtMillis < previousVisibleReadings.first().measuredAtMillis -> left
                else -> right
            }
            val x = previousX + (finalX - previousX) * rangeTransitionProgress
            val semanticColor = pointColor(reading.valueMmolL)
            val pointOnPhoto = isPhotoAt(x, y)
            val color = if (photoBackgroundEnabled && reading.valueMmolL in targetLow..targetHigh) {
                CONSTELLATION_CYAN
            } else {
                semanticColor
            }
            val strokeColor = if (pointOnPhoto) {
                blendColors(color, photoOutlineColor, 0.42f)
            } else {
                Color.WHITE
            }
            val emphasis = positioned[index].priority >= 2
            val isLatest = reading === readings.lastOrNull()
            val pulseStrength = if (isLatest) {
                sin(Math.PI * latestPulseProgress).toFloat().coerceAtLeast(0f)
            } else {
                0f
            }
            val entryScale = if (previousBounds != null && previousReading == null) {
                0.72f + 0.28f * rangeTransitionProgress
            } else {
                1f
            }
            val coreRadius = pointRadius *
                (if (emphasis) 1.22f else 1f) *
                (1f + pulseStrength * 0.24f) *
                entryScale
            val entryAlpha = if (previousBounds != null && previousReading == null) rangeTransitionProgress else 1f
            val isUnselectedInObservation = inspectionActive && reading !== selectedReading
            val haloFocusAlpha = if (isUnselectedInObservation) 1f - 0.44f * observationProgress else 1f
            val coreFocusAlpha = if (isUnselectedInObservation) 1f - 0.16f * observationProgress else 1f
            val haloAlphaScale = haloFocusAlpha * entryAlpha
            val coreAlphaScale = coreFocusAlpha * entryAlpha
            if (photoBackgroundEnabled) {
                drawGlucoseConstellationStar(
                    canvas = canvas,
                    x = x,
                    y = y,
                    baseRadius = coreRadius,
                    accentColor = color,
                    stableSeed = reading.measuredAtMillis xor reading.id.hashCode().toLong(),
                    haloAlphaScale = haloAlphaScale,
                    coreAlphaScale = coreAlphaScale,
                    emphasis = emphasis,
                    pulseStrength = pulseStrength,
                    selected = false,
                    fallbackStrokeColor = strokeColor,
                    cruiseBoost = if (ambientMotionEnabled) {
                        TrendAmbientMotionPolicy.starBoost(reading.measuredAtMillis, start, end, cruisePhase)
                    } else {
                        0f
                    }
                )
            } else {
                drawMiniCelestialBody(
                    canvas = canvas,
                    x = x,
                    y = y,
                    radius = coreRadius,
                    value = reading.valueMmolL,
                    haloAlphaScale = haloAlphaScale,
                    coreAlphaScale = coreAlphaScale,
                    emphasis = emphasis,
                    pulseStrength = pulseStrength,
                    fallbackStrokeColor = strokeColor
                )
            }
        }
    }

    private fun drawGlucoseConstellationStar(
        canvas: Canvas,
        x: Float,
        y: Float,
        baseRadius: Float,
        accentColor: Int,
        stableSeed: Long,
        haloAlphaScale: Float,
        coreAlphaScale: Float,
        emphasis: Boolean,
        pulseStrength: Float,
        selected: Boolean,
        fallbackStrokeColor: Int,
        cruiseBoost: Float = 0f,
        overviewProminence: Float = 0f
    ) {
        val twinkle = GlucoseStarTwinklePolicy.state(starTwinkleProgress, stableSeed, selected)
        val shapeProminence = when {
            selected -> 0.76f
            overviewProminence > 0f -> overviewProminence
            emphasis -> 0.24f
            else -> 0.08f
        }
        val passBoost = if (selected) cruiseBoost * 0.08f else cruiseBoost.coerceIn(0f, 1f)
        val radius = baseRadius * (if (selected) 0.74f else 0.58f) * twinkle.scale *
            (1f + pulseStrength * 0.16f + passBoost * 0.16f)
        val brightnessFloor = if (selected) 0.9f else 0.54f + shapeProminence * 0.08f
        val brightness = (twinkle.brightness + twinkle.flash * (0.18f + shapeProminence * 0.18f) +
            pulseStrength * 0.14f + passBoost * 0.28f)
            .coerceAtLeast(brightnessFloor)
            .coerceAtMost(1f)
        val starColor = blendColors(
            accentColor,
            Color.WHITE,
            if (selected) 0.78f else 0.62f + overviewProminence * 0.18f
        )
        val outlineBlend = blendColors(starColor, fallbackStrokeColor, if (selected) 0.12f else 0.24f)
        val haloRadius = radius +
            (if (selected) {
                7.2f
            } else {
                3.1f + overviewProminence * 3.2f + twinkle.flash * 1.5f + passBoost * 1.8f
            }).dp

        pointHaloPaint.shader = RadialGradient(
            x,
            y,
            haloRadius,
            intArrayOf(
                withAlpha(
                    starColor,
                    ((if (selected) 118f else 54f + overviewProminence * 72f) *
                        brightness * haloAlphaScale).roundToInt()
                ),
                withAlpha(
                    starColor,
                    ((if (selected) 44f else 18f + overviewProminence * 30f) *
                        brightness * haloAlphaScale).roundToInt()
                ),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.42f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(x, y, haloRadius, pointHaloPaint)
        pointHaloPaint.shader = null

        val rayStrength = if (selected) {
            twinkle.flash
        } else {
            (twinkle.flash * if (emphasis) 0.9f else 0.68f +
                passBoost * 0.5f + overviewProminence * 0.46f).coerceAtMost(1f)
        }
        if (selected || rayStrength > 0.08f) {
            val longRay = if (selected) {
                (6.4f + rayStrength * 3.2f).dp
            } else {
                radius + (1.6f + overviewProminence * 5.8f + rayStrength * 2.6f).dp
            }
            val shortRay = longRay * if (selected) 0.38f else 0.24f
            val rayColor = if (overviewProminence > 0f) starColor else outlineBlend
            if (overviewProminence >= 0.5f) {
                starRayGlowPaint.strokeWidth = (0.9f + overviewProminence * 0.55f).dp
                starRayGlowPaint.color = withAlpha(
                    rayColor,
                    ((20f + overviewProminence * 26f) *
                        (0.32f + rayStrength * 0.68f) * coreAlphaScale).roundToInt()
                )
                val glowRay = longRay * 1.08f
                canvas.drawLine(x - glowRay, y, x + glowRay, y, starRayGlowPaint)
                canvas.drawLine(x, y - glowRay, x, y + glowRay, starRayGlowPaint)
            }
            starRayPaint.strokeWidth = if (selected) {
                0.58f.dp
            } else {
                (0.32f + overviewProminence * 0.14f).dp
            }
            starRayPaint.color = withAlpha(
                rayColor,
                if (overviewProminence > 0f) {
                    ((52f + overviewProminence * 72f) *
                        (0.34f + rayStrength * 0.66f) * coreAlphaScale).roundToInt()
                } else {
                    ((if (selected) 225f else 148f) * rayStrength * coreAlphaScale).roundToInt()
                }
            )
            canvas.drawLine(x - longRay, y, x + longRay, y, starRayPaint)
            canvas.drawLine(x, y - longRay, x, y + longRay, starRayPaint)
            if (selected) {
                canvas.drawLine(x - shortRay, y - shortRay, x + shortRay, y + shortRay, starRayPaint)
                canvas.drawLine(x + shortRay, y - shortRay, x - shortRay, y + shortRay, starRayPaint)
            }
        }

        drawFourPointConstellationCore(
            canvas = canvas,
            x = x,
            y = y,
            radius = radius,
            prominence = shapeProminence,
            bodyScale = twinkle.scale * (0.98f + twinkle.flash * 0.1f),
            accentColor = accentColor,
            starColor = starColor,
            brightness = brightness,
            alphaScale = coreAlphaScale
        )
    }

    private fun drawFourPointConstellationCore(
        canvas: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        prominence: Float,
        bodyScale: Float,
        accentColor: Int,
        starColor: Int,
        brightness: Float,
        alphaScale: Float
    ) {
        val verticalDp = when {
            prominence >= 0.9f -> 9.8f + (prominence - 0.9f) * 3f
            prominence >= 0.5f -> 6.2f + (prominence - 0.5f) * 4.8f
            prominence >= 0.2f -> 3.2f + (prominence - 0.2f) * 5f
            else -> 2.5f + prominence * 3.5f
        }
        val horizontalDp = when {
            prominence >= 0.9f -> 8.1f + (prominence - 0.9f) * 2.4f
            prominence >= 0.5f -> 5.2f + (prominence - 0.5f) * 3.9f
            prominence >= 0.2f -> 2.8f + (prominence - 0.2f) * 4f
            else -> 2.2f + prominence * 3f
        }
        val verticalTip = maxOf(radius * 2.05f, verticalDp.dp * bodyScale)
        val horizontalTip = maxOf(radius * 1.62f, horizontalDp.dp * bodyScale)
        val shoulder = maxOf(
            0.65f.dp,
            minOf(verticalTip, horizontalTip) * (0.16f + prominence * 0.035f)
        )
        val opticalAlpha = brightness * alphaScale
        celestialBodyPaint.shader = RadialGradient(
            x - shoulder * 0.16f,
            y - shoulder * 0.2f,
            maxOf(verticalTip, horizontalTip) * 0.96f,
            intArrayOf(
                withAlpha(Color.WHITE, (255f * opticalAlpha).roundToInt()),
                withAlpha(starColor, (232f * opticalAlpha).roundToInt()),
                withAlpha(accentColor, (142f * opticalAlpha).roundToInt()),
                withAlpha(accentColor, (38f * opticalAlpha).roundToInt())
            ),
            floatArrayOf(0f, 0.24f, 0.67f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(
            fourPointStarPath(x, y, verticalTip, horizontalTip, shoulder),
            celestialBodyPaint
        )
        celestialBodyPaint.shader = null
        pointGlintPaint.color = withAlpha(Color.WHITE, (190f * opticalAlpha).roundToInt())
        canvas.drawPath(
            fourPointStarPath(
                x = x,
                y = y,
                verticalTip = verticalTip * 0.23f,
                horizontalTip = horizontalTip * 0.23f,
                shoulder = shoulder * 0.38f
            ),
            pointGlintPaint
        )
    }

    private fun fourPointStarPath(
        x: Float,
        y: Float,
        verticalTip: Float,
        horizontalTip: Float,
        shoulder: Float
    ): Path = Path().apply {
        moveTo(x, y - verticalTip)
        lineTo(x + shoulder, y - shoulder)
        lineTo(x + horizontalTip, y)
        lineTo(x + shoulder, y + shoulder)
        lineTo(x, y + verticalTip)
        lineTo(x - shoulder, y + shoulder)
        lineTo(x - horizontalTip, y)
        lineTo(x - shoulder, y - shoulder)
        close()
    }

    private fun drawMiniCelestialBody(
        canvas: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        value: Double,
        haloAlphaScale: Float,
        coreAlphaScale: Float,
        emphasis: Boolean,
        pulseStrength: Float,
        fallbackStrokeColor: Int
    ) {
        val kind = celestialKind(value)
        val palette = celestialPalette(kind, value)
        val haloColor = when (kind) {
            CelestialKind.EARTH -> palette.atmosphere
            CelestialKind.SUN -> palette.mid
            CelestialKind.MARS -> palette.light
            CelestialKind.BLACK_HOLE -> palette.atmosphere
        }
        pointHaloPaint.color = withAlpha(
            haloColor,
            (((if (emphasis) 58 else 40) + pulseStrength * 58f) * haloAlphaScale).roundToInt()
        )
        pointCoronaPaint.color = withAlpha(
            haloColor,
            (((if (emphasis) 108 else 78) + pulseStrength * 52f) * haloAlphaScale).roundToInt()
        )
        val haloBonus = when (kind) {
            CelestialKind.SUN -> 1.35f
            CelestialKind.BLACK_HOLE -> 0.8f
            else -> 0f
        }
        canvas.drawCircle(
            x,
            y,
            radius + (3.3f + haloBonus + pulseStrength * 2.4f).dp,
            pointHaloPaint
        )
        canvas.drawCircle(
            x,
            y,
            radius + (1.35f + haloBonus * 0.45f + pulseStrength * 0.8f).dp,
            pointCoronaPaint
        )
        if (kind == CelestialKind.BLACK_HOLE) {
            drawMiniBlackHole(canvas, x, y, radius, coreAlphaScale)
        } else {
            drawCelestialSphere(
                canvas = canvas,
                x = x,
                y = y,
                radius = radius,
                kind = kind,
                value = value,
                alphaScale = coreAlphaScale,
                showSurfaceDetail = radius >= 2.8f.dp,
                fallbackStrokeColor = fallbackStrokeColor
            )
        }
    }

    private fun drawMiniBlackHole(canvas: Canvas, x: Float, y: Float, radius: Float, alphaScale: Float) {
        val alpha = (255 * alphaScale).roundToInt()
        val diskBounds = RectF(
            x - radius * 1.62f,
            y - radius * 0.55f,
            x + radius * 1.62f,
            y + radius * 0.55f
        )
        accretionDiskPaint.strokeWidth = (radius * 0.26f).coerceAtLeast(0.72f.dp)
        accretionDiskPaint.shader = SweepGradient(
            x,
            y,
            intArrayOf(
                withAlpha(0xFFFFD27A.toInt(), alpha),
                withAlpha(0xFFE15A73.toInt(), alpha),
                withAlpha(0xFF68A8FF.toInt(), alpha),
                withAlpha(0xFFFFD27A.toInt(), alpha)
            ),
            null
        )
        canvas.save()
        canvas.rotate(-16f, x, y)
        canvas.drawOval(diskBounds, accretionDiskPaint)
        canvas.restore()
        accretionDiskPaint.shader = null

        celestialBodyPaint.color = Color.argb(alpha, 1, 1, 6)
        canvas.drawCircle(x, y, radius * 0.76f, celestialBodyPaint)
        photonRingPaint.color = Color.argb((215 * alphaScale).roundToInt(), 255, 220, 151)
        photonRingPaint.strokeWidth = (radius * 0.13f).coerceAtLeast(0.45f.dp)
        canvas.drawCircle(x, y, radius * 0.82f, photonRingPaint)
    }

    private fun drawCelestialSphere(
        canvas: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        kind: CelestialKind,
        value: Double,
        alphaScale: Float,
        showSurfaceDetail: Boolean,
        fallbackStrokeColor: Int? = null,
        rotationDegrees: Float = 0f
    ) {
        val palette = celestialPalette(kind, value)
        val alpha = (255 * alphaScale).roundToInt()
        celestialBodyPaint.shader = RadialGradient(
            x - radius * 0.36f,
            y - radius * 0.38f,
            radius * 1.48f,
            intArrayOf(
                withAlpha(palette.light, alpha),
                withAlpha(palette.mid, alpha),
                withAlpha(palette.dark, alpha)
            ),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(x, y, radius, celestialBodyPaint)
        celestialBodyPaint.shader = null

        if (showSurfaceDetail) {
            celestialClipPath.reset()
            celestialClipPath.addCircle(x, y, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(celestialClipPath)
            canvas.rotate(rotationDegrees, x, y)
            when (kind) {
                CelestialKind.EARTH -> {
                    celestialDetailPaint.color = withAlpha(0xFF60C98E.toInt(), (205 * alphaScale).roundToInt())
                    canvas.save()
                    canvas.rotate(-18f, x, y)
                    canvas.drawOval(
                        RectF(x - radius * 0.72f, y - radius * 0.12f, x + radius * 0.08f, y + radius * 0.34f),
                        celestialDetailPaint
                    )
                    canvas.drawOval(
                        RectF(x + radius * 0.16f, y - radius * 0.55f, x + radius * 0.66f, y - radius * 0.08f),
                        celestialDetailPaint
                    )
                    canvas.restore()
                }
                CelestialKind.SUN -> {
                    celestialDetailPaint.color = withAlpha(palette.dark, (92 * alphaScale).roundToInt())
                    canvas.drawCircle(x + radius * 0.24f, y - radius * 0.18f, radius * 0.13f, celestialDetailPaint)
                    canvas.drawCircle(x - radius * 0.32f, y + radius * 0.23f, radius * 0.09f, celestialDetailPaint)
                }
                CelestialKind.MARS -> {
                    celestialDetailPaint.color = withAlpha(0xFF4C172B.toInt(), (138 * alphaScale).roundToInt())
                    canvas.drawCircle(x + radius * 0.24f, y - radius * 0.18f, radius * 0.18f, celestialDetailPaint)
                    canvas.drawCircle(x - radius * 0.3f, y + radius * 0.26f, radius * 0.12f, celestialDetailPaint)
                }
                CelestialKind.BLACK_HOLE -> Unit
            }
            canvas.restore()
        }

        val atmosphereColor = fallbackStrokeColor?.let { fallback ->
            blendColors(
                palette.atmosphere,
                fallback,
                if (observationProgress > 0.5f) 0.12f else 0.34f
            )
        } ?: palette.atmosphere
        celestialAtmospherePaint.color = withAlpha(atmosphereColor, (235 * alphaScale).roundToInt())
        celestialAtmospherePaint.strokeWidth = if (radius >= 6f.dp) 1f.dp else 0.68f.dp
        canvas.drawCircle(x, y, radius, celestialAtmospherePaint)
        pointGlintPaint.color = Color.argb((240 * alphaScale).roundToInt(), 255, 255, 255)
        canvas.drawCircle(
            x - radius * 0.3f,
            y - radius * 0.34f,
            (radius * 0.16f).coerceIn(0.48f.dp, 1.2f.dp),
            pointGlintPaint
        )
    }

    private fun telescopePointReadings(left: Float, right: Float, start: Long, end: Long): List<GlucoseReading> {
        val selected = readings.getOrNull(selectedIndex)
        if (!inspectionActive || selected == null || observationProgress <= 0f) return visibleReadings
        val centerX = xFor(selected.measuredAtMillis, left, right, start, end)
        val extra = readings.filter { reading ->
            abs(xFor(reading.measuredAtMillis, left, right, start, end) - centerX) <= TELESCOPE_TIME_RADIUS_DP.dp
        }
        return (visibleReadings + extra)
            .distinctBy(::readingKey)
            .sortedBy { it.measuredAtMillis }
    }

    private fun drawEventRails(canvas: Canvas, left: Float, right: Float, bottom: Float) {
        if (foodEvents.isEmpty() && userEvents.isEmpty()) return
        val inset = 4f.dp
        eventRailPaint.color = withAlpha(FOOD_EVENT_COLOR, 58)
        canvas.drawLine(left + inset, foodEventRailY(bottom), right - inset, foodEventRailY(bottom), eventRailPaint)
        eventRailPaint.color = withAlpha(blendColors(EVENT_SOURCE_COLOR, EVENT_CORRECTION_COLOR, 0.5f), 46)
        canvas.drawLine(left + inset, eventRailY(bottom), right - inset, eventRailY(bottom), eventRailPaint)
    }

    private fun drawFoodEventBeams(
        canvas: Canvas,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        start: Long,
        end: Long
    ) {
        visualFoodEventClusters(left, right, start, end).forEach { cluster ->
            val x = xFor(cluster.anchorTimeMillis, left, right, start, end)
            drawFoodEventBeam(
                canvas = canvas,
                x = x,
                top = top,
                bottom = foodEventRailY(bottom),
                selected = selectedFoodEventIndex in cluster.eventIndices,
                edgeAlpha = edgeFade(x, left, right)
            )
        }
    }

    private fun drawFoodEventBeam(
        canvas: Canvas,
        x: Float,
        top: Float,
        bottom: Float,
        selected: Boolean,
        edgeAlpha: Float
    ) {
        val reveal = if (selected) observationProgress.coerceAtLeast(0.36f) else 1f
        val alphaScale = (if (selected) 0.92f else 0.30f) * (0.52f + edgeAlpha * 0.48f) * reveal
        val beamEnd = bottom - 7f.dp
        eventBeamGlowPaint.strokeWidth = if (selected) 5.4f.dp else 3.2f.dp
        eventBeamGlowPaint.shader = LinearGradient(
            x,
            top,
            x,
            beamEnd,
            intArrayOf(
                Color.TRANSPARENT,
                withAlpha(FOOD_EVENT_COLOR, (52 * alphaScale).roundToInt()),
                withAlpha(FOOD_EVENT_CYAN, (154 * alphaScale).roundToInt())
            ),
            floatArrayOf(0f, 0.58f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawLine(x, top, x, beamEnd, eventBeamGlowPaint)
        eventBeamGlowPaint.shader = null

        eventBeamCorePaint.strokeWidth = if (selected) 1.05f.dp else 0.68f.dp
        eventBeamCorePaint.color = withAlpha(FOOD_EVENT_CYAN, (184 * alphaScale).roundToInt())
        canvas.drawLine(x, top + 8f.dp, x, beamEnd, eventBeamCorePaint)
        if (selected && foodMouthProgress in 0.42f..0.82f) {
            val flash = sin(((foodMouthProgress - 0.42f) / 0.4f * Math.PI)).toFloat().coerceAtLeast(0f)
            eventGlowPaint.shader = RadialGradient(
                x,
                beamEnd,
                12f.dp,
                intArrayOf(
                    withAlpha(Color.WHITE, (220 * flash).roundToInt()),
                    withAlpha(FOOD_EVENT_CYAN, (118 * flash).roundToInt()),
                    Color.TRANSPARENT
                ),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(x, beamEnd, 12f.dp, eventGlowPaint)
            eventGlowPaint.shader = null
        }
    }

    private fun drawFoodEventMarkers(
        canvas: Canvas,
        left: Float,
        right: Float,
        bottom: Float,
        start: Long,
        end: Long
    ) {
        visualFoodEventClusters(left, right, start, end).forEach { cluster ->
            val x = xFor(cluster.anchorTimeMillis, left, right, start, end)
            val y = foodEventRailY(bottom)
            val selected = selectedFoodEventIndex in cluster.eventIndices
            if (selected && cluster.eventIndices.size > 1) {
                drawFoodClusterFusion(
                    canvas = canvas,
                    x = x,
                    y = y,
                    progress = foodMouthProgress,
                    edgeAlpha = edgeFade(x, left, right),
                    count = cluster.eventIndices.size
                )
            } else {
                drawCuteFoodMascot(
                    canvas = canvas,
                    x = x,
                    y = y,
                    selected = selected,
                    progress = if (selected) foodMouthProgress else 1f,
                    edgeAlpha = edgeFade(x, left, right),
                    count = cluster.eventIndices.size
                )
            }
        }
    }

    private fun drawCuteFoodMascot(
        canvas: Canvas,
        x: Float,
        y: Float,
        selected: Boolean,
        progress: Float,
        edgeAlpha: Float,
        count: Int,
        scaleOverride: Float? = null,
        alphaMultiplier: Float = 1f,
        showFoodIntake: Boolean = true
    ) {
        val alphaScale = (0.62f + edgeAlpha * 0.38f) * alphaMultiplier.coerceIn(0f, 1f)
        val scale = scaleOverride ?: if (selected) foodMascotScale(progress) else 1f
        if (scale <= 0.01f || alphaScale <= 0.01f) return
        val chew = if (selected) foodChewAmount(progress) else 0f
        val radius = FOOD_EVENT_MARKER_RADIUS_DP.dp * scale * (1f + chew * 0.055f)
        val mouthOpen = if (selected) foodMouthOpen(progress) else 0f
        val lift = if (selected) {
            sin(progress.coerceIn(0f, 1f) * Math.PI).toFloat().coerceAtLeast(0f) * 4.2f.dp
        } else {
            0f
        }
        canvas.save()
        canvas.translate(0f, -lift)
        if (selected && showFoodIntake) {
            drawFoodSuctionWhorls(canvas, x, y, radius, progress, alphaScale)
            drawFoodParticles(canvas, x, y, radius, progress, alphaScale)
        }

        eventGlowPaint.shader = RadialGradient(
            x,
            y,
            radius * 1.72f,
            intArrayOf(
                withAlpha(FOOD_EVENT_CYAN, (105 * alphaScale).roundToInt()),
                withAlpha(FOOD_EVENT_COLOR, (70 * alphaScale).roundToInt()),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.54f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(x, y, radius * 1.72f, eventGlowPaint)
        eventGlowPaint.shader = null

        foodBodyPaint.shader = RadialGradient(
            x - radius * 0.28f,
            y - radius * 0.36f,
            radius * 1.55f,
            intArrayOf(
                withAlpha(0xFFD9FFFF.toInt(), (255 * alphaScale).roundToInt()),
                withAlpha(0xFF8FA8FF.toInt(), (250 * alphaScale).roundToInt()),
                withAlpha(0xFF7056D8.toInt(), (255 * alphaScale).roundToInt())
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(x - radius * 0.78f, y - radius * 0.18f, radius * 0.34f, foodBodyPaint)
        canvas.drawCircle(x + radius * 0.78f, y - radius * 0.18f, radius * 0.34f, foodBodyPaint)
        canvas.drawCircle(x, y, radius, foodBodyPaint)
        repeat(3) { index ->
            val lobeX = x + (index - 1) * radius * 0.54f
            canvas.drawCircle(lobeX, y + radius * 0.72f, radius * 0.34f, foodBodyPaint)
        }
        foodBodyPaint.shader = null
        foodOutlinePaint.color = withAlpha(0xFFC9F5FF.toInt(), (222 * alphaScale).roundToInt())
        foodOutlinePaint.strokeWidth = (radius * 0.06f).coerceAtLeast(0.65f.dp)
        canvas.drawCircle(x, y, radius, foodOutlinePaint)

        foodParticlePaint.color = withAlpha(Color.WHITE, (112 * alphaScale).roundToInt())
        canvas.save()
        canvas.rotate(-24f, x - radius * 0.34f, y - radius * 0.42f)
        canvas.drawOval(
            RectF(
                x - radius * 0.62f,
                y - radius * 0.56f,
                x - radius * 0.12f,
                y - radius * 0.34f
            ),
            foodParticlePaint
        )
        canvas.restore()

        if (radius >= 7.5f.dp) {
            foodFacePaint.color = withAlpha(0xFFC6F8FF.toInt(), (230 * alphaScale).roundToInt())
            foodFacePaint.strokeWidth = (radius * 0.11f).coerceAtLeast(0.72f.dp)
            val antennaY = y - radius * 1.28f
            listOf(-0.48f, 0.48f).forEach { direction ->
                val antennaX = x + radius * direction
                canvas.drawLine(
                    x + radius * direction * 0.66f,
                    y - radius * 0.76f,
                    antennaX,
                    antennaY,
                    foodFacePaint
                )
                foodParticlePaint.color = withAlpha(FOOD_EVENT_CYAN, (245 * alphaScale).roundToInt())
                canvas.drawCircle(antennaX, antennaY, radius * 0.13f, foodParticlePaint)
            }
        }

        val eyeY = y - radius * 0.23f
        val sleepy = !selected || progress >= 0.86f
        foodFacePaint.color = withAlpha(0xFF172447.toInt(), (245 * alphaScale).roundToInt())
        foodFacePaint.strokeWidth = (radius * 0.09f).coerceAtLeast(0.7f.dp)
        listOf(-0.34f, 0.34f).forEach { direction ->
            val eyeX = x + radius * direction
            if (sleepy) {
                canvas.drawArc(
                    RectF(
                        eyeX - radius * 0.13f,
                        eyeY - radius * 0.05f,
                        eyeX + radius * 0.13f,
                        eyeY + radius * 0.15f
                    ),
                    18f,
                    144f,
                    false,
                    foodFacePaint
                )
            } else {
                foodParticlePaint.color = withAlpha(0xFF172447.toInt(), (248 * alphaScale).roundToInt())
                canvas.drawCircle(eyeX, eyeY, radius * 0.135f, foodParticlePaint)
                foodParticlePaint.color = withAlpha(Color.WHITE, (245 * alphaScale).roundToInt())
                canvas.drawCircle(
                    eyeX - radius * 0.045f,
                    eyeY - radius * 0.052f,
                    radius * 0.046f,
                    foodParticlePaint
                )
                canvas.drawCircle(
                    eyeX + radius * 0.042f,
                    eyeY + radius * 0.04f,
                    radius * 0.022f,
                    foodParticlePaint
                )
            }
        }

        foodParticlePaint.color = withAlpha(FOOD_EVENT_PINK, (215 * alphaScale).roundToInt())
        canvas.drawOval(
            RectF(x - radius * 0.69f, y - radius * 0.01f, x - radius * 0.45f, y + radius * 0.16f),
            foodParticlePaint
        )
        canvas.drawOval(
            RectF(x + radius * 0.45f, y - radius * 0.01f, x + radius * 0.69f, y + radius * 0.16f),
            foodParticlePaint
        )

        val mouthCenterY = y + radius * 0.28f
        if (mouthOpen > 0.07f) {
            val mouthHalfWidth = radius * (0.22f + mouthOpen * 0.46f)
            val mouthHalfHeight = radius * (0.08f + mouthOpen * 0.46f)
            foodParticlePaint.color = withAlpha(FOOD_EVENT_PINK, (178 * alphaScale * mouthOpen).roundToInt())
            canvas.drawOval(
                RectF(
                    x - mouthHalfWidth * 1.08f,
                    mouthCenterY - mouthHalfHeight * 1.08f,
                    x + mouthHalfWidth * 1.08f,
                    mouthCenterY + mouthHalfHeight * 1.08f
                ),
                foodParticlePaint
            )
            foodMouthPaint.shader = RadialGradient(
                x,
                mouthCenterY,
                mouthHalfWidth.coerceAtLeast(1f),
                intArrayOf(
                    withAlpha(0xFF3C275F.toInt(), (255 * alphaScale).roundToInt()),
                    withAlpha(0xFF171331.toInt(), (255 * alphaScale).roundToInt())
                ),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawOval(
                RectF(
                    x - mouthHalfWidth,
                    mouthCenterY - mouthHalfHeight,
                    x + mouthHalfWidth,
                    mouthCenterY + mouthHalfHeight
                ),
                foodMouthPaint
            )
            foodMouthPaint.shader = null
            if (mouthOpen > 0.34f) {
                foodParticlePaint.color = withAlpha(0xFFF6F5FF.toInt(), (250 * alphaScale).roundToInt())
                val toothWidth = radius * 0.15f
                val toothHeight = radius * 0.18f
                listOf(-0.22f, 0.22f).forEach { direction ->
                    val toothX = x + radius * direction
                    canvas.drawRoundRect(
                        toothX - toothWidth / 2f,
                        mouthCenterY - mouthHalfHeight * 0.92f,
                        toothX + toothWidth / 2f,
                        mouthCenterY - mouthHalfHeight * 0.92f + toothHeight,
                        toothWidth / 2f,
                        toothWidth / 2f,
                        foodParticlePaint
                    )
                }
            }
            if (mouthOpen > 0.48f) {
                foodParticlePaint.color = withAlpha(0xFFFF8FBE.toInt(), (235 * alphaScale).roundToInt())
                canvas.drawOval(
                    RectF(
                        x - mouthHalfWidth * 0.42f,
                        mouthCenterY + mouthHalfHeight * 0.28f,
                        x + mouthHalfWidth * 0.42f,
                        mouthCenterY + mouthHalfHeight * 0.78f
                    ),
                    foodParticlePaint
                )
            }
            if (mouthOpen > 0.68f) {
                drawEventStar(canvas, x, mouthCenterY + radius * 0.12f, radius * 0.12f, 0xFFFFCE6E.toInt(), alphaScale)
            }
        } else {
            foodFacePaint.color = withAlpha(0xFF172447.toInt(), (232 * alphaScale).roundToInt())
            foodFacePaint.strokeWidth = (radius * 0.08f).coerceAtLeast(0.65f.dp)
            canvas.drawArc(
                RectF(
                    x - radius * 0.2f,
                    mouthCenterY - radius * 0.08f,
                    x + radius * 0.2f,
                    mouthCenterY + radius * 0.14f
                ),
                18f,
                144f,
                false,
                foodFacePaint
            )
        }

        if (selected) {
            drawFoodSatisfaction(canvas, x, y, radius, progress, alphaScale)
        }

        if (count > 1) {
            val countText = "×$count"
            val countX = x + radius * 0.92f
            val countY = y - radius * 0.72f
            val width = eventCountPaint.measureText(countText) + 7f.dp
            eventEclipsePaint.color = Color.argb((225 * alphaScale).roundToInt(), 12, 14, 42)
            canvas.drawRoundRect(
                countX - width / 2f,
                countY - 7f.dp,
                countX + width / 2f,
                countY + 4f.dp,
                5.5f.dp,
                5.5f.dp,
                eventEclipsePaint
            )
            eventCountPaint.color = withAlpha(Color.WHITE, (250 * alphaScale).roundToInt())
            canvas.drawText(countText, countX, countY + 1.5f.dp, eventCountPaint)
        }
        canvas.restore()
    }

    /** Chosen food-cluster story: at most three cute representatives fuse into one truthful ×N event. */
    private fun drawFoodClusterFusion(
        canvas: Canvas,
        x: Float,
        y: Float,
        progress: Float,
        edgeAlpha: Float,
        count: Int
    ) {
        val representedCount = minOf(count, 3)
        val merge = smoothStep(localProgress(progress, 0.18f, 0.62f))
        val miniFade = 1f - smoothStep(localProgress(progress, 0.5f, 0.66f))
        val baseRadius = FOOD_EVENT_MARKER_RADIUS_DP.dp
        repeat(representedCount) { index ->
            val spreadIndex = index - (representedCount - 1) / 2f
            val originX = x + spreadIndex * baseRadius * 4.2f
            val originY = y - if (index % 2 == 1) baseRadius * 2.6f else baseRadius * 0.45f
            val wobble = sin((progress * 5f + index * 0.7f) * Math.PI).toFloat() * baseRadius * 0.36f * (1f - merge)
            val miniX = lerp(originX, x, merge)
            val miniY = lerp(originY, y, merge) - wobble
            drawFoodFusionMiniMascot(
                canvas = canvas,
                x = miniX,
                y = miniY,
                radius = baseRadius * lerp(1.02f, 0.62f, merge),
                kind = index,
                alphaScale = miniFade * (0.62f + edgeAlpha * 0.38f)
            )
        }

        if (count > representedCount) {
            val extraCount = minOf(count - representedCount, 7)
            repeat(extraCount) { index ->
                val angle = index * Math.PI * 2.0 / extraCount + progress * Math.PI * 1.4
                val orbit = baseRadius * lerp(3.4f, 0.72f, merge)
                drawEventStar(
                    canvas,
                    x + cos(angle).toFloat() * orbit,
                    y + sin(angle).toFloat() * orbit * 0.56f,
                    baseRadius * 0.22f,
                    if (index % 2 == 0) FOOD_EVENT_CYAN else FOOD_EVENT_PINK,
                    miniFade * (0.62f + edgeAlpha * 0.38f)
                )
            }
        }

        val reveal = cubicOut(localProgress(progress, 0.5f, 0.69f))
        val finalScale = foodClusterFusionScale(progress) * reveal
        val mascotProgress = localProgress(progress, 0.5f, 1f)
        drawCuteFoodMascot(
            canvas = canvas,
            x = x,
            y = y,
            selected = true,
            progress = mascotProgress,
            edgeAlpha = edgeAlpha,
            count = count,
            scaleOverride = finalScale,
            alphaMultiplier = reveal,
            showFoodIntake = false
        )
    }

    private fun drawFoodFusionMiniMascot(
        canvas: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        kind: Int,
        alphaScale: Float
    ) {
        if (alphaScale <= 0.01f) return
        eventGlowPaint.shader = RadialGradient(
            x,
            y,
            radius * 1.7f,
            withAlpha(if (kind == 1) FOOD_EVENT_PINK else FOOD_EVENT_CYAN, (90 * alphaScale).roundToInt()),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(x, y, radius * 1.7f, eventGlowPaint)
        eventGlowPaint.shader = null
        foodBodyPaint.shader = RadialGradient(
            x - radius * 0.3f,
            y - radius * 0.35f,
            radius * 1.5f,
            intArrayOf(
                withAlpha(Color.WHITE, (245 * alphaScale).roundToInt()),
                withAlpha(if (kind == 1) 0xFFB394FF.toInt() else 0xFF7FDDE8.toInt(), (248 * alphaScale).roundToInt()),
                withAlpha(0xFF6650C5.toInt(), (250 * alphaScale).roundToInt())
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(x, y, radius, foodBodyPaint)
        repeat(3) { lobe ->
            canvas.drawCircle(x + (lobe - 1) * radius * 0.52f, y + radius * 0.66f, radius * 0.34f, foodBodyPaint)
        }
        foodBodyPaint.shader = null
        foodParticlePaint.color = withAlpha(0xFF172447.toInt(), (235 * alphaScale).roundToInt())
        canvas.drawCircle(x - radius * 0.32f, y - radius * 0.18f, radius * 0.11f, foodParticlePaint)
        canvas.drawCircle(x + radius * 0.32f, y - radius * 0.18f, radius * 0.11f, foodParticlePaint)
        foodFacePaint.color = withAlpha(0xFF172447.toInt(), (230 * alphaScale).roundToInt())
        foodFacePaint.strokeWidth = (radius * 0.08f).coerceAtLeast(0.55f.dp)
        canvas.drawArc(RectF(x - radius * 0.2f, y, x + radius * 0.2f, y + radius * 0.26f), 18f, 144f, false, foodFacePaint)
        drawFoodParticleGlyph(canvas, kind, x, y - radius * 1.55f, radius * 0.34f, kind * 18f, alphaScale)
    }

    private fun foodClusterFusionScale(progress: Float): Float = when {
        progress < 0.5f -> 0f
        progress < 0.69f -> lerp(0.72f, 2.78f, cubicOut(localProgress(progress, 0.5f, 0.69f)))
        progress < 0.82f -> 2.78f
        progress < 0.93f -> lerp(2.78f, 1.42f, smoothStep(localProgress(progress, 0.82f, 0.93f)))
        else -> lerp(1.42f, 1.14f, localProgress(progress, 0.93f, 1f))
    }

    private fun drawFoodParticles(
        canvas: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        progress: Float,
        alphaScale: Float
    ) {
        if (progress < 0.16f || progress > 0.74f) return
        repeat(10) { index ->
            val wave = index / 5
            val slot = index % 5
            val start = 0.16f + slot * 0.026f + wave * 0.15f
            val travel = ((progress - start) / 0.34f).coerceIn(0f, 1f)
            if (travel <= 0f || travel >= 1f) return@repeat

            val eased = 1f - (1f - travel) * (1f - travel) * (1f - travel)
            val side = if (index % 2 == 0) -1f else 1f
            val originX = x + side * radius * (3.35f + slot * 0.22f)
            val originY = y + radius * (-2.15f + slot * 0.92f - wave * 0.3f)
            val controlX = x - side * radius * (0.7f + slot * 0.16f)
            val controlY = y - radius * (2.25f - wave * 0.25f)
            val destinationX = x + side * radius * 0.04f
            val destinationY = y + radius * 0.3f
            val particleX = quadraticPoint(originX, controlX, destinationX, eased)
            val particleY = quadraticPoint(originY, controlY, destinationY, eased)
            val particleAlpha = alphaScale * (1f - ((travel - 0.78f) / 0.22f).coerceIn(0f, 1f))
            val particleSize = radius * (0.22f - eased * 0.08f)

            repeat(2) { trailIndex ->
                val trailTravel = (travel - 0.07f * (trailIndex + 1)).coerceAtLeast(0f)
                val trailEased = 1f - (1f - trailTravel) * (1f - trailTravel) * (1f - trailTravel)
                val trailX = quadraticPoint(originX, controlX, destinationX, trailEased)
                val trailY = quadraticPoint(originY, controlY, destinationY, trailEased)
                foodParticlePaint.color = withAlpha(
                    if (index % 3 == 0) FOOD_EVENT_PINK else FOOD_EVENT_CYAN,
                    (105 * particleAlpha * (1f - trailIndex * 0.3f)).roundToInt()
                )
                canvas.drawCircle(trailX, trailY, particleSize * (0.28f - trailIndex * 0.06f), foodParticlePaint)
            }

            drawFoodParticleGlyph(
                canvas = canvas,
                kind = index % 4,
                x = particleX,
                y = particleY,
                size = particleSize,
                rotation = index * 37f + travel * 210f,
                alphaScale = particleAlpha
            )
        }
    }

    private fun drawFoodSuctionWhorls(
        canvas: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        progress: Float,
        alphaScale: Float
    ) {
        val suction = ((progress - 0.16f) / 0.56f).coerceIn(0f, 1f)
        if (suction <= 0f || suction >= 1f) return
        val visibility = sin(suction * Math.PI).toFloat().coerceAtLeast(0f)
        repeat(3) { index ->
            val orbitRadius = radius * (1.55f + index * 0.58f - suction * 0.22f)
            eventOrbitPaint.strokeWidth = (radius * (0.045f - index * 0.006f)).coerceAtLeast(0.5f.dp)
            eventOrbitPaint.color = withAlpha(
                if (index == 1) FOOD_EVENT_PINK else FOOD_EVENT_CYAN,
                (148 * alphaScale * visibility * (1f - index * 0.18f)).roundToInt()
            )
            canvas.drawArc(
                RectF(
                    x - orbitRadius,
                    y - orbitRadius * 0.56f,
                    x + orbitRadius,
                    y + orbitRadius * 0.56f
                ),
                190f + index * 68f + suction * 170f,
                58f + index * 7f,
                false,
                eventOrbitPaint
            )
        }
    }

    private fun drawFoodParticleGlyph(
        canvas: Canvas,
        kind: Int,
        x: Float,
        y: Float,
        size: Float,
        rotation: Float,
        alphaScale: Float
    ) {
        canvas.save()
        canvas.rotate(rotation, x, y)
        when (kind % 3) {
            0 -> drawFriedChickenGlyph(canvas, x, y, size, alphaScale)
            1 -> drawWrappedCandyGlyph(canvas, x, y, size, alphaScale)
            else -> drawStrawberryGlyph(canvas, x, y, size, alphaScale)
        }
        canvas.restore()
    }

    private fun drawFriedChickenGlyph(canvas: Canvas, x: Float, y: Float, size: Float, alphaScale: Float) {
        val alpha = (alphaScale * 255).roundToInt().coerceIn(0, 255)
        foodDecorPath.reset()
        foodDecorPath.moveTo(x - size * 1.18f, y - size * 0.78f)
        foodDecorPath.cubicTo(x - size * 1.7f, y - size * 0.2f, x - size * 1.45f, y + size * 0.95f, x - size * 0.48f, y + size * 1.12f)
        foodDecorPath.cubicTo(x + size * 0.16f, y + size * 1.35f, x + size * 0.75f, y + size * 0.72f, x + size * 0.62f, y + size * 0.15f)
        foodDecorPath.cubicTo(x + size * 0.82f, y - size * 0.68f, x - size * 0.25f, y - size * 1.45f, x - size * 1.18f, y - size * 0.78f)
        foodDecorPath.close()
        foodParticlePaint.color = withAlpha(0xFFD97A26.toInt(), alpha)
        canvas.drawPath(foodDecorPath, foodParticlePaint)
        foodOutlinePaint.color = withAlpha(0xFFFFC15D.toInt(), (225 * alphaScale).roundToInt())
        foodOutlinePaint.strokeWidth = (size * 0.18f).coerceAtLeast(0.42f.dp)
        canvas.drawPath(foodDecorPath, foodOutlinePaint)
        foodParticlePaint.color = withAlpha(0xFF9E4F1D.toInt(), (220 * alphaScale).roundToInt())
        listOf(-0.82f to -0.36f, -0.55f to 0.42f, 0.08f to -0.18f).forEach { (dx, dy) ->
            canvas.drawCircle(x + size * dx, y + size * dy, size * 0.16f, foodParticlePaint)
        }
        foodFacePaint.color = withAlpha(0xFFFFF3D6.toInt(), (250 * alphaScale).roundToInt())
        foodFacePaint.strokeWidth = (size * 0.5f).coerceAtLeast(0.78f.dp)
        canvas.drawLine(x + size * 0.45f, y + size * 0.33f, x + size * 1.42f, y + size * 1.08f, foodFacePaint)
        foodParticlePaint.color = withAlpha(0xFFFFF3D6.toInt(), (250 * alphaScale).roundToInt())
        canvas.drawCircle(x + size * 1.48f, y + size * 1.08f, size * 0.34f, foodParticlePaint)
        canvas.drawCircle(x + size * 1.26f, y + size * 1.31f, size * 0.28f, foodParticlePaint)
    }

    private fun drawWrappedCandyGlyph(canvas: Canvas, x: Float, y: Float, size: Float, alphaScale: Float) {
        foodDecorPath.reset()
        foodDecorPath.moveTo(x - size * 1.75f, y)
        foodDecorPath.lineTo(x - size * 1.15f, y - size * 0.82f)
        foodDecorPath.lineTo(x - size * 0.78f, y - size * 0.48f)
        foodDecorPath.lineTo(x - size * 0.78f, y + size * 0.48f)
        foodDecorPath.lineTo(x - size * 1.15f, y + size * 0.82f)
        foodDecorPath.close()
        foodParticlePaint.color = withAlpha(0xFF72E7F2.toInt(), (242 * alphaScale).roundToInt())
        canvas.drawPath(foodDecorPath, foodParticlePaint)
        canvas.save()
        canvas.scale(-1f, 1f, x, y)
        canvas.drawPath(foodDecorPath, foodParticlePaint)
        canvas.restore()
        foodParticlePaint.color = withAlpha(0xFFFF79B7.toInt(), (250 * alphaScale).roundToInt())
        canvas.drawRoundRect(
            x - size * 0.92f,
            y - size * 0.62f,
            x + size * 0.92f,
            y + size * 0.62f,
            size * 0.38f,
            size * 0.38f,
            foodParticlePaint
        )
        foodOutlinePaint.color = withAlpha(Color.WHITE, (230 * alphaScale).roundToInt())
        foodOutlinePaint.strokeWidth = (size * 0.14f).coerceAtLeast(0.42f.dp)
        canvas.drawRoundRect(
            x - size * 0.92f,
            y - size * 0.62f,
            x + size * 0.92f,
            y + size * 0.62f,
            size * 0.38f,
            size * 0.38f,
            foodOutlinePaint
        )
        foodFacePaint.color = withAlpha(0xFFFFE271.toInt(), (245 * alphaScale).roundToInt())
        foodFacePaint.strokeWidth = (size * 0.22f).coerceAtLeast(0.5f.dp)
        canvas.drawLine(x - size * 0.42f, y - size * 0.46f, x + size * 0.18f, y + size * 0.46f, foodFacePaint)
        canvas.drawLine(x + size * 0.12f, y - size * 0.46f, x + size * 0.66f, y + size * 0.32f, foodFacePaint)
    }

    private fun drawStrawberryGlyph(canvas: Canvas, x: Float, y: Float, size: Float, alphaScale: Float) {
        foodDecorPath.reset()
        foodDecorPath.moveTo(x, y + size * 1.35f)
        foodDecorPath.cubicTo(x - size * 1.22f, y + size * 0.54f, x - size * 1.08f, y - size * 0.76f, x, y - size * 0.82f)
        foodDecorPath.cubicTo(x + size * 1.08f, y - size * 0.76f, x + size * 1.22f, y + size * 0.54f, x, y + size * 1.35f)
        foodDecorPath.close()
        foodParticlePaint.color = withAlpha(0xFFFF4F70.toInt(), (250 * alphaScale).roundToInt())
        canvas.drawPath(foodDecorPath, foodParticlePaint)
        foodParticlePaint.color = withAlpha(0xFF70D99A.toInt(), (245 * alphaScale).roundToInt())
        foodDecorPath.reset()
        foodDecorPath.moveTo(x - size * 0.9f, y - size * 0.72f)
        foodDecorPath.lineTo(x - size * 0.24f, y - size * 0.9f)
        foodDecorPath.lineTo(x, y - size * 1.42f)
        foodDecorPath.lineTo(x + size * 0.24f, y - size * 0.9f)
        foodDecorPath.lineTo(x + size * 0.9f, y - size * 0.72f)
        foodDecorPath.lineTo(x, y - size * 0.5f)
        foodDecorPath.close()
        canvas.drawPath(foodDecorPath, foodParticlePaint)
        foodParticlePaint.color = withAlpha(0xFFFFF0A8.toInt(), (240 * alphaScale).roundToInt())
        listOf(-0.42f to -0.28f, 0.38f to -0.22f, -0.2f to 0.32f, 0.28f to 0.48f).forEach { (dx, dy) ->
            canvas.drawOval(
                RectF(
                    x + size * dx - size * 0.07f,
                    y + size * dy - size * 0.13f,
                    x + size * dx + size * 0.07f,
                    y + size * dy + size * 0.13f
                ),
                foodParticlePaint
            )
        }
    }

    private fun drawFoodSatisfaction(
        canvas: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        progress: Float,
        alphaScale: Float
    ) {
        val joy = ((progress - 0.7f) / 0.24f).coerceIn(0f, 1f)
        if (joy <= 0f || joy >= 1f) return
        val visibility = sin(joy * Math.PI).toFloat().coerceAtLeast(0f)
        drawFoodHeart(
            canvas,
            x + radius * 0.82f,
            y - radius * (0.82f + joy * 0.62f),
            radius * 0.22f,
            alphaScale * visibility
        )
        repeat(3) { index ->
            val angle = -2.5f + index * 1.18f
            val sparkleX = x + cos(angle.toDouble()).toFloat() * radius * (1.25f + joy * 0.42f)
            val sparkleY = y + sin(angle.toDouble()).toFloat() * radius * (1.02f + joy * 0.28f)
            drawEventStar(
                canvas,
                sparkleX,
                sparkleY,
                radius * (0.1f + index * 0.025f),
                if (index == 1) 0xFFFFCE6E.toInt() else FOOD_EVENT_CYAN,
                alphaScale * visibility
            )
        }
    }

    private fun drawFoodHeart(
        canvas: Canvas,
        x: Float,
        y: Float,
        size: Float,
        alphaScale: Float
    ) {
        foodDecorPath.reset()
        foodDecorPath.moveTo(x, y + size * 0.82f)
        foodDecorPath.cubicTo(x - size * 1.35f, y + size * 0.05f, x - size * 0.82f, y - size, x, y - size * 0.34f)
        foodDecorPath.cubicTo(x + size * 0.82f, y - size, x + size * 1.35f, y + size * 0.05f, x, y + size * 0.82f)
        foodDecorPath.close()
        foodParticlePaint.color = withAlpha(FOOD_EVENT_PINK, (242 * alphaScale).roundToInt())
        canvas.drawPath(foodDecorPath, foodParticlePaint)
    }

    private fun quadraticPoint(start: Float, control: Float, end: Float, amount: Float): Float {
        val inverse = 1f - amount.coerceIn(0f, 1f)
        return inverse * inverse * start + 2f * inverse * amount * control + amount * amount * end
    }

    private fun foodMascotScale(progress: Float): Float = when {
        progress < 0.1f -> lerp(1f, 1.32f, progress / 0.1f)
        progress < 0.24f -> lerp(1.32f, 2.78f, (progress - 0.1f) / 0.14f)
        progress < 0.7f -> 2.78f + sin((progress - 0.24f) / 0.46f * Math.PI * 3.0).toFloat() * 0.055f
        progress < 0.88f -> lerp(2.78f, 1.42f, (progress - 0.7f) / 0.18f)
        else -> lerp(1.42f, 1.14f, (progress - 0.88f) / 0.12f)
    }

    private fun foodMouthOpen(progress: Float): Float = when {
        progress < 0.12f -> 0f
        progress < 0.26f -> ((progress - 0.12f) / 0.14f).coerceIn(0f, 1f)
        progress < 0.64f -> 1f
        progress < 0.72f -> (1f - (progress - 0.64f) / 0.08f).coerceIn(0f, 1f)
        else -> 0f
    }

    private fun foodChewAmount(progress: Float): Float {
        val chewWindow = ((progress - 0.68f) / 0.18f).coerceIn(0f, 1f)
        return sin(chewWindow * Math.PI * 4.0).toFloat().coerceAtLeast(0f) *
            sin(chewWindow * Math.PI).toFloat().coerceAtLeast(0f)
    }

    private fun lerp(start: Float, end: Float, amount: Float): Float =
        start + (end - start) * amount.coerceIn(0f, 1f)

    private fun localProgress(progress: Float, start: Float, end: Float): Float =
        ((progress - start) / (end - start)).coerceIn(0f, 1f)

    private fun smoothStep(amount: Float): Float {
        val value = amount.coerceIn(0f, 1f)
        return value * value * (3f - 2f * value)
    }

    private fun cubicOut(amount: Float): Float {
        val inverse = 1f - amount.coerceIn(0f, 1f)
        return 1f - inverse * inverse * inverse
    }

    private fun drawUserEventBeams(
        canvas: Canvas,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        start: Long,
        end: Long
    ) {
        visualEventClusters(left, right, start, end).forEach { cluster ->
            val x = xFor(cluster.anchorTimeMillis, left, right, start, end)
            val selected = selectedUserEventIndex in cluster.eventIndices
            drawEventBeam(
                canvas,
                x,
                top,
                eventRailY(bottom),
                eventAccent(cluster),
                selected,
                edgeFade(x, left, right)
            )
        }
    }

    private fun drawEventBeam(
        canvas: Canvas,
        x: Float,
        top: Float,
        bottom: Float,
        accent: Int,
        selected: Boolean,
        edgeAlpha: Float
    ) {
        val baseAlpha = if (selected) 1f else 0.56f
        val reveal = if (selected) observationProgress.coerceAtLeast(0.35f) else 1f
        // Event rays remain legible near the softened chart edges without becoming hard borders.
        val softenedEdgeAlpha = 0.48f + edgeAlpha * 0.52f
        val alphaScale = baseAlpha * reveal * softenedEdgeAlpha
        val beamEndY = bottom - 7f.dp

        eventBeamGlowPaint.strokeWidth = if (selected) 6.2f.dp else 4.8f.dp
        eventBeamGlowPaint.shader = LinearGradient(
            x,
            top,
            x,
            beamEndY,
            intArrayOf(
                Color.TRANSPARENT,
                withAlpha(accent, (54 * alphaScale).roundToInt()),
                withAlpha(accent, (126 * alphaScale).roundToInt()),
                withAlpha(blendColors(accent, Color.WHITE, 0.28f), (178 * alphaScale).roundToInt())
            ),
            floatArrayOf(0f, 0.24f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawLine(x, top, x, beamEndY, eventBeamGlowPaint)
        eventBeamGlowPaint.shader = null

        // Two restrained chromatic fringes make the beam read like refracted starlight.
        eventBeamCorePaint.strokeWidth = if (selected) 1.35f.dp else 1.05f.dp
        eventBeamCorePaint.color = withAlpha(accent, (92 * alphaScale).roundToInt())
        canvas.drawLine(x - 0.9f.dp, top + 10f.dp, x - 0.9f.dp, beamEndY, eventBeamCorePaint)
        eventBeamCorePaint.color = withAlpha(
            blendColors(accent, 0xFFBDEEFF.toInt(), 0.58f),
            (78 * alphaScale).roundToInt()
        )
        canvas.drawLine(x + 0.9f.dp, top + 16f.dp, x + 0.9f.dp, beamEndY, eventBeamCorePaint)

        eventBeamCorePaint.strokeWidth = if (selected) 1.05f.dp else 0.82f.dp
        eventBeamCorePaint.shader = LinearGradient(
            x,
            top,
            x,
            beamEndY,
            intArrayOf(
                withAlpha(accent, (70 * alphaScale).roundToInt()),
                withAlpha(blendColors(accent, Color.WHITE, 0.46f), (202 * alphaScale).roundToInt()),
                withAlpha(Color.WHITE, (255 * alphaScale).roundToInt())
            ),
            floatArrayOf(0f, 0.62f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawLine(x, top, x, beamEndY, eventBeamCorePaint)
        eventBeamCorePaint.shader = null
        drawEventBeamAnchorFlare(canvas, x, beamEndY, accent, alphaScale, selected)

        if (selected) {
            val sparkleY = bottom - (bottom - top) * celestialRotationProgress
            eventGlowPaint.shader = RadialGradient(
                x,
                sparkleY,
                6.8f.dp,
                intArrayOf(
                    withAlpha(Color.WHITE, (225 * reveal).roundToInt()),
                    withAlpha(accent, (96 * reveal).roundToInt()),
                    Color.TRANSPARENT
                ),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(x, sparkleY, 6.8f.dp, eventGlowPaint)
            eventGlowPaint.shader = null
            eventCorePaint.color = withAlpha(Color.WHITE, (235 * reveal).roundToInt())
            canvas.drawCircle(x, sparkleY, 1.05f.dp, eventCorePaint)
        }
    }

    private fun drawEventBeamAnchorFlare(
        canvas: Canvas,
        x: Float,
        y: Float,
        accent: Int,
        alphaScale: Float,
        selected: Boolean
    ) {
        val radius = (if (selected) 10.5f else 7.4f).dp
        eventGlowPaint.shader = RadialGradient(
            x,
            y,
            radius,
            intArrayOf(
                withAlpha(Color.WHITE, (188 * alphaScale).roundToInt()),
                withAlpha(accent, (112 * alphaScale).roundToInt()),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.34f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(x, y, radius, eventGlowPaint)
        eventGlowPaint.shader = null
        drawEventStar(
            canvas,
            x,
            y,
            (if (selected) 4.2f else 3.2f).dp,
            blendColors(accent, Color.WHITE, 0.7f),
            alphaScale.coerceIn(0f, 1f)
        )
    }

    private fun drawUserEventMarkers(
        canvas: Canvas,
        left: Float,
        right: Float,
        bottom: Float,
        start: Long,
        end: Long
    ) {
        visualEventClusters(left, right, start, end).forEach { cluster ->
            val x = xFor(cluster.anchorTimeMillis, left, right, start, end)
            val y = eventRailY(bottom)
            val selected = selectedUserEventIndex in cluster.eventIndices
            val edgeAlpha = edgeFade(x, left, right)
            if (cluster.eventIndices.size == 1) {
                drawUserEventMarker(
                    canvas,
                    userEvents[cluster.eventIndices.first()],
                    x,
                    y,
                    selected,
                    edgeAlpha
                )
            } else {
                drawEventClusterMarker(canvas, cluster, x, y, selected, edgeAlpha)
            }
        }
    }

    private fun drawUserEventMarker(
        canvas: Canvas,
        event: TrendUserEvent,
        x: Float,
        y: Float,
        selected: Boolean,
        edgeAlpha: Float
    ) {
        val accent = eventAccent(event)
        val motionProgress = if (selected) celestialRotationProgress else 0f
        val radius = EVENT_MARKER_RADIUS_DP.dp * if (selected) eventSelectionScale(motionProgress) else 1f
        val alphaScale = eventMarkerVisibility(edgeAlpha)
        drawEventMarkerShell(canvas, x, y, radius, accent, alphaScale)
        if (selected) {
            drawEventSelectionOrbit(canvas, x, y, radius, accent, motionProgress, alphaScale)
        }

        if (event.kind == TrendUserEventKind.SOURCE_SWITCH) {
            drawSourceJumpGlyph(canvas, x, y, radius, selected, alphaScale)
        } else {
            drawGoldenFingerGlyph(canvas, x, y, radius, selected, alphaScale)
        }
    }

    private fun drawEventMarkerShell(
        canvas: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        accent: Int,
        alphaScale: Float
    ) {
        eventEclipsePaint.shader = RadialGradient(
            x,
            y,
            radius * 1.58f,
            intArrayOf(
                Color.argb((238 * alphaScale).roundToInt(), 3, 10, 23),
                Color.argb((222 * alphaScale).roundToInt(), 6, 14, 29),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.7f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(x, y, radius * 1.58f, eventEclipsePaint)
        eventEclipsePaint.shader = null

        eventGlowPaint.shader = RadialGradient(
            x,
            y,
            radius * 1.72f,
            intArrayOf(
                withAlpha(accent, (86 * alphaScale).roundToInt()),
                withAlpha(accent, (42 * alphaScale).roundToInt()),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.58f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(x, y, radius * 1.72f, eventGlowPaint)
        eventGlowPaint.shader = null

        eventOrbitPaint.strokeWidth = 0.85f.dp
        eventOrbitPaint.color = withAlpha(
            blendColors(accent, Color.WHITE, 0.46f),
            (224 * alphaScale).roundToInt()
        )
        canvas.drawCircle(x, y, radius * 1.08f, eventOrbitPaint)
    }

    private fun drawEventSelectionOrbit(
        canvas: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        accent: Int,
        progress: Float,
        alphaScale: Float
    ) {
        val flourish = sin((progress.coerceIn(0f, 1f) * Math.PI)).toFloat().coerceAtLeast(0.18f)
        eventOrbitPaint.strokeWidth = (radius * 0.045f).coerceAtLeast(0.55f.dp)
        eventOrbitPaint.color = withAlpha(
            blendColors(accent, Color.WHITE, 0.54f),
            (170 * alphaScale * flourish).roundToInt()
        )
        canvas.save()
        canvas.rotate(progress * 300f, x, y)
        canvas.drawOval(
            RectF(x - radius * 1.52f, y - radius * 0.64f, x + radius * 1.52f, y + radius * 0.64f),
            eventOrbitPaint
        )
        repeat(3) { index ->
            val angle = progress * Math.PI * 2.0 + index * Math.PI * 2.0 / 3.0
            val starX = x + cos(angle).toFloat() * radius * 1.46f
            val starY = y + sin(angle).toFloat() * radius * 0.6f
            drawEventStar(
                canvas,
                starX,
                starY,
                radius * (0.1f + index * 0.015f),
                if (index == 1) Color.WHITE else accent,
                alphaScale * flourish
            )
        }
        canvas.restore()
    }

    private fun eventMarkerVisibility(edgeAlpha: Float): Float =
        0.94f + edgeAlpha * 0.06f

    private fun drawSourceJumpGlyph(
        canvas: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        selected: Boolean,
        alphaScale: Float
    ) {
        if (selected) {
            drawDoublePortalSourceWarp(canvas, x, y, radius, celestialRotationProgress, alphaScale)
            return
        }
        val progress = if (selected) celestialRotationProgress else 0.42f
        val portalX = x + radius * 0.3f
        val portalPulse = if (selected) {
            (sin(progress * Math.PI * 2.0) * 0.5 + 0.5).toFloat()
        } else {
            0.45f
        }
        val portalBounds = RectF(
            portalX - radius * (0.42f + portalPulse * 0.06f),
            y - radius * (0.92f + portalPulse * 0.06f),
            portalX + radius * (0.42f + portalPulse * 0.06f),
            y + radius * (0.92f + portalPulse * 0.06f)
        )
        eventOrbitPaint.strokeWidth = (radius * 0.18f).coerceAtLeast(0.8f.dp)
        eventOrbitPaint.shader = SweepGradient(
            portalX,
            y,
            intArrayOf(
                withAlpha(0xFF7657FF.toInt(), (225 * alphaScale).roundToInt()),
                withAlpha(0xFF8FD9FF.toInt(), (245 * alphaScale).roundToInt()),
                withAlpha(0xFF4938B8.toInt(), (186 * alphaScale).roundToInt()),
                withAlpha(0xFF7657FF.toInt(), (225 * alphaScale).roundToInt())
            ),
            null
        )
        canvas.drawOval(portalBounds, eventOrbitPaint)
        eventOrbitPaint.shader = null
        eventOrbitPaint.strokeWidth = (radius * 0.055f).coerceAtLeast(0.45f.dp)
        eventOrbitPaint.color = withAlpha(0xFFB9E7FF.toInt(), (145 * alphaScale).roundToInt())
        canvas.drawOval(
            RectF(
                portalBounds.left + radius * 0.16f,
                portalBounds.top + radius * 0.16f,
                portalBounds.right - radius * 0.16f,
                portalBounds.bottom - radius * 0.16f
            ),
            eventOrbitPaint
        )

        val approach = (progress / 0.64f).coerceIn(0f, 1f)
        val shipVisible = (1f - ((progress - 0.58f) / 0.2f).coerceIn(0f, 1f))
        if (shipVisible > 0.02f) {
            val shipX = x - radius * 1.02f + radius * 1.25f * approach
            val shipScale = 1f - approach * 0.3f
            eventRayPaint.strokeWidth = (radius * 0.08f).coerceAtLeast(0.5f.dp)
            eventRayPaint.color = withAlpha(0xFF706BFF.toInt(), (150 * alphaScale * shipVisible).roundToInt())
            canvas.drawLine(x - radius * 1.35f, y, shipX - radius * 0.2f, y, eventRayPaint)
            drawMiniStarship(canvas, shipX, y, radius * 0.72f * shipScale, alphaScale * shipVisible)
        }

        if (selected && progress > 0.66f) {
            val emergence = ((progress - 0.66f) / 0.34f).coerceIn(0f, 1f)
            val starX = portalX + radius * (0.55f + emergence * 0.56f)
            drawEventStar(
                canvas,
                starX,
                y,
                radius * (0.18f + 0.12f * sin(emergence * Math.PI).toFloat()),
                0xFFBCEBFF.toInt(),
                alphaScale * (1f - emergence * 0.28f)
            )
        }
    }

    /** Chosen source-switch story: one collapsed icon opens into two gates and an accelerating ship. */
    private fun drawDoublePortalSourceWarp(
        canvas: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        progress: Float,
        alphaScale: Float
    ) {
        val gateReveal = cubicOut(localProgress(progress, 0.06f, 0.24f))
        val gateSettle = 1f - smoothStep(localProgress(progress, 0.82f, 1f)) * 0.35f
        val leftGateX = x - radius * 0.72f
        val rightGateX = x + radius * 0.72f
        val gateHeight = radius * lerp(0.32f, 1.24f, gateReveal) * gateSettle
        drawWarpGate(
            canvas,
            leftGateX,
            y,
            radius * 0.45f,
            gateHeight,
            progress * 420f,
            EVENT_SOURCE_COLOR,
            alphaScale * gateReveal
        )
        drawWarpGate(
            canvas,
            rightGateX,
            y,
            radius * 0.45f,
            gateHeight,
            -progress * 460f,
            0xFF73DFFF.toInt(),
            alphaScale * gateReveal
        )

        val oldSourceFade = 1f - smoothStep(localProgress(progress, 0.2f, 0.44f))
        drawEventStar(
            canvas,
            x - radius * 1.46f,
            y,
            radius * 0.18f,
            EVENT_SOURCE_COLOR,
            alphaScale * oldSourceFade
        )

        val travel = localProgress(progress, 0.2f, 0.72f)
        val acceleratedTravel = travel * travel
        val shipX = lerp(x - radius * 1.42f, x + radius * 1.42f, acceleratedTravel)
        val shipVisible = sin(travel * Math.PI).toFloat().coerceAtLeast(0f)
        if (shipVisible > 0.02f) {
            val streakLength = radius * (0.22f + travel * 1.1f)
            repeat(4) { index ->
                val offsetY = (index - 1.5f) * radius * 0.13f
                eventRayPaint.strokeWidth = (radius * (0.055f - index * 0.006f)).coerceAtLeast(0.42f.dp)
                eventRayPaint.color = withAlpha(
                    if (index % 2 == 0) 0xFF7EEBFF.toInt() else 0xFF8B72FF.toInt(),
                    (185 * alphaScale * shipVisible * (1f - index * 0.14f)).roundToInt()
                )
                canvas.drawLine(
                    shipX - streakLength * (0.55f + index * 0.14f),
                    y + offsetY,
                    shipX - radius * 0.2f,
                    y + offsetY,
                    eventRayPaint
                )
            }
            val squash = 1f + travel * 0.46f
            canvas.save()
            canvas.scale(squash, 1f / squash.coerceAtLeast(1f), shipX, y)
            drawMiniStarship(canvas, shipX, y, radius * 0.58f, alphaScale * shipVisible)
            canvas.restore()
        }

        val newSourceReveal = cubicOut(localProgress(progress, 0.66f, 0.84f))
        if (newSourceReveal > 0f) {
            val pulse = sin(localProgress(progress, 0.66f, 0.92f) * Math.PI).toFloat().coerceAtLeast(0f)
            glowEventCore(
                canvas,
                x + radius * 1.48f,
                y,
                radius * (0.18f + pulse * 0.18f),
                0xFFBCEBFF.toInt(),
                alphaScale * newSourceReveal
            )
            drawEventStar(
                canvas,
                x + radius * 1.48f,
                y,
                radius * (0.18f + pulse * 0.1f),
                0xFFDCF8FF.toInt(),
                alphaScale * newSourceReveal
            )
        }
    }

    private fun drawWarpGate(
        canvas: Canvas,
        x: Float,
        y: Float,
        halfWidth: Float,
        halfHeight: Float,
        rotation: Float,
        accent: Int,
        alphaScale: Float
    ) {
        if (alphaScale <= 0.01f) return
        eventGlowPaint.shader = RadialGradient(
            x,
            y,
            halfHeight * 1.25f,
            withAlpha(accent, (112 * alphaScale).roundToInt()),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(x, y, halfHeight * 1.25f, eventGlowPaint)
        eventGlowPaint.shader = null
        canvas.save()
        canvas.rotate(rotation, x, y)
        eventOrbitPaint.strokeWidth = (halfWidth * 0.32f).coerceAtLeast(0.75f.dp)
        eventOrbitPaint.shader = SweepGradient(
            x,
            y,
            intArrayOf(
                withAlpha(0xFF795CFF.toInt(), (230 * alphaScale).roundToInt()),
                withAlpha(accent, (250 * alphaScale).roundToInt()),
                withAlpha(Color.WHITE, (235 * alphaScale).roundToInt()),
                withAlpha(0xFF795CFF.toInt(), (230 * alphaScale).roundToInt())
            ),
            null
        )
        canvas.drawOval(RectF(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight), eventOrbitPaint)
        eventOrbitPaint.shader = null
        eventOrbitPaint.strokeWidth = (halfWidth * 0.1f).coerceAtLeast(0.42f.dp)
        eventOrbitPaint.color = withAlpha(Color.WHITE, (158 * alphaScale).roundToInt())
        canvas.drawOval(
            RectF(x - halfWidth * 0.54f, y - halfHeight * 0.82f, x + halfWidth * 0.54f, y + halfHeight * 0.82f),
            eventOrbitPaint
        )
        canvas.restore()
    }

    private fun glowEventCore(
        canvas: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        color: Int,
        alphaScale: Float
    ) {
        eventGlowPaint.shader = RadialGradient(
            x,
            y,
            radius * 4f,
            withAlpha(color, (180 * alphaScale).roundToInt()),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(x, y, radius * 4f, eventGlowPaint)
        eventGlowPaint.shader = null
    }

    private fun drawMiniStarship(
        canvas: Canvas,
        x: Float,
        y: Float,
        size: Float,
        alphaScale: Float
    ) {
        eventGlyphPath.reset()
        eventGlyphPath.moveTo(x + size * 0.78f, y)
        eventGlyphPath.lineTo(x - size * 0.58f, y - size * 0.46f)
        eventGlyphPath.lineTo(x - size * 0.28f, y)
        eventGlyphPath.lineTo(x - size * 0.58f, y + size * 0.46f)
        eventGlyphPath.close()
        eventShipPaint.shader = LinearGradient(
            x - size,
            y,
            x + size,
            y,
            withAlpha(0xFF6E75D9.toInt(), (235 * alphaScale).roundToInt()),
            withAlpha(0xFFD8F5FF.toInt(), (255 * alphaScale).roundToInt()),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(eventGlyphPath, eventShipPaint)
        eventShipPaint.shader = null
        eventOrbitPaint.strokeWidth = (size * 0.08f).coerceAtLeast(0.4f.dp)
        eventOrbitPaint.color = withAlpha(Color.WHITE, (220 * alphaScale).roundToInt())
        canvas.drawPath(eventGlyphPath, eventOrbitPaint)
    }

    private fun drawGoldenFingerGlyph(
        canvas: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        selected: Boolean,
        alphaScale: Float
    ) {
        if (selected) {
            drawOverlordCoronaTouch(canvas, x, y, radius, celestialRotationProgress, alphaScale)
            return
        }
        val progress = if (selected) celestialRotationProgress else 0.42f
        val planetX = x + radius * 0.18f
        val planetY = y + radius * 0.42f
        val planetRadius = radius * 0.34f
        val contactStrength = when {
            !selected -> 0.72f
            progress < 0.32f -> 0f
            progress < 0.58f -> sin(((progress - 0.32f) / 0.26f) * Math.PI).toFloat()
            else -> (1f - (progress - 0.58f) / 0.42f).coerceIn(0f, 1f) * 0.36f
        }
        val alignment = if (selected) ((progress - 0.38f) / 0.38f).coerceIn(0f, 1f) else 0.76f

        eventCorePaint.shader = RadialGradient(
            planetX - planetRadius * 0.3f,
            planetY - planetRadius * 0.35f,
            planetRadius * 1.5f,
            intArrayOf(
                withAlpha(0xFFD9FFFF.toInt(), (255 * alphaScale).roundToInt()),
                withAlpha(0xFF36B7D4.toInt(), (245 * alphaScale).roundToInt()),
                withAlpha(0xFF0A4774.toInt(), (255 * alphaScale).roundToInt())
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(planetX, planetY, planetRadius, eventCorePaint)
        eventCorePaint.shader = null

        eventOrbitPaint.strokeWidth = (radius * 0.055f).coerceAtLeast(0.45f.dp)
        eventOrbitPaint.color = withAlpha(0xFF9EEBFF.toInt(), (190 * alphaScale).roundToInt())
        canvas.save()
        canvas.rotate(-18f + (1f - alignment) * 22f, planetX, planetY)
        canvas.drawOval(
            RectF(
                planetX - radius * 0.72f,
                planetY - radius * 0.25f,
                planetX + radius * 0.72f,
                planetY + radius * 0.25f
            ),
            eventOrbitPaint
        )
        canvas.restore()

        val descend = (progress / 0.34f).coerceIn(0f, 1f)
        val lift = ((progress - 0.58f) / 0.42f).coerceIn(0f, 1f)
        val fingerAlpha = if (selected) (1f - lift).coerceAtLeast(0.08f) else 1f
        val contactY = planetY - planetRadius * 1.08f
        val tipX = planetX - radius * 0.08f
        val tipY = contactY - radius * (1f - descend) * 0.9f - radius * lift * 0.45f
        val startX = tipX - radius * 0.5f
        val startY = tipY - radius * 0.76f
        val fingerColor = withAlpha(
            0xFFFFD778.toInt(),
            (245 * alphaScale * fingerAlpha).roundToInt()
        )
        val directionLength = hypot(tipX - startX, tipY - startY).coerceAtLeast(1f)
        val directionX = (tipX - startX) / directionLength
        val directionY = (tipY - startY) / directionLength
        val normalX = -directionY
        val normalY = directionX
        val palmX = startX + directionX * radius * 0.08f
        val palmY = startY + directionY * radius * 0.08f
        val wristX = palmX - directionX * radius * 0.36f
        val wristY = palmY - directionY * radius * 0.36f

        eventFingerPaint.color = fingerColor
        eventFingerPaint.strokeWidth = (radius * 0.22f).coerceAtLeast(1.15f.dp)
        canvas.drawLine(palmX, palmY, tipX, tipY, eventFingerPaint)
        eventFingerPaint.strokeWidth = (radius * 0.3f).coerceAtLeast(1.35f.dp)
        canvas.drawLine(wristX, wristY, palmX, palmY, eventFingerPaint)
        eventCorePaint.color = fingerColor
        canvas.drawCircle(palmX, palmY, (radius * 0.21f).coerceAtLeast(1.1f.dp), eventCorePaint)

        eventFingerPaint.strokeWidth = (radius * 0.135f).coerceAtLeast(0.78f.dp)
        canvas.drawLine(
            palmX - normalX * radius * 0.03f,
            palmY - normalY * radius * 0.03f,
            palmX - normalX * radius * 0.42f + directionX * radius * 0.1f,
            palmY - normalY * radius * 0.42f + directionY * radius * 0.1f,
            eventFingerPaint
        )
        repeat(2) { foldedIndex ->
            val offset = radius * (0.13f + foldedIndex * 0.13f)
            canvas.drawLine(
                palmX + normalX * offset - directionX * radius * 0.08f,
                palmY + normalY * offset - directionY * radius * 0.08f,
                palmX + normalX * offset + directionX * radius * 0.16f,
                palmY + normalY * offset + directionY * radius * 0.16f,
                eventFingerPaint
            )
        }
        eventCorePaint.color = withAlpha(0xFFFFE8A6.toInt(), (255 * alphaScale * fingerAlpha).roundToInt())
        canvas.drawCircle(tipX, tipY, (radius * 0.12f).coerceAtLeast(0.72f.dp), eventCorePaint)

        if (contactStrength > 0.02f) {
            drawEventStar(
                canvas,
                tipX,
                contactY,
                radius * (0.22f + contactStrength * 0.18f),
                0xFFFFE59A.toInt(),
                alphaScale * contactStrength
            )
            eventOrbitPaint.color = withAlpha(
                0xFFFFD778.toInt(),
                (150 * alphaScale * contactStrength).roundToInt()
            )
            repeat(2) { index ->
                val ripple = radius * (0.44f + index * 0.28f + contactStrength * 0.16f)
                canvas.drawOval(
                    RectF(
                        planetX - ripple,
                        planetY - ripple * 0.28f,
                        planetX + ripple,
                        planetY + ripple * 0.28f
                    ),
                    eventOrbitPaint
                )
            }
        }

        if (selected && lift > 0.08f) {
            repeat(4) { index ->
                val dustProgress = (lift + index * 0.14f).coerceAtMost(1f)
                val dustX = tipX - radius * 0.18f * index
                val dustY = tipY - radius * dustProgress * (0.2f + index * 0.12f)
                eventCorePaint.color = withAlpha(
                    0xFFFFD778.toInt(),
                    (155 * alphaScale * (1f - dustProgress)).roundToInt()
                )
                canvas.drawCircle(dustX, dustY, (0.65f + index * 0.1f).dp, eventCorePaint)
            }
        }
    }

    /** Chosen calibration story: a cartoon cosmic-overlord hand makes a vast solar-corona touch. */
    private fun drawOverlordCoronaTouch(
        canvas: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        progress: Float,
        alphaScale: Float
    ) {
        val planetX = x + radius * 0.12f
        val planetY = y + radius * 0.66f
        val planetRadius = radius * 0.38f
        eventCorePaint.shader = RadialGradient(
            planetX - planetRadius * 0.3f,
            planetY - planetRadius * 0.36f,
            planetRadius * 1.6f,
            intArrayOf(
                withAlpha(0xFFFFFFD2.toInt(), (255 * alphaScale).roundToInt()),
                withAlpha(0xFFFFBE3D.toInt(), (252 * alphaScale).roundToInt()),
                withAlpha(0xFFB84B2D.toInt(), (245 * alphaScale).roundToInt())
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(planetX, planetY, planetRadius, eventCorePaint)
        eventCorePaint.shader = null

        val descend = smoothStep(localProgress(progress, 0.08f, 0.4f))
        val retract = smoothStep(localProgress(progress, 0.82f, 1f))
        val contactY = planetY - planetRadius * 1.04f
        val tipY = contactY - radius * (1f - descend) * 1.5f - radius * retract * 0.75f
        val handAlpha = (1f - retract * 0.72f).coerceAtLeast(0.2f)
        drawOverlordHand(canvas, planetX, tipY, radius, alphaScale * handAlpha)

        val coronaWindow = localProgress(progress, 0.38f, 0.86f)
        val coronaStrength = sin(coronaWindow * Math.PI).toFloat().coerceAtLeast(0f)
        if (coronaStrength > 0.01f) {
            glowEventCore(
                canvas,
                planetX,
                contactY,
                radius * (0.18f + coronaStrength * 0.24f),
                0xFFFFE68A.toInt(),
                alphaScale * coronaStrength
            )
            drawEventStar(
                canvas,
                planetX,
                contactY,
                radius * (0.24f + coronaStrength * 0.28f),
                0xFFFFFFCE.toInt(),
                alphaScale * coronaStrength
            )
            repeat(4) { index ->
                val expansion = localProgress(progress, 0.4f + index * 0.045f, 0.82f + index * 0.02f)
                val ringAlpha = sin(expansion * Math.PI).toFloat().coerceAtLeast(0f)
                val ringRadius = radius * (0.62f + index * 0.34f + expansion * 0.48f)
                eventOrbitPaint.strokeWidth = (radius * (0.095f - index * 0.012f)).coerceAtLeast(0.52f.dp)
                eventOrbitPaint.color = withAlpha(
                    if (index % 2 == 0) 0xFFFFD65C.toInt() else 0xFFFFF0A5.toInt(),
                    (205 * alphaScale * ringAlpha).roundToInt()
                )
                canvas.drawOval(
                    RectF(
                        planetX - ringRadius,
                        planetY - ringRadius * 0.28f,
                        planetX + ringRadius,
                        planetY + ringRadius * 0.28f
                    ),
                    eventOrbitPaint
                )
            }
            repeat(7) { index ->
                val angle = -Math.PI + index * Math.PI / 6.0
                val rayLength = radius * (0.62f + coronaStrength * (0.28f + (index % 3) * 0.14f))
                eventRayPaint.strokeWidth = (radius * 0.055f).coerceAtLeast(0.5f.dp)
                eventRayPaint.color = withAlpha(0xFFFFE57E.toInt(), (185 * alphaScale * coronaStrength).roundToInt())
                canvas.drawLine(
                    planetX + cos(angle).toFloat() * planetRadius,
                    planetY + sin(angle).toFloat() * planetRadius,
                    planetX + cos(angle).toFloat() * rayLength,
                    planetY + sin(angle).toFloat() * rayLength,
                    eventRayPaint
                )
            }
        }
    }

    private fun drawOverlordHand(
        canvas: Canvas,
        x: Float,
        tipY: Float,
        radius: Float,
        alphaScale: Float
    ) {
        if (alphaScale <= 0.01f) return
        val palmY = tipY - radius * 0.98f
        val palmHalfWidth = radius * 0.58f
        val palmHalfHeight = radius * 0.48f
        eventShipPaint.shader = LinearGradient(
            x - palmHalfWidth,
            palmY - palmHalfHeight,
            x + palmHalfWidth,
            tipY,
            withAlpha(0xFF7B58D9.toInt(), (250 * alphaScale).roundToInt()),
            withAlpha(0xFF27165B.toInt(), (252 * alphaScale).roundToInt()),
            Shader.TileMode.CLAMP
        )
        eventOrbitPaint.color = withAlpha(0xFFFFD76C.toInt(), (244 * alphaScale).roundToInt())
        eventOrbitPaint.strokeWidth = (radius * 0.075f).coerceAtLeast(0.66f.dp)

        canvas.drawRoundRect(
            x - palmHalfWidth,
            palmY - palmHalfHeight,
            x + palmHalfWidth,
            palmY + palmHalfHeight,
            radius * 0.34f,
            radius * 0.34f,
            eventShipPaint
        )
        canvas.drawRoundRect(
            x - palmHalfWidth,
            palmY - palmHalfHeight,
            x + palmHalfWidth,
            palmY + palmHalfHeight,
            radius * 0.34f,
            radius * 0.34f,
            eventOrbitPaint
        )

        val wristTop = palmY - radius * 1.03f
        eventGlyphPath.reset()
        eventGlyphPath.moveTo(x - radius * 0.47f, palmY - palmHalfHeight * 0.72f)
        eventGlyphPath.lineTo(x - radius * 0.64f, wristTop)
        eventGlyphPath.lineTo(x + radius * 0.64f, wristTop)
        eventGlyphPath.lineTo(x + radius * 0.47f, palmY - palmHalfHeight * 0.72f)
        eventGlyphPath.close()
        canvas.drawPath(eventGlyphPath, eventShipPaint)
        canvas.drawPath(eventGlyphPath, eventOrbitPaint)
        repeat(2) { band ->
            val bandY = wristTop + radius * (0.16f + band * 0.24f)
            eventRayPaint.strokeWidth = (radius * 0.09f).coerceAtLeast(0.62f.dp)
            eventRayPaint.color = withAlpha(if (band == 0) 0xFFFFE798.toInt() else 0xFFAA82FF.toInt(), (220 * alphaScale).roundToInt())
            canvas.drawLine(x - radius * 0.53f, bandY, x + radius * 0.53f, bandY, eventRayPaint)
        }

        val fingerWidth = radius * 0.27f
        canvas.drawRoundRect(
            x - fingerWidth,
            palmY + radius * 0.14f,
            x + fingerWidth,
            tipY,
            fingerWidth,
            fingerWidth,
            eventShipPaint
        )
        canvas.drawRoundRect(
            x - fingerWidth,
            palmY + radius * 0.14f,
            x + fingerWidth,
            tipY,
            fingerWidth,
            fingerWidth,
            eventOrbitPaint
        )

        repeat(3) { index ->
            val curlX = x + radius * (0.4f - index * 0.34f)
            val curlY = palmY + radius * (0.2f + (index % 2) * 0.12f)
            canvas.drawRoundRect(
                curlX - radius * 0.18f,
                curlY - radius * 0.28f,
                curlX + radius * 0.18f,
                curlY + radius * 0.26f,
                radius * 0.17f,
                radius * 0.17f,
                eventShipPaint
            )
            canvas.drawRoundRect(
                curlX - radius * 0.18f,
                curlY - radius * 0.28f,
                curlX + radius * 0.18f,
                curlY + radius * 0.26f,
                radius * 0.17f,
                radius * 0.17f,
                eventOrbitPaint
            )
        }

        canvas.save()
        canvas.rotate(-42f, x - radius * 0.52f, palmY + radius * 0.1f)
        canvas.drawRoundRect(
            x - radius * 0.72f,
            palmY - radius * 0.05f,
            x - radius * 0.28f,
            palmY + radius * 0.24f,
            radius * 0.14f,
            radius * 0.14f,
            eventShipPaint
        )
        canvas.drawRoundRect(
            x - radius * 0.72f,
            palmY - radius * 0.05f,
            x - radius * 0.28f,
            palmY + radius * 0.24f,
            radius * 0.14f,
            radius * 0.14f,
            eventOrbitPaint
        )
        canvas.restore()

        eventShipPaint.shader = null
        glowEventCore(canvas, x, palmY - radius * 0.08f, radius * 0.12f, 0xFF9AF4FF.toInt(), alphaScale)
        drawEventStar(canvas, x, palmY - radius * 0.08f, radius * 0.16f, 0xFFE9FFFF.toInt(), alphaScale)
        eventCorePaint.color = withAlpha(0xFFFFE894.toInt(), (250 * alphaScale).roundToInt())
        canvas.drawCircle(x, tipY, radius * 0.12f, eventCorePaint)
    }

    private fun drawEventStar(
        canvas: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        color: Int,
        alphaScale: Float
    ) {
        eventCorePaint.color = withAlpha(color, (245 * alphaScale).roundToInt())
        canvas.drawCircle(x, y, (radius * 0.24f).coerceAtLeast(0.55f.dp), eventCorePaint)
        eventRayPaint.strokeWidth = (radius * 0.12f).coerceAtLeast(0.45f.dp)
        eventRayPaint.color = withAlpha(color, (225 * alphaScale).roundToInt())
        canvas.drawLine(x - radius, y, x + radius, y, eventRayPaint)
        canvas.drawLine(x, y - radius, x, y + radius, eventRayPaint)
    }

    private fun drawEventClusterMarker(
        canvas: Canvas,
        cluster: VisualEventCluster,
        x: Float,
        y: Float,
        selected: Boolean,
        edgeAlpha: Float
    ) {
        val motionProgress = if (selected) celestialRotationProgress else 0f
        val radius = EVENT_MARKER_RADIUS_DP.dp * if (selected) eventSelectionScale(motionProgress) else 1f
        val alphaScale = eventMarkerVisibility(edgeAlpha)
        drawEventMarkerShell(canvas, x, y, radius, eventAccent(cluster), alphaScale)
        if (selected) {
            drawOperationWarpArchive(canvas, cluster, x, y, radius, motionProgress, alphaScale)
            return
        }
        eventOrbitPaint.strokeWidth = 0.85f.dp
        eventOrbitPaint.color = withAlpha(
            blendColors(eventAccent(cluster), Color.WHITE, 0.32f),
            (232 * alphaScale).roundToInt()
        )
        canvas.save()
        if (selected) canvas.rotate(celestialRotationProgress * 360f, x, y)
        canvas.drawOval(RectF(x - radius * 1.1f, y - radius * 0.62f, x + radius * 1.1f, y + radius * 0.62f), eventOrbitPaint)
        cluster.eventIndices.take(4).forEachIndexed { position, eventIndex ->
            val angle = Math.PI * 2.0 * position / minOf(cluster.eventIndices.size, 4)
            val coreX = x + (cos(angle) * radius * 0.58f).toFloat()
            val coreY = y + (sin(angle) * radius * 0.34f).toFloat()
            eventCorePaint.color = withAlpha(eventAccent(userEvents[eventIndex]), (245 * alphaScale).roundToInt())
            canvas.drawCircle(coreX, coreY, 1.45f.dp, eventCorePaint)
        }
        canvas.restore()
        drawEventCountBadge(canvas, x, y, radius, cluster.eventIndices.size, alphaScale)
    }

    /** Chosen operation-cluster story: ordered mini cards cross one portal and become one archive core. */
    private fun drawOperationWarpArchive(
        canvas: Canvas,
        cluster: VisualEventCluster,
        x: Float,
        y: Float,
        radius: Float,
        progress: Float,
        alphaScale: Float
    ) {
        val portalReveal = cubicOut(localProgress(progress, 0.06f, 0.22f))
        val portalFade = 1f - smoothStep(localProgress(progress, 0.76f, 0.96f))
        val portalX = x + radius * 0.72f
        drawWarpGate(
            canvas,
            portalX,
            y,
            radius * 0.4f,
            radius * lerp(0.2f, 1.18f, portalReveal),
            progress * 480f,
            eventAccent(cluster),
            alphaScale * portalReveal * portalFade
        )

        cluster.eventIndices.take(3).forEachIndexed { position, eventIndex ->
            val travel = smoothStep(localProgress(progress, 0.14f + position * 0.1f, 0.56f + position * 0.11f))
            val startX = x - radius * 1.72f
            val startY = y + (position - 1) * radius * 0.58f
            val cardX = lerp(startX, portalX, travel)
            val cardY = lerp(startY, y, travel)
            val cardScale = lerp(1f, 0.28f, travel)
            val cardAlpha = 1f - smoothStep(localProgress(travel, 0.72f, 1f))
            drawOperationArchiveCard(
                canvas,
                cardX,
                cardY,
                radius * cardScale,
                userEvents[eventIndex].kind,
                alphaScale * cardAlpha,
                travel * 18f
            )
            if (travel in 0.08f..0.94f) {
                repeat(2) { trail ->
                    drawEventStar(
                        canvas,
                        cardX - radius * (0.38f + trail * 0.28f),
                        cardY + (trail * 2f - 1f) * radius * 0.12f,
                        radius * 0.1f,
                        eventAccent(userEvents[eventIndex]),
                        alphaScale * cardAlpha * (0.8f - trail * 0.22f)
                    )
                }
            }
        }

        val archiveReveal = cubicOut(localProgress(progress, 0.58f, 0.78f))
        drawArchivedOperationCore(
            canvas,
            x - radius * 0.18f,
            y,
            radius,
            cluster,
            progress,
            alphaScale * archiveReveal,
            archiveReveal
        )
        drawEventCountBadge(
            canvas,
            x,
            y,
            radius,
            cluster.eventIndices.size,
            alphaScale * lerp(0.45f, 1f, archiveReveal)
        )
    }

    private fun drawOperationArchiveCard(
        canvas: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        kind: TrendUserEventKind,
        alphaScale: Float,
        rotation: Float
    ) {
        if (radius <= 0.1f || alphaScale <= 0.01f) return
        canvas.save()
        canvas.rotate(rotation, x, y)
        eventEclipsePaint.color = withAlpha(
            if (kind == TrendUserEventKind.SOURCE_SWITCH) 0xFF18345E.toInt() else 0xFF594122.toInt(),
            (238 * alphaScale).roundToInt()
        )
        eventOrbitPaint.color = withAlpha(
            if (kind == TrendUserEventKind.SOURCE_SWITCH) 0xFF8BE9FF.toInt() else 0xFFFFDE7A.toInt(),
            (235 * alphaScale).roundToInt()
        )
        eventOrbitPaint.strokeWidth = (radius * 0.08f).coerceAtLeast(0.48f.dp)
        canvas.drawRoundRect(
            x - radius * 0.92f,
            y - radius * 0.48f,
            x + radius * 0.92f,
            y + radius * 0.48f,
            radius * 0.24f,
            radius * 0.24f,
            eventEclipsePaint
        )
        canvas.drawRoundRect(
            x - radius * 0.92f,
            y - radius * 0.48f,
            x + radius * 0.92f,
            y + radius * 0.48f,
            radius * 0.24f,
            radius * 0.24f,
            eventOrbitPaint
        )
        if (kind == TrendUserEventKind.SOURCE_SWITCH) {
            eventOrbitPaint.strokeWidth = (radius * 0.11f).coerceAtLeast(0.45f.dp)
            canvas.drawOval(
                RectF(x - radius * 0.45f, y - radius * 0.32f, x - radius * 0.12f, y + radius * 0.32f),
                eventOrbitPaint
            )
            drawMiniStarship(canvas, x + radius * 0.28f, y, radius * 0.38f, alphaScale)
        } else {
            drawEventStar(canvas, x, y, radius * 0.32f, 0xFFFFE79B.toInt(), alphaScale)
        }
        canvas.restore()
    }

    private fun drawArchivedOperationCore(
        canvas: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        cluster: VisualEventCluster,
        progress: Float,
        alphaScale: Float,
        reveal: Float
    ) {
        if (alphaScale <= 0.01f) return
        glowEventCore(canvas, x, y, radius * 0.26f, eventAccent(cluster), alphaScale)
        eventOrbitPaint.strokeWidth = (radius * 0.075f).coerceAtLeast(0.52f.dp)
        eventOrbitPaint.color = withAlpha(blendColors(eventAccent(cluster), Color.WHITE, 0.45f), (225 * alphaScale).roundToInt())
        canvas.save()
        canvas.rotate(progress * 300f, x, y)
        canvas.drawOval(
            RectF(
                x - radius * (0.42f + reveal * 0.68f),
                y - radius * (0.3f + reveal * 0.32f),
                x + radius * (0.42f + reveal * 0.68f),
                y + radius * (0.3f + reveal * 0.32f)
            ),
            eventOrbitPaint
        )
        cluster.eventIndices.take(3).forEachIndexed { index, eventIndex ->
            val angle = index * Math.PI * 2.0 / minOf(cluster.eventIndices.size, 3)
            eventCorePaint.color = withAlpha(eventAccent(userEvents[eventIndex]), (248 * alphaScale).roundToInt())
            canvas.drawCircle(
                x + cos(angle).toFloat() * radius * 0.34f,
                y + sin(angle).toFloat() * radius * 0.2f,
                radius * 0.11f,
                eventCorePaint
            )
        }
        canvas.restore()
        eventEclipsePaint.color = withAlpha(0xFF111637.toInt(), (242 * alphaScale).roundToInt())
        canvas.drawCircle(x, y, radius * 0.28f, eventEclipsePaint)
        drawEventStar(canvas, x, y, radius * 0.16f, 0xFFE7E1FF.toInt(), alphaScale)
    }

    private fun drawEventCountBadge(
        canvas: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        count: Int,
        alphaScale: Float
    ) {
        val countText = "×$count"
        val countX = x + radius * 1.18f
        val countY = y - radius * 0.7f
        val countWidth = eventCountPaint.measureText(countText) + 7f.dp
        eventEclipsePaint.color = Color.argb((220 * alphaScale).roundToInt(), 3, 10, 23)
        canvas.drawRoundRect(
            countX - countWidth / 2f,
            countY - 7f.dp,
            countX + countWidth / 2f,
            countY + 4f.dp,
            5.5f.dp,
            5.5f.dp,
            eventEclipsePaint
        )
        eventCountPaint.color = withAlpha(Color.WHITE, (245 * alphaScale).roundToInt())
        canvas.drawText(countText, countX, countY + 1.5f.dp, eventCountPaint)
    }

    private fun eventSelectionScale(progress: Float): Float = when {
        progress < 0.12f -> lerp(1f, 1.3f, progress / 0.12f)
        progress < 0.28f -> lerp(1.3f, 2.25f, (progress - 0.12f) / 0.16f)
        progress < 0.76f -> 2.25f + sin((progress - 0.28f) / 0.48f * Math.PI * 4.0).toFloat() * 0.06f
        progress < 0.9f -> lerp(2.25f, 1.32f, (progress - 0.76f) / 0.14f)
        else -> lerp(1.32f, 1.12f, (progress - 0.9f) / 0.1f)
    }

    private fun drawSelection(canvas: Canvas, left: Float, right: Float, top: Float, bottom: Float, start: Long, end: Long) {
        val selectedFoodEvent = foodEvents.getOrNull(selectedFoodEventIndex)
        if (selectedFoodEvent != null) {
            val selectedCluster = visualFoodEventClusters(left, right, start, end)
                .firstOrNull { selectedFoodEventIndex in it.eventIndices }
            val eventTime = selectedCluster?.anchorTimeMillis ?: selectedFoodEvent.occurredAtMillis
            val eventX = xFor(eventTime, left, right, start, end)
            if (selectedCluster != null && selectedCluster.eventIndices.size > 1) {
                drawFoodEventClusterCard(
                    canvas = canvas,
                    events = selectedCluster.eventIndices.map { foodEvents[it] },
                    eventX = eventX,
                    eventY = foodEventRailY(bottom),
                    left = left,
                    right = right,
                    top = top,
                    reveal = observationProgress,
                    preferredTop = top + 36f.dp
                )
            } else {
                drawFoodEventCard(
                    canvas = canvas,
                    event = selectedFoodEvent,
                    eventX = eventX,
                    left = left,
                    right = right,
                    top = top,
                    reveal = observationProgress
                )
            }
            return
        }
        val selectedEvent = userEvents.getOrNull(selectedUserEventIndex)
        if (selectedEvent != null) {
            val selectedCluster = visualEventClusters(left, right, start, end)
                .firstOrNull { selectedUserEventIndex in it.eventIndices }
            val eventTime = selectedCluster?.anchorTimeMillis ?: selectedEvent.occurredAtMillis
            val eventX = xFor(eventTime, left, right, start, end)
            val eventY = eventRailY(bottom)
            if (selectedCluster != null && selectedCluster.eventIndices.size > 1) {
                drawEventClusterCard(
                    canvas = canvas,
                    events = selectedCluster.eventIndices.map { userEvents[it] },
                    eventX = eventX,
                    eventY = eventY,
                    left = left,
                    right = right,
                    top = top,
                    reveal = observationProgress,
                    preferredTop = top + 44f.dp
                )
            } else {
                drawEventCard(
                    canvas,
                    selectedEvent,
                    eventX,
                    eventY,
                    left,
                    right,
                    top,
                    observationProgress,
                    preferredTop = top + 44f.dp
                )
            }
            return
        }
        val reading = readings.getOrNull(selectedIndex) ?: return
        val readingX = displayXFor(reading.measuredAtMillis, left, right, start, end)
        val y = yForValue(reading.valueMmolL, top, bottom)
        val reveal = observationProgress.coerceIn(0f, 1f)
        if (photoBackgroundEnabled) {
            drawSelectedGlucoseStar(canvas, readingX, y, reading, reveal)
        } else {
            drawSelectedDefaultPoint(canvas, readingX, y, reading.valueMmolL, reveal)
        }
        drawReadingCard(canvas, reading, readingX, y, left, right, top, bottom, reveal)
    }

    private fun drawSelectedDefaultPoint(
        canvas: Canvas,
        x: Float,
        y: Float,
        value: Double,
        reveal: Float
    ) {
        val color = pointColor(value)
        defaultSelectedRingPaint.color = withAlpha(color, (210 * reveal).roundToInt())
        defaultPointPaint.color = withAlpha(color, (255 * reveal).roundToInt())
        canvas.drawCircle(x, y, 5.5f.dp, defaultSelectedRingPaint)
        canvas.drawCircle(x, y, 2.5f.dp, defaultPointPaint)
    }

    private fun drawFoodEventCard(
        canvas: Canvas,
        event: FoodTrendEvent,
        eventX: Float,
        left: Float,
        right: Float,
        top: Float,
        reveal: Float
    ) {
        val cardWidth = 190f.dp.coerceAtMost(right - left - 16f.dp)
        val cardHeight = 76f.dp
        val cardLeft = (eventX - cardWidth / 2f).coerceIn(left + 8f.dp, right - cardWidth - 8f.dp)
        val cardTop = top + 36f.dp
        val cardRight = cardLeft + cardWidth
        val cardBottom = cardTop + cardHeight

        cardPaint.shader = LinearGradient(
            cardLeft,
            cardTop,
            cardRight,
            cardBottom,
            Color.argb((248 * reveal).roundToInt(), 7, 12, 31),
            Color.argb((244 * reveal).roundToInt(), 24, 24, 61),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(cardLeft, cardTop, cardRight, cardBottom, 15f.dp, 15f.dp, cardPaint)
        cardPaint.shader = null
        cardStrokePaint.color = withAlpha(blendColors(FOOD_EVENT_COLOR, Color.WHITE, 0.3f), (176 * reveal).roundToInt())
        canvas.drawRoundRect(cardLeft, cardTop, cardRight, cardBottom, 15f.dp, 15f.dp, cardStrokePaint)

        val contentLeft = cardLeft + 13f.dp
        eventTitlePaint.color = withAlpha(Color.WHITE, (255 * reveal).roundToInt())
        canvas.drawText("饮食记录", contentLeft, cardTop + 19f.dp, eventTitlePaint)
        eventDetailPaint.color = withAlpha(FOOD_EVENT_CYAN, (245 * reveal).roundToInt())
        eventDetailPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(timeFormat.format(Date(event.occurredAtMillis)), cardRight - 13f.dp, cardTop + 19f.dp, eventDetailPaint)
        eventDetailPaint.textAlign = Paint.Align.LEFT

        val foods = event.itemNames.joinToString("、").ifBlank { event.title }
        eventDetailPaint.color = withAlpha(0xFFF1F5FF.toInt(), (245 * reveal).roundToInt())
        canvas.drawText(
            TextUtils.ellipsize(foods, eventDetailPaint, cardWidth - 26f.dp, TextUtils.TruncateAt.END).toString(),
            contentLeft,
            cardTop + 42f.dp,
            eventDetailPaint
        )
        eventDetailPaint.color = withAlpha(0xFFD5DDF4.toInt(), (232 * reveal).roundToInt())
        canvas.drawText(foodNutritionText(event), contentLeft, cardTop + 62f.dp, eventDetailPaint)
    }

    private fun drawFoodEventClusterCard(
        canvas: Canvas,
        events: List<FoodTrendEvent>,
        eventX: Float,
        eventY: Float,
        left: Float,
        right: Float,
        top: Float,
        reveal: Float,
        preferredTop: Float
    ) {
        if (events.isEmpty()) return
        val orderedEvents = events.sortedBy(FoodTrendEvent::occurredAtMillis)
        val displayedEvents = orderedEvents.take(4)
        val cardWidth = 196f.dp.coerceAtMost(right - left - 16f.dp)
        val headerHeight = 31f.dp
        val rowHeight = 34f.dp
        val cardHeight = headerHeight + displayedEvents.size * rowHeight + 7f.dp
        val cardLeft = (eventX - cardWidth / 2f).coerceIn(left + 8f.dp, right - cardWidth - 8f.dp)
        val latestSafeTop = (eventY - cardHeight - 12f.dp).coerceAtLeast(top + 4f.dp)
        val cardTop = preferredTop.coerceAtMost(latestSafeTop).coerceAtLeast(top + 4f.dp)
        val cardRight = cardLeft + cardWidth
        val cardBottom = cardTop + cardHeight

        cardPaint.shader = LinearGradient(
            cardLeft,
            cardTop,
            cardRight,
            cardBottom,
            Color.argb((248 * reveal).roundToInt(), 7, 12, 31),
            Color.argb((244 * reveal).roundToInt(), 24, 24, 61),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(cardLeft, cardTop, cardRight, cardBottom, 15f.dp, 15f.dp, cardPaint)
        cardPaint.shader = null
        cardStrokePaint.color = withAlpha(blendColors(FOOD_EVENT_COLOR, Color.WHITE, 0.3f), (176 * reveal).roundToInt())
        canvas.drawRoundRect(cardLeft, cardTop, cardRight, cardBottom, 15f.dp, 15f.dp, cardStrokePaint)

        val contentLeft = cardLeft + 12f.dp
        val contentRight = cardRight - 12f.dp
        eventTitlePaint.color = withAlpha(Color.WHITE, (255 * reveal).roundToInt())
        canvas.drawText("${orderedEvents.size} 条饮食记录", contentLeft, cardTop + 20f.dp, eventTitlePaint)
        eventDetailPaint.color = withAlpha(0xFFC8D2EC.toInt(), (228 * reveal).roundToInt())
        eventDetailPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("按时间顺序", contentRight, cardTop + 20f.dp, eventDetailPaint)
        eventDetailPaint.textAlign = Paint.Align.LEFT

        displayedEvents.forEachIndexed { index, event ->
            val rowTop = cardTop + headerHeight + index * rowHeight
            if (index > 0) {
                cardTetherPaint.color = withAlpha(Color.WHITE, (24 * reveal).roundToInt())
                canvas.drawLine(contentLeft, rowTop, contentRight, rowTop, cardTetherPaint)
            }
            drawEventStar(canvas, contentLeft + 3.5f.dp, rowTop + 11f.dp, 2.1f.dp, FOOD_EVENT_CYAN, reveal)
            val textLeft = contentLeft + 12f.dp
            val heading = "${timeFormat.format(Date(event.occurredAtMillis))}  ${event.title}"
            eventListKindPaint.color = withAlpha(0xFFF1F5FF.toInt(), (248 * reveal).roundToInt())
            canvas.drawText(
                TextUtils.ellipsize(heading, eventDetailPaint, contentRight - textLeft, TextUtils.TruncateAt.END).toString(),
                textLeft,
                rowTop + 12f.dp,
                eventListKindPaint
            )
            eventDetailPaint.color = withAlpha(0xFFC8D2EC.toInt(), (225 * reveal).roundToInt())
            canvas.drawText(foodNutritionText(event), textLeft, rowTop + 26f.dp, eventDetailPaint)
        }
    }

    private fun foodNutritionText(event: FoodTrendEvent): String =
        "约 ${event.caloriesKcal.roundToInt()} 千卡 · 碳水约 ${event.carbohydratesGrams.roundToInt()} g"

    private fun drawEventCard(
        canvas: Canvas,
        event: TrendUserEvent,
        eventX: Float,
        eventY: Float,
        left: Float,
        right: Float,
        top: Float,
        reveal: Float,
        preferredTop: Float? = null
    ) {
        val accent = eventAccent(event)
        val cardWidth = 166f.dp
        val cardHeight = 62f.dp
        val cardLeft = (eventX - cardWidth / 2f).coerceIn(left + 8f.dp, right - cardWidth - 8f.dp)
        val cardTop = preferredTop ?: (eventY - cardHeight - 28f.dp).coerceAtLeast(top + 4f.dp)
        val cardRight = cardLeft + cardWidth
        val cardBottom = cardTop + cardHeight
        val anchorX = (eventX + (cardLeft + cardRight) / 2f) / 2f

        if (preferredTop == null) {
            tetherPath.reset()
            tetherPath.moveTo(eventX, eventY - 9f.dp)
            tetherPath.cubicTo(
                eventX,
                (eventY + cardBottom) / 2f,
                anchorX,
                (eventY + cardBottom) / 2f,
                anchorX,
                cardBottom
            )
            cardTetherPaint.color = withAlpha(accent, (138 * reveal).roundToInt())
            canvas.drawPath(tetherPath, cardTetherPaint)
        }

        cardPaint.shader = LinearGradient(
            cardLeft,
            cardTop,
            cardRight,
            cardBottom,
            Color.argb((247 * reveal).roundToInt(), 4, 13, 27),
            Color.argb((242 * reveal).roundToInt(), 8, 24, 41),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(cardLeft, cardTop, cardRight, cardBottom, 14f.dp, 14f.dp, cardPaint)
        cardPaint.shader = null
        cardStrokePaint.color = withAlpha(blendColors(accent, Color.WHITE, 0.18f), (148 * reveal).roundToInt())
        canvas.drawRoundRect(cardLeft, cardTop, cardRight, cardBottom, 14f.dp, 14f.dp, cardStrokePaint)

        eventTitlePaint.color = withAlpha(Color.WHITE, (255 * reveal).roundToInt())
        eventDetailPaint.color = withAlpha(0xFFDCEDE7.toInt(), (232 * reveal).roundToInt())
        val contentLeft = cardLeft + 13f.dp
        canvas.drawText(eventKindLabel(event), contentLeft, cardTop + 20f.dp, eventTitlePaint)
        val time = timeFormat.format(Date(event.occurredAtMillis))
        eventDetailPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(time, cardRight - 13f.dp, cardTop + 20f.dp, eventDetailPaint)
        eventDetailPaint.textAlign = Paint.Align.LEFT
        val detail = TextUtils.ellipsize(
            "${event.previousValue}  →  ${event.currentValue}",
            eventDetailPaint,
            cardWidth - 26f.dp,
            TextUtils.TruncateAt.END
        ).toString()
        canvas.drawText(detail, contentLeft, cardTop + 43f.dp, eventDetailPaint)
    }

    private fun drawEventClusterCard(
        canvas: Canvas,
        events: List<TrendUserEvent>,
        eventX: Float,
        eventY: Float,
        left: Float,
        right: Float,
        top: Float,
        reveal: Float,
        preferredTop: Float
    ) {
        if (events.isEmpty()) return
        val orderedEvents = events.sortedBy { it.occurredAtMillis }
        val cardWidth = 184f.dp.coerceAtMost(right - left - 16f.dp)
        val rowHeight = 29f.dp
        val headerHeight = 31f.dp
        val cardHeight = headerHeight + orderedEvents.size * rowHeight + 8f.dp
        val cardLeft = (eventX - cardWidth / 2f).coerceIn(left + 8f.dp, right - cardWidth - 8f.dp)
        val latestSafeTop = (eventY - cardHeight - 18f.dp).coerceAtLeast(top + 4f.dp)
        val cardTop = preferredTop.coerceAtMost(latestSafeTop).coerceAtLeast(top + 4f.dp)
        val cardRight = cardLeft + cardWidth
        val cardBottom = cardTop + cardHeight
        val accent = blendColors(EVENT_SOURCE_COLOR, EVENT_CORRECTION_COLOR, 0.48f)

        cardPaint.shader = LinearGradient(
            cardLeft,
            cardTop,
            cardRight,
            cardBottom,
            Color.argb((247 * reveal).roundToInt(), 4, 13, 27),
            Color.argb((242 * reveal).roundToInt(), 8, 24, 41),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(cardLeft, cardTop, cardRight, cardBottom, 14f.dp, 14f.dp, cardPaint)
        cardPaint.shader = null
        cardStrokePaint.color = withAlpha(blendColors(accent, Color.WHITE, 0.18f), (156 * reveal).roundToInt())
        canvas.drawRoundRect(cardLeft, cardTop, cardRight, cardBottom, 14f.dp, 14f.dp, cardStrokePaint)

        val contentLeft = cardLeft + 12f.dp
        val contentRight = cardRight - 12f.dp
        eventTitlePaint.color = withAlpha(Color.WHITE, (255 * reveal).roundToInt())
        eventDetailPaint.color = withAlpha(0xFFDCEDE7.toInt(), (232 * reveal).roundToInt())
        canvas.drawText("${orderedEvents.size} 次操作", contentLeft, cardTop + 20f.dp, eventTitlePaint)
        eventDetailPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("按时间顺序", contentRight, cardTop + 20f.dp, eventDetailPaint)
        eventDetailPaint.textAlign = Paint.Align.LEFT

        orderedEvents.forEachIndexed { index, event ->
            val rowTop = cardTop + headerHeight + index * rowHeight
            if (index > 0) {
                cardTetherPaint.color = withAlpha(Color.WHITE, (24 * reveal).roundToInt())
                canvas.drawLine(contentLeft, rowTop, contentRight, rowTop, cardTetherPaint)
            }
            val eventAccent = eventAccent(event)
            drawEventStar(
                canvas,
                contentLeft + 3.5f.dp,
                rowTop + 10f.dp,
                2.2f.dp,
                eventAccent,
                reveal
            )
            val time = timeFormat.format(Date(event.occurredAtMillis))
            val textLeft = contentLeft + 12f.dp
            eventDetailPaint.color = withAlpha(0xFFBFD2D8.toInt(), (220 * reveal).roundToInt())
            canvas.drawText(time, textLeft, rowTop + 11.5f.dp, eventDetailPaint)
            val kindX = textLeft + eventDetailPaint.measureText("00:00") + 8f.dp
            eventListKindPaint.color = withAlpha(eventAccent, (255 * reveal).roundToInt())
            canvas.drawText(eventKindLabel(event), kindX, rowTop + 11.5f.dp, eventListKindPaint)

            eventDetailPaint.color = withAlpha(0xFFDCEDE7.toInt(), (232 * reveal).roundToInt())
            val detail = TextUtils.ellipsize(
                "${event.previousValue}  →  ${event.currentValue}",
                eventDetailPaint,
                contentRight - textLeft,
                TextUtils.TruncateAt.END
            ).toString()
            canvas.drawText(detail, textLeft, rowTop + 24f.dp, eventDetailPaint)
        }
    }

    private fun eventKindLabel(event: TrendUserEvent): String =
        if (event.kind == TrendUserEventKind.SOURCE_SWITCH) "切换血糖来源" else "调整血糖校准"

    private fun nearestFoodEventIndex(x: Float, y: Float, start: Long, end: Long): Int? {
        val railY = foodEventRailY(height - 34f.dp)
        if (y < railY - FOOD_EVENT_TOUCH_RADIUS_DP.dp ||
            y > railY + FOOD_EVENT_TOUCH_RADIUS_DP.dp
        ) return null
        val left = plotLeft()
        val right = plotRight()
        val clusters = visualFoodEventClusters(left, right, start, end)
        return clusters.minByOrNull { cluster ->
            abs(xFor(cluster.anchorTimeMillis, left, right, start, end) - x)
        }?.takeIf { cluster ->
            abs(xFor(cluster.anchorTimeMillis, left, right, start, end) - x) <=
                FOOD_EVENT_TOUCH_RADIUS_DP.dp
        }?.eventIndices?.maxByOrNull { index ->
            foodEvents[index].occurredAtMillis
        }
    }

    private fun nearestEventIndex(x: Float, y: Float, start: Long, end: Long): Int? {
        if (y < eventRailY(height - 34f.dp) - EVENT_TOUCH_RADIUS_DP.dp ||
            y > eventRailY(height - 34f.dp) + EVENT_TOUCH_RADIUS_DP.dp
        ) return null
        val left = plotLeft()
        val right = plotRight()
        val clusters = visualEventClusters(left, right, start, end)
        return clusters.minByOrNull { cluster ->
            abs(xFor(cluster.anchorTimeMillis, left, right, start, end) - x)
        }?.takeIf { cluster ->
            abs(xFor(cluster.anchorTimeMillis, left, right, start, end) - x) <=
                EVENT_TOUCH_RADIUS_DP.dp
        }?.eventIndices?.maxByOrNull { index ->
            userEvents[index].occurredAtMillis
        }
    }

    private fun visualEventClusters(
        left: Float,
        right: Float,
        start: Long,
        end: Long
    ): List<VisualEventCluster> {
        val positioned = userEvents.indices
            .filter { userEvents[it].occurredAtMillis in start..end }
            .map { index ->
                TrendUserEventClusterPolicy.PositionedEvent(
                    index,
                    xFor(userEvents[index].occurredAtMillis, left, right, start, end)
                )
            }
        return TrendUserEventClusterPolicy.cluster(positioned, EVENT_CLUSTER_DISTANCE_DP.dp)
            .map { eventIndices ->
                VisualEventCluster(
                    eventIndices = eventIndices,
                    anchorTimeMillis = eventIndices
                        .map { userEvents[it].occurredAtMillis.toDouble() }
                        .average()
                        .toLong()
                )
            }
    }

    private fun visualFoodEventClusters(
        left: Float,
        right: Float,
        start: Long,
        end: Long
    ): List<VisualFoodEventCluster> {
        val positioned = foodEvents.indices
            .filter { foodEvents[it].occurredAtMillis in start..end }
            .map { index ->
                TrendUserEventClusterPolicy.PositionedEvent(
                    index,
                    xFor(foodEvents[index].occurredAtMillis, left, right, start, end)
                )
            }
        return TrendUserEventClusterPolicy.cluster(positioned, EVENT_CLUSTER_DISTANCE_DP.dp)
            .map { eventIndices ->
                VisualFoodEventCluster(
                    eventIndices = eventIndices,
                    anchorTimeMillis = eventIndices
                        .map { foodEvents[it].occurredAtMillis.toDouble() }
                        .average()
                        .toLong()
                )
            }
    }

    private fun eventAccent(event: TrendUserEvent): Int =
        if (event.kind == TrendUserEventKind.SOURCE_SWITCH) EVENT_SOURCE_COLOR else EVENT_CORRECTION_COLOR

    private fun eventAccent(cluster: VisualEventCluster): Int {
        val colors = cluster.eventIndices.map { eventAccent(userEvents[it]) }.distinct()
        return if (colors.size == 1) colors.first() else blendColors(EVENT_SOURCE_COLOR, EVENT_CORRECTION_COLOR, 0.48f)
    }

    private fun eventRailY(bottom: Float): Float = bottom - 18f.dp

    private fun foodEventRailY(bottom: Float): Float = bottom - FOOD_EVENT_RAIL_OFFSET_DP.dp

    /**
     * Data remains inside the original plot rectangle. The View itself spans the complete chart
     * card, so selected event animation may render into the axis whitespace instead of being cut
     * at the plot edge.
     */
    private fun plotLeft(): Float = PLOT_LEFT_INSET_DP.dp

    private fun plotRight(): Float =
        (width.toFloat() - PLOT_RIGHT_INSET_DP.dp).coerceAtLeast(plotLeft() + 1f)

    private fun edgeFade(x: Float, left: Float, right: Float): Float {
        val distance = minOf(x - left, right - x)
        return (distance / 22f.dp).coerceIn(0.18f, 1f)
    }

    private fun drawTelescopeRing(canvas: Canvas, x: Float, y: Float, accentColor: Int, reveal: Float) {
        val lensRadius = TELESCOPE_VISUAL_RADIUS_DP.dp
        telescopeRingPaint.color = withAlpha(
            blendColors(accentColor, Color.WHITE, 0.45f),
            (82 * reveal).roundToInt()
        )
        canvas.drawCircle(x, y, lensRadius, telescopeRingPaint)
        telescopeRingPaint.color = withAlpha(accentColor, (48 * reveal).roundToInt())
        canvas.drawCircle(x, y, lensRadius - 4.5f.dp, telescopeRingPaint)
    }

    private fun drawSelectedCelestialBody(canvas: Canvas, x: Float, y: Float, value: Double, reveal: Float) {
        val flare = sin(Math.PI * selectionFlareProgress).toFloat().coerceAtLeast(0f)
        val kind = celestialKind(value)
        val palette = celestialPalette(kind, value)
        if (kind == CelestialKind.BLACK_HOLE) {
            drawSelectedBlackHole(canvas, x, y, reveal, flare)
            return
        }
        val livingLight = ((sin(celestialRotationProgress * Math.PI * 2.0) + 1.0) * 0.5).toFloat()
        val planetRadius = (8.2f + flare * 1.2f).dp * reveal.coerceAtLeast(0.18f)
        val coronaBoost = if (kind == CelestialKind.SUN) 1.38f + livingLight * 0.16f else 1f

        pointHaloPaint.color = withAlpha(
            palette.atmosphere,
            ((98f + flare * 94f) * reveal).roundToInt()
        )
        pointCoronaPaint.color = withAlpha(
            palette.mid,
            ((138f + flare * 62f) * reveal).roundToInt()
        )
        canvas.drawCircle(
            x,
            y,
            planetRadius + (7.5f * coronaBoost + flare * 5f).dp,
            pointHaloPaint
        )
        canvas.drawCircle(
            x,
            y,
            planetRadius + (3.2f * coronaBoost + flare * 2f).dp,
            pointCoronaPaint
        )
        drawCelestialSphere(
            canvas = canvas,
            x = x,
            y = y,
            radius = planetRadius,
            kind = kind,
            value = value,
            alphaScale = reveal,
            showSurfaceDetail = true,
            rotationDegrees = celestialRotationProgress * 360f
        )

        orbitPaint.color = withAlpha(
            blendColors(palette.atmosphere, Color.WHITE, 0.34f),
            (166 * reveal).roundToInt()
        )
        canvas.save()
        canvas.rotate(-18f, x, y)
        canvas.drawOval(
            RectF(x - 16f.dp, y - 8.5f.dp, x + 16f.dp, y + 8.5f.dp),
            orbitPaint
        )
        orbitPaint.color = withAlpha(palette.atmosphere, (94 * reveal).roundToInt())
        canvas.rotate(58f, x, y)
        canvas.drawOval(
            RectF(x - 20f.dp, y - 10.5f.dp, x + 20f.dp, y + 10.5f.dp),
            orbitPaint
        )
        canvas.restore()

        val rayStrength = if (kind == CelestialKind.SUN) {
            (0.18f + livingLight * 0.12f + flare * 0.7f).coerceAtMost(1f)
        } else {
            flare
        }
        if (rayStrength > 0.01f) {
            starRayPaint.color = withAlpha(
                blendColors(palette.atmosphere, Color.WHITE, 0.72f),
                (215 * rayStrength * reveal).roundToInt()
            )
            repeat(8) { index ->
                val angle = Math.PI * 2.0 * index / 8.0
                val inner = (11f + rayStrength * 2f).dp
                val outer = (17f + rayStrength * 9f).dp
                canvas.drawLine(
                    x + (cos(angle) * inner).toFloat(),
                    y + (sin(angle) * inner).toFloat(),
                    x + (cos(angle) * outer).toFloat(),
                    y + (sin(angle) * outer).toFloat(),
                    starRayPaint
                )
            }
        }
    }

    private fun drawSelectedGlucoseStar(
        canvas: Canvas,
        x: Float,
        y: Float,
        reading: GlucoseReading,
        reveal: Float
    ) {
        val flare = sin(Math.PI * selectionFlareProgress).toFloat().coerceAtLeast(0f)
        val pointOnPhoto = isPhotoAt(x, y)
        val semanticColor = pointColor(reading.valueMmolL)
        val accentColor = if (reading.valueMmolL in targetLow..targetHigh) {
            CONSTELLATION_CYAN
        } else {
            semanticColor
        }
        val fallbackStrokeColor = if (pointOnPhoto) {
            blendColors(accentColor, photoOutlineColor, 0.42f)
        } else {
            Color.WHITE
        }
        drawGlucoseConstellationStar(
            canvas = canvas,
            x = x,
            y = y,
            baseRadius = TrendPointDensityPolicy.pointRadiusDp(rangeHours).dp * (1f + flare * 0.18f),
            accentColor = accentColor,
            stableSeed = reading.measuredAtMillis xor reading.id.hashCode().toLong(),
            haloAlphaScale = reveal,
            coreAlphaScale = reveal,
            emphasis = true,
            pulseStrength = flare * 0.24f,
            selected = true,
            fallbackStrokeColor = fallbackStrokeColor
        )
    }

    private fun drawSelectedBlackHole(canvas: Canvas, x: Float, y: Float, reveal: Float, flare: Float) {
        val phaseDegrees = celestialRotationProgress * 360f
        val livingLight = ((sin(celestialRotationProgress * Math.PI * 2.0) + 1.0) * 0.5).toFloat()
        val palette = celestialPalette(CelestialKind.BLACK_HOLE, BLACK_HOLE_THRESHOLD_MMOL_L + 0.1)
        val coreRadius = (7.2f + flare * 0.7f).dp * reveal.coerceAtLeast(0.18f)

        pointHaloPaint.shader = RadialGradient(
            x,
            y,
            (27f + livingLight * 2f).dp,
            intArrayOf(
                Color.TRANSPARENT,
                withAlpha(0xFF75477A.toInt(), (42 * reveal).roundToInt()),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.58f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(x, y, (27f + livingLight * 2f).dp, pointHaloPaint)
        pointHaloPaint.shader = null

        orbitPaint.color = withAlpha(0xFF82B7FF.toInt(), (52 * reveal).roundToInt())
        canvas.drawCircle(x, y, (18.5f + livingLight).dp, orbitPaint)
        orbitPaint.color = withAlpha(palette.atmosphere, (76 * reveal).roundToInt())
        canvas.drawCircle(x, y, (14.5f + livingLight * 0.6f).dp, orbitPaint)

        val diskBounds = RectF(x - 18f.dp, y - 6.8f.dp, x + 18f.dp, y + 6.8f.dp)
        accretionDiskPaint.strokeWidth = (3.1f + flare * 0.8f).dp
        accretionDiskPaint.shader = SweepGradient(
            x,
            y,
            intArrayOf(
                withAlpha(0xFFFFE3A5.toInt(), (245 * reveal).roundToInt()),
                withAlpha(0xFFE95975.toInt(), (232 * reveal).roundToInt()),
                withAlpha(0xFF699DFF.toInt(), (205 * reveal).roundToInt()),
                withAlpha(0xFFFFB84F.toInt(), (245 * reveal).roundToInt())
            ),
            null
        )
        canvas.save()
        canvas.rotate(-16f, x, y)
        canvas.drawOval(diskBounds, accretionDiskPaint)
        accretionDiskPaint.shader = null
        accretionDiskPaint.strokeWidth = 1.2f.dp
        accretionDiskPaint.color = withAlpha(Color.WHITE, (190 * reveal).roundToInt())
        repeat(3) { index ->
            canvas.drawArc(
                diskBounds,
                phaseDegrees + index * 120f,
                34f + livingLight * 10f,
                false,
                accretionDiskPaint
            )
        }
        canvas.restore()

        celestialBodyPaint.shader = RadialGradient(
            x - coreRadius * 0.28f,
            y - coreRadius * 0.26f,
            coreRadius * 1.2f,
            intArrayOf(
                Color.argb((240 * reveal).roundToInt(), 16, 12, 24),
                Color.argb((255 * reveal).roundToInt(), 1, 1, 5)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(x, y, coreRadius, celestialBodyPaint)
        celestialBodyPaint.shader = null

        photonRingPaint.color = withAlpha(0xFFFFE8B4.toInt(), (232 * reveal).roundToInt())
        photonRingPaint.strokeWidth = (1.05f + flare * 0.35f).dp
        canvas.drawCircle(x, y, coreRadius + 0.8f.dp, photonRingPaint)

        canvas.save()
        canvas.rotate(-16f, x, y)
        accretionDiskPaint.strokeWidth = (1.55f + flare * 0.3f).dp
        accretionDiskPaint.color = withAlpha(0xFFFFC764.toInt(), (220 * reveal).roundToInt())
        canvas.drawArc(diskBounds, phaseDegrees + 12f, 168f, false, accretionDiskPaint)
        canvas.restore()
    }

    private fun drawReadingCard(
        canvas: Canvas,
        reading: GlucoseReading,
        starX: Float,
        starY: Float,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        reveal: Float
    ) {
        val corrected = reading.correctionOffsetMmolL != 0.0
        val cardWidth = (if (corrected) 154f else 138f).dp
        val cardHeight = (if (corrected) 74f else 60f).dp
        val cardLeft = (starX - cardWidth / 2f).coerceIn(left + 8f.dp, right - cardWidth - 8f.dp)
        val cardTop = TrendReadingCardPlacementPolicy.top(
            plotTop = top,
            plotBottom = bottom,
            cardHeight = cardHeight,
            margin = 8f.dp
        )
        val cardRight = cardLeft + cardWidth
        val cardBottom = cardTop + cardHeight
        val cardAbovePoint = cardTop + cardHeight / 2f <= starY
        val anchorX = (starX + (cardLeft + cardRight) / 2f) / 2f
        val anchorY = if (cardAbovePoint) cardBottom else cardTop
        val starAnchorY = starY + if (cardAbovePoint) -12f.dp else 12f.dp
        val palette = celestialPalette(celestialKind(reading.valueMmolL), reading.valueMmolL)

        tetherPath.reset()
        tetherPath.moveTo(starX, starAnchorY)
        tetherPath.cubicTo(
            starX,
            (starAnchorY + anchorY) / 2f,
            anchorX,
            (starAnchorY + anchorY) / 2f,
            anchorX,
            anchorY
        )
        cardTetherPaint.color = withAlpha(palette.atmosphere, (156 * reveal).roundToInt())
        canvas.drawPath(tetherPath, cardTetherPaint)

        cardPaint.shader = LinearGradient(
            cardLeft,
            cardTop,
            cardRight,
            cardBottom,
            Color.argb((250 * reveal).roundToInt(), 2, 14, 24),
            Color.argb((245 * reveal).roundToInt(), 3, 28, 31),
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(cardLeft, cardTop, cardRight, cardBottom, 14f.dp, 14f.dp, cardPaint)
        cardPaint.shader = null
        cardStrokePaint.color = withAlpha(
            blendColors(palette.atmosphere, 0xFF7FD9E8.toInt(), 0.42f),
            (142 * reveal).roundToInt()
        )
        canvas.drawRoundRect(cardLeft, cardTop, cardRight, cardBottom, 14f.dp, 14f.dp, cardStrokePaint)
        cardTetherPaint.color = Color.argb((74 * reveal).roundToInt(), 179, 236, 242)
        canvas.drawLine(
            cardLeft + 18f.dp,
            cardTop + 1.2f.dp,
            cardRight - 18f.dp,
            cardTop + 1.2f.dp,
            cardTetherPaint
        )

        val contentLeft = cardLeft + 13f.dp
        val valueBaseline = cardTop + 25f.dp
        val value = String.format(Locale.US, "%.1f", reading.valueMmolL)
        cardValuePaint.color = Color.argb((255 * reveal).roundToInt(), 255, 255, 255)
        cardUnitPaint.color = Color.argb((225 * reveal).roundToInt(), 194, 222, 232)
        cardMetaPaint.color = Color.argb((230 * reveal).roundToInt(), 204, 225, 232)
        canvas.drawText(value, contentLeft, valueBaseline, cardValuePaint)
        val valueWidth = cardValuePaint.measureText(value)
        canvas.drawText("mmol/L", contentLeft + valueWidth + 5f.dp, valueBaseline - 1.5f.dp, cardUnitPaint)

        val status = statusText(reading.valueMmolL)
        val statusColor = palette.atmosphere
        val pillWidth = cardStatusPaint.measureText(status) + 14f.dp
        val pillRight = cardRight - 10f.dp
        val pillTop = cardTop + 10f.dp
        cardStatusPillPaint.color = withAlpha(statusColor, (72 * reveal).roundToInt())
        canvas.drawRoundRect(
            pillRight - pillWidth,
            pillTop,
            pillRight,
            pillTop + 18f.dp,
            9f.dp,
            9f.dp,
            cardStatusPillPaint
        )
        cardStatusPaint.color = withAlpha(
            blendColors(statusColor, Color.WHITE, 0.6f),
            (255 * reveal).roundToInt()
        )
        canvas.drawText(status, pillRight - pillWidth / 2f, pillTop + 12.2f.dp, cardStatusPaint)

        val time = timeFormat.format(Date(reading.measuredAtMillis))
        canvas.drawText(time, contentLeft, cardTop + 45f.dp, cardMetaPaint)
        if (corrected) {
            val correction = String.format(
                Locale.US,
                "原始 %.1f · 校准 %+.1f",
                reading.originalValueMmolL,
                reading.correctionOffsetMmolL
            )
            canvas.drawText(correction, contentLeft, cardTop + 62f.dp, cardMetaPaint)
        }
    }

    private fun statusText(value: Double): String = when {
        value < targetLow -> "偏低"
        value <= targetHigh -> "范围内"
        value > BLACK_HOLE_THRESHOLD_MMOL_L -> "明显偏高"
        else -> "偏高"
    }

    private fun celestialKind(value: Double): CelestialKind = when {
        value < targetLow -> CelestialKind.MARS
        value <= targetHigh -> CelestialKind.EARTH
        value > BLACK_HOLE_THRESHOLD_MMOL_L -> CelestialKind.BLACK_HOLE
        else -> CelestialKind.SUN
    }

    private fun celestialPalette(kind: CelestialKind, value: Double): CelestialPalette = when (kind) {
        CelestialKind.EARTH -> CelestialPalette(
            light = 0xFFA8F5FF.toInt(),
            mid = 0xFF208FB5.toInt(),
            dark = 0xFF063C63.toInt(),
            atmosphere = 0xFF8CEBE5.toInt()
        )
        CelestialKind.SUN -> if (value >= targetHigh + 3.0) {
            CelestialPalette(
                light = 0xFFFFE5A0.toInt(),
                mid = 0xFFFF7435.toInt(),
                dark = 0xFF8E2036.toInt(),
                atmosphere = 0xFFFFA23D.toInt()
            )
        } else {
            CelestialPalette(
                light = 0xFFFFF1B6.toInt(),
                mid = 0xFFFFB52F.toInt(),
                dark = 0xFFE65A1E.toInt(),
                atmosphere = 0xFFFFD36A.toInt()
            )
        }
        CelestialKind.MARS -> CelestialPalette(
            light = 0xFFF08A91.toInt(),
            mid = 0xFFB43E54.toInt(),
            dark = 0xFF57172F.toInt(),
            atmosphere = 0xFFF18A9B.toInt()
        )
        CelestialKind.BLACK_HOLE -> CelestialPalette(
            light = 0xFFFFD27A.toInt(),
            mid = 0xFFE15A73.toInt(),
            dark = 0xFF020207.toInt(),
            atmosphere = 0xFFFFB44F.toInt()
        )
    }

    private fun windowBounds(): Pair<Long, Long> =
        windowBounds(readings, rangeHours, timelineWindowEndMillis)

    private fun windowBounds(
        data: List<GlucoseReading>,
        hours: Int,
        explicitEndMillis: Long? = timelineWindowEndMillis
    ): Pair<Long, Long> {
        val halfHour = 30 * 60 * 1_000L
        val end = explicitEndMillis ?: run {
            val latest = data.lastOrNull()?.measuredAtMillis ?: System.currentTimeMillis()
            (ceil(latest.toDouble() / halfHour) * halfHour).toLong()
        }
        return end - hours * 60L * 60L * 1_000L to end
    }

    private fun readingKey(reading: GlucoseReading): String =
        "${reading.sourcePackage}:${reading.id}:${reading.measuredAtMillis}"

    private fun xFor(timestamp: Long, left: Float, right: Float, start: Long, end: Long): Float {
        val ratio = ((timestamp - start).toDouble() / (end - start).toDouble()).toFloat().coerceIn(0f, 1f)
        return left + (right - left) * ratio
    }

    /**
     * The telescope expands only local time spacing. The y coordinate remains untouched, so the
     * glucose value is never visually distorted. The falloff returns smoothly to the base chart.
     */
    private fun displayXFor(timestamp: Long, left: Float, right: Float, start: Long, end: Long): Float {
        val baseX = xFor(timestamp, left, right, start, end)
        val selected = readings.getOrNull(selectedIndex)
        if (!inspectionActive || selected == null || observationProgress <= 0f) return baseX
        val centerX = xFor(selected.measuredAtMillis, left, right, start, end)
        return TrendPointDensityPolicy.telescopeX(
            baseX = baseX,
            centerX = centerX,
            radius = TELESCOPE_TIME_RADIUS_DP.dp,
            extraMagnification = TELESCOPE_EXTRA_MAGNIFICATION,
            progress = observationProgress,
            left = left,
            right = right
        )
    }

    /** The y-axis is a simple, fixed 0–15 mmol/L linear scale. */
    private fun yForValue(value: Double, top: Float, bottom: Float): Float {
        val height = bottom - top
        return bottom - (value.toFloat().coerceIn(0f, 15f) / 15f * height)
    }

    private fun pointColor(value: Double): Int = when {
        value < targetLow -> 0xFFE66069.toInt()
        value <= targetHigh -> 0xFF4CAC87.toInt()
        value < targetHigh + 3.0 -> 0xFFDE9C31.toInt()
        else -> 0xFFA91E4D.toInt()
    }

    private fun withAlpha(color: Int, alpha: Int): Int = Color.argb(
        alpha,
        Color.red(color),
        Color.green(color),
        Color.blue(color)
    )

    private fun photoSegmentAtY(left: Float, right: Float, y: Float): Pair<Float, Float>? {
        if (!photoBackgroundEnabled) return null
        val bounds = photoBounds ?: return left to right
        if (y < bounds.top || y > bounds.bottom) return null
        val segmentLeft = left.coerceAtLeast(bounds.left)
        val segmentRight = right.coerceAtMost(bounds.right)
        return if (segmentRight > segmentLeft) segmentLeft to segmentRight else null
    }

    private fun isPhotoAt(x: Float, y: Float): Boolean =
        photoBackgroundEnabled && (photoBounds?.contains(x, y) ?: true)

    private fun blendColors(color: Int, other: Int, amount: Float): Int = Color.rgb(
        (Color.red(color) + (Color.red(other) - Color.red(color)) * amount).toInt(),
        (Color.green(color) + (Color.green(other) - Color.green(color)) * amount).toInt(),
        (Color.blue(color) + (Color.blue(other) - Color.blue(color)) * amount).toInt()
    )

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) {
            ensureStarTwinkleAnimation()
        } else {
            heldAmbientVisitor = null
            starTwinkleAnimator?.cancel()
            starTwinkleAnimator = null
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(autoDismissRunnable)
        rangeTransitionAnimator?.cancel()
        latestPulseAnimator?.cancel()
        heldAmbientVisitor = null
        starTwinkleAnimator?.cancel()
        starTwinkleAnimator = null
        observationAnimator?.cancel()
        selectionFlareAnimator?.cancel()
        celestialRotationAnimator?.cancel()
        foodMouthAnimator?.cancel()
        super.onDetachedFromWindow()
    }

    private data class AmbientVisitorHit(
        val key: String,
        val name: String,
        val x: Float,
        val y: Float,
        val visualRadius: Float,
        val hitRadius: Float
    )

    private companion object {
        const val MAX_CONNECTED_GAP_MILLIS = 20L * 60L * 1_000L
        const val RANGE_TRANSITION_DURATION_MILLIS = 230L
        const val LATEST_PULSE_DURATION_MILLIS = 520L
        const val STAR_TWINKLE_CYCLE_DURATION_MILLIS = 12_000L
        const val STATIC_STAR_TWINKLE_PROGRESS = 0.37f
        const val CONSTELLATION_DUST_COUNT = 46
        const val PHOTO_RESTING_GRID_ALPHA = 38
        const val OBSERVATION_ENTER_DURATION_MILLIS = 180L
        const val OBSERVATION_EXIT_DURATION_MILLIS = 200L
        const val SELECTION_FLARE_DURATION_MILLIS = 420L
        const val TELESCOPE_EXTRA_MAGNIFICATION = 0.72f
        const val TELESCOPE_TIME_RADIUS_DP = 72f
        const val TELESCOPE_VISUAL_RADIUS_DP = 56f
        const val EMPTY_TAP_DISTANCE_DP = 30f
        const val EVENT_TOUCH_RADIUS_DP = 24f
        const val EVENT_CLUSTER_DISTANCE_DP = 30f
        const val EVENT_MARKER_RADIUS_DP = 8.2f
        const val PLOT_LEFT_INSET_DP = 30f
        const val PLOT_RIGHT_INSET_DP = 34f
        const val FOOD_EVENT_MARKER_RADIUS_DP = 7.4f
        const val FOOD_EVENT_RAIL_OFFSET_DP = 48f
        const val FOOD_EVENT_TOUCH_RADIUS_DP = 20f
        const val EVENT_ANIMATION_DURATION_MILLIS = 5_000L
        const val FOOD_MOUTH_ACCESSIBLE_SELECTED_PROGRESS = 0.66f
        const val EVENT_ACCESSIBLE_SELECTED_PROGRESS = 0.5f
        const val BLACK_HOLE_THRESHOLD_MMOL_L = 13.0
        const val INSPECTION_HOLD_AFTER_RELEASE_MILLIS = 1_000L
        const val PHOTO_OBSERVATION_SCRIM_ALPHA = 124
        const val EARTH_ROTATION_DURATION_MILLIS = 3_600L
        const val MARS_ROTATION_DURATION_MILLIS = 3_200L
        const val SUN_ROTATION_DURATION_MILLIS = 2_800L
        const val BLACK_HOLE_ROTATION_DURATION_MILLIS = 2_200L
        const val EVENT_SOURCE_COLOR = 0xFF8E9CFF.toInt()
        const val EVENT_CORRECTION_COLOR = 0xFFFFD778.toInt()
        const val CONSTELLATION_CYAN = 0xFFA8FAFF.toInt()
        const val FOOD_EVENT_COLOR = 0xFF9D8CFF.toInt()
        const val FOOD_EVENT_CYAN = 0xFF73E7F2.toInt()
        const val FOOD_EVENT_PINK = 0xFFFF8FCA.toInt()
    }

    private enum class CelestialKind {
        EARTH,
        SUN,
        MARS,
        BLACK_HOLE
    }

    private data class CelestialPalette(
        val light: Int,
        val mid: Int,
        val dark: Int,
        val atmosphere: Int
    )

    private data class VisualEventCluster(
        val eventIndices: List<Int>,
        val anchorTimeMillis: Long
    )

    private data class VisualFoodEventCluster(
        val eventIndices: List<Int>,
        val anchorTimeMillis: Long
    )
}
