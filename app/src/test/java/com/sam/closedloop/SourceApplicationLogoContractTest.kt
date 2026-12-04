package com.sam.closedloop

import com.sam.closedloop.data.GlucoseSourceStore
import com.sam.closedloop.ui.SourceLogoResources
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceApplicationLogoContractTest {

    @Test
    fun sourceRowsUseBundledLogosWithoutReadingInstalledApplications() {
        val source = sequenceOf(
            File("src/main/java/com/sam/closedloop/PrimarySurface.kt"),
            File("app/src/main/java/com/sam/closedloop/PrimarySurface.kt")
        ).first(File::isFile).readText()

        assertTrue(source.contains("SourceLogoResources.forSource(source.id)"))
        assertTrue(source.contains("clearColorFilter()"))
        assertTrue(source.contains("clipToOutline = true"))
        assertTrue(source.contains("outline.setRoundRect"))
        assertFalse(source.contains("sourceApplicationIcon("))
        assertFalse(source.contains("getApplicationIcon(packageName)"))
        assertFalse(source.contains("if (isSelected) Color.WHITE else ContextCompat.getColor(this, R.color.source_icon_fg)"))
        assertFalse(source.contains("R.drawable.bg_source_icon_selected"))
    }

    @Test
    fun everySupportedSourceHasItsOwnBundledLogo() {
        val logoResources = GlucoseSourceStore.supported().map { source ->
            SourceLogoResources.forSource(source.id)
        }

        assertEquals(12, logoResources.size)
        assertEquals(12, logoResources.distinct().size)
        assertTrue(logoResources.none { it == R.drawable.ic_radio_signal })
    }
}
