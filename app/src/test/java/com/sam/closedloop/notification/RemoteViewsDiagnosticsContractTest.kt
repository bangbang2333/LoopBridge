package com.sam.closedloop.notification

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteViewsDiagnosticsContractTest {

    @Test
    fun `remote views extraction is single pass and durably diagnosable`() {
        val source = sequenceOf(
            File("src/main/java/com/sam/closedloop/notification/NotificationPipelineService.kt"),
            File("app/src/main/java/com/sam/closedloop/notification/NotificationPipelineService.kt")
        ).first(File::isFile).readText()

        assertEquals(
            "The source package context must be created once per notification, not once per field",
            1,
            Regex("createPackageContext\\(packageName").findAll(source).count()
        )
        listOf(
            "stage = \"extract_remote_views\"",
            "packageContextOutcome",
            "packageContextErrorClass",
            "packageContextErrorMessage",
            "contentViewPresent",
            "contentViewApplySucceeded",
            "contentViewTextCount",
            "contentViewFailureStage",
            "contentViewErrorClass",
            "bigContentViewPresent",
            "bigContentViewApplySucceeded",
            "bigContentViewTextCount",
            "bigContentViewFailureStage",
            "bigContentViewErrorClass",
            "REMOTE_VIEWS_FAILURE_LOG_INTERVAL_MILLIS"
        ).forEach { requiredField ->
            assertTrue("Missing durable diagnostic field: $requiredField", source.contains(requiredField))
        }
    }
}
