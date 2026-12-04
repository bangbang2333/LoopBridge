package com.sam.closedloop.inventory

import java.math.BigDecimal
import java.util.UUID

data class InventoryRecord(
    val key: String = UUID.randomUUID().toString(),
    val itemId: String,
    val itemName: String,
    val type: String,
    val before: Int,
    val after: Int,
    val occurredAt: Long,
    val plannedAt: Long? = null,
    val note: String = "",
    val reverses: String? = null,
    val sequence: Long = 0,
    val reversed: Boolean = false,
    val periodStartAt: Long? = null,
    val periodEndAt: Long? = null
) {
    val delta get() = after - before
    val label get() = when (type) {
        "AUTO" -> "自动扣减"
        "ADD" -> "手动补货"
        "USE" -> "手动扣减"
        "EARLY" -> "提前使用本期"
        "UNDO" -> "撤销返还"
        "PAUSE" -> "计划暂停"
        "PLAN" -> "计划设置"
        "DELETE" -> "删除物品"
        "OPENING" -> "期初库存"
        else -> "物品设置"
    }
}

internal data class InventoryChange(val items: List<InventoryItem>, val records: List<InventoryRecord> = emptyList())

/** Pure scheduling policy. The store commits its result and ledger in one transaction. */
internal object InventoryLedger {
    fun period(item: InventoryItem): Long = requireNotNull(item.daysPerItem)
        .multiply(BigDecimal("86400000")).longValueExact().also { require(it > 0) }

    // Recover only from the immutable duration written on that historical record.
    // Never use today's item definition to invent an old usage period.
    fun legacyPeriod(plannedAt: Long?, note: String): Pair<Long, Long>? {
        if (plannedAt == null) return null
        val days = Regex("每 ([0-9]+(?:[.][0-9]+)?) 天").find(note)?.groupValues?.get(1)?.toBigDecimalOrNull() ?: return null
        if (days <= BigDecimal.ZERO || days > BigDecimal("36500")) return null
        return runCatching { Math.subtractExact(plannedAt, days.multiply(BigDecimal("86400000")).longValueExact()) to plannedAt }.getOrNull()
    }

    fun due(items: List<InventoryItem>, now: Long): InventoryChange {
        val records = mutableListOf<InventoryRecord>()
        val next = items.map { item ->
            val dueAt = item.nextDeductionAt ?: return@map item
            if (dueAt > now) return@map item
            val interval = period(item)
            val reason = when {
                item.quantity == 0 -> "库存为 0，请补货后重新设置日期"
                now - dueAt >= interval -> "已错过多个周期，请核对库存后重新设置日期"
                else -> null
            }
            val after = if (reason == null) item.quantity - 1 else item.quantity
            records += InventoryRecord(
                key = "due:${item.id}:${item.planId}:$dueAt", itemId = item.id, itemName = item.name,
                type = if (reason == null) "AUTO" else "PAUSE", before = item.quantity, after = after,
                occurredAt = now, plannedAt = dueAt,
                periodStartAt = Math.subtractExact(dueAt, interval), periodEndAt = dueAt,
                note = reason ?: if (after == 0) "按计划扣减；库存为 0，已暂停" else "按计划扣减，每 ${item.daysPerItem?.stripTrailingZeros()?.toPlainString()} 天 1 件"
            )
            item.copy(quantity = after, autoDeductEnabled = reason == null && after > 0,
                nextDeductionAt = if (reason != null || after == 0) null else Math.addExact(dueAt, interval),
                pauseReason = reason ?: if (after == 0) "库存为 0，请补货后重新设置日期" else null)
        }
        return InventoryChange(next, records)
    }

    fun undo(item: InventoryItem, record: InventoryRecord, now: Long): InventoryChange {
        require(record.type == "AUTO" && record.itemId == item.id && !record.reversed) { "这条记录不能撤销" }
        require(item.quantity < Int.MAX_VALUE) { "库存已达上限" }
        val updated = item.copy(quantity = item.quantity + 1, nextDeductionAt = null, autoDeductEnabled = false,
            pauseReason = "已撤销扣减，请重新设置日期")
        return InventoryChange(listOf(updated), listOf(InventoryRecord(itemId = item.id, itemName = item.name,
            type = "UNDO", before = item.quantity, after = updated.quantity, occurredAt = now,
            reverses = record.key, periodStartAt = record.periodStartAt, periodEndAt = record.periodEndAt,
            note = "返还自动扣减的 1 件；计划已暂停")))
    }
}
