package com.sam.closedloop.ui.home

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseCorrectionPhotoStyleContractTest {

    @Test
    fun `photo correction status is transparent and uses its local contrast style`() {
        val source = sourceFile(
            "app/src/main/java/com/sam/closedloop/PrimarySurface.kt",
            "src/main/java/com/sam/closedloop/PrimarySurface.kt"
        ).readText()
        val styleFunction = source.substringAfter("private fun updateCorrectionSummaryStyle(")
            .substringBefore("private fun withAlpha(")

        assertTrue(
            source.contains("normalizedBackgroundRegion(binding.glucoseCorrectionSummaryText)")
        )
        assertTrue(
            source.contains(
                "profile.styleFor(GlucoseContrastFamily.HIGH, listOf(it), palette)"
            )
        )
        assertTrue(
            source.contains(
                "profile.styleFor(GlucoseContrastFamily.HIGH, palette)"
            )
        )
        assertTrue(styleFunction.contains("if (hasHomeBackground)"))
        assertTrue(styleFunction.contains("background = null"))
        assertTrue(styleFunction.contains("applyLocalizedTextStyle(this, style, 1.15f)"))
        assertTrue(styleFunction.contains("val horizontalPadding = (4f * density).roundToInt()"))
        assertTrue(styleFunction.contains("val verticalPadding = (1f * density).roundToInt()"))
        assertTrue(styleFunction.contains("R.drawable.bg_correction_badge"))
    }

    @Test
    fun `current reading calibration stays in its dedicated summary row`() {
        val layout = sourceFile(
            "app/src/main/res/layout/activity_main.xml",
            "src/main/res/layout/activity_main.xml"
        ).readText()
        val source = sourceFile(
            "app/src/main/java/com/sam/closedloop/PrimarySurface.kt",
            "src/main/java/com/sam/closedloop/PrimarySurface.kt"
        ).readText()

        val sourceIndex = layout.indexOf("android:id=\"@+id/sourceNameText\"")
        val correctionIndex = layout.indexOf("android:id=\"@+id/glucoseCorrectionSummaryText\"")
        val timeIndex = layout.indexOf("android:id=\"@+id/glucoseTimeText\"")
        val valueIndex = layout.indexOf("android:id=\"@+id/glucoseValueText\"")
        val dividerIndex = layout.indexOf("android:id=\"@+id/glucoseSummaryDivider\"")
        assertTrue(sourceIndex in 0 until timeIndex)
        assertTrue(timeIndex in 0 until valueIndex)
        assertTrue(valueIndex in 0 until correctionIndex)
        assertTrue(correctionIndex in 0 until dividerIndex)
        assertTrue(layout.contains("android:layout_gravity=\"center_horizontal\""))
        assertTrue(layout.contains("android:ellipsize=\"end\""))
        assertTrue(layout.contains("android:maxLines=\"1\""))
        assertTrue(source.contains("if (latest?.correctionApplied == true)"))
        assertTrue(
            source.contains(
                "text = \"校准 \${formatSignedOffset(latest.correctionOffsetMmolL)}\""
            )
        )
    }

    private fun sourceFile(vararg candidates: String): File =
        candidates.asSequence().map(::File).firstOrNull(File::isFile)
            ?: error("Cannot locate ${candidates.joinToString()}")
}
