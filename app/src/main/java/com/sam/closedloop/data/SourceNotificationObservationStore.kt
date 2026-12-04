package com.sam.closedloop.data

import android.content.Context
import org.json.JSONObject

/**
 * Cross-process evidence about the selected CGM notification itself.
 *
 * A foreground notification can remain visible for hours while its rendered glucose value is
 * no longer changing. Keeping scan, observation and content-change times separately lets later
 * diagnostics distinguish a dead listener from a stalled CGM/BLE source.
 */
object SourceNotificationObservationStore {
    private const val STATE_PREFIX = "source.notification_observation."

    /** Raw framework metadata captured directly from getActiveNotifications(). */
    data class ScannedNotification(
        val notificationId: Int,
        val notificationKeyHash: Int,
        val notificationPostTime: Long,
        val notificationWhen: Long,
        val flags: Int,
        val ongoing: Boolean,
        val foregroundService: Boolean
    )

    data class Snapshot(
        val lastScanAt: Long = 0L,
        val sourceNotificationCount: Int = 0,
        val lastScannedNotificationId: Int? = null,
        val lastScannedNotificationKeyHash: Int? = null,
        val lastScannedNotificationPostTime: Long? = null,
        val lastScannedNotificationWhen: Long? = null,
        val lastScannedNotificationFlags: Int? = null,
        val lastScannedNotificationOngoing: Boolean? = null,
        val lastScannedNotificationForegroundService: Boolean? = null,
        val lastScannedNotificationSetFingerprint: String? = null,
        val lastScannedNotificationSetSummary: String? = null,
        val lastObservedAt: Long = 0L,
        val lastCallbackAt: Long = 0L,
        val lastCallbackNotificationId: Int? = null,
        val lastCallbackNotificationKeyHash: Int? = null,
        val lastCallbackNotificationPostTime: Long? = null,
        val lastCallbackNotificationWhen: Long? = null,
        val lastCallbackContentFingerprint: String? = null,
        val lastCallbackReadableTextSource: String? = null,
        val lastCallbackRemoteViewsOutcome: String? = null,
        val lastActivePollAt: Long = 0L,
        val lastActivePollNotificationId: Int? = null,
        val lastActivePollNotificationKeyHash: Int? = null,
        val lastActivePollNotificationPostTime: Long? = null,
        val lastActivePollNotificationWhen: Long? = null,
        val lastActivePollContentFingerprint: String? = null,
        val lastActivePollReadableTextSource: String? = null,
        val lastActivePollRemoteViewsOutcome: String? = null,
        val lastContentChangedAt: Long = 0L,
        val contentFingerprint: String? = null,
        val notificationId: Int? = null,
        val notificationKeyHash: Int? = null,
        val notificationPostTime: Long? = null,
        val notificationWhen: Long? = null,
        val channelId: String? = null,
        val flags: Int? = null,
        val ongoing: Boolean? = null,
        val foregroundService: Boolean? = null
    )

    data class ObservationResult(
        val contentChanged: Boolean,
        val snapshot: Snapshot
    )

    fun recordScan(
        context: Context,
        sourcePackage: String,
        sourceNotificationCount: Int,
        latestNotification: ScannedNotification? = null,
        scannedNotifications: List<ScannedNotification> = listOfNotNull(latestNotification),
        observedAt: Long = System.currentTimeMillis()
    ): Snapshot {
        val notificationSetSummary = scannedNotifications
            .sortedWith(compareBy(ScannedNotification::notificationKeyHash))
            .joinToString(";") { notification ->
                listOf(
                    notification.notificationId,
                    notification.notificationKeyHash,
                    notification.notificationPostTime,
                    notification.notificationWhen,
                    notification.flags,
                    notification.ongoing,
                    notification.foregroundService
                ).joinToString(":")
            }
            .ifBlank { null }
        val updated = snapshot(context, sourcePackage).copy(
            lastScanAt = observedAt,
            sourceNotificationCount = sourceNotificationCount,
            lastScannedNotificationId = latestNotification?.notificationId,
            lastScannedNotificationKeyHash = latestNotification?.notificationKeyHash,
            lastScannedNotificationPostTime = latestNotification?.notificationPostTime,
            lastScannedNotificationWhen = latestNotification?.notificationWhen,
            lastScannedNotificationFlags = latestNotification?.flags,
            lastScannedNotificationOngoing = latestNotification?.ongoing,
            lastScannedNotificationForegroundService = latestNotification?.foregroundService,
            lastScannedNotificationSetFingerprint =
                notificationSetSummary?.hashCode()?.toString(),
            lastScannedNotificationSetSummary = notificationSetSummary
        )
        writeSource(context, sourcePackage, updated)
        return updated
    }

