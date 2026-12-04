package com.sam.closedloop.album

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.sam.closedloop.album.data.RecordsRepository
import com.sam.closedloop.album.importing.ImportSessionManager
import com.sam.closedloop.album.ui.AlbumScreen
import com.sam.closedloop.album.ui.LabVaultTheme

/** Created only when the album is opened; no OCR or repository work on glucose startup. */
class AlbumPageController(activity: ComponentActivity, view: ComposeView) {
    private val repository = RecordsRepository(activity.applicationContext)
    private val imports = ImportSessionManager.get(activity.applicationContext)
    private var pageVisible by mutableStateOf(false)

    init {
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        view.setContent {
            val pages = rememberSaveableStateHolder()
            // Dispose hidden screen back handlers and dialogs while preserving navigation state.
            if (pageVisible) pages.SaveableStateProvider("album") {
                LabVaultTheme { AlbumScreen(repository, imports) }
            }
        }
    }

    fun setVisible(value: Boolean) { pageVisible = value }
}
