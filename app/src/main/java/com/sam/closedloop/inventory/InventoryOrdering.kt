package com.sam.closedloop.inventory

object InventoryOrdering {
    fun sorted(items: List<InventoryItem>): List<InventoryItem> = items.sortedWith(
        compareByDescending<InventoryItem> { it.quantity > 0 }
            .thenByDescending { it.daysPerItem?.multiply(it.quantity.toBigDecimal()) }
            .thenByDescending { it.quantity }
    )
}
