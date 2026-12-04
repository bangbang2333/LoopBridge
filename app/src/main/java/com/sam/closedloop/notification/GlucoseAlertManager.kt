package com.sam.closedloop.notification

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import com.sam.closedloop.data.BridgeEventStore
import com.sam.closedloop.data.CriticalLowAlarmStore
import com.sam.closedloop.data.GlucoseAlertState
import com.sam.closedloop.data.GlucoseAlertConfig
import com.sam.closedloop.data.GlucoseAlertStore
import com.sam.closedloop.data.GlucoseAlertZone
import com.sam.closedloop.data.GlucoseSourceStore
import java.util.Calendar
import kotlin.math.min

/** Ordinary configurable alarms plus a separate non-configurable severe-low safety alarm. */
object GlucoseAlertManager {
    const val ACTION_ALERT_STATE_CHANGED = "com.sam.closedloop.GLUCOSE_ALERT_STATE_CHANGED"

    fun handleReading(
        context: Context,
        valueMmolL: Double,
        measuredAt: Long
    ) = handleReadingAt(
        context,
        valueMmolL,
        measuredAt,
        System.currentTimeMillis()
    )

    internal fun handleReadingAt(
        context: Context,
        valueMmolL: Double,
        measuredAt: Long,
        now: Long,
        expectedSourcePackage: String? = null
    ) {
        val appContext = context.applicationContext
        if (!sourceSelectionAllowsOutput(
                appContext,
                expectedSourcePackage,
                "before_glucose_alert_evaluation"
            )
        ) return
        // Resolve a data-loss incident before this same accepted reading can start a high/low
        // alarm. Recovery cleanup can therefore never stop a newly-started threshold sound.
        GlucoseDataLossAlertManager.onFreshReading(
            appContext,
            sourcePackage = expectedSourcePackage,
            now = now
        )
        if (handleCriticalLowReading(
                appContext,
                valueMmolL,
                measuredAt,
                now,
                expectedSourcePackage
            )
        ) return
        if (!sourceSelectionAllowsOutput(
                appContext,
                expectedSourcePackage,
                "before_ordinary_glucose_alert"
            )
        ) return
        val config = GlucoseAlertStore.config(appContext)
        val previous = GlucoseAlertStore.state(appContext)
        if (!config.enabled) {
            if (previous.zone != GlucoseAlertZone.NORMAL || previous.alarmSoundUntil > 0L) {
                GlucoseAlarmPlayer.stopAlarm()
                GlucoseAlertStore.saveState(appContext, GlucoseAlertState())
                notifyStateChanged(appContext)
            }
            return
        }

        val quietHoursActive = isQuietHoursActive(config, now)
        val decision = GlucoseAlertPolicy.evaluate(
            config,
            previous,
            valueMmolL,
            measuredAt,
            now,
            quietHoursActive
        )
        var nextState = decision.nextState
        var deliveryRoute: String? = null
        var alarmStarted = false
        val ringerMode = GlucoseAlarmPlayer.ringerModeName(appContext)
        val soundAllowedByRingerMode = GlucoseAlarmPlayer.isSoundAllowed(appContext)
        val soundAllowedByConfig = config.forceAlarmSound || soundAllowedByRingerMode
        var soundSuppressedByRingerMode = false
        when {
            decision.shouldAlert && soundAllowedByConfig -> {
                val alertAt = decision.nextState.lastAlertAt
                val soundDurationMillis = min(
                    GlucoseAlarmPlayer.MAX_ALARM_DURATION_MILLIS,
                    millisUntilQuietHoursStart(config, now)
                )
                alarmStarted = GlucoseAlarmPlayer.playAlarm(
                    appContext,
                    decision.nextState.zone,
                    soundUri(config, decision.nextState.zone),
                    soundDurationMillis,
                    forceSound = config.forceAlarmSound
                ) {
                    onAlarmTimedOut(appContext, alertAt)
                }
                deliveryRoute = if (alarmStarted) "DIRECT_ALARM_PLAYER" else "FAILED"
                nextState = nextState.copy(
                    alarmSoundUntil = if (alarmStarted) {
                        now + soundDurationMillis
                    } else {
                        0L
                    },
                    warningAnimationUntil = if (alarmStarted) now + soundDurationMillis else 0L
                )
            }
            decision.shouldAlert -> {
                soundSuppressedByRingerMode = true
                deliveryRoute = "SUPPRESSED_RINGER_MODE_$ringerMode"
                nextState = nextState.copy(
                    alarmSoundUntil = 0L,
                    warningAnimationUntil = now + GlucoseAlarmPlayer.MAX_ALARM_DURATION_MILLIS
                )
            }
            decision.shouldClear -> {
                GlucoseAlarmPlayer.stopAlarm()
                nextState = nextState.copy(alarmSoundUntil = 0L, warningAnimationUntil = 0L)
            }
        }
        GlucoseAlertStore.saveState(appContext, nextState)
        if (decision.shouldAlert || decision.shouldClear) notifyStateChanged(appContext)

        val details = mapOf(
            "enabled" to config.enabled,
            "value" to valueMmolL,
            "measuredAt" to measuredAt,
            "evaluatedAt" to now,
            "readingAgeMillis" to (now - measuredAt),
            "lowThreshold" to config.lowMmolL,
            "highThreshold" to config.highMmolL,
            "previousZone" to previous.zone.name,
            "nextZone" to nextState.zone.name,
            "reason" to decision.reason,
            "repeatMinutes" to config.repeatMinutes,
            "quietHoursEnabled" to config.quietHoursEnabled,
            "quietStartMinutes" to config.quietStartMinutes,
            "quietEndMinutes" to config.quietEndMinutes,
            "quietHoursActive" to quietHoursActive,
            "lastAlertAt" to nextState.lastAlertAt,
            "alarmSoundUntil" to nextState.alarmSoundUntil,
            "warningAnimationUntil" to nextState.warningAnimationUntil,
            "deliveryRoute" to deliveryRoute,
            "soundProfile" to soundProfile(config, nextState.zone),
            "alarmVolumePercent" to alarmVolumePercent(appContext),
            "forceAlarmSound" to config.forceAlarmSound,
            "ringerMode" to ringerMode,
            "soundAllowedByRingerMode" to soundAllowedByRingerMode,
            "soundAllowedByConfig" to soundAllowedByConfig,
            "soundSuppressedByRingerMode" to soundSuppressedByRingerMode,
            "userCanPause" to false,
            "alertNotificationPosted" to false
        )
        if (decision.reason == "unchanged" && nextState.zone == GlucoseAlertZone.NORMAL) {
            BridgeEventStore.recordDetailedThrottled(
                appContext,
                category = "glucose_alert",
                throttleKey = "normal_evaluation",
                stage = "evaluate",
                outcome = "NORMAL",
                summary = "血糖报警监测正常",
                details = details,
                minIntervalMillis = 60 * 60_000L
            )
            return
        }

        BridgeEventStore.recordDetailed(
            appContext,
            category = "glucose_alert",
            stage = "evaluate",
            outcome = when {
                decision.shouldAlert && alarmStarted -> "ALERTED"
                soundSuppressedByRingerMode -> "SOUND_SUPPRESSED"
                decision.shouldAlert -> "ALERT_FAILED"
                decision.shouldClear -> "RECOVERED"
                else -> "SUPPRESSED"
            },
            summary = when {
                decision.shouldAlert && alarmStarted -> "已触发${zoneLabel(nextState.zone)}"
                soundSuppressedByRingerMode -> "手机处于静音或震动模式，已禁止血糖报警声音"
                decision.shouldAlert -> "普通血糖报警声音播放失败"
                decision.shouldClear -> "血糖已恢复，报警已解除"
                else -> "本次血糖未触发报警：${decision.reason}"
            },
            details = details
        )
        if (decision.shouldAlert || decision.shouldClear) requestDiagnosticUpload(appContext)
    }

