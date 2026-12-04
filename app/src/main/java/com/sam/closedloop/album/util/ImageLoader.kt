package com.sam.closedloop.album.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

/** Bounded bitmap decoding shared by OCR-adjacent screens. */
object ImageLoader {
    private const val DEFAULT_URI_THUMBNAIL = 480
    private const val RETRY_URI_THUMBNAIL = 240
    private const val MIN_THUMBNAIL_CACHE_BYTES = 16L * 1024L * 1024L
    private const val MAX_THUMBNAIL_CACHE_BYTES = 64L * 1024L * 1024L
    private const val MAX_ASPECT_CACHE_ENTRIES = 512
    private val decodeLimiter = Semaphore(2)
    private val thumbnailCacheLock = Any()
    private val thumbnailCache = LinkedHashMap<String, Bitmap>(32, 0.75f, true)
    private val thumbnailAspectCache = LinkedHashMap<String, Float>(64, 0.75f, true)
    private var thumbnailCacheBytes = 0L
    private val thumbnailCacheLimitBytes = (Runtime.getRuntime().maxMemory() / 6L)
        .coerceIn(MIN_THUMBNAIL_CACHE_BYTES, MAX_THUMBNAIL_CACHE_BYTES)

    internal fun reportThumbnailCacheKey(
        file: File,
        maxDimension: Int,
        cropToSquare: Boolean,
        maxHeightToWidthRatio: Float?,
        previewRevision: Long,
    ): String = buildString {
        append(file.absolutePath)
        append('|').append(file.lastModified())
        append('|').append(file.length())
        append('|').append(maxDimension)
        append('|').append(cropToSquare)
        append('|').append(maxHeightToWidthRatio?.toBits() ?: 0)
        append('|').append(previewRevision)
    }

    fun cachedThumbnail(cacheKey: String): Bitmap? = synchronized(thumbnailCacheLock) {
        thumbnailCache[cacheKey]?.takeUnless(Bitmap::isRecycled)
    }

    fun cachedThumbnailAspectRatio(cacheKey: String): Float? = synchronized(thumbnailCacheLock) {
        thumbnailCache[cacheKey]
            ?.takeUnless(Bitmap::isRecycled)
            ?.let { it.width.toFloat() / it.height.coerceAtLeast(1) }
            ?: thumbnailAspectCache[cacheKey]
    }

    suspend fun thumbnail(
        file: File,
        maxDimension: Int = 640,
        cropToSquare: Boolean = false,
        reportPreviewHint: ReportPreviewHint? = null,
        maxHeightToWidthRatio: Float? = null,
        cacheKey: String? = null,
    ): Bitmap? {
        cacheKey?.let(::cachedThumbnail)?.let { return it }
        return withContext(Dispatchers.IO) {
            decodeLimiter.withPermit {
                // Multiple cards can briefly request the same image during staggered-grid
                // remeasurement. Re-check after waiting for the decoder permit.
                cacheKey?.let(::cachedThumbnail)?.let { return@withPermit it }
                decodeFileThumbnail(
                file,
                maxDimension,
                cropToSquare,
                reportPreviewHint,
                maxHeightToWidthRatio,
                )?.also { bitmap ->
                    if (cacheKey != null) cacheThumbnail(cacheKey, bitmap)
                }
            }
        }
    }

    suspend fun galleryThumbnail(
        context: Context,
        uri: Uri,
        cropToSquare: Boolean,
    ): Bitmap? = withContext(Dispatchers.IO) {
        decodeLimiter.withPermit {
            try {
                decodeGalleryThumbnail(context, uri, DEFAULT_URI_THUMBNAIL, cropToSquare)
            } catch (_: OutOfMemoryError) {
                Runtime.getRuntime().gc()
                runCatching {
                    decodeGalleryThumbnail(context, uri, RETRY_URI_THUMBNAIL, cropToSquare)
                }.getOrNull()
            }
        }
    }

