package com.sam.closedloop.album.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.sam.closedloop.album.ocr.OcrCandidateCache
import com.sam.closedloop.album.ocr.ReportPreviewPlanner
import com.sam.closedloop.album.util.DateSuggestion
import com.sam.closedloop.album.util.ImageLoader
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenTopBar(title: String, onBack: (() -> Unit)? = null, actions: @Composable () -> Unit = {}) {
    TopAppBar(
        windowInsets = WindowInsets(0, 0, 0, 0),
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) { Text("‹", style = MaterialTheme.typography.headlineMedium) }
            }
        },
        actions = { actions() },
    )
}

@Composable
fun EditableDropdownField(
    value: String,
    onValueChange: (String) -> Unit,
    options: List<String>,
    label: String,
    modifier: Modifier = Modifier,
    onOptionSelected: (String) -> Unit = onValueChange,
) {
    var expanded by remember { mutableStateOf(false) }
    val available = options.map(String::trim).filter(String::isNotBlank).distinct()
    Box(modifier) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            singleLine = true,
            trailingIcon = {
                IconButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "⌃" else "⌄", style = MaterialTheme.typography.titleMedium)
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.fillMaxWidth(0.88f).heightIn(max = 280.dp),
        ) {
            if (available.isEmpty()) {
                DropdownMenuItem(
                    text = { Text("暂无已有选项，可直接输入") },
                    onClick = { expanded = false },
                    enabled = false,
                )
            } else {
                available.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option) },
                        onClick = {
                            expanded = false
                            onOptionSelected(option)
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun ReportThumbnail(
    file: File,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    ocrFile: File? = null,
    maxHeightToWidthRatio: Float? = null,
    maxDimension: Int = 640,
) {
    val cropToSquare = contentScale == ContentScale.Crop
    val previewRevision = ocrFile?.lastModified() ?: 0L
    val cacheKey = remember(
        file.absolutePath,
        file.lastModified(),
        file.length(),
        previewRevision,
        cropToSquare,
        maxHeightToWidthRatio,
        maxDimension,
    ) {
        ImageLoader.reportThumbnailCacheKey(
            file = file,
            maxDimension = maxDimension,
            cropToSquare = cropToSquare,
            maxHeightToWidthRatio = maxHeightToWidthRatio,
            previewRevision = previewRevision,
        )
    }
    val cachedBitmap = remember(cacheKey) { ImageLoader.cachedThumbnail(cacheKey) }
    val cachedAspectRatio = remember(cacheKey) { ImageLoader.cachedThumbnailAspectRatio(cacheKey) }
    val bitmap by produceState<Bitmap?>(
        cachedBitmap,
        cacheKey,
    ) {
        value = runCatching {
            val hint = ocrFile
                ?.takeIf(File::isFile)
                ?.let(OcrCandidateCache::read)
                ?.let(ReportPreviewPlanner::plan)
            ImageLoader.thumbnail(
                file,
                maxDimension = maxDimension,
                cropToSquare = cropToSquare,
                reportPreviewHint = hint,
                maxHeightToWidthRatio = maxHeightToWidthRatio,
                cacheKey = cacheKey,
            )
        }.getOrNull()
    }
    val sourceAspect = bitmap?.let { it.width.toFloat() / it.height.coerceAtLeast(1) } ?: cachedAspectRatio
    val minimumAspect = maxHeightToWidthRatio?.takeIf { it > 0f }?.let { 1f / it }
    val displayAspect = sourceAspect?.let { aspect ->
        minimumAspect?.let { minimum -> aspect.coerceAtLeast(minimum) } ?: aspect
    } ?: 0.75f
    Box(
        modifier = modifier
            .aspectRatio(displayAspect)
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = "检查报告缩略图",
                contentScale = if (minimumAspect != null && sourceAspect != null && sourceAspect < minimumAspect) {
                    ContentScale.Crop
                } else {
                    contentScale
                },
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
fun GalleryThumbnail(
    uri: Uri,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
) {
    val context = LocalContext.current
    val cropToSquare = contentScale == ContentScale.Crop
    val bitmap by produceState<Bitmap?>(null, uri, cropToSquare) {
        value = runCatching {
            ImageLoader.galleryThumbnail(context, uri, cropToSquare)
        }.getOrNull()
    }
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap == null) {
            CircularProgressIndicator(modifier = Modifier.padding(16.dp))
        } else {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = "相册图片",
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
fun ReportLinePreview(file: File, topFraction: Float, bottomFraction: Float, modifier: Modifier = Modifier) {
    val bitmap by produceState<Bitmap?>(null, file.absolutePath, topFraction, bottomFraction) {
        value = ImageLoader.linePreview(file, topFraction, bottomFraction)
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 80.dp, max = 180.dp)
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap == null) {
            CircularProgressIndicator()
        } else {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = "所选原图局部",
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ZoomableReport(file: File, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = false
                settings.allowContentAccess = false
                settings.allowFileAccess = true
                settings.cacheMode = WebSettings.LOAD_NO_CACHE
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                isVerticalScrollBarEnabled = true
                isHorizontalScrollBarEnabled = true
            }
        },
        update = { webView ->
            val url = Uri.fromFile(file).toString()
            if (webView.url != url) webView.loadUrl(url)
        },
        onRelease = { it.destroy() },
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ZoomableUriReport(uri: Uri, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = false
                settings.allowContentAccess = true
                settings.allowFileAccess = false
                settings.cacheMode = WebSettings.LOAD_NO_CACHE
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                isVerticalScrollBarEnabled = true
                isHorizontalScrollBarEnabled = true
            }
        },
        update = { webView ->
            val url = uri.toString()
            if (webView.url != url) webView.loadUrl(url)
        },
        onRelease = { it.destroy() },
    )
}

@Composable
fun DateInput(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val valid = DateSuggestion.isValid(value)
    OutlinedTextField(
        value = value,
        onValueChange = { if (it.length <= 10) onValueChange(it) },
        label = { Text("检查日期") },
        supportingText = { if (!valid) Text("请按 2026-08-15 格式填写真实检查日期") },
        isError = !valid,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

fun displayDate(isoDate: String): String {
    val parts = isoDate.split('-')
    return if (parts.size == 3) "${parts[0]}年${parts[1]}月${parts[2]}日" else isoDate
}

@Composable
fun InfoStrip(title: String, body: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp))
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text("i", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Column {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}
