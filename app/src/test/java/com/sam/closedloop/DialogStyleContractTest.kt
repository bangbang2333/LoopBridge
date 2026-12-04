package com.sam.closedloop

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DialogStyleContractTest {
    @Test
    fun applicationDoesNotFallBackToRawSystemAlertDialogs() {
        val source = File("src/main/java").walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .joinToString("\n") { it.readText() }
        val primarySurface = File(
            "src/main/java/com/sam/closedloop/PrimarySurface.kt"
        ).readText()
        val betaRiskLayout = File("src/main/res/layout/dialog_beta_risk.xml").readText()

        assertFalse(source.contains("AlertDialog.Builder"))
        assertFalse(source.contains("android.app.AlertDialog"))
        assertTrue(primarySurface.contains("R.layout.dialog_beta_risk"))
        assertTrue(primarySurface.contains("R.layout.dialog_permission_explanation"))
        assertTrue(betaRiskLayout.contains("@drawable/bg_dialog_surface"))
        assertTrue(betaRiskLayout.contains("@font/manrope_bold"))
    }
}
