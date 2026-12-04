package com.sam.closedloop.inventory

import android.graphics.Bitmap
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.sam.closedloop.R
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun InventoryTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme(
        primary = Color(0xFF70D5D7), onPrimary = Color(0xFF00383C), primaryContainer = Color(0xFF173F42),
        secondaryContainer = Color(0xFF173F42), onSecondaryContainer = Color(0xFFACECEE)
    ) else lightColorScheme(
        primary = Color(0xFF138D95), onPrimary = Color.White,
        primaryContainer = Color(0xFFE7F4F5), onPrimaryContainer = Color(0xFF14656A),
        secondaryContainer = Color(0xFFE7F4F5), onSecondaryContainer = Color(0xFF14656A),
        background = Color(0xFFF6F8FA), surface = Color.White,
        onSurface = Color(0xFF17202A), onSurfaceVariant = Color(0xFF687381),
        outlineVariant = Color(0xFFE4E9EE)
    )
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable
fun InventoryScreen(model: InventoryViewModel) {
    val items by model.items.collectAsStateWithLifecycle()
    val ready by model.ready.collectAsStateWithLifecycle()
    val error by model.error.collectAsStateWithLifecycle()
    var customize by rememberSaveable { mutableStateOf(false) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    val unread by model.unread.collectAsStateWithLifecycle()
    val foregroundError by InventoryForeground.failure.collectAsStateWithLifecycle()
    var requestedItem by rememberSaveable { mutableStateOf<String?>(null) }
    var focusDaysOnOpen by rememberSaveable { mutableStateOf(false) }
    val pageState = rememberSaveableStateHolder()
    val context = LocalContext.current
    val sounds = remember { InventorySounds(context.applicationContext) }
    DisposableEffect(sounds) { onDispose { sounds.close() } }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(error) { error?.let { snackbar.showSnackbar(it); model.clearError() } }
    BackHandler(customize || showHistory) { if (showHistory) showHistory = false else customize = false }

    Scaffold(containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (showHistory) "库存记录" else "耗材管家", fontSize = 23.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = { showHistory = !showHistory }) {
                    Text(if (showHistory) "返回库存" else if (unread > 0) "记录 · $unread 条新" else "记录")
                }
            }
            if (showHistory) {
                InventoryHistoryScreen(model)
                return@Column
            }
            foregroundError?.let { Text(it, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
            if (unread > 0) Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                .clickable { showHistory = true }, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                Text("有 $unread 条自动扣减 / 计划提醒，查看记录 ›", Modifier.padding(14.dp), fontSize = 13.sp)
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .35f))
                .padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("库存", "自定义").forEachIndexed { index, label ->
                    val selected = customize == (index == 1)
                    Surface(modifier = Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).clickable { customize = index == 1 },
                        shape = RoundedCornerShape(9.dp), color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent) {
                        Text(label, Modifier.padding(vertical = 10.dp), fontSize = 14.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
            if (!ready) {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    Text(if (error == null) "正在读取库存" else "库存暂时无法读取")
                    TextButton(onClick = model::load) { Text("重试") }
                }
            } else if (customize) {
                pageState.SaveableStateProvider("definition") {
                    DefinitionEditor(items, model, requestedItem, focusDaysOnOpen,
                        onEditRequestHandled = { requestedItem = null }) { customize = false }
                }
            } else {
                InventoryList(items, model, sounds, onEditItem = { id, focusDays ->
                    requestedItem = id
                    focusDaysOnOpen = focusDays
                    customize = true
                }) { customize = true }
            }
        }
    }
}

