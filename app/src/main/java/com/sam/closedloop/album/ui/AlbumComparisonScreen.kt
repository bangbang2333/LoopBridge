package com.sam.closedloop.album.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sam.closedloop.album.data.AlbumOrganization
import com.sam.closedloop.album.data.AlbumPresentation
import com.sam.closedloop.album.data.RecordsRepository
import com.sam.closedloop.album.data.ReportRecord
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun AlbumComparisonScreen(repository: RecordsRepository, category: String, reportIds: List<String>, onBack: () -> Unit) {
    val state by repository.displayState.collectAsStateWithLifecycle()
    val reports = remember(state.reports, reportIds) {
        AlbumPresentation.comparisonReports(state.reports.filter { it.id in reportIds })
    }
    val latest = remember(reports) {
        reports.lastOrNull(AlbumOrganization::hasReliableReportDate) ?: reports.lastOrNull()
    }
    var selectedId by rememberSaveable(category, reportIds) { mutableStateOf(latest?.id) }
    var displayedId by rememberSaveable(category, reportIds) { mutableStateOf(latest?.id) }
    val requested = reports.firstOrNull { it.id == selectedId } ?: latest
    val report = reports.firstOrNull { it.id == displayedId } ?: requested
    val requestedIndex = reports.indexOf(requested)
    val switching = requested?.id != report?.id
    val viewerContext = androidx.compose.ui.platform.LocalContext.current
    val selectedIndex = reports.indexOf(report)
    val dateLabels = remember(reports) {
        val dates = reports.map {
            if (AlbumOrganization.hasReliableReportDate(it)) AlbumPresentation.dayTitle(it.examDate) else "日期待确认"
        }
        val totals = dates.groupingBy { it }.eachCount()
        val seen = mutableMapOf<String, Int>()
        dates.map { date ->
            if (totals.getValue(date) == 1) date
            else {
                val number = seen.getOrDefault(date, 0) + 1
                seen[date] = number
                "$date · $number"
            }
        }
    }
    val dateListState = rememberLazyListState(initialFirstVisibleItemIndex = selectedIndex.coerceAtLeast(0))
    LaunchedEffect(selectedIndex) {
        if (selectedIndex >= 0 && dateListState.layoutInfo.visibleItemsInfo.none { it.index == selectedIndex }) {
            dateListState.scrollToItem(selectedIndex)
        }
    }
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { ScreenTopBar("${category}对比", onBack) },
    ) { padding ->
        if (report == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { Text("这里还没有检查单") }
        } else Column(Modifier.fillMaxSize().padding(padding)) {
            val target = requireNotNull(requested)
            Row(Modifier.fillMaxWidth().padding(end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                LazyRow(Modifier.weight(1f), state = dateListState,
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(reports, key = { _, entry -> entry.id }) { index, entry ->
                        FilterChip(selected = entry.id == report.id, onClick = { selectedId = entry.id },
                            label = { Text(dateLabels[index]) })
                    }
                }
                Text("${selectedIndex + 1} / ${reports.size}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ReportImageNavigator(
                file = repository.reportFile(target),
                previousEnabled = !switching && requestedIndex > 0,
                nextEnabled = !switching && requestedIndex < reports.lastIndex,
                onPrevious = { selectedId = reports[requestedIndex - 1].id },
                onNext = { selectedId = reports[requestedIndex + 1].id },
                onDisplayed = { displayedId = target.id },
                onFailure = {
                    selectedId = report.id
                    android.widget.Toast.makeText(viewerContext, "原图暂时无法显示", android.widget.Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp),
            )

        }
    }
}
