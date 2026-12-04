package com.sam.closedloop.sync

import android.content.Context
import com.sam.closedloop.data.BridgeEventStore
import com.sam.closedloop.data.shouldRetainLocalDiagnostic
import java.util.UUID

/** Consistent lifecycle events for Closed Loop Assistant background work. */
object WorkerDiagnostics {
    fun started(
        context: Context,
        worker: String,
        workId: UUID,
        attempt: Int,
        details: Map<String, Any?> = emptyMap()
    ) {
        // Healthy worker starts are not diagnostic incidents.
    }

    fun finished(
        context: Context,
        worker: String,
        workId: UUID,
        attempt: Int,
        outcome: String,
        details: Map<String, Any?> = emptyMap()
    ) {
        if (!shouldRetainLocalDiagnostic("worker", "work_finished", outcome, details)) return
        BridgeEventStore.recordDetailed(context, "worker", "work_finished", outcome,
            "后台任务发生异常", lifecycleDetails(worker, workId, attempt, details))
    }

    private fun lifecycleDetails(
        worker: String,
        workId: UUID,
        attempt: Int,
        details: Map<String, Any?>
    ): Map<String, Any?> = linkedMapOf<String, Any?>(
        "worker" to worker,
        "workId" to workId.toString(),
        "runAttempt" to attempt
    ).apply { putAll(details) }

}
