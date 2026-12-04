package com.sam.closedloop.album.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sam.closedloop.album.data.ProjectTaxonomy
import com.sam.closedloop.album.data.ProjectCategory

@Composable
fun CategoryGroupSummary(
    names: List<String>,
    needsReview: Set<String> = emptySet(),
    onEdit: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (names.isEmpty()) {
        Text(
            "其他",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier,
        )
        return
    }
    val visible = names.distinct().take(3)
    val hiddenCount = names.distinct().size - visible.size
    val label = buildString {
        append(visible.joinToString(" · "))
        if (hiddenCount > 0) append(" · +${hiddenCount}类")
    }
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = MaterialTheme.shapes.small,
        modifier = modifier.then(if (onEdit == null) Modifier else Modifier.clickable(onClick = onEdit)),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryTagSummary(
    names: List<String>,
    needsReview: Set<String> = emptySet(),
    onEdit: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (names.isEmpty()) {
        Text(
            "其他",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier,
        )
        return
    }
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        names.distinct().forEach { name ->
            AssistChip(
                onClick = { onEdit?.invoke() },
                enabled = onEdit != null,
                label = {
                    Text(name, maxLines = 1)
                },
            )
        }
    }
}

@Composable
fun CategoryEditorDialog(
    available: List<ProjectCategory>,
    selected: Set<String>,
    needsReview: Set<String> = emptySet(),
    title: String = "调整分类",
    onDismiss: () -> Unit,
    onSave: (Set<String>) -> Unit,
) {
    val chosen = remember(selected) { mutableStateListOf<String>().apply { addAll(selected.sorted()) } }
    var customName by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    val allNames = (available.map { it.name } + chosen).distinct().filter {
        query.isBlank() || it.contains(query.trim(), ignoreCase = true)
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Scaffold(
                topBar = {
                    ScreenTopBar(title, onDismiss) {
                        TextButton(onClick = { onSave(chosen.toSet()) }) { Text("保存") }
                    }
                },
            ) { padding ->
                LazyColumn(
                    modifier = Modifier.padding(padding),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item {
                        InfoStrip(
                            "整理完整原图",
                            "选择这张检查单出现在哪些分类中。",
                        )
                    }
                    item {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            label = { Text("搜索类别") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            EditableDropdownField(
                                value = customName,
                                onValueChange = { customName = it.take(30) },
                                options = allNames,
                                label = "选择或输入类别",
                                onOptionSelected = { name ->
                                    if (chosen.none { it.equals(name, ignoreCase = true) }) chosen += name
                                    customName = ""
                                },
                                modifier = Modifier.weight(1f),
                            )
                            Button(
                                enabled = customName.isNotBlank(),
                                onClick = {
                                    val name = customName.trim()
                                    if (chosen.none { it.equals(name, ignoreCase = true) }) chosen += name
                                    customName = ""
                                },
                                modifier = Modifier.padding(top = 8.dp),
                            ) { Text("添加") }
                        }
                    }
                    item {
                        Text(
                            "已选 ${chosen.size} 个类别",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        CategoryTagSummary(
                            names = chosen,
                            needsReview = needsReview.intersect(chosen.toSet()),
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    items(allNames, key = { it }) { name ->
                        val checked = chosen.any { it.equals(name, ignoreCase = true) }
                        FilterChip(
                            selected = checked,
                            onClick = {
                                val existing = chosen.firstOrNull { it.equals(name, ignoreCase = true) }
                                if (existing != null) chosen.remove(existing) else chosen += name
                            },
                            label = { Text(name) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

/** Import-time editor. It exposes only album-level groups, never individual result rows. */
@Composable
fun ImportGroupEditorDialog(
    availableGroups: List<String>,
    selected: Set<String>,
    needsReview: Set<String> = emptySet(),
    onDismiss: () -> Unit,
    onSave: (Set<String>) -> Unit,
) {
    val chosen = remember(selected) { mutableStateListOf<String>().apply { addAll(ProjectTaxonomy.mutuallyExclusiveGroups(selected).sorted()) } }
    val allGroups = (availableGroups + chosen).map(ProjectTaxonomy::canonicalGroup).filter(String::isNotBlank).distinct()
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Scaffold(
                topBar = {
                    ScreenTopBar("调整分类", onDismiss) {
                        TextButton(onClick = { onSave(chosen.toSet()) }) { Text("保存") }
                    }
                },
            ) { padding ->
                LazyColumn(
                    modifier = Modifier.padding(padding),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item {
                        InfoStrip(
                            "选择图片所在分类",
                            "这里整理的是整张检查单，不用逐项选择报告里的指标。",
                        )
                    }
                    item {
                        Text("已选 ${chosen.size} 个分类", fontWeight = FontWeight.SemiBold)
                        CategoryGroupSummary(
                            names = chosen,
                            needsReview = needsReview.intersect(chosen.toSet()),
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    items(allGroups, key = { it }) { name ->
                        val checked = chosen.any { it.equals(name, ignoreCase = true) }
                        FilterChip(
                            selected = checked,
                            onClick = {
                                val existing = chosen.firstOrNull { it.equals(name, ignoreCase = true) }
                                if (existing != null) chosen.remove(existing) else chosen += name
                            },
                            label = { Text(name) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}