    suspend fun linePreview(
        file: File,
        topFraction: Float,
        bottomFraction: Float,
        maxWidth: Int = 1_200,
    ): Bitmap? = withContext(Dispatchers.IO) {
        decodeLimiter.withPermit { decodeLinePreview(file, topFraction, bottomFraction, maxWidth) }
    }

    internal fun sampleSizeForBounds(width: Int, height: Int, maxDimension: Int): Int {
        if (width <= 0 || height <= 0 || maxDimension <= 0) return 1
        var sample = 1
        while (maxOf(width, height) / sample > maxDimension) sample *= 2
        return sample
    }

    private fun decodeFileThumbnail(
        file: File,
        maxDimension: Int,
        cropToSquare: Boolean,
        reportPreviewHint: ReportPreviewHint?,
        maxHeightToWidthRatio: Float?,
    ): Bitmap? =
        try {
            decodeFileThumbnailOnce(
                file,
                maxDimension,
                cropToSquare,
                reportPreviewHint,
                maxHeightToWidthRatio,
            )
        } catch (_: OutOfMemoryError) {
            Runtime.getRuntime().gc()
            runCatching {
                decodeFileThumbnailOnce(
                    file,
                    (maxDimension / 2).coerceAtLeast(160),
                    cropToSquare,
                    reportPreviewHint,
                    maxHeightToWidthRatio,
                )
            }.getOrNull()
        }

    private fun decodeFileThumbnailOnce(
        file: File,
        maxDimension: Int,
        cropToSquare: Boolean,
        reportPreviewHint: ReportPreviewHint?,
        maxHeightToWidthRatio: Float?,
    ): Bitmap? {
        val decoder = BitmapRegionDecoder.newInstance(file.absolutePath, false)
        return try {
            when {
                cropToSquare -> decodeReportPreview(decoder, maxDimension, reportPreviewHint)
                maxHeightToWidthRatio != null &&
                    decoder.height > decoder.width * maxHeightToWidthRatio -> {
                    val cappedHeight = (decoder.width * maxHeightToWidthRatio).toInt()
                        .coerceIn(1, decoder.height)
                    decodeRegion(decoder, Rect(0, 0, decoder.width, cappedHeight), maxDimension)
                }
                else -> decodeRegion(decoder, Rect(0, 0, decoder.width, decoder.height), maxDimension)
            }
        } finally {
            decoder.recycle()
        }
    }