@Composable
private fun ColumnScope.InventoryList(items: List<InventoryItem>, model: InventoryViewModel, sounds: InventorySounds, onEditItem: (String, Boolean) -> Unit, onNew: () -> Unit) {
    var pendingUse by remember { mutableStateOf<InventoryItem?>(null) }
    pendingUse?.let { item -> AlertDialog(onDismissRequest = { pendingUse = null },
        title = { Text("扣减「${item.name}」") },
        text = { Text("这是本期提前使用，还是计划外额外使用？提前使用会从现在起重新计算下一期，避免到期重复扣减。") },
        confirmButton = { TextButton(onClick = {
            model.shift(item.id, -1, true, item.nextDeductionAt); pendingUse = null
        }) { Text("本期提前使用") } },
        dismissButton = { Row {
            TextButton(onClick = { pendingUse = null }) { Text("取消") }
            TextButton(onClick = { model.shift(item.id, -1, false, item.nextDeductionAt); pendingUse = null }) { Text("额外使用") }
        } }) }
    var order by remember { mutableStateOf(InventoryOrdering.sorted(items).map { it.id }) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(items, dragging) {
        if (!dragging) {
            delay(650)
            order = InventoryOrdering.sorted(items).map { it.id }
        }
    }
    val indexed = items.associateBy { it.id }
    val ordered = order.mapNotNull(indexed::get) + items.filter { it.id !in order }
    Spacer(Modifier.height(12.dp))
    if (items.isEmpty()) {
        Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Text("先添加一件常用耗材", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Text("选张图，起个名，就能开始记库存", Modifier.padding(12.dp), fontSize = 13.sp)
            Button(onClick = onNew) { Text("自定义物品") }
        }
    } else {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(ordered, key = { it.id }) { item ->
                StockCard(item, model.photoLocation(item.photo), sounds,
                    modifier = Modifier.animateItem(), onEditItem = { focusDays -> onEditItem(item.id, focusDays) },
                    onDragging = { dragging = it }) { delta ->
                    if (delta == -1 && item.nextDeductionAt != null) pendingUse = item
                    else model.shift(item.id, delta)
                }
            }
        }
    }
}

@Composable
private fun StockCard(item: InventoryItem, photo: String, sounds: InventorySounds,
    modifier: Modifier, onEditItem: (Boolean) -> Unit, onDragging: (Boolean) -> Unit, onShift: (Int) -> Unit) {
    var drag by remember { mutableFloatStateOf(0f) }
    var offset by remember { mutableFloatStateOf(0f) }
    var thresholdReached by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var rebound by remember { mutableStateOf<Job?>(null) }
    var feedback by remember { mutableStateOf("") }
    var feedbackSequence by remember { mutableIntStateOf(0) }
    val threshold = with(LocalDensity.current) { 56.dp.toPx() }
    val maxTravel = with(LocalDensity.current) { 156.dp.toPx() }
    val haptics = LocalHapticFeedback.current
    val currentItem by rememberUpdatedState(item)
    val currentShift by rememberUpdatedState(onShift)
    val currentDragging by rememberUpdatedState(onDragging)
    val shift: (Int) -> Unit = { delta ->
        if (currentItem.shifted(delta).quantity != currentItem.quantity) {
            currentShift(delta)
            if (!(delta == -1 && currentItem.nextDeductionAt != null)) {
                feedback = if (delta > 0) "+1" else "−1"
                feedbackSequence++
            }
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    val currentAction by rememberUpdatedState(shift)
    LaunchedEffect(feedbackSequence) { delay(650); feedback = "" }
    val numberScale by animateFloatAsState(if (feedback.isEmpty()) 1f else 1.13f,
        animationSpec = spring(dampingRatio = .42f, stiffness = 550f), label = "inventoryQuantity")
    fun settle() {
        rebound?.cancel()
        rebound = scope.launch {
            animate(offset, 0f, animationSpec = spring(dampingRatio = .36f, stiffness = 330f)) { value, _ -> offset = value }
        }
    }
    val gestureModifier = Modifier
            .semantics(mergeDescendants = true) {
                contentDescription = "${item.name}，库存 ${item.quantity}，" +
                    (item.coverageDays()?.let { "预计够用 $it 天" } ?: "使用天数待设置")
                customActions = listOf(
                    CustomAccessibilityAction("减 1") { currentAction(-1); true },
                    CustomAccessibilityAction("加 1") { currentAction(1); true })
            }
            .pointerInput(item.id) {
                detectHorizontalDragGestures(
                    onDragStart = { currentDragging(true); rebound?.cancel(); drag = 0f; thresholdReached = false },
                    onDragCancel = { currentDragging(false); drag = 0f; settle() },
                    onDragEnd = {
                        currentDragging(false)
                        if (abs(drag) >= threshold) {
                            val delta = if (drag > 0) 1 else -1
                            currentAction(delta)
                            if (!(delta == -1 && currentItem.nextDeductionAt != null)) sounds.play(delta)
                        }
                        drag = 0f
                        settle()
                    },
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        drag += amount
                        val resistance = if (abs(offset) < maxTravel * .7f) 1f else 1.8f
                        offset = (offset + amount / resistance).coerceIn(-maxTravel, maxTravel)
                        val reached = abs(drag) >= threshold
                        if (reached && !thresholdReached) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        thresholdReached = reached
                    })
            }
    Box(modifier.fillMaxWidth().then(gestureModifier)) {
        if (abs(offset) > 4f) Text(if (offset > 0) "+1" else "−1",
            modifier = Modifier.align(if (offset > 0) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(horizontal = 14.dp).graphicsLayer { alpha = (abs(offset) / threshold).coerceIn(0f, 1f) },
            color = MaterialTheme.colorScheme.primary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().graphicsLayer {
                translationX = offset
                val stretch = (abs(offset) / maxTravel).coerceIn(0f, 1f) * .012f
                scaleX = 1f + stretch
                scaleY = 1f + stretch
            }.clip(RoundedCornerShape(16.dp))
            ) {
        Column {
        Row(Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            PhotoThumbnail(photo, Modifier.size(64.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${item.quantity}", modifier = Modifier.graphicsLayer { scaleX = numberScale; scaleY = numberScale }, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    Text(feedback, Modifier.padding(start = 6.dp), color = MaterialTheme.colorScheme.primary, fontSize = 16.sp)
                }
            }
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.widthIn(min = 72.dp, max = 130.dp)
                .heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp))
                .clickable(onClickLabel = "设置${item.name}的使用天数") { onEditItem(true) }
                .padding(vertical = 4.dp)) {
                Text(if (item.daysPerItem == null) "使用天数" else "预计够用", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(item.coverageDays()?.let { "$it 天" } ?: "待设置", fontWeight = FontWeight.SemiBold,
                    fontSize = if (item.daysPerItem == null) 16.sp else 22.sp)
            }
        }
        StockSchedule(item) { onEditItem(false) }
        }
    }
    }
}

