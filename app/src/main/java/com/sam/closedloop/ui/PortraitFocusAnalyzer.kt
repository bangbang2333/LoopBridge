package com.sam.closedloop.ui

import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.RectF
import android.media.FaceDetector
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Suggests a square crop around the strongest detected face, with a safe matte-only fallback. */
object PortraitFocusAnalyzer {
    data class FaceFocus(
        val centerX: Float,
        val eyeLineY: Float,
        val eyeDistance: Float
    )

    data class Result(
        val bounds: RectF,
        val faceDetected: Boolean
    )

    fun strongestFace(bitmap: Bitmap): FaceFocus? = runCatching {
        val maxDetectorWidth = 512f
        var detectorWidth = min(bitmap.width.toFloat(), maxDetectorWidth).roundToInt().coerceAtLeast(2)
        if (detectorWidth % 2 != 0) detectorWidth -= 1
        val detectorHeight = (bitmap.height * detectorWidth.toFloat() / bitmap.width)
            .roundToInt()
            .coerceAtLeast(2)
        val scaled = Bitmap.createScaledBitmap(bitmap, detectorWidth, detectorHeight, true)
        var rgb565: Bitmap? = null
        try {
            val detectorBitmap = scaled.copy(Bitmap.Config.RGB_565, false)
                ?: return@runCatching null
            rgb565 = detectorBitmap
            val faces = arrayOfNulls<FaceDetector.Face>(5)
            val count = FaceDetector(detectorBitmap.width, detectorBitmap.height, faces.size)
                .findFaces(detectorBitmap, faces)
            val face = faces.take(count)
                .filterNotNull()
                .maxByOrNull { it.eyesDistance() * max(it.confidence(), 0.1f) }
                ?: return@runCatching null

            val midpoint = PointF()
            face.getMidPoint(midpoint)
            val scaleX = bitmap.width.toFloat() / detectorWidth
            val scaleY = bitmap.height.toFloat() / detectorHeight
            FaceFocus(
                centerX = midpoint.x * scaleX,
                eyeLineY = midpoint.y * scaleY,
                eyeDistance = face.eyesDistance() * scaleX
            )
        } finally {
            if (rgb565 != null && rgb565 !== bitmap && !rgb565.isRecycled) rgb565.recycle()
            if (scaled !== bitmap && !scaled.isRecycled) scaled.recycle()
        }
    }.getOrNull()

    fun analyze(bitmap: Bitmap, contentBounds: RectF): Result = runCatching {
        val face = strongestFace(bitmap)
            ?: return@runCatching Result(RectF(contentBounds), false)
        val faceX = face.centerX
        val faceY = face.eyeLineY
        val eyeDistance = face.eyeDistance

        val contentLeft = contentBounds.left * bitmap.width
        val contentTop = contentBounds.top * bitmap.height
        val contentRight = contentBounds.right * bitmap.width
        val contentBottom = contentBounds.bottom * bitmap.height
        val maxSide = min(contentRight - contentLeft, contentBottom - contentTop)
        val cropSide = max(eyeDistance * 5.8f, maxSide * 0.42f).coerceAtMost(maxSide)
        val centerX = faceX.coerceIn(contentLeft + cropSide / 2f, contentRight - cropSide / 2f)
        val centerY = (faceY + eyeDistance * 1.15f)
            .coerceIn(contentTop + cropSide / 2f, contentBottom - cropSide / 2f)
        Result(
            RectF(
                (centerX - cropSide / 2f) / bitmap.width,
                (centerY - cropSide / 2f) / bitmap.height,
                (centerX + cropSide / 2f) / bitmap.width,
                (centerY + cropSide / 2f) / bitmap.height
            ),
            true
        )
    }.getOrElse {
        Result(RectF(contentBounds), false)
    }
}
