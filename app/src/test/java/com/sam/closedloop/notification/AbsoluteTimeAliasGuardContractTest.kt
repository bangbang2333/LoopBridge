package com.sam.closedloop.notification

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AbsoluteTimeAliasGuardContractTest {
    @Test
    fun `guard holds before canonical commit and exposes no token or content diagnostics`() {
        val pipeline = source("NotificationPipelineService.kt")
        val guardedPath = pipeline
            .substringAfter("val previouslyStored =")
            .substringBefore("val latestSaveResult =")

        assertTrue(guardedPath.contains("assessMeasurementTimeContinuityBeforeCanonicalCommit"))
        assertTrue(guardedPath.contains("if (measurementTimeContinuityAssessment.hold)"))
        assertTrue(guardedPath.contains("MEASUREMENT_TIME_CONTINUITY_HELD"))
        assertTrue(guardedPath.indexOf("MEASUREMENT_TIME_CONTINUITY_HELD") <
            guardedPath.indexOf("saveCanonicalLatest(latest)"))
        assertTrue(guardedPath.contains("lastFailedVersion = contentVersion"))
        assertTrue(guardedPath.contains("rawValueMmolL = acceptedRawValue"))
        assertTrue(guardedPath.contains("measurementTokenIncluded\" to false"))
        assertTrue(guardedPath.contains("notificationContentIncluded\" to false"))
        assertFalse(guardedPath.contains("measurementTokenSha256"))
        assertFalse(guardedPath.contains("postTimeMillis ="))
        val helper = pipeline
            .substringAfter("private fun assessMeasurementTimeContinuityBeforeCanonicalCommit")
            .substringBefore("private fun commitAcceptedSourceFreshness")
        assertFalse(helper.contains("\"notificationKey\" to"))
        assertFalse(helper.contains("measurementTokenSha256"))
        assertFalse(helper.contains("containsRelativeTime"))
        assertTrue(helper.contains("AbsoluteTimeAliasPolicy.measurementTimeKind("))
        assertTrue(helper.contains("measurementTimeText"))
        assertTrue(helper.contains("stage = \"measurement_time_continuity_guard\""))
        assertFalse(helper.contains("absolute_hhmm_alias"))
    }

    @Test
    fun `baseline state is one sha256 identity row with atomic fail-closed mutation`() {
        val store = source("AbsoluteTimeAliasGuardStore.kt")

        assertTrue(store.contains("MessageDigest.getInstance(\"SHA-256\")"))
        assertTrue(store.contains("measurementTokenSha256"))
        assertTrue(store.contains("notificationKeySha256"))
        assertTrue(store.contains("measurementTimeKind"))
        assertTrue(store.contains("inferredMeasuredAtMillis"))
        assertTrue(store.contains("baselineObservedAtMillis"))
        assertTrue(store.contains("previousCanonicalMeasuredAtMillis"))
        assertTrue(store.contains("baseline.previousCanonicalMeasuredAtMillis ?: JSONObject.NULL"))
        assertTrue(store.contains("connectionGeneration"))
        assertTrue(store.contains("BridgeStateStore.compareAndSetString("))
        assertTrue(store.contains("HOLD_STATE_COMMIT_FAILED"))
        assertTrue(store.contains("HOLD_STATE_CHANGED_CONCURRENTLY"))
        assertFalse(store.contains("rawText"))
        assertFalse(store.contains("rawTitle"))
        assertFalse(store.contains("canonicalContent"))
        assertFalse(store.contains("notificationKeyIncluded"))
    }

    @Test
    fun `corrupt baseline is repaired with one bounded compare-and-set`() {
        val store = source("AbsoluteTimeAliasGuardStore.kt")
        val assessment = store
            .substringAfter("val corruptBaseline =")
            .substringBefore("internal fun measurementTokenSha256")

        assertTrue(assessment.contains("decodedBaseline == null"))
        assertTrue(assessment.contains("corruptBaseline ||"))
        assertTrue(assessment.contains("updatedValue = updatedRaw"))
        assertTrue(assessment.contains("CompareAndSetResult.UPDATED"))
        assertTrue(assessment.contains("stateFailure(\"HOLD_STATE_COMMIT_FAILED\")"))
        assertTrue(assessment.split("BridgeStateStore.compareAndSetString(").size == 2)
        assertFalse(assessment.contains("while ("))
    }

    private fun source(name: String): String = sequenceOf(
        File("app/src/main/java/com/sam/closedloop/notification/$name"),
        File("src/main/java/com/sam/closedloop/notification/$name")
    ).first(File::isFile).readText()
}
