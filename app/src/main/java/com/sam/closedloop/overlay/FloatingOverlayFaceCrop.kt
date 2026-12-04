package com.sam.closedloop.overlay

import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min

object FloatingOverlayFaceCrop {
    /** Estimates a face rectangle from the system detector's eye midpoint and eye distance. */
    fun suggestedBoundsFromEyes(
        imageWidth: Int,
        imageHeight: Int,
        eyeMidpointX: Float,
        eyeMidpointY: Float,
        eyeDistance: Float,
        aspectRatio: Float = FloatingGlucoseOverlayStore.ASPECT_RATIO
    ): RectF {
        if (eyeDistance <= 0f) return centeredFallback(imageWidth, imageHeight, aspectRatio)
        val faceBounds = RectF(
            eyeMidpointX - eyeDistance * 1.25f,
            eyeMidpointY - eyeDistance * 1.1f,
            eyeMidpointX + eyeDistance * 1.25f,
            eyeMidpointY + eyeDistance * 2.1f
        )
        return suggestedBounds(imageWidth, imageHeight, faceBounds, aspectRatio)
    }

    /** Builds a wide crop around the largest detected face while staying inside the image. */
    fun suggestedBounds(
        imageWidth: Int,
        imageHeight: Int,
        faceBounds: RectF,
        aspectRatio: Float = FloatingGlucoseOverlayStore.ASPECT_RATIO
    ): RectF {
        if (imageWidth <= 0 || imageHeight <= 0 || faceBounds.isEmpty) {
            return centeredFallback(imageWidth, imageHeight, aspectRatio)
        }
        val safeRatio = aspectRatio.coerceAtLeast(0.2f)
        var cropHeight = max(faceBounds.height() * 1.8f, imageHeight * 0.24f)
            .coerceAtMost(imageHeight.toFloat())
        var cropWidth = cropHeight * safeRatio
        if (cropWidth > imageWidth) {
            cropWidth = imageWidth.toFloat()
            cropHeight = cropWidth / safeRatio
        }
        val centerX = faceBounds.centerX()
            .coerceIn(cropWidth / 2f, imageWidth - cropWidth / 2f)
        val preferredCenterY = faceBounds.centerY() + faceBounds.height() * 0.08f
        val centerY = preferredCenterY
            .coerceIn(cropHeight / 2f, imageHeight - cropHeight / 2f)
        return RectF(
            (centerX - cropWidth / 2f) / imageWidth,
            (centerY - cropHeight / 2f) / imageHeight,
            (centerX + cropWidth / 2f) / imageWidth,
            (centerY + cropHeight / 2f) / imageHeight
        )
    }

    fun centeredFallback(
        imageWidth: Int,
        imageHeight: Int,
        aspectRatio: Float = FloatingGlucoseOverlayStore.ASPECT_RATIO
    ): RectF {
        if (imageWidth <= 0 || imageHeight <= 0) return RectF(0f, 0f, 1f, 1f)
        val imageRatio = imageWidth.toFloat() / imageHeight
        val safeRatio = aspectRatio.coerceAtLeast(0.2f)
        return if (imageRatio >= safeRatio) {
            val normalizedWidth = min(1f, safeRatio / imageRatio)
            RectF((1f - normalizedWidth) / 2f, 0f, (1f + normalizedWidth) / 2f, 1f)
        } else {
            val normalizedHeight = min(1f, imageRatio / safeRatio)
            RectF(0f, (1f - normalizedHeight) / 2f, 1f, (1f + normalizedHeight) / 2f)
        }
    }
}
