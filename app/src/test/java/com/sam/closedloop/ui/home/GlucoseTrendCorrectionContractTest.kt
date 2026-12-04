package com.sam.closedloop.ui.home

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseTrendCorrectionContractTest {

    @Test
    fun `selected corrected reading shows value original value and correction in star card`() {
        val source = sourceFile(
            "app/src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt",
            "src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt"
        ).readText()

        assertTrue(source.contains("val corrected = reading.correctionOffsetMmolL != 0.0"))
        assertTrue(source.contains("canvas.drawText(\"mmol/L\""))
        assertTrue(source.contains("\"原始 %.1f · 校准 %+.1f\""))
        assertTrue(source.contains("val cardHeight = (if (corrected) 74f else 60f).dp"))
    }

    private fun sourceFile(vararg candidates: String): File =
        candidates.asSequence().map(::File).firstOrNull(File::isFile)
            ?: error("Cannot locate ${candidates.joinToString()}")
}
