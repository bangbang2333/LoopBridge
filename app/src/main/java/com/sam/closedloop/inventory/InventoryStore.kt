package com.sam.closedloop.inventory

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.AtomicFile
import java.io.File
import java.util.UUID

/** Append-only ledger. Snapshot, schedule, and records always commit together. No history pruning. */
class InventoryStore(context: Context) {
    private val directory = File(context.noBackupFilesDir, "inventory").apply { mkdirs() }
    private val helper = object : SQLiteOpenHelper(context.applicationContext,
        File(directory, "ledger.db").absolutePath, null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE state (id INTEGER PRIMARY KEY CHECK(id=1), payload TEXT NOT NULL)")
            db.execSQL("CREATE TABLE records (sequence INTEGER PRIMARY KEY AUTOINCREMENT, event_key TEXT NOT NULL UNIQUE, item_id TEXT NOT NULL, item_name TEXT NOT NULL, type TEXT NOT NULL, before_count INTEGER NOT NULL, after_count INTEGER NOT NULL, occurred_at INTEGER NOT NULL, planned_at INTEGER, note TEXT NOT NULL, reverses TEXT UNIQUE, seen INTEGER NOT NULL DEFAULT 1, period_start_at INTEGER, period_end_at INTEGER)")
            db.execSQL("CREATE INDEX record_unread ON records(seen)")
            // Keep the old file untouched as a migration fallback; never reimport after commit.
            val legacy = AtomicFile(File(directory, "items.json"))
            val text = try { legacy.openRead().bufferedReader().use { it.readText() } }
                catch (e: java.io.FileNotFoundException) { if (legacy.baseFile.exists()) throw e else null }
            val items = InventoryCodec.decode(text).items
            saveState(db, items)
            val now = System.currentTimeMillis()
            items.forEach { insert(db, InventoryRecord(itemId = it.id, itemName = it.name,
                type = "OPENING", before = it.quantity, after = it.quantity, occurredAt = now,
                note = "开始记录时的库存；此前的变动未追溯")) }
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            require(oldVersion == 1 && newVersion == 2)
            db.execSQL("ALTER TABLE records ADD COLUMN period_start_at INTEGER")
            db.execSQL("ALTER TABLE records ADD COLUMN period_end_at INTEGER")
            val recovered = mutableListOf<Pair<String, Pair<Long, Long>>>()
            db.rawQuery("SELECT event_key, planned_at, note FROM records WHERE type='AUTO' AND planned_at IS NOT NULL", null).use { cursor ->
                while (cursor.moveToNext()) InventoryLedger.legacyPeriod(cursor.getLong(1), cursor.getString(2))?.let {
                    recovered += cursor.getString(0) to it
                }
            }
            recovered.forEach { (key, range) ->
                db.execSQL("UPDATE records SET period_start_at=?, period_end_at=? WHERE event_key=?", arrayOf(range.first, range.second, key))
            }
            db.execSQL("UPDATE records SET period_start_at=(SELECT o.period_start_at FROM records o WHERE o.event_key=records.reverses), period_end_at=(SELECT o.period_end_at FROM records o WHERE o.event_key=records.reverses) WHERE type='UNDO'")
        }
    }

    private fun read(db: SQLiteDatabase): List<InventoryItem> =
        db.rawQuery("SELECT payload FROM state WHERE id=1", null).use {
            check(it.moveToFirst()); InventoryCodec.decode(it.getString(0)).items
        }

    fun read(): List<InventoryItem> = read(helper.writableDatabase)

    private fun saveState(db: SQLiteDatabase, items: List<InventoryItem>) {
        db.insertWithOnConflict("state", null, ContentValues().apply {
            put("id", 1); put("payload", InventoryCodec.encode(items))
        }, SQLiteDatabase.CONFLICT_REPLACE).also { check(it != -1L) }
    }

    private fun insert(db: SQLiteDatabase, record: InventoryRecord) {
        db.insertOrThrow("records", null, ContentValues().apply {
            put("event_key", record.key); put("item_id", record.itemId); put("item_name", record.itemName)
            put("type", record.type); put("before_count", record.before); put("after_count", record.after)
            put("period_start_at", record.periodStartAt); put("period_end_at", record.periodEndAt)
            put("occurred_at", record.occurredAt); put("planned_at", record.plannedAt); put("note", record.note)
            put("reverses", record.reverses); put("seen", if (record.type in listOf("AUTO", "PAUSE")) 0 else 1)
        })
    }

    internal fun mutate(change: (List<InventoryItem>) -> InventoryChange): InventoryChange {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val previous = read(db)
            val result = change(previous)
            if (result.items != previous) saveState(db, result.items)
            result.records.forEach { insert(db, it) }
            db.setTransactionSuccessful()
            return result
        } finally { db.endTransaction() }
    }

    internal fun undo(key: String, now: Long) = mutate { items ->
        val record = historyRecord(key) ?: error("找不到原记录")
        val item = items.firstOrNull { it.id == record.itemId } ?: error("物品已删除，原记录仍保留")
        val result = InventoryLedger.undo(item, record, now)
        InventoryChange(items.map { if (it.id == item.id) result.items.single() else it }, result.records)
    }

    private val recordQuery = "SELECT r.*, EXISTS(SELECT 1 FROM records u WHERE u.reverses=r.event_key) AS reversed FROM records r"
    private fun Cursor.record(): InventoryRecord {
        fun str(name: String) = getString(getColumnIndexOrThrow(name))
        fun number(name: String) = getLong(getColumnIndexOrThrow(name))
        return InventoryRecord(str("event_key"), str("item_id"), str("item_name"), str("type"),
            number("before_count").toInt(), number("after_count").toInt(), number("occurred_at"),
            if (isNull(getColumnIndexOrThrow("planned_at"))) null else number("planned_at"),
            str("note"), if (isNull(getColumnIndexOrThrow("reverses"))) null else str("reverses"),
            number("sequence"), number("reversed") != 0L,
            if (isNull(getColumnIndexOrThrow("period_start_at"))) null else number("period_start_at"),
            if (isNull(getColumnIndexOrThrow("period_end_at"))) null else number("period_end_at"))
    }
    private fun historyRecord(key: String): InventoryRecord? = helper.writableDatabase.rawQuery(
        "$recordQuery WHERE r.event_key=?", arrayOf(key)).use { if (it.moveToFirst()) it.record() else null }

    fun history(beforeSequence: Long = Long.MAX_VALUE, limit: Int = 50): List<InventoryRecord> =
        helper.writableDatabase.rawQuery("$recordQuery WHERE r.sequence < ? ORDER BY r.sequence DESC LIMIT ?",
            arrayOf(beforeSequence.toString(), limit.coerceAtLeast(1).toString())).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.record()) }
        }

    fun unreadCount(): Int = helper.writableDatabase.rawQuery("SELECT COUNT(*) FROM records WHERE seen=0", null)
        .use { it.moveToFirst(); it.getInt(0) }

    fun markSeen(throughSequence: Long) {
        helper.writableDatabase.execSQL("UPDATE records SET seen=1 WHERE sequence<=? AND seen=0", arrayOf(throughSequence))
    }

    fun close() { helper.close() }

    fun photoFile(name: String): File {
        require(name.matches(Regex("[a-f0-9-]+\\.jpg")))
        return File(directory, name)
    }

    fun importPhoto(source: File): String {
        val name = "${UUID.randomUUID()}.jpg"
        val output = photoFile(name)
        try { source.copyTo(output) } catch (error: Throwable) { output.delete(); throw error }
        return name
    }

    fun deleteUnreferencedPhoto(name: String, items: List<InventoryItem>) {
        if (!InventoryDefaults.isDefaultPhoto(name) && items.none { it.photo == name }) photoFile(name).delete()
    }
}
