package com.sam.closedloop

import com.sam.closedloop.data.GlucoseSourceStore
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageVisibilityContractTest {

    @Test
    fun manifestDeclaresEverySupportedIntegrationWithoutQueryAllPackages() {
        val manifest = sequenceOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        ).first(File::isFile).readText()

        val requiredPackages = GlucoseSourceStore.supported().map { it.packageName } +
            listOf("info.nightscout.androidaps", "info.nightscout.goldenaaps")
        val declaredPackages = Regex("""<package\s+android:name="([^"]+)"\s*/>""")
            .findAll(manifest)
            .map { it.groupValues[1] }
            .toList()

        assertTrue(manifest.contains("<queries>"))
        assertEquals(requiredPackages.toSet(), declaredPackages.toSet())
        assertEquals("Package declarations must be unique", declaredPackages.size, declaredPackages.toSet().size)
        assertFalse(manifest.contains("android.permission.QUERY_ALL_PACKAGES"))
    }
}
