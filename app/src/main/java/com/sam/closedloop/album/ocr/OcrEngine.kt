package com.sam.closedloop.album.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

data class OcrCandidate(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val topFraction: Float,
    val bottomFraction: Float,
    val confidence: Float = -1f,
    val leftFraction: Float = 0f,
    val rightFraction: Float = 1f,
    val tokens: List<OcrToken> = emptyList(),
    val sourceVariant: Int = 0,
)

data class OcrToken(
    val text: String,
    val leftFraction: Float,
    val rightFraction: Float,
    val confidence: Float = -1f,
) {
    val centerFraction: Float get() = (leftFraction + rightFraction) / 2f
}

data class OcrProgress(val completed: Int, val total: Int)

class OcrEngine {
    private val recognizerDelegate = lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }
    private val recognizer by recognizerDelegate

    suspend fun scan(file: File, onProgress: (OcrProgress) -> Unit): List<OcrCandidate> =
        withContext(Dispatchers.Default) {
            val decoder = BitmapRegionDecoder.newInstance(file.absolutePath, false)
            try {
                scanDecoder(decoder, onProgress)
            } finally {
                decoder.recycle()
            }
        }

    suspend fun scan(context: Context, uri: Uri, onProgress: (OcrProgress) -> Unit): List<OcrCandidate> =
        withContext(Dispatchers.Default) {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                val decoder = BitmapRegionDecoder.newInstance(descriptor.fileDescriptor, false)
                try {
                    scanDecoder(decoder, onProgress)
                } finally {
                    decoder.recycle()
                }
            } ?: error("无法读取所选图片")
        }

    fun close() {
        if (recognizerDelegate.isInitialized()) recognizer.close()
    }

    private suspend fun scanDecoder(
        decoder: BitmapRegionDecoder,
        onProgress: (OcrProgress) -> Unit,
    ): List<OcrCandidate> {
        val sampleSize = sampleSizeForWidth(decoder.width, MAX_DECODED_WIDTH)
        val stripHeight = TARGET_STRIP_HEIGHT * sampleSize
        val overlap = STRIP_OVERLAP * sampleSize
        val rectangles = buildStripRectangles(decoder.width, decoder.height, stripHeight, overlap)
        val fragments = mutableListOf<OcrFragment>()

        rectangles.forEachIndexed { index, sourceRect ->
            val recognized = try {
                recognizeRegion(
                    decoder,
                    sourceRect,
                    sampleSize,
                    upscale = true,
                    allowEnhancedPass = true,
                )
            } catch (oom: OutOfMemoryError) {
                Runtime.getRuntime().gc()
                try {
                    recognizeRegion(
                        decoder,
                        sourceRect,
                        sampleSize = sampleSize * 2,
                        upscale = false,
                        allowEnhancedPass = false,
                    )
                } catch (retryOom: OutOfMemoryError) {
                    throw IllegalStateException("图片过大，本地识别内存不足，请确认原图或分段截图后重试", retryOom)
                }
            }
            fragments += recognized
            onProgress(OcrProgress(index + 1, rectangles.size))
        }
        return groupRows(fragments, decoder.height, decoder.width)
    }

    private suspend fun recognizeRegion(
        decoder: BitmapRegionDecoder,
        sourceRect: Rect,
        sampleSize: Int,
        upscale: Boolean,
        allowEnhancedPass: Boolean,
    ): List<OcrFragment> {
        val decoded = decoder.decodeRegion(
            sourceRect,
            BitmapFactory.Options().apply {
                inSampleSize = sampleSize.coerceAtLeast(1)
                inPreferredConfig = Bitmap.Config.RGB_565
                inDither = true
            },
        ) ?: return emptyList()
        var working: Bitmap? = null
        return try {
            working = if (upscale) upscaleSmallText(decoded) else decoded
            if (working !== decoded) decoded.recycle()
            val original = recognize(requireNotNull(working), sourceRect, variant = 0)
            buildList {
                addAll(original)
                if (
                    allowEnhancedPass &&
                    (requireNotNull(working).width >= PHOTO_WIDTH_THRESHOLD || needsEnhancedPass(original))
                ) {
                    val enhanced = enhanceForText(requireNotNull(working))
                    try {
                        addAll(recognize(enhanced, sourceRect, variant = 1))
                    } finally {
                        enhanced.recycle()
                    }
                }
            }
        } finally {
            working?.takeUnless(Bitmap::isRecycled)?.recycle()
            decoded.takeUnless(Bitmap::isRecycled)?.recycle()
        }
    }

    private suspend fun recognize(bitmap: Bitmap, sourceRect: Rect, variant: Int): List<OcrFragment> {
        val result = recognizer.process(InputImage.fromBitmap(bitmap, 0)).awaitResult()
        val sourcePerPixelX = sourceRect.width().toFloat() / bitmap.width.coerceAtLeast(1)
        val sourcePerPixelY = sourceRect.height().toFloat() / bitmap.height.coerceAtLeast(1)
        return fragmentsFrom(result, sourceRect, sourcePerPixelX, sourcePerPixelY, variant)
    }

    internal fun groupRows(
        fragments: List<OcrFragment>,
        imageHeight: Int,
        imageWidth: Int = fragments.maxOfOrNull { it.right } ?: 1,
    ): List<OcrCandidate> {
        if (fragments.isEmpty() || imageHeight <= 0 || imageWidth <= 0) return emptyList()
        val candidates = fragments.groupBy { it.variant }.values.flatMap { variantFragments ->
            val deduplicated = deduplicateFragments(variantFragments)
            val rows = mutableListOf<MutableList<OcrFragment>>()
            deduplicated.sortedWith(compareBy<OcrFragment> { it.centerY }.thenBy { it.left }).forEach { fragment ->
                val row = rows.lastOrNull()?.takeIf { existing ->
                    val center = existing.map { it.centerY }.average().toFloat()
                    val tolerance = maxOf(fragment.height, existing.maxOf { it.height }) * 0.62f
                    abs(center - fragment.centerY) <= maxOf(10f, tolerance)
                }
                if (row == null) rows += mutableListOf(fragment) else row += fragment
            }
            rows.mapNotNull { row ->
                val sorted = row.sortedBy { it.left }
                val text = sorted.joinToString(" ") { it.text.trim() }
                    .replace(WHITESPACE_REGEX, " ")
                    .trim()
                if (text.length < 2) return@mapNotNull null
                val confidences = row.map { it.confidence }.filter { it >= 0f }
                OcrCandidate(
                    text = text,
                    topFraction = (row.minOf { it.top }.toFloat() / imageHeight).coerceIn(0f, 1f),
                    bottomFraction = (row.maxOf { it.bottom }.toFloat() / imageHeight).coerceIn(0f, 1f),
                    confidence = if (confidences.isEmpty()) -1f else confidences.average().toFloat(),
                    leftFraction = (row.minOf { it.left }.toFloat() / imageWidth).coerceIn(0f, 1f),
                    rightFraction = (row.maxOf { it.right }.toFloat() / imageWidth).coerceIn(0f, 1f),
                    tokens = sorted.map { fragment ->
                        OcrToken(
                            text = fragment.text.trim(),
                            leftFraction = (fragment.left.toFloat() / imageWidth).coerceIn(0f, 1f),
                            rightFraction = (fragment.right.toFloat() / imageWidth).coerceIn(0f, 1f),
                            confidence = fragment.confidence,
                        )
                    },
                    sourceVariant = row.first().variant,
                )
            }
        }
        return mergeCandidateVariants(candidates)
    }

    private fun deduplicateFragments(fragments: List<OcrFragment>): List<OcrFragment> {
        val result = mutableListOf<Pair<OcrFragment, String>>()
        fragments.sortedByDescending { it.confidence }.forEach { fragment ->
            val normalized = normalizeForDedup(fragment.text)
            val duplicate = result.any { (existing, existingNormalized) ->
                existingNormalized == normalized &&
                    abs(existing.centerY - fragment.centerY) <= maxOf(existing.height, fragment.height) * 0.7f &&
                    abs(existing.left - fragment.left) <= maxOf(30, minOf(existing.width, fragment.width) / 3)
            }
            if (!duplicate) result += fragment to normalized
        }
        return result.map { it.first }
    }

    private fun mergeCandidateVariants(candidates: List<OcrCandidate>): List<OcrCandidate> {
        val variants = candidates.groupBy { it.sourceVariant }.toSortedMap()
        val result = variants.values.firstOrNull().orEmpty().toMutableList()
        variants.values.drop(1).flatten().sortedBy { it.topFraction }.forEach { candidate ->
            val matchIndex = result.indices
                .filter { index -> samePhysicalRow(result[index], candidate) }
                .minByOrNull { index ->
                    abs(
                        (result[index].topFraction + result[index].bottomFraction) / 2f -
                            (candidate.topFraction + candidate.bottomFraction) / 2f,
                    )
                }
            if (matchIndex == null) {
                result += candidate
            } else if (candidateQuality(candidate) > candidateQuality(result[matchIndex])) {
                result[matchIndex] = candidate
            }
        }
        return result.sortedBy { it.topFraction }
    }

    private fun samePhysicalRow(first: OcrCandidate, second: OcrCandidate): Boolean {
        val overlap = minOf(first.bottomFraction, second.bottomFraction) -
            maxOf(first.topFraction, second.topFraction)
        if (overlap <= 0f) return false
        val shorterHeight = minOf(
            first.bottomFraction - first.topFraction,
            second.bottomFraction - second.topFraction,
        ).coerceAtLeast(0.000001f)
        return overlap / shorterHeight >= MIN_VARIANT_ROW_OVERLAP
    }

    private fun candidateQuality(candidate: OcrCandidate): Float {
        val parsed = OcrLineParser.parse(candidate.text)
        val measurementBonus = if (OcrLineParser.isLikelyMeasurement(candidate.text, parsed)) 35f else 0f
        val dateBonus = if (candidate.text.contains(YEAR_REGEX)) 8f else 0f
        val readable = candidate.text.count { it.isLetterOrDigit() }.coerceAtMost(50).toFloat()
        val confidence = candidate.confidence.takeIf { it >= 0f }?.times(25f) ?: 0f
        return measurementBonus + dateBonus + readable + confidence
    }

    private fun fragmentsFrom(
        text: Text,
        sourceRect: Rect,
        sourcePerPixelX: Float,
        sourcePerPixelY: Float,
        variant: Int,
    ): List<OcrFragment> = text.textBlocks.flatMap { block -> block.lines }.flatMap { line ->
        val elements = line.elements.mapNotNull { element ->
            fragmentFromBounds(
                text = element.text,
                bounds = element.boundingBox,
                confidence = element.confidence,
                sourceRect = sourceRect,
                sourcePerPixelX = sourcePerPixelX,
                sourcePerPixelY = sourcePerPixelY,
                variant = variant,
            )
        }
        elements.ifEmpty {
            listOfNotNull(
                fragmentFromBounds(
                    text = line.text,
                    bounds = line.boundingBox,
                    confidence = line.confidence,
                    sourceRect = sourceRect,
                    sourcePerPixelX = sourcePerPixelX,
                    sourcePerPixelY = sourcePerPixelY,
                    variant = variant,
                ),
            )
        }
    }

    private fun fragmentFromBounds(
        text: String,
        bounds: Rect?,
        confidence: Float,
        sourceRect: Rect,
        sourcePerPixelX: Float,
        sourcePerPixelY: Float,
        variant: Int,
    ): OcrFragment? {
        bounds ?: return null
        val normalized = text.replace(WHITESPACE_REGEX, " ").trim()
        if (normalized.isEmpty()) return null
        return OcrFragment(
            text = normalized,
            left = sourceRect.left + (bounds.left * sourcePerPixelX).toInt(),
            top = sourceRect.top + (bounds.top * sourcePerPixelY).toInt(),
            right = sourceRect.left + (bounds.right * sourcePerPixelX).toInt(),
            bottom = sourceRect.top + (bounds.bottom * sourcePerPixelY).toInt(),
            confidence = confidence,
            variant = variant,
        )
    }

    private fun upscaleSmallText(bitmap: Bitmap): Bitmap {
        if (bitmap.width >= MIN_OCR_WIDTH) return bitmap
        val scale = (MIN_OCR_WIDTH.toFloat() / bitmap.width).coerceAtMost(MAX_UPSCALE)
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt(),
            (bitmap.height * scale).toInt(),
            true,
        )
    }

    private fun enhanceForText(source: Bitmap): Bitmap {
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.RGB_565)
        val grayscale = ColorMatrix().apply { setSaturation(0f) }
        val contrast = 1.35f
        val offset = 128f * (1f - contrast)
        val contrastMatrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, offset,
                0f, contrast, 0f, 0f, offset,
                0f, 0f, contrast, 0f, offset,
                0f, 0f, 0f, 1f, 0f,
            ),
        ).apply { postConcat(grayscale) }
        Canvas(output).drawBitmap(
            source,
            0f,
            0f,
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(contrastMatrix)
            },
        )
        return output
    }

    private fun needsEnhancedPass(fragments: List<OcrFragment>): Boolean =
        fragments.size < 3 || fragments.sumOf { row -> row.text.count(Char::isDigit) } < 2

    private fun sampleSizeForWidth(width: Int, maxWidth: Int): Int {
        var sample = 1
        while (width / sample > maxWidth) sample *= 2
        return sample
    }

    private fun buildStripRectangles(width: Int, height: Int, stripHeight: Int, overlap: Int): List<Rect> {
        if (height <= stripHeight) return listOf(Rect(0, 0, width, height))
        val result = mutableListOf<Rect>()
        var top = 0
        while (top < height) {
            val remaining = height - top
            val bottom = if (remaining <= stripHeight + overlap) height else top + stripHeight
            result += Rect(0, top, width, bottom)
            if (bottom == height) break
            top = (bottom - overlap).coerceAtLeast(top + 1)
        }
        return result
    }

    private fun normalizeForDedup(text: String): String =
        text.lowercase().replace(DEDUP_SEPARATOR_REGEX, "")

    companion object {
        private const val MAX_DECODED_WIDTH = 1_800
        private const val MIN_OCR_WIDTH = 1_360
        private const val PHOTO_WIDTH_THRESHOLD = 1_400
        private const val MAX_UPSCALE = 1.6f
        private const val TARGET_STRIP_HEIGHT = 900
        private const val STRIP_OVERLAP = 120
        private const val MIN_VARIANT_ROW_OVERLAP = 0.55f
        private val DEDUP_SEPARATOR_REGEX = Regex("[\\s|丨¦]")
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val YEAR_REGEX = Regex("(?:19|20)\\d{2}")
    }
}

data class OcrFragment(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val confidence: Float = -1f,
    val variant: Int = 0,
) {
    val centerY: Float get() = (top + bottom) / 2f
    val height: Int get() = (bottom - top).coerceAtLeast(1)
    val width: Int get() = (right - left).coerceAtLeast(1)
}

private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { result -> continuation.resume(result) }
    addOnFailureListener { error -> continuation.resumeWithException(error) }
    addOnCanceledListener { continuation.cancel() }
}