    fun preview(
        context: Context,
        zone: GlucoseAlertZone,
        soundUri: String? = null,
        continuous: Boolean = false
    ): Boolean {
        val appContext = context.applicationContext
        val started = GlucoseAlarmPlayer.playPreview(
            appContext,
            zone,
            soundUri,
            continuous,
            forceSound = true
        )
        val ringerMode = GlucoseAlarmPlayer.ringerModeName(appContext)
        BridgeEventStore.recordDetailed(
            appContext,
            "glucose_alert",
            "preview",
            if (started) "STARTED" else "FAILED",
            if (started) "用户已试听${zoneLabel(zone)}" else "普通血糖报警试听失败",
            mapOf(
                "alarmVolumePercent" to alarmVolumePercent(appContext),
                "ringerMode" to ringerMode,
                "soundAllowedByRingerMode" to GlucoseAlarmPlayer.isSoundAllowed(appContext),
                "previewAlwaysAudible" to true,
                "durationMillis" to GlucoseAlarmPlayer.PREVIEW_DURATION_MILLIS,
                "continuous" to continuous,
                "zone" to zone.name,
                "soundProfile" to if (soundUri.isNullOrBlank()) "SYSTEM_DEFAULT" else "USER_SELECTED",
                "independentFromRealAlarm" to true
            )
        )
        requestDiagnosticUpload(appContext)
        return started
    }

