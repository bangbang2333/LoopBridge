package com.sam.closedloop.health

import android.content.Context
import com.sam.closedloop.data.GlucoseSourceStore
import com.sam.closedloop.data.NotificationListenerHealthStore
import com.sam.closedloop.data.SiliconConnectionStore
import com.sam.closedloop.data.SourceNotificationObservationStore
import com.sam.closedloop.notification.ParsedGlucoseValidator
import com.sam.closedloop.notification.SiliconNotificationCardContract
import com.sam.closedloop.notification.isNotificationListenerEnabled

/**
 * Single source of truth for the notification bridge's user-visible health.
 *
 * The listener, latest glucose and source notification are intentionally evaluated together.
 * UI screens, the foreground notification, diagnostics and server heartbeats must consume this
 * snapshot instead of maintaining their own timeout branches.
 */
object BridgeHealthEvaluator {
    const val LISTENER_FRESH_MILLIS = 90_000L
    const val GLUCOSE_ON_TIME_MILLIS = 7 * 60_000L
    const val GLUCOSE_INTERRUPTED_MILLIS = 10 * 60_000L

    enum class ListenerState {
        DISABLED,
        STARTING,
        HEALTHY,
        UNRESPONSIVE
    }

    enum class GlucoseState {
        WAITING,
        FRESH,
        DELAYED,
        INTERRUPTED,
        SOURCE_WAITING,
        SOURCE_DISCONNECTED,
        SOURCE_UNAVAILABLE
    }

    enum class OverallState {
        NORMAL,
        WAITING,
        DELAYED,
        PROBLEM
    }

