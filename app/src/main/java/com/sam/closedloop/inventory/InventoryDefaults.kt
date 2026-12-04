package com.sam.closedloop.inventory

/** Starter items are editable; their usage duration must come from the user. */
object InventoryDefaults {
    const val GENERIC_PHOTO = "builtin:generic"
    private data class Template(val key: String, val name: String, val aliases: Set<String>)

    private val templates = listOf(
        Template("sensor", "动态血糖仪", setOf("传感器", "动态血糖传感器", "cgm", "sensor")),
        Template("battery", "7 号电池", setOf("7号电池", "七号电池", "aaa电池")),
        Template("infusion", "管路耗材", setOf("输注器", "输注管路", "管路")),
        Template("reservoir", "储药器", emptySet()),
        Template("insulin", "胰岛素", setOf("速效胰岛素")),
        Template("strips", "血糖试纸", setOf("试纸"))
    )

    private fun normalized(name: String) = name.filterNot(Char::isWhitespace).lowercase(java.util.Locale.ROOT)

    fun isDefaultPhoto(photo: String): Boolean = photo == GENERIC_PHOTO || templates.any { photo == "builtin:${it.key}" }

    /** Called once when migrating v1 or creating a store; never reset existing definitions or counts. */
    fun addMissing(existing: List<InventoryItem>): List<InventoryItem> {
        val missing = templates.filter { template ->
            val names = (template.aliases + template.name).map(::normalized).toSet()
            existing.none { it.id == "default-${template.key}" || normalized(it.name) in names }
        }.map { template ->
            InventoryItem("default-${template.key}", template.name, null, photo = "builtin:${template.key}")
        }
        return existing + missing
    }
}
