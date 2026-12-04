package com.sam.closedloop.inventory

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

internal fun inventoryTime(time: Long, full: Boolean = true): String =
    SimpleDateFormat(if (full) "yyyy年M月d日 HH:mm" else "M月d日 HH:mm", Locale.CHINA).format(Date(time))

internal fun inventoryPeriod(record: InventoryRecord, full: Boolean = false): String? {
    val start = record.periodStartAt ?: return null
    val end = record.periodEndAt ?: return null
    val shortCycle = end - start < 86_400_000L
    val startFormat = if (full) { if (shortCycle) "yyyy年M月d日 HH:mm" else "yyyy年M月d日" }
        else if (shortCycle) "M/d HH:mm" else "M月d日"
    val endFormat = if (full) startFormat else if (shortCycle) "M/d HH:mm" else "M月d日"
    return SimpleDateFormat(startFormat, Locale.CHINA).format(Date(start)) + "—" + SimpleDateFormat(endFormat, Locale.CHINA).format(Date(end))
}

internal fun defaultInventoryDate(): Long = Calendar.getInstance().apply {
    add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 9); set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

/** Part of the item definition form; committed together by its single Save button. */
@Composable
internal fun InventoryPlanFields(enabled: Boolean, nextAt: Long, days: String, editable: Boolean,
    onEnabled: (Boolean) -> Unit, onDate: (Long) -> Unit) {
    val context = LocalContext.current
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text("到期自动扣减", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Switch(checked = enabled, onCheckedChange = onEnabled, enabled = editable)
            }
            if (enabled) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("下次扣减", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(enabled = editable, onClick = {
                        val calendar = Calendar.getInstance().apply { timeInMillis = nextAt }
                        DatePickerDialog(context, { _, year, month, day ->
                            calendar.set(year, month, day); onDate(calendar.timeInMillis)
                        }, calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH), calendar.get(Calendar.DAY_OF_MONTH)).show()
                    }) { Text(SimpleDateFormat("yyyy年M月d日", Locale.CHINA).format(Date(nextAt)), fontSize = 13.sp) }
                    TextButton(enabled = editable, onClick = {
                        val calendar = Calendar.getInstance().apply { timeInMillis = nextAt }
                        TimePickerDialog(context, { _, hour, minute ->
                            calendar.set(Calendar.HOUR_OF_DAY, hour); calendar.set(Calendar.MINUTE, minute)
                            calendar.set(Calendar.SECOND, 0); calendar.set(Calendar.MILLISECOND, 0); onDate(calendar.timeInMillis)
                        }, calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE), true).show()
                    }) { Text(SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(nextAt)), fontSize = 13.sp) }
                }
                Text(if (days.isBlank()) "填写每个能用多久后生效" else "每 $days 天自动扣减 1", Modifier.padding(bottom = 8.dp),
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun InventoryHistoryScreen(model: InventoryViewModel) {
    val records by model.history.collectAsStateWithLifecycle()
    val more by model.moreHistory.collectAsStateWithLifecycle()
    val items by model.items.collectAsStateWithLifecycle()
    var detailKey by rememberSaveable { mutableStateOf<String?>(null) }
    var undo by remember { mutableStateOf<InventoryRecord?>(null) }
    LaunchedEffect(records.firstOrNull()?.sequence) { model.markHistorySeen() }
    records.firstOrNull { it.key == detailKey }?.let { record ->
        AlertDialog(onDismissRequest = { detailKey = null },
            title = { Text(record.itemName) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(record.label + if (record.reversed) " · 已撤销" else "", color = MaterialTheme.colorScheme.primary)
                    Text("库存 ${record.before} → ${record.after}", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    val period = inventoryPeriod(record, true)
                    if (period != null) Text("使用周期\n$period", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    else if (record.type in listOf("AUTO", "EARLY", "USE", "UNDO")) Text("本条记录未记录使用周期", fontSize = 13.sp)
                    if (record.type == "AUTO" || record.type == "PAUSE") {
                        Text("入账于 ${inventoryTime(record.occurredAt)}", fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else if (period == null && record.type !in listOf("EARLY", "USE", "UNDO")) {
                        Text(SimpleDateFormat("yyyy年M月d日", Locale.CHINA).format(Date(record.occurredAt)), fontSize = 13.sp)
                    }
                    Text(record.note, fontSize = 13.sp)
                    record.reverses?.let { key -> records.firstOrNull { it.key == key }?.let {
                        Text("原扣减：${inventoryPeriod(it, true) ?: "周期未记录"}，库存 ${it.before} → ${it.after}", fontSize = 12.sp)
                    } }
                }
            },
            confirmButton = { TextButton(onClick = { detailKey = null }) { Text("关闭") } },
            dismissButton = {
                if (record.type == "AUTO" && !record.reversed && items.any { it.id == record.itemId }) {
                    TextButton(onClick = { detailKey = null; undo = record }) { Text("撤销本次") }
                }
            })
    }
    undo?.let { record -> AlertDialog(onDismissRequest = { undo = null },
        title = { Text("撤销这次自动扣减？") },
        text = { Text("为「${record.itemName}」返还 1 件，并暂停自动扣减。原记录保留，同时新增返还记录。") },
        confirmButton = { TextButton(onClick = { model.undo(record); undo = null }) { Text("返还并暂停") } },
        dismissButton = { TextButton(onClick = { undo = null }) { Text("取消") } }) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("最新在上 · 长期保留 · 点卡片看详情", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (records.isEmpty()) item { Text("暂无库存记录", Modifier.padding(vertical = 32.dp)) }
        items(records, key = { it.key }) { record ->
            Surface(Modifier.fillMaxWidth().clickable(onClickLabel = "查看记录详情") { detailKey = record.key },
                shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(record.itemName, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.width(12.dp))
                        Text(if (record.delta > 0) "+${record.delta}" else if (record.delta < 0) "−${-record.delta}" else "—",
                            fontWeight = FontWeight.Bold, fontSize = 20.sp, color = MaterialTheme.colorScheme.primary)
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${if (record.reversed) "已撤销" else record.label} · ${record.before} → ${record.after}",
                            Modifier.weight(1f), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.width(8.dp))
                        Text(inventoryPeriod(record) ?: if (record.type in listOf("AUTO", "EARLY", "USE", "UNDO")) "周期未记录"
                            else SimpleDateFormat("yyyy/MM/dd", Locale.CHINA).format(Date(record.occurredAt)),
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (more) item { TextButton(onClick = model::loadMoreHistory, modifier = Modifier.fillMaxWidth()) { Text("加载更早记录") } }
        item { Text("记录保存在本机，卸载或清除应用数据会删除。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
