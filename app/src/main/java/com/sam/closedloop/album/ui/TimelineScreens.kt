@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.sam.closedloop.album.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.sam.closedloop.R
import com.sam.closedloop.album.data.AlbumOrganization
import com.sam.closedloop.album.data.AlbumDaySection
import com.sam.closedloop.album.data.CategoryAssignmentSource
import com.sam.closedloop.album.data.GalleryOrganization
import com.sam.closedloop.album.data.ImportCategorySuggestion
import com.sam.closedloop.album.data.PendingImage
import com.sam.closedloop.album.data.RecordsRepository
import com.sam.closedloop.album.data.ReportDateSource
import com.sam.closedloop.album.data.ReportImportAnalysis
import com.sam.closedloop.album.data.ReportAnalysisStatus
import com.sam.closedloop.album.data.ReportKind
import com.sam.closedloop.album.data.ReportRecord
import com.sam.closedloop.album.data.ProjectTaxonomy
import com.sam.closedloop.album.importing.ImportItemState
import com.sam.closedloop.album.importing.ImportSessionManager
import com.sam.closedloop.album.ocr.HospitalNameExtractor
import com.sam.closedloop.album.ocr.OcrProgress
import com.sam.closedloop.album.ocr.ParsedLine
import com.sam.closedloop.album.ocr.ReportAnalyzer
import com.sam.closedloop.album.ocr.ReportCategoryPlanner
import com.sam.closedloop.album.ocr.ReportDateResolver
import com.sam.closedloop.album.ocr.RowCheckStatus
import com.sam.closedloop.album.util.DateSuggestion

