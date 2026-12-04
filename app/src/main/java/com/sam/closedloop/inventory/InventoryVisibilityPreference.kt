package com.sam.closedloop.inventory

import android.content.Context

object InventoryVisibilityPreference {
    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences("inventory_visibility", Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = preferences(context).getBoolean("enabled", true)

    fun setEnabled(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean("enabled", enabled).apply()
    }
}
