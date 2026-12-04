package com.sam.closedloop.inventory

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.math.BigDecimal
import java.util.UUID

class InventoryViewModel(application: Application) : AndroidViewModel(application) {
    private val store by lazy { InventoryStore(application) }
    private val lock = Mutex()
    private val mutableItems = MutableStateFlow<List<InventoryItem>>(emptyList())
    val items = mutableItems.asStateFlow()
    private val mutableReady = MutableStateFlow(false)
    val ready = mutableReady.asStateFlow()
    private val mutableError = MutableStateFlow<String?>(null)
    val error = mutableError.asStateFlow()
    private val mutableHistory = MutableStateFlow<List<InventoryRecord>>(emptyList())
    val history = mutableHistory.asStateFlow()
    private val mutableUnread = MutableStateFlow(0)
    val unread = mutableUnread.asStateFlow()
    private val mutableMore = MutableStateFlow(false)
    val moreHistory = mutableMore.asStateFlow()
    private var historyLimit = 50

    init {
        viewModelScope.launch { InventoryForeground.revision.collect { load() } }
    }

    private suspend fun refresh() {
        val snapshot = withContext(Dispatchers.IO) {
            Triple(store.read(), store.history(limit = historyLimit + 1), store.unreadCount())
        }
        mutableItems.value = snapshot.first
        mutableHistory.value = snapshot.second.take(historyLimit)
        mutableMore.value = snapshot.second.size > historyLimit
        mutableUnread.value = snapshot.third
        mutableReady.value = true
    }

    fun load() {
        viewModelScope.launch { lock.withLock {
            try { refresh(); mutableError.value = null }
            catch (_: Exception) { mutableError.value = "库存读取失败，请重试；已有数据未改动" }
        } }
    }
    fun clearError() { mutableError.value = null }
    fun photoLocation(name: String): String = if (InventoryDefaults.isDefaultPhoto(name)) name
        else File(File(getApplication<Application>().noBackupFilesDir, "inventory"), name).absolutePath

    private fun change(block: (List<InventoryItem>) -> InventoryChange) {
        if (!mutableReady.value) return
        viewModelScope.launch { lock.withLock {
            try {
                withContext(Dispatchers.IO + NonCancellable) { store.mutate(block) }
                InventoryForeground.edited(getApplication())
                refresh()
            } catch (e: Exception) { mutableError.value = e.message?.takeIf { e is IllegalArgumentException }
                ?: "这次操作未完成，请检查库存记录后重试" }
        } }
    }

    fun shift(id: String, delta: Int, advancePlan: Boolean = false, expectedNextAt: Long? = null) = change { items ->
        val old = items.firstOrNull { it.id == id } ?: return@change InventoryChange(items)
        if (delta == -1) require(old.nextDeductionAt == expectedNextAt) { "计划已更新，请核对库存后重新操作" }
        var next = old.shifted(delta)
        if (next.quantity == old.quantity) return@change InventoryChange(items)
        if (delta == -1 && advancePlan) {
            require(old.nextDeductionAt != null) { "计划已暂停，请重新操作" }
            next = next.copy(nextDeductionAt = System.currentTimeMillis() + InventoryLedger.period(old))
        }
        if (next.quantity == 0 && next.nextDeductionAt != null) next = next.copy(nextDeductionAt = null,
            pauseReason = "库存为 0，请补货后重新设置日期", autoDeductEnabled = false)
        InventoryChange(items.map { if (it.id == id) next else it }, listOf(InventoryRecord(
            itemId = id, itemName = old.name, type = if (delta > 0) "ADD" else if (advancePlan) "EARLY" else "USE",
            before = old.quantity, after = next.quantity, occurredAt = System.currentTimeMillis(),
            plannedAt = if (advancePlan) old.nextDeductionAt else null,
            periodStartAt = if (advancePlan) old.nextDeductionAt?.minus(InventoryLedger.period(old)) else null,
            periodEndAt = if (advancePlan) old.nextDeductionAt else null,
            note = if (advancePlan) "本期提前使用；从现在起重新计算周期" else "手动调整库存")))
    }

    suspend fun savePlan(id: String, days: BigDecimal?, nextAt: Long?): Boolean = lock.withLock {
        try {
            withContext(Dispatchers.IO + NonCancellable) {
                store.mutate { items ->
                    val old = items.firstOrNull { it.id == id } ?: error("物品不存在")
                    val now = System.currentTimeMillis()
                    require(nextAt == null || (nextAt > now && days != null && days >= BigDecimal("0.1") &&
                        days <= BigDecimal("36500") && days.stripTrailingZeros().scale() <= 1)) { "请设置有效使用天数和未来的首次扣减时间" }
                    require(nextAt == null || old.quantity > 0) { "库存为 0，请先补货" }
                    val updated = old.copy(daysPerItem = days, nextDeductionAt = nextAt, autoDeductEnabled = nextAt != null,
                        planId = if (nextAt == null) old.planId else UUID.randomUUID().toString(),
                        pauseReason = if (nextAt == null) "已手动暂停" else null)
                    InventoryChange(items.map { if (it.id == id) updated else it }, listOf(InventoryRecord(
                        itemId = id, itemName = old.name, type = "PLAN", before = old.quantity,
                        after = old.quantity, occurredAt = now, plannedAt = nextAt,
                        note = if (nextAt == null) "关闭到期自动扣减" else "开启到期自动扣减；每 ${days?.stripTrailingZeros()?.toPlainString()} 天 1 件；保存时不扣库存")))
                }
            }
            InventoryForeground.edited(getApplication()); refresh(); true
        } catch (e: Exception) {
            mutableError.value = if (e is IllegalArgumentException) e.message else "计划未保存，请重试"
            false
        }
    }