@Composable
fun ImportReviewScreen(
    repository: RecordsRepository,
    importSessionManager: ImportSessionManager,
    onBack: () -> Unit,
    onDone: () -> Unit,
) {
    val ownerName = com.sam.closedloop.data.UserPreferencesStore.profile(LocalContext.current).name
    val state by repository.state.collectAsStateWithLifecycle()
    val importSession by importSessionManager.state.collectAsStateWithLifecycle()
    val pending = importSession.pending
    val dates = remember(pending) {
        mutableStateMapOf<Uri, String>().apply { pending.forEach { put(it.uri, it.suggestedDate) } }
    }
    val dateSources = remember(pending) {
        mutableStateMapOf<Uri, ReportDateSource>().apply { pending.forEach { put(it.uri, it.dateSource) } }
    }
    val scanStates = remember(pending) {
        mutableStateMapOf<Uri, ImportScanState>().apply { pending.forEach { put(it.uri, ImportScanState.Pending) } }
    }
    val preparedAnalyses = remember(pending) { mutableStateMapOf<Uri, PreparedImportAnalysis>() }
    val hospitals = remember(pending) { mutableStateMapOf<Uri, String>() }
    val appliedResults = remember(pending) { mutableStateListOf<Uri>() }
    val selectedGroups = remember(pending) { mutableStateMapOf<Uri, Set<String>>() }
    val groupsTouched = remember(pending) { mutableStateListOf<Uri>() }
    val included = remember(pending) { mutableStateListOf<Uri>().apply { addAll(pending.map { it.uri }) } }
    val inclusionTouched = remember(pending) { mutableStateListOf<Uri>() }
    var saving by remember { mutableStateOf(false) }
    var detailItem by remember { mutableStateOf<PendingImage?>(null) }
    var groupItem by remember { mutableStateOf<PendingImage?>(null) }
    var showOnlyReview by remember { mutableStateOf(false) }
    var showDiscardImport by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val scanComplete = pending.isNotEmpty() && pending.all { item ->
        when (importSession.items[item.uri.toString()]) {
            ImportItemState.Done -> item.uri in appliedResults
            is ImportItemState.Failed -> true
            else -> false
        }
    }
    val includedItems = pending.filter { it.uri in included }
    val allValid = scanComplete && includedItems.isNotEmpty() &&
        includedItems.all { DateSuggestion.isValid(dates[it.uri].orEmpty()) }
    val completedCount = pending.count { item ->
        importSession.items[item.uri.toString()] is ImportItemState.Done ||
            importSession.items[item.uri.toString()] is ImportItemState.Failed
    }
    val overallProgress = if (pending.isEmpty()) 0f else pending.sumOf { item ->
        when (val itemState = importSession.items[item.uri.toString()]) {
            is ImportItemState.Done, is ImportItemState.Failed -> 1.0
            is ImportItemState.Scanning -> itemState.progress.completed.toDouble() /
                itemState.progress.total.coerceAtLeast(1)
            else -> 0.0
        }
    }.div(pending.size).toFloat()

    fun requestExit() {
        if (saving) {
            scope.launch { snackbar.showSnackbar("正在保存原图，请稍候") }
        } else {
            showDiscardImport = true
        }
    }

    BackHandler { requestExit() }

    fun suggestionsFor(uri: Uri): List<ImportCategorySuggestion> =
        preparedAnalyses[uri]?.suggestions.orEmpty()

    fun groupLabelsFor(uri: Uri) = GalleryOrganization.groupsForImport(
        suggestions = suggestionsFor(uri),
        selectedGroups = selectedGroups[uri].orEmpty(),
    ).let { labels ->
        if (uri in groupsTouched) labels.map { it.copy(needsReview = false) } else labels
    }

    fun itemNeedsReview(item: PendingImage): Boolean {
        val scan = scanStates[item.uri]
        val analysis = preparedAnalyses[item.uri]
        val kind = analysis?.kind?.takeUnless {
            it == ReportKind.NON_REPORT && item.uri in inclusionTouched
        }
        return GalleryOrganization.importNeedsReview(
            included = item.uri in included,
            dateSource = dateSources[item.uri] ?: item.dateSource,
            kind = kind,
            scanFailed = scan is ImportScanState.Failed,
            groups = groupLabelsFor(item.uri),
        )
    }

    LaunchedEffect(importSession.items) {
        pending.forEach { item ->
            when (val itemState = importSession.items[item.uri.toString()]) {
                ImportItemState.Pending, null -> scanStates[item.uri] = ImportScanState.Pending
                is ImportItemState.Scanning -> scanStates[item.uri] = ImportScanState.Scanning(itemState.progress)
                is ImportItemState.Failed -> scanStates[item.uri] = ImportScanState.Failed(itemState.message)
                ImportItemState.Done -> preparedAnalyses[item.uri]?.let { analysis ->
                    scanStates[item.uri] = ImportScanState.Done(analysis.kind)
                }
            }
        }
    }

    val settledItemKeys = importSession.items.asSequence()
        .filter { (_, itemState) -> itemState is ImportItemState.Done || itemState is ImportItemState.Failed }
        .map { it.key }
        .toSet()
    LaunchedEffect(settledItemKeys) {
        pending.forEach { item ->
            if (importSession.items[item.uri.toString()] != ImportItemState.Done || item.uri in appliedResults) {
                return@forEach
            }
            val prepared = withContext(Dispatchers.Default) {
                val candidates = importSessionManager.candidatesFor(item.uri)
                val analysis = ReportAnalyzer.analyze(candidates)
                val resolvedDate = ReportDateResolver.resolve(
                    fileSuggestion = DateSuggestion.Suggestion(item.suggestedDate, item.dateSource),
                    recognizedDate = analysis.recognizedDate,
                )
                PreparedImportResult(
                    analysis = PreparedImportAnalysis(
                        kind = analysis.kind,
                        status = analysis.status,
                        note = analysis.summaryNote(),
                        rowsByGroup = analysis.rows
                            .filter { row -> row.status != RowCheckStatus.REJECTED }
                            .groupBy({ row -> ProjectTaxonomy.canonicalGroup(row.groupName) }, { row -> row.parsed }),
                        suggestions = ReportCategoryPlanner.suggestions(analysis, candidates),
                        personName = ownerName,
                        personNeedsReview = false,
                    ),
                    hospital = HospitalNameExtractor.extract(candidates),
                    resolvedDate = resolvedDate,
                )
            }
            prepared.hospital?.let { hospitals[item.uri] = it }
            preparedAnalyses[item.uri] = prepared.analysis
            scanStates[item.uri] = ImportScanState.Done(prepared.analysis.kind)
            if (item.uri !in groupsTouched) {
                selectedGroups[item.uri] = ProjectTaxonomy.mutuallyExclusiveGroups(
                    prepared.analysis.suggestions.map(ImportCategorySuggestion::groupName),
                )
            }
            if (dateSources[item.uri] != ReportDateSource.USER) {
                dates[item.uri] = prepared.resolvedDate.isoDate
                dateSources[item.uri] = prepared.resolvedDate.source
            }
            if (prepared.analysis.kind == ReportKind.NON_REPORT && item.uri !in inclusionTouched) {
                included.remove(item.uri)
            }
            appliedResults += item.uri
        }
    }



    val reviewItems = pending.filter(::itemNeedsReview)
    val visibleItems = if (showOnlyReview) reviewItems else pending
    val uniqueGroups = includedItems.flatMap { item -> groupLabelsFor(item.uri).map { it.name } }.distinct()
    val foundReportCount = appliedResults.count { uri ->
        preparedAnalyses[uri]?.kind?.let { it != ReportKind.NON_REPORT } == true
    }
    val excludedNonReports = pending.count {
        preparedAnalyses[it.uri]?.kind == ReportKind.NON_REPORT && it.uri !in included
    }

    Scaffold(
        topBar = { ScreenTopBar("整理这批检查", ::requestExit) },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            Surface(shadowElevation = 8.dp, modifier = Modifier.navigationBarsPadding()) {
                Button(
                    enabled = allValid && !saving,
                    onClick = {
                        saving = true
                        scope.launch {
                            runCatching {
                                val importAnalyses = includedItems.mapNotNull { item ->
                                    val analysis = preparedAnalyses[item.uri] ?: return@mapNotNull null
                                    val auto = analysis.suggestions
                                    val chosenGroups = selectedGroups[item.uri].orEmpty()
                                    val touched = item.uri in groupsTouched
                                    val suggestions = chosenGroups.flatMap { groupName ->
                                        val groupSuggestions = auto.filter { it.groupName == groupName }
                                        when {
                                            groupSuggestions.isEmpty() -> listOf(
                                                ImportCategorySuggestion(
                                                    name = groupName,
                                                    groupName = groupName,
                                                    confidence = 100,
                                                    needsReview = false,
                                                    source = CategoryAssignmentSource.MANUAL,
                                                ),
                                            )
                                            touched -> groupSuggestions.map { suggestion ->
                                                suggestion.copy(
                                                    confidence = 100,
                                                    needsReview = false,
                                                    source = CategoryAssignmentSource.MANUAL,
                                                )
                                            }
                                            else -> groupSuggestions
                                        }
                                    }.distinctBy(ImportCategorySuggestion::name)
                                    val backgroundRows = chosenGroups.flatMap { groupName ->
                                        analysis.rowsByGroup[groupName].orEmpty()
                                    }
                                    item.uri to ReportImportAnalysis(
                                        kind = analysis.kind,
                                        status = analysis.status,
                                        note = analysis.note,
                                        backgroundRows = backgroundRows,
                                        categories = suggestions,
                                        personName = analysis.personName,
                                        personNeedsReview = analysis.personNeedsReview,
                                    )
                                }.toMap()
                                repository.importImages(
                                    items = includedItems,
                                    dates = dates.toMap(),
                                    dateSources = dateSources.toMap(),
                                    hospitals = hospitals.toMap(),
                                    ocrCandidateFiles = includedItems.mapNotNull { item ->
                                        importSessionManager.candidateCacheFileFor(item.uri)?.let { item.uri to it }
                                    }.toMap(),
                                    analyses = importAnalyses,
                                )
                            }.onSuccess { result ->
                                if (result.duplicatesSkipped > 0) {
                                    snackbar.showSnackbar("已跳过 ${result.duplicatesSkipped} 张重复报告")
                                }
                                onDone()
                            }.onFailure {
                                snackbar.showSnackbar(it.message ?: "导入失败")
                                saving = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(16.dp).height(50.dp),
                ) {
                    if (saving) CircularProgressIndicator(Modifier.size(22.dp))
                    else Text("保存 ${includedItems.size} 张原图")
                }
            }
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = if (pending.size == 1) GridCells.Fixed(1) else GridCells.Adaptive(104.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                if (!scanComplete) {
                    Column {
                        Text("正在整理你的检查单…", fontWeight = FontWeight.SemiBold)
                        Text(
                            "正在整理第 ${(completedCount + 1).coerceAtMost(pending.size)}/${pending.size} 张",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(progress = { overallProgress }, modifier = Modifier.fillMaxWidth())
                        Text(
                            "已找到 $foundReportCount 张检查单，分好 ${uniqueGroups.size} 类",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                } else {
                    InfoStrip(
                        "已整理好 ${includedItems.size} 张，分成 ${uniqueGroups.size} 类",
                        buildString {
                            if (reviewItems.isNotEmpty()) append("有 ${reviewItems.size} 张需要确认；")
                            if (excludedNonReports > 0) append("已忽略 $excludedNonReports 张不是检查单的图片；")
                            append("可以直接保存。点开图片可查看原图、日期和所在分类。")
                        },
                    )
                }
            }
            if (scanComplete && reviewItems.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { showOnlyReview = !showOnlyReview },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = showOnlyReview, onCheckedChange = { showOnlyReview = it })
                        Text("只看需要确认的图片（${reviewItems.size}）", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            if (visibleItems.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    InfoStrip("都已整理好", "这批图片可以直接保存。")
                }
            }
            gridItemsIndexed(visibleItems, key = { _, item -> item.uri.toString() }) { _, item ->
                ImportReviewTile(
                    item = item,
                    index = pending.indexOf(item),
                    single = pending.size == 1,
                    included = item.uri in included,
                    needsReview = itemNeedsReview(item),
                    scanState = scanStates[item.uri] ?: ImportScanState.Pending,
                    date = dates[item.uri].orEmpty(),
                    dateNeedsReview = dateSources[item.uri] !in setOf(ReportDateSource.OCR, ReportDateSource.USER),
                    groups = groupLabelsFor(item.uri),
                    onClick = { detailItem = item },
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(24.dp)) }
        }
    }

    detailItem?.let { item ->
        ImportReviewDetailDialog(
            item = item,
            index = pending.indexOf(item),
            included = item.uri in included,
            needsReview = itemNeedsReview(item),
            scanState = scanStates[item.uri] ?: ImportScanState.Pending,
            date = dates[item.uri].orEmpty(),
            dateNeedsReview = dateSources[item.uri] !in setOf(ReportDateSource.OCR, ReportDateSource.USER),
            groups = groupLabelsFor(item.uri),
            onDismiss = { detailItem = null },
            onIncludedChange = { checked ->
                if (item.uri !in inclusionTouched) inclusionTouched += item.uri
                if (checked && item.uri !in included) included += item.uri
                if (!checked) included.remove(item.uri)
            },
            onDateChange = { value ->
                dates[item.uri] = value
                dateSources[item.uri] = ReportDateSource.USER
            },
            onEditGroups = { groupItem = item },
        )
    }

    groupItem?.let { item ->
        val availableGroups = ProjectTaxonomy.groupNames()
        val labels = groupLabelsFor(item.uri)
        ImportGroupEditorDialog(
            availableGroups = availableGroups,
            selected = selectedGroups[item.uri].orEmpty(),
            needsReview = labels.filter { it.needsReview }.mapTo(linkedSetOf()) { it.name },
            onDismiss = { groupItem = null },
            onSave = { chosen ->
                selectedGroups[item.uri] = ProjectTaxonomy.mutuallyExclusiveGroups(chosen)
                if (item.uri !in groupsTouched) groupsTouched += item.uri
                groupItem = null
            },
        )
    }



    if (showDiscardImport) {
        val exitPrompt = ImportExitPolicy.prompt(
            total = pending.size,
            completed = completedCount,
            scanComplete = scanComplete,
        )
        AlertDialog(
            onDismissRequest = { showDiscardImport = false },
            title = { Text(exitPrompt.title) },
            text = { Text(exitPrompt.message) },
            confirmButton = {
                Button(onClick = { showDiscardImport = false }) { Text(exitPrompt.continueLabel) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDiscardImport = false
                        onBack()
                    },
                ) { Text("放弃本次", color = MaterialTheme.colorScheme.error) }
            },
        )
    }
}

@Composable
private fun ImportReviewTile(
    item: PendingImage,
    index: Int,
    single: Boolean,
    included: Boolean,
    needsReview: Boolean,
    scanState: ImportScanState,
    date: String,
    dateNeedsReview: Boolean,
    groups: List<com.sam.closedloop.album.data.ReportGroupLabel>,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        border = when (scanState) {
            is ImportScanState.Scanning -> BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
            is ImportScanState.Done -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
            else -> null
        },
        colors = CardDefaults.cardColors(
            containerColor = when {
                !included -> MaterialTheme.colorScheme.surfaceContainerLow
                scanState is ImportScanState.Scanning -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.surfaceContainer
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(if (single) 1.45f else 1f)) {
                GalleryThumbnail(
                    item.uri,
                    Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
                if (!included || needsReview) {
                    Surface(
                        color = if (!included) MaterialTheme.colorScheme.surfaceVariant
                        else MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.align(Alignment.TopEnd).padding(5.dp),
                    ) {
                        Text(
                            if (!included) "不保存" else "请确认",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                    }
                }
                if (scanState is ImportScanState.Scanning) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.align(Alignment.TopStart).padding(5.dp),
                    ) {
                        Text(
                            "正在整理",
                            color = MaterialTheme.colorScheme.onPrimary,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                    }
                }
            }
            Text("第 ${index + 1} 张", color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 3.dp, vertical = 2.dp))
            if (single) {
                when (scanState) {
                    ImportScanState.Pending -> Text("等待整理", style = MaterialTheme.typography.labelSmall)
                    is ImportScanState.Scanning -> Text(
                        "整理中 ${scanState.progress.completed}/${scanState.progress.total}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                    is ImportScanState.Done -> Text(scanState.kind.displayName, style = MaterialTheme.typography.labelSmall)
                    is ImportScanState.Failed -> Text(
                        "未能自动整理",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    if (dateNeedsReview) "日期待定" else date,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                CategoryGroupSummary(
                    names = groups.map { it.name },
                    needsReview = groups.filter { it.needsReview }.mapTo(linkedSetOf()) { it.name },
                )
            }
        }
    }
}

@Composable
private fun ImportReviewDetailDialog(
    item: PendingImage,
    index: Int,
    included: Boolean,
    needsReview: Boolean,
    scanState: ImportScanState,
    date: String,
    dateNeedsReview: Boolean,
    groups: List<com.sam.closedloop.album.data.ReportGroupLabel>,
    onDismiss: () -> Unit,
    onIncludedChange: (Boolean) -> Unit,
    onDateChange: (String) -> Unit,
    onEditGroups: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Scaffold(
                topBar = { ScreenTopBar("第 ${index + 1} 张原图", onDismiss) },
                bottomBar = {
                    Surface(shadowElevation = 8.dp, modifier = Modifier.navigationBarsPadding()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(onClick = onEditGroups, modifier = Modifier.weight(1f)) { Text("调整分类") }
                            Button(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("完成") }
                        }
                    }
                },
            ) { padding ->
                Column(Modifier.fillMaxSize().padding(padding)) {
                    ZoomableUriReport(item.uri, Modifier.weight(1f))
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = included, onCheckedChange = onIncludedChange)
                                Text(if (included) "保存这张" else "不保存这张", modifier = Modifier.weight(1f))
                                if (needsReview) {
                                    Text(
                                        "请确认",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                            Text(
                                when (scanState) {
                                    ImportScanState.Pending -> "等待整理"
                                    is ImportScanState.Scanning -> "正在整理"
                                    is ImportScanState.Done -> scanState.kind.displayName
                                    is ImportScanState.Failed -> "未能自动整理，请查看原图"
                                },
                                style = MaterialTheme.typography.labelMedium,
                            )
                            CategoryGroupSummary(
                                names = groups.map { it.name },
                                needsReview = groups.filter { it.needsReview }.mapTo(linkedSetOf()) { it.name },
                                onEdit = onEditGroups,
                            )
                            if (dateNeedsReview) {
                                Text("没有找到检查日期，请确认", color = MaterialTheme.colorScheme.error)
                            }
                            DateInput(
                                value = if (dateNeedsReview) "" else date,
                                onValueChange = onDateChange,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}

private sealed interface ImportScanState {
    data object Pending : ImportScanState
    data class Scanning(val progress: OcrProgress) : ImportScanState
    data class Done(val kind: ReportKind) : ImportScanState
    data class Failed(val message: String) : ImportScanState
}

private data class PreparedImportAnalysis(
    val kind: ReportKind,
    val status: ReportAnalysisStatus,
    val note: String,
    val rowsByGroup: Map<String, List<ParsedLine>>,
    val suggestions: List<ImportCategorySuggestion>,
    val personName: String,
    val personNeedsReview: Boolean,
)

private data class PreparedImportResult(
    val analysis: PreparedImportAnalysis,
    val hospital: String?,
    val resolvedDate: DateSuggestion.Suggestion,
)

@Composable
fun ReportDetailScreen(
    repository: RecordsRepository,
    reportId: String,
    onBack: () -> Unit,
    onReportChanged: (String) -> Unit,
    reportIds: List<String>? = null,
) {
    val state by repository.displayState.collectAsStateWithLifecycle()
    val reports = remember(state.reports, reportIds) {
        AlbumOrganization.sections(state.reports.filter { reportIds == null || it.id in reportIds }).flatMap { it.reports }
    }
    val initialPage = reports.indexOfFirst { it.id == reportId }
    if (initialPage < 0) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    var requestedId by rememberSaveable { mutableStateOf(reportId) }
    var displayedId by rememberSaveable { mutableStateOf(reportId) }
    val requestedIndex = reports.indexOfFirst { it.id == requestedId }.coerceAtLeast(0)
    val currentPage = reports.indexOfFirst { it.id == displayedId }.coerceAtLeast(0)
    val report = reports[currentPage]
    val switching = requestedId != displayedId
    val viewerContext = LocalContext.current
    LaunchedEffect(report.id) { onReportChanged(report.id) }
    var showEdit by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Scaffold(
        topBar = {
            ScreenTopBar("检查原图", onBack) {
                if (com.sam.closedloop.album.data.AlbumExamples.isPreview(report)) {
                    Text("示例", color = MaterialTheme.colorScheme.primary)
                } else TextButton(onClick = { showEdit = true }) { Text("编辑信息") }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (AlbumOrganization.hasReliableReportDate(report)) com.sam.closedloop.album.data.AlbumPresentation.dayTitle(report.examDate) else "日期待确认",
                    Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text("${currentPage + 1} / ${reports.size}", style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ReportImageNavigator(
                file = repository.reportFile(reports[requestedIndex]),
                previousEnabled = !switching && requestedIndex > 0,
                nextEnabled = !switching && requestedIndex < reports.lastIndex,
                onPrevious = { requestedId = reports[requestedIndex - 1].id },
                onNext = { requestedId = reports[requestedIndex + 1].id },
                onDisplayed = { displayedId = requestedId },
                onFailure = {
                    requestedId = displayedId
                    android.widget.Toast.makeText(viewerContext, "原图暂时无法显示", android.widget.Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }
    if (showEdit) {
        EditReportDialog(
            repository = repository,
            report = report,
            onDismiss = { showEdit = false },
            onDelete = { showEdit = false; showDelete = true },
        )
    }
    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text("删除这份报告？") },
            text = { Text("应用内保存的原图和它的分类信息都会删除，手机相册中的图片不受影响。") },
            confirmButton = {
                TextButton(onClick = { scope.launch { repository.deleteReport(report.id); onBack() } }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { showDelete = false }) { Text("取消") } },
        )
    }
}

@Composable
internal fun ReportPageArrow(
    pointsLeft: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    buttonSize: androidx.compose.ui.unit.Dp = 48.dp,
) {
    val arrowColor = if (enabled) Color.White.copy(alpha = .95f) else Color.White.copy(alpha = .28f)
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = Color(0xFF14251E).copy(alpha = if (enabled) .42f else .15f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = if (enabled) .22f else .08f)),
        shadowElevation = 0.dp,
        modifier = modifier
            .size(buttonSize)
            .semantics { contentDescription = if (pointsLeft) "上一张" else "下一张" },
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(22.dp)) {
                val endpointX = if (pointsLeft) size.width * 0.66f else size.width * 0.34f
                val pointX = if (pointsLeft) size.width * 0.36f else size.width * 0.64f
                val strokeWidth = 2.6.dp.toPx()
                drawLine(
                    color = arrowColor,
                    start = androidx.compose.ui.geometry.Offset(endpointX, size.height * 0.18f),
                    end = androidx.compose.ui.geometry.Offset(pointX, size.height * 0.50f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = arrowColor,
                    start = androidx.compose.ui.geometry.Offset(pointX, size.height * 0.50f),
                    end = androidx.compose.ui.geometry.Offset(endpointX, size.height * 0.82f),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
private fun EditReportDialog(
    repository: RecordsRepository,
    report: ReportRecord,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
) {
    var date by remember(report.id) { mutableStateOf(if (report.dateNeedsReview) "" else report.examDate) }
    val personName = com.sam.closedloop.data.UserPreferencesStore.profile(LocalContext.current).name
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑报告信息") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DateInput(date, { date = it }, Modifier.fillMaxWidth())
                TextButton(onClick = onDelete) { Text("删除报告", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = DateSuggestion.isValid(date),
                onClick = {
                    scope.launch {
                        repository.updateReport(report.id, date, report.hospital, personName)
                        onDismiss()
                    }
                },
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
