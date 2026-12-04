package com.sam.closedloop.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveChromePalettePolicyTest {
    private val surfaceSource = File(
        "src/main/java/com/sam/closedloop/PrimarySurface.kt"
    ).readText()

    @Test
    fun `light backgrounds produce light photo-toned surfaces with readable labels`() {
        listOf(
            0xFFFFFFFF.toInt(),
            0xFFF4EBDD.toInt(),
            0xFFD4D9DC.toInt(),
            0xFFE8F0EA.toInt()
        ).forEach { background ->
            val palette = AdaptiveChromePalettePolicy.resolve(IntArray(256) { background })
            assertTrue(palette.useDarkSystemIcons)
            assertReadable(palette)
        }
    }

    @Test
    fun `dark backgrounds produce dark photo-toned surfaces with readable labels`() {
        listOf(
            0xFF000000.toInt(),
            0xFF0B1023.toInt(),
            0xFF25352F.toInt(),
            0xFF452D36.toInt()
        ).forEach { background ->
            val palette = AdaptiveChromePalettePolicy.resolve(IntArray(256) { background })
            assertFalse(palette.useDarkSystemIcons)
            assertReadable(palette)
        }
    }

    @Test
    fun `dominant background wins over a small opposite-polarity outlier area`() {
        val mostlyWarmWhite = IntArray(1_000) { index ->
            if (index < 80) 0xFF111111.toInt() else 0xFFF1E7DA.toInt()
        }
        val mostlyNavy = IntArray(1_000) { index ->
            if (index < 80) 0xFFFFFFFF.toInt() else 0xFF111A32.toInt()
        }
        assertTrue(AdaptiveChromePalettePolicy.resolve(mostlyWarmWhite).useDarkSystemIcons)
        assertFalse(AdaptiveChromePalettePolicy.resolve(mostlyNavy).useDarkSystemIcons)
    }

    @Test
    fun `generated surface retains the source warm or cool direction`() {
        val warm = AdaptiveChromePalettePolicy.resolve(IntArray(256) { 0xFFE8D3BE.toInt() })
        val cool = AdaptiveChromePalettePolicy.resolve(IntArray(256) { 0xFFBCD7E5.toInt() })
        assertTrue(red(warm.surfaceColor) > blue(warm.surfaceColor))
        assertTrue(blue(cool.surfaceColor) > red(cool.surfaceColor))
    }

    @Test
    fun `contrast remains readable across the rgb background cube and empty fallback`() {
        val channels = listOf(0, 51, 102, 153, 204, 255)
        channels.forEach { red ->
            channels.forEach { green ->
                channels.forEach { blue ->
                    val background = 0xFF000000.toInt() or (red shl 16) or (green shl 8) or blue
                    assertReadable(
                        AdaptiveChromePalettePolicy.resolve(IntArray(128) { background })
                    )
                }
            }
        }
        assertReadable(AdaptiveChromePalettePolicy.resolve(intArrayOf()))
    }

    @Test
    fun `home surface generates top and bottom chrome independently from the photo`() {
        assertTrue(surfaceSource.contains("homeBottomChromePalette = AdaptiveChromePalettePolicy.resolve("))
        assertTrue(surfaceSource.contains("homeStatusChromePalette = AdaptiveChromePalettePolicy.resolve("))
        assertTrue(surfaceSource.contains("topFraction = 0.72f"))
        assertTrue(surfaceSource.contains("topFraction = 0.02f"))
        assertTrue(surfaceSource.contains("activeColor = homeBottomChromePalette.activeColor"))
        assertTrue(surfaceSource.contains("navigationSurface = homeBottomChromePalette.surfaceColor"))
        assertTrue(surfaceSource.contains("homeStatusChromePalette.useDarkSystemIcons"))
    }

    private fun assertReadable(palette: AdaptiveChromePalette) {
        val message = "surface=${palette.surfaceColor.toUInt().toString(16)} " +
            "active=${palette.activeColor.toUInt().toString(16)} " +
            "inactive=${palette.inactiveColor.toUInt().toString(16)}"
        assertTrue(
            message,
            AdaptiveChromePalettePolicy.contrastRatio(
                palette.activeColor,
                palette.surfaceColor
            ) >= 4.5
        )
        assertTrue(
            message,
            AdaptiveChromePalettePolicy.contrastRatio(
                palette.inactiveColor,
                palette.surfaceColor
            ) >= 4.5
        )
    }

    private fun red(color: Int): Int = color ushr 16 and 0xFF
    private fun blue(color: Int): Int = color and 0xFF
}
