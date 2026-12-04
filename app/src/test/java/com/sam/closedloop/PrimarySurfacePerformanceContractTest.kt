package com.sam.closedloop

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrimarySurfacePerformanceContractTest {

    @Test
    fun `foreground clock tick never performs a whole page render`() {
        val source = surfaceSource()
        val runnable = source.substringAfter("private val foregroundRefreshRunnable")
            .substringBefore("private val pickVisualMediaLauncher")

        assertFalse(runnable.contains("renderAll()"))
        assertTrue(runnable.contains("renderCorrectionStatus()"))
        assertTrue(runnable.contains("renderSelectedSourceStatus()"))
        assertFalse(runnable.contains("renderSources("))
    }

    @Test
    fun `chart storage reads and long lived work are lifecycle scoped`() {
        val source = surfaceSource()
        val chart = source.substringAfter("private fun updateChart()")
            .substringBefore("private fun renderSources")

        assertTrue(chart.contains("lifecycleScope.launch(Dispatchers.IO)"))
        assertFalse(source.contains("CoroutineScope("))
    }

    @Test
    fun `preview decoding is reused until the file changes`() {
        val source = surfaceSource()
        val decoder = source.substringAfter("private fun decodePreviewBitmap")
            .substringBefore("private fun decodeBackgroundBitmap")

        assertTrue(decoder.contains("previewBitmapCache[path]"))
        assertTrue(decoder.contains("cached.lastModified == lastModified"))
        assertTrue(decoder.contains("cached.size == size"))
    }

    private fun surfaceSource(): String =
        File("src/main/java/com/sam/closedloop/PrimarySurface.kt").readText()
}
