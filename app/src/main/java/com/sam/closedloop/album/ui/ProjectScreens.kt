@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.sam.closedloop.album.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sam.closedloop.album.data.AlbumOrganization
import com.sam.closedloop.album.data.GalleryOrganization
import com.sam.closedloop.album.data.ProjectGroupSummary
import com.sam.closedloop.album.data.RecordsRepository
import com.sam.closedloop.album.data.ProjectTaxonomy
import kotlinx.coroutines.launch

@Composable
fun ProjectsScreen(
    repository: RecordsRepository,
    modifier: Modifier = Modifier,
    onOpenGroup: (String) -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val state by repository.state.collectAsStateWithLifecycle()
    val personReportIds = state.reports
        .mapTo(linkedSetOf()) { it.id }
    val groups = GalleryOrganization.projectGroups(
        state.categories,
        state.categoryAssignments.filter { it.reportId in personReportIds },
    )

    Scaffold(
        modifier = modifier,
        topBar = {
            ScreenTopBar("分类与对比", onBack)
        },
    ) { padding ->
        if (groups.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("还没有整理好的分类", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text(
                    "导入检查单后，会自动把完整原图放到相应分类中。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Text(
                        "选择一种检查，直接翻看完整原图。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp),
                    )
                }
                items(groups, key = ProjectGroupSummary::name) { group ->
                    ProjectGroupCard(repository, group) { onOpenGroup(group.name) }
                }
            }
        }
    }
}

