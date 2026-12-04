package com.sam.closedloop

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Outline
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.card.MaterialCardView
import com.sam.closedloop.data.PrivacyConsentStore
import com.sam.closedloop.permission.PermissionDiagnostics
import com.sam.closedloop.permission.SourceAppAccessPolicy
import com.sam.closedloop.permission.SourceAppAccessSettings
import com.sam.closedloop.ui.SourceLogoResources
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Foreground-only setup. No timers, background launches, selected-source writes or core gates. */
open class SourceAppAccessSurface : AppCompatActivity() {
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private var discovery: SourceAppAccessPolicy.Discovery? = null
    private var discoveryJob: Job? = null
    private var pendingPermission: String? = null
    private var pendingSourceId: String? = null
    private var externalRequestInFlight = false
    private var initialScroll = 0
    private var lastRequestElapsed = -1L
    private val sourceIconOutline = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            val radius = view.width.coerceAtMost(view.height) * 0.24f
            outline.setRoundRect(0, 0, view.width, view.height, radius)
        }
    }

    private val accessPreferences by lazy { getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!authorized()) { finish(); return }
        pendingPermission = savedInstanceState?.getString("pendingPermission")
        pendingSourceId = savedInstanceState?.getString("pendingSourceId")
        externalRequestInFlight = savedInstanceState?.getBoolean("externalRequestInFlight") ?: false
        initialScroll = savedInstanceState?.getInt("scrollY") ?: 0
        setContentView(buildPage())
        // Visited means only that the optional preparation page was presented, not authorized.
        runCatching { accessPreferences.edit().putBoolean(KEY_VISITED, true).apply() }
        render()
    }

    override fun onResume() {
        super.onResume()
        if (!::content.isInitialized || !authorized()) { finish(); return }
        pendingPermission?.let { permission ->
            val state = if (permission == "DRAW_OVERLAYS") overlayState() else null
            record(permission, "return_checked", when (state) {
                true -> "GRANTED"
                false -> "NOT_GRANTED"
                null -> "UNKNOWN"
            }, mapOf("systemGrantVerified" to (state != null)))
        }
        pendingSourceId?.let { sourceId ->
            record("SOURCE_APP_OPEN", "return_checked", "UNKNOWN", mapOf(
                "sourceId" to sourceId,
                "systemGrantVerified" to false,
                "activityVisibleVerified" to false
            ))
        }
        pendingPermission = null
        pendingSourceId = null
        externalRequestInFlight = false
        refreshInstalledSources()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("pendingPermission", pendingPermission)
        outState.putString("pendingSourceId", pendingSourceId)
        outState.putBoolean("externalRequestInFlight", externalRequestInFlight)
        outState.putInt("scrollY", if (::scroll.isInitialized) scroll.scrollY else 0)
        super.onSaveInstanceState(outState)
    }

    private fun authorized(): Boolean = PrivacyConsentStore.isAccepted(this)

    private fun refreshInstalledSources() {
        discoveryJob?.cancel()
        discoveryJob = lifecycleScope.launch {
            // Only the explicitly declared supported packages, never getInstalledPackages().
            val result = withContext(Dispatchers.IO) {
                SourceAppAccessPolicy.discover { packageName ->
                    try {
                        @Suppress("DEPRECATION")
                        val info = packageManager.getPackageInfo(packageName, 0)
                        SourceAppAccessPolicy.Installation(
                            info.firstInstallTime, info.applicationInfo?.enabled == true
                        )
                    } catch (_: PackageManager.NameNotFoundException) { null }
                }
            }
            if (isFinishing || !authorized()) return@launch
            discovery = result
            render()
            // No installed-app list, names or package identifiers are uploaded.
            if (result.failedQueries > 0) record("SOURCE_APP_DISCOVERY", "query_result", "PARTIAL",
                mapOf("failedQueries" to result.failedQueries, "installedAppListIncluded" to false))
        }
    }

    private fun buildPage(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(color(R.color.page_bg))
        ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        addView(LinearLayout(this@SourceAppAccessSurface).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(6))
            addView(headerAction("返回") { finish() }, LinearLayout.LayoutParams(dp(56), dp(50)))
            addView(label("动态授权", 20f, true).apply { gravity = Gravity.CENTER },
                LinearLayout.LayoutParams(0, dp(50), 1f))
            addView(headerAction("刷新") { refreshInstalledSources() },
                LinearLayout.LayoutParams(dp(56), dp(50)))
        })
        scroll = ScrollView(this@SourceAppAccessSurface).apply {
            isVerticalScrollBarEnabled = false
            content = LinearLayout(this@SourceAppAccessSurface).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(8), dp(20), dp(24))
            }
            addView(content)
        }
        addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun render() {
        val position = maxOf(scroll.scrollY, initialScroll)
        initialScroll = 0
        content.removeAllViews()
        val result = discovery
        content.addView(sectionTitle(if (result == null) "已安装的动态" else "已安装的动态 · ${result.installed.size}"))
        content.addView(label("逐个打开动态，出现授权提示时选择允许。", 13f).apply {
            setTextColor(color(R.color.text_muted))
            setPadding(0, dp(6), 0, dp(14))
        })
        content.addView(listCard {
            when {
                result == null -> addView(emptyState("正在查找…"))
                result.installed.isEmpty() -> addView(emptyState(
                    if (result.failedQueries > 0) "暂时无法检查，请点右上角刷新"
                    else "暂无支持的动态软件"))
                else -> result.installed.forEachIndexed { index, installed ->
                    if (index > 0) addView(divider())
                    addView(sourceRow(installed))
                }
            }
        })
        if (result != null && result.failedQueries > 0 && result.installed.isNotEmpty()) {
            content.addView(label("部分应用未能检查，请点右上角刷新。", 12f).apply {
                setPadding(0, dp(8), 0, 0)
            })
        }
        content.addView(sectionTitle("后台打开权限").apply { setPadding(0, dp(28), 0, dp(12)) })
        val overlay = overlayState()
        content.addView(listCard {
            addView(settingRow("后台弹出界面", "需在系统中确认", "设置") {
                openSettings("BACKGROUND_POPUP", SourceAppAccessSettings.backgroundPopupCandidates(this@SourceAppAccessSurface))
            })
            addView(divider())
            addView(settingRow("显示在其他应用上层", null,
                if (overlay == true) "已允许" else "去开启") {
                openSettings("DRAW_OVERLAYS", SourceAppAccessSettings.overlayCandidates(this@SourceAppAccessSurface))
            })
        })
        scroll.post { if (!isFinishing) scroll.scrollTo(0, position) }
    }

    private fun openSource(installed: SourceAppAccessPolicy.InstalledSource) {
        if (!beginUserRequest()) return
        val source = installed.source
        // Recheck the exact package at click time (it may have been removed while on this page).
        val current = SourceAppAccessPolicy.discover { packageName ->
            if (packageName != source.packageName) null else {
                @Suppress("DEPRECATION")
                val info = packageManager.getPackageInfo(packageName, 0)
                SourceAppAccessPolicy.Installation(info.firstInstallTime, info.applicationInfo?.enabled == true)
            }
        }.installed.singleOrNull()
        if (current?.installation?.enabled != true) {
            record("SOURCE_APP_OPEN", "request_result", "UNAVAILABLE", mapOf("sourceId" to source.id))
            Toast.makeText(this, "应用不可用，请重新检查", Toast.LENGTH_SHORT).show()
            refreshInstalledSources()
            return
        }
        externalRequestInFlight = true
        pendingSourceId = source.id
        record("SOURCE_APP_OPEN", "request_started", "STARTED", mapOf("sourceId" to source.id))
        val requested = launchExternalPackage(source.packageName)
        record("SOURCE_APP_OPEN", "request_result", if (requested) "REQUEST_DISPATCHED" else "FAILED",
            mapOf("sourceId" to source.id, "systemGrantVerified" to false, "activityVisibleVerified" to false))
        if (requested) {
            runCatching {
                accessPreferences.edit().putLong("attempt_install_${source.id}", current.installation.firstInstallTime).apply()
            }.onFailure { record("SOURCE_APP_OPEN", "record_result", "STORE_FAILED") }
        } else {
            pendingSourceId = null
            Toast.makeText(this, "无法打开，请检查应用是否可用", Toast.LENGTH_LONG).show()
        }
        // No automatic advance: every other app requires another explicit foreground tap.
        externalRequestInFlight = false
        render()
    }

    private fun openSettings(permission: String, candidates: List<Intent>) {
        if (!beginUserRequest()) return
        externalRequestInFlight = true
        pendingPermission = permission
        record(permission, "request_started", "STARTED")
        var openedIndex = -1
        for ((index, candidate) in candidates.withIndex()) {
            if (runCatching { startActivity(candidate) }.isSuccess) { openedIndex = index; break }
        }
        record(permission, "settings_opened", if (openedIndex >= 0) "OPENED" else "FAILED", mapOf(
            "routeIndex" to openedIndex, "systemGrantVerified" to false
        ))
        if (openedIndex < 0) pendingPermission = null
        if (openedIndex < 0) Toast.makeText(this,
            "无法打开，请前往系统应用设置", Toast.LENGTH_SHORT).show()
        else if (permission == "BACKGROUND_POPUP" && openedIndex > 0) Toast.makeText(this,
            "请找到闭环助手，允许后台弹出界面", Toast.LENGTH_SHORT).show()
        externalRequestInFlight = false
    }

    private fun overlayState(): Boolean? = runCatching { Settings.canDrawOverlays(this) }.getOrNull()

    private fun beginUserRequest(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (externalRequestInFlight || !authorized() ||
            (lastRequestElapsed >= 0 && now - lastRequestElapsed in 0..800L)) return false
        lastRequestElapsed = now
        return true
    }

    private fun record(permission: String, stage: String, outcome: String, details: Map<String, Any?> = emptyMap()) {
        // Diagnostic storage must not break the optional setup flow.
        runCatching { PermissionDiagnostics.record(this, permission, stage, outcome, "source_app_access",
            extra = details + mapOf("installedAppListIncluded" to false, "glucoseValueIncluded" to false)) }
    }

    private fun listCard(build: LinearLayout.() -> Unit): View = MaterialCardView(this).apply {
        radius = dp(18).toFloat()
        cardElevation = 0f
        strokeWidth = dp(1)
        strokeColor = color(R.color.card_border)
        setCardBackgroundColor(color(R.color.surface))
        layoutParams = LinearLayout.LayoutParams(-1, -2)
        addView(LinearLayout(this@SourceAppAccessSurface).apply {
            orientation = LinearLayout.VERTICAL
            build()
        })
    }

    private fun sourceRow(installed: SourceAppAccessPolicy.InstalledSource): View = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(76)
        setPadding(dp(16), dp(12), dp(12), dp(12))
        val source = installed.source
        addView(FrameLayout(this@SourceAppAccessSurface).apply {
            setBackgroundResource(R.drawable.bg_source_icon_unselected)
            addView(ImageView(this@SourceAppAccessSurface).apply {
                setImageResource(SourceLogoResources.forSource(source.id))
                scaleType = ImageView.ScaleType.FIT_CENTER
                outlineProvider = sourceIconOutline
                clipToOutline = true
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
        }, LinearLayout.LayoutParams(dp(40), dp(40)))
        addView(LinearLayout(this@SourceAppAccessSurface).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(source.name, 15f, true))
            if (!installed.installation.enabled) addView(label("已停用", 12f).apply {
                setTextColor(color(R.color.text_muted))
            })
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12); marginEnd = dp(8) })
        // A dispatched launch is not proof of permission. Keep the action neutral, even after a return.
        addView(action("打开") { openSource(installed) }.apply {
            contentDescription = "打开${source.name}"
            isEnabled = installed.installation.enabled
            alpha = if (isEnabled) 1f else 0.45f
        }, LinearLayout.LayoutParams(dp(64), dp(48)))
    }

    private fun settingRow(title: String, description: String?, button: String,
                           onClick: () -> Unit): View = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(72)
        setPadding(dp(16), dp(12), dp(12), dp(12))
        addView(LinearLayout(this@SourceAppAccessSurface).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(title, 14f, true))
            description?.let { addView(label(it, 12f).apply {
                setTextColor(color(R.color.text_muted))
                setPadding(0, dp(3), 0, 0)
            }) }
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        addView(headerAction(button, onClick).apply { contentDescription = "$title，$button" },
            LinearLayout.LayoutParams(dp(64), dp(48)))
    }

    private fun divider(): View = View(this).apply {
        setBackgroundColor(color(R.color.row_divider))
        layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply { marginStart = dp(16); marginEnd = dp(16) }
    }

    private fun emptyState(text: String): View = label(text, 14f).apply {
        gravity = Gravity.CENTER
        setTextColor(color(R.color.text_muted))
        setPadding(dp(20), dp(36), dp(20), dp(36))
    }

    private fun sectionTitle(text: String): TextView = label(text, 16f, true)

    private fun headerAction(title: String, onClick: () -> Unit): TextView = label(title, 14f, true).apply {
        gravity = Gravity.CENTER
        minHeight = dp(48)
        isClickable = true
        isFocusable = true
        setTextColor(color(R.color.green_ink))
        setOnClickListener { onClick() }
    }

    private fun action(title: String, onClick: () -> Unit): TextView = headerAction(title, onClick).apply {
        setBackgroundResource(R.drawable.bg_dialog_button_secondary)
    }

    private fun label(value: String, size: Float, bold: Boolean = false): TextView = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color(if (bold) R.color.text_primary else R.color.text_secondary))
        typeface = ResourcesCompat.getFont(this@SourceAppAccessSurface,
            if (bold) R.font.manrope_semibold else R.font.manrope_regular)
        setLineSpacing(dp(2).toFloat(), 1f)
    }
    private fun color(id: Int) = ContextCompat.getColor(this, id)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val PREFS = "source_app_access_preparation"
        private const val KEY_VISITED = "visited"
        fun hasVisited(context: Context): Boolean = runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_VISITED, false)
        }.getOrDefault(true) // A broken optional preference must not block startup or cause a prompt loop.
    }
}
