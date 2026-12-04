package com.sam.closedloop.ui.home

import com.sam.closedloop.data.TrendUserEventKind
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrendUserEventContractTest {
    @Test
    fun `trend history accepts exactly the two confirmed user action kinds`() {
        assertEquals(
            listOf(TrendUserEventKind.SOURCE_SWITCH, TrendUserEventKind.CORRECTION),
            TrendUserEventKind.values().toList()
        )

        val store = sourceFile(
            "app/src/main/java/com/sam/closedloop/data/TrendUserEventStore.kt",
            "src/main/java/com/sam/closedloop/data/TrendUserEventStore.kt"
        ).readText()
        val surface = sourceFile(
            "app/src/main/java/com/sam/closedloop/PrimarySurface.kt",
            "src/main/java/com/sam/closedloop/PrimarySurface.kt"
        ).readText()
        val chart = sourceFile(
            "app/src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt",
            "src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt"
        ).readText()

        assertTrue(store.contains("fun recordSourceSwitch("))
        assertTrue(store.contains("fun recordCorrectionChange("))
        assertTrue(surface.contains("TrendUserEventStore.recordSourceSwitch("))
        assertTrue(surface.contains("TrendUserEventStore.recordCorrectionChange("))
        assertTrue(chart.contains("drawUserEventMarkers("))
        assertFalse(chart.contains("drawSourceSwitchMarkers("))
    }

    private fun sourceFile(vararg candidates: String): File =
        candidates.asSequence().map(::File).firstOrNull(File::isFile)
            ?: error("Cannot locate ${candidates.joinToString()}")
}
