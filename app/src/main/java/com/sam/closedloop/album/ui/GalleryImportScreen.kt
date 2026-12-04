package com.sam.closedloop.album.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sam.closedloop.album.data.GalleryAlbum
import com.sam.closedloop.album.data.GalleryImage
import com.sam.closedloop.album.data.RecordsRepository

@Composable
fun GalleryImportScreen(
    repository: RecordsRepository,
    onBack: () -> Unit,
    onContinue: (List<GalleryImage>) -> Unit,
) {
    var albums by remember { mutableStateOf<List<GalleryAlbum>?>(null) }
    var currentAlbum by remember { mutableStateOf<GalleryAlbum?>(null) }
    var images by remember { mutableStateOf<List<GalleryImage>?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var selectedByUri by remember { mutableStateOf<Map<String, GalleryImage>>(emptyMap()) }

    LaunchedEffect(repository) {
        runCatching { repository.loadGalleryAlbums() }
            .onSuccess { albums = it }
            .onFailure { loadError = it.message ?: "无法读取相册集" }
    }
    LaunchedEffect(currentAlbum?.bucketId) {
        val album = currentAlbum ?: return@LaunchedEffect
        images = null
        loadError = null
        runCatching { repository.loadGalleryImages(album.bucketId) }
            .onSuccess { images = it }
            .onFailure { loadError = it.message ?: "无法读取该相册" }
    }

    fun returnToAlbums() {
        currentAlbum = null
        images = null
        loadError = null
    }

    BackHandler(enabled = currentAlbum != null) { returnToAlbums() }

    val albumImages = images.orEmpty()
    val selectedCount = selectedByUri.size
    val everyImageSelected = albumImages.isNotEmpty() && albumImages.all { it.uri.toString() in selectedByUri }
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            ScreenTopBar(
                title = currentAlbum?.name ?: if (selectedCount == 0) "选择相册" else "选择相册 · 已选 $selectedCount",
                onBack = if (currentAlbum == null) onBack else ::returnToAlbums,
            ) {
                if (currentAlbum != null && albumImages.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            selectedByUri = toggleAlbumSelection(selectedByUri, albumImages) { it.uri.toString() }
                        },
                    ) { Text(if (everyImageSelected) "取消全选" else "全选") }
                }
            }
        },
        bottomBar = {
            if (selectedCount > 0) {
                Surface(shadowElevation = 8.dp) {
                    Button(
                        onClick = { onContinue(selectedByUri.values.toList()) },
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    ) { Text("整理这 $selectedCount 张") }
                }
            }
        },
    ) { padding ->
        when {
            loadError != null -> ErrorState(loadError.orEmpty(), Modifier.padding(padding))
            currentAlbum == null && albums == null -> LoadingState(Modifier.padding(padding))
            currentAlbum != null && images == null -> LoadingState(Modifier.padding(padding))
            currentAlbum == null -> AlbumGrid(
                albums = albums.orEmpty(),
                onChoose = { currentAlbum = it },
                modifier = Modifier.padding(padding),
            )
            else -> ImageGrid(
                images = albumImages,
                isSelected = { image ->
                    image.uri.toString() in selectedByUri
                },
                onToggle = { image ->
                    val key = image.uri.toString()
                    selectedByUri = if (key in selectedByUri) selectedByUri - key else selectedByUri + (key to image)
                },
                modifier = Modifier.padding(padding),
            )
        }
    }
}

@Composable
private fun AlbumGrid(
    albums: List<GalleryAlbum>,
    onChoose: (GalleryAlbum) -> Unit,
    modifier: Modifier,
) {
    if (albums.isEmpty()) {
        ErrorState("当前授权范围内没有相册", modifier)
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(albums, key = { it.bucketId }) { album ->
            Card(
                onClick = { onChoose(album) },
                modifier = Modifier.fillMaxWidth(),
                colors = androidx.compose.material3.CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
                elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 2.dp),
            ) {
                GalleryThumbnail(
                    album.coverUri,
                    Modifier.fillMaxWidth().aspectRatio(1.35f),
                    contentScale = ContentScale.Crop,
                )
                Column(Modifier.padding(10.dp)) {
                    Text(album.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${album.imageCount} 张", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun ImageGrid(
    images: List<GalleryImage>,
    isSelected: (GalleryImage) -> Boolean,
    onToggle: (GalleryImage) -> Unit,
    modifier: Modifier,
) {
    if (images.isEmpty()) {
        ErrorState("这个相册中没有图片", modifier)
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(112.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(images, key = { it.uri.toString() }) { image ->
            val checked = isSelected(image)
            Box(Modifier.fillMaxWidth().clickable { onToggle(image) }) {
                GalleryThumbnail(
                    image.uri,
                    Modifier.fillMaxWidth().aspectRatio(1f),
                    contentScale = ContentScale.Crop,
                )
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(28.dp)
                        .background(
                            if (checked) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.48f),
                            MaterialTheme.shapes.small,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (checked) "✓" else "", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun LoadingState(modifier: Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
private fun ErrorState(message: String, modifier: Modifier) {
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, color = MaterialTheme.colorScheme.error)
        Text("请返回后重试。", modifier = Modifier.padding(top = 8.dp))
    }
}

/** Toggle only the opened album; keep selections from other albums. No system-picker item cap. */
internal fun <T> toggleAlbumSelection(selected: Map<String, T>, images: List<T>, key: (T) -> String): Map<String, T> {
    val current = images.associateBy(key)
    return if (current.isNotEmpty() && current.keys.all(selected::containsKey)) {
        selected.filterKeys { it !in current }
    } else selected + current
}
