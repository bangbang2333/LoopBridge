package com.sam.closedloop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SourceRowMappingContractTest {
    @Test
    fun everySupportedSourceHasItsOwnStableSettingsRow() {
        val projectDir = File(requireNotNull(System.getProperty("user.dir")))
        val surface = File(projectDir, "src/main/java/com/sam/closedloop/PrimarySurface.kt").readText()
        val layout = File(projectDir, "src/main/res/layout/activity_main.xml").readText()
        val rowIds = listOf(
            "sourceGuijiQ",
            "sourceGuijiD",
            "sourceGuijiHealth",
            "sourceOmron",
            "sourceOutai",
            "sourceYuwell",
            "sourceWeitai",
            "sourceWeitaiDongtai",
            "sourceSannuo",
            "sourceCofoe",
            "sourceWondfo",
            "sourceBeiwen"
        )

        rowIds.forEachIndexed { index, rowId ->
            assertTrue(layout.contains("android:id=\"@+id/$rowId\""))
            assertTrue(
                surface.contains(
                    "sources[$index] to ItemSourceRowBinding.bind(binding.$rowId.root)"
                )
            )
        }
        assertEquals(12, rowIds.size)
    }
}
