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
            "info.nightscout.androidaps"
        val declaredPackages = Regex("""<package\s+android:name="([^"]+)"\s*/>""")
            .findAll(manifest)
            .map { it.groupValues[1] }
            .toList()

        assertTrue(manifest.contains("<queries>"))
        assertEquals(requiredPackages.toSet(), declaredPackages.toSet())
        assertEquals("Package declarations must be unique", declaredPackages.size, declaredPackages.toSet().size)
        assertFalse(manifest.contains("android.permission.QUERY_ALL_PACKAGES"))
    }

    @Test
    fun releaseAuditWhitelistMatchesEverySupportedIntegration() {
        val releaseScript = sequenceOf(
            File("publish-release.sh"),
            File("../publish-release.sh")
        ).first(File::isFile).readText()
        val whitelistBlock = releaseScript.substringAfter("EXPECTED_QUERY_PACKAGES=")
            .substringBefore("if [[ \"\$QUERY_PACKAGES\"")
        val auditedPackages = Regex("'([A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+)'")
            .findAll(whitelistBlock)
            .map { it.groupValues[1] }
            .toList()
        val requiredPackages = GlucoseSourceStore.supported().map { it.packageName } +
            "info.nightscout.androidaps"

        assertEquals(requiredPackages.toSet(), auditedPackages.toSet())
        assertEquals(
            "Release package whitelist entries must be unique",
            auditedPackages.size,
            auditedPackages.toSet().size
        )
    }
}
