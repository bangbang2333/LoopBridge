package com.sam.closedloop.ui.home

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalPolarityContrastContractTest {

    @Test
    fun `v2 provides dark and light poles for structural and semantic copy`() {
        val analyzer = sourceFile(
            "app/src/main/java/com/sam/closedloop/ui/home/BackgroundContrastAnalyzer.kt",
            "src/main/java/com/sam/closedloop/ui/home/BackgroundContrastAnalyzer.kt"
        ).readText()

        assertTrue(analyzer.contains("PhotoContrastPalette { LEGACY, LOCAL_POLARITY }"))
        assertTrue(analyzer.contains("GlucoseContrastFamily.STRUCTURAL to listOf("))
        assertTrue(analyzer.contains("#17352D"))
        assertTrue(analyzer.contains("#E9FFF6"))
        assertTrue(analyzer.contains("#1B5A46"))
        assertTrue(analyzer.contains("#9DE8CB"))
        assertTrue(analyzer.contains("#744406"))
        assertTrue(analyzer.contains("#FFD27A"))
    }

    @Test
    fun `v2 separates structural copy from glucose state and can roll back`() {
        val surface = sourceFile(
            "app/src/main/java/com/sam/closedloop/PrimarySurface.kt",
            "src/main/java/com/sam/closedloop/PrimarySurface.kt"
        ).readText()

        assertTrue(surface.contains("LOCAL_POLARITY_CONTRAST_PREVIEW_ENABLED = false"))
        assertTrue(surface.contains("PhotoContrastPalette.LOCAL_POLARITY"))
        assertTrue(surface.contains("PhotoContrastPalette.LEGACY"))
        assertTrue(surface.contains("GlucoseContrastFamily.STRUCTURAL"))
        assertTrue(surface.contains("profile.styleFor(structuralFamily, listOf(it), palette)"))
        assertTrue(surface.contains("profile.styleFor(family, it, palette)"))
        assertTrue(surface.contains("profile.styleFor(GlucoseContrastFamily.HIGH, listOf(it), palette)"))
    }

    private fun sourceFile(vararg candidates: String): File =
        candidates.asSequence().map(::File).firstOrNull(File::isFile)
            ?: error("Cannot locate ${candidates.joinToString()}")
}