    fun onRingerModeChanged(context: Context) {
        val appContext = context.applicationContext
        val ringerMode = GlucoseAlarmPlayer.ringerModeName(appContext)
        if (GlucoseAlertStore.config(appContext).forceAlarmSound) return
        if (GlucoseAlarmPlayer.isSoundAllowed(appContext)) return
        val stopped = GlucoseAlarmPlayer.stopForMutedRingerMode()
        if (!stopped.alarmStopped && !stopped.previewStopped) return

        if (stopped.alarmStopped) {
            val current = GlucoseAlertStore.state(appContext)
            GlucoseAlertStore.saveState(appContext, current.copy(alarmSoundUntil = 0L))
            notifyStateChanged(appContext)
        }
        BridgeEventStore.recordDetailed(
            appContext,
            "glucose_alert",
            "ringer_mode_changed",
            "SOUND_STOPPED",
            "手机切换为静音或震动模式，已立即停止血糖报警声音",
            mapOf(
                "ringerMode" to ringerMode,
                "alarmStopped" to stopped.alarmStopped,
                "previewStopped" to stopped.previewStopped,
                "alarmVolumePercent" to alarmVolumePercent(appContext)
            )
        )
        requestDiagnosticUpload(appContext)
    }

    fun stopPreview() {
        GlucoseAlarmPlayer.stopPreview()
    }

    /**
     * Alert runtime state belongs to the previously selected CGM source. Reusing its
     * timestamp/zone after a source switch can suppress the first reading from the new source
     * or keep an old alarm sounding against unrelated data.
     */
    fun resetForSourceChange(context: Context) {
        val appContext = context.applicationContext
        GlucoseAlarmPlayer.stopAlarm()
        GlucoseAlertStore.saveState(appContext, GlucoseAlertState())
        notifyStateChanged(appContext)
        BridgeEventStore.recordDetailed(
            appContext,
            category = "glucose_alert",
            stage = "source_changed",
            outcome = "RESET",
            summary = "切换动态血糖来源后已清除旧来源报警状态"
        )
    }

    fun notifyConfigChanged(
        context: Context,
        dataLossAlertPreviouslyEnabled: Boolean =
            GlucoseAlertStore.config(context).dataLossAlertEnabled
    ) {
        context.applicationContext.sendBroadcast(
            Intent(context.applicationContext, GlucoseAlertActionReceiver::class.java)
                .setAction(AlertEventCore.ACTION_CONFIG_CHANGED)
                .putExtra(
                    AlertEventCore.EXTRA_DATA_LOSS_ALERT_PREVIOUSLY_ENABLED,
                    dataLossAlertPreviouslyEnabled
                )
        )
    }