    private fun decodeGalleryThumbnail(
        context: Context,
        uri: Uri,
        maxDimension: Int,
        cropToSquare: Boolean,
    ): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return context.contentResolver.loadThumbnail(uri, Size(maxDimension, maxDimension), null)
        }
        return context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
            val decoder = BitmapRegionDecoder.newInstance(descriptor.fileDescriptor, false)
            try {
                decodeRegion(decoder, sourceRegion(decoder.width, decoder.height, cropToSquare), maxDimension)
            } finally {
                decoder.recycle()
            }
        }
    }

    private fun sourceRegion(width: Int, height: Int, cropToSquare: Boolean): Rect {
        if (!cropToSquare) return Rect(0, 0, width, height)
        val side = minOf(width, height)
        val left = ((width - side) / 2).coerceAtLeast(0)
        val top = if (height >= width) 0 else ((height - side) / 2).coerceAtLeast(0)
        return Rect(left, top, left + side, top + side)
    }

    /**
     * Display-only 3:4 cover. OCR supplies only safe document boundaries: the first report heading
     * and the first disclaimer/warning band. The original image is never modified.
     */
    internal fun reportPreviewBounds(
        width: Int,
        height: Int,
        hint: ReportPreviewHint? = null,
    ): CropBounds {
        val safeWidth = width.coerceAtLeast(1)
        val safeHeight = height.coerceAtLeast(1)
        val top = ((hint?.contentTopFraction ?: 0f).coerceIn(0f, 0.45f) * safeHeight)
            .toInt()
            .coerceIn(0, safeHeight - 1)
        val hintedBottom = ((hint?.contentBottomFraction ?: 1f).coerceIn(0.1f, 1f) * safeHeight)
            .toInt()
            .coerceIn(top + 1, safeHeight)
        // The warning/disclaimer is a hard visual boundary. Extending through it makes short
        // reports show the warning plus a large empty area, which is worse than lateral cover
        // cropping in an album thumbnail.
        val bottom = hintedBottom
        val availableHeight = bottom - top
        val fullWidthPreviewHeight = (safeWidth * 4 / 3).coerceAtLeast(1)
        if (availableHeight >= fullWidthPreviewHeight) {
            return CropBounds(0, top, safeWidth, top + fullWidthPreviewHeight)
        }
        val previewWidth = (availableHeight * 3 / 4).coerceIn(1, safeWidth)
        // A short report has to lose some width to fill a portrait tile. Anchor it to the left so
        // the hospital and project labels remain identifiable instead of clipping their prefix.
        val left = if (hintedBottom < safeHeight) 0 else (safeWidth - previewWidth) / 2
        return CropBounds(left, top, left + previewWidth, bottom)
    }

    private fun decodeReportPreview(
        decoder: BitmapRegionDecoder,
        maxDimension: Int,
        hint: ReportPreviewHint?,
    ): Bitmap? = decodeRegion(
        decoder,
        reportPreviewBounds(decoder.width, decoder.height, hint).toRect(),
        maxDimension,
    )

    private fun decodeRegion(decoder: BitmapRegionDecoder, region: Rect, maxDimension: Int): Bitmap? =
        decoder.decodeRegion(
            region,
            BitmapFactory.Options().apply {
                inSampleSize = sampleSizeForBounds(region.width(), region.height(), maxDimension)
                inPreferredConfig = Bitmap.Config.RGB_565
                inDither = true
            },
        )

    private fun decodeLinePreview(
        file: File,
        topFraction: Float,
        bottomFraction: Float,
        maxWidth: Int,
    ): Bitmap? {
        val decoder = BitmapRegionDecoder.newInstance(file.absolutePath, false)
        return try {
            val center = ((topFraction + bottomFraction) / 2f * decoder.height).toInt()
            val lineHeight = ((bottomFraction - topFraction) * decoder.height).toInt().coerceAtLeast(40)
            val padding = lineHeight * 2
            val top = (center - lineHeight / 2 - padding).coerceAtLeast(0)
            val bottom = (center + lineHeight / 2 + padding).coerceAtMost(decoder.height)
            decodeRegion(decoder, Rect(0, top, decoder.width, bottom), maxWidth)
        } catch (_: OutOfMemoryError) {
            null
        } finally {
            decoder.recycle()
        }
    }

    private fun cacheThumbnail(cacheKey: String, bitmap: Bitmap) = synchronized(thumbnailCacheLock) {
        val previous = thumbnailCache.put(cacheKey, bitmap)
        if (previous !== bitmap) {
            thumbnailCacheBytes -= previous?.allocationByteCount?.toLong() ?: 0L
            thumbnailCacheBytes += bitmap.allocationByteCount.toLong()
        }
        thumbnailAspectCache[cacheKey] = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)
        while (thumbnailAspectCache.size > MAX_ASPECT_CACHE_ENTRIES) {
            thumbnailAspectCache.entries.iterator().run {
                next()
                remove()
            }
        }
        while (thumbnailCacheBytes > thumbnailCacheLimitBytes && thumbnailCache.size > 1) {
            val iterator = thumbnailCache.entries.iterator()
            val evicted = iterator.next().value
            iterator.remove()
            thumbnailCacheBytes -= evicted.allocationByteCount.toLong()
            // Never recycle here: Compose's render thread may still be drawing an evicted bitmap.
            // Once both the cache and its card release it, the runtime can reclaim it safely.
        }
    }
}

internal data class CropBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    fun toRect() = Rect(left, top, right, bottom)
}

data class ReportPreviewHint(
    val contentTopFraction: Float = 0f,
    val contentBottomFraction: Float = 1f,
)
