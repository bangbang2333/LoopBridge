package com.sam.closedloop.data

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupSecurityContractTest {

    @Test
    fun `risk feature grant is excluded from cloud backup and device transfer`() {
        val legacyRules = readResourceXml("backup_rules.xml")
        val extractionRules = readResourceXml("data_extraction_rules.xml")
        val manifest = readProjectFile("app/src/main/AndroidManifest.xml", "src/main/AndroidManifest.xml")

        assertTrue(
            "A fresh installation must never restore a previous device identity",
            manifest.contains("android:allowBackup=\"false\"")
        )

        assertFalse(
            "Legacy Android backup must not copy the device-local authorization proof",
            legacyRules.contains("<include domain=\"sharedpref\" path=\"risk_feature_grant.xml\"")
        )
        assertFalse(
            "Cloud backup and device transfer must not copy the device-local authorization proof",
            extractionRules.contains("<include domain=\"sharedpref\" path=\"risk_feature_grant.xml\"")
        )
        assertFalse(
            "Backup rules must not mention the device-local authorization preference at all",
            legacyRules.contains("risk_feature_grant.xml")
        )
        assertFalse(
            "Extraction rules must not mention the device-local authorization preference at all",
            extractionRules.contains("risk_feature_grant.xml")
        )
        val allowedSetting = "<include domain=\"sharedpref\" path=\"glucose_correction.xml\""
        assertTrue(
            "Legacy backup must allowlist only the transferable user setting",
            Regex(Regex.escape(allowedSetting)).findAll(legacyRules).count() == 1
        )
        assertTrue(
            "Cloud backup and device transfer must allowlist only the transferable user setting",
            Regex(Regex.escape(allowedSetting)).findAll(extractionRules).count() == 2
        )
        assertFalse(
            "Device identity and recovery credentials must not be copied to another installation",
            legacyRules.contains("device_recovery.xml") ||
                extractionRules.contains("device_recovery.xml")
        )
    }

    private fun readResourceXml(name: String): String {
        val candidates = listOf(
            File("app/src/main/res/xml/$name"),
            File("src/main/res/xml/$name")
        )
        return candidates.firstOrNull(File::isFile)?.readText()
            ?: error("Cannot locate Android resource XML: $name")
    }

    private fun readProjectFile(vararg candidates: String): String =
        candidates.map(::File).firstOrNull(File::isFile)?.readText()
            ?: error("Cannot locate project file: ${candidates.joinToString()}")
}