    fun requestCriticalAcknowledgement(context: Context) {
        context.applicationContext.sendBroadcast(
            Intent(context.applicationContext, GlucoseAlertActionReceiver::class.java)
                .setAction(AlertEventCore.ACTION_CRITICAL_LOW_ACKNOWLEDGED)
        )
    }

    fun acknowledgeCriticalLowAlarm(context: Context) {
        val appContext = context.applicationContext
        val state = CriticalLowAlarmStore.state(appContext)
        if (!state.active || state.acknowledged) return
        val acknowledgedAt = System.currentTimeMillis()
        CriticalLowAlarmStore.save(
            appContext,
            state.copy(acknowledged = true, acknowledgedAt = acknowledgedAt)
        )
        val outputStopped = GlucoseAlarmPlayer.stopCriticalAlarm()
        CriticalLowAlarmNotifier.cancel(appContext)
        notifyStateChanged(appContext)
        BridgeEventStore.recordDetailed(
            appContext,
            category = "glucose_alert",
            stage = "critical_low_acknowledged",
            outcome = "ACKNOWLEDGED",
            summary = "用户已确认收到严重低血糖提醒",
            details = mapOf(
                "triggerBelowMmolL" to CriticalLowAlarmPolicy.TRIGGER_BELOW_MMOL_L,
                "lastValueMmolL" to state.lastValueMmolL,
                "lastMeasurementAt" to state.lastMeasurementAt,
                "triggeredAt" to state.triggeredAt,
                "acknowledgedAt" to acknowledgedAt,
                "outputStopped" to outputStopped
            )
        )
        requestDiagnosticUpload(appContext)
    }

    fun isCriticalLowAlarmActive(context: Context): Boolean {
        val state = CriticalLowAlarmStore.state(context)
        return state.active && !state.acknowledged
    }

    fun restoreCriticalLowAlarmIfNeeded(context: Context) {
        val appContext = context.applicationContext
        val state = CriticalLowAlarmStore.state(appContext)
        if (!state.active || state.acknowledged) {
            CriticalLowAlarmNotifier.cancel(appContext)
            return
        }
        val output = GlucoseAlarmPlayer.playCriticalAlarm(
            appContext,
            GlucoseAlertStore.config(appContext).lowSoundUri
        )
        val delivery = CriticalLowAlarmNotifier.post(appContext, state)
        notifyStateChanged(appContext)
        BridgeEventStore.recordDetailedThrottled(
            context = appContext,
            category = "glucose_alert",
            throttleKey = "critical_low_restore",
            stage = "critical_low_restore",
            outcome = if (output.anyOutputStarted) "RESTORED" else "OUTPUT_FAILED",
            summary = if (output.anyOutputStarted) {
                "严重低血糖报警已恢复并继续等待用户确认"
            } else {
                "严重低血糖报警输出恢复失败"
            },
            details = mapOf(
                "soundStarted" to output.soundStarted,
                "vibrationStarted" to output.vibrationStarted,
                "notificationPosted" to delivery.posted,
                "notificationsEnabled" to delivery.notificationsEnabled,
                "fullScreenAllowed" to delivery.fullScreenAllowed,
                "dndAccessGranted" to delivery.dndAccessGranted,
                "lastMeasurementAt" to state.lastMeasurementAt,
                "triggeredAt" to state.triggeredAt
            ),
            minIntervalMillis = 5 * 60_000L
        )
    }

    fun acknowledgeFromForeground(context: Context) {
        context.applicationContext.sendBroadcast(
            Intent(context.applicationContext, GlucoseAlertActionReceiver::class.java)
                .setAction(AlertEventCore.ACTION_FOREGROUND_ACKNOWLEDGED)
        )
    }

