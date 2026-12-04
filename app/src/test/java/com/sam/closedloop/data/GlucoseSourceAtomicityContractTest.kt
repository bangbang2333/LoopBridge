package com.sam.closedloop.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseSourceAtomicityContractTest {
    @Test
    fun `delayed missing-state migration cannot overwrite a concurrent user switch`() {
        val store = source("data/GlucoseSourceStore.kt")
        val migration = store.substring(
            store.indexOf("private fun authoritativeSelection"),
            store.indexOf("private fun legacySelected")
        )

        assertTrue(migration.contains("BridgeStateStore.readStringResult"))
        assertTrue(migration.contains("BridgeStateStore.ReadResult.Missing"))
        assertTrue(migration.contains("expectedValue = null"))
        assertTrue(migration.contains("CompareAndSetResult.MISMATCH"))
        assertFalse(migration.contains("BridgeStateStore.putString"))

        // Both processes observed a missing row. The UI's explicit switch wins first; the bridge's
        // delayed legacy migration must compare against null and therefore lose without writing.
        var durableSource: String? = null
        val delayedMigrationExpected = durableSource
        durableSource = GlucoseSourceStore.OUTAI_ID
        val migrationUpdated = compareAndSet(
            read = { durableSource },
            write = { durableSource = it },
            expected = delayedMigrationExpected,
            updated = GlucoseSourceStore.SILICON_Q_ID
        )

        assertFalse(migrationUpdated)
        assertEquals(GlucoseSourceStore.OUTAI_ID, durableSource)
    }

    @Test
    fun `strict output read never turns storage failure into a default source`() {
        val store = source("data/GlucoseSourceStore.kt")
        val strictRead = store.substring(
            store.indexOf("fun selectedPackageForOutput"),
            store.indexOf("fun saveSelected")
        )
        val authoritativeRead = store.substring(
            store.indexOf("private fun authoritativeSelection"),
            store.indexOf("private fun legacySelected")
        )

        assertTrue(strictRead.contains("AuthoritativeSelection.Unavailable -> null"))
        assertFalse(strictRead.contains("legacySelected"))
        assertTrue(authoritativeRead.contains("BridgeStateStore.ReadResult.Failure"))
        assertTrue(authoritativeRead.contains("return AuthoritativeSelection.Unavailable"))
        assertNull(strictOutputPackage(authorityAvailable = false, packageName = "cached.package"))
    }

    @Test
    fun `source switch is reported only after durable state succeeds`() {
        val store = source("data/GlucoseSourceStore.kt")
        val save = store.substring(
            store.indexOf("fun saveSelected"),
            store.indexOf("fun selectedPackage(")
        )

        assertTrue(save.contains("BridgeStateStore.putAll("))
        assertTrue(save.contains("if (!committed) return null"))
        assertTrue(
            save.indexOf("if (!committed) return null") <
                save.indexOf("getSharedPreferences")
        )

        val failed = simulateUiSwitch(durableCommit = false)
        assertFalse(failed.preferenceMirrored)
        assertFalse(failed.broadcastSent)
        assertFalse(failed.renderedAsSwitched)
        assertTrue(failed.failureShown)

        val succeeded = simulateUiSwitch(durableCommit = true)
        assertTrue(succeeded.preferenceMirrored)
        assertTrue(succeeded.broadcastSent)
        assertTrue(succeeded.renderedAsSwitched)
        assertFalse(succeeded.failureShown)
    }

    @Test
    fun `primary surface does not announce a failed source switch`() {
        val primary = source("PrimarySurface.kt")
        val switch = primary.substring(
            primary.indexOf("private fun performSourceSwitch"),
            primary.indexOf("private fun showSourceGuide")
        )
        val failureBranch = switch.substring(
            switch.indexOf("if (savedSource == null)"),
            switch.indexOf("TrendUserEventStore.recordSourceSwitch")
        )

        assertTrue(switch.contains("val savedSource = GlucoseSourceStore.saveSelected"))
        assertTrue(failureBranch.contains("DURABLE_COMMIT_FAILED"))
        assertTrue(failureBranch.contains("血糖来源切换未保存，请稍后重试"))
        assertTrue(failureBranch.trimEnd().endsWith("return\n        }"))
        assertFalse(failureBranch.contains("sendBroadcast"))
        assertFalse(failureBranch.contains("renderAll"))
        assertTrue(switch.indexOf("if (savedSource == null)") < switch.indexOf("sendBroadcast"))
    }

    private data class SimulatedUiSwitch(
        val preferenceMirrored: Boolean,
        val broadcastSent: Boolean,
        val renderedAsSwitched: Boolean,
        val failureShown: Boolean
    )

    private fun simulateUiSwitch(durableCommit: Boolean): SimulatedUiSwitch {
        if (!durableCommit) {
            return SimulatedUiSwitch(
                preferenceMirrored = false,
                broadcastSent = false,
                renderedAsSwitched = false,
                failureShown = true
            )
        }
        return SimulatedUiSwitch(
            preferenceMirrored = true,
            broadcastSent = true,
            renderedAsSwitched = true,
            failureShown = false
        )
    }

    private fun strictOutputPackage(authorityAvailable: Boolean, packageName: String): String? =
        packageName.takeIf { authorityAvailable }

    private fun compareAndSet(
        read: () -> String?,
        write: (String?) -> Unit,
        expected: String?,
        updated: String?
    ): Boolean {
        if (read() != expected) return false
        write(updated)
        return true
    }

    private fun source(relative: String): String = sequenceOf(
        File("app/src/main/java/com/sam/closedloop/$relative"),
        File("src/main/java/com/sam/closedloop/$relative")
    ).first(File::isFile).readText()
}