    fun recordObserved(
        context: Context,
        sourcePackage: String,
        trigger: String,
        contentFingerprint: String,
        notificationId: Int,
        notificationKey: String,
        notificationPostTime: Long,
        notificationWhen: Long,
        channelId: String?,
        flags: Int,
        ongoing: Boolean,
        foregroundService: Boolean,
        trackContentChange: Boolean,
        readableTextSource: String,
        remoteViewsOutcome: String,
        observedAt: Long = System.currentTimeMillis()
    ): ObservationResult {
        val previous = snapshot(context, sourcePackage)
        val candidateKey = candidateStateKey(sourcePackage, notificationKey)
        val previousCandidate = if (trackContentChange) {
            read(context, candidateKey)
        } else {
            Snapshot()
        }
        val changed = trackContentChange &&
            previousCandidate.contentFingerprint != contentFingerprint
        val notificationKeyHash = notificationKey.hashCode()
        val isDeliveryCandidate = trackContentChange || foregroundService ||
            previous.lastScannedNotificationKeyHash == notificationKeyHash
        val isCallback = trigger == "onNotificationPosted" && isDeliveryCandidate
        val isActivePoll = trigger == "poll_30s" &&
            previous.lastScannedNotificationKeyHash == notificationKeyHash
        val updatedCandidate = previousCandidate.copy(
            lastObservedAt = observedAt,
            lastCallbackAt = if (isCallback) {
                observedAt
            } else {
                previousCandidate.lastCallbackAt
            },
            lastCallbackNotificationId = if (isCallback) {
                notificationId
            } else {
                previousCandidate.lastCallbackNotificationId
            },
            lastCallbackNotificationKeyHash = if (isCallback) {
                notificationKeyHash
            } else {
                previousCandidate.lastCallbackNotificationKeyHash
            },
            lastCallbackNotificationPostTime = if (isCallback) {
                notificationPostTime
            } else {
                previousCandidate.lastCallbackNotificationPostTime
            },
            lastCallbackNotificationWhen = if (isCallback) {
                notificationWhen
            } else {
                previousCandidate.lastCallbackNotificationWhen
            },
            lastCallbackContentFingerprint = if (isCallback) {
                contentFingerprint
            } else {
                previousCandidate.lastCallbackContentFingerprint
            },
            lastCallbackReadableTextSource = if (isCallback) {
                readableTextSource
            } else {
                previousCandidate.lastCallbackReadableTextSource
            },
            lastCallbackRemoteViewsOutcome = if (isCallback) {
                remoteViewsOutcome
            } else {
                previousCandidate.lastCallbackRemoteViewsOutcome
            },
            lastActivePollAt = if (isActivePoll) {
                observedAt
            } else {
                previousCandidate.lastActivePollAt
            },
            lastActivePollNotificationId = if (isActivePoll) {
                notificationId
            } else {
                previousCandidate.lastActivePollNotificationId
            },
            lastActivePollNotificationKeyHash = if (isActivePoll) {
                notificationKeyHash
            } else {
                previousCandidate.lastActivePollNotificationKeyHash
            },
            lastActivePollNotificationPostTime = if (isActivePoll) {
                notificationPostTime
            } else {
                previousCandidate.lastActivePollNotificationPostTime
            },
            lastActivePollNotificationWhen = if (isActivePoll) {
                notificationWhen
            } else {
                previousCandidate.lastActivePollNotificationWhen
            },
            lastActivePollContentFingerprint = if (isActivePoll) {
                contentFingerprint
            } else {
                previousCandidate.lastActivePollContentFingerprint
            },
            lastActivePollReadableTextSource = if (isActivePoll) {
                readableTextSource
            } else {
                previousCandidate.lastActivePollReadableTextSource
            },
            lastActivePollRemoteViewsOutcome = if (isActivePoll) {
                remoteViewsOutcome
            } else {
                previousCandidate.lastActivePollRemoteViewsOutcome
            },
            lastContentChangedAt = if (changed) {
                observedAt
            } else {
                previousCandidate.lastContentChangedAt
            },
            contentFingerprint = contentFingerprint,
            notificationId = notificationId,
            notificationKeyHash = notificationKeyHash,
            notificationPostTime = notificationPostTime,
            notificationWhen = notificationWhen,
            channelId = channelId,
            flags = flags,
            ongoing = ongoing,
            foregroundService = foregroundService
        )
        val updated = previous.copy(
            lastObservedAt = observedAt,
            lastCallbackAt = if (isCallback) {
                observedAt
            } else {
                previous.lastCallbackAt
            },
            lastCallbackNotificationId = if (isCallback) {
                notificationId
            } else {
                previous.lastCallbackNotificationId
            },
            lastCallbackNotificationKeyHash = if (isCallback) {
                notificationKeyHash
            } else {
                previous.lastCallbackNotificationKeyHash
            },
            lastCallbackNotificationPostTime = if (isCallback) {
                notificationPostTime
            } else {
                previous.lastCallbackNotificationPostTime
            },
            lastCallbackNotificationWhen = if (isCallback) {
                notificationWhen
            } else {
                previous.lastCallbackNotificationWhen
            },
            lastCallbackContentFingerprint = if (isCallback) {
                contentFingerprint
            } else {
                previous.lastCallbackContentFingerprint
            },
            lastCallbackReadableTextSource = if (isCallback) {
                readableTextSource
            } else {
                previous.lastCallbackReadableTextSource
            },
            lastCallbackRemoteViewsOutcome = if (isCallback) {
                remoteViewsOutcome
            } else {
                previous.lastCallbackRemoteViewsOutcome
            },
            lastActivePollAt = if (isActivePoll) observedAt else previous.lastActivePollAt,
            lastActivePollNotificationId = if (isActivePoll) {
                notificationId
            } else {
                previous.lastActivePollNotificationId
            },
            lastActivePollNotificationKeyHash = if (isActivePoll) {
                notificationKeyHash
            } else {
                previous.lastActivePollNotificationKeyHash
            },
            lastActivePollNotificationPostTime = if (isActivePoll) {
                notificationPostTime
            } else {
                previous.lastActivePollNotificationPostTime
            },
            lastActivePollNotificationWhen = if (isActivePoll) {
                notificationWhen
            } else {
                previous.lastActivePollNotificationWhen
            },
            lastActivePollContentFingerprint = if (isActivePoll) {
                contentFingerprint
            } else {
                previous.lastActivePollContentFingerprint
            },
            lastActivePollReadableTextSource = if (isActivePoll) {
                readableTextSource
            } else {
                previous.lastActivePollReadableTextSource
            },
            lastActivePollRemoteViewsOutcome = if (isActivePoll) {
                remoteViewsOutcome
            } else {
                previous.lastActivePollRemoteViewsOutcome
            },
            lastContentChangedAt = if (trackContentChange) {
                updatedCandidate.lastContentChangedAt
            } else {
                previous.lastContentChangedAt
            },
            contentFingerprint = if (trackContentChange) {
                updatedCandidate.contentFingerprint
            } else {
                previous.contentFingerprint
            },
            notificationId = if (trackContentChange) notificationId else previous.notificationId,
            notificationKeyHash = if (trackContentChange) {
                notificationKeyHash
            } else {
                previous.notificationKeyHash
            },
            notificationPostTime = if (trackContentChange) {
                notificationPostTime
            } else {
                previous.notificationPostTime
            },
            notificationWhen = if (trackContentChange) notificationWhen else previous.notificationWhen,
            channelId = if (trackContentChange) channelId else previous.channelId,
            flags = if (trackContentChange) flags else previous.flags,
            ongoing = if (trackContentChange) ongoing else previous.ongoing,
            foregroundService = if (trackContentChange) foregroundService else previous.foregroundService
        )
        if (trackContentChange) writeState(context, candidateKey, updatedCandidate)
        writeSource(context, sourcePackage, updated)
        return ObservationResult(changed, updated)
    }