@Composable
private fun StockSchedule(item: InventoryItem, onOpen: () -> Unit) {
    val nextAt = item.nextDeductionAt
    val paused = item.pauseReason != null || !item.autoDeductEnabled
    val label = when {
        nextAt != null -> "下次扣减 · ${inventoryTime(nextAt)}"
        item.pauseReason == "已手动暂停" -> item.pauseReason
        item.pauseReason != null -> "已暂停 · ${item.pauseReason}"
        paused -> "已暂停 · 自动扣减已关闭"
        item.daysPerItem == null -> "自动扣减 · 待设置使用天数"
        else -> "自动扣减 · 待设置下次时间"
    }
    HorizontalDivider(Modifier.padding(horizontal = 12.dp))
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clickable(onClickLabel = "查看${item.name}的扣减计划", onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, Modifier.weight(1f), fontSize = 12.sp,
            color = if (paused) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PhotoThumbnail(path: String?, modifier: Modifier) {
    val defaultImage = when (path) {
        null, InventoryDefaults.GENERIC_PHOTO -> R.drawable.ic_inventory_generic
        "builtin:sensor" -> R.drawable.ic_inventory_sensor
        "builtin:battery" -> R.drawable.ic_inventory_battery
        "builtin:infusion" -> R.drawable.ic_inventory_infusion
        "builtin:reservoir" -> R.drawable.ic_inventory_reservoir
        "builtin:insulin" -> R.drawable.ic_inventory_insulin
        "builtin:strips" -> R.drawable.ic_inventory_strips
        else -> null
    }
    val bitmap by produceState<Bitmap?>(null, path) {
        value = if (defaultImage != null) null else withContext(Dispatchers.IO) {
            path?.let { runCatching { InventoryImages.decode(File(it)) }.getOrNull() }
        }
    }
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center) {
        if (defaultImage != null) Image(painterResource(defaultImage), null, Modifier.fillMaxSize())
        else bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: Text("图片", color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
    }
}

@Composable
private fun DefinitionEditor(items: List<InventoryItem>, model: InventoryViewModel, requestedItem: String?,
    focusDaysOnOpen: Boolean, onEditRequestHandled: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var days by rememberSaveable { mutableStateOf("") }
    var photoPath by rememberSaveable { mutableStateOf<String?>(null) }
    var cropSource by rememberSaveable { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var autoDeduct by rememberSaveable { mutableStateOf(true) }
    var deductionAt by rememberSaveable { mutableLongStateOf(defaultInventoryDate()) }
    val selected = items.firstOrNull { it.id == selectedId }
    val daysFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    fun select(item: InventoryItem?) {
        photoPath?.let { File(it).delete() }
        photoPath = null
        selectedId = item?.id
        name = item?.name.orEmpty()
        days = item?.daysPerItem?.stripTrailingZeros()?.toPlainString().orEmpty()
        autoDeduct = item?.autoDeductEnabled ?: true
        deductionAt = item?.nextDeductionAt ?: defaultInventoryDate()
        message = null
    }

    LaunchedEffect(requestedItem, focusDaysOnOpen) {
        val target = requestedItem?.let { id -> items.firstOrNull { it.id == id } }
        if (target != null) {
            select(target)
            if (focusDaysOnOpen) {
                // Wait for the selected item's form to be composed before requesting the IME.
                withFrameNanos { }
                daysFocus.requestFocus()
                keyboard?.show()
            }
            onEditRequestHandled()
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            importing = true
            try {
                cropSource = withContext(Dispatchers.IO) { InventoryImages.copySelection(context, uri).absolutePath }
            } catch (_: Exception) { message = "图片无法读取，请重新选择（最大 32 MB）" }
            finally { importing = false }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text("我的物品", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { select(null) }, enabled = !saving && !importing) { Text("＋ 新建") }
        }
        items.chunked(3).forEach { group ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                group.forEach { item ->
                    FilterChip(selected = selectedId == item.id, onClick = { select(item) },
                        label = { Text(item.name, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.weight(1f), enabled = !saving && !importing)
                }
                repeat(3 - group.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(104.dp).clip(RoundedCornerShape(14.dp))
                    .clickable(enabled = !saving && !importing, onClickLabel = "编辑物品图片") {
                        try { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        catch (_: Exception) { message = "无法打开相册，请重试" }
                    }.semantics { contentDescription = "物品图片，点击编辑" }) {
                    PhotoThumbnail(photoPath ?: selected?.let { model.photoLocation(it.photo) }, Modifier.fillMaxSize())
                    Surface(Modifier.align(Alignment.BottomEnd).padding(4.dp).size(28.dp),
                        shape = RoundedCornerShape(9.dp), color = MaterialTheme.colorScheme.primary) {
                        Icon(painterResource(R.drawable.ic_inventory_edit), contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(6.dp))
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { if (it.length <= 40) name = it },
                    label = { Text("物品名称", fontSize = 12.sp) }, singleLine = true, enabled = !saving,
                    textStyle = LocalTextStyle.current.copy(fontSize = 15.sp),
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = days, onValueChange = { if (it.length <= 10) days = it },
                    label = { Text("每个能用多久", fontSize = 12.sp) }, suffix = { Text("天", fontSize = 13.sp) }, singleLine = true,
                    textStyle = LocalTextStyle.current.copy(fontSize = 15.sp),
                    placeholder = { Text("可稍后设置", fontSize = 12.sp) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), enabled = !saving,
                    modifier = Modifier.fillMaxWidth().focusRequester(daysFocus))
                }
            }
        }
        InventoryPlanFields(autoDeduct, deductionAt, days, !saving && !importing,
            onEnabled = { autoDeduct = it }, onDate = { deductionAt = it })
        if (importing) Text("正在读取图片…", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        message?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (selected != null) TextButton(onClick = { confirmDelete = true }, enabled = !saving && !importing) {
            Text("删除", color = MaterialTheme.colorScheme.error)
        }
        Button(onClick = {
            val duration = days.trim().toBigDecimalOrNull()
            when {
                name.isBlank() -> message = "请填写物品名称"
                days.isNotBlank() && (duration == null || duration.signum() <= 0 || duration > "36500".toBigDecimal() || duration.stripTrailingZeros().scale() > 1) ->
                    message = "使用天数请填写 0.1～36500，最多一位小数"
                autoDeduct && duration != null && deductionAt <= System.currentTimeMillis() -> message = "请选择未来的扣减时间"
                else -> scope.launch {
                    saving = true
                    try {
                        val saved = model.saveDefinition(selectedId, name, duration, photoPath?.let(::File),
                            updatePlan = true, nextDeductionAt = if (autoDeduct && duration != null) deductionAt else null,
                            autoDeductEnabled = autoDeduct)
                        if (saved != null) {
                            photoPath?.let { File(it).delete() }; photoPath = null
                            selectedId = saved
                            onSaved()
                        }
                    } finally { saving = false }
                }
            }
        }, enabled = !saving && !importing, shape = RoundedCornerShape(12.dp),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(if (saving) "正在保存…" else "保存") }
        }
    }

    if (confirmDelete && selected != null) AlertDialog(
        onDismissRequest = { if (!saving) confirmDelete = false },
        title = { Text("删除「${selected.name}」？") },
        text = { Text("这件物品及其扣减计划会删除，已有库存记录永久保留。") },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                scope.launch {
                    saving = true
                    try {
                        if (model.deleteItem(selected.id)) {
                            select(null)
                            confirmDelete = false
                        }
                    } finally { saving = false }
                }
            }) { Text("删除", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }, enabled = !saving) { Text("取消") } }
    )

    cropSource?.let { path ->
        CropDialog(path, onCancel = { File(path).delete(); cropSource = null }, onCropped = { file ->
            photoPath?.let { File(it).delete() }
            photoPath = file.absolutePath
            File(path).delete()
            cropSource = null
        })
    }
}

@Composable
private fun CropDialog(path: String, onCancel: () -> Unit, onCropped: (File) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bitmap by remember(path) { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var zoom by rememberSaveable(path) { mutableFloatStateOf(1f) }
    var horizontal by rememberSaveable(path) { mutableFloatStateOf(.5f) }
    var vertical by rememberSaveable(path) { mutableFloatStateOf(.5f) }
    LaunchedEffect(path) {
        bitmap = withContext(Dispatchers.IO) { runCatching { InventoryImages.decode(File(path)) }.getOrNull() }
        failed = bitmap == null
    }
    Dialog(onDismissRequest = { if (!saving) onCancel() }) {
        Surface(shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("裁剪物品图片", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("拖动调整位置，双指缩放", fontSize = 13.sp)
                bitmap?.let { source ->
                    val image = remember(source) { source.asImageBitmap() }
                    Canvas(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp))
                        .pointerInput(source) {
                            detectTransformGestures { _, pan, scale, _ ->
                                zoom = (zoom * scale).coerceIn(1f, 5f)
                                val side = minOf(source.width, source.height) / zoom
                                val pixelsPerScreenPixel = side / size.width
                                val xRange = source.width - side
                                val yRange = source.height - side
                                if (xRange > 0) horizontal = (horizontal - pan.x * pixelsPerScreenPixel / xRange).coerceIn(0f, 1f)
                                if (yRange > 0) vertical = (vertical - pan.y * pixelsPerScreenPixel / yRange).coerceIn(0f, 1f)
                            }
                        }) {
                        val side = (minOf(source.width, source.height) / zoom).toInt().coerceAtLeast(1)
                        val x = ((source.width - side) * horizontal).toInt().coerceIn(0, source.width - side)
                        val y = ((source.height - side) * vertical).toInt().coerceIn(0, source.height - side)
                        drawImage(image, srcOffset = IntOffset(x, y), srcSize = IntSize(side, side),
                            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                        for (index in 1..2) {
                            val p = size.width * index / 3f
                            drawLine(Color.White.copy(alpha = .45f), Offset(p, 0f), Offset(p, size.height))
                            drawLine(Color.White.copy(alpha = .45f), Offset(0f, p), Offset(size.width, p))
                        }
                    }
                    Slider(value = zoom, onValueChange = { zoom = it }, valueRange = 1f..5f, enabled = !saving,
                        modifier = Modifier.semantics { contentDescription = "裁剪缩放" })
                } ?: Text(if (failed) "图片无法读取，请重新选择" else "正在读取图片…")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onCancel, enabled = !saving) { Text("取消") }
                    Button(enabled = bitmap != null && !saving, onClick = {
                        val source = bitmap ?: return@Button
                        saving = true
                        scope.launch {
                            try {
                                val file = withContext(Dispatchers.IO) { InventoryImages.crop(context, source, zoom, horizontal, vertical) }
                                onCropped(file)
                            } catch (_: Exception) { failed = true }
                            finally { saving = false }
                        }
                    }) { Text(if (saving) "处理中…" else "使用图片") }
                }
                if (failed && bitmap != null) Text("图片处理失败，请重试", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
