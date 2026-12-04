package com.sam.closedloop.notification

import android.content.Context
import android.os.SystemClock
import com.sam.closedloop.data.BridgeEventStore
import com.sam.closedloop.data.GlucoseAlertStore
import com.sam.closedloop.data.GlucoseAlertZone
import com.sam.closedloop.data.GlucoseDataLossAlertState
import com.sam.closedloop.data.GlucoseDataLossAlertStore
import com.sam.closedloop.data.GlucoseSourceStore
import com.sam.closedloop.health.BridgeHealthEvaluator

/**
 * Independent sound alert for a sustained loss of usable glucose data.
 *
 * It deliberately consumes the shared health snapshot instead of parser callbacks: malformed
 * notifications, a stale listener, a missing source notification and a normal no-data gap all
 * converge here without ever affecting glucose persistence or AAPS delivery.
 */
object GlucoseDataLossAlertManager {
    @Synchronized
    fun evaluate(
        context: Context,
        health: BridgeHealthEvaluator.Snapshot,
        trigger: String
    ) {
        val appContext = context.applicationContext
        // Setup has not started yet; absence of a selected CGM is not a data-loss incident.
        if (!health.sourceSelected) return
        val config = GlucoseAlertStore.config(appContext)
        val previous = GlucoseDataLossAlertStore.state(appContext)
        if (!config.dataLossAlertEnabled) {
            if (previous != GlucoseDataLossAlertState()) {
                GlucoseAlarmPlayer.stopAlarm(GlucoseAlarmPlayer.AlarmOwner.DATA_LOSS)
                GlucoseDataLossAlertStore.clear(appContext)
                record(
                    appContext,
                    stage = "monitoring_stopped",
                    outcome = if (config.dataLossAlertEnabled) "POLICY_RESTRICTED" else "DISABLED",
                    summary = if (config.dataLossAlertEnabled) {
                        "断联声音报警因本地使用状态受限而停止"
                    } else {
                        "断联声音报警已关闭"
                    },
                    health = health,
                    configDelayMinutes = config.dataLossAlertDelayMinutes,
                    trigger = trigger,
                    state = previous,
                    monitoringEnabled = config.dataLossAlertEnabled
                )
            }
            return
        }

        val selection = GlucoseSourceStore.confirmedSelection(appContext)
        if (selection == null) {
            BridgeEventStore.recordDetailedThrottled(
                context = appContext,
                category = "glucose_alert",
                throttleKey = "data_loss_alert_source_authority_unavailable",
                stage = "data_loss_alert_evaluate",
                outcome = "SOURCE_AUTHORITY_UNAVAILABLE",
                summary = "断联声音报警暂未运行：血糖来源权威状态不可读",
                details = mapOf(
                    "trigger" to trigger,
                    "glucoseContentIncluded" to false
                ),
                minIntervalMillis = 30 * 60_000L
            )
            return
        }
        if (selection != health.selection) return
        val sourcePackage = selection.source.packageName
        val decision = GlucoseDataLossAlertPolicy.evaluate(
            input = GlucoseDataLossAlertPolicy.Input(
                enabled = true,
                delayMinutes = config.dataLossAlertDelayMinutes,
                sourcePackage = sourcePackage,
                listenerState = health.listenerState,
                glucoseState = health.glucoseState,
                listenerHeartbeatAt = health.listenerHeartbeatAt,
                lastGlucoseAt = health.lastGlucoseAt,
                now = health.evaluatedAt,
                nowElapsed = SystemClock.elapsedRealtime()
            ),
            previous = previous
        )
        if (shouldPersistEvaluation(previous, decision.nextState, health.evaluatedAt)) {
            GlucoseDataLossAlertStore.save(appContext, decision.nextState)
        }
        if (decision.recovered) {
            record(
                appContext,
                stage = "incident_state",
                outcome = "RECOVERED",
                summary = "收到新的有效血糖，断联声音报警重新进入监测",
                health = health,
                configDelayMinutes = config.dataLossAlertDelayMinutes,
                trigger = trigger,
                state = previous
            )
        } else if (decision.incidentStarted) {
            record(
                appContext,
                stage = "incident_state",
                outcome = "STARTED",
                summary = "检测到血糖读取异常，已开始计算断联报警时长",
                health = health,
                configDelayMinutes = config.dataLossAlertDelayMinutes,
                trigger = trigger,
                state = decision.nextState,
                dueAt = decision.dueAt
            )
        }
        if (!decision.shouldAttemptSound) return

        val attemptedAt = health.evaluatedAt
        val attemptedState = decision.nextState.copy(lastSoundAttemptAt = attemptedAt)
        val repeatReminder = attemptedState.alertedAt > 0L
        GlucoseDataLossAlertStore.save(appContext, attemptedState)
        val criticalAlarmActive = GlucoseAlarmPlayer.isCriticalAlarmActive()
        val soundStarted = if (criticalAlarmActive) {
            false
        } else {
            GlucoseAlarmPlayer.playAlarm(
                context = appContext,
                zone = GlucoseAlertZone.HIGH,
                configuredSoundUri = null,
                durationMillis = GlucoseAlarmPlayer.MAX_ALARM_DURATION_MILLIS,
                forceSound = true,
                owner = GlucoseAlarmPlayer.AlarmOwner.DATA_LOSS
            ) {
                record(
                    appContext,
                    stage = "sound_output",
                    outcome = "COMPLETED",
                    summary = "本次断联声音报警已自动停止",
                    health = null,
                    configDelayMinutes = config.dataLossAlertDelayMinutes,
                    trigger = "sound_timeout",
                    state = GlucoseDataLossAlertStore.state(appContext)
                )
            }
        }
        val delivered = soundStarted || criticalAlarmActive
        val finalState = attemptedState.copy(alertedAt = if (delivered) attemptedAt else 0L)
        GlucoseDataLossAlertStore.save(appContext, finalState)
        record(
            appContext,
            stage = "sound_output",
            outcome = when {
                soundStarted && repeatReminder -> "REPEATED"
                soundStarted -> "ALERTED"
                criticalAlarmActive -> "SUPPRESSED_BY_CRITICAL_LOW"
                else -> "FAILED_RETRY_PENDING"
            },
            summary = when {
                soundStarted && repeatReminder -> "血糖数据仍未恢复，已重复断联声音报警"
                soundStarted -> "血糖数据持续异常，已首次触发断联声音报警"
                criticalAlarmActive -> "严重低血糖报警正在播放，未叠加断联声音"
                else -> "断联声音播放失败，将在冷却后重试"
            },
            health = health,
            configDelayMinutes = config.dataLossAlertDelayMinutes,
            trigger = trigger,
            state = finalState,
            dueAt = decision.dueAt,
            extra = mapOf(
                "forcedSound" to true,
                "criticalLowAlarmActive" to criticalAlarmActive,
                "soundStarted" to soundStarted,
                "repeatReminder" to repeatReminder,
                "previousAlertedAt" to attemptedState.alertedAt.takeIf { it > 0L },
                "repeatIntervalMinutes" to config.dataLossAlertDelayMinutes,
                "alarmVolumePercent" to GlucoseAlertManager.alarmVolumePercent(appContext),
                "ringerMode" to GlucoseAlarmPlayer.ringerModeName(appContext),
                "retryPending" to !delivered
            )
        )
    }

