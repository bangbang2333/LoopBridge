package com.sam.closedloop.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseCalibrationTerminologyContractTest {

    @Test
    fun `all user visible correction copy uses calibration terminology`() {
        val files = listOf(
            sourceFile(
                "app/src/main/java/com/sam/closedloop/PrimarySurface.kt",
                "src/main/java/com/sam/closedloop/PrimarySurface.kt"
            ),
            sourceFile(
                "app/src/main/java/com/sam/closedloop/notification/NotificationPipelineService.kt",
                "src/main/java/com/sam/closedloop/notification/NotificationPipelineService.kt"
            ),
            sourceFile(
                "app/src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt",
                "src/main/java/com/sam/closedloop/ui/home/TrendCanvasCore.kt"
            ),
            sourceFile(
                "app/src/main/res/layout/dialog_glucose_correction.xml",
                "src/main/res/layout/dialog_glucose_correction.xml"
            )
        )

        val combined = files.joinToString("\n") { it.readText() }
        assertFalse(combined.contains("修正"))
        assertTrue(combined.contains("校准"))
        assertTrue(combined.contains("校准不等同于动态血糖仪官方提供的校准功能"))
    }

    private fun sourceFile(vararg candidates: String): File =
        candidates.asSequence().map(::File).firstOrNull(File::isFile)
            ?: error("Cannot locate ${candidates.joinToString()}")
}
