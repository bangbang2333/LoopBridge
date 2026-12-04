package com.sam.closedloop.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Parcel
import android.os.SystemClock
import android.os.Debug
import com.sam.closedloop.concurrent.LatestWorkDispatcher
import java.util.concurrent.Executors
import android.view.View
import android.widget.RemoteViews
import com.sam.closedloop.MainActivity
import com.sam.closedloop.ProcessUtils
import com.sam.closedloop.R
import com.sam.closedloop.data.BridgeStateStore
import com.sam.closedloop.data.GlucoseHistoryStore
import com.sam.closedloop.data.BridgeEventStore
import com.sam.closedloop.data.GlucoseMeasurement
import com.sam.closedloop.data.GlucoseSourceStore
import com.sam.closedloop.data.UserPreferencesStore
import com.sam.closedloop.health.BridgeHealthEvaluator
import com.sam.closedloop.notification.GlucoseNotificationStore
import com.sam.closedloop.data.PrivacyConsentStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

object GlucoseWidgetUpdater {
    private const val CHART_RANGE_MILLIS = 3 * 60 * 60_000L
    private const val LAYOUT_VARIANT_STATE_PREFIX = "widget.layout_variant."

    private val refreshDispatcher = LatestWorkDispatcher(Executors.newSingleThreadExecutor { task ->
        Thread(task, "glucose-widget-render").apply { isDaemon = true }
    })

    fun refreshAll(context: Context, trigger: String = "unspecified") {
        val appContext = context.applicationContext
        val requestId = UUID.randomUUID().toString()
        val accepted = refreshDispatcher.submit { current ->
            if (current()) try {
                refreshAllInternal(appContext,
                    WidgetRefreshTrace(requestId, trigger, WidgetRefreshPhase.IMMEDIATE), current)
            } catch (error: Exception) {
                recordWidgetFailure(appContext, "refresh_all", error,
                    mapOf("requestId" to requestId, "trigger" to trigger, "asynchronous" to true))
            }
        }
        if (!accepted) recordWidgetFailure(appContext, "enqueue_refresh",
            IllegalStateException("Widget rendering executor rejected request"))
    }

    private fun refreshAllInternal(
        appContext: Context,
        trace: WidgetRefreshTrace,
        current: () -> Boolean = { true }
    ): WidgetRefreshResult {
        val manager = AppWidgetManager.getInstance(appContext)
        val compactIds = manager.getAppWidgetIds(
            ComponentName(appContext, CompactGlucoseWidgetProvider::class.java)
        )
        val wideIds = manager.getAppWidgetIds(
            ComponentName(appContext, WideGlucoseWidgetProvider::class.java)
        )
        val targets = buildList {
            compactIds.forEach { add(WidgetUpdateTarget(it, GlucoseWidgetKind.COMPACT)) }
            wideIds.forEach { add(WidgetUpdateTarget(it, GlucoseWidgetKind.WIDE)) }
        }
        val widgetCount = targets.size
        recordWidgetEvent(
            appContext,
            trace,
            stage = "refresh_requested",
            outcome = if (widgetCount == 0) "NO_WIDGETS" else "STARTED",
            summary = if (widgetCount == 0) {
                "桌面卡片刷新已检查，当前没有已添加的卡片"
            } else {
                "桌面卡片刷新开始"
            },
            details = mapOf(
                "compactWidgetIds" to compactIds.toList(),
                "wideWidgetIds" to wideIds.toList(),
                "widgetCount" to widgetCount
            )
        )
        if (widgetCount == 0) return WidgetRefreshResult(0)

        if (!current()) return WidgetRefreshResult(0)
        val state = buildState(appContext, trace)
        targets.forEachIndexed { index, target ->
            if (!current()) return WidgetRefreshResult(index)
            updateWidgetInternal(
                context = appContext,
                manager = manager,
                appWidgetId = target.appWidgetId,
                kind = target.kind,
                state = state,
                trace = trace,
                submissionIndex = index + 1,
                submissionCount = widgetCount,
                publicationAllowed = current
            )
        }
        return WidgetRefreshResult(widgetCount)
    }