    /** Must run before threshold-alarm evaluation so a recovered gap cannot stop a new low/high alarm. */
    @Synchronized
    fun onFreshReading(
        context: Context,
        sourcePackage: String? = null,
        now: Long = System.currentTimeMillis()
    ) {
        val appContext = context.applicationContext
        val previous = GlucoseDataLossAlertStore.state(appContext)
        if (!GlucoseAlertStore.config(appContext).dataLossAlertEnabled) {
            GlucoseAlarmPlayer.stopAlarm(GlucoseAlarmPlayer.AlarmOwner.DATA_LOSS)
            if (previous != GlucoseDataLossAlertState()) {
                GlucoseDataLossAlertStore.clear(appContext)
            }
            return
        }
        val resolvedSource = sourcePackage
            ?: GlucoseSourceStore.selectedPackageForOutput(appContext)
            ?: return
        val stopped = GlucoseAlarmPlayer.stopAlarm(GlucoseAlarmPlayer.AlarmOwner.DATA_LOSS)
        GlucoseDataLossAlertStore.save(
            appContext,
            GlucoseDataLossAlertState(
                sourcePackage = resolvedSource,
                lastEvaluatedAt = now,
                lastEvaluatedElapsed = SystemClock.elapsedRealtime()
            )
        )
        if (previous.incidentStartedAt > 0L || previous.alertedAt > 0L || stopped) {
            BridgeEventStore.recordDetailed(
                context = appContext,
                category = "glucose_alert",
                stage = "data_loss_alert_incident_state",
                outcome = "RECOVERED_BY_FRESH_READING",
                summary = "新血糖已先解除断联声音，再进入高低血糖报警判断",
                details = mapOf(
                    "incidentStartedAt" to previous.incidentStartedAt.takeIf { it > 0L },
                    "alertedAt" to previous.alertedAt.takeIf { it > 0L },
                    "dataLossSoundStopped" to stopped,
                    "recoveryOrdering" to "DATA_LOSS_THEN_THRESHOLD_ALERT",
                    "glucoseContentIncluded" to false
                )
            )
        }
    }