    data class Snapshot(
        val evaluatedAt: Long,
        val listenerAccessEnabled: Boolean,
        val listenerConnected: Boolean,
        val listenerHeartbeatAt: Long,
        val listenerHeartbeatAgeMillis: Long?,
        val listenerState: ListenerState,
        val lastGlucoseAt: Long,
        val lastGlucoseObservedAt: Long,
        val glucoseAgeMillis: Long?,
        val sourceNotificationState: SiliconConnectionStore.NotificationState,
        val glucoseState: GlucoseState,
        val overallState: OverallState,
        val sourceNotificationCount: Int = 0,
        val sourceNotificationScanAgeMillis: Long? = null,
        val sourceNotificationObservedAgeMillis: Long? = null,
        val sourceCallbackAgeMillis: Long? = null,
        val sourceContentChangeAgeMillis: Long? = null,
        val sourceSelected: Boolean = true,
        val sourceNotificationDetail: SiliconNotificationCardContract.SourceStatus? = null,
        val selection: GlucoseSourceStore.Selection? = null
    ) {
        val listenerHealthy: Boolean get() = listenerState == ListenerState.HEALTHY
        val glucoseHealthy: Boolean get() = sourceSelected && glucoseState == GlucoseState.FRESH
        val healthy: Boolean get() = sourceSelected && overallState == OverallState.NORMAL
        val initializing: Boolean get() = listenerState == ListenerState.STARTING
        val requiresListenerRepair: Boolean
            get() = listenerState == ListenerState.DISABLED ||
                listenerState == ListenerState.UNRESPONSIVE
        val sourceNotificationPresent: Boolean get() = sourceNotificationCount > 0
        /**
         * The listener has just confirmed that the selected source still owns a notification.
         *
         * This is deliberately weaker than recovery: only a fresh, validated glucose can make
         * [glucoseHealthy] true. It does, however, prevent the assistant from continuing to tell
         * the user to open a source app that its own active scan can already see.
         */
        val sourceNotificationScanRecent: Boolean
            get() = sourceNotificationScanAgeMillis != null &&
                sourceNotificationScanAgeMillis in
                0L..SOURCE_NOTIFICATION_CONFIRMATION_MILLIS
        val sourceNotificationRecentlyConfirmed: Boolean
            get() = sourceNotificationPresent && sourceNotificationScanRecent
        val sourceNotificationAbsenceRecentlyConfirmed: Boolean
            get() = !sourceNotificationPresent && sourceNotificationScanRecent
        val assistantAwaitingFreshReading: Boolean
            get() = sourceSelected && listenerHealthy &&
                !glucoseHealthy &&
                sourceNotificationState == SiliconConnectionStore.NotificationState.CLEAR &&
                sourceNotificationRecentlyConfirmed
        /**
         * Health of the selected notification source, deliberately independent from data age.
         *
         * A listener reconnect can see the source notification while ColorOS withholds the
         * already-rendered RemoteViews body. That makes the last reading old, but it is not
         * evidence that the source is broken. Fresh validated data also overrides a transient
         * source status card until the next expected reading window.
         */
        val sourceHealthy: Boolean
            get() = sourceSelected && listenerHealthy &&
                (glucoseHealthy ||
                    (sourceNotificationRecentlyConfirmed &&
                        sourceNotificationState == SiliconConnectionStore.NotificationState.CLEAR))

        val statusLabel: String
            get() = when {
                !sourceSelected -> "请选择动态来源"
                listenerState == ListenerState.DISABLED -> "通知使用权未开启"
                listenerState == ListenerState.STARTING -> "正在连接血糖数据"
                listenerState == ListenerState.UNRESPONSIVE -> "血糖读取异常"
                glucoseState == GlucoseState.FRESH -> "读取正常"
                assistantAwaitingFreshReading -> "正在读取新血糖"
                sourceNotificationState != SiliconConnectionStore.NotificationState.CLEAR &&
                    sourceNotificationDetail != null -> sourceNotificationDetail.label
                glucoseState == GlucoseState.WAITING ||
                    glucoseState == GlucoseState.SOURCE_WAITING -> "正在读取血糖"
                glucoseState == GlucoseState.DELAYED -> "超过 7 分钟未读到新血糖"
                glucoseState == GlucoseState.SOURCE_DISCONNECTED ->
                    "动态血糖仪连接中断"
                glucoseState == GlucoseState.SOURCE_UNAVAILABLE ->
                    "血糖通知无可用数据"
                glucoseState == GlucoseState.INTERRUPTED ->
                    "超过 10 分钟未读到新血糖"
                else -> "正在读取血糖"
            }

        val statusDescription: String
            get() = when {
                !sourceSelected -> "选择正在使用的动态血糖仪后，开始读取血糖。"
                listenerState == ListenerState.DISABLED ->
                    "闭环助手尚未获得通知使用权，无法读取血糖通知。"
                listenerState == ListenerState.STARTING ->
                    "正在连接血糖数据，请稍候。"
                listenerState == ListenerState.UNRESPONSIVE ->
                    "通知使用权已开启，但血糖读取暂未响应。"
                glucoseState == GlucoseState.FRESH ->
                    "最近一次血糖数据已正常收到。"
                assistantAwaitingFreshReading ->
                    "闭环助手已看到所选动态血糖仪通知，但尚未解析到新的有效血糖，正在继续读取。"
                glucoseState == GlucoseState.SOURCE_DISCONNECTED ->
                    "动态血糖仪已与传感器断开，当前没有新数据。请打开动态血糖仪软件检查传感器连接。"
                glucoseState == GlucoseState.SOURCE_UNAVAILABLE ->
                    "动态血糖仪通知中没有可用血糖数据。请打开动态血糖仪软件检查传感器连接。"
                glucoseState == GlucoseState.INTERRUPTED ->
                    "闭环助手已超过 10 分钟没有读取到新的有效血糖。请以动态血糖仪软件当前显示为准，并检查血糖通知。"
                glucoseState == GlucoseState.SOURCE_WAITING ->
                    "动态血糖仪通知尚未提供血糖数据，请打开动态血糖仪软件确认传感器连接。"
                glucoseState == GlucoseState.WAITING ->
                    "正在等待动态血糖仪提供第一条血糖数据。"
                glucoseState == GlucoseState.DELAYED ->
                    "闭环助手已超过 7 分钟没有读取到新血糖，正在等待下一条有效数据。"
                else ->
                    "闭环助手暂未读取到新的有效血糖，请检查血糖通知。"
            }

        fun diagnosticValues(): Map<String, Any?> = linkedMapOf(
            "evaluatedAt" to evaluatedAt,
            "sourceSelected" to sourceSelected,
            "overallState" to overallState.name,
            "statusLabel" to statusLabel,
            "listenerState" to listenerState.name,
            "listenerAccessEnabled" to listenerAccessEnabled,
            "listenerConnected" to listenerConnected,
            "listenerHeartbeatAt" to listenerHeartbeatAt.takeIf { it > 0L },
            "listenerHeartbeatAgeMillis" to listenerHeartbeatAgeMillis,
            "glucoseState" to glucoseState.name,
            "sourceNotificationState" to sourceNotificationState.name,
            "sourceNotificationCount" to sourceNotificationCount,
            "sourceNotificationPresent" to sourceNotificationPresent,
            "sourceNotificationScanRecent" to sourceNotificationScanRecent,
            "sourceNotificationRecentlyConfirmed" to sourceNotificationRecentlyConfirmed,
            "sourceNotificationAbsenceRecentlyConfirmed" to
                sourceNotificationAbsenceRecentlyConfirmed,
            "assistantAwaitingFreshReading" to assistantAwaitingFreshReading,
            "sourceHealthy" to sourceHealthy,
            "sourceNotificationScanAgeMillis" to sourceNotificationScanAgeMillis,
            "sourceNotificationObservedAgeMillis" to sourceNotificationObservedAgeMillis,
            "sourceCallbackAgeMillis" to sourceCallbackAgeMillis,
            "sourceContentChangeAgeMillis" to sourceContentChangeAgeMillis,
            "lastGlucoseAt" to lastGlucoseAt.takeIf { it > 0L },
            "lastGlucoseObservedAt" to lastGlucoseObservedAt.takeIf { it > 0L },
            "glucoseAgeMillis" to glucoseAgeMillis
        )
    }

