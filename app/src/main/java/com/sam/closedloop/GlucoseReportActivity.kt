package com.sam.closedloop

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.content.res.Configuration
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.sam.closedloop.data.GlucoseHistoryStore
import com.sam.closedloop.data.UserPreferencesStore
import com.sam.closedloop.report.GlucoseRangeMetric
import com.sam.closedloop.report.GlucoseReportBand
import com.sam.closedloop.report.GlucoseReportCalculator
import com.sam.closedloop.report.GlucoseReportSnapshot
import com.sam.closedloop.ui.report.GlucoseAgpReportView
import com.sam.closedloop.ui.report.GlucosePeriodFootprintView
import com.sam.closedloop.ui.report.GlucoseRangeDonutView
import com.sam.closedloop.ui.report.MultiDayGlucoseReportView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

class GlucoseReportActivity : AppCompatActivity() {
    private var selectedPeriodDays = DEFAULT_PERIOD_DAYS
    private var periodEndExclusiveMillis = 0L
    private var reportLoadJob: Job? = null
    private var loadGeneration = 0L
    private var pendingScrollY: Int? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (redirectIfFormallyRestricted(this)) return
        val pageBackground = ContextCompat.getColor(this, R.color.report_page_bg)
        val isNight = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        window.statusBarColor = pageBackground
        window.navigationBarColor = pageBackground
        setContentView(R.layout.activity_glucose_report)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !isNight
            isAppearanceLightNavigationBars = !isNight
        }
        selectedPeriodDays = savedInstanceState?.getInt(STATE_PERIOD_DAYS)
            ?.takeIf { it in PERIODS }
            ?: DEFAULT_PERIOD_DAYS
        periodEndExclusiveMillis = savedInstanceState?.getLong(STATE_PERIOD_END)
            ?.takeIf { it > 0L }
            ?: startOfTomorrow()
        findViewById<View>(R.id.reportBackButton).setOnClickListener { finish() }
        bindMetricHelp()
        periodButtons().forEach { (days, button) ->
            button.setOnClickListener {
                rememberReportScrollPosition()
                selectedPeriodDays = days
                periodEndExclusiveMillis = startOfTomorrow()
                renderPeriodSelection()
                loadReport()
            }
        }
        findViewById<View>(R.id.reportPreviousPeriod).setOnClickListener {
            rememberReportScrollPosition()
            shiftPeriod(-selectedPeriodDays)
        }
        findViewById<View>(R.id.reportNextPeriod).setOnClickListener {
            if (periodEndExclusiveMillis < startOfTomorrow()) {
                rememberReportScrollPosition()
                shiftPeriod(selectedPeriodDays)
            }
        }
        renderPeriodSelection()
        loadReport()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(STATE_PERIOD_DAYS, selectedPeriodDays)
        outState.putLong(STATE_PERIOD_END, periodEndExclusiveMillis)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        reportLoadJob?.cancel()
        reportLoadJob = null
        super.onDestroy()
    }

    private fun shiftPeriod(dayOffset: Int) {
        periodEndExclusiveMillis = Calendar.getInstance().apply {
            timeInMillis = periodEndExclusiveMillis
            add(Calendar.DAY_OF_YEAR, dayOffset)
        }.timeInMillis.coerceAtMost(startOfTomorrow())
        loadReport()
    }

    private fun loadReport() {
        val generation = ++loadGeneration
        reportLoadJob?.cancel()
        val endExclusive = periodEndExclusiveMillis
        val start = Calendar.getInstance().apply {
            timeInMillis = endExclusive
            add(Calendar.DAY_OF_YEAR, -selectedPeriodDays)
        }.timeInMillis
        val previousStart = Calendar.getInstance().apply {
            timeInMillis = start
            add(Calendar.DAY_OF_YEAR, -selectedPeriodDays)
        }.timeInMillis
        renderDateRange(start, endExclusive)
        findViewById<TextView>(R.id.reportDataSummary).text = "正在读取本地记录"
        reportLoadJob = lifecycleScope.launch(Dispatchers.IO) {
            val readings = GlucoseHistoryStore.queryRange(
                applicationContext,
                previousStart,
                endExclusive - 1L
            )
            val targetRange = UserPreferencesStore.targetRange(applicationContext)
            val snapshot = GlucoseReportCalculator.calculate(
                readings = readings,
                targetRange = targetRange,
                periodStartMillis = start,
                periodEndExclusiveMillis = endExclusive,
                periodDays = selectedPeriodDays
            )
            val previousSnapshot = GlucoseReportCalculator.calculate(
                readings = readings,
                targetRange = targetRange,
                periodStartMillis = previousStart,
                periodEndExclusiveMillis = start,
                periodDays = selectedPeriodDays
            )
            withContext(Dispatchers.Main) {
                if (generation != loadGeneration || isFinishing || isDestroyed) return@withContext
                renderSnapshot(snapshot, previousSnapshot)
                reportLoadJob = null
            }
        }
    }

    private fun renderSnapshot(
        snapshot: GlucoseReportSnapshot,
        previousSnapshot: GlucoseReportSnapshot
    ) {
        findViewById<TextView>(R.id.reportDataSummary).text = if (snapshot.readingCount == 0) {
            "这个时间段暂无本地记录"
        } else {
            "${snapshot.activeDays} 个有效日 · ${snapshot.readingCount} 条记录"
        }
        findViewById<TextView>(R.id.reportRangeHint).text =
            "目标范围 ${formatGlucose(snapshot.targetRange.lowMmolL)}–" +
                "${formatGlucose(snapshot.targetRange.highMmolL)} mmol/L"
        findViewById<GlucoseRangeDonutView>(R.id.reportRangeDonut)
            .setMetrics(snapshot.rangeMetrics)
        renderRangeMetric(
            R.id.reportVeryHighLabel,
            R.id.reportVeryHighMetric,
            "极高 >${formatGlucose(snapshot.veryHighLowerMmolL)}",
            snapshot.metric(GlucoseReportBand.VERY_HIGH)
        )
        renderRangeMetric(
            R.id.reportHighLabel,
            R.id.reportHighMetric,
            "高 ${formatGlucose(snapshot.targetRange.highMmolL)}–${formatGlucose(snapshot.veryHighLowerMmolL)}",
            snapshot.metric(GlucoseReportBand.HIGH)
        )
        renderRangeMetric(
            R.id.reportTargetLabel,
            R.id.reportTargetMetric,
            "目标",
            snapshot.metric(GlucoseReportBand.TARGET)
        )
        renderRangeMetric(
            R.id.reportLowLabel,
            R.id.reportLowMetric,
            "低 ${formatGlucose(snapshot.veryLowUpperMmolL)}–${formatGlucose(snapshot.targetRange.lowMmolL)}",
            snapshot.metric(GlucoseReportBand.LOW)
        )
        renderRangeMetric(
            R.id.reportVeryLowLabel,
            R.id.reportVeryLowMetric,
            "极低 <${formatGlucose(snapshot.veryLowUpperMmolL)}",
            snapshot.metric(GlucoseReportBand.VERY_LOW)
        )
        findViewById<TextView>(R.id.reportMeanValue).text =
            snapshot.meanMmolL?.let { metricWithUnit(formatGlucose(it), "mmol/L") } ?: "--"
        findViewById<TextView>(R.id.reportGmiValue).text =
            snapshot.gmiPercent?.let { String.format(Locale.CHINA, "%.1f%%", it) } ?: "数据不足"
        findViewById<TextView>(R.id.reportCvValue).text =
            snapshot.coefficientOfVariationPercent
                ?.let { String.format(Locale.CHINA, "%.1f%%", it) }
                ?: "--"
        findViewById<TextView>(R.id.reportSdValue).text =
            snapshot.standardDeviationMmolL
                ?.let { metricWithUnit(formatGlucose(it), "mmol/L") }
                ?: "--"
        val targetPercent = snapshot.metric(GlucoseReportBand.TARGET).percent.roundToInt()
        findViewById<TextView>(R.id.reportFootprintBadge).text =
            "${snapshot.periodDays}天 · 达标$targetPercent%"
        findViewById<TextView>(R.id.reportFootprintSummary).text = when {
            snapshot.activeDays == 0 -> "${snapshot.periodDays} 天内没有本地记录"
            else -> "${snapshot.activeDays}/${snapshot.periodDays} 天有记录 · 每格一天，灰色表示无数据"
        }
        findViewById<GlucosePeriodFootprintView>(R.id.reportPeriodFootprint).setData(
            snapshot.dailySeries,
            snapshot.periodStartMillis,
            snapshot.periodDays,
            snapshot.targetRange.lowMmolL,
            snapshot.targetRange.highMmolL
        )
        val hasPreviousAgp = previousSnapshot.agpPoints.size >= 2
        findViewById<GlucoseAgpReportView>(R.id.reportAgpChart).setData(
            snapshot.agpPoints,
            previousSnapshot.agpPoints.takeIf { hasPreviousAgp }.orEmpty(),
            snapshot.targetRange.lowMmolL,
            snapshot.targetRange.highMmolL
        )
        findViewById<View>(R.id.reportPreviousLegend).visibility =
            if (hasPreviousAgp) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.reportAgpSummary).text = when {
            snapshot.agpPoints.size < 2 -> "当前数据还不足以形成 24 小时分布"
            hasPreviousAgp ->
                "${snapshot.periodDays} 天折叠 · ${snapshot.activeDays} 个有效日 · 虚线为上一周期"
            else -> "${snapshot.periodDays} 天折叠 · ${snapshot.activeDays} 个有效日 · 上一周期无数据"
        }
        findViewById<MultiDayGlucoseReportView>(R.id.reportMultiDayChart).setData(
            snapshot.dailySeries,
            snapshot.periodDays,
            snapshot.targetRange.lowMmolL,
            snapshot.targetRange.highMmolL
        )
        findViewById<TextView>(R.id.reportMultiDayTitle).text = "多日血糖曲线"
        findViewById<TextView>(R.id.reportMultiDaySummary).text = when {
            snapshot.dailySeries.isEmpty() -> "当前时间段没有可显示的曲线"
            else -> "显示 ${snapshot.dailySeries.size}/${snapshot.periodDays} 个有效日，每条线代表一天"
        }
        restoreReportScrollPosition()
    }

    private fun rememberReportScrollPosition() {
        pendingScrollY = findViewById<ScrollView>(R.id.reportScrollView).scrollY
    }

    private fun restoreReportScrollPosition() {
        val targetY = pendingScrollY ?: return
        pendingScrollY = null
        findViewById<ScrollView>(R.id.reportScrollView).post {
            val scrollView = findViewById<ScrollView>(R.id.reportScrollView)
            val contentHeight = scrollView.getChildAt(0)?.height ?: 0
            val maximumY = (contentHeight - scrollView.height).coerceAtLeast(0)
            scrollView.scrollTo(0, targetY.coerceIn(0, maximumY))
        }
    }

    private fun renderRangeMetric(
        labelViewId: Int,
        metricViewId: Int,
        label: String,
        metric: GlucoseRangeMetric
    ) {
        findViewById<TextView>(labelViewId).text = label
        findViewById<TextView>(metricViewId).text = "${metric.percent.roundToInt()}%"
    }

    private fun bindMetricHelp() {
        bindMetricHelp(
            R.id.reportMeanHelp,
            "平均血糖（MG）",
            "所选时间段内全部有效血糖记录的算术平均值，单位为 mmol/L。"
        )
        bindMetricHelp(
            R.id.reportGmiHelp,
            "葡萄糖管理指标（GMI）",
            "根据所选时间段的平均血糖估算，用于观察长期血糖趋势。它不是实验室糖化血红蛋白（HbA1c）检测结果。"
        )
        bindMetricHelp(
            R.id.reportCvHelp,
            "变异系数（CV）",
            "标准差除以平均血糖后得到的百分比，用于描述相对于平均水平的血糖波动。需要结合平均血糖和其他指标一起理解。"
        )
        bindMetricHelp(
            R.id.reportSdHelp,
            "标准差（SD）",
            "描述所选时间段内血糖值偏离平均值的离散程度，单位为 mmol/L。需要结合平均血糖和 CV 一起理解。"
        )
    }

    private fun bindMetricHelp(viewId: Int, title: String, message: String) {
        findViewById<View>(viewId).setOnClickListener {
            showMetricHelp(title, message)
        }
    }

    private fun showMetricHelp(title: String, message: String) {
        val dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(R.layout.dialog_report_metric_help)
            setCancelable(true)
            setCanceledOnTouchOutside(true)
            findViewById<TextView>(R.id.reportMetricHelpTitle).text = title
            findViewById<TextView>(R.id.reportMetricHelpMessage).text = message
            findViewById<View>(R.id.reportMetricHelpClose).setOnClickListener { dismiss() }
            show()
        }
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val horizontalMargin = (40f * resources.displayMetrics.density).toInt()
            setLayout(
                resources.displayMetrics.widthPixels - horizontalMargin,
                WindowManager.LayoutParams.WRAP_CONTENT
            )
        }
    }

    private fun renderDateRange(start: Long, endExclusive: Long) {
        val currentEnd = startOfTomorrow()
        val isCurrent = endExclusive >= currentEnd
        val startText = SimpleDateFormat("M月d日", Locale.CHINA).format(Date(start))
        val endText = if (isCurrent) {
            "今天"
        } else {
            SimpleDateFormat("M月d日", Locale.CHINA).format(Date(endExclusive - 1L))
        }
        findViewById<TextView>(R.id.reportDateRange).text = "$startText — $endText"
        findViewById<View>(R.id.reportNextPeriod).apply {
            isEnabled = !isCurrent
            alpha = if (isCurrent) 0.28f else 1f
        }
    }

    private fun renderPeriodSelection() {
        periodButtons().forEach { (days, button) ->
            val selected = days == selectedPeriodDays
            button.setBackgroundResource(
                if (selected) R.drawable.bg_report_period_selected else R.drawable.bg_report_period_idle
            )
            button.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (selected) R.color.green_ink else R.color.text_muted_alt
                )
            )
            button.typeface = ResourcesCompat.getFont(
                this,
                if (selected) R.font.manrope_semibold else R.font.manrope_medium
            )
            button.elevation = if (selected) resources.displayMetrics.density * 2f else 0f
        }
    }

    private fun periodButtons(): Map<Int, TextView> = linkedMapOf(
        7 to findViewById(R.id.reportPeriod7),
        14 to findViewById(R.id.reportPeriod14),
        30 to findViewById(R.id.reportPeriod30),
        90 to findViewById(R.id.reportPeriod90)
    )

    private fun startOfTomorrow(): Long = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, 1)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun formatGlucose(value: Double): String = String.format(Locale.CHINA, "%.1f", value)

    private fun metricWithUnit(value: String, unit: String): CharSequence {
        val fullText = "$value $unit"
        val unitStart = value.length + 1
        return SpannableString(fullText).apply {
            setSpan(
                RelativeSizeSpan(0.52f),
                unitStart,
                fullText.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            setSpan(
                ForegroundColorSpan(ContextCompat.getColor(this@GlucoseReportActivity, R.color.text_muted)),
                unitStart,
                fullText.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
    }

    private fun GlucoseReportSnapshot.metric(band: GlucoseReportBand): GlucoseRangeMetric =
        rangeMetrics.first { it.band == band }

    companion object {
        private val PERIODS = setOf(7, 14, 30, 90)
        private const val DEFAULT_PERIOD_DAYS = 14
        private const val STATE_PERIOD_DAYS = "report_period_days"
        private const val STATE_PERIOD_END = "report_period_end"
    }
}
