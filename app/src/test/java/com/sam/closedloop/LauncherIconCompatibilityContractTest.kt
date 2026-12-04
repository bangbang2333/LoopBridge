package com.sam.closedloop

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherIconCompatibilityContractTest {

    @Test
    fun launcherIconHasNormalDrawableFallbackBeforeAdaptiveIconsAreSupported() {
        listOf("ic_launcher.xml", "ic_launcher_round.xml").forEach { name ->
            val fallback = projectFile("app/src/main/res/mipmap-anydpi/$name")
            assertTrue("missing pre-API 26 launcher fallback: $name", fallback.isFile)
            val xml = fallback.readText()
            assertTrue(xml.contains("<layer-list"))
            assertTrue(xml.contains("@drawable/ic_launcher_background"))
            assertTrue(xml.contains("@drawable/ic_launcher_foreground"))
            assertFalse(xml.contains("<adaptive-icon"))
        }
    }

    private fun projectFile(path: String): File = sequenceOf(
        File(path),
        File("../$path")
    ).firstOrNull(File::exists) ?: File(path)
}
