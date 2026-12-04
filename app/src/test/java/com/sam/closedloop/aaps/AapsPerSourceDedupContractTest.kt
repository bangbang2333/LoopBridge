package com.sam.closedloop.aaps

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AapsPerSourceDedupContractTest {
    @Test
    fun dispatchCriticalSectionIsCrossProcessAndStateCommitIsAtomic() {
        val source = source("aaps/AapsBroadcastSender.kt")

        assertTrue(source.contains("AapsDispatchStateLock.withLock(context)"))
        assertTrue(source.contains("RandomAccessFile(lockFile, \"rw\")"))
        assertTrue(source.contains("channel.lock().use"))
        assertTrue(source.contains("AapsPerSourceDedupPolicy.stateKey(glucose.sourcePackage)"))
        assertTrue(source.contains("BridgeStateStore.readStringResult(context, sourceStateKey)"))
        assertTrue(source.contains("sourceStateKey to payload.cacheKey"))
        assertTrue(source.contains("STATE_LAST_SENT_DATA_KEY to payload.legacySourceRawCacheKey"))
        assertTrue(source.contains("BridgeStateStore.putAll("))
        assertTrue(source.contains("wasActionSubmittedLocked("))
        assertTrue(source.contains("actionStateKey to payload.cacheKey"))
        assertTrue(source.contains("payload.timestampMillis.toString()"))
        assertTrue(source.contains("measuredAtStateKey(glucose.sourcePackage)"))
        assertTrue(source.contains("previouslySubmittedActions += action"))
        assertTrue(source.contains("SUBMITTED_TO_ANDROID_NOT_AAPS_STORAGE_ACK"))
        val actionLoop = source.indexOf("for (action in AapsDispatchContract.COMPATIBLE_ACTIONS)")
        val overallCommit = source.indexOf(
            "STATE_LAST_SENT_DATA_KEY to payload.legacySourceRawCacheKey",
            actionLoop
        )
        val sendBroadcast = source.indexOf("context.sendBroadcast(targetIntent)", actionLoop)
        val sourceRecheck = source.indexOf(
            "sourceContinuityFailureLocked(",
            actionLoop
        )
        val sourceGuard = source.indexOf("private fun sourceContinuityFailureLocked(")
        val sourceSupersededReturn = source.indexOf(
            "return AapsDispatchResult.SOURCE_SUPERSEDED",
            sourceGuard
        )
        val actionProgressCommit = source.indexOf("actionStateKey to payload.cacheKey", sendBroadcast)
        assertTrue(actionLoop >= 0)
        assertTrue(sourceRecheck > actionLoop)
        assertTrue(sourceGuard > sendBroadcast)
        assertTrue(sourceSupersededReturn > sourceGuard)
        assertTrue(sendBroadcast > sourceRecheck)
        assertTrue(sendBroadcast > actionLoop)
        assertTrue(actionProgressCommit > sendBroadcast)
        assertTrue(overallCommit > actionLoop)
        assertTrue(overallCommit > actionProgressCommit)
        assertTrue(source.contains("overall key is written only below, after both action calls"))
        assertTrue(source.contains("never turn that read failure into a resend"))
        val supersededBranch = source.substring(sourceGuard, sourceSupersededReturn)
        assertTrue(supersededBranch.contains("GlucoseSourceStore.selectedPackageForOutput(context)"))
        assertFalse(supersededBranch.contains("GlucoseSourceStore.selectedPackage(context)"))
        assertTrue(supersededBranch.contains("outcome = \"SOURCE_SUPERSEDED\""))
        assertFalse(supersededBranch.contains("actionStateKey to payload.cacheKey"))
        assertFalse(supersededBranch.contains("STATE_LAST_SENT_DATA_KEY"))
        assertTrue(
            source.contains(
                "cacheKey = \"\${glucose.sourcePackage}|\$measurementTimestampMillis|\$mgdl|\$direction\""
            )
        )
    }

    @Test
    fun stateReadFailureFailsRetryablyInsteadOfGuessingDuplicateState() {
        val source = source("aaps/AapsBroadcastSender.kt")

        assertTrue(source.contains("BridgeStateStore.ReadResult.Failure"))
        assertTrue(source.contains("recordDedupStateUnavailable"))
        assertTrue(source.contains("return AapsDispatchResult.RETRYABLE_FAILURE"))
        assertTrue(source.contains("stateValueIncluded\" to false"))
    }

    private fun source(relativePath: String): String {
        val candidates = listOf(
            Paths.get("app/src/main/java/com/sam/closedloop/$relativePath"),
            Paths.get("src/main/java/com/sam/closedloop/$relativePath")
        )
        val path: Path = candidates.firstOrNull(Files::exists)
            ?: error("Unable to locate $relativePath from ${Paths.get("").toAbsolutePath()}")
        return String(Files.readAllBytes(path), Charsets.UTF_8)
    }
}
