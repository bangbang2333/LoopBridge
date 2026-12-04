@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.sam.closedloop.album.ui

import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import android.Manifest
import android.content.Intent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import kotlinx.coroutines.launch
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sam.closedloop.R
import com.sam.closedloop.album.data.*
import com.sam.closedloop.album.importing.ImportSessionManager

@Composable
fun AlbumScreen(repository: RecordsRepository, imports: ImportSessionManager) {
    val context = LocalContext.current
    val layoutPreferences = remember(context) {
        context.getSharedPreferences("album_layout", Context.MODE_PRIVATE)
    }
    val state by repository.displayState.collectAsStateWithLifecycle()
    val loadIssue by repository.dataLoadIssue.collectAsStateWithLifecycle()
    var route by rememberSaveable { mutableStateOf(if (imports.state.value.isActive) "import" else "home") }
    var reportId by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf("") }
    var detailIds by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var comparisonIds by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var showGrid by rememberSaveable { mutableStateOf(layoutPreferences.getBoolean("show_grid", false)) }
    val albumListState = rememberLazyListState()
    LaunchedEffect(group, query, showGrid) { albumListState.scrollToItem(0) }
    var dismissedIssue by rememberSaveable { mutableStateOf(false) }
    var showPhotoPermissionHelp by remember { mutableStateOf(false) }
    val photoPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasAlbumPhotoAccess(context)) route = "gallery" else showPhotoPermissionHelp = true
    }
    BackHandler(enabled = route != "home" && route != "import") { route = "home" }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when (route) {
            "detail" -> ReportDetailScreen(repository, reportId,
                onBack = { route = "home" }, onReportChanged = { reportId = it }, reportIds = detailIds.takeIf { it.isNotEmpty() })
            "gallery" -> GalleryImportScreen(repository, onBack = { route = "home" }, onContinue = { selected ->
                imports.start(repository.prepareImages(selected.map { it.uri }))
                route = "import"
            })
            "import" -> ImportReviewScreen(repository, imports,
                onBack = { imports.discard(); route = "home" },
                onDone = { imports.finish(); route = "home" })
            "compare" -> AlbumComparisonScreen(repository, group, comparisonIds, onBack = { route = "home" })
            "settings" -> SettingsScreen(repository, onBack = { route = "home" })
            else -> AlbumHome(repository, state, albumListState, query, { query = it }, group, { group = it },
                showGrid = showGrid, onLayoutChange = { grid ->
                    showGrid = grid
                    layoutPreferences.edit().putBoolean("show_grid", grid).apply()
                },
                onImport = {
                    if (hasAlbumPhotoAccess(context)) route = "gallery"
                    else photoPermission.launch(albumPhotoPermissions())
                },
                onReport = {
                    reportId = it
                    detailIds = ArrayList(AlbumPresentation.filter(state.reports, state, query, group).map { report -> report.id })
                    route = "detail"
                },
                onCompare = { ids -> comparisonIds = ArrayList(ids); route = "compare" },
                onSettings = { route = "settings" })
        }
    }
    if (showPhotoPermissionHelp) AlertDialog(
        onDismissRequest = { showPhotoPermissionHelp = false },
        title = { Text("需要照片访问权限") },
        text = { Text("允许访问照片后，即可按相册浏览、多选和全选。") },
        confirmButton = { TextButton(onClick = {
            showPhotoPermissionHelp = false
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
        }) { Text("前往设置") } },
        dismissButton = { TextButton(onClick = { showPhotoPermissionHelp = false }) { Text("取消") } },
    )
    if (loadIssue != null && !dismissedIssue) AlertDialog(
        onDismissRequest = { dismissedIssue = true },
        title = { Text("检查单资料暂时无法读取") },
        text = { Text("原有资料已保留，没有按空相册覆盖。可前往相册管理，从备份恢复。") },
        confirmButton = { TextButton(onClick = { dismissedIssue = true; route = "settings" }) { Text("相册管理") } },
        dismissButton = { TextButton(onClick = { dismissedIssue = true }) { Text("稍后") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AlbumHome(
    repository: RecordsRepository,
    state: VaultState,
    listState: LazyListState,
    query: String,
    onQuery: (String) -> Unit,
    group: String,
    onGroup: (String) -> Unit,
    showGrid: Boolean,
    onLayoutChange: (Boolean) -> Unit,
    onImport: () -> Unit,
    onReport: (String) -> Unit,
    onCompare: (List<String>) -> Unit,
    onSettings: () -> Unit,
) {
    val reports = state.reports
    val filtered = remember(reports, state, query, group) { AlbumPresentation.filter(reports, state, query, group) }
    val days = remember(filtered) { AlbumOrganization.sections(filtered) }
    val rowsByDay = remember(days, showGrid) { days.associate { it.key to it.reports.chunked(if (showGrid) 2 else 1) } }
    val categoriesById = remember(state.categories) { state.categories.associateBy { it.id } }
    val assignmentsByReport = remember(state.categoryAssignments) { state.categoryAssignments.groupBy { it.reportId } }
    val groups = ProjectTaxonomy.groupNames()
    var deleting by rememberSaveable { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<ReportRecord?>(null) }
    var deleteBusy by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    BackHandler(enabled = deleting) { deleting = false }
    if (pendingDelete != null) AlertDialog(
        onDismissRequest = { if (!deleteBusy) pendingDelete = null },
        title = { Text("删除这张检查单？") },
        text = { Text("删除本应用保存的检查单，不会删除手机相册里的照片。") },
        confirmButton = { TextButton(enabled = !deleteBusy, onClick = {
            val target = pendingDelete ?: return@TextButton
            deleteBusy = true
            scope.launch {
                try {
                    repository.deleteReport(target.id)
                    pendingDelete = null
                } catch (_: Exception) {
                    deleteError = "删除失败，请重试"
                    pendingDelete = null
                } finally { deleteBusy = false }
            }
        }) { Text(if (deleteBusy) "正在删除" else "删除", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(enabled = !deleteBusy, onClick = { pendingDelete = null }) { Text("取消") } },
    )
    if (deleteError != null) AlertDialog(onDismissRequest = { deleteError = null },
        text = { Text(deleteError.orEmpty()) },
        confirmButton = { TextButton(onClick = { deleteError = null }) { Text("知道了") } })
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("检查单", fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text("本机保存", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (deleting) TextButton(onClick = { deleting = false }) { Text("完成") }
            else OutlinedButton(onClick = onSettings, contentPadding = PaddingValues(horizontal = 11.dp, vertical = 0.dp),
                shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .5f)),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = .35f)),
                modifier = Modifier.height(36.dp)) {
                Icon(painterResource(R.drawable.ic_album_backup), null, Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("备份", fontSize = 12.sp)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(value = query, onValueChange = onQuery, singleLine = true,
                placeholder = { Text("搜索检查单", fontSize = 14.sp) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_album_search), null, modifier = Modifier.size(21.dp)) },
                shape = RoundedCornerShape(14.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .65f),
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .65f),
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Surface(onClick = onImport, modifier = Modifier.size(52.dp), shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = .35f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .65f))) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_album_add), "导入检查单", tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp))
                }
            }
        }

        LazyRow(Modifier.fillMaxWidth().padding(top = 10.dp), contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { AlbumFilter("全部", group.isEmpty()) { onGroup("") } }
            items(groups) { name -> AlbumFilter(name, group == name) { onGroup(name) } }
        }

        if (reports.any(AlbumExamples::isPreview)) {
            Text("示例检查单 · 保存真实检查单后自动移除", Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (reports.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                SingleChoiceSegmentedButtonRow(Modifier.widthIn(min = 176.dp)) {
                    listOf("信息列表", "原图网格").forEachIndexed { index, label ->
                        val grid = index == 1
                        SegmentedButton(
                            selected = showGrid == grid,
                            onClick = { onLayoutChange(grid) },
                            shape = SegmentedButtonDefaults.itemShape(index, 2),
                            icon = {},
                        ) { Text(label, fontSize = 12.sp, maxLines = 1, softWrap = false) }
                    }
                }
                if (group.isNotEmpty()) {
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { onCompare(filtered.map { it.id }) }, enabled = filtered.size >= 2) {
                        Text("历次对比", fontSize = 13.sp)
                    }
                }
            }
        }

        if (reports.isEmpty()) {
            Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 34.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.size(82.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(24.dp)),
                    contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_nav_reports), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
                }
                Spacer(Modifier.height(20.dp))
                Text("还没有检查单", fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                Text("点右上方 ＋，添加第一张检查单", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else if (filtered.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("没有符合条件的检查单", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else LazyColumn(Modifier.weight(1f), state = listState,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            days.forEach { day ->
                stickyHeader(key = "day-${day.key}") {
                    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)
                        .padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("•", color = MaterialTheme.colorScheme.primary, fontSize = 20.sp)
                        Spacer(Modifier.width(8.dp))
                        Text(AlbumPresentation.dayTitle(day.key), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(12.dp))
                        Text("${day.reports.size}张", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(rowsByDay.getValue(day.key), key = { row -> "row-${row.first().id}" }, contentType = { showGrid }) { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { report ->
                            key(report.id) {
                                val assignments = assignmentsByReport[report.id].orEmpty()
                                val verified = assignments.filterNot { it.needsReview }
                                    .mapNotNull { categoriesById[it.categoryId]?.name }.distinct()
                                val title = AlbumPresentation.listTitle(report, verified)
                                val categories = assignments.mapNotNull { categoriesById[it.categoryId] }
                                val displayGroups = GalleryOrganization.groupsForReport(report.id, categories, assignments).map { it.name }
                                val subtitle = (listOf(report.hospital) + displayGroups)
                                    .filter { it.isNotBlank() && it != title }.distinct().joinToString(" · ")
                                val preview = AlbumExamples.isPreview(report)
                                AlbumHomeCard(repository, report, title, subtitle, showGrid,
                                    canDelete = deleting && !preview, wiggle = pendingDelete == null,
                                    onOpen = { if (!deleting) onReport(report.id) },
                                    onMenu = { if (!preview) deleting = true },
                                    onDelete = { pendingDelete = report },
                                    modifier = Modifier.weight(1f))
                            }
                        }
                        if (showGrid && row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumHomeCard(
    repository: RecordsRepository, report: ReportRecord, title: String, subtitle: String, grid: Boolean,
    canDelete: Boolean, wiggle: Boolean, onOpen: () -> Unit, onMenu: () -> Unit, onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    val card = Modifier.clip(shape).combinedClickable(
        onClick = onOpen,
        onLongClick = onMenu.takeUnless { AlbumExamples.isPreview(report) },
    )
    Box(modifier.then(deletionWiggle(canDelete && wiggle, report.id))) {
        Surface(shape = shape, color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .6f))) {
            if (grid) {
                Column(card.fillMaxWidth()) {
                    AlbumListThumbnail(repository, report, Modifier.fillMaxWidth().aspectRatio(.5f))
                    AlbumCardLabels(title, subtitle, Modifier.padding(10.dp))
                }
            } else {
                Row(card.fillMaxWidth().heightIn(min = 72.dp).padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AlbumListThumbnail(repository, report, Modifier.size(width = 38.dp, height = 54.dp), maxDimension = 192)
                    AlbumCardLabels(title, subtitle, Modifier.weight(1f))
                    if (!canDelete) Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else Spacer(Modifier.width(42.dp))
                }
            }
        }
        if (canDelete) {
            IconButton(onClick = onDelete, modifier = Modifier.align(if (grid) Alignment.TopStart else Alignment.CenterEnd).size(48.dp)) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.error,
                    shadowElevation = 2.dp, modifier = Modifier.size(28.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("−", color = MaterialTheme.colorScheme.onError, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumCardLabels(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (subtitle.isNotEmpty()) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Read animation state in the graphics layer, so thumbnail contents do not recompose every frame. */
@Composable
private fun deletionWiggle(enabled: Boolean, id: String): Modifier {
    if (!enabled) return Modifier
    val direction = if (id.hashCode() and 1 == 0) 1f else -1f
    val transition = rememberInfiniteTransition(label = "delete-wiggle")
    val angle = transition.animateFloat(
        initialValue = -.6f * direction,
        targetValue = .6f * direction,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 190 + (id.hashCode() and 31), easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "delete-angle",
    )
    return Modifier.graphicsLayer { rotationZ = angle.value }
}

@Composable
private fun AlbumFilter(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label, fontSize = 14.sp) },
        shape = RoundedCornerShape(22.dp), border = null,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .4f),
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.primary))
}

private fun albumPhotoPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

private fun hasAlbumPhotoAccess(context: Context): Boolean = albumPhotoPermissions().any {
    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
}