    @Synchronized
    fun onConfigChanged(
        context: Context,
        previouslyEnabled: Boolean,
        now: Long = System.currentTimeMillis()
    ) {
        val appContext = context.applicationContext
        val config = GlucoseAlertStore.config(appContext)
        if (!config.dataLossAlertEnabled) {
            val stopped = GlucoseAlarmPlayer.stopAlarm(GlucoseAlarmPlayer.AlarmOwner.DATA_LOSS)
            val hadState = GlucoseDataLossAlertStore.state(appContext) != GlucoseDataLossAlertState()
            GlucoseDataLossAlertStore.clear(appContext)
            if (previouslyEnabled || hadState || stopped) {
                BridgeEventStore.recordDetailed(
                    appContext,
                    "glucose_alert",
                    "data_loss_alert_settings",
                    "DISABLED",
                    "用户已关闭断联声音报警",
                    mapOf(
                        "soundStopped" to stopped,
                        "delayMinutes" to config.dataLossAlertDelayMinutes
                    )
                )
            }
            return
        }
        if (!previouslyEnabled) {
            val sourcePackage = GlucoseSourceStore.selectedPackageForOutput(appContext) ?: return
            GlucoseAlarmPlayer.stopAlarm(GlucoseAlarmPlayer.AlarmOwner.DATA_LOSS)
            GlucoseDataLossAlertStore.save(
                appContext,
                GlucoseDataLossAlertState(
                    sourcePackage = sourcePackage,
                    monitoringStartedAt = now,
                    lastEvaluatedAt = now,
                    lastEvaluatedElapsed = SystemClock.elapsedRealtime()
                )
            )
            BridgeEventStore.recordDetailed(
                appContext,
                "glucose_alert",
                "data_loss_alert_settings",
                "ARMED",
                "断联声音报警已开启，将从本次设置保存后开始计时",
                mapOf(
                    "delayMinutes" to config.dataLossAlertDelayMinutes,
                    "forcedSound" to true,
                    "glucoseContentIncluded" to false
                )
            )
        }
    }

    @Synchronized
    fun resetForSourceChange(
        context: Context,
        now: Long = System.currentTimeMillis()
    ) {
        val appContext = context.applicationContext
        if (!GlucoseAlertStore.config(appContext).dataLossAlertEnabled) {
            GlucoseAlarmPlayer.stopAlarm(GlucoseAlarmPlayer.AlarmOwner.DATA_LOSS)
            GlucoseDataLossAlertStore.clear(appContext)
            return
        }
        val sourcePackage = GlucoseSourceStore.selectedPackageForOutput(appContext) ?: return
        val stopped = GlucoseAlarmPlayer.stopAlarm(GlucoseAlarmPlayer.AlarmOwner.DATA_LOSS)
        GlucoseDataLossAlertStore.save(
            appContext,
            GlucoseDataLossAlertState(
                sourcePackage = sourcePackage,
                monitoringStartedAt = now,
                lastEvaluatedAt = now,
                lastEvaluatedElapsed = SystemClock.elapsedRealtime()
            )
        )
        BridgeEventStore.recordDetailed(
            appContext,
            "glucose_alert",
            "data_loss_alert_source_changed",
            "RESET",
            "切换血糖来源后，断联报警已按新来源重新计时",
            mapOf(
                "soundStopped" to stopped,
                "glucoseContentIncluded" to false
            )
        )
    }

    private fun record(
        context: Context,
        stage: String,
        outcome: String,
        summary: String,
        health: BridgeHealthEvaluator.Snapshot?,
        configDelayMinutes: Int,
        trigger: String,
        state: GlucoseDataLossAlertState,
        dueAt: Long? = null,
        monitoringEnabled: Boolean = true,
        extra: Map<String, Any?> = emptyMap()
    ) {
        BridgeEventStore.recordDetailed(
            context = context,
            category = "glucose_alert",
            stage = "data_loss_alert_$stage",
            outcome = outcome,
            summary = summary,
            details = mapOf(
                "trigger" to trigger,
                "enabled" to monitoringEnabled,
                "delayMinutes" to configDelayMinutes,
                "listenerState" to health?.listenerState?.name,
                "listenerConnected" to health?.listenerConnected,
                "listenerHeartbeatAgeMillis" to health?.listenerHeartbeatAgeMillis,
                "glucoseState" to health?.glucoseState?.name,
                "sourceNotificationState" to health?.sourceNotificationState?.name,
                "glucoseAgeMillis" to health?.glucoseAgeMillis,
                "problemKind" to state.problemKind,
                "monitoringStartedAt" to state.monitoringStartedAt.takeIf { it > 0L },
                "incidentStartedAt" to state.incidentStartedAt.takeIf { it > 0L },
                "dueAt" to dueAt,
                "lastSoundAttemptAt" to state.lastSoundAttemptAt.takeIf { it > 0L },
                "alertedAt" to state.alertedAt.takeIf { it > 0L },
                "firstTriggerAndRepeatUseSameInterval" to true,
                "repeatUntilFreshReading" to true,
                "glucoseContentIncluded" to false
            ) + extra
        )
    }

    private fun shouldPersistEvaluation(
        previous: GlucoseDataLossAlertState,
        next: GlucoseDataLossAlertState,
        now: Long
    ): Boolean {
        val durableTransition = previous.sourcePackage != next.sourcePackage ||
            previous.monitoringStartedAt != next.monitoringStartedAt ||
            previous.incidentStartedAt != next.incidentStartedAt ||
            previous.problemKind != next.problemKind ||
            previous.lastSoundAttemptAt != next.lastSoundAttemptAt ||
            previous.alertedAt != next.alertedAt
        return durableTransition ||
            previous.lastEvaluatedAt <= 0L ||
            now - previous.lastEvaluatedAt >= EVALUATION_PERSIST_INTERVAL_MILLIS
    }

    private const val EVALUATION_PERSIST_INTERVAL_MILLIS = 60_000L
}
