package com.sam.closedloop.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.max
import kotlin.math.min

class IconCropView(
    context: Context,
    private val cropAspectRatio: Float = 1f
) : View(context) {
    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadePaint = Paint().apply { color = 0xB8000000.toInt() }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#67D7B2")
        style = Paint.Style.STROKE
        strokeWidth = 3f * resources.displayMetrics.density
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x70FFFFFF
        style = Paint.Style.STROKE
        strokeWidth = 1f * resources.displayMetrics.density
    }
    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 4f * resources.displayMetrics.density
        strokeCap = Paint.Cap.SQUARE
    }
    private val cropBounds = RectF()
    private val bitmapDestination = RectF()
    private var bitmap: Bitmap? = null
    private var scale = 1f
    private var offsetX = 0f
    private var offsetY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var moving = false
    private var baseScale = 1f
    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val oldScale = scale
            scale = (scale * detector.scaleFactor).coerceIn(baseScale, baseScale * 6f)
            val factor = scale / oldScale
            offsetX = detector.focusX + (offsetX - detector.focusX) * factor
            offsetY = detector.focusY + (offsetY - detector.focusY) * factor
            clampOffset()
            invalidate()
            return true
        }
    })

    fun setBitmap(value: Bitmap) {
        bitmap = value
        post {
            val crop = cropRect()
            baseScale = max(crop.width() / value.width, crop.height() / value.height)
            scale = baseScale
            offsetX = 0f
            offsetY = 0f
            invalidate()
        }
    }

    fun croppedBitmap(outputWidth: Int = 768, outputHeight: Int = outputWidth): Bitmap? {
        val source = bitmap ?: return null
        val rect = cropRect()
        val imageLeft = (width - source.width * scale) / 2f + offsetX
        val imageTop = (height - source.height * scale) / 2f + offsetY
        val left = ((rect.left - imageLeft) / scale).toInt().coerceIn(0, source.width - 1)
        val top = ((rect.top - imageTop) / scale).toInt().coerceIn(0, source.height - 1)
        val cropWidth = min((rect.width() / scale).toInt(), source.width - left).coerceAtLeast(1)
        val cropHeight = min((rect.height() / scale).toInt(), source.height - top).coerceAtLeast(1)
        val cropped = Bitmap.createBitmap(source, left, top, cropWidth, cropHeight)
        val scaled = Bitmap.createScaledBitmap(cropped, outputWidth, outputHeight, true)
        if (scaled !== cropped && !cropped.isRecycled) cropped.recycle()
        return scaled
    }

    /** Fits detected photo content into the crop frame so matte bars start outside it. */
    fun fitNormalizedBounds(bounds: RectF) {
        val source = bitmap ?: return
        if (width <= 0 || height <= 0 || bounds.width() <= 0f || bounds.height() <= 0f) return
        val crop = cropRect()
        val contentWidth = source.width * bounds.width()
        val contentHeight = source.height * bounds.height()
        scale = max(crop.width() / contentWidth, crop.height() / contentHeight)
            .coerceIn(baseScale, baseScale * 6f)
        val imageWidth = source.width * scale
        val imageHeight = source.height * scale
        offsetX = crop.centerX() - (width - imageWidth) / 2f - bounds.centerX() * imageWidth
        offsetY = crop.centerY() - (height - imageHeight) / 2f - bounds.centerY() * imageHeight
        clampOffset()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.BLACK)
        val source = bitmap ?: return
        val imageWidth = source.width * scale
        val imageHeight = source.height * scale
        val left = (width - imageWidth) / 2f + offsetX
        val top = (height - imageHeight) / 2f + offsetY
        bitmapDestination.set(left, top, left + imageWidth, top + imageHeight)
        canvas.drawBitmap(source, null, bitmapDestination, imagePaint)

        val crop = cropRect()
        canvas.drawRect(0f, 0f, width.toFloat(), crop.top, shadePaint)
        canvas.drawRect(0f, crop.bottom, width.toFloat(), height.toFloat(), shadePaint)
        canvas.drawRect(0f, crop.top, crop.left, crop.bottom, shadePaint)
        canvas.drawRect(crop.right, crop.top, width.toFloat(), crop.bottom, shadePaint)
        val thirdWidth = crop.width() / 3f
        val thirdHeight = crop.height() / 3f
        canvas.drawLine(crop.left + thirdWidth, crop.top, crop.left + thirdWidth, crop.bottom, gridPaint)
        canvas.drawLine(crop.left + thirdWidth * 2f, crop.top, crop.left + thirdWidth * 2f, crop.bottom, gridPaint)
        canvas.drawLine(crop.left, crop.top + thirdHeight, crop.right, crop.top + thirdHeight, gridPaint)
        canvas.drawLine(crop.left, crop.top + thirdHeight * 2f, crop.right, crop.top + thirdHeight * 2f, gridPaint)
        canvas.drawRect(crop, borderPaint)
        drawCropCorners(canvas, crop)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
                moving = true
            }
            MotionEvent.ACTION_MOVE -> if (moving && event.pointerCount == 1) {
                offsetX += event.x - lastX
                offsetY += event.y - lastY
                lastX = event.x
                lastY = event.y
                clampOffset()
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> moving = false
        }
        return true
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        updateCropBounds(width, height)
    }

    private fun cropRect(): RectF {
        if (cropBounds.isEmpty && width > 0 && height > 0) updateCropBounds(width, height)
        return cropBounds
    }

    private fun updateCropBounds(width: Int, height: Int) {
        val inset = 24f * resources.displayMetrics.density
        val availableWidth = (width - inset * 2f).coerceAtLeast(1f)
        val availableHeight = (height - inset * 2f).coerceAtLeast(1f)
        val safeRatio = cropAspectRatio.coerceAtLeast(0.1f)
        val cropWidth: Float
        val cropHeight: Float
        if (availableWidth / availableHeight > safeRatio) {
            cropHeight = availableHeight
            cropWidth = cropHeight * safeRatio
        } else {
            cropWidth = availableWidth
            cropHeight = cropWidth / safeRatio
        }
        val left = (width - cropWidth) / 2f
        val top = (height - cropHeight) / 2f
        cropBounds.set(left, top, left + cropWidth, top + cropHeight)
    }

    private fun drawCropCorners(canvas: Canvas, crop: RectF) {
        val length = 22f * resources.displayMetrics.density
        canvas.drawLine(crop.left, crop.top, crop.left + length, crop.top, cornerPaint)
        canvas.drawLine(crop.left, crop.top, crop.left, crop.top + length, cornerPaint)
        canvas.drawLine(crop.right, crop.top, crop.right - length, crop.top, cornerPaint)
        canvas.drawLine(crop.right, crop.top, crop.right, crop.top + length, cornerPaint)
        canvas.drawLine(crop.left, crop.bottom, crop.left + length, crop.bottom, cornerPaint)
        canvas.drawLine(crop.left, crop.bottom, crop.left, crop.bottom - length, cornerPaint)
        canvas.drawLine(crop.right, crop.bottom, crop.right - length, crop.bottom, cornerPaint)
        canvas.drawLine(crop.right, crop.bottom, crop.right, crop.bottom - length, cornerPaint)
    }

    private fun clampOffset() {
        val source = bitmap ?: return
        val crop = cropRect()
        val imageWidth = source.width * scale
        val imageHeight = source.height * scale
        val halfWidth = max(0f, (imageWidth - crop.width()) / 2f)
        val halfHeight = max(0f, (imageHeight - crop.height()) / 2f)
        offsetX = offsetX.coerceIn(-halfWidth, halfWidth)
        offsetY = offsetY.coerceIn(-halfHeight, halfHeight)
    }
}