    fun stopAlarmForConfigChange(context: Context) {
        GlucoseAlarmPlayer.stopAlarm()
        val current = GlucoseAlertStore.state(context)
        if (current.alarmSoundUntil != 0L || current.warningAnimationUntil != 0L) {
            GlucoseAlertStore.saveState(
                context,
                current.copy(alarmSoundUntil = 0L, warningAnimationUntil = 0L)
            )
        }
        notifyStateChanged(context)
    }

    /** Stops only configurable ordinary alerts; the severe-low player and incident survive. */
    fun stopOrdinaryForPolicy(context: Context) {
        val appContext = context.applicationContext
        GlucoseAlarmPlayer.stopAlarm()
        GlucoseAlarmPlayer.stopPreview()
        val current = GlucoseAlertStore.state(appContext)
        if (current != GlucoseAlertState()) {
            GlucoseAlertStore.saveState(appContext, GlucoseAlertState())
            notifyStateChanged(appContext)
        }
    }

    fun stopAlarmForForegroundAcknowledgement(context: Context) {
        val now = System.currentTimeMillis()
        val current = GlucoseAlertStore.state(context)
        if (current.alarmSoundUntil <= now) return
        val soundStopAt = now + FOREGROUND_SOUND_GRACE_MILLIS
        val warningStopAt = now + FOREGROUND_WARNING_DURATION_MILLIS
        val delayed = GlucoseAlarmPlayer.stopAlarmAfter(FOREGROUND_SOUND_GRACE_MILLIS) {
            finishForegroundAcknowledgement(context, current.lastAlertAt)
        }
        GlucoseAlertStore.saveState(
            context,
            current.copy(
                alarmSoundUntil = if (delayed) soundStopAt else 0L,
                warningAnimationUntil = warningStopAt
            )
        )
        BridgeEventStore.recordDetailed(
            context,
            "glucose_alert",
            "foreground_acknowledged",
            "ACKNOWLEDGED",
            "用户进入闭环助手前台，报警声音将在1秒内停止，警告动效保留5秒",
            mapOf(
                "zone" to current.zone.name,
                "lastValueMmolL" to current.lastValueMmolL,
                "lastMeasurementAt" to current.lastMeasurementAt,
                "lastAlertAt" to current.lastAlertAt,
                "plannedSoundUntil" to current.alarmSoundUntil,
                "acknowledgedAt" to now,
                "soundStopsAt" to if (delayed) soundStopAt else now,
                "warningAnimationStopsAt" to warningStopAt
            )
        )
        notifyStateChanged(context)
        requestDiagnosticUpload(context)
    }

    fun isAlarmSounding(context: Context, now: Long = System.currentTimeMillis()): Boolean {
        if (isCriticalLowAlarmActive(context)) return true
        val config = GlucoseAlertStore.config(context)
        val state = GlucoseAlertStore.state(context)
        return config.enabled && state.zone != GlucoseAlertZone.NORMAL && state.alarmSoundUntil > now
    }

    fun isWarningAnimationActive(
        context: Context,
        now: Long = System.currentTimeMillis()
    ): Boolean {
        if (isCriticalLowAlarmActive(context)) return true
        val config = GlucoseAlertStore.config(context)
        val state = GlucoseAlertStore.state(context)
        return config.enabled && state.zone != GlucoseAlertZone.NORMAL &&
            state.warningAnimationUntil > now
    }

    fun alarmVolumePercent(context: Context): Int {
        val manager = context.getSystemService(AudioManager::class.java)
        val max = manager.getStreamMaxVolume(AudioManager.STREAM_ALARM).coerceAtLeast(1)
        return manager.getStreamVolume(AudioManager.STREAM_ALARM) * 100 / max
    }

