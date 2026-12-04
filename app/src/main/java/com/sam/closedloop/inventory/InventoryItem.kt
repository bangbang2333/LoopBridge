package com.sam.closedloop.inventory

import java.math.BigDecimal
import java.math.RoundingMode

data class InventoryItem(
    val id: String,
    val name: String,
    val daysPerItem: BigDecimal?,
    val quantity: Int = 0,
    val photo: String = InventoryDefaults.GENERIC_PHOTO,
    val nextDeductionAt: Long? = null,
    val planId: String? = null,
    val pauseReason: String? = null,
    val autoDeductEnabled: Boolean = true
) {
    init {
        require(name.isNotBlank() && name.length <= 40)
        require(daysPerItem == null || (daysPerItem > BigDecimal.ZERO && daysPerItem <= BigDecimal("36500")))
        require(quantity >= 0)
        require(nextDeductionAt == null || (nextDeductionAt > 0 && daysPerItem != null && !planId.isNullOrBlank()))
    }

    fun shifted(delta: Int): InventoryItem {
        require(delta == -1 || delta == 1)
        return copy(quantity = (quantity.toLong() + delta).coerceIn(0, Int.MAX_VALUE.toLong()).toInt())
    }

    // Stock coverage, not a countdown: elapsed time never consumes inventory.
    fun coverageDays(): String? = daysPerItem?.multiply(BigDecimal(quantity))
        ?.setScale(1, RoundingMode.HALF_UP)?.stripTrailingZeros()?.toPlainString()
}