    fun undo(record: InventoryRecord) {
        viewModelScope.launch { lock.withLock {
            try {
                withContext(Dispatchers.IO + NonCancellable) { store.undo(record.key, System.currentTimeMillis()) }
                InventoryForeground.edited(getApplication()); refresh()
            } catch (e: Exception) { mutableError.value = if (e is IllegalArgumentException) e.message else "无法撤销；请检查物品是否还存在" }
        } }
    }

    fun markHistorySeen() {
        val through = mutableHistory.value.firstOrNull()?.sequence ?: return
        viewModelScope.launch { lock.withLock {
            try { withContext(Dispatchers.IO) { store.markSeen(through) }; mutableUnread.value = withContext(Dispatchers.IO) { store.unreadCount() } }
            catch (_: Exception) { mutableError.value = "已读状态保存失败，请重试" }
        } }
    }
    fun loadMoreHistory() {
        viewModelScope.launch { lock.withLock {
            try {
                val last = mutableHistory.value.lastOrNull()?.sequence ?: Long.MAX_VALUE
                val older = withContext(Dispatchers.IO) { store.history(last, 51) }
                mutableHistory.value += older.take(50)
                historyLimit = mutableHistory.value.size
                mutableMore.value = older.size > 50
            } catch (_: Exception) { mutableError.value = "较早记录读取失败，请重试" }
        } }
    }

    suspend fun saveDefinition(id: String?, name: String, days: BigDecimal?, stagedPhoto: File?,
        updatePlan: Boolean = false, nextDeductionAt: Long? = null, autoDeductEnabled: Boolean = true): String? =
        withContext(NonCancellable) { lock.withLock {
            if (!mutableReady.value) return@withLock null
            var imported: String? = null
            try {
                val resultId = withContext(Dispatchers.IO) {
                    imported = stagedPhoto?.let(store::importPhoto)
                    var savedId = ""
                    var previousPhoto: String? = null
                    store.mutate { items ->
                        val old = items.firstOrNull { it.id == id }
                        previousPhoto = old?.photo
                        if (updatePlan && nextDeductionAt != null) {
                            require(nextDeductionAt > System.currentTimeMillis() && days != null && days >= BigDecimal("0.1") &&
                                days <= BigDecimal("36500") && days.stripTrailingZeros().scale() <= 1) { "请设置有效使用天数和未来的扣减时间" }
                        }
                        val changedDuration = old?.nextDeductionAt != null && old.daysPerItem != days
                        val item = (old ?: InventoryItem(UUID.randomUUID().toString(), name.trim(), days))
                            .copy(name = name.trim(), daysPerItem = days, photo = imported ?: old?.photo ?: InventoryDefaults.GENERIC_PHOTO,
                                nextDeductionAt = if (updatePlan) nextDeductionAt else if (changedDuration) null else old?.nextDeductionAt,
                                autoDeductEnabled = if (updatePlan) autoDeductEnabled else if (changedDuration) false else old?.autoDeductEnabled ?: true,
                                planId = if (updatePlan && nextDeductionAt != null) UUID.randomUUID().toString() else old?.planId,
                                pauseReason = when {
                                    updatePlan && (nextDeductionAt != null || autoDeductEnabled) -> null
                                    updatePlan -> old?.pauseReason ?: "已手动暂停"
                                    changedDuration -> "使用天数已改变，请重新设置扣减日期"
                                    else -> old?.pauseReason
                                })
                        savedId = item.id
                        InventoryChange(if (old == null) items + item else items.map { if (it.id == old.id) item else it },
                            listOf(InventoryRecord(itemId = item.id, itemName = item.name, type = "EDIT",
                                before = item.quantity, after = item.quantity, occurredAt = System.currentTimeMillis(),
                                plannedAt = item.nextDeductionAt,
                                note = if (updatePlan && item.nextDeductionAt != null) "保存物品设置；每 ${days?.stripTrailingZeros()?.toPlainString()} 天自动扣减 1"
                                    else if (updatePlan && autoDeductEnabled) "保存物品设置；自动扣减已开启，待填写使用天数"
                                    else if (updatePlan && !autoDeductEnabled) "保存物品设置；已关闭自动扣减"
                                    else if (changedDuration) "修改使用天数；自动扣减已暂停" else "保存物品设置")))
                    }
                    runCatching { previousPhoto?.let { store.deleteUnreferencedPhoto(it, store.read()) } }
                    savedId
                }
                InventoryForeground.edited(getApplication()); refresh(); resultId
            } catch (_: Exception) {
                withContext(Dispatchers.IO) { runCatching { imported?.let { store.deleteUnreferencedPhoto(it, store.read()) } } }
                mutableError.value = "物品未保存，请检查内容后重试"
                null
            }
        } }

    suspend fun deleteItem(id: String): Boolean = withContext(NonCancellable) { lock.withLock {
        try {
            withContext(Dispatchers.IO) {
                var deletedPhoto: String? = null
                store.mutate { items ->
                    val old = items.firstOrNull { it.id == id } ?: return@mutate InventoryChange(items)
                    deletedPhoto = old.photo
                    InventoryChange(items.filterNot { it.id == id }, listOf(InventoryRecord(itemId = id,
                        itemName = old.name, type = "DELETE", before = old.quantity, after = old.quantity,
                        occurredAt = System.currentTimeMillis(), note = "删除物品及计划；历史记录永久保留")))
                }
                runCatching { deletedPhoto?.let { store.deleteUnreferencedPhoto(it, store.read()) } }
            }
            InventoryForeground.edited(getApplication()); refresh(); true
        } catch (_: Exception) { mutableError.value = "删除未完成，请重试"; false }
    } }
}