    private fun handleCriticalLowReading(
        context: Context,
        valueMmolL: Double,
        measuredAt: Long,
        now: Long,
        expectedSourcePackage: String?
    ): Boolean {
        val previous = CriticalLowAlarmStore.state(context)
        val decision = CriticalLowAlarmPolicy.evaluate(
            previous = previous,
            valueMmolL = valueMmolL,
            measuredAt = measuredAt,
            now = now
        )
        if (!sourceSelectionAllowsOutput(
                context,
                expectedSourcePackage,
                "before_critical_low_state_and_output"
            )
        ) return true
        if (decision.nextState != previous) {
            CriticalLowAlarmStore.save(context, decision.nextState)
        }
        if (decision.shouldClearAcknowledgedIncident) {
            CriticalLowAlarmNotifier.cancel(context)
            notifyStateChanged(context)
            BridgeEventStore.recordDetailed(
                context,
                category = "glucose_alert",
                stage = "critical_low_rearmed",
                outcome = "REARMED",
                summary = "严重低血糖安全报警已重新进入监测状态",
                details = mapOf(
                    "rearmAtOrAboveMmolL" to CriticalLowAlarmPolicy.REARM_AT_OR_ABOVE_MMOL_L,
                    "valueMmolL" to valueMmolL,
                    "measuredAt" to measuredAt
                )
            )
            requestDiagnosticUpload(context)
            return false
        }
        if (!decision.shouldKeepIncidentIsolated) return false

        if (!decision.nextState.acknowledged) {
            val config = GlucoseAlertStore.config(context)
            val output = GlucoseAlarmPlayer.playCriticalAlarm(context, config.lowSoundUri)
            val delivery = CriticalLowAlarmNotifier.post(context, decision.nextState)
            notifyStateChanged(context)
            if (decision.shouldStart) {
                BridgeEventStore.recordDetailed(
                    context,
                    category = "glucose_alert",
                    stage = "critical_low_triggered",
                    outcome = if (output.anyOutputStarted) "ALERTED" else "OUTPUT_FAILED",
                    summary = "已触发严重低血糖安全报警",
                    details = mapOf(
                        "valueMmolL" to valueMmolL,
                        "measuredAt" to measuredAt,
                        "readingAgeMillis" to (now - measuredAt),
                        "triggerBelowMmolL" to CriticalLowAlarmPolicy.TRIGGER_BELOW_MMOL_L,
                        "soundStarted" to output.soundStarted,
                        "vibrationStarted" to output.vibrationStarted,
                        "notificationPosted" to delivery.posted,
                        "notificationsEnabled" to delivery.notificationsEnabled,
                        "fullScreenAllowed" to delivery.fullScreenAllowed,
                        "dndAccessGranted" to delivery.dndAccessGranted,
                        "ringerMode" to GlucoseAlarmPlayer.ringerModeName(context),
                        "alarmVolumePercent" to alarmVolumePercent(context),
                        "ordinaryAlertEnabled" to config.enabled,
                        "quietHoursIgnored" to true,
                        "ordinaryForceSoundIgnored" to true,
                        "requiresExplicitAcknowledgement" to true
                    )
                )
                requestDiagnosticUpload(context)
            }
        }
        return true
    }

    private fun sourceSelectionAllowsOutput(
        context: Context,
        expectedSourcePackage: String?,
        stage: String
    ): Boolean {
        if (expectedSourcePackage == null) return true
        val currentSourcePackage = GlucoseSourceStore.selectedPackageForOutput(context)
        if (currentSourcePackage == expectedSourcePackage) return true
        BridgeEventStore.recordDetailedThrottled(
            context = context,
            category = "glucose_alert",
            throttleKey = "source_output_guard_$stage",
            stage = "source_output_guard",
            outcome = if (currentSourcePackage == null) {
                "SOURCE_AUTHORITY_UNAVAILABLE"
            } else {
                "SOURCE_SUPERSEDED"
            },
            summary = "血糖来源已变化或权威选择不可读，本次报警输出已安全终止",
            details = mapOf(
                "guardStage" to stage,
                "expectedSourcePackage" to expectedSourcePackage,
                "currentSourcePackage" to currentSourcePackage,
                "glucoseContentIncluded" to false
            ),
            minIntervalMillis = 30 * 60_000L
        )
        return false
    }

