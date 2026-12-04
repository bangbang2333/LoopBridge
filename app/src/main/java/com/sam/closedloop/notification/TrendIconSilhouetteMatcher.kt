package com.sam.closedloop.notification

/**
 * Compares the visible outline of transparent trend icons without treating their tint as data.
 * Fully opaque or fully transparent bitmaps are deliberately rejected here; callers retain
 * their exact-pixel comparison for those images so a solid background cannot make every trend
 * direction look identical.
 */
internal object TrendIconSilhouetteMatcher {
    fun matches(firstPixels: IntArray, secondPixels: IntArray): Boolean {
        if (firstPixels.isEmpty() || firstPixels.size != secondPixels.size) return false

        var hasVisiblePixel = false
        var hasTransparentPixel = false
        firstPixels.indices.forEach { index ->
            val firstAlpha = firstPixels[index] ushr 24
            val secondAlpha = secondPixels[index] ushr 24
            if (firstAlpha != secondAlpha) return false
            if (firstAlpha == 0) {
                hasTransparentPixel = true
            } else {
                hasVisiblePixel = true
            }
        }
        return hasVisiblePixel && hasTransparentPixel
    }
}
