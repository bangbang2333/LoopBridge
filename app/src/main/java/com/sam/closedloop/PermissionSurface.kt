package com.sam.closedloop

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.card.MaterialCardView
import com.sam.closedloop.calendar.GlucoseCalendarWriter
import com.sam.closedloop.data.NotificationListenerHealthStore
import com.sam.closedloop.data.GlucoseSourceStore
import com.sam.closedloop.health.BridgeHealthEvaluator
import com.sam.closedloop.notification.AssistantNotificationManager
import com.sam.closedloop.notification.RuntimeService
import com.sam.closedloop.notification.BridgeRecoveryScheduler
import com.sam.closedloop.notification.ColorOsBackgroundSupport
import com.sam.closedloop.notification.SourceEventCore
import com.sam.closedloop.notification.GlucoseSourceChangedReceiver
import com.sam.closedloop.notification.NotificationPipelineService
import com.sam.closedloop.permission.AppPermissionState
import com.sam.closedloop.permission.PermissionDiagnostics

open class PermissionSurface : AppCompatActivity() {

    private var accessRedirected = false
    private lateinit var content: LinearLayout
    private val checkHandler = Handler(Looper.getMainLooper())
    private var checkingGlucose = false
    private var checkRunning = false
    private var checkCompleted = false
    private var detailSection: PermissionSection? = null
    private var checkStartedAt = 0L
    private var initialCheckHealth: BridgeHealthEvaluator.Snapshot? = null
    private var listenerHealthReceiverRegistered = false
    private var pendingSpecialPermission: String? = null
    private var pendingSpecialBeforeState: String? = null
    private val calendarPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val granted = GlucoseCalendarWriter.hasPermissions(this)
        PermissionDiagnostics.record(
            this,
            "CALENDAR",
            "request_result",
            if (granted) "GRANTED" else "NOT_GRANTED",
            "permission_screen",
            afterState = granted.toString()
        )
        if (::content.isInitialized) refresh()
    }
    private val listenerHealthReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == NotificationListenerHealthStore.ACTION_HEALTH_CHANGED &&
                ::content.isInitialized
            ) {
                refresh()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (redirectIfFormallyRestricted(this)) {
            accessRedirected = true
            return
        }
        detailSection = PermissionSection.entries.firstOrNull {
            it.name == intent.getStringExtra(EXTRA_PERMISSION_SECTION)
        }
        checkCompleted = savedInstanceState?.getBoolean("checkCompleted") ?: false
        pendingSpecialPermission = savedInstanceState?.getString("pendingSpecialPermission")
        pendingSpecialBeforeState = savedInstanceState?.getString("pendingSpecialBeforeState")
        setContentView(buildPage())
        refresh()
        if (detailSection == null && savedInstanceState == null &&
            intent.getBooleanExtra(EXTRA_AUTO_START_CHECK, false)
        ) {
            checkHandler.post { startCheck() }
        }
    }

    override fun onResume() {
        super.onResume()
        if (accessRedirected) return
        completePendingSpecialPermission()
        if (::content.isInitialized) {
            BridgeRecoveryScheduler.refreshRecoveryAlarm(this, "permission_screen_resume")
            refresh()
        }
    }

    override fun onStart() {
        super.onStart()
        if (accessRedirected) return
        if (!listenerHealthReceiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                listenerHealthReceiver,
                IntentFilter(NotificationListenerHealthStore.ACTION_HEALTH_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            listenerHealthReceiverRegistered = true
        }
    }

    override fun onStop() {
        if (listenerHealthReceiverRegistered) {
            unregisterReceiver(listenerHealthReceiver)
            listenerHealthReceiverRegistered = false
        }
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("checkCompleted", checkCompleted)
        outState.putString("pendingSpecialPermission", pendingSpecialPermission)
        outState.putString("pendingSpecialBeforeState", pendingSpecialBeforeState)
        super.onSaveInstanceState(outState)
    }

    private fun buildPage(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(ContextCompat.getColor(this@PermissionSurface, R.color.page_bg))
        ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        addView(LinearLayout(this@PermissionSurface).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(6))
            addView(TextView(this@PermissionSurface).apply {
                text = "返回"
                textSize = 15f
                setTextColor(ContextCompat.getColor(this@PermissionSurface, R.color.text_primary))
                gravity = Gravity.CENTER
                setOnClickListener { finish() }
            }, LinearLayout.LayoutParams(dp(56), dp(50)))
            addView(TextView(this@PermissionSurface).apply {
                text = detailSection?.title ?: "系统权限管理"
                textSize = 20f
                setTextColor(ContextCompat.getColor(this@PermissionSurface, R.color.text_primary))
                gravity = Gravity.CENTER
                typeface = ResourcesCompat.getFont(this@PermissionSurface, R.font.manrope_semibold)
            }, LinearLayout.LayoutParams(0, dp(50), 1f))
            addView(View(this@PermissionSurface), LinearLayout.LayoutParams(dp(56), dp(50)))
        })

        addView(ScrollView(this@PermissionSurface).apply {
            isVerticalScrollBarEnabled = false
            content = LinearLayout(this@PermissionSurface).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(8), dp(20), dp(28))
            }
            addView(content)
        }, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun refresh(items: List<PermissionItem> = permissionItems()) {
        content.removeAllViews()
        detailSection?.let { section ->
            renderPermissionDetails(section, items.filter { it.section == section })
            return
        }
        content.addView(primaryButton())
        if (checkCompleted) {
            // Recompute on every refresh: a past successful check must not mask a new problem.
            val outstanding = items.count { it.section.required && it.state != true }
            content.addView(label(if (outstanding == 0) "核心检查通过" else "$outstanding 项需要处理", 13f).apply {
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(this@PermissionSurface,
                    if (outstanding == 0) R.color.green_ink else R.color.warning_ink))
                setPadding(0, 0, 0, dp(16))
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            })
        }
        listOf(PermissionSection.READING, PermissionSection.BACKGROUND, PermissionSection.ALERTS).forEach { section ->
            content.addView(corePermissionEntry(section, items.filter { it.section == section }))
        }
        content.addView(sourceAppAccessEntry())
        content.addView(optionalPermissionsEntry())
    }

    private fun sourceAppAccessEntry(): View = navigationCard(
        title = "动态授权",
        icon = R.drawable.ic_radio_signal,
        status = "查看"
    ) {
        startActivity(Intent(this, SourceAppAccessActivity::class.java))
    }

    private fun optionalPermissionsEntry(): View = navigationCard(
        title = PermissionSection.OPTIONAL.title,
        icon = R.drawable.ic_settings,
        status = "按需设置"
    ) {
        openPermissionDetails(PermissionSection.OPTIONAL)
    }

    private fun openPermissionDetails(section: PermissionSection) {
        // A standard, non-exported activity instance gives every row the same back navigation.
        startActivity(Intent(this, SystemPermissionActivity::class.java)
            .putExtra(EXTRA_PERMISSION_SECTION, section.name))
    }

    private fun primaryButton(): View = LinearLayout(this).apply {
        gravity = Gravity.CENTER
        background = rounded(if (checkRunning) "#237B5D" else "#318563", 16)
        isClickable = !checkRunning
        isEnabled = !checkRunning
        setOnClickListener { startCheck() }
        if (checkRunning) {
            addView(ProgressBar(this@PermissionSurface).apply {
                isIndeterminate = true
                indeterminateDrawable.setTint(Color.WHITE)
            }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(9) })
        }
        addView(TextView(this@PermissionSurface).apply {
            text = if (checkRunning) {
                "正在检测…"
            } else {
                "一键检测"
            }
            textSize = 16f
            setTextColor(Color.WHITE)
            typeface = ResourcesCompat.getFont(this@PermissionSurface, R.font.manrope_semibold)
        })
    }.also {
        it.layoutParams = LinearLayout.LayoutParams(-1, dp(54)).apply {
            topMargin = dp(6); bottomMargin = dp(16)
        }
    }

    private fun startCheck() {
        if (checkRunning) return
        checkCompleted = false
        checkRunning = true
        checkStartedAt = SystemClock.elapsedRealtime()
        initialCheckHealth = BridgeHealthEvaluator.evaluate(this)
        BridgeRecoveryScheduler.refreshRecoveryAlarm(this, "one_tap_check")
        val initialHealth = initialCheckHealth ?: return
        checkingGlucose = !initialHealth.healthy
        if (initialHealth.listenerAccessEnabled) {
            RuntimeService.start(this, "one_tap_check")
            if (!initialHealth.listenerHealthy) {
                RuntimeService.requestImmediateRecovery(this, "one_tap_check_unresponsive")
            }
            sendBroadcast(
                Intent(this, GlucoseSourceChangedReceiver::class.java)
                    .putExtra(
                        SourceEventCore.EXTRA_REASON,
                        SourceEventCore.REASON_HEALTH_CHECK
                    )
            )
        }
        refresh()
        checkNext()
    }

    private fun checkNext() {
        checkHandler.postDelayed({
            if (!checkRunning) return@postDelayed
            val elapsed = SystemClock.elapsedRealtime() - checkStartedAt
            val health = BridgeHealthEvaluator.evaluate(this)
            val initial = initialCheckHealth
            val items = permissionItems(health)
            checkingGlucose = !health.healthy
            val finished = PermissionCheckPolicy.shouldFinish(
                elapsedMillis = elapsed,
                listenerAccessEnabled = health.listenerAccessEnabled,
                listenerHealthy = health.listenerHealthy,
                initialSourceFresh = initial?.glucoseState == BridgeHealthEvaluator.GlucoseState.FRESH,
                currentSourceFresh = health.glucoseState == BridgeHealthEvaluator.GlucoseState.FRESH
            )
            if (finished) {
                finishCheck(health)
            } else {
                refresh(items)
                checkNext()
            }
        }, CHECK_POLL_MILLIS)
    }

    private fun finishCheck(health: BridgeHealthEvaluator.Snapshot) {
        checkingGlucose = false
        checkRunning = false
        checkCompleted = true
        initialCheckHealth = null
        refresh(permissionItems(health))
    }

    override fun onDestroy() {
        checkHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_AUTO_START_CHECK =
            "com.sam.closedloop.extra.AUTO_START_PERMISSION_CHECK"
        private const val EXTRA_PERMISSION_SECTION =
            "com.sam.closedloop.extra.PERMISSION_SECTION"
        private const val CHECK_POLL_MILLIS = 200L
    }

    private fun permissionItems(
        health: BridgeHealthEvaluator.Snapshot = BridgeHealthEvaluator.evaluate(this)
    ): List<PermissionItem> {
        val batteryIgnored = AppPermissionState.ignoringBatteryOptimizations(this)
        val exactWakeReady = BridgeRecoveryScheduler.canScheduleExactRecovery(this)
        val notificationsAllowed = AssistantNotificationManager.isEnabled(this)
        val floatingOverlayPermissionGranted = Settings.canDrawOverlays(this)
        val calendarPermissionGranted = GlucoseCalendarWriter.hasPermissions(this)
        return buildList {
            add(PermissionItem(
                "血糖读取",
                health.statusDescription,
                PermissionReadingPolicy.state(health),
                {
                    when (PermissionReadingPolicy.action(health)) {
                        PermissionReadingPolicy.Action.NOTIFICATION_ACCESS -> openNotificationSettings()
                        PermissionReadingPolicy.Action.LISTENER_RECOVERY ->
                            if (ColorOsBackgroundSupport.isAffectedDevice(this@PermissionSurface)) {
                                openBackgroundRunSettings()
                            } else {
                                openNotificationSettings()
                            }
                        PermissionReadingPolicy.Action.SOURCE_APP -> openSelectedSourceApp()
                    }
                },
                section = PermissionSection.READING
            ))
            add(PermissionItem(
                "电池优化",
                if (batteryIgnored) "已允许不受电池优化限制。" else "请将电池策略设为“不限制”。",
                batteryIgnored,
                { openBatteryOptimizationSettings() },
                section = PermissionSection.BACKGROUND
            ))
            add(PermissionItem(
                "闹钟和提醒",
                if (exactWakeReady) "已允许定时检查与恢复读取。" else "请允许定时检查与恢复读取。",
                exactWakeReady,
                { openExactAlarmSettings() },
                section = PermissionSection.BACKGROUND
            ))
            add(PermissionItem(
                "助手通知",
                if (notificationsAllowed) "已允许发送血糖和读取异常提醒。" else "通知未开启，可能无法及时看到报警和读取异常。",
                notificationsAllowed,
                { openAssistantNotificationSettings() },
                section = PermissionSection.ALERTS
            ))
            add(PermissionItem(
                "锁屏显示紧急报警",
                "严重低血糖时，在锁屏显示确认页面。",
                AppPermissionState.fullScreenIntentAllowed(this@PermissionSurface),
                { openFullScreenIntentSettings() },
                section = PermissionSection.ALERTS
            ))
            add(PermissionItem(
                "勿扰模式下响铃",
                "允许严重低血糖报警在勿扰模式下响铃。",
                AppPermissionState.notificationPolicyAccessGranted(this@PermissionSurface),
                { openNotificationPolicySettings() },
                section = PermissionSection.ALERTS
            ))
            if (Build.VERSION.SDK_INT >= 36) {
                add(PermissionItem(
                    "顶部实时状态",
                    "在顶部状态区域显示血糖或读取异常。",
                    AppPermissionState.promotedNotificationsAllowed(this@PermissionSurface),
                    { openPromotedNotificationSettings() },
                    section = PermissionSection.OPTIONAL
                ))
            }
            add(PermissionItem(
                "悬浮球权限",
                "跨应用查看血糖；是否显示仍以功能开关为准。",
                floatingOverlayPermissionGranted,
                { openFloatingOverlaySettings() },
                section = PermissionSection.OPTIONAL
            ))
            add(PermissionItem(
                "写入日历权限",
                "将血糖写入日历；是否写入仍以首页开关为准。",
                calendarPermissionGranted,
                { requestCalendarPermissions() },
                section = PermissionSection.OPTIONAL
            ))
        }
    }

    private fun corePermissionEntry(section: PermissionSection, items: List<PermissionItem>): View {
        val ready = PermissionSummaryPolicy.isReady(items.map { it.state })
        val outstanding = items.count { it.state != true }
        val checking = checkRunning && checkingGlucose && section == PermissionSection.READING
        return navigationCard(
            title = section.title,
            icon = section.icon,
            status = when {
                checking -> "检测中"
                ready -> "已就绪"
                outstanding > 0 -> "${outstanding}项待处理"
                else -> "待确认"
            },
            ready = if (checking) null else ready
        ) { openPermissionDetails(section) }
    }

    private fun renderPermissionDetails(section: PermissionSection, items: List<PermissionItem>) {
        items.forEach { item ->
            content.addView(navigationCard(
                title = item.title,
                icon = section.icon,
                status = item.statusLabel,
                ready = if (section.required || item.state == true) item.state else null,
                description = item.description.takeIf {
                    section == PermissionSection.READING || item.state != true
                }
            ) { item.onAction() })
        }
        if (section == PermissionSection.BACKGROUND) {
            content.addView(navigationCard(
                title = "自启动与省电",
                icon = R.drawable.ic_settings,
                status = "手动确认"
            ) { openAppDetails() })
        }
    }

    /** One visual and interaction contract: the entire row navigates, status never acts as a button. */
    private fun navigationCard(
        title: String,
        icon: Int,
        status: String,
        ready: Boolean? = null,
        description: String? = null,
        onClick: () -> Unit
    ): View = MaterialCardView(this).apply {
        radius = dp(18).toFloat()
        cardElevation = 0f
        setCardBackgroundColor(ContextCompat.getColor(this@PermissionSurface, R.color.surface))
        strokeColor = ContextCompat.getColor(this@PermissionSurface, R.color.card_border)
        strokeWidth = dp(1)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
        contentDescription = listOfNotNull(title, status, description).joinToString("，")
        isClickable = true
        isFocusable = true
        isEnabled = true
        addView(LinearLayout(this@PermissionSurface).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(72)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            // One accessibility focus and one click target, including the icon, text, state and arrow.
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(sectionIcon(icon))
            addView(LinearLayout(this@PermissionSurface).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(title, 16f, true))
                description?.takeIf { it.isNotBlank() }?.let {
                    addView(label(it, 12f).apply {
                        setTextColor(ContextCompat.getColor(this@PermissionSurface, R.color.text_muted))
                        setPadding(0, dp(5), 0, 0)
                    })
                }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12); marginEnd = dp(10) })
            addView(label(status, 12f).apply {
                setTextColor(ContextCompat.getColor(this@PermissionSurface, when (ready) {
                    true -> R.color.green_ink
                    false -> R.color.warning_ink
                    null -> R.color.text_muted
                }))
                maxLines = 1
                maxWidth = dp(88)
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            addView(chevron())
        })
        setOnClickListener { onClick() }
    }

    private fun sectionIcon(drawable: Int): View = ImageView(this).apply {
        setImageResource(drawable)
        setColorFilter(ContextCompat.getColor(this@PermissionSurface, R.color.green_ink))
        background = roundedResource(R.color.green_icon_bg, 12)
        setPadding(dp(9), dp(9), dp(9), dp(9))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
    }

    private fun chevron(): View = ImageView(this).apply {
        setImageResource(R.drawable.ic_chevron_right)
        setColorFilter(ContextCompat.getColor(this@PermissionSurface, R.color.text_muted))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(4) }
    }

    private fun label(value: String, size: Float, bold: Boolean = false): TextView = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(ContextCompat.getColor(this@PermissionSurface, R.color.text_primary))
        typeface = ResourcesCompat.getFont(this@PermissionSurface,
            if (bold) R.font.manrope_semibold else R.font.manrope_regular)
    }

    private fun roundedResource(colorId: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(ContextCompat.getColor(this@PermissionSurface, colorId))
        cornerRadius = dp(radiusDp).toFloat()
    }

    private fun openNotificationSettings() = open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    private fun openAssistantNotificationSettings() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            appNotificationSettingsIntent()
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName"))
        }
        open(intent)
    }
    private fun openPromotedNotificationSettings() {
        if (Build.VERSION.SDK_INT < 36) {
            openAssistantNotificationSettings()
            return
        }
        beginSpecialPermissionRequest(
            permission = "PROMOTED_NOTIFICATIONS",
            before = AppPermissionState.promotedNotificationsAllowed(this),
            intent = Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            },
            fallbackIntent = appNotificationSettingsIntent()
        )
    }
    private fun appNotificationSettingsIntent(): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        }
    private fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            openAppDetails()
            return
        }
        beginSpecialPermissionRequest(
            permission = "EXACT_ALARM",
            before = AppPermissionState.exactAlarmAllowed(this),
            intent =
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = android.net.Uri.parse("package:$packageName")
            }
        )
    }
    private fun openBatteryOptimizationSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            openAppDetails()
            return
        }
        beginSpecialPermissionRequest(
            permission = "BATTERY_OPTIMIZATION",
            before = AppPermissionState.ignoringBatteryOptimizations(this),
            intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = android.net.Uri.parse("package:$packageName")
            },
            // An already-granted request can immediately close; inspection must still open a page.
            grantedIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:$packageName"))
        )
    }
    private fun openFullScreenIntentSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            openAppDetails()
            return
        }
        beginSpecialPermissionRequest(
            permission = "FULL_SCREEN_INTENT",
            before = AppPermissionState.fullScreenIntentAllowed(this),
            intent = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                data = android.net.Uri.parse("package:$packageName")
            }
        )
    }
    private fun openNotificationPolicySettings() {
        beginSpecialPermissionRequest(
            permission = "NOTIFICATION_POLICY",
            before = AppPermissionState.notificationPolicyAccessGranted(this),
            intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
        )
    }
    private fun openFloatingOverlaySettings() {
        beginSpecialPermissionRequest(
            permission = "DRAW_OVERLAYS",
            before = Settings.canDrawOverlays(this),
            intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                data = android.net.Uri.parse("package:$packageName")
            }
        )
    }
    private fun requestCalendarPermissions() {
        val before = GlucoseCalendarWriter.hasPermissions(this)
        if (before) {
            openAppDetails()
            return
        }
        PermissionDiagnostics.record(
            this,
            "CALENDAR",
            "request_started",
            "STARTED",
            "permission_screen",
            beforeState = "false"
        )
        calendarPermissionLauncher.launch(
            arrayOf(
                Manifest.permission.READ_CALENDAR,
                Manifest.permission.WRITE_CALENDAR
            )
        )
    }
    private fun beginSpecialPermissionRequest(
        permission: String,
        before: Boolean,
        intent: Intent,
        fallbackIntent: Intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = android.net.Uri.parse("package:$packageName")
        },
        grantedIntent: Intent = intent
    ) {
        if (before) {
            PermissionDiagnostics.record(
                this,
                permission,
                "already_granted",
                "GRANTED",
                "permission_screen",
                beforeState = "true",
                afterState = "true"
            )
        }
        pendingSpecialPermission = permission
        pendingSpecialBeforeState = before.toString()
        PermissionDiagnostics.record(
            this,
            permission,
            if (before) "settings_view_started" else "request_started",
            "STARTED",
            "permission_screen",
            beforeState = before.toString()
        )
        val settingsIntent = if (before) grantedIntent else intent
        val directOpened = runCatching { startActivity(settingsIntent) }.isSuccess
        val fallbackOpened = !directOpened && runCatching { startActivity(fallbackIntent) }.isSuccess
        PermissionDiagnostics.record(
            this,
            permission,
            "settings_opened",
            if (directOpened || fallbackOpened) "OPENED" else "FAILED",
            "permission_screen",
            beforeState = before.toString(),
            extra = mapOf(
                "requestedAction" to settingsIntent.action,
                "directOpened" to directOpened,
                "fallbackOpened" to fallbackOpened
            )
        )
        if (!directOpened && !fallbackOpened) {
            pendingSpecialPermission = null
            pendingSpecialBeforeState = null
        }
    }
    private fun completePendingSpecialPermission() {
        val permission = pendingSpecialPermission ?: return
        pendingSpecialPermission = null
        val before = pendingSpecialBeforeState
        pendingSpecialBeforeState = null
        val after = when (permission) {
            "BATTERY_OPTIMIZATION" -> AppPermissionState.ignoringBatteryOptimizations(this)
            "EXACT_ALARM" -> AppPermissionState.exactAlarmAllowed(this)
            "FULL_SCREEN_INTENT" -> AppPermissionState.fullScreenIntentAllowed(this)
            "NOTIFICATION_POLICY" -> AppPermissionState.notificationPolicyAccessGranted(this)
            "PROMOTED_NOTIFICATIONS" -> AppPermissionState.promotedNotificationsAllowed(this)
            "DRAW_OVERLAYS" -> Settings.canDrawOverlays(this)
            else -> false
        }
        PermissionDiagnostics.record(
            this,
            permission,
            "return_checked",
            if (after) "GRANTED" else "NOT_GRANTED",
            "permission_screen",
            beforeState = before,
            afterState = after.toString()
        )
        if (permission == "EXACT_ALARM" && after) {
            BridgeRecoveryScheduler.refreshRecoveryAlarm(this, "permission_screen_exact_alarm_granted")
        }
    }
    private fun openSelectedSourceApp() {
        if (GlucoseSourceStore.selectedPackage(this).isBlank()) {
            Toast.makeText(this, "请先在闭环助手中选择动态来源", Toast.LENGTH_SHORT).show()
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            return
        }
        if (launchExternalPackage(GlucoseSourceStore.selectedPackage(this))) {
            RuntimeService.start(this, "permission_screen_opened_source_app")
            NotificationPipelineService.beginSourceAppRecoveryWindow(
                context = this,
                trigger = "permission_screen_opened_source_app"
            )
        } else {
            openAppDetails()
        }
    }
    private fun openBackgroundRunSettings() {
        if (ColorOsBackgroundSupport.isAffectedDevice(this) &&
            ColorOsBackgroundSupport.openAutoStartSettings(this)
        ) return
        openAppDetails()
    }
    private fun openAppDetails() = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")))
    private fun open(intent: Intent) { runCatching { startActivity(intent) }.onFailure { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName"))) } }
    private fun rounded(hex: String, radiusDp: Int) = GradientDrawable().apply { setColor(color(hex)); cornerRadius = dp(radiusDp).toFloat() }
    private fun color(hex: String) = Color.parseColor(hex)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private enum class PermissionSection(val title: String, val icon: Int, val required: Boolean = true) {
        READING("血糖读取", R.drawable.ic_radio_signal),
        BACKGROUND("后台保障", R.drawable.ic_shield_check),
        ALERTS("报警提醒", R.drawable.ic_permission_alarm),
        OPTIONAL("其他功能权限", R.drawable.ic_settings, false)
    }

    private data class PermissionItem(
        val title: String,
        val description: String,
        val state: Boolean?,
        val onAction: () -> Unit,
        val section: PermissionSection
    ) {
        val statusLabel: String
            get() = PermissionItemInteractionPolicy.statusLabel(
                state,
                optional = section == PermissionSection.OPTIONAL
            )
    }
}

internal object PermissionSummaryPolicy {
    fun isReady(states: List<Boolean?>): Boolean = states.isNotEmpty() && states.all { it == true }
}

internal object PermissionItemInteractionPolicy {
    fun statusLabel(state: Boolean?, optional: Boolean = false, manual: Boolean = false): String = when {
        manual -> "手动确认"
        state == true -> "已就绪"
        optional -> "按需开启"
        else -> "未就绪"
    }
}

internal object PermissionReadingPolicy {
    enum class Action { NOTIFICATION_ACCESS, LISTENER_RECOVERY, SOURCE_APP }

    fun state(health: BridgeHealthEvaluator.Snapshot): Boolean? = when {
        !health.sourceSelected || !health.listenerAccessEnabled -> false
        health.listenerState == BridgeHealthEvaluator.ListenerState.STARTING -> null
        !health.listenerHealthy -> false
        health.glucoseHealthy -> true
        health.glucoseState == BridgeHealthEvaluator.GlucoseState.WAITING ||
            health.glucoseState == BridgeHealthEvaluator.GlucoseState.SOURCE_WAITING -> null
        else -> false
    }

    fun action(health: BridgeHealthEvaluator.Snapshot): Action = when {
        !health.sourceSelected -> Action.SOURCE_APP
        !health.listenerAccessEnabled -> Action.NOTIFICATION_ACCESS
        !health.listenerHealthy -> Action.LISTENER_RECOVERY
        else -> Action.SOURCE_APP
    }
}

internal object PermissionCheckPolicy {
    private const val QUICK_RESULT_MILLIS = 350L
    private const val RECOVERY_UI_WAIT_MILLIS = 2_000L
    private const val CHECK_TIMEOUT_MILLIS = 3_000L

    fun shouldFinish(
        elapsedMillis: Long,
        listenerAccessEnabled: Boolean,
        listenerHealthy: Boolean,
        initialSourceFresh: Boolean,
        currentSourceFresh: Boolean
    ): Boolean {
        if (elapsedMillis >= CHECK_TIMEOUT_MILLIS) return true
        if (elapsedMillis < QUICK_RESULT_MILLIS) return false
        if (!listenerAccessEnabled) return true
        val listenerSettled = listenerHealthy || elapsedMillis >= RECOVERY_UI_WAIT_MILLIS
        val sourceSettled = initialSourceFresh || currentSourceFresh ||
            elapsedMillis >= RECOVERY_UI_WAIT_MILLIS
        return listenerSettled && sourceSettled
    }
}
