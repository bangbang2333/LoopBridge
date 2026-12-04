package com.sam.closedloop.inventory

import android.content.Context
import android.content.ContextWrapper
import java.io.File
import java.math.BigDecimal
import java.util.UUID

/** On-device SQLite contract check, exclusively in a disposable private directory. */
internal object InventoryStoreVerification {
    fun run(context: Context) {
        val sandbox = File(context.cacheDir, "inventory-verification-${UUID.randomUUID()}").apply { mkdirs() }
        val isolated = object : ContextWrapper(context) {
            override fun getNoBackupFilesDir(): File = sandbox
        }
        val store = InventoryStore(isolated)
        val second = InventoryStore(isolated)
        val output = File(context.filesDir, "inventory-verification.txt")
        try {
            val legacy = File(sandbox, "inventory/items.json")
            legacy.writeText("""{"version":2,"items":[{"id":"verify","name":"测试","days":"14","quantity":6,"photo":"builtin:sensor"}]}""")
            check(store.read().single().quantity == 6)
            check(store.history().single().type == "OPENING")
            val now = System.currentTimeMillis()
            store.mutate { InventoryChange(it.map { item -> item.copy(nextDeductionAt = now, planId = "test") }) }
            val deducted = store.mutate { InventoryLedger.due(it, now) }
            check(deducted.items.single().quantity == 5)
            check(second.mutate { InventoryLedger.due(it, now) }.records.isEmpty())
            val auto = store.history().first()
            check(auto.type == "AUTO")
            // Actual SQLite UNIQUE failure after updating state must roll the state update back.
            check(runCatching { store.mutate { InventoryChange(it.map { item -> item.copy(quantity = 99) }, listOf(auto)) } }.isFailure)
            check(second.read().single().quantity == 5)
            store.undo(auto.key, now + 1)
            check(second.read().single().quantity == 6)
            check(runCatching { second.undo(auto.key, now + 2) }.isFailure)
            check(store.read().single().quantity == 6)
            check(store.history().first { it.key == auto.key }.reversed)
            store.mutate { InventoryChange(it, (1..1200).map { n -> InventoryRecord(itemId = "verify", itemName = "测试",
                type = "EDIT", before = 6, after = 6, occurredAt = now + n, note = "分页测试") }) }
            val first = store.history(limit = 50)
            val next = store.history(first.last().sequence, 50)
            check(first.size == 50 && next.size == 50 && first.last().sequence > next.first().sequence)
            check(store.history(limit = 1300).size == 1203)
            store.mutate { InventoryChange(emptyList()) }
            check(second.read().isEmpty())
            check(second.history(limit = 1300).size == 1203)
            check(legacy.exists())
            val migrationRoot = File(sandbox, "v1-migration").apply { mkdirs() }
            val migrationDirectory = File(migrationRoot, "inventory").apply { mkdirs() }
            val oldDb = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(File(migrationDirectory, "ledger.db"), null)
            try {
                oldDb.execSQL("CREATE TABLE state (id INTEGER PRIMARY KEY, payload TEXT NOT NULL)")
                oldDb.execSQL("CREATE TABLE records (sequence INTEGER PRIMARY KEY AUTOINCREMENT, event_key TEXT NOT NULL UNIQUE, item_id TEXT NOT NULL, item_name TEXT NOT NULL, type TEXT NOT NULL, before_count INTEGER NOT NULL, after_count INTEGER NOT NULL, occurred_at INTEGER NOT NULL, planned_at INTEGER, note TEXT NOT NULL, reverses TEXT UNIQUE, seen INTEGER NOT NULL DEFAULT 1)")
                oldDb.execSQL("INSERT INTO state VALUES(1, ?)", arrayOf(InventoryCodec.encode(listOf(InventoryItem("old", "旧物品", BigDecimal("3"), 5)))))
                oldDb.execSQL("INSERT INTO records(event_key,item_id,item_name,type,before_count,after_count,occurred_at,planned_at,note) VALUES(?,?,?,?,?,?,?,?,?)",
                    arrayOf("old-auto", "old", "旧物品", "AUTO", 6, 5, now, now - 60_000, "按计划扣减，每 14 天 1 件"))
                oldDb.version = 1
            } finally { oldDb.close() }
            val migrationStore = InventoryStore(object : ContextWrapper(context) { override fun getNoBackupFilesDir() = migrationRoot })
            try {
                check(migrationStore.read().single().quantity == 5)
                val migrated = migrationStore.history().single()
                check(migrated.periodEndAt == now - 60_000)
                check(migrated.periodStartAt == now - 60_000 - 14 * 86_400_000L)
                check(migrated.note == "按计划扣减，每 14 天 1 件")
            } finally { migrationStore.close() }
            output.writeText("PASS: schema v1-to-v2 immutable period migration; v2 migration; persisted schedule; duplicate foreground execution; SQLite rollback; single undo; 1203 permanent records; newest-first pagination; deletion retains ledger; legacy file preserved\n")
        } catch (error: Throwable) {
            output.writeText("FAIL: ${error.javaClass.simpleName}: ${error.message}\n")
        } finally { store.close(); second.close(); sandbox.deleteRecursively() }
    }
}
