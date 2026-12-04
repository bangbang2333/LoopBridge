package com.sam.closedloop.inventory

import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal

class InventoryDefaultsTest {
    @Test fun newItemWithoutPhotoKeepsGenericImageAfterReopening() {
        val item = InventoryItem("custom-item", "我的耗材", null)
        assertEquals(InventoryDefaults.GENERIC_PHOTO, item.photo)
        assertTrue(InventoryDefaults.isDefaultPhoto(item.photo))
        val reopened = InventoryCodec.decode(InventoryCodec.encode(listOf(item)))
        assertEquals(listOf(item), reopened.items)
        assertFalse(reopened.needsWrite)
    }

    @Test fun freshStoreHasSixReadyToCountItemsWithoutInventedDurations() {
        val decoded = InventoryCodec.decode(null)
        assertTrue(decoded.needsWrite)
        assertEquals(listOf("动态血糖仪", "7 号电池", "管路耗材", "储药器", "胰岛素", "血糖试纸"),
            decoded.items.map { it.name })
        decoded.items.forEach {
            assertEquals(0, it.quantity)
            assertTrue(InventoryDefaults.isDefaultPhoto(it.photo))
            assertNull(it.daysPerItem)
            assertNull(it.shifted(1).coverageDays())
            assertEquals(1, it.shifted(1).quantity)
        }
    }

    @Test fun upgradePreservesPersonalPhotoCountAndDurationWithoutDuplicateSensor() {
        val old = """{"version":1,"items":[{"id":"custom-sensor","name":"Sensor","days":"14","quantity":9,"photo":"abc.jpg"}]}"""
        val upgraded = InventoryCodec.decode(old)
        assertTrue(upgraded.needsWrite)
        assertEquals(6, upgraded.items.size)
        assertEquals(InventoryItem("custom-sensor", "Sensor", BigDecimal("14"), 9, "abc.jpg"), upgraded.items.first())
        val reopened = InventoryCodec.decode(InventoryCodec.encode(upgraded.items))
        assertFalse(reopened.needsWrite)
        assertEquals(upgraded.items, reopened.items)
    }

    @Test fun editedDefaultKeepsUserPhotoAndNameAfterReopeningWithoutReseeding() {
        val original = InventoryCodec.decode(null).items
        val changed = original.map { if (it.id == "default-battery")
            it.copy(name = "我的电池", quantity = 7, photo = "abc.jpg", daysPerItem = BigDecimal("5")) else it }
        val reopened = InventoryCodec.decode(InventoryCodec.encode(changed))
        assertEquals(changed, reopened.items)
        assertFalse(reopened.needsWrite)
        assertEquals("35", reopened.items.first { it.id == "default-battery" }.coverageDays())
    }

    @Test(expected = IllegalArgumentException::class)
    fun unsupportedDataNeverTurnsIntoEmptyDefaultInventory() {
        InventoryCodec.decode("""{"version":99,"items":[]}""")
    }

    @Test fun deletedStarterIsNotRestoredOnReopen() {
        val items = InventoryCodec.decode(null).items.filterNot { it.id == "default-battery" }
        val reopened = InventoryCodec.decode(InventoryCodec.encode(items))
        assertFalse(reopened.needsWrite)
        assertEquals(items, reopened.items)
        assertFalse(reopened.items.any { it.id == "default-battery" })
    }

    @Test fun deletingAllStartersLeavesAnEmptyInventoryAfterRestart() {
        val reopened = InventoryCodec.decode(InventoryCodec.encode(emptyList()))
        assertFalse(reopened.needsWrite)
        assertTrue(reopened.items.isEmpty())
    }
    @Test fun autoDeductDefaultsOnAndExplicitOffSurvivesRestart() {
        val item = InventoryItem("new", "新耗材", null)
        assertTrue(item.autoDeductEnabled)
        assertNull(item.nextDeductionAt)
        val off = item.copy(autoDeductEnabled = false)
        assertFalse(InventoryCodec.decode(InventoryCodec.encode(listOf(off))).items.single().autoDeductEnabled)
    }
}
