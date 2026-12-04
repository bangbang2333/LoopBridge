package com.sam.closedloop.notification

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import com.google.gson.Gson
import com.sam.closedloop.ProcessUtils
import com.sam.closedloop.data.BridgeEventStore
import com.sam.closedloop.data.BridgeStateStore
import com.sam.closedloop.data.GlucoseSourceStore
import com.sam.closedloop.data.NotificationListenerHealthStore
import com.sam.closedloop.data.PrivacyConsentStore
import com.sam.closedloop.health.BridgeHealthEvaluator
import com.sam.closedloop.launchExternalPackage
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Best-effort source app recovery; independent of sound settings and notification rendering. */
internal object SourceAppAutoRecovery {
    private const val STATE_KEY = "source_app.auto_recovery.v1"
    private val gson = Gson()
    private val queued = AtomicBoolean(false)
    private val bridgeHandoff = SourceRecoveryHandoff()
    private val listenerRecoveryHandoff = SourceRecoveryHandoff()
    private val executor = Executors.newSingleThreadExecutor { work ->
        Thread(work, "source-app-auto-recovery").apply { isDaemon = true }
    }

    /** Never performs package lookup, database writes or an activity launch on the caller's loop. */
    fun requestCheck(context: Context, trigger: String, expectedSourcePackage: String? = null) {
        if (!queued.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        try {
            executor.execute {
                try {
                    evaluate(appContext, trigger, expectedSourcePackage)
                } catch (error: Throwable) {
                    runCatching {
                        BridgeEventStore.recordSubsystemFailureThrottled(
                            context = appContext, subsystem = "source_app_auto_recovery",
                            operation = "evaluate", error = error,
                            safeDetails = mapOf("trigger" to trigger.take(80), "glucoseContentIncluded" to false)
                        )
                    }
                } finally {
                    queued.set(false)
                }
            }
        } catch (error: Throwable) {
            queued.set(false)
            runCatching {
                BridgeEventStore.recordSubsystemFailureThrottled(appContext,
                    "source_app_auto_recovery", "enqueue", error)
            }
        }
    }

    private fun evaluate(context: Context, trigger: String, expectedSourcePackage: String?) {
        fun input(): SourceAppAutoRecoveryPolicy.Input? = currentInput(context)?.takeIf {
            expectedSourcePackage == null || it.sourcePackage == expectedSourcePackage
        }
        val initial = input() ?: return
        if (SourceAppAutoRecoveryPolicy.isSiliconHealth(initial) && !ProcessUtils.isBridgeProcess(context)) {
            val stored = readState(context, trigger)
            val decision = SourceAppAutoRecoveryPolicy.evaluate(initial, stored.state)
            if (decision.shouldLaunch || decision.nextState != stored.state) {
                val outcome = bridgeHandoff.request(initial.sourcePackage, SystemClock.elapsedRealtime()) {
                    RuntimeService.requestSourceRecoveryCheck(context, "source_recovery_bridge_handoff",
                        initial.sourcePackage)
                }
                record(context, trigger, "BRIDGE_HANDOFF_${outcome.name}", decision)
            }
            return
        }
        val result = SourceAppAutoRecoveryRunner.run(
            input = ::input,
            read = { readState(context, trigger) },
            commit = { stored, state ->
                when (BridgeStateStore.compareAndSetString(context, STATE_KEY, stored.token, gson.toJson(state))) {
                    BridgeStateStore.CompareAndSetResult.UPDATED -> SourceAppAutoRecoveryRunner.Commit.UPDATED
                    BridgeStateStore.CompareAndSetResult.MISMATCH -> SourceAppAutoRecoveryRunner.Commit.MISMATCH
                    BridgeStateStore.CompareAndSetResult.FAILED -> SourceAppAutoRecoveryRunner.Commit.FAILED
                }
            },
            committed = { _, previous, decision ->
                val meaningful = previous == null || previous.sourcePackage != decision.nextState.sourcePackage ||
                    previous.incidentActive != decision.nextState.incidentActive || decision.shouldLaunch ||
                    previous.bootCount != decision.nextState.bootCount
                if (meaningful) record(context, trigger,
                    when {
                        decision.recovered -> "RECOVERED"
                        decision.shouldLaunch -> "ATTEMPT_CLAIMED"
                        else -> decision.reason
                    }, decision)
            },
            preflight = {
                val completed = NotificationPipelineService.preflightSiliconHealthAutoRecovery()
                record(context, trigger, if (completed) "PREFLIGHT_COMPLETED" else "PREFLIGHT_DEFERRED", null)
                if (!completed && authorized(context)) {
                    // Preflight cannot use a disconnected listener. Advance its existing
                    // recovery incident and let the new authorized session retry the check.
                    // This does not count as an attempt to launch the source application.
                    val current = input()
                    if (current != null && SourceAppAutoRecoveryPolicy.isSiliconHealth(current) &&
                        !NotificationListenerHealthStore.snapshot(context).isFresh(
                            System.currentTimeMillis(), ListenerRecoveryPolicy.FRESHNESS_THRESHOLD_MILLIS)
                    ) {
                        listenerRecoveryHandoff.request(current.sourcePackage, SystemClock.elapsedRealtime()) {
                            ListenerRecoveryCoordinator.request(context, "source_preflight_unavailable", force = false)
                        }
                    }
                }
                completed
            },
            launch = { sourcePackage ->
                // One final source/authorization check, immediately before the external action.
                if (!authorized(context) || GlucoseSourceStore.selectedPackageForOutput(context) != sourcePackage) {
                    false
                } else {
                    val requested = context.launchExternalPackage(sourcePackage)
                    if (requested) {
                        // This is an observation window, not proof that Android showed the activity
                        // or that the sensor reconnected. Only fresh validated data means recovery.
                        val observationRequested = runCatching {
                            NotificationPipelineService.beginSourceAppRecoveryWindow(context,
                                "automatic_no_data_10m")
                        }.getOrDefault(false)
                        if (!observationRequested) {
                            record(context, trigger, "RECOVERY_WINDOW_REQUEST_FAILED", null)
                        }
                    }
                    requested
                }
            }
        )
        if (result.outcome != SourceAppAutoRecoveryRunner.Outcome.OBSERVED &&
            result.outcome != SourceAppAutoRecoveryRunner.Outcome.INELIGIBLE
        ) record(context, trigger, result.outcome.name, result.decision)
    }

    private fun authorized(context: Context): Boolean =
        PrivacyConsentStore.isAccepted(context) &&
            isNotificationListenerEnabled(context)

    private fun currentInput(context: Context): SourceAppAutoRecoveryPolicy.Input? {
        if (!authorized(context)) return null
        val sourcePackage = GlucoseSourceStore.selectedPackageForOutput(context) ?: return null
        if (!GlucoseSourceStore.isSupportedPackage(sourcePackage)) return null
        val health = BridgeHealthEvaluator.evaluate(context)
        // The selected source can change in the UI while this independent executor is reading.
        if (!health.sourceSelected || GlucoseSourceStore.selectedPackageForOutput(context) != sourcePackage) return null
        return SourceAppAutoRecoveryPolicy.Input(
            sourcePackage = sourcePackage, sourceId = GlucoseSourceStore.selected(context).id,
            lastGlucoseAt = health.lastGlucoseAt,
            glucoseState = health.glucoseState, nowWall = health.evaluatedAt,
            nowElapsed = SystemClock.elapsedRealtime(),
            bootCount = runCatching {
                Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
            }.getOrDefault(-1)
        )
    }

    private fun readState(context: Context, trigger: String): SourceAppAutoRecoveryRunner.Stored {
        val token = when (val read = BridgeStateStore.readStringResult(context, STATE_KEY)) {
            is BridgeStateStore.ReadResult.Value -> read.value
            BridgeStateStore.ReadResult.Missing -> null
            BridgeStateStore.ReadResult.Failure -> error("auto recovery state unreadable")
        }
        val state = token?.let {
            runCatching {
                gson.fromJson(it, SourceAppAutoRecoveryPolicy.State::class.java).also { value ->
                    require(value != null && GlucoseSourceStore.isSupportedPackage(value.sourcePackage))
                    require(value.anchorWall > 0L && value.anchorElapsed >= 0L && value.measurementAt >= 0L)
                    require(value.ageAtAnchorMillis >= 0L && value.lastAttemptWall >= 0L && value.attemptCount in 0..1_000_000)
                }
            }.getOrElse {
                // Repair only with CAS against these exact corrupt bytes; never erase a newer claim.
                record(context, trigger, "INVALID_STATE_REINITIALIZING", null)
                null
            }
        }
        return SourceAppAutoRecoveryRunner.Stored(token, state)
    }

    private fun record(context: Context, trigger: String, outcome: String,
        decision: SourceAppAutoRecoveryPolicy.Decision?) {
        // Diagnostic failures must never turn a once-per-ten-minutes launch into a launch loop.
        runCatching {
            val state = decision?.nextState
            BridgeEventStore.recordDetailedThrottled(
                context = context, category = "source_app", stage = "automatic_recovery",
                throttleKey = "source_app_auto_recovery_$outcome", outcome = outcome,
                summary = when (outcome) {
                    "ATTEMPT_CLAIMED" -> "血糖持续未更新，已登记本次自动打开动态的尝试"
                    "REQUEST_DISPATCHED" -> "已请求打开当前动态，继续等待有效血糖"
                    "LAUNCH_FAILED" -> "本次无法打开动态，10分钟后仍无数据将重试"
                    "RECOVERED" -> "有效血糖已恢复，停止本轮自动打开动态"
                    "PREFLIGHT_COMPLETED" -> "硅基动感健康打开前通知复核完成，重新检查血糖状态"
                    "PREFLIGHT_DEFERRED" -> "打开前通知复核未完成，本次暂不打开动态"
                    "BRIDGE_HANDOFF_REQUESTED" -> "已将硅基动感健康恢复复核交给通知进程"
                    "BRIDGE_HANDOFF_THROTTLED" -> "通知进程复核请求已发出，等待本轮处理"
                    "BRIDGE_HANDOFF_FAILED" -> "本次无法把硅基动感健康复核交给通知进程"
                    "CANCELLED" -> "自动打开前数据或来源已变化，本次取消"
                    "WAITING_FOR_TEN_MINUTES" -> "血糖暂未更新，等待满10分钟再尝试打开动态"
                    "SENSOR_INITIALIZING" -> "传感器首次初始化中，暂不自动打开动态"
                    "DATA_FRESH" -> "血糖正常，自动恢复处于监测状态"
                    "COMMIT_FAILED" -> "自动打开的重试记录未能保存，未启动动态"
                    "CONTENDED" -> "其他检查正在更新自动恢复状态，等待下一次复核"
                    "INVALID_STATE_REINITIALIZING" -> "自动恢复记录不可用，正在重新建立监测"
                    "RECOVERY_WINDOW_REQUEST_FAILED" -> "已尝试打开动态，但通知重读请求未能发出"
                    else -> "自动打开动态状态：$outcome"
                },
                details = mapOf(
                    "trigger" to trigger.take(80),
                    "sourceId" to state?.sourcePackage?.let(GlucoseSourceStore::idForPackage),
                    "decisionReason" to decision?.reason,
                    "dataGapMillis" to decision?.dataGapMillis,
                    "firstDelayMillis" to SourceAppAutoRecoveryPolicy.FIRST_DELAY_MILLIS,
                    "retryIntervalMillis" to SourceAppAutoRecoveryPolicy.RETRY_INTERVAL_MILLIS,
                    "nextAttemptInMillis" to decision?.nextAttemptInMillis,
                    "lastAttemptAt" to state?.lastAttemptWall?.takeIf { it > 0L },
                    "attemptCount" to state?.attemptCount,
                    "overlayAllowed" to Settings.canDrawOverlays(context),
                    "keyguardLocked" to context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked,
                    "interactive" to context.getSystemService(PowerManager::class.java)?.isInteractive,
                    "activityVisibleVerified" to false,
                    "glucoseRecovered" to (outcome == "RECOVERED"),
                    "glucoseContentIncluded" to false, "notificationContentIncluded" to false
                ),
                minIntervalMillis = if (outcome in setOf("ATTEMPT_CLAIMED", "REQUEST_DISPATCHED",
                        "LAUNCH_FAILED", "CANCELLED", "RECOVERED")) 0L else 10 * 60_000L
            )
        }
    }
}