    fun snapshot(context: Context, sourcePackage: String): Snapshot {
        return read(context, stateKey(sourcePackage))
    }

    private fun read(context: Context, key: String): Snapshot {
        val raw = BridgeStateStore.getString(context, key) ?: return Snapshot()
        return runCatching {
            val json = JSONObject(raw)
            Snapshot(
                lastScanAt = json.optLong("lastScanAt", 0L),
                sourceNotificationCount = json.optInt("sourceNotificationCount", 0),
                lastScannedNotificationId = json.optIntOrNull("lastScannedNotificationId"),
                lastScannedNotificationKeyHash =
                    json.optIntOrNull("lastScannedNotificationKeyHash"),
                lastScannedNotificationPostTime =
                    json.optLongOrNull("lastScannedNotificationPostTime"),
                lastScannedNotificationWhen =
                    json.optLongOrNull("lastScannedNotificationWhen"),
                lastScannedNotificationFlags =
                    json.optIntOrNull("lastScannedNotificationFlags"),
                lastScannedNotificationOngoing =
                    json.optBooleanOrNull("lastScannedNotificationOngoing"),
                lastScannedNotificationForegroundService =
                    json.optBooleanOrNull("lastScannedNotificationForegroundService"),
                lastScannedNotificationSetFingerprint =
                    json.optString("lastScannedNotificationSetFingerprint")
                        .takeIf { it.isNotBlank() },
                lastScannedNotificationSetSummary =
                    json.optString("lastScannedNotificationSetSummary")
                        .takeIf { it.isNotBlank() },
                lastObservedAt = json.optLong("lastObservedAt", 0L),
                lastCallbackAt = json.optLong("lastCallbackAt", 0L),
                lastCallbackNotificationId =
                    json.optIntOrNull("lastCallbackNotificationId"),
                lastCallbackNotificationKeyHash =
                    json.optIntOrNull("lastCallbackNotificationKeyHash"),
                lastCallbackNotificationPostTime =
                    json.optLongOrNull("lastCallbackNotificationPostTime"),
                lastCallbackNotificationWhen =
                    json.optLongOrNull("lastCallbackNotificationWhen"),
                lastCallbackContentFingerprint =
                    json.optString("lastCallbackContentFingerprint").takeIf { it.isNotBlank() },
                lastCallbackReadableTextSource =
                    json.optString("lastCallbackReadableTextSource").takeIf { it.isNotBlank() },
                lastCallbackRemoteViewsOutcome =
                    json.optString("lastCallbackRemoteViewsOutcome").takeIf { it.isNotBlank() },
                lastActivePollAt = json.optLong("lastActivePollAt", 0L),
                lastActivePollNotificationId =
                    json.optIntOrNull("lastActivePollNotificationId"),
                lastActivePollNotificationKeyHash =
                    json.optIntOrNull("lastActivePollNotificationKeyHash"),
                lastActivePollNotificationPostTime =
                    json.optLongOrNull("lastActivePollNotificationPostTime"),
                lastActivePollNotificationWhen =
                    json.optLongOrNull("lastActivePollNotificationWhen"),
                lastActivePollContentFingerprint =
                    json.optString("lastActivePollContentFingerprint").takeIf { it.isNotBlank() },
                lastActivePollReadableTextSource =
                    json.optString("lastActivePollReadableTextSource").takeIf { it.isNotBlank() },
                lastActivePollRemoteViewsOutcome =
                    json.optString("lastActivePollRemoteViewsOutcome").takeIf { it.isNotBlank() },
                lastContentChangedAt = json.optLong("lastContentChangedAt", 0L),
                contentFingerprint = json.optString("contentFingerprint").takeIf { it.isNotBlank() },
                notificationId = json.optIntOrNull("notificationId"),
                notificationKeyHash = json.optIntOrNull("notificationKeyHash"),
                notificationPostTime = json.optLongOrNull("notificationPostTime"),
                notificationWhen = json.optLongOrNull("notificationWhen"),
                channelId = json.optString("channelId").takeIf { it.isNotBlank() },
                flags = json.optIntOrNull("flags"),
                ongoing = json.optBooleanOrNull("ongoing"),
                foregroundService = json.optBooleanOrNull("foregroundService")
            )
        }.onFailure { error ->
            BridgeEventStore.recordSubsystemFailureThrottled(
                context = context.applicationContext,
                subsystem = "source_notification_observation",
                operation = "decode_snapshot",
                error = error,
                safeDetails = mapOf(
                    "stateKeyHash" to key.hashCode(),
                    "storedUtf8Length" to raw.toByteArray(Charsets.UTF_8).size,
                    "storedContentIncluded" to false
                )
            )
        }.getOrDefault(Snapshot())
    }

