package com.sam.closedloop.notification

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationSourceAttributionContractTest {
    @Test
    fun onlyExplicitSourceStatusCanMarkSourceUnavailable() {
        val source = pipelineSource()

        assertEquals(
            "Parser or validation failures must not be attributed to the CGM source",
            1,
            Regex("""SiliconConnectionStore\.markNotificationUnavailable\(""")
                .findAll(source)
                .count()
        )
    }

    @Test
    fun selectedSourceCallbacksDebounceAnActiveNotificationScan() {
        val source = pipelineSource()
        val postedCallback = source.substringAfter("override fun onNotificationPosted")
            .substringBefore("private fun scheduleSelectedSourceActiveScan")
        val activeScanScheduler = source.substringAfter(
            "private fun scheduleSelectedSourceActiveScan"
        ).substringBefore("override fun onNotificationRemoved")

        assertTrue(
            postedCallback.indexOf("enqueueNotificationProcessing(") <
                postedCallback.indexOf("scheduleSelectedSourceActiveScan(sbn.packageName)")
        )
        assertTrue(
            activeScanScheduler.contains(
                "postedPackage != GlucoseSourceStore.selectedPackage(this)"
            )
        )
        assertTrue(activeScanScheduler.contains("pollingHandler.post {"))
        assertTrue(activeScanScheduler.contains("removeCallbacks(currentNotificationPoller)"))
        assertTrue(
            activeScanScheduler.contains(
                "SOURCE_CALLBACK_ACTIVE_SCAN_DELAY_MILLIS"
            )
        )
        assertTrue(
            source.contains("SOURCE_CALLBACK_ACTIVE_SCAN_DELAY_MILLIS = 250L")
        )
    }

    private fun pipelineSource(): String = listOf(
        File(
            "app/src/main/java/com/sam/closedloop/notification/" +
                "NotificationPipelineService.kt"
        ),
        File(
            "src/main/java/com/sam/closedloop/notification/" +
                "NotificationPipelineService.kt"
        )
    ).first(File::isFile).readText()
}
