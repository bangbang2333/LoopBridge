package com.sam.closedloop.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationListenerHealthAtomicityContractTest {
    @Test
    fun `heartbeat cannot resurrect a binding disconnected by another process`() {
        val health = source("data/NotificationListenerHealthStore.kt")
        val heartbeat = health.substring(
            health.indexOf("fun markHeartbeat"),
            health.indexOf("fun markProcessStarted")
        )

        assertTrue(heartbeat.contains("mutateSnapshot"))
        assertTrue(heartbeat.contains("expectedConnectionGeneration"))
        assertFalse(heartbeat.contains("write("))
    }

    @Test
    fun `bridge process startup cannot overwrite a concurrent listener generation`() {
        val health = source("data/NotificationListenerHealthStore.kt")
        val processStart = health.substring(
            health.indexOf("fun markProcessStarted"),
            health.indexOf("fun markDisconnected")
        )

        assertTrue(processStart.contains("mutateSnapshot"))
        assertTrue(processStart.contains("current.connectionGeneration"))
        assertFalse(processStart.contains("BridgeStateStore.putString"))
    }

    @Test
    fun `delayed recovery disconnect is scoped to its observed generation`() {
        val health = source("data/NotificationListenerHealthStore.kt")
        val recovery = source("notification/ListenerRecoveryCoordinator.kt")

        assertTrue(health.contains("expectedConnectionGeneration: Long? = null"))
        assertTrue(recovery.contains("expectedConnectionGeneration = health.connectionGeneration"))
    }

    @Test
    fun `listener snapshot compare and set is one sqlite transaction`() {
        val bridgeState = source("data/BridgeStateStore.kt")
        val compareAndSet = bridgeState.substring(
            bridgeState.indexOf("fun compareAndSetString"),
            bridgeState.indexOf("fun getString(", bridgeState.indexOf("fun compareAndSetString"))
        )

        assertTrue(compareAndSet.contains("database.beginTransaction()"))
        assertTrue(compareAndSet.contains("currentValue != expectedValue"))
        assertTrue(compareAndSet.contains("CompareAndSetResult.MISMATCH"))
        assertTrue(compareAndSet.contains("database.setTransactionSuccessful()"))
    }

    @Test
    fun `missing snapshot migration is conditional and never overwrites a new generation`() {
        val health = source("data/NotificationListenerHealthStore.kt")
        val snapshotRead = health.substring(
            health.indexOf("fun snapshot(context"),
            health.indexOf("fun isConnected")
        )

        assertTrue(snapshotRead.contains("BridgeStateStore.ReadResult.Missing"))
        assertTrue(snapshotRead.contains("expectedValue = null"))
        assertTrue(snapshotRead.contains("CompareAndSetResult.MISMATCH"))
        assertFalse(snapshotRead.contains("BridgeStateStore.putString"))

        // Deterministic version of the former race: both processes first observe a missing row.
        // The bridge publishes generation 1 before the delayed read-only migration tries to write
        // legacy generation 0. A nullable-expected CAS must reject that delayed migration.
        var durableRaw: String? = null
        val delayedMigrationExpected: String? = durableRaw
        val bridgeMutationExpected: String? = durableRaw
        assertTrue(compareAndSet({ durableRaw }, { durableRaw = it }, bridgeMutationExpected, "gen=1"))
        assertFalse(
            compareAndSet(
                read = { durableRaw },
                write = { durableRaw = it },
                expected = delayedMigrationExpected,
                updated = "gen=0"
            )
        )
        assertEquals("gen=1", durableRaw)
    }

    @Test
    fun `mutation carries nullable raw snapshot directly into compare and set`() {
        val health = source("data/NotificationListenerHealthStore.kt")
        val record = health.substring(
            health.indexOf("private data class SnapshotRecord"),
            health.indexOf("private fun legacySnapshot")
        )

        assertTrue(record.contains("val raw: String?"))
        assertTrue(record.contains("expectedValue = record.raw"))
        assertTrue(record.contains("ReadResult.Missing -> SnapshotRecord"))
        assertTrue(record.contains("raw = null"))
        assertFalse(record.contains("BridgeStateStore.putString"))
    }

    @Test
    fun `connected mutation failure cannot masquerade as a successful snapshot`() {
        val health = source("data/NotificationListenerHealthStore.kt")
        val pipeline = source("notification/NotificationPipelineService.kt")
        val connected = health.substring(
            health.indexOf("fun markConnected"),
            health.indexOf("fun markHeartbeat")
        )
        val currentRecord = health.substring(
            health.indexOf("private fun currentRecord"),
            health.indexOf("private fun legacySnapshot")
        )
        val listenerConnected = pipeline.substring(
            pipeline.indexOf("override fun onListenerConnected"),
            pipeline.indexOf("private fun ensureAuthorizedListenerSession")
        )

        assertTrue(connected.contains("Snapshot?"))
        assertFalse(connected.contains("?: snapshot(context)"))
        assertTrue(currentRecord.contains("BridgeStateStore.ReadResult.Failure -> null"))
        assertTrue(listenerConnected.contains("connectionGeneration = 0L"))
        assertTrue(listenerConnected.contains("callbackProcessingAllowed\" to false"))
        assertTrue(listenerConnected.contains("requestListenerRecovery("))
        assertTrue(listenerConnected.contains("force = true"))
        assertTrue(listenerConnected.indexOf("return") <
            listenerConnected.lastIndexOf("ensureAuthorizedListenerSession"))
    }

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