    private fun writeSource(context: Context, sourcePackage: String, snapshot: Snapshot) {
        writeState(context, stateKey(sourcePackage), snapshot)
    }

    private fun writeState(context: Context, key: String, snapshot: Snapshot) {
        val json = JSONObject()
            .put("lastScanAt", snapshot.lastScanAt)
            .put("sourceNotificationCount", snapshot.sourceNotificationCount)
            .put("lastScannedNotificationId", snapshot.lastScannedNotificationId)
            .put("lastScannedNotificationKeyHash", snapshot.lastScannedNotificationKeyHash)
            .put("lastScannedNotificationPostTime", snapshot.lastScannedNotificationPostTime)
            .put("lastScannedNotificationWhen", snapshot.lastScannedNotificationWhen)
            .put("lastScannedNotificationFlags", snapshot.lastScannedNotificationFlags)
            .put("lastScannedNotificationOngoing", snapshot.lastScannedNotificationOngoing)
            .put(
                "lastScannedNotificationForegroundService",
                snapshot.lastScannedNotificationForegroundService
            )
            .put(
                "lastScannedNotificationSetFingerprint",
                snapshot.lastScannedNotificationSetFingerprint
            )
            .put("lastScannedNotificationSetSummary", snapshot.lastScannedNotificationSetSummary)
            .put("lastObservedAt", snapshot.lastObservedAt)
            .put("lastCallbackAt", snapshot.lastCallbackAt)
            .put("lastCallbackNotificationId", snapshot.lastCallbackNotificationId)
            .put("lastCallbackNotificationKeyHash", snapshot.lastCallbackNotificationKeyHash)
            .put("lastCallbackNotificationPostTime", snapshot.lastCallbackNotificationPostTime)
            .put("lastCallbackNotificationWhen", snapshot.lastCallbackNotificationWhen)
            .put("lastCallbackContentFingerprint", snapshot.lastCallbackContentFingerprint)
            .put("lastCallbackReadableTextSource", snapshot.lastCallbackReadableTextSource)
            .put("lastCallbackRemoteViewsOutcome", snapshot.lastCallbackRemoteViewsOutcome)
            .put("lastActivePollAt", snapshot.lastActivePollAt)
            .put("lastActivePollNotificationId", snapshot.lastActivePollNotificationId)
            .put(
                "lastActivePollNotificationKeyHash",
                snapshot.lastActivePollNotificationKeyHash
            )
            .put("lastActivePollNotificationPostTime", snapshot.lastActivePollNotificationPostTime)
            .put("lastActivePollNotificationWhen", snapshot.lastActivePollNotificationWhen)
            .put("lastActivePollContentFingerprint", snapshot.lastActivePollContentFingerprint)
            .put("lastActivePollReadableTextSource", snapshot.lastActivePollReadableTextSource)
            .put("lastActivePollRemoteViewsOutcome", snapshot.lastActivePollRemoteViewsOutcome)
            .put("lastContentChangedAt", snapshot.lastContentChangedAt)
            .put("contentFingerprint", snapshot.contentFingerprint)
            .put("notificationId", snapshot.notificationId)
            .put("notificationKeyHash", snapshot.notificationKeyHash)
            .put("notificationPostTime", snapshot.notificationPostTime)
            .put("notificationWhen", snapshot.notificationWhen)
            .put("channelId", snapshot.channelId)
            .put("flags", snapshot.flags)
            .put("ongoing", snapshot.ongoing)
            .put("foregroundService", snapshot.foregroundService)
        check(BridgeStateStore.putAll(context, mapOf(key to json.toString()))) {
            "source notification observation state commit failed"
        }
    }

    private fun stateKey(sourcePackage: String): String =
        STATE_PREFIX + sourcePackage.replace('.', '_')

    private fun candidateStateKey(sourcePackage: String, notificationKey: String): String =
        "${stateKey(sourcePackage)}.candidate.${notificationKey.hashCode()}"

    private fun JSONObject.optIntOrNull(name: String): Int? =
        takeIf { has(name) && !isNull(name) }?.optInt(name)

    private fun JSONObject.optLongOrNull(name: String): Long? =
        takeIf { has(name) && !isNull(name) }?.optLong(name)

    private fun JSONObject.optBooleanOrNull(name: String): Boolean? =
        takeIf { has(name) && !isNull(name) }?.optBoolean(name)
}
