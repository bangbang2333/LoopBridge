package com.sam.closedloop.album.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.sam.closedloop.album.data.RecordsRepository
import com.sam.closedloop.album.data.ReportRecord
import com.sam.closedloop.album.util.ImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Fixed list geometry; resolving files and decoding thumbnails never run on the UI thread. */
@Composable
fun AlbumListThumbnail(repository: RecordsRepository, report: ReportRecord, modifier: Modifier = Modifier, maxDimension: Int = 768) {
    val cacheKey = remember(report.id, report.contentHash, report.imageFileName, maxDimension) {
        "album-day|${report.id}|${report.contentHash}|${report.imageFileName}|$maxDimension"
    }
    val cached = remember(cacheKey) { ImageLoader.cachedThumbnail(cacheKey) }
    val bitmap by produceState<Bitmap?>(cached, cacheKey) {
        if (value == null) value = withContext(Dispatchers.IO) {
            ImageLoader.cachedThumbnail(cacheKey) ?: runCatching {
                ImageLoader.thumbnail(repository.reportFile(report), maxDimension = maxDimension, cacheKey = cacheKey)
            }.getOrNull()
        }
    }
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(Color.White), contentAlignment = Alignment.Center) {
        bitmap?.let {
            Image(it.asImageBitmap(), "检查单原图缩略图", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
    }
}
