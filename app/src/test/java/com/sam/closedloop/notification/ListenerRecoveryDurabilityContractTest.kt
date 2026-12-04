package com.sam.closedloop.notification

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenerRecoveryDurabilityContractTest {
    @Test
    fun everyRecoveryStateWriteHasAnObservableAtomicCommitResult() {
        val source = coordinatorSource()
        val write = section(source, "private fun write", "private fun recordStateCommitFailure")

        assertTrue(write.contains("BridgeStateStore.putAll"))
        assertFalse(write.contains("BridgeStateStore.putString"))
        assertTrue(
            source.lineSequence().none { line -> line.trimStart().startsWith("write(") }
        )
        assertTrue(
            source.lineSequence().none { line -> line.trimStart().startsWith("schedule(") }
        )
    }

    @Test
    fun replacingAnIncidentCommitsBeforeCancellingItsOldSchedule() {
        val start = section(coordinatorSource(), "private fun handleStart", "private fun handleConfirmation")
        val committed = start.indexOf("val incidentStateCommitted = write")
        val failedCommitReturn = start.indexOf("if (!incidentStateCommitted)")
        val cancelOldSchedule = start.indexOf(
            "if (force || current.active) cancelStepAlarms(context)"
        )

        assertOrdered(committed, failedCommitReturn, cancelOldSchedule)
    }

    @Test
    fun listenerMutationsAreInaccessibleUntilTheNextStepIsDurable() {
        val source = coordinatorSource()
        val beginAttempt = section(source, "private fun beginAttempt", "private fun handleRebind")
        val attemptCommit = beginAttempt.indexOf("val attemptStateCommitted = write")
        val nextStepCommit = beginAttempt.indexOf("val nextStepSchedule = schedule")
        val durabilityGuard = beginAttempt.indexOf(
            "ListenerRecoveryDurabilityPolicy.mayRequestUnbind"
        )
        val componentRefresh = beginAttempt.indexOf(
            "ColorOsBackgroundSupport.refreshListenerComponent"
        )
        val staticUnbind = beginAttempt.indexOf(
            "NotificationListenerService.requestUnbind(component)"
        )
        val bridgeUnbind = beginAttempt.indexOf(
            "RemoteRecoveryEventCore.ACTION_REQUEST_UNBIND"
        )

        assertTrue(beginAttempt.contains("if (!attemptStateCommitted)"))
        assertTrue(beginAttempt.contains("nextStepSchedule = nextStepSchedule"))
        assertOrdered(attemptCommit, nextStepCommit, durabilityGuard, componentRefresh)
        assertTrue(beginAttempt.substring(durabilityGuard, componentRefresh).contains("return"))
        assertOrdered(durabilityGuard, staticUnbind)
        assertOrdered(durabilityGuard, bridgeUnbind)

        val rebind = section(source, "private fun handleRebind", "private fun handleVerification")
        val verificationCommit = rebind.indexOf("val verificationSchedule = schedule")
        val stateFailure = rebind.indexOf(
            "if (!ListenerRecoveryDurabilityPolicy.mayRequestRebind(verificationSchedule)) return"
        )
        val alarmFailureFallback = rebind.indexOf("if (!verificationSchedule.alarmSubmitted)")
        val requestRebind = rebind.indexOf("NotificationListenerService.requestRebind")

        assertOrdered(verificationCommit, stateFailure, alarmFailureFallback, requestRebind)
        assertTrue(
            rebind.substring(alarmFailureFallback, requestRebind)
                .contains("verifyFallbackRequired\" to true")
        )
    }

    @Test
    fun completionAndSchedulingCommitBeforeCancellingOrArmingCallbacks() {
        val source = coordinatorSource()
        val complete = section(source, "private fun complete", "private fun clear")
        assertOrdered(
            complete.indexOf("if (!write(context, completedState))"),
            complete.indexOf("cancelStepAlarms(context)")
        )

        val clear = section(source, "private fun clear", "private fun schedule")
        assertOrdered(
            clear.indexOf("if (!write(context, clearedState))"),
            clear.indexOf("cancelStepAlarms(context)")
        )

        val schedule = section(source, "private fun schedule(\n", "private fun cancelStepAlarms")
        val stateCommit = schedule.indexOf("val stateCommitted = write")
        val failedCommitReturn = schedule.indexOf("if (!stateCommitted)")
        val pendingIntent = schedule.indexOf("val pendingIntent = pendingIntent")
        val fastPath = schedule.indexOf("scheduleFastPath")
        val systemAlarm = schedule.indexOf("alarmManager.setExactAndAllowWhileIdle")
        val alarmSubmissionResult = schedule.indexOf("val alarmSubmitted = runCatching")
        val scheduleResultReturn = schedule.indexOf(
            "return ListenerRecoveryScheduleResult(\n            stateCommitted = stateCommitted"
        )

        assertOrdered(stateCommit, failedCommitReturn, pendingIntent, fastPath, systemAlarm)
        assertOrdered(alarmSubmissionResult, systemAlarm, scheduleResultReturn)
        assertTrue(
            schedule.substring(systemAlarm, scheduleResultReturn)
                .contains("destructiveListenerMutationAllowed\" to false")
        )
        assertTrue(schedule.substring(scheduleResultReturn).contains("alarmSubmitted = alarmSubmitted"))
    }

    private fun coordinatorSource(): String = sequenceOf(
        File("src/main/java/com/sam/closedloop/notification/ListenerRecoveryCoordinator.kt"),
        File("app/src/main/java/com/sam/closedloop/notification/ListenerRecoveryCoordinator.kt")
    ).first(File::isFile).readText()

    private fun section(source: String, start: String, end: String): String {
        val startIndex = source.indexOf(start)
        val endIndex = source.indexOf(end, startIndex + start.length)
        assertTrue("missing section start: $start", startIndex >= 0)
        assertTrue("missing section end: $end", endIndex > startIndex)
        return source.substring(startIndex, endIndex)
    }

    private fun assertOrdered(vararg indexes: Int) {
        assertTrue("missing contract marker: ${indexes.toList()}", indexes.all { it >= 0 })
        assertTrue(
            "contract markers out of order: ${indexes.toList()}",
            indexes.asList().zipWithNext().all { (left, right) -> left < right }
        )
    }
}
