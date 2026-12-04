package com.sam.closedloop.notification

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.sam.closedloop.data.BridgeEventStore
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Plays real alarms and previews independently on the system alarm audio path. */
object GlucoseAlarmPlayer {
    const val MAX_ALARM_DURATION_MILLIS = 15_000L
    const val PREVIEW_DURATION_MILLIS = 5_000L
    const val RECORDED_PREVIEW_DURATION_MILLIS = 15_500L
    private const val RECORDED_REPLAY_GAP_MILLIS = 1_000L

    private data class PlayerSlot(
        val context: Context,
        val zone: com.sam.closedloop.data.GlucoseAlertZone,
        val player: MediaPlayer,
        val audioManager: AudioManager,
        val focusListener: AudioManager.OnAudioFocusChangeListener,
        var stopFuture: ScheduledFuture<*>? = null,
        var replayFuture: ScheduledFuture<*>? = null
    )

    private val scheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "glucose-alarm-timeout").apply { isDaemon = true }
    }
    private var alarmSlot: PlayerSlot? = null
    private var alarmOwner: AlarmOwner? = null
    private var criticalAlarmSlot: PlayerSlot? = null
    private var criticalVibrator: Vibrator? = null
    private var criticalVibrationContext: Context? = null
    private var previewSlot: PlayerSlot? = null
    private var alarmGeneration = 0L

    enum class AlarmOwner {
        GLUCOSE_THRESHOLD,
        DATA_LOSS
    }

    data class RingerModeStopResult(
        val alarmStopped: Boolean,
        val previewStopped: Boolean
    )

    data class CriticalAlarmStartResult(
        val soundStarted: Boolean,
        val vibrationStarted: Boolean
    ) {
        val anyOutputStarted: Boolean get() = soundStarted || vibrationStarted
    }

    fun ringerMode(context: Context): Int =
        context.applicationContext.getSystemService(AudioManager::class.java).ringerMode

    fun ringerModeName(context: Context): String = when (ringerMode(context)) {
        AudioManager.RINGER_MODE_SILENT -> "SILENT"
        AudioManager.RINGER_MODE_VIBRATE -> "VIBRATE"
        AudioManager.RINGER_MODE_NORMAL -> "NORMAL"
        else -> "UNKNOWN"
    }

    fun isSoundAllowed(context: Context): Boolean =
        ringerMode(context) == AudioManager.RINGER_MODE_NORMAL

    fun ringerModeDisplayName(context: Context): String = when (ringerMode(context)) {
        AudioManager.RINGER_MODE_SILENT -> "静音"
        AudioManager.RINGER_MODE_VIBRATE -> "震动"
        else -> "响铃"
    }

    @Synchronized
    fun playAlarm(
        context: Context,
        zone: com.sam.closedloop.data.GlucoseAlertZone,
        configuredSoundUri: String? = null,
        durationMillis: Long = MAX_ALARM_DURATION_MILLIS,
        forceSound: Boolean = false,
        owner: AlarmOwner = AlarmOwner.GLUCOSE_THRESHOLD,
        onTimedOut: () -> Unit
    ): Boolean {
        if (criticalAlarmSlot != null) return false
        stopAlarmLocked()
        val recordedSound = isRecordedAlarmUri(configuredSoundUri)
        val slot = createPlayer(
            context,
            zone,
            configuredSoundUri,
            looping = !recordedSound,
            allowSystemFallback = true,
            forceSound = forceSound
        ) ?: return false
        alarmSlot = slot
        alarmOwner = owner
        if (recordedSound) configureRecordedReplay(slot)
        val generation = ++alarmGeneration
        val stopFuture = runCatching { scheduler.schedule({
            val shouldNotify = synchronized(this) {
                if (generation != alarmGeneration || alarmSlot !== slot) return@synchronized false
                stopSlot(slot)
                alarmSlot = null
                alarmOwner = null
                true
            }
            if (shouldNotify) onTimedOut()
        }, durationMillis.coerceIn(1_000L, MAX_ALARM_DURATION_MILLIS), TimeUnit.MILLISECONDS) }
            .onFailure { recordAudioFailure(slot.context, "audio_timeout_schedule", it, slot.zone) }
            .getOrNull()
        if (stopFuture == null) {
            stopSlot(slot)
            alarmSlot = null
            alarmOwner = null
            return false
        }
        slot.stopFuture = stopFuture
        return true
    }

    @Synchronized
    fun stopAlarm(owner: AlarmOwner? = null): Boolean {
        if (owner != null && alarmOwner != owner) return false
        val wasPlaying = alarmSlot != null
        stopAlarmLocked()
        return wasPlaying
    }

    @Synchronized
    fun isAlarmActive(owner: AlarmOwner? = null): Boolean =
        alarmSlot != null && (owner == null || alarmOwner == owner)

    @Synchronized
    fun playCriticalAlarm(
        context: Context,
        configuredSoundUri: String? = null
    ): CriticalAlarmStartResult {
        if (criticalAlarmSlot != null || criticalVibrator != null) {
            if (criticalAlarmSlot == null) {
                criticalAlarmSlot = createPlayer(
                    context = context,
                    zone = com.sam.closedloop.data.GlucoseAlertZone.LOW,
                    configuredSoundUri = configuredSoundUri,
                    looping = true,
                    allowSystemFallback = true,
                    forceSound = true
                )
            }
            if (criticalVibrator == null) startCriticalVibration(context.applicationContext)
            return CriticalAlarmStartResult(
                soundStarted = criticalAlarmSlot != null,
                vibrationStarted = criticalVibrator != null
            )
        }
        stopAlarmLocked()
        stopPreviewLocked()
        val slot = createPlayer(
            context = context,
            zone = com.sam.closedloop.data.GlucoseAlertZone.LOW,
            configuredSoundUri = configuredSoundUri,
            looping = true,
            allowSystemFallback = true,
            forceSound = true
        )
        criticalAlarmSlot = slot
        val vibrationStarted = startCriticalVibration(context.applicationContext)
        return CriticalAlarmStartResult(
            soundStarted = slot != null,
            vibrationStarted = vibrationStarted
        )
    }

    @Synchronized
    fun stopCriticalAlarm(): Boolean {
        val wasActive = criticalAlarmSlot != null || criticalVibrator != null
        criticalAlarmSlot?.let(::stopSlot)
        criticalAlarmSlot = null
        stopCriticalVibrationLocked()
        return wasActive
    }

    @Synchronized
    fun stopAllAlarms() {
        stopAlarmLocked()
        stopCriticalAlarm()
        stopPreviewLocked()
    }

    @Synchronized
    fun isCriticalAlarmActive(): Boolean =
        criticalAlarmSlot != null || criticalVibrator != null

    @Synchronized
    fun stopAlarmAfter(delayMillis: Long, onStopped: () -> Unit): Boolean {
        val slot = alarmSlot ?: return false
        slot.stopFuture?.cancel(false)
        val generation = ++alarmGeneration
        val stopFuture = runCatching { scheduler.schedule({
            val shouldNotify = synchronized(this) {
                if (generation != alarmGeneration || alarmSlot !== slot) return@synchronized false
                stopSlot(slot)
                alarmSlot = null
                alarmOwner = null
                true
            }
            if (shouldNotify) onStopped()
        }, delayMillis.coerceAtLeast(0L), TimeUnit.MILLISECONDS) }
            .onFailure { recordAudioFailure(slot.context, "audio_delayed_stop_schedule", it, slot.zone) }
            .getOrNull()
        if (stopFuture == null) {
            stopSlot(slot)
            alarmSlot = null
            alarmOwner = null
            runCatching(onStopped)
                .onFailure { recordAudioFailure(slot.context, "audio_stopped_callback", it, slot.zone) }
            return false
        }
        slot.stopFuture = stopFuture
        return true
    }

    @Synchronized
    fun playPreview(
        context: Context,
        zone: com.sam.closedloop.data.GlucoseAlertZone,
        configuredSoundUri: String? = null,
        continuous: Boolean = false,
        forceSound: Boolean = false
    ): Boolean {
        if (criticalAlarmSlot != null || criticalVibrator != null) return false
        stopPreviewLocked()
        val recordedSound = isRecordedAlarmUri(configuredSoundUri)
        val slot = createPlayer(
            context,
            zone,
            configuredSoundUri,
            looping = continuous,
            allowSystemFallback = configuredSoundUri.isNullOrBlank(),
            forceSound = forceSound
        ) ?: return false
        previewSlot = slot
        if (!continuous) {
            slot.player.setOnCompletionListener {
                synchronized(this) {
                    if (previewSlot !== slot) return@synchronized
                    stopSlot(slot)
                    previewSlot = null
                }
            }
            val stopFuture = runCatching { scheduler.schedule({
                synchronized(this) {
                    if (previewSlot !== slot) return@synchronized
                    stopSlot(slot)
                    previewSlot = null
                }
            },
                if (recordedSound) RECORDED_PREVIEW_DURATION_MILLIS else PREVIEW_DURATION_MILLIS,
                TimeUnit.MILLISECONDS
            ) }.onFailure {
                recordAudioFailure(slot.context, "audio_preview_timeout_schedule", it, slot.zone)
            }.getOrNull()
            if (stopFuture == null) {
                stopSlot(slot)
                previewSlot = null
                return false
            }
            slot.stopFuture = stopFuture
        }
        return true
    }

    @Synchronized
    fun stopPreview() {
        stopPreviewLocked()
    }

    @Synchronized
    fun stopForMutedRingerMode(): RingerModeStopResult {
        val result = RingerModeStopResult(
            // The data-loss alert is explicitly user-enabled as an always-audible safety alarm.
            // A later switch to silent/vibrate must only stop ordinary threshold alarms.
            alarmStopped = alarmSlot != null && alarmOwner == AlarmOwner.GLUCOSE_THRESHOLD,
            previewStopped = false
        )
        if (result.alarmStopped) stopAlarmLocked()
        return result
    }

    private fun stopAlarmLocked() {
        alarmGeneration++
        alarmSlot?.let(::stopSlot)
        alarmSlot = null
        alarmOwner = null
    }

    private fun stopPreviewLocked() {
        previewSlot?.let(::stopSlot)
        previewSlot = null
    }

    private fun startCriticalVibration(context: Context): Boolean = runCatching {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }
        if (!vibrator.hasVibrator()) return@runCatching false
        val pattern = longArrayOf(0L, 850L, 450L, 850L, 1_200L)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val amplitudes = intArrayOf(0, 255, 0, 255, 0)
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, amplitudes, 0))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(pattern, 0)
        }
        criticalVibrator = vibrator
        criticalVibrationContext = context
        true
    }.onFailure { error ->
        recordAudioFailure(
            context,
            "critical_vibration_start",
            error,
            com.sam.closedloop.data.GlucoseAlertZone.LOW
        )
    }.getOrDefault(false)

    private fun stopCriticalVibrationLocked() {
        val context = criticalVibrationContext
        criticalVibrator?.let { vibrator ->
            runCatching { vibrator.cancel() }
                .onFailure { error ->
                    if (context == null) return@onFailure
                    recordAudioFailure(
                        context,
                        "critical_vibration_stop",
                        error,
                        com.sam.closedloop.data.GlucoseAlertZone.LOW
                    )
                }
        }
        criticalVibrator = null
        criticalVibrationContext = null
    }

    private fun configureRecordedReplay(slot: PlayerSlot) {
        slot.player.setOnCompletionListener {
            synchronized(this) {
                if (alarmSlot !== slot) return@synchronized
                slot.replayFuture?.cancel(false)
                slot.replayFuture = runCatching { scheduler.schedule({
                    synchronized(this) {
                        if (alarmSlot !== slot) return@synchronized
                        val restarted = runCatching {
                            slot.player.seekTo(0)
                            slot.player.start()
                        }.onFailure { error ->
                            recordAudioFailure(
                                slot.context,
                                "audio_recorded_replay",
                                error,
                                slot.zone
                            )
                        }.isSuccess
                        if (!restarted) {
                            slot.replayFuture = null
                        }
                    }
                }, RECORDED_REPLAY_GAP_MILLIS, TimeUnit.MILLISECONDS) }
                    .onFailure {
                        recordAudioFailure(
                            slot.context,
                            "audio_recorded_replay_schedule",
                            it,
                            slot.zone
                        )
                    }
                    .getOrNull()
            }
        }
    }

    private fun isRecordedAlarmUri(uriText: String?): Boolean =
        runCatching {
            android.net.Uri.parse(uriText.orEmpty()).path
                ?.let(::File)
                ?.name
                ?.endsWith("_alarm_recording.m4a") == true
        }.getOrDefault(false)

    private fun createPlayer(
        context: Context,
        zone: com.sam.closedloop.data.GlucoseAlertZone,
        configuredSoundUri: String?,
        looping: Boolean,
        allowSystemFallback: Boolean,
        forceSound: Boolean
    ): PlayerSlot? = runCatching {
        val appContext = context.applicationContext
        // Alarm streams can bypass the phone's silent/vibrate switch. Respect the
        // user's current ringer mode before requesting focus or starting playback.
        if (!forceSound && !isSoundAllowed(appContext)) return@runCatching null
        val manager = appContext.getSystemService(AudioManager::class.java)
        val listener = AudioManager.OnAudioFocusChangeListener { }
        @Suppress("DEPRECATION")
        val focusResult = manager.requestAudioFocus(
            listener,
            AudioManager.STREAM_ALARM,
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
        )
        val systemUris = when (zone) {
            com.sam.closedloop.data.GlucoseAlertZone.LOW -> listOf(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            )
            com.sam.closedloop.data.GlucoseAlertZone.HIGH -> listOf(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            )
            com.sam.closedloop.data.GlucoseAlertZone.NORMAL -> emptyList()
        }
        val candidates = buildList {
            configuredSoundUri?.takeIf { it.isNotBlank() }?.let { add(android.net.Uri.parse(it)) }
            if (allowSystemFallback) addAll(systemUris.filterNotNull())
        }.distinct()
        val failures = mutableListOf<Map<String, Any?>>()
        val player = candidates.firstNotNullOfOrNull { uri ->
            val candidate = MediaPlayer()
            try {
                candidate.apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    setWakeMode(appContext, PowerManager.PARTIAL_WAKE_LOCK)
                    setDataSource(appContext, uri)
                    isLooping = looping
                    prepare()
                    start()
                }
            } catch (error: Exception) {
                failures += mapOf(
                    "scheme" to uri.scheme,
                    "authority" to uri.authority,
                    "errorClass" to error.javaClass.simpleName,
                    "message" to error.message?.take(300)
                )
                runCatching { candidate.release() }
                null
            }
        } ?: run {
            @Suppress("DEPRECATION")
            manager.abandonAudioFocus(listener)
            BridgeEventStore.recordDetailed(
                appContext,
                "glucose_alert",
                "audio_player_prepare",
                "FAILED",
                "血糖报警音频无法播放",
                mapOf(
                    "ringerMode" to ringerModeName(appContext),
                    "alarmVolumePercent" to runCatching {
                        val max = manager.getStreamMaxVolume(AudioManager.STREAM_ALARM).coerceAtLeast(1)
                        manager.getStreamVolume(AudioManager.STREAM_ALARM) * 100 / max
                    }.getOrNull(),
                    "audioFocusRequestResult" to focusResult,
                    "candidateCount" to candidates.size,
                    "failures" to failures
                )
            )
            error("No alarm sound configured")
        }
        PlayerSlot(appContext, zone, player, manager, listener)
    }.getOrElse { error ->
        recordAudioFailure(
            context.applicationContext,
            "audio_player_create",
            error,
            zone,
            mapOf(
                "configuredSoundPresent" to !configuredSoundUri.isNullOrBlank(),
                "configuredSoundValueIncluded" to false,
                "allowSystemFallback" to allowSystemFallback,
                "forceSound" to forceSound
            )
        )
        null
    }

    private fun stopSlot(slot: PlayerSlot) {
        slot.stopFuture?.cancel(false)
        slot.stopFuture = null
        slot.replayFuture?.cancel(false)
        slot.replayFuture = null
        runCatching { slot.player.setOnCompletionListener(null) }
            .onFailure { recordAudioFailure(slot.context, "audio_clear_listener", it, slot.zone) }
        runCatching { slot.player.stop() }
            .onFailure { recordAudioFailure(slot.context, "audio_stop", it, slot.zone) }
        runCatching { slot.player.release() }
            .onFailure { recordAudioFailure(slot.context, "audio_release", it, slot.zone) }
        @Suppress("DEPRECATION")
        runCatching { slot.audioManager.abandonAudioFocus(slot.focusListener) }
            .onFailure { recordAudioFailure(slot.context, "audio_focus_release", it, slot.zone) }
    }

    private fun recordAudioFailure(
        context: Context,
        operation: String,
        error: Throwable,
        zone: com.sam.closedloop.data.GlucoseAlertZone,
        extra: Map<String, Any?> = emptyMap()
    ) {
        BridgeEventStore.recordDetailedThrottled(
            context = context.applicationContext,
            category = "glucose_alert",
            throttleKey = "${operation}_${zone.name}_${error.javaClass.name}",
            stage = operation,
            outcome = "FAILED",
            summary = "血糖报警音频操作失败：$operation",
            details = mapOf(
                "zone" to zone.name,
                "errorClass" to error.javaClass.name,
                "rootCauseClass" to generateSequence(error) { current ->
                    current.cause?.takeUnless { it === current }
                }.take(16).lastOrNull()?.javaClass?.name,
                "soundUriIncluded" to false
            ) + extra,
            minIntervalMillis = 5 * 60_000L
        )
    }
}
