package com.sam.closedloop.notification

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/** Stable WorkManager identity; implementation is held by an R8-renamed superclass. */
class AssistantHealthCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    private val delegate = HealthTaskCore(appContext, params)

    override suspend fun doWork(): Result = delegate.doWork()
}
