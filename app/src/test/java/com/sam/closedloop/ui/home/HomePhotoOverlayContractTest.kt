package com.sam.closedloop.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomePhotoOverlayContractTest {

    @Test
    fun `configured home photo never restores opaque time or range pills`() {
        val source = primarySurfaceSource()
        val localizedStyle = source.substringAfter("private fun applyLocalizedPhotoStyles(")
            .substringBefore("private fun applyPhotoOrDefaultTextStyle(")

        assertTrue(localizedStyle.contains("binding.glucoseTimeText.background = null"))
        assertTrue(localizedStyle.contains("binding.rangePills.background = null"))
        assertTrue(localizedStyle.contains("applyRangePillStyles(currentRange, true)"))
        assertFalse(localizedStyle.contains("R.drawable.bg_time_capsule"))
        assertFalse(localizedStyle.contains("R.drawable.bg_range_pills"))
    }

    @Test
    fun `photo contrast waits for visible laid out home and refreshes on return`() {
        val source = primarySurfaceSource()
        val readiness = source.substringAfter("private fun isHomePhotoLayoutReady()")
            .substringBefore("private fun hasHomeBackground(")
        val beforeDraw = source.substringAfter("private fun applyLocalizedPhotoStylesBeforeDraw(")
            .substringBefore("private fun isHomePhotoLayoutReady()")
        val pageSwitch = source.substringAfter("private fun showPage(page: Page)")
            .substringBefore("private fun ensureFoodPageController()")

        assertTrue(beforeDraw.contains("if (isHomePhotoLayoutReady())"))
        assertTrue(
            beforeDraw.contains(
                "if (!isFinishing && isHomePhotoLayoutReady() && hasHomeBackground())"
            )
        )
        assertTrue(readiness.contains("activePage == Page.HOME"))
        assertTrue(readiness.contains("binding.homePage.isShown"))
        assertTrue(readiness.contains("binding.homeBackgroundImage.isShown"))
        assertTrue(readiness.contains("binding.glucoseCard.isLaidOut"))
        assertTrue(readiness.contains("binding.homeBackgroundImage.isLaidOut"))
        assertTrue(pageSwitch.contains("binding.homePage.post"))
        assertTrue(pageSwitch.contains("activePage == Page.HOME && hasHomeBackground()"))
        assertTrue(pageSwitch.contains("renderGlucose()"))
    }

    private fun primarySurfaceSource(): String = sourceFile(
        "app/src/main/java/com/sam/closedloop/PrimarySurface.kt",
        "src/main/java/com/sam/closedloop/PrimarySurface.kt"
    ).readText()

    private fun sourceFile(vararg candidates: String): File =
        candidates.asSequence().map(::File).firstOrNull(File::isFile)
            ?: error("Cannot locate ${candidates.joinToString()}")
}
