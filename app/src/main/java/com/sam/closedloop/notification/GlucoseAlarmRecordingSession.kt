package com.sam.closedloop.notification

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import java.io.File

/**
 * Owns one foreground-only microphone recording. Callers must release it when their UI leaves
 * the foreground. Files are created in app-private storage and are not usable until [stop]
 * returns a valid result.
 */
class GlucoseAlarmRecordingSession(
    context: Context,
    private val outputFile: File,
    private val onLimitReached: () -> Unit
) {
    data class Result(
        val file: File,
        val durationMillis: Long,
        val sizeBytes: Long
    )

    private val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        MediaRecorder(context.applicationContext)
    } else {
        @Suppress("DEPRECATION")
        MediaRecorder()
    }
    private var startedAtElapsed = 0L
    private var started = false

    fun start() {
        outputFile.parentFile?.mkdirs()
        outputFile.delete()
        recorder.apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioChannels(1)
            setAudioSamplingRate(44_100)
            setAudioEncodingBitRate(64_000)
            setMaxDuration(MAX_DURATION_MILLIS.toInt())
            setMaxFileSize(MAX_FILE_BYTES)
            setOutputFile(outputFile.absolutePath)
            setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED ||
                    what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED
                ) {
                    onLimitReached()
                }
            }
            prepare()
            start()
        }
        startedAtElapsed = SystemClock.elapsedRealtime()
        started = true
    }

    fun elapsedMillis(): Long =
        if (started) (SystemClock.elapsedRealtime() - startedAtElapsed).coerceAtLeast(0L) else 0L

    fun stop(): Result? {
        if (!started) {
            release()
            outputFile.delete()
            return null
        }
        val duration = elapsedMillis().coerceAtMost(MAX_DURATION_MILLIS)
        started = false
        val stopped = runCatching { recorder.stop() }.isSuccess
        release()
        val size = outputFile.length()
        if (!stopped || !isValid(duration, size)) {
            outputFile.delete()
            return null
        }
        return Result(outputFile, duration, size)
    }

    fun cancel() {
        if (started) {
            started = false
            runCatching { recorder.stop() }
        }
        release()
        outputFile.delete()
    }

    private fun release() {
        runCatching { recorder.reset() }
        runCatching { recorder.release() }
    }

    companion object {
        const val MAX_DURATION_MILLIS = 15_000L
        const val MIN_DURATION_MILLIS = 1_000L
        const val MAX_FILE_BYTES = 2L * 1024L * 1024L

        fun isValid(durationMillis: Long, sizeBytes: Long): Boolean =
            durationMillis >= MIN_DURATION_MILLIS &&
                durationMillis <= MAX_DURATION_MILLIS &&
                sizeBytes > 0L &&
                sizeBytes <= MAX_FILE_BYTES

        fun durationSeconds(durationMillis: Long): Int =
            ((durationMillis.coerceAtLeast(0L) + 999L) / 1_000L).toInt()
                .coerceIn(0, MAX_DURATION_MILLIS.toInt() / 1_000)
    }
}
