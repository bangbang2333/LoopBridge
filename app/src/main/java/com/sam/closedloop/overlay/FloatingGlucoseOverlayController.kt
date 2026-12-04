package com.sam.closedloop.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import com.sam.closedloop.R
import com.sam.closedloop.data.GlucoseMeasurement
import com.sam.closedloop.data.GlucoseSourceStore
import com.sam.closedloop.data.PrivacyConsentStore
import com.sam.closedloop.data.UserPreferencesStore
import com.sam.closedloop.health.BridgeHealthEvaluator
import com.sam.closedloop.notification.GlucoseNotificationStore
import com.sam.closedloop.ui.home.BackgroundContrastAnalyzer
import com.sam.closedloop.ui.home.GlucoseContrastFamily
import com.sam.closedloop.ui.home.PhotoContrastProfile
import com.sam.closedloop.ui.home.PhotoTextOutlinePolicy
import com.sam.closedloop.ui.ThemePreferenceStore
import com.sam.closedloop.ui.BackgroundTransparency
import com.sam.closedloop.widget.GlucoseWidgetPolicy
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

internal object FloatingGlucoseOverlayTrend {
    fun displayText(arrowText: String?): String = when (arrowText?.trim()) {
        "→", "Flat" -> "→"
        "↗", "FortyFiveUp" -> "↗"
        "↑", "SingleUp" -> "↑"
        "↘", "FortyFiveDown" -> "↘"
        "↓", "SingleDown" -> "↓"
        else -> ""
    }
}