    fun evaluate(
        context: Context,
        now: Long = System.currentTimeMillis(),
        listenerInitializationGraceMillis: Long = 0L
    ): Snapshot {
        val appContext = context.applicationContext
        val listenerAccessEnabled = isNotificationListenerEnabled(appContext)
        val listenerHealth = NotificationListenerHealthStore.snapshot(appContext)
        val listenerConnected = listenerHealth.connected
        val listenerHeartbeatAt = listenerHealth.lastHeartbeatMillis
        val listenerHeartbeatAge = listenerHeartbeatAt
            .takeIf { it > 0L }
            ?.let { now - it }
        val listenerState = evaluateListenerState(
            listenerAccessEnabled = listenerAccessEnabled,
            listenerConnected = listenerConnected,
            listenerHeartbeatAgeMillis = listenerHeartbeatAge,
            listenerInitializationGraceMillis = listenerInitializationGraceMillis
        )

        val selection = GlucoseSourceStore.confirmedSelection(appContext)
        val sourcePackage = selection?.source?.packageName.orEmpty()
        val lastGlucoseAt = SiliconConnectionStore.getLastDataTime(appContext, sourcePackage)
        val lastGlucoseObservedAt = SiliconConnectionStore.getLastNewDataObservedTime(appContext, sourcePackage)
        val glucoseAge = glucoseMeasurementAgeMillis(now, lastGlucoseAt)
        val sourceState = SiliconConnectionStore.notificationState(appContext, sourcePackage)
        val sourceObservation = SourceNotificationObservationStore.snapshot(
            appContext,
            sourcePackage
        )
        fun observationAge(timestamp: Long): Long? = timestamp
            .takeIf { it > 0L }
            ?.let { now - it }
        val glucoseState = evaluateGlucoseState(
            glucoseAgeForSourceHealth(sourcePackage, glucoseAge),
            sourceState,
            selection?.selectedAt?.takeIf { it > 0L }?.let { now - it }
        )

        val overallState = when {
            sourcePackage.isBlank() -> OverallState.WAITING
            listenerState == ListenerState.DISABLED ||
                listenerState == ListenerState.UNRESPONSIVE -> OverallState.PROBLEM
            listenerState == ListenerState.STARTING -> OverallState.WAITING
            glucoseState == GlucoseState.FRESH -> OverallState.NORMAL
            glucoseState == GlucoseState.WAITING ||
                glucoseState == GlucoseState.SOURCE_WAITING -> OverallState.WAITING
            glucoseState == GlucoseState.DELAYED -> OverallState.DELAYED
            else -> OverallState.PROBLEM
        }

        return Snapshot(
            evaluatedAt = now,
            listenerAccessEnabled = listenerAccessEnabled,
            listenerConnected = listenerConnected,
            listenerHeartbeatAt = listenerHeartbeatAt,
            listenerHeartbeatAgeMillis = listenerHeartbeatAge,
            listenerState = listenerState,
            lastGlucoseAt = lastGlucoseAt,
            lastGlucoseObservedAt = lastGlucoseObservedAt,
            glucoseAgeMillis = glucoseAge,
            sourceNotificationState = sourceState,
            glucoseState = glucoseState,
            overallState = overallState,
            sourceNotificationCount = sourceObservation.sourceNotificationCount,
            sourceNotificationScanAgeMillis = observationAge(sourceObservation.lastScanAt),
            sourceNotificationObservedAgeMillis = observationAge(sourceObservation.lastObservedAt),
            sourceCallbackAgeMillis = observationAge(sourceObservation.lastCallbackAt),
            sourceContentChangeAgeMillis = observationAge(
                sourceObservation.lastContentChangedAt
            ),
            selection = selection,
            sourceSelected = sourcePackage.isNotBlank(),
            sourceNotificationDetail = SiliconConnectionStore.notificationDetail(
                appContext, sourcePackage
            )
        )
    }

