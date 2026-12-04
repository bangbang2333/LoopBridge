package com.sam.closedloop.sync

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalDiagnosticExportContractTest {
    @Test
    fun `local diagnostic storage has no cloud upload trigger`() {
        val sourceRoot = listOf(
            File("app/src/main/java/com/sam/closedloop"),
            File("src/main/java/com/sam/closedloop")
        ).first(File::isDirectory)
        val store = File(sourceRoot, "data/BridgeEventStore.kt").readText()
        val surface = File(sourceRoot, "InfoSurface.kt").readText()
        val layout = File(
            sourceRoot,
            "../../../../res/layout/activity_about.xml"
        ).normalize().readText()

        assertFalse(layout.contains("aboutExportDiagnosticsButton"))
        assertFalse(layout.contains("导出本机诊断日志"))
        assertFalse(surface.contains("ActivityResultContracts.CreateDocument"))
        assertFalse(surface.contains("BridgeEventStore.writeLocalExport"))
        assertFalse(store.contains("TelemetryTaskCore"))
        assertFalse(store.contains("fun writeLocalExport"))
        assertFalse(store.contains("fun getLatestStatus"))
        assertFalse(store.contains("fun retentionSnapshot"))
        assertTrue(store.contains("LOCAL_ONLY"))
        assertTrue(store.contains("localDiagnosticRetentionCutoff"))
    }
}
