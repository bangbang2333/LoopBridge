package com.sam.closedloop.inventory

import org.json.JSONArray
import org.json.JSONObject

internal object InventoryCodec {
    data class Decoded(val items: List<InventoryItem>, val needsWrite: Boolean)

    fun decode(text: String?): Decoded {
        if (text == null) return Decoded(InventoryDefaults.addMissing(emptyList()), true)
        val document = JSONObject(text)
        val version = document.getInt("version")
        require(version in 1..3)
        val array = document.getJSONArray("items")
        val items = List(array.length()) { index ->
            val item = array.getJSONObject(index)
            InventoryItem(item.getString("id"), item.getString("name"),
                if (item.isNull("days")) null else item.getString("days").toBigDecimal(),
                item.getInt("quantity"), item.getString("photo"),
                if (item.isNull("nextDeductionAt")) null else item.getLong("nextDeductionAt"),
                if (item.isNull("planId")) null else item.getString("planId"),
                if (item.isNull("pauseReason")) null else item.getString("pauseReason"),
                item.optBoolean("autoDeductEnabled", item.isNull("pauseReason")))
                .also { require(InventoryDefaults.isDefaultPhoto(it.photo) || it.photo.matches(Regex("[a-f0-9-]+\\.jpg"))) }
        }
        require(items.map { it.id }.distinct().size == items.size)
        return Decoded(if (version == 1) InventoryDefaults.addMissing(items) else items, version == 1)
    }

    fun encode(items: List<InventoryItem>): String {
        val array = JSONArray()
        items.forEach {
            array.put(JSONObject().put("id", it.id).put("name", it.name)
                .put("days", it.daysPerItem?.toPlainString() ?: JSONObject.NULL)
                .put("quantity", it.quantity).put("photo", it.photo)
                .put("nextDeductionAt", it.nextDeductionAt ?: JSONObject.NULL)
                .put("planId", it.planId ?: JSONObject.NULL)
                .put("pauseReason", it.pauseReason ?: JSONObject.NULL)
                .put("autoDeductEnabled", it.autoDeductEnabled))
        }
        return JSONObject().put("version", 3).put("items", array).toString()
    }
}
