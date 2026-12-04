package com.sam.closedloop.album.data

import android.content.Context
import java.io.File

/** Report originals, OCR indexes and pending imports belong only to this local feature. */
object AlbumStorage {
    fun directory(context: Context): File = File(context.filesDir, "diabetes_album").apply { mkdirs() }
}
