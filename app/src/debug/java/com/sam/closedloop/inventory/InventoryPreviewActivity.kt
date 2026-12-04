package com.sam.closedloop.inventory

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal

/** Explicit debug-only demo entry. Never replaces existing user stock or reseeds a demo. */
class InventoryPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        InventoryForeground.install(application)
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                if (intent.getBooleanExtra("verify_inventory", false)) InventoryStoreVerification.run(this@InventoryPreviewActivity)
                if (intent.getBooleanExtra("seed_inventory_demo", false)) {
                    val store = InventoryStore(application)
                    try {
                        store.mutate { items ->
                            val now = System.currentTimeMillis()
                            val samples = listOf(
                                InventoryItem("demo-auto-sensor-20260916", "演示·传感器", BigDecimal("14"), 6,
                                    "builtin:sensor", now - 60_000, "demo-sensor-plan"),
                                InventoryItem("demo-auto-infusion-20260916", "演示·管路耗材", BigDecimal("3"), 4,
                                    "builtin:infusion", now + 90_000, "demo-infusion-plan")
                            ).filter { sample -> items.none { it.id == sample.id } }
                            InventoryChange(items + samples, samples.map { InventoryRecord(itemId = it.id,
                                itemName = it.name, type = "ADD", before = 0, after = it.quantity,
                                occurredAt = now, note = "演示假数据，仅用于查看自动扣减效果") })
                        }
                    } finally { store.close() }
                    InventoryForeground.edited(application)
                }
                if (intent.getBooleanExtra("arm_inventory_demo", false)) {
                    val store = InventoryStore(application)
                    try { store.mutate { items ->
                        val now = System.currentTimeMillis()
                        val id = "demo-auto-infusion-20260916"
                        val old = items.firstOrNull { it.id == id } ?: return@mutate InventoryChange(items)
                        val next = now + 45_000
                        InventoryChange(items.map { if (it.id == id) it.copy(nextDeductionAt = next,
                            planId = java.util.UUID.randomUUID().toString(), pauseReason = null) else it },
                            listOf(InventoryRecord(itemId = id, itemName = old.name, type = "PLAN",
                                before = old.quantity, after = old.quantity, occurredAt = now, plannedAt = next,
                                    note = "演示假数据：45 秒后自动扣减")))
                    } } finally { store.close() }
                    InventoryForeground.edited(application)
                }
            }
            val model = ViewModelProvider(this@InventoryPreviewActivity)[InventoryViewModel::class.java]
            setContent { InventoryTheme { InventoryScreen(model) } }
        }
    }
}
