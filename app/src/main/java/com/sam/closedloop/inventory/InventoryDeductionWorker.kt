package com.sam.closedloop.inventory

import android.content.Context
import android.util.Log
import androidx.annotation.Keep
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkQuery
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

@Keep // WorkManager stores the class name across app updates.
class InventoryDeductionWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val result = InventoryDeductionSchedule.processDue(applicationContext)
            if (result.records.isNotEmpty()) InventoryForeground.changed()
            InventoryDeductionSchedule.sync(applicationContext, inputData.getLong("dueAt", 0L))
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w("InventoryDeduction", "Background stock check will retry", failure)
            Result.retry()
        }
    }
}

internal object InventoryDeductionSchedule {
    private const val TAG = "inventory-deduction"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val scheduleLock = Mutex()

    fun refresh(context: Context) {
        val app = context.applicationContext
        scope.launch {
            try {
                sync(app)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("InventoryDeduction", "Could not schedule stock check", failure)
            }
        }
    }

    fun processDue(context: Context): InventoryChange {
        val store = InventoryStore(context)
        try {
            return store.mutate { InventoryLedger.due(it, System.currentTimeMillis()) }
        } finally {
            store.close()
        }
    }

    suspend fun sync(context: Context, runningDueAt: Long? = null) = scheduleLock.withLock {
        val store = InventoryStore(context)
        val nextAt = try {
            store.read().mapNotNull { it.nextDeductionAt }.minOrNull()
        } finally {
            store.close()
        }
        val manager = WorkManager.getInstance(context)
        val nextWork = nextAt?.let { "$TAG-$it" }
        if (nextAt != null && nextWork != null) {
            val request = OneTimeWorkRequestBuilder<InventoryDeductionWorker>()
                .setInitialDelay((nextAt - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                .setInputData(workDataOf("dueAt" to nextAt))
                .addTag(TAG)
                .addTag(nextWork)
                .build()
            // A wall-clock change can leave this worker's own deadline pending. Chain its
            // successor so KEEP cannot drop it and cancelling it cannot interrupt this check.
            val policy = if (nextAt == runningDueAt) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP
            manager.enqueueUniqueWork(nextWork, policy, request).await()
        }
        val pending = WorkQuery.Builder.fromTags(listOf(TAG))
            .addStates(listOf(WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED))
            .build()
        manager.getWorkInfos(pending).await()
            .filter { nextWork == null || nextWork !in it.tags }
            .forEach { manager.cancelWorkById(it.id).await() }
    }
}
