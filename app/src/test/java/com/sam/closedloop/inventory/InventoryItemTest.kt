package com.sam.closedloop.inventory

import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal

class InventoryItemTest {
    private fun item(quantity: Int = 0, days: String = "3") =
        InventoryItem("test", "输注器", BigDecimal(days), quantity, "a.jpg")

    @Test fun tenRightSwipesThenLeftPersistExactCountAndCoverage() {
        var stock = item()
        repeat(10) { stock = stock.shifted(1) }
        assertEquals(10, stock.quantity)
        assertEquals("30", stock.coverageDays())
        stock = stock.shifted(-1)
        assertEquals(9, stock.quantity)
        assertEquals("27", stock.coverageDays())
    }

    @Test fun zeroAndIntegerLimitNeverWrap() {
        assertEquals(0, item().shifted(-1).quantity)
        assertEquals(Int.MAX_VALUE, item(Int.MAX_VALUE).shifted(1).quantity)
    }

    @Test fun changingDefinitionPreservesStockAndSupportsFractionalDays() {
        val stock = item(8).copy(name = "新名称", daysPerItem = BigDecimal("0.5"))
        assertEquals(8, stock.quantity)
        assertEquals("4", stock.coverageDays())
        assertEquals("0.3", item(3, "0.1").coverageDays())
        assertEquals("0", item().coverageDays())
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidDurationRejected() { item(days = "0") }
}
