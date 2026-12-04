package com.sam.closedloop.album.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.sam.closedloop.album.data.BackupInspection
import com.sam.closedloop.album.data.RecordsRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(repository: RecordsRepository, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null) {
    val state by repository.state.collectAsStateWithLifecycle()
    val dataLoadIssue by repository.dataLoadIssue.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var working by remember { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<Uri?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var incompleteBackup by remember { mutableStateOf<BackupInspection?>(null) }
    var exportPartial by remember { mutableStateOf(false) }
    val storageBytes by produceState(0L, state.reports) {
        value = withContext(Dispatchers.IO) { state.reports.sumOf { repository.reportFile(it).length() } }
    }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        working = true
        scope.launch {
            runCatching { repository.exportTo(uri, allowPartial = exportPartial) }
                .onSuccess { result ->
                    val message = if (result.isComplete) {
                        "完整备份已导出，共 ${result.reportsExported} 份报告"
                    } else {
                        "部分备份已导出：包含 ${result.reportsExported} 份，跳过 ${result.reportsSkipped} 份缺失原图"
                    }
                    snackbar.showSnackbar(message)
                    working = false
                }
                .onFailure { snackbar.showSnackbar(it.message ?: "导出失败"); working = false }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pendingImport = uri
    }

    Scaffold(
        modifier = modifier,
        topBar = { ScreenTopBar("相册管理", onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Text("检查单仅保存在本机", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            dataLoadIssue?.let { issue ->
                item {
                    InfoStrip(
                        "本地资料读取异常",
                        "应用没有覆盖异常资料，安全副本 ${issue.preservedFileName ?: "未能创建"}。请优先从完整备份恢复。",
                    )
                }
            }
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("本地相册", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        SettingValue("糖友", com.sam.closedloop.data.UserPreferencesStore.profile(androidx.compose.ui.platform.LocalContext.current).name.ifBlank { "未填写" })
                        SettingValue("原始报告", "${state.reports.size} 份")
                        SettingValue("原图占用", formatBytes(storageBytes))
                    }
                }
            }
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("完整备份", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "包含原图、日期和分类，可用于换机恢复。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            enabled = !working,
                            onClick = {
                                working = true
                                scope.launch {
                                    runCatching { repository.inspectBackup() }
                                        .onSuccess { inspection ->
                                            working = false
                                            if (inspection.isComplete) {
                                                exportPartial = false
                                                exportLauncher.launch(backupFileName(partial = false))
                                            } else {
                                                incompleteBackup = inspection
                                            }
                                        }
                                        .onFailure {
                                            snackbar.showSnackbar(it.message ?: "无法检查备份完整性")
                                            working = false
                                        }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (working) CircularProgressIndicator(Modifier.height(20.dp)) else Text("导出完整备份")
                        }
                        OutlinedButton(
                            enabled = !working,
                            onClick = { importLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("从备份恢复") }
                    }
                }
            }
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "危险操作",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            "清空数据",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Text(
                            "删除全部报告、分类信息和应用内保存的原图，恢复为纯净状态。手机相册里的原图不会被删除。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        OutlinedButton(
                            enabled = !working && state.reports.isNotEmpty(),
                            onClick = { confirmClear = true },
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("清空全部本地资料") }
                    }
                }
            }

        }
    }

    pendingImport?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text("恢复这份备份？") },
            text = { Text("备份中的新记录会合并到当前资料；已有同一记录不会重复导入。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingImport = null
                    working = true
                    scope.launch {
                        runCatching { repository.importFrom(uri) }
                            .onSuccess { result ->
                                val prefix = if (result.wasPartialBackup) "已从部分备份恢复" else "已恢复"
                                snackbar.showSnackbar(
                                    "$prefix ${result.reportsAdded} 份报告、${result.categoryAssignmentsAdded} 条分类信息",
                                )
                                working = false
                            }
                            .onFailure { snackbar.showSnackbar(it.message ?: "恢复失败"); working = false }
                    }
                }) { Text("合并恢复") }
            },
            dismissButton = { TextButton(onClick = { pendingImport = null }) { Text("取消") } },
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("确认清空全部资料？") },
            text = {
                Text(
                    "将永久删除 ${state.reports.size} 份报告、${state.categoryAssignments.size} 条分类信息以及应用内原图。" +
                        "此操作不能撤销；手机相册中的图片不受影响。",
                )
            },
            confirmButton = {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        confirmClear = false
                        working = true
                        scope.launch {
                            runCatching { repository.clearAllData() }
                                .onSuccess { result ->
                                    snackbar.showSnackbar(
                                        "已清空 ${result.reportsDeleted} 份报告、${result.categoryAssignmentsDeleted} 条分类信息",
                                    )
                                    working = false
                                }
                                .onFailure {
                                    snackbar.showSnackbar(it.message ?: "清空失败")
                                    working = false
                                }
                        }
                    },
                ) { Text("确认永久清空") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } },
        )
    }

    incompleteBackup?.let { inspection ->
        AlertDialog(
            onDismissRequest = { incompleteBackup = null },
            title = { Text("无法生成完整备份") },
            text = {
                Text(
                    "发现 ${inspection.missingReports.size} 份应用内原图缺失。" +
                        "可以取消并检查资料，或明确导出其余 ${inspection.availableReports} 份为“部分备份”；" +
                        "部分备份不会冒充完整备份。",
                )
            },
            confirmButton = {
                TextButton(
                    enabled = inspection.availableReports > 0,
                    onClick = {
                        incompleteBackup = null
                        exportPartial = true
                        exportLauncher.launch(backupFileName(partial = true))
                    },
                ) { Text("导出部分备份") }
            },
            dismissButton = {
                TextButton(onClick = { incompleteBackup = null }) { Text("取消") }
            },
        )
    }




}

@Composable
private fun SettingValue(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontWeight = FontWeight.SemiBold)
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KB".format(Locale.ROOT, bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(Locale.ROOT, bytes / 1024.0 / 1024)
    else -> "%.2f GB".format(Locale.ROOT, bytes / 1024.0 / 1024 / 1024)
}

private fun backupFileName(partial: Boolean): String {
    val date = SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(Date())
    val marker = if (partial) "部分备份" else "备份"
    return "检查单${marker}_$date.labvault"
}