@Composable
private fun ProjectGroupCard(
    repository: RecordsRepository,
    group: ProjectGroupSummary,
    onClick: () -> Unit,
) {
    val state by repository.state.collectAsStateWithLifecycle()
    val reports = AlbumOrganization.sections(state.reports.filter { it.id in group.reportIds })
        .flatMap { it.reports }
    val latest = reports.firstOrNull()
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp, pressedElevation = 1.dp),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            latest?.let {
                ReportThumbnail(
                    repository.reportFile(it),
                    Modifier.size(width = 86.dp, height = 104.dp).clip(RoundedCornerShape(12.dp)),
                    contentScale = ContentScale.Crop,
                    ocrFile = repository.reportOcrFile(it),
                )
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(group.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "${reports.size} 张原图",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                latest?.let { report ->
                    Text(
                        if (AlbumOrganization.hasReliableReportDate(report)) {
                            "最近 ${displayDate(report.examDate)}"
                        } else {
                            "有图片日期待定"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text("›", style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
fun ProjectGroupScreen(
    repository: RecordsRepository,
    groupName: String,
    onBack: () -> Unit,
) {
    val state by repository.state.collectAsStateWithLifecycle()
    val personReportIds = state.reports
        .mapTo(linkedSetOf()) { it.id }
    val group = GalleryOrganization.projectGroups(
        state.categories,
        state.categoryAssignments.filter { it.reportId in personReportIds },
    )
        .firstOrNull { it.name == groupName }
    if (group == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val reports = AlbumOrganization.sections(state.reports.filter { it.id in group.reportIds })
        .flatMap { it.reports }
    var selectedReportId by remember(groupName, reports.map { it.id }) {
        mutableStateOf(reports.firstOrNull()?.id)
    }
    var selectionMode by remember(groupName) { mutableStateOf(false) }
    val selectedReportIds = remember(groupName) { mutableStateListOf<String>() }
    var showBatchGroups by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    if (selectedReportId !in reports.map { it.id }) selectedReportId = reports.firstOrNull()?.id
    val selectedIndex = reports.indexOfFirst { it.id == selectedReportId }.coerceAtLeast(0)
    val selectedReport = reports.getOrNull(selectedIndex)
    val thumbnailListState = rememberLazyListState()
    LaunchedEffect(selectedIndex, reports.size) {
        if (reports.isNotEmpty()) thumbnailListState.animateScrollToItem(selectedIndex)
    }

    Scaffold(topBar = {
        ScreenTopBar(if (selectionMode) "已选 ${selectedReportIds.size} 张" else group.name, onBack) {
            if (selectionMode) {
                TextButton(onClick = {
                    if (selectedReportIds.size == reports.size) selectedReportIds.clear()
                    else {
                        selectedReportIds.clear()
                        selectedReportIds.addAll(reports.map { it.id })
                    }
                }) { Text(if (selectedReportIds.size == reports.size) "清空" else "全选") }
                TextButton(
                    enabled = selectedReportIds.isNotEmpty(),
                    onClick = { showBatchGroups = true },
                ) { Text("改分类") }
                TextButton(onClick = { selectionMode = false; selectedReportIds.clear() }) { Text("取消") }
            } else {
                TextButton(onClick = { selectionMode = true }) { Text("选择") }
            }
        }
    }) { padding ->
        if (selectedReport == null) {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("这里还没有原图", style = MaterialTheme.typography.titleLarge)
            }
        } else {
            Column(Modifier.fillMaxSize().padding(padding)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (AlbumOrganization.hasReliableReportDate(selectedReport)) {
                            displayDate(selectedReport.examDate)
                        } else {
                            "日期待定"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "${selectedIndex + 1}/${reports.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ZoomableReport(repository.reportFile(selectedReport), Modifier.weight(1f))
                Text(
                    "点下方缩略图切换，原图可双指缩放",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                )
                LazyRow(
                    state = thumbnailListState,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(reports, key = { it.id }) { report ->
                        val selected = if (selectionMode) {
                            report.id in selectedReportIds
                        } else {
                            report.id == selectedReport.id
                        }
                        Card(
                            border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            modifier = Modifier.combinedClickable(
                                onClick = {
                                    if (selectionMode) {
                                        if (report.id in selectedReportIds) selectedReportIds.remove(report.id)
                                        else selectedReportIds += report.id
                                    } else {
                                        selectedReportId = report.id
                                    }
                                },
                                onLongClick = {
                                    selectionMode = true
                                    if (report.id !in selectedReportIds) selectedReportIds += report.id
                                },
                            ),
                        ) {
                            Column(Modifier.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                ReportThumbnail(
                                    repository.reportFile(report),
                                    Modifier.size(width = 74.dp, height = 88.dp),
                                    contentScale = ContentScale.Crop,
                                    ocrFile = repository.reportOcrFile(report),
                                )
                                if (selectionMode) {
                                    Checkbox(
                                        checked = report.id in selectedReportIds,
                                        onCheckedChange = {
                                            if (report.id in selectedReportIds) selectedReportIds.remove(report.id)
                                            else selectedReportIds += report.id
                                        },
                                    )
                                }
                                Text(
                                    if (AlbumOrganization.hasReliableReportDate(report)) report.examDate else "日期待定",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(top = 3.dp),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(5.dp))
            }
        }
    }


    if (showBatchGroups) {
        val chosenIds = selectedReportIds.toSet()
        val groupSets = chosenIds.map { reportId ->
            GalleryOrganization.groupsForReport(reportId, state.categories, state.categoryAssignments)
                .mapTo(linkedSetOf()) { it.name }
        }
        val commonGroups = groupSets.reduceOrNull { common, names -> common.apply { retainAll(names) } }.orEmpty()
        ImportGroupEditorDialog(
            availableGroups = (ProjectTaxonomy.groupNames() + state.categories.map { category ->
                ProjectTaxonomy.canonicalGroup(category.groupName.ifBlank { ProjectTaxonomy.groupFor(category.name) })
            }).distinct().sortedWith(compareBy(ProjectTaxonomy::groupRank, String::toString)),
            selected = commonGroups,
            onDismiss = { showBatchGroups = false },
            onSave = { chosen ->
                val ids = selectedReportIds.toList()
                scope.launch {
                    ids.forEach { repository.setReportGroupNames(it, chosen) }
                    selectedReportIds.clear()
                    selectionMode = false
                }
                showBatchGroups = false
            },
        )
    }
}
