package com.sam.closedloop.inventory

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import java.util.UUID

object InventoryImages {
    fun temporaryFile(context: Context): File =
        File(context.cacheDir, "inventory").apply { mkdirs() }.let { File(it, "${UUID.randomUUID()}.jpg") }

    /** Decode bounded pixels and honor camera EXIF, including mirrored orientations. */
    fun decode(file: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "图片无法读取" }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
        val bitmap = requireNotNull(BitmapFactory.decodeFile(file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample }))
        val orientation = runCatching { ExifInterface(file.absolutePath)
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }.getOrDefault(1)
        val matrix = Matrix().apply {
            when (orientation) {
                2 -> setScale(-1f, 1f)
                3 -> setRotate(180f)
                4 -> { setRotate(180f); postScale(-1f, 1f) }
                5 -> { setRotate(90f); postScale(-1f, 1f) }
                6 -> setRotate(90f)
                7 -> { setRotate(-90f); postScale(-1f, 1f) }
                8 -> setRotate(-90f)
            }
        }
        return if (matrix.isIdentity) bitmap else Bitmap.createBitmap(bitmap, 0, 0,
            bitmap.width, bitmap.height, matrix, true).also { if (it !== bitmap) bitmap.recycle() }
    }

    fun copySelection(context: Context, uri: Uri): File {
        val file = temporaryFile(context)
        try {
            requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= 32L * 1024 * 1024) { "请选择小于 32 MB 的图片" }
                        output.write(buffer, 0, count)
                    }
                }
            }
            return file
        } catch (error: Throwable) { file.delete(); throw error }
    }

    fun crop(context: Context, bitmap: Bitmap, zoom: Float, horizontal: Float, vertical: Float): File {
        val side = (minOf(bitmap.width, bitmap.height) / zoom).toInt().coerceAtLeast(1)
        val left = ((bitmap.width - side) * horizontal).toInt().coerceIn(0, bitmap.width - side)
        val top = ((bitmap.height - side) * vertical).toInt().coerceIn(0, bitmap.height - side)
        val cropped = Bitmap.createBitmap(bitmap, left, top, side, side)
        val resized = Bitmap.createScaledBitmap(cropped, 512, 512, true)
        val file = temporaryFile(context)
        try {
            file.outputStream().use { check(resized.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            return file
        } catch (error: Throwable) { file.delete(); throw error }
        finally {
            if (resized !== cropped && resized !== bitmap) resized.recycle()
            if (cropped !== bitmap) cropped.recycle()
        }
    }
}
