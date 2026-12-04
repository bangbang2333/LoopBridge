package com.sam.closedloop.sync

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticAssetContractTest {

    @Test
    fun `diagnostic writer never falls back to the medical callback thread`() {
        val store = source("../data/BridgeEventStore.kt")

        assertTrue(store.contains("LinkedBlockingQueue(WRITER_QUEUE_CAPACITY)"))
        assertFalse(store.contains("CallerRunsPolicy"))
        assertTrue(store.contains("fun recordCriticalSync("))
        assertTrue(store.contains("WRITER_QUEUE_CAPACITY = 64"))
        assertTrue(store.contains("catch (_: RejectedExecutionException)"))
        assertTrue(store.contains("writer.execute { persist(context, event) }"))
    }

    @Test
    fun `historical process exits advance checkpoint only after durable persistence`() {
        val runtime = source("RuntimeDiagnosticsStore.kt")

        assertTrue(runtime.contains("val persisted = BridgeEventStore.recordCriticalSync"))
        assertTrue(runtime.contains("if (!persisted) break"))
        assertTrue(runtime.indexOf("if (!persisted) break") <
            runtime.indexOf("putLong(KEY_LAST_EXIT_REASON_TIMESTAMP"))
    }

    private fun source(relative: String): String {
        val root = listOf(
            File("app/src/main/java/com/sam/closedloop/sync"),
            File("src/main/java/com/sam/closedloop/sync")
        ).firstOrNull(File::isDirectory) ?: error("Cannot locate Android source root")
        return File(root, relative).normalize().readText()
    }
}