class FloatingGlucoseOverlayController(context: Context) {
    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(WindowManager::class.java)
    private val powerManager = appContext.getSystemService(PowerManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var expandedWidth = dp(88f)
    private val windowHeight = dp(44f)
    // Keep a complete half-circle visible at the edge so the collapsed handle
    // remains obvious and comfortable to tap.
    private val hiddenWidth = dp(24f)
    private val edgeSnapDistance = dp(24f)
    private var overlayView: OverlayView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var backgroundSignature: String? = null
    private var photoContrastProfile: PhotoContrastProfile? = null
    private var motionAnimator: ValueAnimator? = null
    private var appliedDarkTheme: Boolean? = null

    fun refresh() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post(::refresh)
            return
        }
        if (!powerManager.isInteractive) {
            if (overlayView != null) remove()
            return
        }
        val darkTheme = ThemePreferenceStore.isDark(appContext)
        if (overlayView != null && appliedDarkTheme != darkTheme) remove()
        appliedDarkTheme = darkTheme
        val shouldShow = FloatingGlucoseOverlayStore.isEnabled(appContext) &&
            Settings.canDrawOverlays(appContext) &&
            PrivacyConsentStore.isAccepted(appContext)
        if (!shouldShow) {
            remove()
            return
        }
        ensureView()
        updateBackground()
        updatePresentation()
    }

    fun destroy() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post(::destroy)
            return
        }
        remove()
    }

    private fun ensureView() {
        if (overlayView != null) return
        val hidden = FloatingGlucoseOverlayStore.isHidden(appContext)
        val side = FloatingGlucoseOverlayStore.hiddenSide(appContext)
        val view = OverlayView(ThemePreferenceStore.themedContext(appContext)).apply {
            setHiddenState(hidden, side)
        }
        val params = WindowManager.LayoutParams(
            if (hidden) hiddenWidth else expandedWidth,
            windowHeight,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        val screenWidth = screenWidth()
        val screenHeight = screenHeight()
        val storedX = FloatingGlucoseOverlayStore.x(appContext)
        val storedY = FloatingGlucoseOverlayStore.y(appContext)
        val legacyExpandedWidth = dp(120f)
        params.x = when {
            hidden && side == FloatingGlucoseOverlayStore.Side.LEFT -> 0
            hidden -> (screenWidth - hiddenWidth).coerceAtLeast(0)
            storedX != Int.MIN_VALUE && storedX + legacyExpandedWidth >= screenWidth - dp(2f) ->
                (screenWidth - expandedWidth).coerceAtLeast(0)
            storedX != Int.MIN_VALUE -> storedX.coerceIn(0, (screenWidth - expandedWidth).coerceAtLeast(0))
            else -> (screenWidth - expandedWidth - dp(16f)).coerceAtLeast(0)
        }
        params.y = if (storedY == Int.MIN_VALUE) {
            dp(112f)
        } else {
            storedY.coerceIn(0, (screenHeight - windowHeight).coerceAtLeast(0))
        }
        view.setOnTouchListener(OverlayTouchListener(view, params))
        runCatching { windowManager.addView(view, params) }
            .onSuccess {
                overlayView = view
                layoutParams = params
            }
    }

    private fun updateBackground() {
        val file = FloatingGlucoseOverlayStore.backgroundFile(appContext)
        val signature = file.takeIf { it.isFile }?.let { "${it.length()}:${it.lastModified()}" }
        if (signature == backgroundSignature) return
        backgroundSignature = signature
        val bitmap = file.takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.absolutePath) }
        photoContrastProfile = bitmap?.let(BackgroundContrastAnalyzer::analyze)
        overlayView?.setPhoto(bitmap)
    }

    private fun updatePresentation() {
        val appearanceContext = ThemePreferenceStore.themedContext(appContext)
        val locallyAuthorized = PrivacyConsentStore.isAccepted(appContext)
        val restricted = false
        val health = if (locallyAuthorized && !restricted) {
            runCatching { BridgeHealthEvaluator.evaluate(appContext) }.getOrNull()
        } else {
            null
        }
        val decision = GlucoseWidgetPolicy.decide(
            locallyAuthorized = locallyAuthorized,
            restricted = restricted,
            listenerState = health?.listenerState,
            glucoseState = health?.glucoseState,
            overallState = health?.overallState
        )
        val source = GlucoseSourceStore.selected(appContext)
        val latest = runCatching {
            GlucoseNotificationStore.getLatestRealtime(appContext, source.packageName)
        }.getOrNull()
        val parsedValue = latest?.let(GlucoseMeasurement::valueMmolL)
        val parsedMeasuredAt = latest?.let(GlucoseMeasurement::measuredAtMillis)
        val showReading = decision.showReading &&
            parsedValue != null &&
            parsedMeasuredAt != null
        val value = parsedValue.takeIf { showReading }
        val measuredAt = parsedMeasuredAt.takeIf { showReading }
        val range = UserPreferencesStore.targetRange(appContext)
        val family = when {
            value == null -> GlucoseContrastFamily.NORMAL
            value < range.lowMmolL -> GlucoseContrastFamily.LOW
            value <= range.highMmolL -> GlucoseContrastFamily.NORMAL
            value < range.highMmolL + 3.0 -> GlucoseContrastFamily.HIGH
            else -> GlucoseContrastFamily.VERY_HIGH
        }
        val defaultColor = when (family) {
            GlucoseContrastFamily.LOW -> ContextCompat.getColor(appearanceContext, R.color.glucose_low_ink)
            GlucoseContrastFamily.NORMAL -> ContextCompat.getColor(appearanceContext, R.color.glucose_normal_ink)
            GlucoseContrastFamily.HIGH -> ContextCompat.getColor(appearanceContext, R.color.glucose_high_ink)
            GlucoseContrastFamily.VERY_HIGH -> ContextCompat.getColor(appearanceContext, R.color.glucose_critical_ink)
            GlucoseContrastFamily.STRUCTURAL -> ContextCompat.getColor(appearanceContext, R.color.text_muted)
        }
        val photoStyle = photoContrastProfile?.styleFor(family)
        val color = photoStyle?.foreground ?: defaultColor
        val view = overlayView ?: return
        view.setBackgroundTransparencyPercent(
            FloatingGlucoseOverlayStore.backgroundTransparencyPercent(appContext)
        )
        view.setPresentation(
            valueText = value?.let { String.format(Locale.US, "%.1f", it) } ?: "--.-",
            arrowText = FloatingGlucoseOverlayTrend.displayText(
                latest?.arrowText.takeIf { showReading }
            ),
            timeText = measuredAt?.let {
                SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(it))
            } ?: "--:--",
            valueColor = color,
            outlineColor = photoStyle?.outline ?: Color.TRANSPARENT,
            contrastScore = photoStyle?.score ?: Double.POSITIVE_INFINITY,
            photoAdaptive = photoStyle != null
        )
        updateExpandedWidth(view.requiredExpandedWidthPx())
    }

    private fun updateExpandedWidth(targetWidth: Int) {
        if (targetWidth == expandedWidth) return
        val previousWidth = expandedWidth
        expandedWidth = targetWidth
        val view = overlayView ?: return
        val params = layoutParams ?: return
        if (view.isHidden) return
        val screenWidth = screenWidth()
        val wasRightAligned = params.x + previousWidth >= screenWidth - dp(2f)
        params.width = targetWidth
        params.x = if (wasRightAligned) {
            (screenWidth - targetWidth).coerceAtLeast(0)
        } else {
            FloatingOverlayPositionPolicy.clamp(params.x, screenWidth - targetWidth)
        }
        FloatingGlucoseOverlayStore.savePosition(appContext, params.x, params.y)
        runCatching { windowManager.updateViewLayout(view, params) }
    }

    private fun hideImmediately(
        side: FloatingGlucoseOverlayStore.Side,
        params: WindowManager.LayoutParams
    ) {
        val view = overlayView ?: return
        resetMotionTransform(view)
        params.width = hiddenWidth
        params.x = if (side == FloatingGlucoseOverlayStore.Side.LEFT) {
            0
        } else {
            (screenWidth() - hiddenWidth).coerceAtLeast(0)
        }
        view.setHiddenState(true, side)
        FloatingGlucoseOverlayStore.saveHidden(appContext, true, side)
        FloatingGlucoseOverlayStore.savePosition(appContext, params.x, params.y)
        runCatching { windowManager.updateViewLayout(view, params) }
    }

    private fun expandImmediately(
        side: FloatingGlucoseOverlayStore.Side,
        params: WindowManager.LayoutParams
    ) {
        val view = overlayView ?: return
        resetMotionTransform(view)
        params.width = expandedWidth
        params.x = if (side == FloatingGlucoseOverlayStore.Side.LEFT) {
            0
        } else {
            (screenWidth() - expandedWidth).coerceAtLeast(0)
        }
        view.setHiddenState(false, side)
        FloatingGlucoseOverlayStore.saveHidden(appContext, false, side)
        FloatingGlucoseOverlayStore.savePosition(appContext, params.x, params.y)
        runCatching { windowManager.updateViewLayout(view, params) }
        updatePresentation()
    }

    private fun animateHide(
        side: FloatingGlucoseOverlayStore.Side,
        params: WindowManager.LayoutParams
    ) {
        val view = overlayView ?: return
        cancelMotionAnimation()
        val screenWidth = screenWidth()
        val startX = params.x
        val edgeX = if (side == FloatingGlucoseOverlayStore.Side.LEFT) {
            0
        } else {
            (screenWidth - expandedWidth).coerceAtLeast(0)
        }
        val inwardX = if (side == FloatingGlucoseOverlayStore.Side.LEFT) {
            dp(8f).coerceAtMost((screenWidth - expandedWidth).coerceAtLeast(0))
        } else {
            (edgeX - dp(8f)).coerceAtLeast(0)
        }
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = FloatingOverlayMotionPolicy.EDGE_HIDE_DURATION_MS
            interpolator = LinearInterpolator()
            addUpdateListener { animation ->
                val fraction = animation.animatedFraction
                val motion = FloatingOverlayMotionPolicy.edgeSnapProgress(fraction)
                val animatedX = when {
                    motion <= 1f -> lerp(startX, edgeX, motion)
                    else -> lerp(edgeX, inwardX, motion - 1f)
                }
                val collapse = FloatingOverlayMotionPolicy.collapseProgress(fraction)
                val width = lerp(expandedWidth, hiddenWidth, collapse)
                params.width = width
                params.x = if (collapse > 0f) {
                    if (side == FloatingGlucoseOverlayStore.Side.LEFT) {
                        0
                    } else {
                        (screenWidth - width).coerceAtLeast(0)
                    }
                } else {
                    animatedX
                }
                view.scaleY = FloatingOverlayMotionPolicy.elasticScale(fraction)
                runCatching { windowManager.updateViewLayout(view, params) }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: Animator) {
                    if (motionAnimator === animation) motionAnimator = null
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (motionAnimator !== animation) return
                    motionAnimator = null
                    hideImmediately(side, params)
                }
            })
        }
        motionAnimator = animator
        animator.start()
    }

    private fun animateExpand(
        side: FloatingGlucoseOverlayStore.Side,
        params: WindowManager.LayoutParams
    ) {
        val view = overlayView ?: return
        cancelMotionAnimation()
        updatePresentation()
        val screenWidth = screenWidth()
        view.setHiddenState(false, side)
        FloatingGlucoseOverlayStore.saveHidden(appContext, false, side)
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = FloatingOverlayMotionPolicy.EDGE_EXPAND_DURATION_MS
            interpolator = LinearInterpolator()
            addUpdateListener { animation ->
                val fraction = animation.animatedFraction
                val expansion = FloatingOverlayMotionPolicy.expandProgress(fraction)
                val width = lerp(hiddenWidth, expandedWidth, expansion)
                params.width = width
                params.x = if (side == FloatingGlucoseOverlayStore.Side.LEFT) {
                    0
                } else {
                    (screenWidth - width).coerceAtLeast(0)
                }
                view.scaleY = FloatingOverlayMotionPolicy.expandScale(fraction)
                runCatching { windowManager.updateViewLayout(view, params) }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: Animator) {
                    if (motionAnimator === animation) motionAnimator = null
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (motionAnimator !== animation) return
                    motionAnimator = null
                    expandImmediately(side, params)
                }
            })
        }
        motionAnimator = animator
        animator.start()
    }

    private fun animateSettle(
        params: WindowManager.LayoutParams,
        targetX: Int,
        targetY: Int
    ) {
        val view = overlayView ?: return
        cancelMotionAnimation()
        val startX = params.x
        val startY = params.y
        if (startX == targetX && startY == targetY) {
            saveExpandedPosition(params, view)
            return
        }
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = FloatingOverlayMotionPolicy.DRAG_SETTLE_DURATION_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener { animation ->
                val fraction = animation.animatedFraction
                params.x = lerp(startX, targetX, fraction)
                params.y = lerp(startY, targetY, fraction)
                runCatching { windowManager.updateViewLayout(view, params) }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: Animator) {
                    if (motionAnimator === animation) motionAnimator = null
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (motionAnimator !== animation) return
                    motionAnimator = null
                    params.x = targetX
                    params.y = targetY
                    runCatching { windowManager.updateViewLayout(view, params) }
                    saveExpandedPosition(params, view)
                }
            })
        }
        motionAnimator = animator
        animator.start()
    }

    private fun saveExpandedPosition(params: WindowManager.LayoutParams, view: OverlayView) {
        FloatingGlucoseOverlayStore.saveHidden(appContext, false, view.hiddenSide)
        FloatingGlucoseOverlayStore.savePosition(appContext, params.x, params.y)
    }

    private fun cancelMotionAnimation() {
        motionAnimator?.cancel()
        motionAnimator = null
        overlayView?.let(::resetMotionTransform)
    }

    private fun resetMotionTransform(view: View) {
        view.scaleX = 1f
        view.scaleY = 1f
        view.alpha = 1f
    }

    private fun lerp(start: Int, end: Int, fraction: Float): Int =
        (start + (end - start) * fraction.coerceIn(0f, 1f)).roundToInt()

    private fun remove() {
        cancelMotionAnimation()
        overlayView?.let { view -> runCatching { windowManager.removeView(view) } }
        overlayView = null
        layoutParams = null
        backgroundSignature = null
        photoContrastProfile = null
    }

    private fun screenWidth(): Int = appContext.resources.displayMetrics.widthPixels.coerceAtLeast(1)

    private fun screenHeight(): Int = appContext.resources.displayMetrics.heightPixels.coerceAtLeast(1)

    private fun dp(value: Float): Int =
        (value * appContext.resources.displayMetrics.density).roundToInt().coerceAtLeast(1)

    private inner class OverlayTouchListener(
        private val view: OverlayView,
        private val params: WindowManager.LayoutParams
    ) : View.OnTouchListener {
        private val touchSlop = ViewConfiguration.get(appContext).scaledTouchSlop
        private var downRawX = 0f
        private var downRawY = 0f
        private var startX = 0
        private var startY = 0
        private var targetX = 0
        private var targetY = 0
        private var moved = false
        private var dragging = false
        private var dragFramePosted = false
        private val dragFrame = object : Runnable {
            override fun run() {
                dragFramePosted = false
                if (!dragging || view.isHidden) return
                params.x = FloatingOverlayMotionPolicy.follow(params.x, targetX)
                params.y = FloatingOverlayMotionPolicy.follow(params.y, targetY)
                runCatching { windowManager.updateViewLayout(view, params) }
                if (params.x != targetX || params.y != targetY) scheduleDragFrame()
            }
        }

        private fun scheduleDragFrame() {
            if (dragFramePosted) return
            dragFramePosted = true
            view.postOnAnimation(dragFrame)
        }

        private fun stopDragFrames() {
            dragging = false
            if (dragFramePosted) view.removeCallbacks(dragFrame)
            dragFramePosted = false
        }

        override fun onTouch(target: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    cancelMotionAnimation()
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    targetX = startX
                    targetY = startY
                    moved = false
                    dragging = true
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    moved = moved || abs(dx) > touchSlop || abs(dy) > touchSlop
                    if (view.isHidden) return true
                    targetX = FloatingOverlayPositionPolicy.clamp(
                        startX + dx.roundToInt(),
                        screenWidth() - expandedWidth
                    )
                    targetY = FloatingOverlayPositionPolicy.clamp(
                        startY + dy.roundToInt(),
                        screenHeight() - windowHeight
                    )
                    scheduleDragFrame()
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    stopDragFrames()
                    if (view.isHidden && !moved) {
                        animateExpand(view.hiddenSide, params)
                        return true
                    }
                    if (!view.isHidden) {
                        val maxX = (screenWidth() - expandedWidth).coerceAtLeast(0)
                        when (FloatingOverlayPositionPolicy.edgeForRelease(
                            targetX,
                            maxX,
                            edgeSnapDistance
                        )) {
                            FloatingOverlayPositionPolicy.Edge.LEFT ->
                                animateHide(FloatingGlucoseOverlayStore.Side.LEFT, params)
                            FloatingOverlayPositionPolicy.Edge.RIGHT ->
                                animateHide(FloatingGlucoseOverlayStore.Side.RIGHT, params)
                            null -> animateSettle(params, targetX, targetY)
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    stopDragFrames()
                    if (!view.isHidden) animateSettle(params, targetX, targetY)
                    return true
                }
            }
            return false
        }
    }

    private class OverlayView(context: Context) : View(context) {
        private val density = resources.displayMetrics.density
        private val contentLeft = 10f * density
        private val contentGap = 2f * density
        private val trendGap = 2f * density
        private val contentRight = 11f * density
        private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val photoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(178, 238, 249, 244)
        }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.green_divider)
            style = Paint.Style.STROKE
            strokeWidth = density
        }
        private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 25f * density
            typeface = ResourcesCompat.getFont(context, R.font.manrope_semibold)
                ?: Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        private val trendPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 11f * density
            typeface = ResourcesCompat.getFont(context, R.font.manrope_semibold)
                ?: Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        private val detailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.text_muted)
            typeface = ResourcesCompat.getFont(context, R.font.manrope_medium)
                ?: Typeface.DEFAULT
            textAlign = Paint.Align.RIGHT
        }
        private val chevronPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.green_ink)
            style = Paint.Style.STROKE
            strokeWidth = 2f * density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private var photo: Bitmap? = null
        private var valueText = "--.-"
        private var arrowText = ""
        private var timeText = "--:--"
        private var valueColor = ContextCompat.getColor(context, R.color.glucose_normal_ink)
        private var outlineColor = Color.TRANSPARENT
        private var contrastScore = Double.POSITIVE_INFINITY
        private var photoAdaptive = false
        private var backgroundTransparencyPercent = BackgroundTransparency.DEFAULT_PERCENT
        var isHidden: Boolean = false
            private set
        var hiddenSide: FloatingGlucoseOverlayStore.Side = FloatingGlucoseOverlayStore.Side.RIGHT
            private set

        init {
            setLayerType(LAYER_TYPE_SOFTWARE, null)
        }

        fun setPhoto(bitmap: Bitmap?) {
            if (photo !== bitmap) photo?.recycle()
            photo = bitmap
            invalidate()
        }

        fun setBackgroundTransparencyPercent(percent: Int) {
            val clamped = BackgroundTransparency.clamp(percent)
            if (backgroundTransparencyPercent == clamped) return
            backgroundTransparencyPercent = clamped
            invalidate()
        }

        fun setPresentation(
            valueText: String,
            arrowText: String,
            timeText: String,
            valueColor: Int,
            outlineColor: Int,
            contrastScore: Double,
            photoAdaptive: Boolean
        ) {
            if (this.valueText == valueText && this.arrowText == arrowText && this.timeText == timeText &&
                this.valueColor == valueColor && this.outlineColor == outlineColor &&
                this.contrastScore == contrastScore && this.photoAdaptive == photoAdaptive) return
            this.valueText = valueText
            this.arrowText = arrowText
            this.timeText = timeText
            this.valueColor = valueColor
            this.outlineColor = outlineColor
            this.contrastScore = contrastScore
            this.photoAdaptive = photoAdaptive
            invalidate()
        }

        fun requiredExpandedWidthPx(): Int {
            detailPaint.textSize = 9.5f * density
            return ceil(
                contentLeft +
                    valuePaint.measureText(valueText) +
                    contentGap +
                    detailPaint.measureText("mmol/L") +
                    contentRight
            ).toInt()
        }

        fun setHiddenState(hidden: Boolean, side: FloatingGlucoseOverlayStore.Side) {
            isHidden = hidden
            hiddenSide = side
            invalidate()
        }

        override fun onDetachedFromWindow() {
            photo?.recycle()
            photo = null
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val backgroundAlpha = BackgroundTransparency.opacityAlpha(
                backgroundTransparencyPercent
            )
            val bounds = RectF(1.5f * density, 1.5f * density, width - 1.5f * density, height - 1.5f * density)
            val radius = bounds.height() / 2f
            backgroundPaint.shader = LinearGradient(
                bounds.left,
                bounds.top,
                bounds.right,
                bounds.bottom,
                intArrayOf(
                    ContextCompat.getColor(context, R.color.widget_gradient_start),
                    ContextCompat.getColor(context, R.color.widget_gradient_center),
                    ContextCompat.getColor(context, R.color.widget_gradient_end)
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
            backgroundPaint.alpha = backgroundAlpha
            val shadowAlpha = BackgroundTransparency.scaleAlpha(
                0x30,
                backgroundTransparencyPercent
            )
            if (shadowAlpha > 0) {
                backgroundPaint.setShadowLayer(
                    4f * density,
                    0f,
                    1.5f * density,
                    Color.argb(shadowAlpha, 0, 0, 0)
                )
            } else {
                backgroundPaint.clearShadowLayer()
            }
            val borderAlpha = BackgroundTransparency.scaleAlpha(
                if (photoAdaptive) 132 else Color.alpha(
                    ContextCompat.getColor(context, R.color.green_divider)
                ),
                backgroundTransparencyPercent
            )
            borderPaint.color = if (photoAdaptive) {
                withAlpha(outlineColor, borderAlpha)
            } else {
                withAlpha(
                    ContextCompat.getColor(context, R.color.green_divider),
                    borderAlpha
                )
            }
            if (isHidden) {
                val handleRadius = (height - 3f * density) / 2f
                val handleCenterX = if (hiddenSide == FloatingGlucoseOverlayStore.Side.RIGHT) {
                    width - 1.5f * density
                } else {
                    1.5f * density
                }
                canvas.drawCircle(handleCenterX, height / 2f, handleRadius, backgroundPaint)
                backgroundPaint.clearShadowLayer()
                canvas.drawCircle(handleCenterX, height / 2f, handleRadius, borderPaint)
                drawChevron(canvas, bounds)
                return
            }
            canvas.drawRoundRect(bounds, radius, radius, backgroundPaint)
            backgroundPaint.clearShadowLayer()
            val save = canvas.save()
            val clip = Path().apply { addRoundRect(bounds, radius, radius, Path.Direction.CW) }
            canvas.clipPath(clip)
            photo?.let { bitmap ->
                val scale = max(bounds.width() / bitmap.width, bounds.height() / bitmap.height)
                val drawWidth = bitmap.width * scale
                val drawHeight = bitmap.height * scale
                val left = bounds.centerX() - drawWidth / 2f
                val top = bounds.centerY() - drawHeight / 2f
                photoPaint.alpha = backgroundAlpha
                canvas.drawBitmap(bitmap, null, RectF(left, top, left + drawWidth, top + drawHeight), photoPaint)
                val scrimAlpha = BackgroundTransparency.scaleAlpha(
                    48,
                    backgroundTransparencyPercent
                )
                scrimPaint.color = if (ColorUtils.calculateLuminance(valueColor) <= 0.30) {
                    Color.argb(scrimAlpha, 255, 255, 255)
                } else {
                    Color.argb(scrimAlpha, 0, 0, 0)
                }
                canvas.drawRoundRect(bounds, radius, radius, scrimPaint)
            }
            canvas.restoreToCount(save)
            canvas.drawRoundRect(bounds, radius, radius, borderPaint)

            valuePaint.color = valueColor
            applyTextOutline(valuePaint, 1.4f)
            val valueLeft = contentLeft
            canvas.drawText(valueText, valueLeft, height - 9f * density, valuePaint)
            detailPaint.color = valueColor
            applyTextOutline(detailPaint, 0.8f)
            val detailLeft = valueLeft + valuePaint.measureText(valueText) + contentGap
            detailPaint.textSize = 9.5f * density
            val detailRight = detailLeft + detailPaint.measureText("mmol/L")
            detailPaint.textSize = 9.5f * density
            detailPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText(timeText, detailRight, 16f * density, detailPaint)
            if (arrowText.isNotEmpty()) {
                trendPaint.color = valueColor
                applyTextOutline(trendPaint, 0.8f)
                trendPaint.textAlign = Paint.Align.RIGHT
                val arrowRight = detailRight - detailPaint.measureText(timeText) - trendGap
                canvas.drawText(arrowText, arrowRight, 16f * density, trendPaint)
            }
            detailPaint.textSize = 9.5f * density
            detailPaint.textAlign = Paint.Align.LEFT
            canvas.drawText("mmol/L", detailLeft, height - 9f * density, detailPaint)
        }

        private fun applyTextOutline(paint: Paint, requestedRadiusDp: Float) {
            if (!photoAdaptive) {
                paint.clearShadowLayer()
                return
            }
            val outline = PhotoTextOutlinePolicy.resolve(
                com.sam.closedloop.ui.home.PhotoContrastStyle(
                    foreground = valueColor,
                    outline = outlineColor,
                    score = contrastScore
                ),
                requestedRadiusDp
            )
            if (outline.radiusDp <= 0f || outline.alpha <= 0) {
                paint.clearShadowLayer()
            } else {
                paint.setShadowLayer(
                    outline.radiusDp * density,
                    0f,
                    0f,
                    withAlpha(outlineColor, outline.alpha)
                )
            }
        }

        private fun withAlpha(color: Int, alpha: Int): Int = Color.argb(
            alpha,
            Color.red(color),
            Color.green(color),
            Color.blue(color)
        )

        private fun drawChevron(canvas: Canvas, bounds: RectF) {
            val direction = if (hiddenSide == FloatingGlucoseOverlayStore.Side.RIGHT) -1f else 1f
            val centerX = bounds.centerX()
            val centerY = bounds.centerY()
            val halfWidth = 3f * density
            val halfHeight = 5f * density
            val path = Path().apply {
                moveTo(centerX - direction * halfWidth, centerY - halfHeight)
                lineTo(centerX + direction * halfWidth, centerY)
                lineTo(centerX - direction * halfWidth, centerY + halfHeight)
            }
            canvas.drawPath(path, chevronPaint)
        }
    }
}