    private fun onAlarmTimedOut(context: Context, alertAt: Long) {
        val state = GlucoseAlertStore.state(context)
        if (state.lastAlertAt != alertAt || state.alarmSoundUntil == 0L) return
        GlucoseAlertStore.saveState(
            context,
            state.copy(alarmSoundUntil = 0L, warningAnimationUntil = 0L)
        )
        BridgeEventStore.recordDetailed(
            context,
            "glucose_alert",
            "auto_stop",
            "TIMEOUT",
            "本次普通血糖报警已自动停止",
            mapOf(
                "zone" to state.zone.name,
                "lastValueMmolL" to state.lastValueMmolL,
                "lastMeasurementAt" to state.lastMeasurementAt,
                "lastAlertAt" to state.lastAlertAt,
                "plannedSoundUntil" to state.alarmSoundUntil,
                "actualStoppedAt" to System.currentTimeMillis()
            )
        )
        notifyStateChanged(context)
        requestDiagnosticUpload(context)
    }

    private fun notifyStateChanged(context: Context) {
        context.sendBroadcast(Intent(ACTION_ALERT_STATE_CHANGED).setPackage(context.packageName))
    }

    private fun finishForegroundAcknowledgement(context: Context, alertAt: Long) {
        val state = GlucoseAlertStore.state(context)
        if (state.lastAlertAt != alertAt || state.alarmSoundUntil == 0L) return
        GlucoseAlertStore.saveState(context, state.copy(alarmSoundUntil = 0L))
        notifyStateChanged(context)
    }

    private fun requestDiagnosticUpload(context: Context) {
    }

    private fun isQuietHoursActive(config: GlucoseAlertConfig, now: Long): Boolean {
        if (!config.quietHoursEnabled) return false
        val calendar = Calendar.getInstance().apply { timeInMillis = now }
        val minute = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
        return if (config.quietStartMinutes < config.quietEndMinutes) {
            minute in config.quietStartMinutes until config.quietEndMinutes
        } else {
            minute >= config.quietStartMinutes || minute < config.quietEndMinutes
        }
    }

    private fun millisUntilQuietHoursStart(config: GlucoseAlertConfig, now: Long): Long {
        if (!config.quietHoursEnabled) return GlucoseAlarmPlayer.MAX_ALARM_DURATION_MILLIS
        val startHour = config.quietStartMinutes / 60
        val startMinute = config.quietStartMinutes % 60
        val nextStart = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, startHour)
            set(Calendar.MINUTE, startMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= now) add(Calendar.DAY_OF_YEAR, 1)
        }.timeInMillis
        return (nextStart - now).coerceAtLeast(1_000L)
    }

    private fun soundUri(config: GlucoseAlertConfig, zone: GlucoseAlertZone): String? = when (zone) {
        GlucoseAlertZone.LOW -> config.lowSoundUri
        GlucoseAlertZone.HIGH -> config.highSoundUri
        GlucoseAlertZone.NORMAL -> null
    }

    private fun soundProfile(config: GlucoseAlertConfig, zone: GlucoseAlertZone): String = when (zone) {
        GlucoseAlertZone.LOW -> if (config.lowSoundUri.isNullOrBlank()) "SYSTEM_ALARM" else "USER_SELECTED_LOW"
        GlucoseAlertZone.HIGH -> if (config.highSoundUri.isNullOrBlank()) "SYSTEM_NOTIFICATION_AS_ALARM" else "USER_SELECTED_HIGH"
        GlucoseAlertZone.NORMAL -> "NONE"
    }

    private fun zoneLabel(zone: GlucoseAlertZone): String = when (zone) {
        GlucoseAlertZone.LOW -> "低血糖普通报警"
        GlucoseAlertZone.HIGH -> "高血糖普通报警"
        GlucoseAlertZone.NORMAL -> "血糖报警"
    }

    private const val FOREGROUND_SOUND_GRACE_MILLIS = 1_000L
    private const val FOREGROUND_WARNING_DURATION_MILLIS = 5_000L
}
