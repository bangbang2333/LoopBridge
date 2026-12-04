package com.sam.closedloop.inventory

import org.junit.Assert.assertEquals
import org.junit.Test

class InventoryOrderingTest {
    private fun item(id: String, count: Int, days: String?) =
        InventoryItem(id, id, days?.toBigDecimal(), count, "builtin:sensor")

    @Test fun coverageFirstThenQuantityAndUnknownCoverageByQuantity() {
        val items = listOf(item("unknownSmall", 2, null), item("short", 17, "2"),
            item("long", 13, "10"), item("sameCoverageMoreStock", 26, "5"), item("unknownLarge", 11, null))
        assertEquals(listOf("sameCoverageMoreStock", "long", "short", "unknownLarge", "unknownSmall"),
            InventoryOrdering.sorted(items).map { it.id })
    }

    @Test fun zeroStockLastAndTiesKeepExistingOrder() {
        val items = listOf(item("zeroKnown", 0, "14"), item("first", 3, null),
            item("second", 3, null), item("zeroUnknown", 0, null))
        assertEquals(listOf("first", "second", "zeroKnown", "zeroUnknown"),
            InventoryOrdering.sorted(items).map { it.id })
    }
}
