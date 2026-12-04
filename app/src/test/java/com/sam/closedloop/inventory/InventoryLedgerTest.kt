package com.sam.closedloop.inventory

import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal

class InventoryLedgerTest {
    private val due = 1_800_000_000_000L
    private val day = 86_400_000L
    private fun item(quantity: Int = 6) = InventoryItem("sensor", "传感器", BigDecimal("14"), quantity,
        "builtin:sensor", due, "plan-a")

    @Test fun beforeDeadlineDoesNothing() {
        val result = InventoryLedger.due(listOf(item()), due - 1)
        assertEquals(listOf(item()), result.items)
        assertTrue(result.records.isEmpty())
    }
    @Test fun dueAtBoundaryDeductsExactlyOnceAndKeepsOriginalCadence() {
        val result = InventoryLedger.due(listOf(item()), due)
        assertEquals(5, result.items.single().quantity)
        assertEquals(due + 14 * day, result.items.single().nextDeductionAt)
        assertEquals(-1, result.records.single().delta)
        assertTrue(InventoryLedger.due(result.items, due + 15_000).records.isEmpty())
    }
    @Test fun reopeningLateWithinOneCycleBackfillsAndRecordsBothTimes() {
        val now = due + 2 * day
        val result = InventoryLedger.due(listOf(item()), now)
        assertEquals(due, result.records.single().plannedAt)
        assertEquals(now, result.records.single().occurredAt)
        assertEquals(due + 14 * day, result.items.single().nextDeductionAt)
    }
    @Test fun multipleMissedCyclesPauseWithoutSilentlyConsumingStock() {
        val result = InventoryLedger.due(listOf(item()), due + 14 * day)
        assertEquals(6, result.items.single().quantity)
        assertNull(result.items.single().nextDeductionAt)
        assertEquals("PAUSE", result.records.single().type)
        assertTrue(InventoryLedger.due(result.items, due + 20 * day).records.isEmpty())
    }
    @Test fun zeroStockPausesAndNeverBecomesNegative() {
        val result = InventoryLedger.due(listOf(item(0)), due)
        assertEquals(0, result.items.single().quantity)
        assertNull(result.items.single().nextDeductionAt)
        assertEquals("PAUSE", result.records.single().type)
    }
    @Test fun lastItemDeductsAndPauses() {
        val result = InventoryLedger.due(listOf(item(1)), due)
        assertEquals(0, result.items.single().quantity)
        assertNull(result.items.single().nextDeductionAt)
        assertEquals("AUTO", result.records.single().type)
    }
    @Test fun fractionalUsageAndClockRollbackDoNotRepeatDeduction() {
        val original = item().copy(daysPerItem = BigDecimal("0.1"))
        val result = InventoryLedger.due(listOf(original), due)
        assertEquals(due + 8_640_000, result.items.single().nextDeductionAt)
        assertTrue(InventoryLedger.due(result.items, due - day).records.isEmpty())
    }
    @Test fun undoReturnsOneAgainstCurrentStockAndPausesRatherThanRestoringStaleCount() {
        val deducted = InventoryLedger.due(listOf(item()), due)
        val current = deducted.items.single().copy(quantity = 12)
        val result = InventoryLedger.undo(current, deducted.records.single(), due + day)
        assertEquals(13, result.items.single().quantity)
        assertNull(result.items.single().nextDeductionAt)
        assertEquals(deducted.records.single().key, result.records.single().reverses)
    }
    @Test(expected = IllegalArgumentException::class)
    fun alreadyReversedCannotBeUndoneAgain() {
        val result = InventoryLedger.due(listOf(item()), due)
        InventoryLedger.undo(result.items.single(), result.records.single().copy(reversed = true), due)
    }
    @Test fun v2MigrationKeepsCountsAndDoesNotEnablePlans() {
        val old = """{"version":2,"items":[{"id":"x","name":"传感器","days":"14","quantity":7,"photo":"builtin:sensor"}]}"""
        val decoded = InventoryCodec.decode(old)
        assertEquals(7, decoded.items.single().quantity)
        assertNull(decoded.items.single().nextDeductionAt)
        assertTrue(InventoryLedger.due(decoded.items, due).records.isEmpty())
    }
    @Test fun scheduleSurvivesSerializationAndRestart() {
        val decoded = InventoryCodec.decode(InventoryCodec.encode(listOf(item())))
        assertEquals(listOf(item()), decoded.items)
        val consumed = InventoryLedger.due(decoded.items, due)
        val reopened = InventoryCodec.decode(InventoryCodec.encode(consumed.items))
        assertTrue(InventoryLedger.due(reopened.items, due).records.isEmpty())
    }
    @Test fun delayedDeductionStoresPlannedUsagePeriodRatherThanProcessingDate() {
        val record = InventoryLedger.due(listOf(item()), due + 2 * day).records.single()
        assertEquals(due - 14 * day, record.periodStartAt)
        assertEquals(due, record.periodEndAt)
    }
    @Test fun undoKeepsOriginalPeriodEvenWhenItemDurationWasChanged() {
        val deducted = InventoryLedger.due(listOf(item()), due)
        val changed = deducted.items.single().copy(daysPerItem = BigDecimal("3"))
        val reversal = InventoryLedger.undo(changed, deducted.records.single(), due + day).records.single()
        assertEquals(due - 14 * day, reversal.periodStartAt)
        assertEquals(due, reversal.periodEndAt)
    }
    @Test fun historicalPeriodUsesRecordedDurationOnly() {
        assertEquals((due - 14 * day) to due, InventoryLedger.legacyPeriod(due, "按计划扣减，每 14 天 1 件"))
        assertEquals((due - 8_640_000) to due, InventoryLedger.legacyPeriod(due, "按计划扣减，每 0.1 天 1 件"))
        assertNull(InventoryLedger.legacyPeriod(due, "按计划扣减；库存为 0，已暂停"))
        assertNull(InventoryLedger.legacyPeriod(null, "每 14 天"))
    }
}