    internal fun updateCompact(context: Context, manager: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return
        val appContext = context.applicationContext
        val trace = WidgetRefreshTrace(
            UUID.randomUUID().toString(),
            "compact_provider_on_update",
            WidgetRefreshPhase.SYSTEM_PROVIDER
        )
        try {
            val state = buildState(appContext, trace)
            ids.forEachIndexed { index, appWidgetId ->
                updateWidgetInternal(
                    appContext,
                    manager,
                    appWidgetId,
                    GlucoseWidgetKind.COMPACT,
                    state,
                    trace,
                    submissionIndex = index + 1,
                    submissionCount = ids.size
                )
            }
        } catch (error: Exception) {
            recordWidgetFailure(appContext, "update_compact", error, trace.diagnosticDetails())
            throw error
        }
    }

    internal fun updateWide(context: Context, manager: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return
        val appContext = context.applicationContext
        val trace = WidgetRefreshTrace(
            UUID.randomUUID().toString(),
            "wide_provider_on_update",
            WidgetRefreshPhase.SYSTEM_PROVIDER
        )
        try {
            val state = buildState(appContext, trace)
            ids.forEachIndexed { index, appWidgetId ->
                updateWidgetInternal(
                    appContext,
                    manager,
                    appWidgetId,
                    GlucoseWidgetKind.WIDE,
                    state,
                    trace,
                    submissionIndex = index + 1,
                    submissionCount = ids.size
                )
            }
        } catch (error: Exception) {
            recordWidgetFailure(appContext, "update_wide", error, trace.diagnosticDetails())
            throw error
        }
    }