    internal fun evaluateGlucoseState(
        glucoseAgeMillis: Long?,
        sourceState: SiliconConnectionStore.NotificationState,
        selectionAgeMillis: Long? = null
    ): GlucoseState {
        // A fresh value has passed strict value/time validation and is the strongest indication
        // that the bridge is working. CGM apps often flash a reconnect/sync card between their
        // five-minute readings; report it only if the next valid reading misses its window.
        if (glucoseAgeMillis != null &&
            glucoseAgeMillis in 0L..GLUCOSE_ON_TIME_MILLIS
        ) {
            return GlucoseState.FRESH
        }
        if (glucoseAgeMillis == null && selectionAgeMillis != null &&
            sourceState == SiliconConnectionStore.NotificationState.CLEAR
        ) {
            if (selectionAgeMillis > GLUCOSE_INTERRUPTED_MILLIS) return GlucoseState.INTERRUPTED
            if (selectionAgeMillis > GLUCOSE_ON_TIME_MILLIS) return GlucoseState.DELAYED
        }
        return when (sourceState) {
            SiliconConnectionStore.NotificationState.DISCONNECTED ->
                GlucoseState.SOURCE_DISCONNECTED
            SiliconConnectionStore.NotificationState.UNAVAILABLE ->
                GlucoseState.SOURCE_UNAVAILABLE
            SiliconConnectionStore.NotificationState.WAITING ->
                GlucoseState.SOURCE_WAITING
            SiliconConnectionStore.NotificationState.CLEAR -> when {
                glucoseAgeMillis == null -> GlucoseState.WAITING
                glucoseAgeMillis < 0L -> GlucoseState.DELAYED
                glucoseAgeMillis <= GLUCOSE_INTERRUPTED_MILLIS -> GlucoseState.DELAYED
                else -> GlucoseState.INTERRUPTED
            }
        }
    }

    internal fun glucoseMeasurementAgeMillis(nowMillis: Long, measuredAtMillis: Long): Long? =
        measuredAtMillis.takeIf { it > 0L }?.let {
            nowMillis - it
        }

    /** Use the acceptance tolerance for Silicon readings without changing their timestamps. */
    internal fun glucoseAgeForSourceHealth(
        sourcePackage: String,
        glucoseAgeMillis: Long?
    ): Long? {
        val tolerance = when (sourcePackage) {
            GlucoseSourceStore.SILICON_Q_PACKAGE,
            GlucoseSourceStore.SILICON_DYNAMIC_PACKAGE -> ParsedGlucoseValidator.MAX_FUTURE_SKEW_MILLIS
            GlucoseSourceStore.OMRON_DYNAMIC_PACKAGE -> OMRON_FUTURE_MINUTE_TOLERANCE_MILLIS
            else -> 0L
        }
        return if (glucoseAgeMillis != null && glucoseAgeMillis in -tolerance until 0L) {
            0L
        } else {
            glucoseAgeMillis
        }
    }

    internal fun evaluateListenerState(
        listenerAccessEnabled: Boolean,
        listenerConnected: Boolean,
        listenerHeartbeatAgeMillis: Long?,
        listenerInitializationGraceMillis: Long
    ): ListenerState = when {
        !listenerAccessEnabled -> ListenerState.DISABLED
        listenerConnected && listenerHeartbeatAgeMillis != null &&
            listenerHeartbeatAgeMillis in 0L..LISTENER_FRESH_MILLIS -> ListenerState.HEALTHY
        listenerInitializationGraceMillis > 0L -> ListenerState.STARTING
        else -> ListenerState.UNRESPONSIVE
    }

    private const val SOURCE_NOTIFICATION_CONFIRMATION_MILLIS = LISTENER_FRESH_MILLIS
    internal const val OMRON_FUTURE_MINUTE_TOLERANCE_MILLIS = 5_000L
}
