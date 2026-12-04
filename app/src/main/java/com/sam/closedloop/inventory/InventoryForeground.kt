package com.sam.closedloop.inventory

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.widget.Toast
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Collections
import java.util.IdentityHashMap

/** Checks promptly in the foreground, alongside the independent WorkManager schedule. */
object InventoryForeground : Application.ActivityLifecycleCallbacks {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val resumed = Collections.newSetFromMap(IdentityHashMap<Activity, Boolean>())
    private var installed = false
    private var checking: Job? = null
    private val mutableRevision = MutableStateFlow(0L)
    val revision = mutableRevision.asStateFlow()
    val failure = MutableStateFlow<String?>(null)

    fun changed() { mutableRevision.update { it + 1 } }
    fun edited(application: Application) {
        InventoryDeductionSchedule.refresh(application)
        changed()
    }

    fun install(application: Application) {
        if (installed) return
        installed = true
        application.registerActivityLifecycleCallbacks(this)
        InventoryDeductionSchedule.refresh(application)
    }
    override fun onActivityResumed(activity: Activity) {
        resumed.add(activity)
        if (checking?.isActive == true) return
        checking = scope.launch {
            var reschedule = true
            while (resumed.isNotEmpty()) {
                try {
                    val result = withContext(Dispatchers.IO + NonCancellable) {
                        InventoryDeductionSchedule.processDue(activity.applicationContext)
                    }
                    failure.value = null
                    if (reschedule || result.records.isNotEmpty()) {
                        edited(activity.application)
                        reschedule = false
                    }
                    if (result.records.isNotEmpty()) {
                        val deducted = result.records.filter { it.type == "AUTO" }
                        val message = when {
                            deducted.size == 1 -> deducted.single().let { "${it.itemName}已自动扣减 1，库存 ${it.before} → ${it.after}" }
                            deducted.isNotEmpty() -> "已自动扣减 ${deducted.size} 项耗材，请查看库存记录"
                            else -> "耗材扣减计划已暂停，请核对库存"
                        }
                        if (resumed.isNotEmpty()) Toast.makeText(activity.applicationContext, message, Toast.LENGTH_LONG).show()
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { failure.value = "自动扣减检查失败，库存未改动；下次前台检查将重试" }
                delay(15_000)
            }
        }
    }
    override fun onActivityPaused(activity: Activity) {
        resumed.remove(activity)
        if (resumed.isEmpty()) { checking?.cancel(); checking = null }
    }
    override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) { resumed.remove(activity) }
}
