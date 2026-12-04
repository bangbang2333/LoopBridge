package com.sam.closedloop

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalPackageLauncherContractTest {
    @Test
    fun `resolved explicit launcher is attempted before package restricted fallback`() {
        val launcher = source()
        val explicitLookup = launcher.indexOf("getLaunchIntentForPackage(packageName)")
        val explicitStart = launcher.indexOf("startActivity(explicitLaunchIntent)")
        val fallbackBuild = launcher.indexOf("val fallbackIntent = Intent(Intent.ACTION_MAIN)")
        val fallbackStart = launcher.indexOf("startActivity(fallbackIntent)")

        assertTrue(explicitLookup >= 0)
        assertTrue(explicitStart > explicitLookup)
        assertTrue(fallbackBuild > explicitStart)
        assertTrue(fallbackStart > fallbackBuild)
        assertTrue(launcher.contains("if (explicitStarted) return true"))
        assertTrue(launcher.contains(".setPackage(packageName)"))
    }

    @Test
    fun `launch failure diagnostics contain only hashed package and structural evidence`() {
        val diagnostics = source()
            .substringAfter("private fun Context.recordExternalPackageLaunchFailure")

        assertTrue(diagnostics.contains("MessageDigest.getInstance(\"SHA-256\")"))
        assertTrue(diagnostics.contains("\"packageNameHash\" to packageNameHash"))
        assertTrue(diagnostics.contains("\"launchPath\" to launchPath"))
        assertTrue(diagnostics.contains("\"errorClass\" to"))
        assertTrue(diagnostics.contains("\"packageNameIncluded\" to false"))
        assertTrue(diagnostics.contains("\"notificationContentIncluded\" to false"))
        assertTrue(diagnostics.contains("\"glucoseValueIncluded\" to false"))
        assertFalse(diagnostics.contains("\"packageName\" to packageName"))
        assertFalse(diagnostics.contains("rawText"))
        assertFalse(diagnostics.contains("rawTitle"))
    }

    private fun source(): String = sequenceOf(
        File("app/src/main/java/com/sam/closedloop/ExternalPackageLauncher.kt"),
        File("src/main/java/com/sam/closedloop/ExternalPackageLauncher.kt")
    ).first(File::isFile).readText()
}
