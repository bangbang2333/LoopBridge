package com.sam.closedloop.notification

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationDeliveryDiagnosticsContractTest {
    @Test fun `terminal details are built only for retained local incidents`() {
        val pipeline = sourceFile("notification/NotificationPipelineService.kt").readText()
        val terminal = pipeline.substringAfter("private fun recordCallbackProcessingTerminal(")
        assertTrue(terminal.indexOf("shouldRetainLocalDiagnostic") < terminal.indexOf("val timingDetails"))
        assertTrue(terminal.contains("terminalReason"))
        assertTrue(pipeline.contains("PARSE_FAILED"))
        assertTrue(pipeline.contains("VALIDATION_REJECTED"))
        assertFalse(pipeline.contains("notification_delivery_attribution"))
    }
    @Test fun `accepted unchanged reading still publishes without a success breadcrumb`() {
        val notification = sourceFile("notification/AssistantPersistentStatusNotification.kt").readText()
        assertTrue(notification.contains("assistantPersistentStatusAcceptedReadingTrigger(trigger)"))
        assertTrue(notification.contains("accepted_glucose_source_recovered"))
        assertTrue(notification.contains("if (!changed && !forcePublish) return"))
        assertTrue(notification.contains("publish(notification)"))
        assertFalse(notification.contains("accepted_reading_refresh"))
        assertFalse(notification.contains("getSharedPreferences"))
        assertFalse(notification.contains("NetworkStateReporter"))
    }
    @Test fun `source observations remain available to recovery without attribution snapshots`() {
        val pipeline = sourceFile("notification/NotificationPipelineService.kt").readText()
        val store = sourceFile("data/SourceNotificationObservationStore.kt").readText()
        assertTrue(pipeline.contains("SourceNotificationObservationStore.recordObserved("))
        assertTrue(pipeline.contains("SourceNotificationObservationStore.recordScan("))
        listOf("lastScannedNotificationPostTime", "lastCallbackContentFingerprint",
            "lastCallbackNotificationKeyHash", "lastActivePollContentFingerprint",
            "lastActivePollNotificationKeyHash").forEach { field -> assertTrue(store.contains(field)) }
    }
    private fun sourceFile(relativePath: String): File = sequenceOf(
        File("src/main/java/com/sam/closedloop/$relativePath"),
        File("app/src/main/java/com/sam/closedloop/$relativePath")
    ).first(File::isFile)
}
