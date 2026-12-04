package com.sam.closedloop

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeAppearanceContractTest {
    private val primarySurface = File("src/main/java/com/sam/closedloop/PrimarySurface.kt").readText()
    private val mainLayout = File("src/main/res/layout/activity_main.xml").readText()
    private val nightColors = File("src/main/res/values-night/colors.xml").readText()
    private val decorCircle = File("src/main/res/drawable/bg_decor_circle.xml").readText()
    private val dialogInput = File("src/main/res/drawable/bg_dialog_input.xml").readText()
    private val pickerStyler = File("src/main/java/com/sam/closedloop/ui/PickerThemeStyler.kt").readText()

    @Test
    fun `settings exposes system appearance directly above the floating overlay row`() {
        val themeRow = mainLayout.indexOf("@+id/followSystemThemeSetting")
        val overlayRow = mainLayout.indexOf("@+id/floatingOverlaySetting")
        assertTrue(themeRow >= 0)
        assertTrue(overlayRow > themeRow)
        assertTrue(mainLayout.contains("@+id/followSystemThemeSwitch"))
    }

    @Test
    fun `photo chrome remains isolated from plain day night chrome`() {
        assertTrue(primarySurface.contains("if (usePhotoGlass)"))
        assertTrue(primarySurface.contains("homeBottomChromePalette.surfaceColor"))
        assertTrue(primarySurface.contains("R.color.bottom_navigation_bg"))
        assertTrue(nightColors.contains("name=\"bottom_navigation_bg\""))
    }

    @Test
    fun `theme recreation restores local navigation state`() {
        assertTrue(primarySurface.contains("STATE_ACTIVE_PAGE"))
    }

    @Test
    fun `plain glucose decoration and common dialog inputs use day night colors`() {
        assertTrue(decorCircle.contains("@color/home_decor_circle"))
        assertTrue(dialogInput.contains("@color/dialog_input_bg"))
        assertTrue(dialogInput.contains("@color/dialog_input_border"))
        assertTrue(nightColors.contains("name=\"home_decor_circle\""))
        assertTrue(nightColors.contains("name=\"dialog_input_bg\""))
    }

    @Test
    fun `platform picker wheels are restyled after dialogs attach`() {
        assertTrue(primarySurface.contains("PickerThemeStyler.apply(decorView)"))
        assertTrue(pickerStyler.contains("view is NumberPicker"))
        assertTrue(pickerStyler.contains("view.textColor = textColor"))
    }
}