    internal fun updateWidget(
        context: Context,
        appWidgetId: Int,
        kind: GlucoseWidgetKind,
        trigger: String = "configuration_update"
    ) {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext)
        val trace = WidgetRefreshTrace(
            UUID.randomUUID().toString(),
            trigger,
            WidgetRefreshPhase.CONFIGURATION
        )
        val state = buildState(appContext, trace)
        updateWidgetInternal(
            appContext,
            manager,
            appWidgetId,
            kind,
            state,
            trace,
            submissionIndex = 1,
            submissionCount = 1
        )
    }

    internal fun previewViews(context: Context, kind: GlucoseWidgetKind): RemoteViews {
        val appContext = context.applicationContext
        val state = buildPreviewState(appContext)
        val appearance = appearance(
            appContext,
            AppWidgetManager.INVALID_APPWIDGET_ID,
            kind,
            state
        )
        return when (kind) {
            GlucoseWidgetKind.COMPACT -> compactViews(
                appContext,
                state,
                AppWidgetManager.INVALID_APPWIDGET_ID,
                appearance,
                interactive = false
            )
            GlucoseWidgetKind.WIDE -> wideViews(
                appContext,
                state,
                AppWidgetManager.INVALID_APPWIDGET_ID,
                renderChart(appContext, state, appearance),
                appearance,
                interactive = false
            )
        }
    }

    private fun buildState(context: Context, trace: WidgetRefreshTrace? = null): State {
        val now = System.currentTimeMillis()
        val source = GlucoseSourceStore.selected(context)
        val locallyAuthorized = PrivacyConsentStore.isAccepted(context)
        val restricted = false
        val health = if (locallyAuthorized && !restricted) {
            runCatching { BridgeHealthEvaluator.evaluate(context, now) }
                .onFailure { recordWidgetFailure(context, "evaluate_health", it) }
                .getOrNull()
        } else {
            null
        }
        val decision = GlucoseWidgetPolicy.decide(
            locallyAuthorized = locallyAuthorized,
            restricted = restricted,
            listenerState = health?.listenerState,
            glucoseState = health?.glucoseState,
            overallState = health?.overallState,
            sourceSelected = source.packageName.isNotBlank()
        )
        val latest = runCatching {
            GlucoseNotificationStore.getLatestRealtime(context, source.packageName)
        }.onFailure { recordWidgetFailure(context, "read_latest", it) }.getOrNull()
        val measuredAt = latest?.let(GlucoseMeasurement::measuredAtMillis)
        val value = latest?.let(GlucoseMeasurement::valueMmolL)
        val showReading = decision.showReading && value != null && measuredAt != null
        val targetRange = UserPreferencesStore.targetRange(context)
        val history = if (locallyAuthorized && !restricted) {
            runCatching {
                GlucoseHistoryStore.queryRange(context, now - CHART_RANGE_MILLIS, now)
                    .filter { it.sourcePackage == source.packageName }
            }.onFailure { recordWidgetFailure(context, "read_history", it) }
                .getOrDefault(emptyList())
        } else {
            emptyList()
        }
        return State(
            renderedAt = now,
            sourceId = source.id,
            sourcePackage = source.packageName,
            title = source.name,
            valueText = if (showReading) formatGlucose(checkNotNull(value)) else "--.-",
            arrowText = latest?.arrowText.takeIf { showReading },
            measuredTimeText = measuredAt?.let(::formatTime) ?: "--:--",
            statusText = decision.statusText,
            statusTone = decision.tone,
            valueMmolL = value.takeIf { showReading },
            measuredAtMillis = measuredAt,
            locallyAuthorized = locallyAuthorized,
            restricted = restricted,
            showReading = showReading,
            targetRange = targetRange,
            history = history
        ).also { state ->
            trace?.let {
                recordWidgetEvent(
                    context,
                    it,
                    stage = "state_built",
                    outcome = "SUCCESS",
                    summary = "桌面卡片显示数据已生成",
                    details = state.diagnosticDetails()
                )
            }
        }
    }

    private fun buildPreviewState(context: Context): State {
        val current = buildState(context)
        if (current.valueMmolL != null && current.history.size >= 2) return current

        val now = System.currentTimeMillis()
        val values = listOf(7.2, 6.9, 6.5, 6.2, 6.4, 6.7, 6.8)
        val history = values.mapIndexed { index, value ->
            val measuredAt = now - (values.lastIndex - index) * 30 * 60_000L
            com.sam.closedloop.data.GlucoseReading(
                id = index.toLong(),
                sourcePackage = "widget-preview",
                valueMmolL = value,
                valueMgDl = (value * 18.0).roundToInt(),
                measuredAtMillis = measuredAt,
                receivedAtMillis = measuredAt,
                trend = if (index == values.lastIndex) "→" else null
            )
        }
        return current.copy(
            renderedAt = now,
            valueText = "6.8",
            arrowText = "→",
            measuredTimeText = formatTime(now),
            statusText = "正常",
            statusTone = GlucoseWidgetPolicy.Tone.NORMAL,
            valueMmolL = 6.8,
            history = history
        )
    }

    private fun compactViews(
        context: Context,
        state: State,
        appWidgetId: Int,
        appearance: GlucoseWidgetAppearance,
        interactive: Boolean = true,
        layoutResId: Int = R.layout.widget_glucose_compact
    ): RemoteViews =
        RemoteViews(context.packageName, layoutResId).apply {
            bindCommon(
                context,
                state,
                appWidgetId,
                GlucoseWidgetKind.COMPACT,
                appearance,
                interactive
            )
        }

    private fun wideViews(
        context: Context,
        state: State,
        appWidgetId: Int,
        chart: android.graphics.Bitmap,
        appearance: GlucoseWidgetAppearance,
        interactive: Boolean = true,
        layoutResId: Int = R.layout.widget_glucose_wide
    ): RemoteViews =
        RemoteViews(context.packageName, layoutResId).apply {
            bindCommon(
                context,
                state,
                appWidgetId,
                GlucoseWidgetKind.WIDE,
                appearance,
                interactive
            )
            setImageViewBitmap(R.id.widgetChart, chart)
            setInt(R.id.widgetDivider, "setBackgroundColor", appearance.dividerColor)
        }

    private fun RemoteViews.bindCommon(
        context: Context,
        state: State,
        appWidgetId: Int,
        kind: GlucoseWidgetKind,
        appearance: GlucoseWidgetAppearance,
        interactive: Boolean
    ) {
        bindReadingData(state, appearance)
        bindBackgroundAppearance(appearance)
        if (interactive) {
            val openAppIntent = openAppIntent(context)
            setOnClickPendingIntent(R.id.widgetReadingGroup, openAppIntent)
            if (kind == GlucoseWidgetKind.WIDE) {
                setOnClickPendingIntent(R.id.widgetChart, openAppIntent)
            }
            val configureIntent = configureWidgetIntent(context, appWidgetId, kind)
            setOnClickPendingIntent(R.id.widgetHeader, configureIntent)
            setOnClickPendingIntent(R.id.widgetLogo, configureIntent)
        }
    }

    private fun RemoteViews.bindReadingData(
        state: State,
        appearance: GlucoseWidgetAppearance
    ) {
        setTextViewText(R.id.widgetTitle, state.title)
        setTextViewText(R.id.widgetValue, state.valueText)
        setTextViewText(R.id.widgetTime, state.measuredTimeText)
        setTextViewText(R.id.widgetStatus, "● ${state.statusText}")
        setTextColor(R.id.widgetTitle, appearance.titleColor)
        setTextColor(R.id.widgetValue, appearance.valueColor)
        setTextColor(R.id.widgetUnit, appearance.valueColor)
        setTextColor(R.id.widgetTime, appearance.secondaryColor)
        setTextColor(R.id.widgetStatus, appearance.statusColor)
        val arrow = state.arrowText.toArrowResource()
        setViewVisibility(R.id.widgetTrendArrow, if (arrow == null) View.INVISIBLE else View.VISIBLE)
        arrow?.let {
            setImageViewResource(R.id.widgetTrendArrow, it)
            setInt(R.id.widgetTrendArrow, "setColorFilter", appearance.valueColor)
        }
    }

    private fun RemoteViews.bindBackgroundAppearance(appearance: GlucoseWidgetAppearance) {
        setViewVisibility(
            R.id.widgetBackgroundDefault,
            if (appearance.hasPhoto) View.GONE else View.VISIBLE
        )
        setViewVisibility(
            R.id.widgetBackgroundPhoto,
            if (appearance.hasPhoto) View.VISIBLE else View.GONE
        )
        setViewVisibility(
            R.id.widgetBackgroundScrim,
            if (appearance.hasPhoto) View.VISIBLE else View.GONE
        )
        setInt(R.id.widgetBackgroundDefault, "setImageAlpha", appearance.backgroundAlpha)
        appearance.background?.let { setImageViewBitmap(R.id.widgetBackgroundPhoto, it) }
        if (appearance.hasPhoto) {
            setInt(R.id.widgetBackgroundPhoto, "setImageAlpha", appearance.backgroundAlpha)
            setInt(R.id.widgetBackgroundScrim, "setColorFilter", appearance.scrimColor)
            setInt(R.id.widgetBackgroundScrim, "setImageAlpha", appearance.scrimAlpha)
        }
    }

    private fun appearance(
        context: Context,
        appWidgetId: Int,
        kind: GlucoseWidgetKind,
        state: State
    ): GlucoseWidgetAppearance = GlucoseWidgetAppearanceResolver.resolve(
        context = context,
        appWidgetId = appWidgetId,
        kind = kind,
        valueMmolL = state.valueMmolL,
        targetRange = state.targetRange,
        tone = state.statusTone
    )

    private fun renderChart(
        context: Context,
        state: State,
        appearance: GlucoseWidgetAppearance
    ): android.graphics.Bitmap = GlucoseWidgetChartRenderer.render(
        context = context,
        readings = state.history,
        targetRange = state.targetRange,
        now = state.renderedAt,
        colors = appearance.chartColors
    )

    private fun updateWidgetInternal(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        kind: GlucoseWidgetKind,
        state: State,
        trace: WidgetRefreshTrace,
        submissionIndex: Int,
        submissionCount: Int,
        publicationAllowed: () -> Boolean = { true }
    ) {
        if (!publicationAllowed()) return
        val buildStartedElapsed = SystemClock.elapsedRealtime()
        val buildStartedCpu = Debug.threadCpuTimeNanos()
        val buildStartedAt = System.currentTimeMillis()
        val appearance = appearance(context, appWidgetId, kind, state)
        val layout = nextWidgetLayout(context, appWidgetId, kind)
        var chartWidth: Int? = null
        var chartHeight: Int? = null
        var chartAllocationBytes: Int? = null
        val views = when (kind) {
            GlucoseWidgetKind.COMPACT -> compactViews(
                context,
                state,
                appWidgetId,
                appearance,
                layoutResId = layout.resourceId
            )
            GlucoseWidgetKind.WIDE -> {
                val chart = renderChart(context, state, appearance)
                chartWidth = chart.width
                chartHeight = chart.height
                chartAllocationBytes = runCatching { chart.allocationByteCount }.getOrNull()
                wideViews(
                    context,
                    state,
                    appWidgetId,
                    chart,
                    appearance,
                    layoutResId = layout.resourceId
                )
            }
        }
        val parcelBytes = remoteViewsParcelBytes(views)
        val remoteViewsBuiltAt = System.currentTimeMillis()
        val renderDetails = mapOf(
            "appWidgetId" to appWidgetId,
            "widgetKind" to kind.name,
            "hasPhotoBackground" to appearance.hasPhoto,
            "remoteViewsParcelBytes" to parcelBytes,
            "chartWidth" to chartWidth,
            "chartHeight" to chartHeight,
            "chartAllocationBytes" to chartAllocationBytes,
            "updateMode" to "FULL_ALTERNATING_LAYOUT",
            "layoutVariant" to layout.variant.name,
            "layoutResourceId" to layout.resourceId,
            "includesBackgroundBitmap" to appearance.hasPhoto,
            "includesChartBitmap" to (kind == GlucoseWidgetKind.WIDE),
            "remoteViewsBuildMillis" to
                (remoteViewsBuiltAt - buildStartedAt).coerceAtLeast(0L),
            "remoteViewsBuiltAt" to remoteViewsBuiltAt,
            "renderElapsedMillis" to (SystemClock.elapsedRealtime() - buildStartedElapsed),
            "renderThreadCpuMillis" to (Debug.threadCpuTimeNanos() - buildStartedCpu) / 1_000_000
        )
        // A newer request/source/reading may have arrived during expensive image rendering.
        if (!publicationAllowed() || !stateIsCurrent(context, state)) return
        val submitStartedAt = System.currentTimeMillis()
        try {
            manager.updateAppWidget(appWidgetId, views)
        } catch (error: Exception) {
            recordWidgetFailure(
                context = context,
                operation = "update_submit",
                error = error,
                details = trace.diagnosticDetails() + state.diagnosticDetails() +
                    renderDetails + mapOf(
                        "submitStartedAt" to submitStartedAt,
                        "submitCallMillis" to
                            (System.currentTimeMillis() - submitStartedAt).coerceAtLeast(0L),
                        "submissionIndex" to submissionIndex,
                        "submissionCount" to submissionCount,
                        "refreshCompleted" to false,
                        "hostAcknowledgementAvailable" to false
                    )
            )
            throw error
        }
        val submittedAt = System.currentTimeMillis()
        val refreshCompleted = submissionIndex == submissionCount
        recordWidgetEvent(
            context,
            trace,
            stage = "update_submitted",
            outcome = "SUBMITTED_NOT_HOST_VERIFIED",
            summary = if (refreshCompleted) {
                "全部桌面卡片已提交给系统，Android 不提供桌面实际显示确认"
            } else {
                "桌面卡片已提交给系统，等待桌面进程应用"
            },
            details = renderDetails + mapOf(
                "submittedAt" to submittedAt,
                "submitCallMillis" to
                    (submittedAt - submitStartedAt).coerceAtLeast(0L),
                "submissionIndex" to submissionIndex,
                "submissionCount" to submissionCount,
                "refreshCompleted" to refreshCompleted,
                "refreshDurationMillis" to if (refreshCompleted) {
                    (submittedAt - trace.requestedAtMillis).coerceAtLeast(0L)
                } else {
                    null
                },
                "hostAcknowledgementAvailable" to false
            )
        )
    }

    internal fun forgetWidget(context: Context, appWidgetId: Int) {
        BridgeStateStore.remove(context, widgetLayoutStateKey(appWidgetId))
    }

    private fun nextWidgetLayout(
        context: Context,
        appWidgetId: Int,
        kind: GlucoseWidgetKind
    ): WidgetLayoutSelection {
        val variant = if (
            BridgeStateStore.toggleBoolean(context, widgetLayoutStateKey(appWidgetId))
        ) {
            WidgetLayoutVariant.B
        } else {
            WidgetLayoutVariant.A
        }
        val resourceId = when (kind to variant) {
            GlucoseWidgetKind.COMPACT to WidgetLayoutVariant.A ->
                R.layout.widget_glucose_compact_a
            GlucoseWidgetKind.COMPACT to WidgetLayoutVariant.B ->
                R.layout.widget_glucose_compact_b
            GlucoseWidgetKind.WIDE to WidgetLayoutVariant.A ->
                R.layout.widget_glucose_wide_a
            GlucoseWidgetKind.WIDE to WidgetLayoutVariant.B ->
                R.layout.widget_glucose_wide_b
            else -> error("Unsupported widget layout variant")
        }
        return WidgetLayoutSelection(variant, resourceId)
    }

    private fun widgetLayoutStateKey(appWidgetId: Int): String =
        "$LAYOUT_VARIANT_STATE_PREFIX$appWidgetId"

    private fun remoteViewsParcelBytes(views: RemoteViews): Int? = runCatching {
        val parcel = Parcel.obtain()
        try {
            views.writeToParcel(parcel, 0)
            parcel.dataSize()
        } finally {
            parcel.recycle()
        }
    }.getOrNull()

    private fun openAppIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        40_201,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun configureWidgetIntent(
        context: Context,
        appWidgetId: Int,
        kind: GlucoseWidgetKind
    ): PendingIntent = PendingIntent.getActivity(
        context,
        appWidgetId,
        Intent(context, GlucoseWidgetConfigurationActivity::class.java).apply {
            data = Uri.parse("loopbridge://widget/configure/$appWidgetId")
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            putExtra(GlucoseWidgetConfigurationActivity.EXTRA_WIDGET_KIND, kind.name)
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun String?.toArrowResource(): Int? = when (this) {
        "→", "Flat" -> R.drawable.ic_arrow_right
        "↗", "FortyFiveUp" -> R.drawable.ic_arrow_up_right
        "↑", "SingleUp" -> R.drawable.ic_arrow_up
        "↘", "FortyFiveDown" -> R.drawable.ic_arrow_down_right
        "↓", "SingleDown" -> R.drawable.ic_arrow_down
        else -> null
    }

    private fun formatGlucose(value: Double): String = String.format(Locale.US, "%.1f", value)

    private fun formatTime(timestamp: Long): String =
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestamp))

    private fun recordWidgetEvent(
        context: Context,
        trace: WidgetRefreshTrace,
        stage: String,
        outcome: String,
        summary: String,
        details: Map<String, Any?> = emptyMap()
    ) {
        runCatching {
            BridgeEventStore.recordDetailed(
                context = context.applicationContext,
                category = "widget",
                stage = stage,
                outcome = outcome,
                summary = summary,
                details = trace.diagnosticDetails() + mapOf(
                    "processName" to ProcessUtils.currentProcessName(context)
                ) + details
            )
        }
    }

    private fun recordWidgetFailure(
        context: Context,
        operation: String,
        error: Throwable,
        details: Map<String, Any?> = emptyMap()
    ) {
        BridgeEventStore.recordDetailed(
            context = context.applicationContext,
            category = "widget",
            stage = operation,
            outcome = "FAILED",
            summary = "血糖桌面组件更新失败：$operation",
            details = details + mapOf(
                "processName" to ProcessUtils.currentProcessName(context),
                "errorClass" to error.javaClass.name,
                "rootCauseClass" to generateSequence(error) { current ->
                    current.cause?.takeUnless { it === current }
                }.take(16).lastOrNull()?.javaClass?.name,
                "message" to error.message
            )
        )
    }

    private fun stateIsCurrent(context: Context, state: State): Boolean {
        if (GlucoseSourceStore.selected(context).packageName != state.sourcePackage) return false
        if (PrivacyConsentStore.isAccepted(context) != state.locallyAuthorized) return false
        val latest = GlucoseNotificationStore.getLatestRealtime(context, state.sourcePackage)
        return latest?.let(GlucoseMeasurement::measuredAtMillis) == state.measuredAtMillis &&
            (!state.showReading || (latest?.let(GlucoseMeasurement::valueMmolL) == state.valueMmolL &&
                latest?.arrowText == state.arrowText))
    }

    private data class State(
        val renderedAt: Long,
        val sourceId: String,
        val sourcePackage: String,
        val title: String,
        val valueText: String,
        val arrowText: String?,
        val measuredTimeText: String,
        val statusText: String,
        val statusTone: GlucoseWidgetPolicy.Tone,
        val valueMmolL: Double?,
        val measuredAtMillis: Long?,
        val locallyAuthorized: Boolean,
        val restricted: Boolean,
        val showReading: Boolean,
        val targetRange: com.sam.closedloop.data.GlucoseTargetRange,
        val history: List<com.sam.closedloop.data.GlucoseReading>
    ) {
        fun diagnosticDetails(): Map<String, Any?> = mapOf(
            "renderSignature" to listOf(
                sourcePackage,
                measuredAtMillis,
                valueText,
                arrowText,
                statusText,
                history.size
            ).joinToString("|").hashCode().toString(16),
            "renderedAt" to renderedAt,
            "sourceId" to sourceId,
            "sourcePackage" to sourcePackage,
            "value" to valueMmolL,
            "valueText" to valueText,
            "trend" to arrowText,
            "measuredAt" to measuredAtMillis,
            "measuredTimeText" to measuredTimeText,
            "status" to statusText,
            "statusTone" to statusTone.name,
            "locallyAuthorized" to locallyAuthorized,
            "restricted" to restricted,
            "showReading" to showReading,
            "historyPointCount" to history.size,
            "targetLowMmolL" to targetRange.lowMmolL,
            "targetHighMmolL" to targetRange.highMmolL
        )
    }

    private data class WidgetRefreshTrace(
        val requestId: String,
        val trigger: String,
        val phase: WidgetRefreshPhase,
        val parentRequestId: String? = null,
        val requestedAtMillis: Long = System.currentTimeMillis()
    ) {
        fun diagnosticDetails(): Map<String, Any?> = mapOf(
            "requestId" to requestId,
            "parentRequestId" to parentRequestId,
            "trigger" to trigger,
            "phase" to phase.name,
            "requestedAt" to requestedAtMillis
        )
    }

    private enum class WidgetRefreshPhase {
        IMMEDIATE,
        SYSTEM_PROVIDER,
        CONFIGURATION
    }

    private data class WidgetRefreshResult(val widgetCount: Int)

    private data class WidgetUpdateTarget(
        val appWidgetId: Int,
        val kind: GlucoseWidgetKind
    )

    private enum class WidgetLayoutVariant { A, B }

    private data class WidgetLayoutSelection(
        val variant: WidgetLayoutVariant,
        val resourceId: Int
    )
}
