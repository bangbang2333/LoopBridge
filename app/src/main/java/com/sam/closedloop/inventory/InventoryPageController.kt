package com.sam.closedloop.inventory

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.ViewModelProvider

class InventoryPageController(activity: ComponentActivity, view: ComposeView) {
    private var pageVisible by mutableStateOf(false)
    private val model = ViewModelProvider(activity)[InventoryViewModel::class.java]

    init {
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        view.setContent {
            val pages = rememberSaveableStateHolder()
            if (pageVisible) pages.SaveableStateProvider("inventory") {
                InventoryTheme { InventoryScreen(model) }
            }
        }
    }

    fun setVisible(value: Boolean) { pageVisible = value }
}
