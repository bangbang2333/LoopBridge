package com.sam.closedloop

import android.animation.ValueAnimator
import android.app.Dialog
import android.app.PendingIntent
import android.media.RingtoneManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Build
import android.provider.Settings
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Outline
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewTreeObserver
import android.view.ViewOutlineProvider
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.LinearLayout
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.TimePicker
import android.widget.EditText
import android.widget.Toast
import android.text.InputType
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.sam.closedloop.aaps.AapsBroadcastSender
import com.sam.closedloop.calendar.GlucoseCalendarWriter
import com.sam.closedloop.calendar.GlucoseCalendarPermissionPromptPolicy
import com.sam.closedloop.data.BridgeEventStore
import com.sam.closedloop.data.BUILT_IN_HIGH_ALERT_SOUND_TITLE
import com.sam.closedloop.data.BUILT_IN_LOW_ALERT_SOUND_TITLE
import com.sam.closedloop.data.GlucoseCorrectionStore
import com.sam.closedloop.data.GlucoseHistoryStore
import com.sam.closedloop.data.GlucoseAlertConfig
import com.sam.closedloop.data.GlucoseAlertStore
import com.sam.closedloop.data.GlucoseAlertZone
import com.sam.closedloop.data.GlucoseMeasurement
import com.sam.closedloop.data.GlucoseReading
import com.sam.closedloop.data.GlucoseSourceStore
import com.sam.closedloop.data.GlucoseTargetRange
import com.sam.closedloop.data.TrendUserEventStore
import com.sam.closedloop.data.NotificationListenerHealthStore
import com.sam.closedloop.data.PrivacyConsentStore
import com.sam.closedloop.data.UserProfile
import com.sam.closedloop.data.UserPreferencesStore
import com.sam.closedloop.data.isMeaningfulSoundTitle
import com.sam.closedloop.databinding.ActivityMainBinding
import com.sam.closedloop.databinding.ItemSourceRowBinding
import com.sam.closedloop.ui.PickerThemeStyler
import com.sam.closedloop.ui.SourceLogoResources
import com.sam.closedloop.health.BridgeHealthEvaluator
import com.sam.closedloop.health.BridgePromptPolicy
import com.sam.closedloop.health.BridgeRecoveryUiPolicy
import com.sam.closedloop.inventory.InventoryVisibilityPreference
import com.sam.closedloop.inventory.InventoryPageController
import com.sam.closedloop.album.AlbumVisibilityPreference
import com.sam.closedloop.album.AlbumPageController
import com.sam.closedloop.ui.home.BackgroundContrastAnalyzer
import com.sam.closedloop.ui.home.AdaptiveChromePalettePolicy
import com.sam.closedloop.ui.home.GlucoseContrastFamily
import com.sam.closedloop.ui.home.PhotoContrastProfile
import com.sam.closedloop.ui.home.PhotoContrastPalette
import com.sam.closedloop.ui.home.TrendTimelineWindowPolicy
import com.sam.closedloop.ui.home.TrendSummaryPolicy
import com.sam.closedloop.ui.home.PhotoContrastStyle
import com.sam.closedloop.ui.home.PhotoTextOutlinePolicy
import com.sam.closedloop.notification.GlucoseNotificationListenerService
import com.sam.closedloop.notification.NotificationPipelineService
import com.sam.closedloop.notification.GlucoseAlertManager
import com.sam.closedloop.notification.GlucoseAlarmPlayer
import com.sam.closedloop.notification.GlucoseAlarmRecordingSession
import com.sam.closedloop.notification.GlucoseNotificationStore
import com.sam.closedloop.notification.AssistantNotificationManager
import com.sam.closedloop.notification.HealthTaskCore
import com.sam.closedloop.notification.AssistantPersistentStatusNotification
import com.sam.closedloop.notification.BridgeRecoveryScheduler
import com.sam.closedloop.notification.RuntimeService
import com.sam.closedloop.notification.SourceEventCore
import com.sam.closedloop.notification.GlucoseSourceChangedReceiver
import com.sam.closedloop.notification.ListenerRecoveryCoordinator
import com.sam.closedloop.notification.ParsedGlucoseValidator
import com.sam.closedloop.notification.isNotificationListenerEnabled
import com.sam.closedloop.overlay.FloatingGlucoseOverlayStore
import com.sam.closedloop.overlay.FloatingOverlayFaceCrop
import com.sam.closedloop.permission.AppPermissionState
import com.sam.closedloop.permission.PermissionDiagnostics
import com.sam.closedloop.sync.RuntimeDiagnosticsStore
import com.sam.closedloop.ui.IconCropView
import com.sam.closedloop.ui.BackgroundTransparency
import com.sam.closedloop.ui.PortraitFocusAnalyzer
import com.sam.closedloop.ui.ThemePreferenceStore
import com.sam.closedloop.ui.model.TrendRange
import com.sam.closedloop.ui.onboarding.OnboardingInstallPolicy
import com.sam.closedloop.widget.GlucoseWidgetUpdater
import com.sam.closedloop.widget.GlucoseWidgetBackgroundStore
import com.sam.closedloop.widget.GlucoseWidgetConfigurationActivity
import com.sam.closedloop.widget.GlucoseWidgetKind
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Calendar
import java.util.Locale
import java.io.File
import java.io.FileOutputStream
import android.Manifest
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.MediaStore
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.math.hypot

open class PrimarySurface : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private val preferences by lazy { getSharedPreferences(PREFERENCES, MODE_PRIVATE) }
    private var activePage = Page.HOME

    private var inventoryVisibilityEnabled = true
    private var updatingInventoryVisibilitySwitch = false
    private var inventoryPageController: InventoryPageController? = null
    private var albumVisibilityEnabled = true
    private var updatingAlbumVisibilitySwitch = false
    private var albumPageController: AlbumPageController? = null
    private data class CachedPreviewBitmap(
        val lastModified: Long,
        val size: Long,
        val bitmap: Bitmap
    )
    private val previewBitmapCache = mutableMapOf<String, CachedPreviewBitmap>()
    private var widgetPreviewSignature: String? = null
    private var widgetPreviewBitmap: Bitmap? = null
    private var chartLoadJob: Job? = null
    private var chartLoadGeneration = 0L
    private var lastPeriodicSelectedSourceSignature: String? = null
    private val sourceAppIconOutlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            val radius = view.width.coerceAtMost(view.height) * 0.24f
            outline.setRoundRect(0, 0, view.width, view.height, radius)
        }
    }
    private var loadedHomeBackgroundSignature: String? = null
    private var homePhotoAccentColor = Color.parseColor("#72C6A6")
    private var homePhotoOutlineColor = Color.parseColor("#15231D")
    private var homeBottomChromePalette = AdaptiveChromePalettePolicy.darkFallback()
    private var homeStatusChromePalette = AdaptiveChromePalettePolicy.darkFallback()
    private var homePhotoContrastProfile: PhotoContrastProfile? = null
    private var localizedPhotoStylePreDrawScheduled = false
    private var currentRange = TrendRange.H6
    private var sourcesExpanded = true
    private var updatingBroadcastSwitch = false
    private var updatingCalendarWritingSwitch = false
    private var updatingFloatingOverlaySwitch = false
    private var updatingFollowSystemThemeSwitch = false
    private var pendingFloatingOverlayPermissionRequest = false
    private var pendingImageTarget = PersonalImageTarget.T0
    private var pendingSpecialAccessAction: OnboardingAction? = null
    private var pendingSpecialAccessBeforeState: String? = null
    private var pendingPersonalizationGuideStep: Int? = null
    private var privacyConsentDialogShowing = false
    private var foregroundBridgeRefreshRequested = false
    private var onboardingDialog: Dialog? = null
    private var manualOnboardingRequested = false
    private var onboardingStep = 0
    private var notificationAccessDialog: Dialog? = null
    private var notificationRecoveryDialog: Dialog? = null
    private var notificationRecoveryShowingSuccess = false
    private var notificationRecoveryAutoDismissAt = 0L
    private var activityResumed = false
    private var glucoseAlertAnimator: ValueAnimator? = null
    private var glucoseAlertAnimationZone: GlucoseAlertZone? = null
    private var pendingGlucoseAlertSoundResult: ((String?, String?) -> Unit)? = null
    private var pendingGlucoseAlarmRecordingAction: (() -> Unit)? = null
    private var pendingGlucoseAlarmRecordingZone: GlucoseAlertZone? = null
    private var glucoseAlarmRecordingDialog: Dialog? = null
    private var activeGlucoseAlarmRecordingSession: GlucoseAlarmRecordingSession? = null
    private var activeGlucoseAlarmRecordingZone: GlucoseAlertZone? = null
    private val glucoseAlertAnimationStopRunnable = Runnable {
        if (!isFinishing && activityResumed) renderGlucose()
    }
    private var listenerHealthMonitoringStartedAt = System.currentTimeMillis()
    private val foregroundRefreshHandler = Handler(Looper.getMainLooper())
    private val notificationRecoveryHandler = Handler(Looper.getMainLooper())
    private val notificationRecoveryAutoDismissRunnable = object : Runnable {
        override fun run() {
            val dialog = notificationRecoveryDialog?.takeIf { it.isShowing }
            if (!activityResumed || dialog == null || !notificationRecoveryShowingSuccess) {
                dismissNotificationRecoveryDialog()
                return
            }
            val remainingMillis = notificationRecoveryAutoDismissAt - System.currentTimeMillis()
            if (remainingMillis <= 0L) {
                dismissNotificationRecoveryDialog()
                return
            }
            val remainingSeconds = ((remainingMillis + 999L) / 1_000L).coerceAtLeast(1L)
            dialog.findViewById<TextView>(R.id.notificationRecoveryOpenSettingsButton).text =
                getString(R.string.notification_recovery_auto_close, remainingSeconds)
            notificationRecoveryHandler.postDelayed(this, 250L)
        }
    }
    private var notificationRecoveryAttempts = 0
    private val notificationRecoveryRunnable = object : Runnable {
        override fun run() {
            if (!activityResumed || isFinishing ||
                !PrivacyConsentStore.isAccepted(this@PrimarySurface)
            ) return
            if (!isNotificationListenerEnabled(this@PrimarySurface)) {
                dismissNotificationRecoveryDialog()
                showNotificationAccessRequiredIfNeeded()
                return
            }
            val health = currentBridgeHealth()
            if (BridgePromptPolicy.shouldResolveDisplayedModal(health)) {
                listenerHealthMonitoringStartedAt = 0L
                updateNotificationRecoveryDialogRecovered()
                renderSources()
                return
            }
            renderSources()
            val now = System.currentTimeMillis()
            if (listenerHealthMonitoringStartedAt <= 0L) {
                listenerHealthMonitoringStartedAt = now
                notificationRecoveryAttempts = 0
                notificationRecoveryHandler.postDelayed(
                    this,
                    NOTIFICATION_RECOVERY_INITIAL_DELAY_MILLIS
                )
                return
            }
            val monitoringDuration = (now - listenerHealthMonitoringStartedAt).coerceAtLeast(0L)
            if (monitoringDuration < NOTIFICATION_RECOVERY_INITIAL_DELAY_MILLIS) {
                notificationRecoveryHandler.postDelayed(
                    this,
                    NOTIFICATION_RECOVERY_INITIAL_DELAY_MILLIS - monitoringDuration
                )
                return
            }
            // The foreground repair budget is deliberately short: once three seconds have
            // elapsed, give the user a clear path forward while background retries continue.
            showNotificationListenerRecoveryIfNeeded(health)
            if (notificationRecoveryAttempts < MAX_NOTIFICATION_RECOVERY_ATTEMPTS) {
                notificationRecoveryAttempts++
                if (listenerNeedsRepairAction(health)) {
                    requestNotificationListenerRebind()
                } else {
                    RuntimeService.requestForegroundRefresh(
                        this@PrimarySurface, "foreground_source_recovery"
                    )
                }
                notificationRecoveryHandler.postDelayed(this, NOTIFICATION_RECOVERY_RETRY_MILLIS)
            } else {
                showNotificationListenerRecoveryIfNeeded(health)
            }
        }
    }
    private val foregroundRefreshRunnable = object : Runnable {
        override fun run() {
            if (!isFinishing && activityResumed) {
                // Glucose/source broadcasts perform full event-driven rendering. This timer is
                // only a clock tick for states whose text changes as time passes.
                renderCorrectionStatus()
                renderSelectedSourceStatus()
                monitorForegroundBridgeHealth()
                foregroundRefreshHandler.postDelayed(this, FOREGROUND_REFRESH_MILLIS)
            }
        }
    }
    private val pickVisualMediaLauncher = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(::handlePickedImage)
    }

    private val openDocumentLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(::handlePickedImage)
    }

    private val floatingOverlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        completeFloatingOverlayPermissionRequest()
    }

    private val assistantNotificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        renderAll()
        renderFirstRunOnboarding()
    }

    private val calendarPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (GlucoseCalendarWriter.hasPermissions(this)) {
            enableCalendarWriting()
        } else {
            GlucoseCalendarWriter.setEnabled(this, false)
            setCalendarWritingSwitchChecked(false)
            Toast.makeText(this, "需要允许日历权限，才能写入血糖", Toast.LENGTH_LONG).show()
        }
    }

    private val mediaPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val access = AppPermissionState.mediaAccess(this)
        PermissionDiagnostics.record(
            context = this,
            permission = "FULL_IMAGE_ACCESS",
            stage = "request_result",
            outcome = access.name,
            source = "personal_image_${pendingImageTarget.name.lowercase(Locale.US)}",
            afterState = access.name
        )
        if (AppPermissionState.canOpenMediaPicker(access)) {
            launchImagePicker()
        } else {
            Toast.makeText(this, "未允许相册访问，无法选择图片", Toast.LENGTH_SHORT).show()
        }
    }

    private val glucoseAlertSoundPickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = pendingGlucoseAlertSoundResult
        pendingGlucoseAlertSoundResult = null
        if (result.resultCode != android.app.Activity.RESULT_OK) return@registerForActivityResult
        @Suppress("DEPRECATION")
        val ringtoneUri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        val uri = result.data?.data ?: ringtoneUri
        val returnedTitle = result.data
            ?.getStringExtra(RingtoneManager.EXTRA_RINGTONE_TITLE)
            ?.trim()
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
        callback?.invoke(uri?.toString(), returnedTitle)
    }

    private val glucoseAlarmRecordingPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val zone = pendingGlucoseAlarmRecordingZone
        val action = pendingGlucoseAlarmRecordingAction
        pendingGlucoseAlarmRecordingZone = null
        pendingGlucoseAlarmRecordingAction = null
        recordGlucoseAlarmRecording(
            stage = "permission_result",
            outcome = if (granted) "GRANTED" else "DENIED",
            summary = if (granted) "麦克风权限已允许" else "麦克风权限未允许",
            zone = zone
        )
        if (granted) {
            action?.invoke()
        } else {
            Toast.makeText(this, "未获得麦克风权限，无法录音", Toast.LENGTH_LONG).show()
        }
    }

    private val glucoseReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                NotificationPipelineService.ACTION_GLUCOSE_UPDATED,
                NotificationPipelineService.ACTION_SOURCE_HEALTH_CHANGED -> runOnUiThread {
                    renderAll()
                    if (activityResumed) monitorForegroundBridgeHealth()
                }
                NotificationListenerHealthStore.ACTION_HEALTH_CHANGED -> runOnUiThread {
                    if (!activityResumed) return@runOnUiThread
                    monitorForegroundBridgeHealth()
                    renderSources()
                }
                GlucoseAlertManager.ACTION_ALERT_STATE_CHANGED -> runOnUiThread {
                    renderGlucose()
                    showCriticalLowAlarmIfActive()
                }
            }
        }
    }

    private val shortcutPinnedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == ACTION_SHORTCUT_PINNED) {
                runOnUiThread { markAppIconShortcutAdded() }
            }
        }
    }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        RuntimeDiagnosticsStore.recordStartupStage(this, "MAIN_ACTIVITY_ON_CREATE_ENTER")
        consumeSetupGuideRequest(intent)
        removeLegacyWatchdogNotification()
        window.statusBarColor = ContextCompat.getColor(this, R.color.page_bg)
        window.navigationBarColor = ContextCompat.getColor(this, R.color.page_bg)
        binding = ActivityMainBinding.inflate(layoutInflater)
        RuntimeDiagnosticsStore.recordStartupStage(this, "MAIN_ACTIVITY_LAYOUT_INFLATED")
        currentRange = savedInstanceState?.getString(STATE_TREND_RANGE)
            ?.let { runCatching { TrendRange.valueOf(it) }.getOrNull() }
            ?: TrendRange.H6
        sourcesExpanded = savedInstanceState?.getBoolean(STATE_SOURCES_EXPANDED, sourcesExpanded)
            ?: sourcesExpanded
        inventoryVisibilityEnabled = InventoryVisibilityPreference.isEnabled(this)
        binding.inventoryTab.visibility = if (inventoryVisibilityEnabled) View.VISIBLE else View.GONE
        albumVisibilityEnabled = AlbumVisibilityPreference.isEnabled(this)
        binding.albumTab.visibility = if (albumVisibilityEnabled) View.VISIBLE else View.GONE
        setContentView(binding.root)
        RuntimeDiagnosticsStore.recordStartupStage(this, "MAIN_ACTIVITY_CONTENT_ATTACHED")
        val privacyRequired = !PrivacyConsentStore.isAccepted(this)
        setMainContentVisible(!privacyRequired)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(0, bars.top, 0, bars.bottom)
            binding.bottomNavigation.visibility =
                if (binding.mainContentContainer.visibility == View.VISIBLE) {
                    View.VISIBLE
                } else {
                    View.GONE
                }
            insets
        }
        ViewCompat.requestApplyInsets(binding.root)

        setupNavigation()
        setupSourceRows()
        setupBroadcastSwitch()
        setupRangePills()
        setupChartInteraction()
        setupProfileEditing()
        startNotificationWatchdogIfAllowed()
        restoreLocalServices()
        val restoredPage = savedInstanceState?.getString(STATE_ACTIVE_PAGE)
            ?.let { runCatching { Page.valueOf(it) }.getOrNull() }
            ?.takeUnless { (it == Page.ALBUM && !albumVisibilityEnabled) || (it == Page.INVENTORY && !inventoryVisibilityEnabled) }
            ?: Page.HOME
        showPage(restoredPage)
        renderAll()
        RuntimeDiagnosticsStore.recordStartupStage(this, "MAIN_ACTIVITY_INITIAL_RENDER_COMPLETE")
        openLocalAppIfConsented()

        ContextCompat.registerReceiver(
            this, glucoseReceiver,
            IntentFilter().apply {
                addAction(NotificationPipelineService.ACTION_GLUCOSE_UPDATED)
                addAction(NotificationPipelineService.ACTION_SOURCE_HEALTH_CHANGED)
                addAction(NotificationListenerHealthStore.ACTION_HEALTH_CHANGED)
                addAction(GlucoseAlertManager.ACTION_ALERT_STATE_CHANGED)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        ContextCompat.registerReceiver(
            this, shortcutPinnedReceiver,
            IntentFilter(ACTION_SHORTCUT_PINNED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeSetupGuideRequest(intent)

    }

    private fun consumeSetupGuideRequest(intent: Intent?) {
        if (intent?.action != ACTION_SHOW_SETUP_GUIDE) return
        manualOnboardingRequested = true
        intent.action = Intent.ACTION_MAIN
    }

    private fun showCriticalLowAlarmIfActive() {
        if (!activityResumed || !GlucoseAlertManager.isCriticalLowAlarmActive(this)) return
        runCatching {
            startActivity(
                Intent(this, CriticalLowAlarmActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        }.onFailure { error ->
            BridgeEventStore.recordDetailedThrottled(
                context = this,
                category = "glucose_alert",
                throttleKey = "critical_low_activity_${error.javaClass.name}",
                stage = "critical_low_activity",
                outcome = "FAILED",
                summary = "严重低血糖警告页面无法打开",
                details = mapOf("errorClass" to error.javaClass.name),
                minIntervalMillis = 5 * 60_000L
            )
        }
    }

    private fun removeLegacyWatchdogNotification() {
        val manager = getSystemService(android.app.NotificationManager::class.java)
        manager.cancel(20_241)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.deleteNotificationChannel("glucose_listener_watchdog")
        }
    }

    override fun onDestroy() {
        stopGlucoseAlertAnimation()
        stopForegroundRefresh()
        chartLoadJob?.cancel()
        chartLoadJob = null
        notificationRecoveryHandler.removeCallbacks(notificationRecoveryRunnable)
        dismissNotificationRecoveryDialog()
        releaseInactiveImageBitmaps()
        unregisterReceiver(glucoseReceiver)
        runCatching { unregisterReceiver(shortcutPinnedReceiver) }
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_ACTIVE_PAGE, activePage.name)
        outState.putString(STATE_TREND_RANGE, currentRange.name)
        outState.putBoolean(STATE_SOURCES_EXPANDED, sourcesExpanded)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        RuntimeDiagnosticsStore.recordStartupStage(this, "MAIN_ACTIVITY_ON_RESUME_ENTER")
        refreshCalendarWritingSwitch()
        completePendingSpecialAccessRequest()
        setAlbumVisibilityEnabled(AlbumVisibilityPreference.isEnabled(this))
        setInventoryVisibilityEnabled(InventoryVisibilityPreference.isEnabled(this))
        requestInitialCalendarPermissionIfNeeded()
        showCriticalLowAlarmIfActive()
        GlucoseAlertManager.acknowledgeFromForeground(this)
        RuntimeDiagnosticsStore.recordForeground(this)
        if (privacyConsentDialogShowing) {
            RuntimeDiagnosticsStore.recordStartupStage(this, "MAIN_ACTIVITY_RESUMED_PRIVACY_DIALOG")
            return
        }
        if (!PrivacyConsentStore.isAccepted(this)) {
            RuntimeDiagnosticsStore.recordStartupStage(this, "MAIN_ACTIVITY_RESUMED_PRIVACY_REQUIRED")
            return
        }
        if (isFirstRunOnboardingRequired()) {
            showFirstRunOnboarding()
            RuntimeDiagnosticsStore.recordStartupStage(this, "MAIN_ACTIVITY_RESUMED_ONBOARDING")
            return
        }
        if (pendingFloatingOverlayPermissionRequest) {
            completeFloatingOverlayPermissionRequest()
        }
        if (onboardingDialog?.isShowing == true) {
            renderFirstRunOnboarding()
            RuntimeDiagnosticsStore.recordStartupStage(this, "MAIN_ACTIVITY_RESUMED_ONBOARDING_DIALOG")
            return
        }
        requestForegroundBridgeRefreshIfNeeded()
        if (isNotificationListenerEnabled(this)) {
            dismissNotificationAccessDialog()
            setMainContentVisible(true)
            startNotificationWatchdogIfAllowed()
            if (currentBridgeHealth().listenerHealthy) {
                // A live listener does not need rebinding merely because the user opened the
                // app. Keeping the persisted heartbeat avoids a false "等待通知监听" flash.
                listenerHealthMonitoringStartedAt = 0L
                updateNotificationRecoveryDialogRecovered()
            } else {
                requestNotificationListenerRebind()
                startNotificationRecoveryCheck()
                binding.root.postDelayed({
                    if (!isFinishing && isNotificationListenerEnabled(this) &&
                        !currentBridgeHealth().listenerHealthy
                    ) {
                        requestNotificationListenerRebind()
                    }
                }, LISTENER_REBIND_RETRY_MILLIS)
            }
        } else {
            setMainContentVisible(false)
            showNotificationAccessRequiredIfNeeded()
        }
        startForegroundRefresh()
        renderAll()
        monitorForegroundBridgeHealth()
        RuntimeDiagnosticsStore.recordStartupStage(this, "MAIN_ACTIVITY_RESUMED")
    }

    override fun onPause() {
        activityResumed = false
        foregroundBridgeRefreshRequested = false
        if (glucoseAlarmRecordingDialog?.isShowing == true) {
            glucoseAlarmRecordingDialog?.dismiss()
        } else {
            activeGlucoseAlarmRecordingSession?.cancel()
            activeGlucoseAlarmRecordingSession = null
            activeGlucoseAlarmRecordingZone = null
        }
        glucoseAlarmRecordingDialog = null
        pendingGlucoseAlarmRecordingAction = null
        pendingGlucoseAlarmRecordingZone = null
        stopGlucoseAlertAnimation()
        RuntimeDiagnosticsStore.recordBackground(this)
        stopForegroundRefresh()
        notificationRecoveryHandler.removeCallbacks(notificationRecoveryRunnable)
        // A repair result belongs only to the foreground session that initiated it. If the user
        // leaves, background recovery stays silent and no historical success dialog is retained.
        dismissNotificationRecoveryDialog()
        super.onPause()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Preserve the sampled artwork for instant reopen under normal conditions. Only drop
        // it when Android has explicitly declared the process memory-constrained.
        if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        ) {
            releaseInactiveImageBitmaps()
        }
    }

    private fun startForegroundRefresh() {
        foregroundRefreshHandler.removeCallbacks(foregroundRefreshRunnable)
        // onResume() already performs a complete render, so the first clock tick can wait.
        foregroundRefreshHandler.postDelayed(foregroundRefreshRunnable, FOREGROUND_REFRESH_MILLIS)
    }

    private fun stopForegroundRefresh() {
        foregroundRefreshHandler.removeCallbacks(foregroundRefreshRunnable)
    }

    private fun specialAccessState(action: OnboardingAction): Boolean = when (action) {
        OnboardingAction.BATTERY_OPTIMIZATION ->
            AppPermissionState.ignoringBatteryOptimizations(this)
        OnboardingAction.EXACT_ALARM -> AppPermissionState.exactAlarmAllowed(this)
        else -> true
    }

    private fun specialAccessPermission(action: OnboardingAction): String = when (action) {
        OnboardingAction.BATTERY_OPTIMIZATION -> "BATTERY_OPTIMIZATION"
        OnboardingAction.EXACT_ALARM -> "EXACT_ALARM"
        else -> action.name
    }

    private fun requestOnboardingSpecialAccess(action: OnboardingAction) {
        val before = specialAccessState(action)
        val permission = specialAccessPermission(action)
        if (before) {
            PermissionDiagnostics.record(
                this,
                permission,
                "already_granted",
                "GRANTED",
                "first_run_onboarding",
                beforeState = "true",
                afterState = "true"
            )
            renderFirstRunOnboarding()
            return
        }
        pendingSpecialAccessAction = action
        pendingSpecialAccessBeforeState = "false"
        PermissionDiagnostics.record(
            this,
            permission,
            "request_started",
            "STARTED",
            "first_run_onboarding",
            beforeState = "false"
        )
        val intent = when (action) {
            OnboardingAction.BATTERY_OPTIMIZATION -> Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:$packageName")
            )
            OnboardingAction.EXACT_ALARM -> Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.parse("package:$packageName")
            )
            else -> return
        }
        val directOpened = runCatching { startActivity(intent) }.isSuccess
        val fallbackOpened = !directOpened && runCatching {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$packageName")
            })
        }.isSuccess
        val opened = directOpened || fallbackOpened
        PermissionDiagnostics.record(
            this,
            permission,
            "settings_opened",
            if (opened) "OPENED" else "FAILED",
            "first_run_onboarding",
            beforeState = "false",
            extra = mapOf(
                "requestedAction" to intent.action,
                "directOpened" to directOpened,
                "fallbackOpened" to fallbackOpened
            )
        )
        if (!opened) {
            pendingSpecialAccessAction = null
            pendingSpecialAccessBeforeState = null
            Toast.makeText(this, "无法打开系统设置，请稍后重试", Toast.LENGTH_SHORT).show()
        }
    }

    private fun completePendingSpecialAccessRequest() {
        val action = pendingSpecialAccessAction ?: return
        pendingSpecialAccessAction = null
        val before = pendingSpecialAccessBeforeState
        pendingSpecialAccessBeforeState = null
        val granted = specialAccessState(action)
        PermissionDiagnostics.record(
            this,
            specialAccessPermission(action),
            "return_checked",
            if (granted) "GRANTED" else "NOT_GRANTED",
            "first_run_onboarding",
            beforeState = before,
            afterState = granted.toString()
        )
        if (action == OnboardingAction.EXACT_ALARM && granted) {
            BridgeRecoveryScheduler.refreshRecoveryAlarm(this, "onboarding_exact_alarm_granted")
        }
        if (onboardingDialog?.isShowing == true) renderFirstRunOnboarding()
    }

    private fun dismissNotificationAccessDialog() {
        notificationAccessDialog?.dismiss()
        notificationAccessDialog = null
    }

    private fun dismissNotificationRecoveryDialog() {
        notificationRecoveryHandler.removeCallbacks(notificationRecoveryAutoDismissRunnable)
        notificationRecoveryDialog?.dismiss()
        notificationRecoveryDialog = null
        notificationRecoveryShowingSuccess = false
        notificationRecoveryAutoDismissAt = 0L
    }

    private fun startNotificationRecoveryCheck() {
        notificationRecoveryHandler.removeCallbacks(notificationRecoveryRunnable)
        notificationRecoveryAttempts = 0
        if (listenerHealthMonitoringStartedAt <= 0L) {
            listenerHealthMonitoringStartedAt = System.currentTimeMillis()
        }
        notificationRecoveryHandler.postDelayed(
            notificationRecoveryRunnable,
            NOTIFICATION_RECOVERY_INITIAL_DELAY_MILLIS
        )
    }

    private fun healthRequiresPrompt(health: BridgeHealthEvaluator.Snapshot): Boolean =
        BridgePromptPolicy.shouldShowModal(health)

    private fun listenerNeedsRepairAction(health: BridgeHealthEvaluator.Snapshot): Boolean =
        health.listenerState != BridgeHealthEvaluator.ListenerState.HEALTHY

    private fun monitorForegroundBridgeHealth() {
        if (!activityResumed || isFinishing || !PrivacyConsentStore.isAccepted(this)) return
        val health = currentBridgeHealth()
        if (BridgePromptPolicy.shouldResolveDisplayedModal(health)) {
            listenerHealthMonitoringStartedAt = 0L
            updateNotificationRecoveryDialogRecovered()
            if (!health.healthy) {
                BridgeEventStore.recordDetailedThrottled(
                    this,
                    category = "bridge_health",
                    throttleKey = "foreground_prompt_suppressed_${health.listenerState}_${health.glucoseState}",
                    stage = "foreground_prompt",
                    outcome = "SUPPRESSED",
                    summary = "当前状态无需打断用户，继续后台观察",
                    details = health.diagnosticValues() + mapOf(
                        "activityResumed" to activityResumed,
                        "policy" to "modal_only_for_listener_failure_or_interrupted_glucose"
                    ),
                    minIntervalMillis = 5 * 60_000L
                )
            }
            return
        }
        if (!health.listenerAccessEnabled) {
            dismissNotificationRecoveryDialog()
            showNotificationAccessRequiredIfNeeded()
            return
        }
        if (notificationRecoveryShowingSuccess) {
            BridgeEventStore.recordDetailed(
                this,
                category = "bridge_health",
                stage = "foreground_prompt",
                outcome = "RECOVERY_REVOKED",
                summary = "恢复提示期间状态再次异常，立即撤销恢复提示并重新复核",
                details = health.diagnosticValues() + mapOf(
                    "activityResumed" to activityResumed
                )
            )
            dismissNotificationRecoveryDialog()
        }
        if (listenerHealthMonitoringStartedAt <= 0L) {
            listenerHealthMonitoringStartedAt = System.currentTimeMillis()
            if (listenerNeedsRepairAction(health)) {
                requestNotificationListenerRebind()
            } else {
                RuntimeService.requestForegroundRefresh(this, "foreground_problem_detected")
            }
            startNotificationRecoveryCheck()
        }
    }

    private fun showNotificationListenerRecoveryIfNeeded(health: BridgeHealthEvaluator.Snapshot) {
        if (!activityResumed) return
        if (!healthRequiresPrompt(health)) return
        if (notificationRecoveryDialog?.isShowing == true) return
        if (!isNotificationListenerEnabled(this)) return
        BridgeEventStore.recordDetailedThrottled(
            this,
            category = "bridge_health",
            throttleKey = "recovery_prompt",
            stage = "foreground_prompt",
            outcome = "DISPLAYED",
            summary = "前台异常持续未恢复，提示用户修复",
            details = health.diagnosticValues() + mapOf(
                "activityResumed" to activityResumed,
                "monitoringStartedAt" to listenerHealthMonitoringStartedAt,
                "monitoringDurationMillis" to (System.currentTimeMillis() -
                    listenerHealthMonitoringStartedAt).coerceAtLeast(0L)
            ),
            minIntervalMillis = 60_000L
        )
        notificationRecoveryDialog = Dialog(this).apply {
            setContentView(R.layout.dialog_notification_listener_recovery)
            setCancelable(false)
            val recoveryAction = BridgeRecoveryUiPolicy.action(health)
            findViewById<TextView>(R.id.notificationRecoveryReason).text =
                BridgeRecoveryUiPolicy.statusSummary(health)
            findViewById<TextView>(R.id.notificationRecoverySummary).text =
                buildNotificationRecoveryReason(health)
            findViewById<TextView>(R.id.notificationRecoverySteps).text =
                buildNotificationRecoverySteps(health)
            findViewById<TextView>(R.id.notificationRecoveryLaterButton).setOnClickListener {
                dismissNotificationRecoveryDialog()
            }
            findViewById<TextView>(R.id.notificationRecoveryOpenSettingsButton).apply {
                text = BridgeRecoveryUiPolicy.actionLabel(recoveryAction)
                setOnClickListener {
                    dismissNotificationRecoveryDialog()
                    performBridgeRecoveryAction(recoveryAction)
                }
            }
            showStyled()
        }
    }

    private fun updateNotificationRecoveryDialogRecovered() {
        if (!activityResumed) {
            dismissNotificationRecoveryDialog()
            return
        }
        val dialog = notificationRecoveryDialog?.takeIf { it.isShowing } ?: return
        if (notificationRecoveryShowingSuccess) return
        notificationRecoveryShowingSuccess = true
        notificationRecoveryAutoDismissAt =
            System.currentTimeMillis() + RECOVERY_SUCCESS_AUTO_DISMISS_MILLIS
        BridgeEventStore.recordDetailed(
            this,
            category = "bridge_health",
            stage = "foreground_prompt",
            outcome = "RECOVERED",
            summary = "前台异常提示已原地切换为恢复提示并自动关闭",
            details = currentBridgeHealth().diagnosticValues() + mapOf(
                "activityResumed" to activityResumed,
                "autoDismissMillis" to RECOVERY_SUCCESS_AUTO_DISMISS_MILLIS,
                "reusedExistingDialog" to true
            )
        )
        val compactPadding = (18 * resources.displayMetrics.density).toInt()
        dialog.findViewById<LinearLayout>(R.id.notificationRecoveryContainer).setPadding(
            compactPadding,
            compactPadding,
            compactPadding,
            compactPadding
        )
        dialog.findViewById<TextView>(R.id.notificationRecoveryReason).text = "血糖读取已恢复"
        dialog.findViewById<TextView>(R.id.notificationRecoverySummary).apply {
            text = "助手已恢复接收血糖数据"
            val params = layoutParams as LinearLayout.LayoutParams
            params.topMargin = (6 * resources.displayMetrics.density).toInt()
            layoutParams = params
        }
        dialog.findViewById<TextView>(R.id.notificationRecoverySteps).visibility = View.GONE
        dialog.findViewById<TextView>(R.id.notificationRecoveryLaterButton).visibility = View.GONE
        dialog.findViewById<LinearLayout>(R.id.notificationRecoveryActions).apply {
            val params = layoutParams as LinearLayout.LayoutParams
            params.height = (40 * resources.displayMetrics.density).toInt()
            params.topMargin = (12 * resources.displayMetrics.density).toInt()
            layoutParams = params
        }
        dialog.findViewById<TextView>(R.id.notificationRecoveryOpenSettingsButton).apply {
            setBackgroundResource(R.drawable.bg_dialog_button_secondary)
            setTextColor(ContextCompat.getColor(this@PrimarySurface, R.color.green_ink))
            textSize = 13f
            setOnClickListener {
                dismissNotificationRecoveryDialog()
            }
        }
        dialog.window?.apply {
            val horizontalMargin = (88 * resources.displayMetrics.density).toInt()
            setLayout(
                resources.displayMetrics.widthPixels - horizontalMargin,
                WindowManager.LayoutParams.WRAP_CONTENT
            )
            attributes = attributes.apply { dimAmount = 0.18f }
        }
        notificationRecoveryHandler.post(notificationRecoveryAutoDismissRunnable)
    }

    private fun showNotificationAccessRequiredIfNeeded() {
        if (!PrivacyConsentStore.isAccepted(this)) return
        if (isNotificationListenerEnabled(this)) {
            dismissNotificationAccessDialog()
            setMainContentVisible(true)
            return
        }
        setMainContentVisible(false)
        if (notificationAccessDialog?.isShowing == true) return

        notificationAccessDialog = Dialog(this).apply {
            setContentView(R.layout.dialog_notification_access)
            setCancelable(false)
            findViewById<TextView>(R.id.notificationAccessExitButton).setOnClickListener {
                dismiss()
                notificationAccessDialog = null
                finishAffinity()
            }
            findViewById<TextView>(R.id.notificationAccessOpenSettingsButton).setOnClickListener {
                openNotificationListenerSettings()
            }
            showStyled()
        }
    }

    private fun requestNotificationListenerRebind() {
        // A pending incident may have an overdue step after deep idle. Forward the signal to
        // its owner so it can join/resume that incident rather than silently returning here.
        RuntimeService.requestForegroundRefresh(this, "app_foreground_listener_check")
    }

    private fun requestForegroundBridgeRefreshIfNeeded() {
        if (!activityResumed || foregroundBridgeRefreshRequested ||
            !PrivacyConsentStore.isAccepted(this) ||
            !isNotificationListenerEnabled(this)
        ) return
        foregroundBridgeRefreshRequested =
            RuntimeService.requestForegroundRefresh(this, "app_foreground_source_refresh")
    }

    private fun openNotificationListenerSettings() {
        val component = ComponentName(this, GlucoseNotificationListenerService::class.java)
        val detailIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).apply {
                // ColorOS/Settings expects the flattened component name as a String.
                putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    component.flattenToString()
                )
            }
        } else {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        }
        runCatching { startActivity(detailIntent) }
            .onFailure { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
    }

    private fun openSelectedGlucoseSource() {
        val source = selectedSource()
        if (!GlucoseSourceStore.isSupportedId(source.id)) {
            showPage(Page.SETTINGS)
            Toast.makeText(this, "请先选择动态来源", Toast.LENGTH_SHORT).show()
            return
        }
        if (launchExternalPackage(sourcePackageFor(source))) {
            // Opening the source app commonly causes its foreground notification to be redrawn
            // in stages. Keep a short, bounded bridge-side observation window alive while this
            // activity moves to the background so a newly rendered glucose is picked up without
            // waiting for the user to return to LoopBridge.
            RuntimeService.start(this, "user_opened_source_app")
            NotificationPipelineService.beginSourceAppRecoveryWindow(
                context = this,
                trigger = "user_opened_source_app"
            )
        } else {
            Toast.makeText(this, "未找到${source.name}，请确认已经安装", Toast.LENGTH_LONG).show()
        }
    }

    private fun startNotificationWatchdogIfAllowed() {
        if (!isNotificationListenerEnabled(this)) return
        HealthTaskCore.scheduleInitialCheck(this)
    }

    private fun renderAll() {
        renderGlucose()
        renderSources()
    }

    private fun renderGlucose() {
        try {
            renderGlucoseUnsafe()
        } catch (error: Exception) {
            recordUiSectionFailure("render_glucose", error)
            runCatching {
                binding.glucoseValueText.text = "--.-"
                binding.glucoseTimeText.text = "界面暂不可用"
                binding.trendWindowSummaryText.apply {
                    text = "部分界面读取失败，请查看常驻通知"
                    visibility = View.VISIBLE
                }
            }
        }
    }

    private fun renderGlucoseUnsafe() {
        val latest = GlucoseNotificationStore.getLatestRealtime(this)
        val source = selectedSource()
        val glucose = latest?.let(GlucoseMeasurement::valueMmolL)
        val glucoseText = glucose?.let(::formatGlucose)
        val range = UserPreferencesStore.targetRange(this)
        val contrastFamily = glucoseContrastFamily(glucose, range)
        val theme = glucoseTheme(glucose, range)
        val profile = UserPreferencesStore.profile(this)
        val hasHomeBackground = hasHomeBackground(profile)
        updateHomeBackground(profile.glucoseBackgroundPath)
        updateAdaptiveChrome(activePage == Page.HOME && hasHomeBackground)
        val photoPalette = activePhotoContrastPalette()
        val contrastStyle = homePhotoContrastProfile?.styleFor(contrastFamily, photoPalette)
            ?: PhotoContrastStyle(theme.ink, Color.parseColor("#15231D"), 0.0)
        val calibrationContrastStyle = homePhotoContrastProfile
            ?.styleFor(GlucoseContrastFamily.HIGH, photoPalette)
            ?: contrastStyle
        val neutralContentColor = theme.ink
        val accentContentColor = if (hasHomeBackground) contrastStyle.foreground else theme.ink
        homePhotoAccentColor = accentContentColor
        homePhotoOutlineColor = contrastStyle.outline

        binding.sourceNameText.apply {
            text = source.name
            setTextColor(if (hasHomeBackground) accentContentColor else neutralContentColor)
        }
        binding.trendWindowSummaryText.setTextColor(
            if (hasHomeBackground) accentContentColor else neutralContentColor
        )
        binding.homeTitleText.apply {
            setTextColor(ContextCompat.getColor(this@PrimarySurface, R.color.text_secondary))
            setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        }
        binding.glucoseValueText.apply {
            text = glucoseText ?: "--.-"
            setTextColor(accentContentColor)
        }
        binding.glucoseTimeText.apply {
            text = latest?.glucoseTimeText ?: "--:--"
            setTextColor(if (hasHomeBackground) accentContentColor else neutralContentColor)
        }
        binding.unitText.setTextColor(accentContentColor)
        binding.glucoseCorrectionSummaryText.apply {
            if (latest?.correctionApplied == true) {
                text = "校准 ${formatSignedOffset(latest.correctionOffsetMmolL)}"
                visibility = View.VISIBLE
                updateCorrectionSummaryStyle(
                    hasHomeBackground = hasHomeBackground,
                    photoStyle = calibrationContrastStyle.takeIf { hasHomeBackground }
                )
            } else {
                visibility = View.GONE
            }
        }
        renderCorrectionStatus()
        updateTrendArrow(latest?.arrowText, accentContentColor)
        binding.decorCircle.visibility = if (hasHomeBackground) View.GONE else View.VISIBLE
        updateSummaryGradient(theme, hasHomeBackground)
        updateGlucoseCardBackground(hasHomeBackground)
        updateHomeOverlayControls(hasHomeBackground)
        updatePhotoTextContrast(hasHomeBackground, homePhotoOutlineColor)
        updateTrendReadability(hasHomeBackground, accentContentColor, homePhotoOutlineColor)
        if (hasHomeBackground) {
            applyLocalizedPhotoStylesBeforeDraw(contrastFamily, latest?.arrowText, theme.ink)
        }
        updateChart()
        setBroadcastSwitchChecked(AapsBroadcastSender.isEnabled(this))

        binding.profileNicknameText.text = profile.name
        binding.thresholdRangeText.text = "${formatGlucose(range.lowMmolL)} — ${formatGlucose(range.highMmolL)}"
        val alertConfig = GlucoseAlertStore.config(this)
        val alertState = GlucoseAlertStore.state(this)
        binding.glucoseAlertStatusText.apply {
            text = if (!alertConfig.enabled && alertConfig.dataLossAlertEnabled) {
                "断联报警已开启"
            } else if (!alertConfig.enabled) {
                "普通报警关闭"
            } else if (alertConfig.dataLossAlertEnabled) {
                "已开启"
            } else if (!alertConfig.forceAlarmSound &&
                !GlucoseAlarmPlayer.isSoundAllowed(this@PrimarySurface)
            ) {
                "普通报警无声"
            } else if (GlucoseAlertManager.alarmVolumePercent(this@PrimarySurface) == 0) {
                "闹钟音量为0"
            } else {
                "已开启"
            }
            setTextColor(
                ContextCompat.getColor(
                    this@PrimarySurface,
                    R.color.green_primary
                )
            )
        }
        val ordinaryWarningActive = alertConfig.enabled &&
            alertState.zone != GlucoseAlertZone.NORMAL &&
            alertState.warningAnimationUntil > System.currentTimeMillis()
        renderGlucoseAlertAnimation(
            alertState.zone.takeIf { ordinaryWarningActive },
            alertState.warningAnimationUntil
        )
        renderProfileAvatar(profile)
        renderFloatingOverlaySettings()
        renderPersonalizationPreviews(profile)
    }

    private fun renderCorrectionStatus() {
        val source = selectedSource()
        val correctionConfig = GlucoseCorrectionStore.configFor(
            this,
            sourcePackageFor(source)
        )
        val correctionEnabled = correctionConfig.isEnabled()
        val (statusText, statusColor) = when {
            correctionEnabled ->
                "已启用 · ${formatSignedOffset(correctionConfig.offsetMmolL)}" to
                    R.color.glucose_high_ink
            else -> "未启用" to R.color.text_muted_alt
        }
        binding.glucoseCorrectionStatusText.apply {
            if (text.toString() != statusText) text = statusText
            val resolvedColor = ContextCompat.getColor(this@PrimarySurface, statusColor)
            if (currentTextColor != resolvedColor) setTextColor(resolvedColor)
        }
    }


    private fun renderGlucoseAlertAnimation(zone: GlucoseAlertZone?, animationUntil: Long) {
        if (!activityResumed || zone == null || zone == GlucoseAlertZone.NORMAL) {
            stopGlucoseAlertAnimation()
            return
        }
        if (glucoseAlertAnimator?.isRunning != true || glucoseAlertAnimationZone != zone) {
            stopGlucoseAlertAnimation()
            glucoseAlertAnimationZone = zone
            val warningColor = if (zone == GlucoseAlertZone.LOW) {
                Color.parseColor("#E66069")
            } else {
                Color.parseColor("#DE9C31")
            }
            val baseStroke = if (hasHomeBackground()) {
                Color.TRANSPARENT
            } else {
                Color.parseColor("#DCE9E3")
            }
            val density = resources.displayMetrics.density
            glucoseAlertAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 650L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener { animation ->
                    val progress = animation.animatedValue as Float
                    binding.glucoseCard.strokeColor = ColorUtils.blendARGB(
                        baseStroke,
                        warningColor,
                        0.55f + progress * 0.45f
                    )
                    binding.glucoseCard.strokeWidth = ((2f + progress * 3f) * density).toInt()
                    val scale = 1f + progress * 0.008f
                    binding.glucoseSummaryArea.scaleX = scale
                    binding.glucoseSummaryArea.scaleY = scale
                }
                start()
            }
        }
        foregroundRefreshHandler.removeCallbacks(glucoseAlertAnimationStopRunnable)
        foregroundRefreshHandler.postDelayed(
            glucoseAlertAnimationStopRunnable,
            (animationUntil - System.currentTimeMillis()).coerceAtLeast(1L)
        )
    }

    private fun stopGlucoseAlertAnimation() {
        foregroundRefreshHandler.removeCallbacks(glucoseAlertAnimationStopRunnable)
        glucoseAlertAnimator?.cancel()
        glucoseAlertAnimator = null
        glucoseAlertAnimationZone = null
        if (!::binding.isInitialized) return
        binding.glucoseSummaryArea.scaleX = 1f
        binding.glucoseSummaryArea.scaleY = 1f
        binding.glucoseCard.strokeWidth = resources.displayMetrics.density.toInt().coerceAtLeast(1)
        updateGlucoseCardBackground(hasHomeBackground())
    }

    private fun formatMinutesOfDay(minutes: Int): String = String.format(
        java.util.Locale.getDefault(),
        "%02d:%02d",
        minutes.coerceIn(0, 1439) / 60,
        minutes.coerceIn(0, 1439) % 60
    )

    private fun updateTrendArrow(arrowText: String?, inkColor: Int) {
        val drawable = when (arrowText) {
            "→", "Flat" -> R.drawable.ic_arrow_right
            "↗", "FortyFiveUp" -> R.drawable.ic_arrow_up_right
            "↑", "SingleUp" -> R.drawable.ic_arrow_up
            "↘", "FortyFiveDown" -> R.drawable.ic_arrow_down_right
            "↓", "SingleDown" -> R.drawable.ic_arrow_down
            else -> null
        }
        if (drawable != null) {
            binding.trendArrow.apply {
                setImageResource(drawable)
                setColorFilter(inkColor)
                visibility = View.VISIBLE
            }
        } else {
            binding.trendArrow.visibility = View.GONE
        }
    }

    private fun updateSummaryGradient(theme: GlucoseTheme, hasHomeBackground: Boolean) {
        val startColor = if (hasHomeBackground) Color.TRANSPARENT else theme.wash
        val endColor = if (hasHomeBackground) {
            Color.TRANSPARENT
        } else {
            ContextCompat.getColor(this, R.color.home_gradient_end)
        }
        val gradient = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(startColor, endColor)
        )
        gradient.cornerRadius = 28f * resources.displayMetrics.density
        binding.glucoseSummaryArea.background = gradient
    }

    private fun updateGlucoseCardBackground(hasHomeBackground: Boolean) {
        binding.glucoseSummaryDivider.visibility = if (hasHomeBackground) View.GONE else View.VISIBLE
        binding.glucoseCard.setCardBackgroundColor(
            if (hasHomeBackground) Color.TRANSPARENT else ContextCompat.getColor(this, R.color.surface)
        )
        binding.glucoseCard.cardElevation = if (hasHomeBackground) 0f else 6f * resources.displayMetrics.density
        binding.glucoseCard.strokeColor = if (hasHomeBackground) {
            Color.TRANSPARENT
        } else {
            ContextCompat.getColor(this, R.color.home_card_border)
        }
        binding.glucoseCard.strokeWidth = if (hasHomeBackground) {
            0
        } else {
            resources.displayMetrics.density.toInt().coerceAtLeast(1)
        }
    }

    private fun applyLocalizedPhotoStylesBeforeDraw(
        family: GlucoseContrastFamily,
        arrowText: String?,
        defaultInk: Int
    ) {
        if (isHomePhotoLayoutReady()) {
            applyLocalizedPhotoStyles(family, arrowText, defaultInk)
            return
        }
        if (localizedPhotoStylePreDrawScheduled) return
        localizedPhotoStylePreDrawScheduled = true
        binding.glucoseCard.viewTreeObserver.addOnPreDrawListener(
            object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    val observer = binding.glucoseCard.viewTreeObserver
                    if (observer.isAlive) observer.removeOnPreDrawListener(this)
                    localizedPhotoStylePreDrawScheduled = false
                    if (!isFinishing && isHomePhotoLayoutReady() && hasHomeBackground()) {
                        applyLocalizedPhotoStyles(family, arrowText, defaultInk)
                    }
                    return true
                }
            }
        )
    }

    private fun isHomePhotoLayoutReady(): Boolean =
        activePage == Page.HOME &&
            binding.homePage.isShown &&
            binding.homeBackgroundImage.isShown &&
            binding.glucoseCard.isLaidOut &&
            binding.homeBackgroundImage.isLaidOut &&
            binding.glucoseCard.width > 0 &&
            binding.homeBackgroundImage.width > 0

    private fun hasHomeBackground(profile: UserProfile = UserPreferencesStore.profile(this)): Boolean =
        profile.glucoseBackgroundPath.isNotBlank() && File(profile.glucoseBackgroundPath).isFile

    private fun selectedRangePillBackground(hasHomeBackground: Boolean): Int = R.drawable.bg_range_pill_selected

    private fun applyRangePillStyles(
        selected: TrendRange = currentRange,
        hasHomeBackground: Boolean = hasHomeBackground()
    ) {
        val pills = mapOf(
            binding.range1h to TrendRange.H1,
            binding.range3h to TrendRange.H3,
            binding.range6h to TrendRange.H6,
            binding.range12h to TrendRange.H12,
            binding.range24h to TrendRange.H24
        )
        pills.forEach { (pill, range) ->
            val isSelected = range == selected
            pill.background = if (hasHomeBackground) {
                null
            } else {
                ContextCompat.getDrawable(
                    this, if (isSelected) selectedRangePillBackground(false) else R.drawable.bg_range_pill
                )
            }
            pill.setTextColor(
                if (hasHomeBackground) {
                    homePhotoAccentColor
                } else {
                    ContextCompat.getColor(this, if (isSelected) R.color.green_ink else R.color.text_muted_alt)
                }
            )
            pill.typeface = ResourcesCompat.getFont(
                this,
                if (isSelected) R.font.dm_mono_medium else R.font.dm_mono_regular
            )
            pill.alpha = if (hasHomeBackground && !isSelected) 0.62f else 1f
        }
    }

    private fun updateHomeOverlayControls(hasHomeBackground: Boolean) {
        binding.glucoseTimeText.background = if (hasHomeBackground) {
            null
        } else {
            ContextCompat.getDrawable(this, R.drawable.bg_time_capsule)
        }
        binding.rangePills.background = if (hasHomeBackground) {
            null
        } else {
            ContextCompat.getDrawable(this, R.drawable.bg_range_pills)
        }
        applyRangePillStyles(currentRange, hasHomeBackground)
    }

    private fun updatePhotoTextContrast(hasHomeBackground: Boolean, outlineColor: Int) {
        val density = resources.displayMetrics.density
        listOf(
            binding.homeTitleText to 1.15f,
            binding.sourceNameText to 1.0f,
            binding.trendWindowSummaryText to 0.85f,
            binding.glucoseValueText to 1.9f,
            binding.glucoseTimeText to 0.9f,
            binding.unitText to 1.0f,
            binding.trendTitleText to 1.0f
        ).forEach { (view, radiusDp) ->
            if (hasHomeBackground) {
                view.setShadowLayer(
                    minOf(radiusDp, 0.35f) * density,
                    0f,
                    0f,
                    withAlpha(outlineColor, 112)
                )
            } else {
                view.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
            }
        }
        binding.trendArrow.background = if (hasHomeBackground) {
            roundedOverlay(withAlpha(outlineColor, 78), 18f)
        } else {
            null
        }
        val arrowPadding = if (hasHomeBackground) (4f * density).toInt() else 0
        binding.trendArrow.setPadding(arrowPadding, arrowPadding, arrowPadding, arrowPadding)
    }

    private fun updateTrendReadability(hasHomeBackground: Boolean, accentColor: Int, outlineColor: Int) {
        binding.trendSection.background = null
        binding.trendChartFrame.layoutParams = binding.trendChartFrame.layoutParams.apply {
            height = dp(if (hasHomeBackground) PHOTO_TREND_CHART_HEIGHT_DP else DEFAULT_TREND_CHART_HEIGHT_DP)
        }
        binding.trendSummaryGrid.visibility = if (hasHomeBackground) View.GONE else View.VISIBLE
        binding.trendWindowSummaryText.visibility = if (hasHomeBackground) View.INVISIBLE else View.GONE
        binding.trendTitleText.setTextColor(
            if (hasHomeBackground) accentColor else ContextCompat.getColor(this, R.color.text_secondary)
        )
        val applyBackgroundAwareChartStyle = {
            binding.chartAxis.setPhotoBackgroundStyle(
                hasHomeBackground,
                accentColor,
                outlineColor,
                if (hasHomeBackground) homeBackgroundBoundsIn(binding.chartAxis) else null
            )
            binding.trendChart.setPhotoBackgroundStyle(
                hasHomeBackground,
                accentColor,
                outlineColor,
                if (hasHomeBackground) homeBackgroundBoundsIn(binding.trendChart) else null
            )
        }
        applyBackgroundAwareChartStyle()
        binding.chartAxis.post(applyBackgroundAwareChartStyle)
    }

    private fun homeBackgroundBoundsIn(target: View): RectF? {
        val drawable = binding.homeBackgroundImage.drawable ?: return null
        if (binding.homeBackgroundImage.width <= 0 || binding.homeBackgroundImage.height <= 0 ||
            drawable.intrinsicWidth <= 0 || drawable.intrinsicHeight <= 0
        ) return null
        val bounds = RectF(0f, 0f, drawable.intrinsicWidth.toFloat(), drawable.intrinsicHeight.toFloat())
        binding.homeBackgroundImage.imageMatrix.mapRect(bounds)
        val imageLocation = IntArray(2)
        val targetLocation = IntArray(2)
        binding.homeBackgroundImage.getLocationOnScreen(imageLocation)
        target.getLocationOnScreen(targetLocation)
        bounds.offset(
            (imageLocation[0] - targetLocation[0]).toFloat(),
            (imageLocation[1] - targetLocation[1]).toFloat()
        )
        return bounds
    }

    private fun normalizedBackgroundRegion(
        target: View,
        topFraction: Float = 0f,
        bottomFraction: Float = 1f
    ): RectF? {
        if (target.width <= 0 || target.height <= 0) return null
        val imageBounds = homeBackgroundBoundsIn(target) ?: return null
        val overlap = RectF(
            0f,
            target.height * topFraction.coerceIn(0f, 1f),
            target.width.toFloat(),
            target.height * bottomFraction.coerceIn(0f, 1f)
        )
        if (!overlap.intersect(imageBounds)) return null
        return RectF(
            ((overlap.left - imageBounds.left) / imageBounds.width()).coerceIn(0f, 1f),
            ((overlap.top - imageBounds.top) / imageBounds.height()).coerceIn(0f, 1f),
            ((overlap.right - imageBounds.left) / imageBounds.width()).coerceIn(0f, 1f),
            ((overlap.bottom - imageBounds.top) / imageBounds.height()).coerceIn(0f, 1f)
        )
    }

    private fun applyLocalizedPhotoStyles(
        family: GlucoseContrastFamily,
        arrowText: String?,
        defaultInk: Int
    ) {
        val profile = homePhotoContrastProfile ?: return
        if (!hasHomeBackground()) return
        val palette = activePhotoContrastPalette()
        val structuralFamily = if (palette == PhotoContrastPalette.LOCAL_POLARITY) {
            GlucoseContrastFamily.STRUCTURAL
        } else {
            family
        }
        val sourceRegion = normalizedBackgroundRegion(binding.sourceNameText)
        val summaryRegion = normalizedBackgroundRegion(binding.trendWindowSummaryText)
        val timeRegion = normalizedBackgroundRegion(binding.glucoseTimeText)
        val homeTitleRegion = normalizedBackgroundRegion(binding.homeTitleText)
        val homeTitleStyle = homeTitleRegion?.let {
            profile.styleFor(structuralFamily, listOf(it), palette)
        }
        val sourceStyle = sourceRegion?.let {
            profile.styleFor(structuralFamily, listOf(it), palette)
        }
        val summaryStyle = summaryRegion?.let {
            profile.styleFor(structuralFamily, listOf(it), palette)
        }
        val timeStyle = timeRegion?.let {
            profile.styleFor(structuralFamily, listOf(it), palette)
        }
        val valueRegions = listOfNotNull(
            normalizedBackgroundRegion(binding.glucoseValueText),
            normalizedBackgroundRegion(binding.unitText),
            normalizedBackgroundRegion(binding.trendArrow)
        )
        val valueStyle = valueRegions.takeIf { it.isNotEmpty() }
            ?.let { profile.styleFor(family, it, palette) }
        val plotBottomFraction = if (binding.trendChart.height > 0) {
            1f - 34f * resources.displayMetrics.density / binding.trendChart.height
        } else {
            0.88f
        }
        val plotRegion = normalizedBackgroundRegion(binding.trendChart, 0f, plotBottomFraction)
        val plotStyle = plotRegion?.let {
            profile.styleFor(structuralFamily, listOf(it), palette)
        }
        val bottomAxisRegion = normalizedBackgroundRegion(binding.chartAxis, 0.86f, 1f)
        val bottomAxisStyle = bottomAxisRegion?.let {
            profile.styleFor(structuralFamily, listOf(it), palette)
        }
        val titleRegion = normalizedBackgroundRegion(binding.trendTitleText)
        val titleStyle = titleRegion?.let {
            profile.styleFor(structuralFamily, listOf(it), palette)
        }
        val rangeRegion = normalizedBackgroundRegion(binding.rangePills)
        val rangeStyle = rangeRegion?.let {
            profile.styleFor(structuralFamily, listOf(it), palette)
        }
        val correctionRegion = normalizedBackgroundRegion(binding.glucoseCorrectionSummaryText)
        val correctionStyle = correctionRegion?.let {
            profile.styleFor(GlucoseContrastFamily.HIGH, listOf(it), palette)
        }

        applyPhotoOrDefaultTextStyle(
            binding.homeTitleText,
            homeTitleStyle,
            ContextCompat.getColor(this, R.color.text_secondary),
            1.15f
        )
        applyPhotoOrDefaultTextStyle(binding.sourceNameText, sourceStyle, defaultInk, 0.9f)
        applyPhotoOrDefaultTextStyle(
            binding.trendWindowSummaryText,
            summaryStyle,
            defaultInk,
            0.8f
        )
        applyPhotoOrDefaultTextStyle(binding.glucoseTimeText, timeStyle, defaultInk, 0.85f)
        applyPhotoOrDefaultTextStyle(binding.glucoseValueText, valueStyle, defaultInk, 1.8f)
        applyPhotoOrDefaultTextStyle(binding.unitText, valueStyle, defaultInk, 0.95f)
        applyPhotoOrDefaultTextStyle(
            binding.trendTitleText,
            titleStyle,
            ContextCompat.getColor(this, R.color.text_secondary),
            0.9f
        )
        if (binding.glucoseCorrectionSummaryText.visibility == View.VISIBLE) {
            updateCorrectionSummaryStyle(
                hasHomeBackground = true,
                photoStyle = correctionStyle
                    ?: profile.styleFor(GlucoseContrastFamily.HIGH, palette)
            )
        }
        val arrowColor = valueStyle?.foreground ?: defaultInk
        updateTrendArrow(arrowText, arrowColor)
        binding.trendArrow.background = valueStyle?.let {
            roundedOverlay(withAlpha(it.outline, 64), 18f)
        }
        val arrowPadding = if (valueStyle != null) (4f * resources.displayMetrics.density).toInt() else 0
        binding.trendArrow.setPadding(arrowPadding, arrowPadding, arrowPadding, arrowPadding)

        // A configured photo must stay visually unobstructed. Missing layout/region data is a
        // reason to defer localized contrast selection, never a reason to restore an opaque pill.
        binding.glucoseTimeText.background = null
        val chartStyle = plotStyle ?: profile.styleFor(structuralFamily, palette)
        val axisStyle = bottomAxisStyle ?: chartStyle
        homePhotoAccentColor = rangeStyle?.foreground ?: chartStyle.foreground
        homePhotoOutlineColor = rangeStyle?.outline ?: chartStyle.outline
        binding.rangePills.background = null
        applyRangePillStyles(currentRange, true)
        binding.chartAxis.setPhotoBackgroundStyle(
            true,
            chartStyle.foreground,
            chartStyle.outline,
            homeBackgroundBoundsIn(binding.chartAxis),
            axisStyle.foreground,
            axisStyle.outline
        )
        binding.trendChart.setPhotoBackgroundStyle(
            true,
            chartStyle.foreground,
            chartStyle.outline,
            homeBackgroundBoundsIn(binding.trendChart)
        )
    }

    private fun applyPhotoOrDefaultTextStyle(
        view: TextView,
        photoStyle: PhotoContrastStyle?,
        defaultColor: Int,
        radiusDp: Float
    ) {
        if (photoStyle != null) {
            applyLocalizedTextStyle(view, photoStyle, radiusDp)
        } else {
            view.setTextColor(defaultColor)
            view.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        }
    }

    private fun applyLocalizedTextStyle(view: TextView, style: PhotoContrastStyle, radiusDp: Float) {
        val density = resources.displayMetrics.density
        view.setTextColor(style.foreground)
        val outline = PhotoTextOutlinePolicy.resolve(style, radiusDp)
        if (outline.radiusDp <= 0f || outline.alpha <= 0) {
            view.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        } else {
            view.setShadowLayer(
                outline.radiusDp * density,
                0f,
                0f,
                withAlpha(style.outline, outline.alpha)
            )
        }
    }

    private fun updateCorrectionSummaryStyle(
        hasHomeBackground: Boolean,
        photoStyle: PhotoContrastStyle?
    ) {
        val density = resources.displayMetrics.density
        binding.glucoseCorrectionSummaryText.apply {
            if (hasHomeBackground) {
                // The correction state must stay readable without placing an opaque capsule over
                // the user's photo. Its exact on-photo region chooses the semantic foreground and
                // outline pair after layout; the global photo style is used only for the first draw.
                background = null
                val style = photoStyle ?: PhotoContrastStyle(
                    foreground = homePhotoAccentColor,
                    outline = homePhotoOutlineColor,
                    score = 0.0
                )
                applyLocalizedTextStyle(this, style, 1.15f)
                val horizontalPadding = (4f * density).roundToInt()
                val verticalPadding = (1f * density).roundToInt()
                setPadding(
                    horizontalPadding,
                    verticalPadding,
                    horizontalPadding,
                    verticalPadding
                )
            } else {
                background = ContextCompat.getDrawable(
                    this@PrimarySurface,
                    R.drawable.bg_correction_badge
                )
                setTextColor(ContextCompat.getColor(this@PrimarySurface, R.color.glucose_high_ink))
                setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
                setPadding(
                    (10f * density).roundToInt(),
                    (4f * density).roundToInt(),
                    (10f * density).roundToInt(),
                    (4f * density).roundToInt()
                )
            }
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int = Color.argb(
        alpha, Color.red(color), Color.green(color), Color.blue(color)
    )

    private fun glucoseContrastFamily(value: Double?, range: GlucoseTargetRange): GlucoseContrastFamily = when {
        value == null -> GlucoseContrastFamily.NORMAL
        value < range.lowMmolL -> GlucoseContrastFamily.LOW
        value <= range.highMmolL -> GlucoseContrastFamily.NORMAL
        value < range.highMmolL + 3.0 -> GlucoseContrastFamily.HIGH
        else -> GlucoseContrastFamily.VERY_HIGH
    }

    private fun glucoseTheme(value: Double?, range: GlucoseTargetRange): GlucoseTheme {
        val colors = when (glucoseContrastFamily(value, range)) {
            GlucoseContrastFamily.LOW -> Triple(
                R.color.glucose_low_base,
                R.color.glucose_low_wash,
                R.color.glucose_low_ink
            )
            GlucoseContrastFamily.HIGH -> Triple(
                R.color.glucose_high_base,
                R.color.glucose_high_wash,
                R.color.glucose_high_ink
            )
            GlucoseContrastFamily.VERY_HIGH -> Triple(
                R.color.glucose_critical_base,
                R.color.glucose_critical_wash,
                R.color.glucose_critical_ink
            )
            GlucoseContrastFamily.NORMAL,
            GlucoseContrastFamily.STRUCTURAL -> Triple(
                R.color.glucose_normal_base,
                R.color.glucose_normal_wash,
                R.color.glucose_normal_ink
            )
        }
        return GlucoseTheme(
            base = ContextCompat.getColor(this, colors.first),
            wash = ContextCompat.getColor(this, colors.second),
            ink = ContextCompat.getColor(this, colors.third)
        )
    }

    private fun activePhotoContrastPalette(): PhotoContrastPalette =
        if (LOCAL_POLARITY_CONTRAST_PREVIEW_ENABLED) {
            PhotoContrastPalette.LOCAL_POLARITY
        } else {
            PhotoContrastPalette.LEGACY
        }

    private fun roundedOverlay(color: Int, radiusDp: Float): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusDp * resources.displayMetrics.density
    }

    private fun updateAdaptiveChrome(usePhotoGlass: Boolean) {
        val pageBackground = ContextCompat.getColor(this, R.color.page_bg)
        val nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val isNight = nightMode == Configuration.UI_MODE_NIGHT_YES
        val activeColor: Int
        val inactiveColor: Int
        val navigationSurface: Int
        val statusSurface: Int

        if (usePhotoGlass) {
            activeColor = homeBottomChromePalette.activeColor
            inactiveColor = homeBottomChromePalette.inactiveColor
            navigationSurface = homeBottomChromePalette.surfaceColor
            statusSurface = homeStatusChromePalette.surfaceColor
        } else {
            activeColor = ContextCompat.getColor(this, R.color.green_primary)
            inactiveColor = ContextCompat.getColor(this, R.color.text_muted_alt)
            navigationSurface = when (activePage) {
                else -> ContextCompat.getColor(this, R.color.bottom_navigation_bg)
            }
            statusSurface = pageBackground
        }

        binding.bottomNavigation.setBackgroundColor(navigationSurface)
        window.statusBarColor = statusSurface
        binding.root.setBackgroundColor(statusSurface)
        binding.bottomNavigation.elevation = 0f
        window.navigationBarColor = if (usePhotoGlass) navigationSurface else pageBackground
        WindowInsetsControllerCompat(window, binding.root).apply {
            isAppearanceLightStatusBars = if (usePhotoGlass) {
                homeStatusChromePalette.useDarkSystemIcons
            } else {
                !isNight
            }
            isAppearanceLightNavigationBars = if (usePhotoGlass) {
                homeBottomChromePalette.useDarkSystemIcons
            } else {
                !isNight
            }
        }

        val homeSelected = activePage == Page.HOME
        applyBottomTabStyle(binding.inventoryTab, binding.inventoryTabIcon, binding.inventoryTabLabel, activePage == Page.INVENTORY, activeColor, inactiveColor)
        val albumSelected = activePage == Page.ALBUM
        applyBottomTabStyle(binding.albumTab, binding.albumTabIcon, binding.albumTabLabel, albumSelected, activeColor, inactiveColor)
        val settingsSelected = activePage == Page.SETTINGS || activePage == Page.PROFILE
        applyBottomTabStyle(binding.homeTab, binding.homeTabIcon, binding.homeTabLabel, homeSelected, activeColor, inactiveColor)
        applyBottomTabStyle(
            binding.settingsTab,
            binding.settingsTabIcon,
            binding.settingsTabLabel,
            settingsSelected,
            activeColor,
            inactiveColor
        )
    }

    private fun applyBottomTabStyle(
        tab: View,
        icon: ImageView,
        label: TextView,
        selected: Boolean,
        activeColor: Int,
        inactiveColor: Int
    ) {
        val tint = if (selected) activeColor else inactiveColor
        icon.setColorFilter(tint)
        label.setTextColor(tint)
        tab.background = null
        icon.background = if (selected) android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = 18f * resources.displayMetrics.density
            setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(activeColor, 24))
        } else null
    }

    private fun updateAdaptiveChromePalette(bitmap: Bitmap) {
        homeBottomChromePalette = AdaptiveChromePalettePolicy.resolve(
            samplePhotoRegion(
                bitmap = bitmap,
                topFraction = 0.72f,
                bottomFraction = 0.98f
            )
        )
        homeStatusChromePalette = AdaptiveChromePalettePolicy.resolve(
            samplePhotoRegion(
                bitmap = bitmap,
                topFraction = 0.02f,
                bottomFraction = 0.22f
            )
        )
    }

    private fun samplePhotoRegion(
        bitmap: Bitmap,
        topFraction: Float,
        bottomFraction: Float
    ): IntArray {
        val startY = (bitmap.height * topFraction).roundToInt().coerceIn(0, bitmap.height - 1)
        val endY = (bitmap.height * bottomFraction).roundToInt().coerceIn(startY + 1, bitmap.height)
        val xStep = (bitmap.width / 72).coerceAtLeast(1)
        val yStep = ((endY - startY) / 36).coerceAtLeast(1)
        val colors = ArrayList<Int>(3_000)
        var y = startY
        while (y < endY) {
            var x = 0
            while (x < bitmap.width) {
                val color = bitmap.getPixel(x, y)
                if (Color.alpha(color) >= 200) {
                    colors += Color.rgb(Color.red(color), Color.green(color), Color.blue(color))
                }
                x += xStep
            }
            y += yStep
        }
        return colors.toIntArray()
    }

    private fun updateHomeBackground(backgroundPath: String) {
        val imageFile = backgroundPath.takeIf { it.isNotBlank() }
            ?.let(::File)
            ?.takeIf(File::isFile)
        // Personal and cloud updates deliberately replace the stable background file in place.
        // The path therefore stays unchanged even when the image changed; include file metadata
        // so the old in-memory bitmap cannot mask a successful replacement.
        val signature = imageFile?.let { "${it.absolutePath}|${it.length()}|${it.lastModified()}" }
        if (signature != null && signature == loadedHomeBackgroundSignature &&
            binding.homeBackgroundImage.drawable != null
        ) {
            binding.homeBackgroundImage.visibility = if (activePage == Page.HOME) View.VISIBLE else View.GONE
            return
        }
        val decodedBitmap = imageFile?.let(::decodeBackgroundBitmap)
        if (decodedBitmap == null) {
            clearHomeBackground()
        } else {
            val displayBitmap = cropDetectedMatte(decodedBitmap)
            binding.homeBackgroundImage.setImageBitmap(displayBitmap)
            updateAdaptiveChromePalette(displayBitmap)
            homePhotoContrastProfile = if (signature == cachedPhotoContrastSignature) {
                cachedPhotoContrastProfile
            } else {
                BackgroundContrastAnalyzer.analyze(displayBitmap).also { profile ->
                    cachedPhotoContrastSignature = signature
                    cachedPhotoContrastProfile = profile
                }
            }
            loadedHomeBackgroundSignature = signature
            binding.homeBackgroundImage.visibility = if (activePage == Page.HOME) View.VISIBLE else View.GONE
        }
    }

    private fun cropDetectedMatte(bitmap: Bitmap): Bitmap {
        val bounds = BackgroundContrastAnalyzer.contentBounds(bitmap)
        if (bounds.left <= 0.001f && bounds.top <= 0.001f &&
            bounds.right >= 0.999f && bounds.bottom >= 0.999f
        ) return bitmap
        val left = (bounds.left * bitmap.width).roundToInt().coerceIn(0, bitmap.width - 1)
        val top = (bounds.top * bitmap.height).roundToInt().coerceIn(0, bitmap.height - 1)
        val right = (bounds.right * bitmap.width).roundToInt().coerceIn(left + 1, bitmap.width)
        val bottom = (bounds.bottom * bitmap.height).roundToInt().coerceIn(top + 1, bitmap.height)
        val cropped = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
        if (cropped !== bitmap) bitmap.recycle()
        return cropped
    }

    private fun clearHomeBackground() {
        binding.homeBackgroundImage.setImageDrawable(null)
        binding.homeBackgroundImage.visibility = View.GONE
        loadedHomeBackgroundSignature = null
        homeBottomChromePalette = AdaptiveChromePalettePolicy.darkFallback()
        homeStatusChromePalette = AdaptiveChromePalettePolicy.darkFallback()
        homePhotoContrastProfile = null
    }

    private fun releaseInactiveImageBitmaps() {
        clearHomeBackground()
        binding.settingsProfileAvatarImage.setImageDrawable(null)
        binding.profileAvatarImage.setImageDrawable(null)
        binding.profileGlucoseBackgroundPreview.setImageDrawable(null)
        binding.profileAppIconPreview.setImageDrawable(null)
        binding.floatingOverlayBackgroundPreview.setImageDrawable(null)
        binding.profileWidgetBackgroundPreview.setImageDrawable(null)
        widgetPreviewBitmap?.takeIf { !it.isRecycled }?.recycle()
        widgetPreviewBitmap = null
        widgetPreviewSignature = null
        previewBitmapCache.values.forEach { cached ->
            if (!cached.bitmap.isRecycled) cached.bitmap.recycle()
        }
        previewBitmapCache.clear()
    }

    private fun updateChart() {
        val now = System.currentTimeMillis()
        val from = now - currentRange.hours * 3600_000L
        val rangeHours = currentRange.hours
        val generation = ++chartLoadGeneration
        chartLoadJob?.cancel()
        chartLoadJob = lifecycleScope.launch(Dispatchers.IO) {
            try {
                val history = GlucoseHistoryStore.queryRange(applicationContext, from, now)
                val userEvents = TrendUserEventStore.eventsBetween(applicationContext, from, now)
                val timelineWindowEnd = TrendTimelineWindowPolicy.currentEndMillis(now)
                val range = UserPreferencesStore.targetRange(applicationContext)
                withContext(Dispatchers.Main) {
                    if (generation != chartLoadGeneration || isFinishing || isDestroyed) {
                        return@withContext
                    }
                    binding.trendChart.setData(
                        history,
                        range.lowMmolL,
                        range.highMmolL,
                        rangeHours,
                        userEvents,
                        emptyList(),
                        timelineWindowEnd
                    )
                    binding.chartAxis.setData(
                        history,
                        rangeHours,
                        range.lowMmolL,
                        range.highMmolL,
                        timelineWindowEnd
                    )
                    updateTrendSummary(history, range.lowMmolL, range.highMmolL)
                    chartLoadJob = null
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                recordUiSectionFailure("load_trend_chart", error)
                withContext(Dispatchers.Main) {
                    if (generation != chartLoadGeneration || isFinishing || isDestroyed) {
                        return@withContext
                    }
                    binding.trendWindowSummaryText.apply {
                        text = "趋势图暂不可用"
                        visibility = View.VISIBLE
                    }
                    chartLoadJob = null
                }
            }
        }
    }

    private fun updateTrendSummary(
        readings: List<GlucoseReading>,
        targetLowMmolL: Double,
        targetHighMmolL: Double
    ) {
        val summary = TrendSummaryPolicy.summary(readings, targetLowMmolL, targetHighMmolL)
        val photoMode = hasHomeBackground()
        binding.trendWindowSummaryText.apply {
            text = summary?.let { TrendSummaryPolicy.displayText(currentRange.label, it) }.orEmpty()
            visibility = when {
                !photoMode -> View.GONE
                summary == null -> View.INVISIBLE
                else -> View.VISIBLE
            }
        }
        binding.trendHighestValueText.text = summary?.highestMmolL?.let(::formatGlucose) ?: "--.-"
        binding.trendLowestValueText.text = summary?.lowestMmolL?.let(::formatGlucose) ?: "--.-"
        binding.trendAverageValueText.text = summary?.averageMmolL?.let(::formatGlucose) ?: "--.-"
        binding.trendFluctuationValueText.text = summary?.maximumFluctuationMmolL?.let(::formatGlucose) ?: "--.-"
    }

    private fun renderSources(refreshStaticContent: Boolean = true) {
        try {
            renderSourcesUnsafe(refreshStaticContent)
        } catch (error: Exception) {
            recordUiSectionFailure("render_sources", error)
        }
    }

    private fun renderSourcesUnsafe(refreshStaticContent: Boolean = true) {
        val selectedId = selectedSource().id
        val health = currentBridgeHealth()

        sourceRows().forEach { (source, rowBinding) ->
            val isSelected = source.id == selectedId
            val supported = GlucoseSourceStore.isSupportedId(source.id)

            if (refreshStaticContent) {
                rowBinding.sourceIconContainer.setBackgroundResource(R.drawable.bg_source_icon_unselected)
                rowBinding.sourceIcon.apply {
                    outlineProvider = sourceAppIconOutlineProvider
                    clipToOutline = true
                    clearColorFilter()
                    setPadding(0, 0, 0, 0)
                    setImageResource(SourceLogoResources.forSource(source.id))
                    contentDescription = "${source.name}应用图标"
                }
                rowBinding.sourceName.text = source.name
            }
            renderSourceRowState(source, rowBinding, isSelected, supported, health)
        }
        updateSourceListVisibility()
        lastPeriodicSelectedSourceSignature = periodicSourceSignature(selectedId, health)
    }

    private fun recordUiSectionFailure(operation: String, error: Exception) {
        runCatching {
            BridgeEventStore.recordSubsystemFailureThrottled(
                context = applicationContext,
                subsystem = "main_ui",
                operation = operation,
                error = error,
                safeDetails = mapOf(
                    "activity" to "MainActivity",
                    "userContentIncluded" to false
                ),
                minIntervalMillis = 30 * 60_000L
            )
        }
    }

    private fun updateSourceListVisibility() {
        val selectedId = selectedSource().id
        val rows = sourceRows()
        val collapsedRows = rows.take(COLLAPSED_SOURCE_ROW_COUNT).let { leadingRows ->
            if (!GlucoseSourceStore.isSupportedId(selectedId) ||
                leadingRows.any { (source, _) -> source.id == selectedId }
            ) {
                leadingRows
            } else {
                rows.take(COLLAPSED_SOURCE_ROW_COUNT - 1) +
                    rows.filter { (source, _) -> source.id == selectedId }.take(1)
            }
        }
        val collapsedSourceIds = collapsedRows.mapTo(mutableSetOf()) { (source, _) -> source.id }
        rows.forEach { (source, rowBinding) ->
            rowBinding.root.visibility =
                if (sourcesExpanded || source.id in collapsedSourceIds) View.VISIBLE else View.GONE
        }
        binding.sourceListToggleText.text =
            if (sourcesExpanded) "收起" else "查看全部 ${rows.size} 个来源"
        binding.sourceListToggleIcon.rotation = if (sourcesExpanded) -90f else 90f
        binding.sourceListToggle.contentDescription =
            if (sourcesExpanded) "收起血糖数据来源" else "查看全部 ${rows.size} 个血糖数据来源"
    }

    private fun renderSelectedSourceStatus() {
        val selectedId = selectedSource().id
        val selectedRow = sourceRows().firstOrNull { (source, _) -> source.id == selectedId }
            ?: return
        val (source, rowBinding) = selectedRow
        val health = currentBridgeHealth()
        val signature = periodicSourceSignature(selectedId, health)
        if (signature == lastPeriodicSelectedSourceSignature) return
        renderSourceRowState(
            source,
            rowBinding,
            isSelected = true,
            supported = GlucoseSourceStore.isSupportedId(source.id),
            health = health,
            refreshSelectionChrome = false
        )
        lastPeriodicSelectedSourceSignature = signature
    }

    private fun periodicSourceSignature(
        selectedId: String,
        health: BridgeHealthEvaluator.Snapshot
    ): String = "$selectedId|${sourceStatusSummary(health)}|${health.sourceHealthy}"

    private fun renderSourceRowState(
        source: Source,
        rowBinding: ItemSourceRowBinding,
        isSelected: Boolean,
        supported: Boolean,
        health: BridgeHealthEvaluator.Snapshot,
        refreshSelectionChrome: Boolean = true
    ) {
        val verification = GlucoseSourceStore.verificationForId(source.id)
        val statusText = when {
            !supported -> "暂未支持"
            isSelected -> sourceStatusSummary(health)
            verification == GlucoseSourceStore.Verification.APK_AND_OFFLINE_TESTS -> "已适配"
            verification == GlucoseSourceStore.Verification.PENDING -> "未经验证，请注意！"
            !health.sourceSelected -> "点击选择"
            else -> "可随时切换"
        }
        val statusColor = ContextCompat.getColor(
            this,
            when {
                supported && isSelected && health.healthy -> R.color.green_ink
                supported && isSelected -> R.color.green_primary
                else -> R.color.text_muted_alt
            }
        )
        rowBinding.sourceStatus.apply {
            if (text.toString() != statusText) text = statusText
            if (currentTextColor != statusColor) setTextColor(statusColor)
            if (supported && isSelected && !health.healthy) {
                setOnClickListener { showSelectedSourceRecovery() }
                isClickable = true
                isFocusable = true
                paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
                contentDescription = "$statusText，点击查看处理方法"
            } else if (supported && !isSelected) {
                setOnClickListener { showSourceSwitchConfirmation(source) }
                isClickable = true
                isFocusable = true
                paintFlags = paintFlags and android.graphics.Paint.UNDERLINE_TEXT_FLAG.inv()
                contentDescription = statusText
            } else {
                setOnClickListener(null)
                isClickable = false
                isFocusable = false
                paintFlags = paintFlags and android.graphics.Paint.UNDERLINE_TEXT_FLAG.inv()
                contentDescription = statusText
            }
        }
        if (refreshSelectionChrome) {
            rowBinding.sourceCheckIcon.setImageResource(
                if (isSelected) R.drawable.ic_circle_check else R.drawable.ic_circle_outline
            )
            rowBinding.sourceGuideButton.visibility = if (supported) View.VISIBLE else View.GONE
        }
        rowBinding.root.isClickable = supported && (!isSelected || !health.healthy)
        rowBinding.root.isFocusable = rowBinding.root.isClickable
    }

    private fun showSelectedSourceRecovery() {
        val health = currentBridgeHealth()
        if (health.requiresListenerRepair) openPermissionManagementAndAutoCheck()
        else if (!health.healthy) showSiliconSyncStatusDialog()
    }

    private fun showSiliconSyncStatusDialog() {
        val health = currentBridgeHealth()
        val sourceStatus = sourceSyncStatus(health)
        val recoveryAction = BridgeRecoveryUiPolicy.action(health)
        val automaticRepairStarted = health.listenerAccessEnabled &&
            health.listenerState == BridgeHealthEvaluator.ListenerState.UNRESPONSIVE
        if (automaticRepairStarted) {
            RuntimeService.requestImmediateRecovery(this, "sync_status_detected_unresponsive")
        }

        val dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(R.layout.dialog_sync_status)
            setCancelable(true)
            setCanceledOnTouchOutside(true)
            findViewById<TextView>(R.id.syncStatusHeadline).text =
                "当前状态：${sourceStatusSummary(health)}"
            findViewById<TextView>(R.id.syncStatusContent).text = buildSiliconSyncStatusMessage(health)
            findViewById<TextView>(R.id.syncStatusHint).apply {
                visibility = View.GONE
            }
            findViewById<TextView>(R.id.syncStatusRepairButton).apply {
                visibility = if (recoveryAction == BridgeRecoveryUiPolicy.Action.NONE) {
                    View.GONE
                } else {
                    View.VISIBLE
                }
                text = BridgeRecoveryUiPolicy.actionLabel(recoveryAction)
                setOnClickListener {
                    dismiss()
                    performBridgeRecoveryAction(recoveryAction)
                }
            }
            findViewById<TextView>(R.id.syncStatusCloseButton).setOnClickListener { dismiss() }
        }
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0.5f)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            val horizontalMargin = (40 * resources.displayMetrics.density).toInt()
            setLayout(resources.displayMetrics.widthPixels - horizontalMargin, WindowManager.LayoutParams.WRAP_CONTENT)
        }
    }

    private fun buildSiliconSyncStatusMessage(health: BridgeHealthEvaluator.Snapshot): String {
        val sourceStatus = sourceSyncStatus(health)
        val lines = mutableListOf<String>()

        lines += "当前状态：${sourceStatus.label}"

        val lastData = health.lastGlucoseAt
        lines += if (lastData > 0L) {
            val absoluteTime = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(lastData))
            "最后数据：${formatRelativeTime(lastData)}（$absoluteTime）"
        } else {
            "最后数据：暂无"
        }

        if (!health.listenerHealthy) {
            if (health.initializing) {
                lines += "正在连接血糖数据，请稍候。"
            } else if (!health.listenerAccessEnabled) {
                lines += "通知使用权未开启。"
                lines += "处理方法：点击“去修复”，在系统设置中开启闭环助手的通知使用权，然后返回本应用。"
            } else {
                lines += "血糖读取暂未响应。"
                lines += "处理方法：点击“去修复”，在系统设置中先关闭闭环助手的通知使用权，等待约 2 秒后再重新开启。"
            }
        }

        when (health.glucoseState) {
            BridgeHealthEvaluator.GlucoseState.WAITING,
            BridgeHealthEvaluator.GlucoseState.SOURCE_WAITING,
            BridgeHealthEvaluator.GlucoseState.DELAYED,
            BridgeHealthEvaluator.GlucoseState.INTERRUPTED,
            BridgeHealthEvaluator.GlucoseState.SOURCE_DISCONNECTED,
                BridgeHealthEvaluator.GlucoseState.SOURCE_UNAVAILABLE -> {
                if (health.sourceNotificationRecentlyConfirmed) {
                    lines += "暂未读取到${selectedSource().name}的最新血糖。"
                    lines += "点击“重新读取”会立即检查当前通知；如仍无数据，请打开${selectedSource().name}刷新血糖通知。"
                } else if (health.sourceNotificationAbsenceRecentlyConfirmed) {
                    lines += "暂未找到${selectedSource().name}通知；请打开血糖软件确认通知仍在正常更新。"
                } else {
                    lines += "闭环助手尚未获得新的通知扫描结果。"
                    lines += "点击“重新读取”会立即复查；如仍无数据，请打开${selectedSource().name}刷新血糖通知。"
                }
            }
            BridgeHealthEvaluator.GlucoseState.FRESH -> Unit
        }

        return lines.joinToString("\n")
    }

    private fun sourceSyncStatus(
        health: BridgeHealthEvaluator.Snapshot
    ): SourceSyncStatus {
        return SourceSyncStatus(
            label = health.statusLabel,
            listenerHealthy = health.listenerHealthy,
            healthy = health.sourceHealthy,
            requiresListenerRepair = health.requiresListenerRepair,
            initializing = health.initializing
        )
    }

    private fun sourceStatusSummary(health: BridgeHealthEvaluator.Snapshot): String =
        if (health.healthy) "正常" else BridgeRecoveryUiPolicy.statusSummary(health)

    private fun openPermissionManagementAndAutoCheck() {
        startActivity(
            Intent(this, SystemPermissionActivity::class.java)
                .putExtra(PermissionSurface.EXTRA_AUTO_START_CHECK, true)
        )
    }

    private fun currentBridgeHealth(): BridgeHealthEvaluator.Snapshot =
        BridgeHealthEvaluator.evaluate(
            context = this,
            listenerInitializationGraceMillis = synchronizationInitializationGraceRemainingMillis()
        )

    private fun buildNotificationRecoveryReason(
        health: BridgeHealthEvaluator.Snapshot = currentBridgeHealth()
    ): String {
        val sourceName = selectedSource().name
        return when {
            health.listenerState == BridgeHealthEvaluator.ListenerState.DISABLED ->
                "原因：闭环助手还没有获得通知使用权。"
            health.listenerState == BridgeHealthEvaluator.ListenerState.STARTING ->
                "原因：通知使用权已开启，但血糖读取尚未连接。"
            health.listenerState == BridgeHealthEvaluator.ListenerState.UNRESPONSIVE ->
                "原因：血糖读取已暂停，可能受到系统后台或电池设置影响。"
            health.glucoseState == BridgeHealthEvaluator.GlucoseState.WAITING ||
                health.glucoseState == BridgeHealthEvaluator.GlucoseState.SOURCE_WAITING ->
                if (health.sourceNotificationRecentlyConfirmed) {
                    "暂未读取到${sourceName}的最新血糖。"
                } else if (health.sourceNotificationAbsenceRecentlyConfirmed) {
                    "尚未看到${sourceName}的血糖通知。"
                } else {
                    "闭环助手尚未获得新的通知扫描结果。"
                }
            health.glucoseState == BridgeHealthEvaluator.GlucoseState.DELAYED ->
                "原因：闭环助手超过 7 分钟未读到新血糖。"
            health.glucoseState == BridgeHealthEvaluator.GlucoseState.SOURCE_DISCONNECTED ->
                "原因：${sourceName}通知显示设备连接异常。"
            health.glucoseState == BridgeHealthEvaluator.GlucoseState.SOURCE_UNAVAILABLE ->
                "原因：${sourceName}通知中暂时没有可用的血糖数值。"
            health.glucoseState == BridgeHealthEvaluator.GlucoseState.INTERRUPTED ->
                "原因：闭环助手超过 10 分钟未读到新血糖。"
            else -> "血糖读取正在恢复，请稍后再检查。"
        }
    }

    private fun buildNotificationRecoverySteps(
        health: BridgeHealthEvaluator.Snapshot = currentBridgeHealth()
    ): String {
        val sourceName = selectedSource().name
        return when {
            health.listenerState == BridgeHealthEvaluator.ListenerState.DISABLED ->
                "处理：打开系统设置 → 通知使用权/通知访问权限 → 开启闭环助手，然后返回本应用。"
            health.listenerState == BridgeHealthEvaluator.ListenerState.STARTING ->
                "处理：点击“去修复”，关闭闭环助手通知使用权，等待约 2 秒后重新开启。这个操作不会删除本地血糖数据。"
            health.listenerState == BridgeHealthEvaluator.ListenerState.UNRESPONSIVE ->
                "处理：允许闭环助手后台运行，电池策略设为“不限制”，不要从最近任务中清理闭环助手。然后返回本应用。"
            health.sourceNotificationRecentlyConfirmed ->
                "处理：点击“重新读取”立即检查当前通知；如仍无数据，打开${sourceName}刷新血糖通知。"
            health.sourceNotificationAbsenceRecentlyConfirmed ->
                "处理：打开${sourceName}刷新血糖，并确认血糖通知常驻通知栏。不要禁止它发送通知。"
            else ->
                "处理：点击“重新读取”获取新的扫描结果；如仍无数据，再打开${sourceName}刷新血糖通知。"
        }
    }

    private fun performBridgeRecoveryAction(action: BridgeRecoveryUiPolicy.Action) {
        when (action) {
            BridgeRecoveryUiPolicy.Action.LISTENER_SETTINGS ->
                openNotificationListenerSettings()
            BridgeRecoveryUiPolicy.Action.REFRESH_ASSISTANT -> {
                val requested = RuntimeService.requestForegroundRefresh(this, "user_requested_source_refresh")
                Toast.makeText(
                    this,
                    if (requested) "正在重新读取来源应用通知" else "未能启动重读，请检查通知使用权",
                    Toast.LENGTH_SHORT
                ).show()
            }
            BridgeRecoveryUiPolicy.Action.OPEN_SOURCE -> openSelectedGlucoseSource()
            BridgeRecoveryUiPolicy.Action.NONE -> Unit
        }
    }

    private fun formatRelativeTime(timestampMillis: Long): String {
        val ageMillis = System.currentTimeMillis() - timestampMillis
        return when {
            ageMillis < 60_000L -> "刚刚"
            ageMillis < 3_600_000L -> "${ageMillis / 60_000L} 分钟前"
            else -> SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestampMillis))
        }
    }

    private fun formatDuration(durationMillis: Long): String = when {
        durationMillis < 60_000L -> "${durationMillis / 1_000L} 秒"
        durationMillis < 3_600_000L -> "${durationMillis / 60_000L} 分钟"
        else -> "${durationMillis / 3_600_000L} 小时"
    }

    private fun setupNavigation() {
        binding.homeTab.setOnClickListener { showPage(Page.HOME) }
        binding.inventoryTab.setOnClickListener {
            if (inventoryVisibilityEnabled) showPage(Page.INVENTORY)
        }
        binding.albumTab.setOnClickListener {
            if (albumVisibilityEnabled) showPage(Page.ALBUM)
        }
        binding.settingsTab.setOnClickListener { showPage(Page.SETTINGS) }
        binding.profileEntryCard.setOnClickListener { showPage(Page.PROFILE) }
        binding.profileBackButton.setOnClickListener { showPage(Page.SETTINGS) }
    }

    private fun setupSourceRows() {
        sourceRows().forEach { (source, rowBinding) ->
            val supported = GlucoseSourceStore.isSupportedId(source.id)
            rowBinding.root.isEnabled = supported
            rowBinding.root.isClickable = supported
            rowBinding.root.alpha = if (supported) 1f else 0.55f
            if (supported) {
                rowBinding.root.setOnClickListener {
                    if (selectedSource().id == source.id) {
                        showSelectedSourceRecovery()
                    } else {
                        showSourceSwitchConfirmation(source)
                    }
                }
                rowBinding.sourceGuideButton.setOnClickListener { showSourceGuide(source) }
            }
        }
        binding.sourceListToggle.setOnClickListener {
            sourcesExpanded = !sourcesExpanded
            updateSourceListVisibility()
        }
        updateSourceListVisibility()
    }

    private fun showSourceSwitchConfirmation(targetSource: Source) {
        val currentSource = selectedSource()
        if (currentSource.id == targetSource.id) return
        val dialog = Dialog(this).apply {
            setContentView(R.layout.dialog_source_switch_confirm)
            setCancelable(true)
            setCanceledOnTouchOutside(true)
        }
        val firstSelection = !GlucoseSourceStore.isSupportedId(currentSource.id)
        dialog.findViewById<TextView>(R.id.sourceSwitchTitleText).text =
            if (firstSelection) "确认选择动态血糖仪？" else "确认切换动态血糖仪？"
        dialog.findViewById<TextView>(R.id.sourceSwitchRouteText).text =
            if (firstSelection) targetSource.name else "${currentSource.name}  →  ${targetSource.name}"
        dialog.findViewById<TextView>(R.id.sourceSwitchConfirmButton).text =
            if (firstSelection) "确认选择" else "确认切换"
        dialog.findViewById<TextView>(R.id.sourceSwitchCancelButton).setOnClickListener {
            dialog.dismiss()
        }
        dialog.findViewById<TextView>(R.id.sourceSwitchConfirmButton).setOnClickListener {
            dialog.dismiss()
            performSourceSwitch(targetSource)
        }
        dialog.showStyled()
    }

    private fun performSourceSwitch(source: Source) {
        val previousSource = selectedSource()
        if (previousSource.id == source.id) return
        val savedSource = GlucoseSourceStore.saveSelected(this, source.id)
        if (savedSource == null) {
            BridgeEventStore.recordDetailed(
                context = this,
                category = "consistency",
                stage = "switch_glucose_source",
                outcome = "DURABLE_COMMIT_FAILED",
                summary = "血糖来源切换未能写入跨进程状态，已保持原来源",
                details = mapOf(
                    "previousSourceId" to previousSource.id,
                    "requestedSourceId" to source.id,
                    "sourcePackageIncluded" to false,
                    "sourceSwitchBroadcastSent" to false,
                    "renderedAsSwitched" to false
                )
            )
            Toast.makeText(
                this,
                "血糖来源切换未保存，请稍后重试",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        TrendUserEventStore.recordSourceSwitch(this, previousSource.name, savedSource.name)
        sendBroadcast(Intent(this, GlucoseSourceChangedReceiver::class.java))
        renderAll()
    }

    private fun showSourceGuide(source: Source) {
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_silicon_guide)
        val guideImage = when (source.id) {
            GlucoseSourceStore.SILICON_Q_ID -> R.drawable.source_guide_silicon_q
            GlucoseSourceStore.SILICON_DYNAMIC_ID -> R.drawable.source_guide_silicon_dynamic
            GlucoseSourceStore.SILICON_HEALTH_ID -> R.drawable.source_guide_silicon_health
            GlucoseSourceStore.OMRON_DYNAMIC_ID -> R.drawable.source_guide_omron_dynamic
            GlucoseSourceStore.OUTAI_ID -> R.drawable.source_guide_outai
            GlucoseSourceStore.YUWELL_ID -> R.drawable.source_guide_yuwell
            GlucoseSourceStore.MICROTECH_ID -> R.drawable.source_guide_microtech
            GlucoseSourceStore.MICROTECH_DONGTAI_ID -> R.drawable.source_guide_microtech_dongtai
            GlucoseSourceStore.SANNUO_ID -> R.drawable.source_guide_sannuo
            GlucoseSourceStore.COFOE_OUTAI_ID -> R.drawable.source_guide_cofoe_outai
            GlucoseSourceStore.WONDFO_ID -> R.drawable.source_guide_wondfo
            GlucoseSourceStore.BEIWEN_ID -> R.drawable.source_guide_beiwen
            else -> null
        }
        val guideTitle = when (source.id) {
            GlucoseSourceStore.SILICON_HEALTH_ID -> "硅基动感健康 · GS3 / GS1 Pro"
            else -> source.name
        }
        dialog.findViewById<TextView>(R.id.siliconGuideTitle).text = guideTitle
        dialog.findViewById<TextView>(R.id.siliconGuideSteps).text =
            "允许动态血糖仪软件正常通知，并保持血糖通知常驻。"
        dialog.findViewById<ImageView>(R.id.siliconGuideImage).apply {
            visibility = if (guideImage != null) View.VISIBLE else View.GONE
            guideImage?.let(::setImageResource)
            contentDescription = "${source.name}血糖通知示意图"
        }
        dialog.findViewById<TextView>(R.id.siliconGuideCloseButton).setOnClickListener { dialog.dismiss() }
        dialog.showStyled()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94f).roundToInt(),
            WindowManager.LayoutParams.WRAP_CONTENT
        )
    }

    private fun showPrivacyConsentIfNeeded() {
        if (PrivacyConsentStore.isAccepted(this)) return
        val reconfirmation = PrivacyConsentStore.hasPriorAcceptance(this)
        privacyConsentDialogShowing = true
        setMainContentVisible(false)

        val dialog = Dialog(this).apply {
            setContentView(R.layout.dialog_privacy_consent)
            setCancelable(false)
            if (reconfirmation) {
                findViewById<TextView>(R.id.privacyConsentTitle).text =
                    "用户协议与隐私政策已更新"
                findViewById<TextView>(R.id.privacyConsentSummary).text =
                    "请重新阅读更新后的《用户协议》和《隐私政策》，确认同意后继续使用闭环助手。"
            }
            findViewById<TextView>(R.id.privacyExitButton).setOnClickListener {
                privacyConsentDialogShowing = false
                dismiss()
                finishAffinity()
            }
            val consentRow = findViewById<LinearLayout>(R.id.privacyConsentRow)
            val consentIndicator = findViewById<android.widget.ImageView>(R.id.privacyConsentIndicator)
            val consentText = findViewById<TextView>(R.id.privacyConsentText)
            val agreeButton = findViewById<TextView>(R.id.privacyAgreeButton)
            setupPrivacyConsentText(consentText)
            agreeButton.isEnabled = false
            agreeButton.tag = false
            var consentChecked = false
            consentRow.setOnClickListener {
                consentChecked = !consentChecked
                consentIndicator.setImageResource(
                    if (consentChecked) R.drawable.privacy_consent_checkbox_checked
                    else R.drawable.privacy_consent_checkbox_unchecked
                )
                consentIndicator.contentDescription = if (consentChecked) {
                    "已同意用户协议和隐私政策"
                } else {
                    "未同意用户协议和隐私政策"
                }
                agreeButton.isEnabled = consentChecked && agreeButton.tag == true
            }
            startPrivacyAgreeCountdown(agreeButton) { consentChecked }
            agreeButton.setOnClickListener {
                if (!PrivacyConsentStore.setAccepted(this@PrimarySurface, true)) {
                    Toast.makeText(
                        this@PrimarySurface,
                        "同意状态保存失败，请重新尝试。",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setOnClickListener
                }
                recordSettingChanged("privacy_consent", mapOf("accepted" to true))
                privacyConsentDialogShowing = false
                dismiss()
                restoreLocalServices()
                activateLocalUi()
            }
        }
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(ContextCompat.getColor(this@PrimarySurface, R.color.page_bg)))
            setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT
            )
        }
    }

    private fun openLocalAppIfConsented() {
        if (!PrivacyConsentStore.isAccepted(this)) showPrivacyConsentIfNeeded()
        else activateLocalUi()
    }


    private fun setMainContentVisible(visible: Boolean) {
        val showContent = visible && !privacyConsentDialogShowing
        binding.mainContentContainer.visibility = if (showContent) View.VISIBLE else View.GONE
        binding.bottomNavigation.visibility = if (showContent) View.VISIBLE else View.GONE
    }


    private fun activateLocalUi(allowPermissionPrompts: Boolean = true) {
        if (!PrivacyConsentStore.isAccepted(this)) {
            setMainContentVisible(false)
            showPrivacyConsentIfNeeded()
            return
        }
        if (isFirstRunOnboardingRequired()) {
            showFirstRunOnboarding()
            return
        }
        requestForegroundBridgeRefreshIfNeeded()
        setMainContentVisible(true)
        if (allowPermissionPrompts && !requestInitialCalendarPermissionIfNeeded()) {
            showNotificationAccessRequiredIfNeeded()
        }
        startForegroundRefresh()
        renderAll()
    }

    private fun requestInitialCalendarPermissionIfNeeded(): Boolean {
        val shouldRequest = GlucoseCalendarPermissionPromptPolicy.shouldRequest(
            activityResumed = activityResumed,
            privacyAccepted = PrivacyConsentStore.isAccepted(this),
            onboardingRequired = isFirstRunOnboardingRequired(),
            mainContentVisible = binding.mainContentContainer.visibility == View.VISIBLE,
            freshInstall = GlucoseCalendarWriter.isFreshInstall(this),
            calendarEnabled = GlucoseCalendarWriter.isEnabled(this),
            permissionsGranted = GlucoseCalendarWriter.hasPermissions(this),
            alreadyRequested = preferences.getBoolean(KEY_CALENDAR_PERMISSION_REQUESTED, false)
        )
        if (!shouldRequest) {
            return false
        }
        preferences.edit().putBoolean(KEY_CALENDAR_PERMISSION_REQUESTED, true).commit()
        calendarPermissionLauncher.launch(
            arrayOf(
                Manifest.permission.READ_CALENDAR,
                Manifest.permission.WRITE_CALENDAR
            )
        )
        return true
    }

    private fun onboardingInstallDecision(): OnboardingInstallPolicy.Decision {
        val packageInfo = runCatching {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
        }.getOrNull()
        return OnboardingInstallPolicy.decide(
            completedOnboardingVersion = preferences.getInt(KEY_ONBOARDING_VERSION, 0),
            firstInstallTimeMillis = packageInfo?.firstInstallTime ?: 0L,
            lastUpdateTimeMillis = packageInfo?.lastUpdateTime ?: 0L,
            manualGuideRequested = manualOnboardingRequested
        )
    }

    private fun isFirstRunOnboardingRequired(): Boolean = onboardingInstallDecision().shouldShow

    private fun completeFirstRunOnboarding() {
        val offerSourceAccess = com.sam.closedloop.permission.SourceAppAccessPolicy.shouldOfferAfterOnboarding(
            visited = SourceAppAccessSurface.hasVisited(this),
            activityResumed = activityResumed
        )
        preferences.edit()
            .putInt(KEY_ONBOARDING_VERSION, FIRST_RUN_ONBOARDING_VERSION)
            .putLong(KEY_ONBOARDING_COMPLETED_AT, System.currentTimeMillis())
            .apply()
        onboardingDialog?.dismiss()
        onboardingDialog = null
        // Do not launch calendar/system prompts underneath the centralized setup screen.
        activateLocalUi(allowPermissionPrompts = !offerSourceAccess)
        // Optional preparation is independent of source selection and the live glucose pipeline.
        if (offerSourceAccess && !isFinishing && PrivacyConsentStore.isAccepted(this)) {
            runCatching { startActivity(Intent(this, SourceAppAccessActivity::class.java)) }
                .onFailure { activateLocalUi() }
        }
    }

    private fun showFirstRunOnboarding() {
        setMainContentVisible(false)
        if (onboardingDialog?.isShowing == true) {
            renderFirstRunOnboarding()
            return
        }
        onboardingStep = 0
        manualOnboardingRequested = false
        onboardingDialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(R.layout.dialog_first_run_onboarding)
            setCancelable(false)
            findViewById<TextView>(R.id.onboardingPreviousButton).setOnClickListener {
                if (onboardingStep > 0) {
                    onboardingStep--
                    renderFirstRunOnboarding()
                }
            }
            findViewById<TextView>(R.id.onboardingNextButton).setOnClickListener {
                val page = firstRunOnboardingPages()[onboardingStep]
                if (!onboardingPageReady(page)) {
                    page.action?.takeIf {
                        it == OnboardingAction.BATTERY_OPTIMIZATION ||
                            it == OnboardingAction.EXACT_ALARM
                    }?.let { action ->
                        PermissionDiagnostics.record(
                            this@PrimarySurface,
                            specialAccessPermission(action),
                            "continue_blocked",
                            "NOT_GRANTED",
                            "first_run_onboarding",
                            afterState = "false"
                        )
                    }
                    renderFirstRunOnboarding()
                    return@setOnClickListener
                }
                if (onboardingStep == firstRunOnboardingPages().lastIndex) {
                    completeFirstRunOnboarding()
                } else {
                    onboardingStep++
                    renderFirstRunOnboarding()
                }
            }
            findViewById<TextView>(R.id.onboardingSetupButton).setOnClickListener {
                when (firstRunOnboardingPages()[onboardingStep].action) {
                    OnboardingAction.NOTIFICATION_LISTENER -> {
                        if (isNotificationListenerEnabled(this@PrimarySurface)) renderFirstRunOnboarding()
                        else openNotificationListenerSettings()
                    }
                    OnboardingAction.BATTERY_OPTIMIZATION,
                    OnboardingAction.EXACT_ALARM ->
                        requestOnboardingSpecialAccess(firstRunOnboardingPages()[onboardingStep].action!!)
                    OnboardingAction.PERSONALIZATION -> showPersonalizationGuide(2)
                    OnboardingAction.AAPS_BROADCAST -> {
                        if (AapsBroadcastSender.isEnabled(this@PrimarySurface)) {
                            renderFirstRunOnboarding()
                        } else {
                            showAapsEnableConfirmation {
                                renderFirstRunOnboarding()
                            }
                        }
                    }
                    OnboardingAction.ASSISTANT_NOTIFICATIONS -> {
                        if (isAssistantNotificationPermissionGranted()) {
                            renderFirstRunOnboarding()
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            preferences.edit().putBoolean(KEY_NOTIFICATION_PERMISSION_REQUESTED, true).apply()
                            assistantNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    OnboardingAction.SOURCE_APP_ACCESS ->
                        startActivity(Intent(this@PrimarySurface, SourceAppAccessActivity::class.java))
                    null -> Unit
                }
            }
        }
        onboardingDialog?.show()
        onboardingDialog?.window?.apply {
            setBackgroundDrawable(ColorDrawable(ContextCompat.getColor(this@PrimarySurface, R.color.page_bg)))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        }
        renderFirstRunOnboarding()
    }

    private fun onboardingPageReady(page: OnboardingPage): Boolean = when {
        page.requiresNotificationAccess -> isNotificationListenerEnabled(this)
        page.action == OnboardingAction.BATTERY_OPTIMIZATION ->
            AppPermissionState.ignoringBatteryOptimizations(this)
        page.action == OnboardingAction.EXACT_ALARM -> AppPermissionState.exactAlarmAllowed(this)
        else -> true
    }

    private fun renderFirstRunOnboarding() {
        val dialog = onboardingDialog ?: return
        val pages = firstRunOnboardingPages()
        val page = pages[onboardingStep.coerceIn(0, pages.lastIndex)]
        dialog.findViewById<TextView>(R.id.onboardingStepText).text = "${onboardingStep + 1} / ${pages.size}"
        dialog.findViewById<android.widget.FrameLayout>(R.id.onboardingImageFrame).visibility =
            if (page.imageRes == null) View.GONE else View.VISIBLE
        page.imageRes?.let { dialog.findViewById<android.widget.ImageView>(R.id.onboardingImage).setImageResource(it) }
        dialog.findViewById<TextView>(R.id.onboardingTitle).text = page.title
        dialog.findViewById<TextView>(R.id.onboardingDescription).text = page.description
        val statusHint = when {
            page.requiresNotificationAccess && isNotificationListenerEnabled(this) -> "通知使用权已开启"
            page.requiresNotificationAccess -> "请先点击“去设置”，在系统中开启闭环助手的通知使用权。"
            page.action == OnboardingAction.PERSONALIZATION && hasHomeBackground() -> "血糖背景已设置"
            page.action == OnboardingAction.PERSONALIZATION -> "可点击下方按钮设置，也可稍后在我的控糖空间设置。"
            page.action == OnboardingAction.BATTERY_OPTIMIZATION &&
                AppPermissionState.ignoringBatteryOptimizations(this) -> "已允许忽略电池优化"
            page.action == OnboardingAction.BATTERY_OPTIMIZATION ->
                "尚未允许。系统可能限制闭环助手在后台持续运行。"
            page.action == OnboardingAction.EXACT_ALARM &&
                AppPermissionState.exactAlarmAllowed(this) -> "已允许闹钟和提醒"
            page.action == OnboardingAction.EXACT_ALARM ->
                "尚未允许。后台恢复检查可能延迟。"
            page.action == OnboardingAction.AAPS_BROADCAST && AapsBroadcastSender.isEnabled(this) -> "AAPS 广播已开启"
            page.action == OnboardingAction.AAPS_BROADCAST -> "默认关闭。确认血糖来源和 AAPS 设置正确后，再手动开启。"
            page.action == OnboardingAction.ASSISTANT_NOTIFICATIONS && isAssistantNotificationPermissionGranted() -> "通知提醒已开启"
            page.action == OnboardingAction.ASSISTANT_NOTIFICATIONS -> "可点击下方按钮开启，也可稍后在系统设置中开启。"
            else -> page.hint
        }
        dialog.findViewById<TextView>(R.id.onboardingStatusHint).apply {
            text = statusHint
            visibility = if (statusHint.isBlank()) View.GONE else View.VISIBLE
        }
        dialog.findViewById<TextView>(R.id.onboardingSetupButton).apply {
            visibility = if (page.action == null) View.GONE else View.VISIBLE
            text = when (page.action) {
                OnboardingAction.NOTIFICATION_LISTENER -> if (isNotificationListenerEnabled(this@PrimarySurface)) "通知使用权已开启" else "去设置通知使用权"
                OnboardingAction.BATTERY_OPTIMIZATION -> if (AppPermissionState.ignoringBatteryOptimizations(this@PrimarySurface)) "忽略电池优化已开启" else "允许忽略电池优化"
                OnboardingAction.EXACT_ALARM -> if (AppPermissionState.exactAlarmAllowed(this@PrimarySurface)) "闹钟和提醒已开启" else "允许闹钟和提醒"
                OnboardingAction.PERSONALIZATION -> if (hasHomeBackground()) "血糖背景已设置" else "设置血糖背景"
                OnboardingAction.AAPS_BROADCAST -> if (AapsBroadcastSender.isEnabled(this@PrimarySurface)) "AAPS 广播已开启" else "手动开启 AAPS 广播"
                OnboardingAction.ASSISTANT_NOTIFICATIONS -> if (isAssistantNotificationPermissionGranted()) "通知提醒已开启" else "开启通知提醒"
                OnboardingAction.SOURCE_APP_ACCESS -> "集中设置动态打开权限"
                null -> ""
            }
            val alreadyEnabled =
                page.action == OnboardingAction.NOTIFICATION_LISTENER && isNotificationListenerEnabled(this@PrimarySurface) ||
                    page.action == OnboardingAction.BATTERY_OPTIMIZATION && AppPermissionState.ignoringBatteryOptimizations(this@PrimarySurface) ||
                    page.action == OnboardingAction.EXACT_ALARM && AppPermissionState.exactAlarmAllowed(this@PrimarySurface) ||
                    page.action == OnboardingAction.PERSONALIZATION && hasHomeBackground() ||
                    page.action == OnboardingAction.AAPS_BROADCAST && AapsBroadcastSender.isEnabled(this@PrimarySurface) ||
                    page.action == OnboardingAction.ASSISTANT_NOTIFICATIONS && isAssistantNotificationPermissionGranted()
            isEnabled = !alreadyEnabled
            alpha = if (alreadyEnabled) 0.55f else 1f
        }
        dialog.findViewById<TextView>(R.id.onboardingPreviousButton).apply {
            isEnabled = onboardingStep > 0
            alpha = if (onboardingStep > 0) 1f else 0.45f
        }
        dialog.findViewById<TextView>(R.id.onboardingNextButton).apply {
            val canContinue = onboardingPageReady(page)
            isEnabled = canContinue
            alpha = if (canContinue) 1f else 0.45f
            text = if (onboardingStep == pages.lastIndex) "开始使用" else "下一步"
        }
    }

    private fun firstRunOnboardingPages(): List<OnboardingPage> = listOf(
        OnboardingPage(
            R.drawable.onboarding_step_01,
            "欢迎使用闭环助手",
            "把动态血糖数据发送到 AAPS。按步骤完成设置。",
            ""
        ),
        OnboardingPage(
            R.drawable.onboarding_step_02,
            "选择动态血糖数据来源",
            "在闭环助手中选择当前使用的动态血糖设备。",
            ""
        ),
        OnboardingPage(
            R.drawable.onboarding_step_03,
            "开启通知使用权",
            "在系统“通知使用权/通知访问权限”中开启闭环助手。",
            "",
            action = OnboardingAction.NOTIFICATION_LISTENER,
            requiresNotificationAccess = true
        ),
        OnboardingPage(
            null,
            "提前设置动态打开权限",
            "自动列出已安装的动态软件，集中设置后台弹出和逐个打开授权。不会替你选择血糖来源。",
            "可稍后在系统权限管理中继续设置。",
            action = OnboardingAction.SOURCE_APP_ACCESS
        ),
        OnboardingPage(
            R.drawable.onboarding_step_04,
            "锁定闭环助手",
            "在最近任务中锁定闭环助手，避免被一键清理。",
            ""
        ),
        OnboardingPage(
            R.drawable.onboarding_step_05,
            "保持后台稳定运行",
            "将闭环助手的耗电行为设为“完全允许后台行为”或“不限制”。",
            "",
            action = OnboardingAction.BATTERY_OPTIMIZATION
        ),
        OnboardingPage(
            null,
            "开启闹钟和提醒",
            "允许闭环助手按时执行后台恢复检查，降低系统休眠造成的延迟。",
            "",
            action = OnboardingAction.EXACT_ALARM
        ),
        OnboardingPage(
            R.drawable.onboarding_step_06_media,
            "个性化图片显示",
            "可分别设置血糖页、悬浮球和桌面卡片背景，并让通知栏显示自己的头像。",
            ""
        ),
        OnboardingPage(
            R.drawable.onboarding_step_07,
            "设置 AAPS 血糖来源",
            "AAPS → 配置生成器 → 血糖来源 → 欧态-小欧生态",
            ""
        ),
        OnboardingPage(
            R.drawable.onboarding_step_08,
            "手动开启 AAPS 广播",
            "确认来源、数值、单位和时间正确后再开启。开启后，AAPS 可能用这些血糖参与胰岛素计算。",
            "",
            action = OnboardingAction.AAPS_BROADCAST
        ),
        OnboardingPage(
            R.drawable.onboarding_step_09,
            "确认 AAPS 已收到血糖",
            "新血糖到来后，确认 AAPS 首页显示相同的数值和时间。",
            ""
        ),
        OnboardingPage(
            R.drawable.onboarding_step_10,
            "开启通知提醒",
            "助手超过预期时间未读到新血糖或无法读取通知时，闭环助手会明确提醒你。",
            "",
            action = OnboardingAction.ASSISTANT_NOTIFICATIONS
        )
    )

    private fun isAssistantNotificationPermissionGranted(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun onboardingRecoveryGraceRemainingMillis(): Long {
        val completedAt = preferences.getLong(KEY_ONBOARDING_COMPLETED_AT, 0L)
        if (completedAt <= 0L) return 0L
        return (FIRST_RUN_RECOVERY_GRACE_MILLIS - (System.currentTimeMillis() - completedAt)).coerceAtLeast(0L)
    }

    private fun synchronizationInitializationGraceRemainingMillis(): Long {
        val monitoringRemaining = if (listenerHealthMonitoringStartedAt <= 0L) 0L else {
            (LISTENER_INITIALIZATION_GRACE_MILLIS -
                (System.currentTimeMillis() - listenerHealthMonitoringStartedAt)).coerceAtLeast(0L)
        }
        return maxOf(onboardingRecoveryGraceRemainingMillis(), monitoringRemaining)
    }


    private fun restoreLocalServices() {
        if (!PrivacyConsentStore.isAccepted(this)) return
        sendBroadcast(Intent(this, com.sam.closedloop.notification.LocalSessionReceiver::class.java))
        BridgeRecoveryScheduler.restoreIfConsented(this, "privacy_accepted")
    }


    private fun setupPrivacyConsentText(consentText: TextView) {
        val text = "我已阅读并同意《用户协议》和《隐私政策》"
        val styledText = SpannableString(text)
        addPolicyLink(styledText, text, "《用户协议》", "用户协议", R.raw.user_agreement)
        addPolicyLink(styledText, text, "《隐私政策》", "隐私政策", R.raw.privacy_policy)
        consentText.text = styledText
        consentText.movementMethod = LinkMovementMethod.getInstance()
        consentText.highlightColor = Color.TRANSPARENT
    }

    private fun addPolicyLink(
        styledText: SpannableString,
        fullText: String,
        linkText: String,
        title: String,
        rawResourceId: Int
    ) {
        val start = fullText.indexOf(linkText)
        if (start < 0) return
        styledText.setSpan(object : ClickableSpan() {
            override fun onClick(widget: View) {
                showPolicyDocument(title, rawResourceId)
            }

            override fun updateDrawState(drawState: TextPaint) {
                drawState.color = ContextCompat.getColor(this@PrimarySurface, R.color.green_primary)
                drawState.isUnderlineText = false
            }
        }, start, start + linkText.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun showPolicyDocument(title: String, rawResourceId: Int) {
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_policy_document)
        dialog.findViewById<TextView>(R.id.policyDocumentTitle).text = title
        dialog.findViewById<TextView>(R.id.policyDocumentBody).text = resources
            .openRawResource(rawResourceId)
            .bufferedReader()
            .use { it.readText() }
        dialog.findViewById<TextView>(R.id.policyDocumentClose).setOnClickListener { dialog.dismiss() }
        dialog.showStyled()
    }

    private fun startPrivacyAgreeCountdown(agreeButton: TextView, isConsentChecked: () -> Boolean) {
        val handler = Handler(Looper.getMainLooper())
        val startedAt = System.currentTimeMillis()
        val runnable = object : Runnable {
            override fun run() {
                val remaining = 5 - ((System.currentTimeMillis() - startedAt) / 1_000L).toInt()
                if (remaining > 0) {
                    agreeButton.text = "同意并继续 (${remaining}s)"
                    handler.postDelayed(this, 250L)
                } else {
                    agreeButton.text = "同意并继续"
                    agreeButton.tag = true
                    agreeButton.isEnabled = isConsentChecked()
                }
            }
        }
        runnable.run()
    }

    private fun setupBroadcastSwitch() {
        setBroadcastSwitchChecked(AapsBroadcastSender.isEnabled(this))
        refreshCalendarWritingSwitch()
        setAlbumVisibilityEnabled(AlbumVisibilityPreference.isEnabled(this))
        setInventoryVisibilityEnabled(InventoryVisibilityPreference.isEnabled(this))
        binding.glucoseCorrectionRow.setOnClickListener { showGlucoseCorrectionDialog() }
        binding.aapsBroadcastGuideButton.setOnClickListener { showAapsSetupGuide() }
        binding.calendarWritingGuideButton.setOnClickListener { showCalendarWritingGuide() }
        binding.systemPermissionRow.setOnClickListener {
            startActivity(Intent(this, SystemPermissionActivity::class.java))
        }
        // 帮助文档入口暂时隐藏，保留 HelpCenterActivity 以便后续恢复。
        // binding.notificationHelpCenterRow.setOnClickListener {
        //     startActivity(Intent(this, HelpCenterActivity::class.java))
        // }
        binding.aboutLoopBridgeRow.setOnClickListener {
            startActivity(Intent(this, AboutActivity::class.java))
        }

        binding.broadcastSwitch.setOnCheckedChangeListener { _, checked ->
            if (updatingBroadcastSwitch) return@setOnCheckedChangeListener

            if (checked) {
                setBroadcastSwitchChecked(false)
                showAapsEnableConfirmation {
                    showAapsSetupGuide()
                }
            } else {
                // Do not disable a live AAPS data route until the user explicitly confirms the consequence.
                setBroadcastSwitchChecked(true)
                showDisableBroadcastWarning()
            }
        }
        binding.calendarWritingSwitch.setOnCheckedChangeListener { _, checked ->
            if (updatingCalendarWritingSwitch) return@setOnCheckedChangeListener
            if (checked) {
                setCalendarWritingSwitchChecked(false)
                if (GlucoseCalendarWriter.hasPermissions(this)) {
                    enableCalendarWriting()
                } else {
                    calendarPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.READ_CALENDAR,
                            Manifest.permission.WRITE_CALENDAR
                        )
                    )
                }
            } else {
                GlucoseCalendarWriter.setEnabled(this, false)
                GlucoseCalendarWriter.deleteOwnedEventAsync(this)
                setCalendarWritingSwitchChecked(false)
            }
        }


        binding.inventoryVisibilitySwitch.setOnCheckedChangeListener { _, checked ->
            if (!updatingInventoryVisibilitySwitch) {
                InventoryVisibilityPreference.setEnabled(this, checked)
                setInventoryVisibilityEnabled(checked)
            }
        }
        binding.inventoryVisibilityRow.setOnClickListener {
            binding.inventoryVisibilitySwitch.isChecked = !binding.inventoryVisibilitySwitch.isChecked
        }
        binding.albumVisibilitySwitch.setOnCheckedChangeListener { _, checked ->
            if (!updatingAlbumVisibilitySwitch) {
                AlbumVisibilityPreference.setEnabled(this, checked)
                setAlbumVisibilityEnabled(checked)
            }
        }
        binding.albumVisibilityRow.setOnClickListener {
            binding.albumVisibilitySwitch.isChecked = !binding.albumVisibilitySwitch.isChecked
        }
    }

    private fun refreshCalendarWritingSwitch() {
        val enabled = GlucoseCalendarWriter.isEnabled(this) &&
            GlucoseCalendarWriter.hasPermissions(this)
        if (::binding.isInitialized) setCalendarWritingSwitchChecked(enabled)
        if (enabled) GlucoseCalendarWriter.requestWriteLatest(applicationContext)
    }

    private fun enableCalendarWriting() {
        GlucoseCalendarWriter.setEnabled(this, true)
        setCalendarWritingSwitchChecked(true)
        lifecycleScope.launch(Dispatchers.IO) {
            val result = GlucoseCalendarWriter.prepareAndWriteLatest(applicationContext)
            withContext(Dispatchers.Main) {
                when (result) {
                    GlucoseCalendarWriter.PrepareResult.CREATED,
                    GlucoseCalendarWriter.PrepareResult.UPDATED,
                    GlucoseCalendarWriter.PrepareResult.READY_NO_READING -> {
                        setCalendarWritingSwitchChecked(true)
                        Toast.makeText(
                            this@PrimarySurface,
                            "写入日历已开启",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    GlucoseCalendarWriter.PrepareResult.NO_WRITABLE_CALENDAR -> {
                        disableCalendarWritingAfterFailure(
                            "没有找到可写入的日历，请先在系统日历中启用一个可写日历"
                        )
                    }
                    GlucoseCalendarWriter.PrepareResult.PERMISSION_MISSING -> {
                        disableCalendarWritingAfterFailure("需要允许日历权限，才能写入血糖")
                    }
                    GlucoseCalendarWriter.PrepareResult.FAILED -> {
                        disableCalendarWritingAfterFailure("暂时无法写入日历，请稍后重试")
                    }
                }
            }
        }
    }

    private fun disableCalendarWritingAfterFailure(message: String) {
        GlucoseCalendarWriter.setEnabled(this, false)
        setCalendarWritingSwitchChecked(false)
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun showCalendarWritingGuide() {
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_calendar_writing_guide)
        dialog.findViewById<TextView>(R.id.calendarWritingGuideCloseButton).setOnClickListener {
            dialog.dismiss()
        }
        dialog.showStyled()
    }


    private fun showAapsSetupGuide() {
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_aaps_guide)
        dialog.findViewById<TextView>(R.id.aapsGuideCloseButton).setOnClickListener { dialog.dismiss() }
        dialog.showStyled()
    }

    private fun showAapsEnableConfirmation(onEnabled: () -> Unit = {}) {
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_enable_aaps_broadcast)
        dialog.findViewById<TextView>(R.id.dialogCancelEnableAaps).setOnClickListener {
            setBroadcastSwitchChecked(false)
            dialog.dismiss()
        }
        dialog.findViewById<TextView>(R.id.dialogConfirmEnableAaps).setOnClickListener {
            AapsBroadcastSender.setEnabled(this, true)
            setBroadcastSwitchChecked(true)
            dialog.dismiss()
            onEnabled()
        }
        dialog.showStyled()
    }

    private fun showDisableBroadcastWarning() {
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_broadcast_warning)
        dialog.findViewById<TextView>(R.id.dialogKeepEnabled).setOnClickListener { dialog.dismiss() }
        dialog.findViewById<TextView>(R.id.dialogConfirmDisable).setOnClickListener {
            AapsBroadcastSender.setEnabled(this, false)
            setBroadcastSwitchChecked(false)
            dialog.dismiss()
        }
        dialog.showStyled()
    }

    private fun setBroadcastSwitchChecked(checked: Boolean) {
        updatingBroadcastSwitch = true
        binding.broadcastSwitch.isChecked = checked
        updatingBroadcastSwitch = false
    }

    private fun setCalendarWritingSwitchChecked(checked: Boolean) {
        updatingCalendarWritingSwitch = true
        binding.calendarWritingSwitch.isChecked = checked
        updatingCalendarWritingSwitch = false
    }


    private fun showGlucoseCorrectionDialog() {
        val sourcePackage = sourcePackageFor(selectedSource())
        val current = GlucoseCorrectionStore.configFor(this, sourcePackage)
        val latest = GlucoseNotificationStore.getLatestRealtime(this)
        val rawValue = latest?.let(GlucoseMeasurement::rawValueMmolL)
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_glucose_correction)

        val enabledCheck = dialog.findViewById<androidx.appcompat.widget.AppCompatCheckBox>(
            R.id.correctionEnabledCheck
        )
        val riskCheck = dialog.findViewById<androidx.appcompat.widget.AppCompatCheckBox>(
            R.id.correctionRiskCheck
        )
        val picker = dialog.findViewById<android.widget.NumberPicker>(R.id.correctionPicker)
        val dynamicValueText = dialog.findViewById<TextView>(R.id.correctionDynamicValueText)
        val aapsValueText = dialog.findViewById<TextView>(R.id.correctionAapsValueText)
        val confirm = dialog.findViewById<TextView>(R.id.correctionConfirm)
        val minimumTenths = (GlucoseCorrectionStore.MIN_OFFSET_MMOL_L * 10).roundToInt()
        val maximumTenths = (GlucoseCorrectionStore.MAX_OFFSET_MMOL_L * 10).roundToInt()
        picker.minValue = 0
        picker.maxValue = maximumTenths - minimumTenths
        picker.displayedValues = Array(picker.maxValue + 1) { index ->
            formatSignedOffset((minimumTenths + index) / 10.0)
        }
        picker.value = ((current.offsetMmolL * 10).roundToInt() - minimumTenths)
            .coerceIn(picker.minValue, picker.maxValue)
        picker.wrapSelectorWheel = false
        enabledCheck.isChecked = current.isEnabled()

        fun selectedOffset(): Double = (minimumTenths + picker.value) / 10.0
        fun renderPreview() {
            val enabled = enabledCheck.isChecked && selectedOffset() != 0.0
            picker.alpha = if (enabledCheck.isChecked) 1f else 0.45f
            picker.isEnabled = enabledCheck.isChecked
            dynamicValueText.text = rawValue?.let { "${formatGlucose(it)} mmol/L" }
                ?: "--.- mmol/L"
            val corrected = rawValue?.plus(selectedOffset())
            aapsValueText.text = when {
                rawValue == null -> "--.- mmol/L"
                !enabled -> "${formatGlucose(rawValue)} mmol/L"
                !ParsedGlucoseValidator.isValueInRange(corrected) -> "超出范围 · 将使用原始值"
                else -> "${formatGlucose(checkNotNull(corrected))} mmol/L"
            }
        }
        fun updateConfirmState() {
            confirm.isEnabled = riskCheck.isChecked
            confirm.alpha = if (riskCheck.isChecked) 1f else 0.45f
        }

        picker.setOnValueChangedListener { _, _, _ -> renderPreview() }
        enabledCheck.setOnCheckedChangeListener { _, _ -> renderPreview() }
        riskCheck.setOnCheckedChangeListener { _, _ -> updateConfirmState() }
        renderPreview()
        updateConfirmState()

        dialog.findViewById<TextView>(R.id.correctionCancel).setOnClickListener { dialog.dismiss() }
        confirm.setOnClickListener {
            if (!riskCheck.isChecked) return@setOnClickListener
            val saved = GlucoseCorrectionStore.save(
                this,
                sourcePackage,
                enabledCheck.isChecked,
                selectedOffset()
            )
            TrendUserEventStore.recordCorrectionChange(
                this,
                previousEnabled = current.enabled,
                previousOffsetMmolL = current.offsetMmolL,
                currentEnabled = saved.enabled,
                currentOffsetMmolL = saved.offsetMmolL,
                occurredAtMillis = saved.updatedAtMillis
            )
            BridgeEventStore.recordDetailed(
                this,
                "correction",
                "save_setting",
                "CONFIRMED",
                if (saved.enabled) "血糖值校准已启用" else "血糖值校准已关闭",
                mapOf(
                    "sourcePackage" to sourcePackage,
                    "enabled" to saved.enabled,
                    "offsetMmolL" to saved.offsetMmolL,
                    "effectiveFrom" to saved.updatedAtMillis,
                    "riskConfirmed" to true
                )
            )
            renderGlucose()
            AssistantPersistentStatusNotification.refreshFromWatchdog(
                this,
                "correction_setting_changed"
            )
            Toast.makeText(
                this,
                if (saved.enabled) {
                    "已保存，将从下一条血糖数据起应用"
                } else {
                    "校准已关闭，下一条数据将发送原始值"
                },
                Toast.LENGTH_LONG
            ).show()
            dialog.dismiss()
        }
        dialog.showStyled()
    }

    private fun setupRangePills() {
        fun apply(selected: TrendRange) {
            if (selected == currentRange) return
            currentRange = selected
            updateHomeOverlayControls(hasHomeBackground())
            updateChart()
        }
        binding.range1h.setOnClickListener { apply(TrendRange.H1) }
        binding.range3h.setOnClickListener { apply(TrendRange.H3) }
        binding.range6h.setOnClickListener { apply(TrendRange.H6) }
        binding.range12h.setOnClickListener { apply(TrendRange.H12) }
        binding.range24h.setOnClickListener { apply(TrendRange.H24) }
    }

    private fun setupChartInteraction() {
        binding.trendTitleText.setOnClickListener {
            startActivity(Intent(this, GlucoseReportActivity::class.java))
        }
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop.toFloat()
        val axisAutoHide = Runnable { binding.chartAxis.setInspectionActive(false) }
        var downX = 0f
        var downY = 0f
        var moved = false
        var dismissCandidate = false
        var holdingAmbientVisitor = false
        binding.trendChart.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    binding.trendChart.parent?.requestDisallowInterceptTouchEvent(true)
                    binding.chartAxis.removeCallbacks(axisAutoHide)
                    downX = event.x
                    downY = event.y
                    moved = false
                    holdingAmbientVisitor = binding.trendChart.holdAmbientVisitorAt(event.x, event.y)
                    dismissCandidate = binding.trendChart.isInspectionActive() &&
                        binding.trendChart.isBlankAt(event.x, event.y) &&
                        !holdingAmbientVisitor
                    if (!dismissCandidate && !holdingAmbientVisitor) {
                        binding.chartAxis.setInspectionActive(true)
                        binding.trendChart.selectAt(event.x, event.y)
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!holdingAmbientVisitor && hypot(event.x - downX, event.y - downY) > touchSlop) {
                        moved = true
                        dismissCandidate = false
                    }
                    if (!holdingAmbientVisitor && moved) {
                        binding.chartAxis.setInspectionActive(true)
                        binding.trendChart.selectAtX(event.x)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    binding.trendChart.parent?.requestDisallowInterceptTouchEvent(false)
                    if (holdingAmbientVisitor) {
                        binding.trendChart.releaseAmbientVisitor()
                        holdingAmbientVisitor = false
                    } else if (dismissCandidate && !moved) {
                        binding.trendChart.dismissInspection()
                        binding.chartAxis.setInspectionActive(false)
                    } else {
                        binding.trendChart.endInspection()
                        binding.chartAxis.postDelayed(axisAutoHide, 1_000L)
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    binding.trendChart.parent?.requestDisallowInterceptTouchEvent(false)
                    if (holdingAmbientVisitor) {
                        binding.trendChart.releaseAmbientVisitor()
                        holdingAmbientVisitor = false
                    } else {
                        binding.trendChart.endInspection()
                        binding.chartAxis.postDelayed(axisAutoHide, 1_000L)
                    }
                }
            }
            // Keep receiving the full gesture stream instead of handing MOVE events to a parent view.
            true
        }
    }

    private fun setupProfileEditing() {
        binding.thresholdCard.setOnClickListener { editTargetRange() }
        binding.glucoseAlertCard.setOnClickListener { editGlucoseAlert() }
        binding.profileAvatarButton.setOnClickListener { chooseProfileAvatar() }
        binding.profileDetailsButton.setOnClickListener { editProfileField("姓名") }
        binding.followSystemThemeSwitch.setOnCheckedChangeListener { _, checked ->
            if (updatingFollowSystemThemeSwitch) return@setOnCheckedChangeListener
            ThemePreferenceStore.setFollowsSystem(this, checked)
            recordSettingChanged("follow_system_theme", mapOf("enabled" to checked))
            FloatingGlucoseOverlayStore.notifyChanged(this)
            runCatching { GlucoseWidgetUpdater.refreshAll(this, "appearance_changed") }
            val mode = ThemePreferenceStore.resolveNightMode(checked)
            if (AppCompatDelegate.getDefaultNightMode() != mode) {
                AppCompatDelegate.setDefaultNightMode(mode)
            }
        }
        binding.followSystemThemeSetting.setOnClickListener {
            binding.followSystemThemeSwitch.isChecked = !binding.followSystemThemeSwitch.isChecked
        }
        binding.floatingOverlaySwitch.setOnCheckedChangeListener { _, checked ->
            if (updatingFloatingOverlaySwitch) return@setOnCheckedChangeListener
            if (checked) requestFloatingOverlayEnable() else disableFloatingOverlay()
        }
        binding.floatingOverlaySetting.setOnClickListener {
            showFloatingOverlayBackgroundSettings()
        }
        binding.floatingOverlayBackgroundResetButton.setOnClickListener {
            resetFloatingOverlayBackground()
        }
        binding.profileGlucoseBackgroundSetting.setOnClickListener { choosePersonalImage(PersonalImageTarget.T1) }
        binding.profileAppIconSetting.setOnClickListener { choosePersonalImage(PersonalImageTarget.T2) }
        binding.profileWidgetGuideSetting.setOnClickListener {
            startActivity(Intent(this, WidgetGuideActivity::class.java))
        }
        binding.profileWidgetBackgroundSetting.setOnClickListener {
            showWidgetBackgroundSizeDialog()
        }
        binding.profileWidgetBackgroundResetButton.setOnClickListener {
            showWidgetBackgroundResetDialog()
        }
        binding.profileAppIconAddToHomeButton.setOnClickListener { onAddAppIconToHomeClicked() }
        binding.profileGlucoseBackgroundResetButton.setOnClickListener { resetPersonalImage(PersonalImageTarget.T1) }
        binding.profileAppIconResetButton.setOnClickListener { resetPersonalImage(PersonalImageTarget.T2) }
    }

    private fun showWidgetBackgroundSizeDialog() {
        showWidgetKindDialog(
            title = "编辑小组件背景",
            kinds = GlucoseWidgetKind.values().toList(),
            reset = false,
            onSelected = ::openWidgetBackgroundSettings
        )
    }

    private fun openWidgetBackgroundSettings(kind: GlucoseWidgetKind) {
        startActivity(
            Intent(this, GlucoseWidgetConfigurationActivity::class.java).apply {
                putExtra(GlucoseWidgetConfigurationActivity.EXTRA_WIDGET_KIND, kind.name)
                putExtra(GlucoseWidgetConfigurationActivity.EXTRA_EDIT_KIND_DEFAULT, true)
            }
        )
    }

    private fun showWidgetBackgroundResetDialog() {
        val configuredKinds = GlucoseWidgetKind.values().filter { kind ->
            GlucoseWidgetBackgroundStore.hasBackgroundForKind(this, kind)
        }
        if (configuredKinds.isEmpty()) {
            renderWidgetBackgroundSettings()
            return
        }
        showWidgetKindDialog(
            title = "重置小组件背景",
            kinds = configuredKinds,
            reset = true,
            onSelected = ::resetWidgetBackground
        )
    }

    private fun showWidgetKindDialog(
        title: String,
        kinds: List<GlucoseWidgetKind>,
        reset: Boolean,
        onSelected: (GlucoseWidgetKind) -> Unit
    ) {
        val density = resources.displayMetrics.density
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_choice)
        dialog.findViewById<TextView>(R.id.dialogTitle).text = title
        val rows = dialog.findViewById<LinearLayout>(R.id.choiceRows)
        kinds.forEach { kind ->
            val size = if (kind == GlucoseWidgetKind.COMPACT) "2×2 卡片" else "4×2 卡片"
            val description = if (reset) {
                "恢复默认渐变，不会删除桌面小组件"
            } else if (kind == GlucoseWidgetKind.COMPACT) {
                "当前血糖与状态"
            } else {
                "当前血糖与三小时趋势"
            }
            rows.addView(LinearLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (68 * density).toInt()
                ).apply { bottomMargin = (8 * density).toInt() }
                background = ContextCompat.getDrawable(
                    this@PrimarySurface,
                    R.drawable.bg_dialog_choice_row
                )
                gravity = Gravity.CENTER_VERTICAL
                orientation = LinearLayout.VERTICAL
                setPadding((16 * density).toInt(), 0, (16 * density).toInt(), 0)
                addView(TextView(this@PrimarySurface).apply {
                    text = size
                    textSize = 15f
                    typeface = ResourcesCompat.getFont(this@PrimarySurface, R.font.manrope_semibold)
                    setTextColor(ContextCompat.getColor(this@PrimarySurface, R.color.text_primary))
                })
                addView(TextView(this@PrimarySurface).apply {
                    text = description
                    textSize = 12f
                    typeface = ResourcesCompat.getFont(this@PrimarySurface, R.font.manrope_regular)
                    setTextColor(ContextCompat.getColor(this@PrimarySurface, R.color.text_muted_alt))
                })
                setOnClickListener {
                    dialog.dismiss()
                    onSelected(kind)
                }
            })
        }
        dialog.findViewById<TextView>(R.id.dialogCancel).setOnClickListener { dialog.dismiss() }
        dialog.showStyled()
    }

    private fun resetWidgetBackground(kind: GlucoseWidgetKind) {
        GlucoseWidgetBackgroundStore.clearForKind(this, kind)
        GlucoseWidgetUpdater.refreshAll(this, trigger = "widget_background_reset_${kind.name}")
        renderWidgetBackgroundSettings()
        val size = if (kind == GlucoseWidgetKind.COMPACT) "2×2" else "4×2"
        Toast.makeText(this, "${size}卡片已恢复默认背景", Toast.LENGTH_SHORT).show()
    }

    private fun requestFloatingOverlayEnable() {
        if (Settings.canDrawOverlays(this)) {
            enableFloatingOverlay()
            return
        }
        updatingFloatingOverlaySwitch = true
        binding.floatingOverlaySwitch.isChecked = false
        updatingFloatingOverlaySwitch = false
        val dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(R.layout.dialog_permission_explanation)
        }
        dialog.findViewById<TextView>(R.id.permissionExplanationTitle).text = "允许显示悬浮球"
        dialog.findViewById<TextView>(R.id.permissionExplanationContent).text =
            "开启后，当前血糖会显示在其他应用上方。你可以随时回到这里关闭。"
        dialog.findViewById<TextView>(R.id.permissionExplanationDismiss).apply {
            text = "暂不开启"
            setOnClickListener { dialog.dismiss() }
        }
        dialog.findViewById<TextView>(R.id.permissionExplanationSettings).apply {
            text = "去开启"
            setOnClickListener {
                dialog.dismiss()
                pendingFloatingOverlayPermissionRequest = true
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                runCatching { floatingOverlayPermissionLauncher.launch(intent) }
                    .onFailure {
                        floatingOverlayPermissionLauncher.launch(
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                        )
                    }
            }
        }
        dialog.showStyled()
    }

    private fun completeFloatingOverlayPermissionRequest() {
        if (!pendingFloatingOverlayPermissionRequest) return
        pendingFloatingOverlayPermissionRequest = false
        if (Settings.canDrawOverlays(this)) {
            enableFloatingOverlay()
            Toast.makeText(this, "悬浮球已开启", Toast.LENGTH_SHORT).show()
        } else {
            FloatingGlucoseOverlayStore.setEnabled(this, false)
            FloatingGlucoseOverlayStore.notifyChanged(this)
            renderFloatingOverlaySettings()
            Toast.makeText(this, "未开启显示权限，悬浮球保持关闭", Toast.LENGTH_SHORT).show()
        }
    }

    private fun enableFloatingOverlay() {
        FloatingGlucoseOverlayStore.setEnabled(this, true)
        FloatingGlucoseOverlayStore.notifyChanged(this)
        RuntimeService.start(this, "floating_overlay_enabled")
        recordSettingChanged("floating_overlay", mapOf("enabled" to true))
        renderFloatingOverlaySettings()
    }

    private fun disableFloatingOverlay() {
        FloatingGlucoseOverlayStore.setEnabled(this, false)
        FloatingGlucoseOverlayStore.notifyChanged(this)
        RuntimeService.start(this, "floating_overlay_disabled")
        recordSettingChanged("floating_overlay", mapOf("enabled" to false))
        renderFloatingOverlaySettings()
    }

    private fun renderFloatingOverlaySettings() {
        updatingFollowSystemThemeSwitch = true
        binding.followSystemThemeSwitch.isChecked = ThemePreferenceStore.followsSystem(this)
        updatingFollowSystemThemeSwitch = false
        val enabled = FloatingGlucoseOverlayStore.isEnabled(this)
        val permissionGranted = Settings.canDrawOverlays(this)
        updatingFloatingOverlaySwitch = true
        binding.floatingOverlaySwitch.isChecked = enabled && permissionGranted
        updatingFloatingOverlaySwitch = false
        val transparencyPercent = FloatingGlucoseOverlayStore
            .backgroundTransparencyPercent(this)
        val opacity = BackgroundTransparency.opacityAlpha(transparencyPercent) / 255f
        binding.floatingOverlayOpacitySummary.text = "背景透明度 ${transparencyPercent}%"
        val file = FloatingGlucoseOverlayStore.backgroundFile(this)
        val bitmap = file.takeIf(File::isFile)?.let(::decodePreviewBitmap)
        if (bitmap != null) {
            binding.floatingOverlayBackgroundPreview.setImageBitmap(bitmap)
            binding.floatingOverlayBackgroundPreview.alpha = opacity
            binding.floatingOverlayBackgroundPreview.visibility = View.VISIBLE
            binding.floatingOverlayPreviewDefault.visibility = View.GONE
            binding.floatingOverlayBackgroundPlaceholder.visibility = View.GONE
            binding.floatingOverlayBackgroundResetButton.visibility = View.VISIBLE
        } else {
            binding.floatingOverlayBackgroundPreview.setImageDrawable(null)
            binding.floatingOverlayBackgroundPreview.visibility = View.GONE
            binding.floatingOverlayPreviewDefault.alpha = opacity
            binding.floatingOverlayPreviewDefault.visibility = View.VISIBLE
            binding.floatingOverlayBackgroundPlaceholder.visibility = View.VISIBLE
            binding.floatingOverlayBackgroundResetButton.visibility = View.GONE
        }
    }

    private fun showFloatingOverlayBackgroundSettings() {
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_floating_overlay_background)
        val defaultPreview = dialog.findViewById<ImageView>(R.id.floatingOpacityPreviewDefault)
        val photoPreview = dialog.findViewById<ImageView>(R.id.floatingOpacityPreviewPhoto)
        val value = dialog.findViewById<TextView>(R.id.floatingOpacityValue)
        val slider = dialog.findViewById<SeekBar>(R.id.floatingOpacitySlider)
        val done = dialog.findViewById<TextView>(R.id.floatingOpacityDone)
        val photo = FloatingGlucoseOverlayStore.backgroundFile(this)
            .takeIf(File::isFile)
            ?.let(::decodePreviewBitmap)
        if (photo != null) {
            photoPreview.setImageBitmap(photo)
            photoPreview.visibility = View.VISIBLE
            defaultPreview.visibility = View.GONE
        }
        var appliedPercent = FloatingGlucoseOverlayStore.backgroundTransparencyPercent(this)
        var pendingPercent = appliedPercent
        fun renderTransparency(percent: Int) {
            val clamped = BackgroundTransparency.clamp(percent)
            val opacity = BackgroundTransparency.opacityAlpha(clamped) / 255f
            value.text = "背景透明度：${clamped}%"
            defaultPreview.alpha = opacity
            photoPreview.alpha = opacity
        }
        fun applyPendingTransparency() {
            if (pendingPercent == appliedPercent) return
            FloatingGlucoseOverlayStore.setBackgroundTransparencyPercent(
                this@PrimarySurface,
                pendingPercent
            )
            FloatingGlucoseOverlayStore.notifyChanged(this@PrimarySurface)
            appliedPercent = pendingPercent
            recordSettingChanged(
                "floating_overlay_background_transparency",
                mapOf("percent" to pendingPercent)
            )
        }
        slider.progress = pendingPercent
        renderTransparency(slider.progress)
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                renderTransparency(progress)
                if (fromUser) pendingPercent = BackgroundTransparency.clamp(progress)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                applyPendingTransparency()
            }
        })
        dialog.findViewById<TextView>(R.id.floatingOpacityChoosePhoto).setOnClickListener {
            applyPendingTransparency()
            dialog.dismiss()
            choosePersonalImage(PersonalImageTarget.T3)
        }
        done.setOnClickListener {
            done.apply {
                isEnabled = false
                isClickable = false
                text = "✓ 已保存"
            }
            applyPendingTransparency()
            done.postDelayed({
                if (!isFinishing && !isDestroyed) {
                    Toast.makeText(
                        this@PrimarySurface,
                        "悬浮球设置已保存",
                        Toast.LENGTH_SHORT
                    ).show()
                    dialog.dismiss()
                }
            }, FLOATING_SAVE_CONFIRMATION_MILLIS)
        }
        dialog.setOnDismissListener {
            renderFloatingOverlaySettings()
            photo?.recycle()
        }
        dialog.showStyled()
    }

    private fun resetFloatingOverlayBackground() {
        val file = FloatingGlucoseOverlayStore.backgroundFile(this)
        if (file.isFile && !file.delete()) {
            Toast.makeText(this, "恢复失败，请稍后重试", Toast.LENGTH_SHORT).show()
            return
        }
        FloatingGlucoseOverlayStore.notifyChanged(this)
        recordSettingChanged("floating_overlay_background", mapOf("configured" to false))
        renderFloatingOverlaySettings()
        Toast.makeText(this, "已恢复默认背景", Toast.LENGTH_SHORT).show()
    }


    private fun showPersonalizationGuide(step: Int? = null) {
        val profile = UserPreferencesStore.profile(this)
        val avatarReady = profile.avatarPath.takeIf { it.isNotBlank() }?.let(::File)?.isFile == true
        val backgroundReady = profile.glucoseBackgroundPath.takeIf { it.isNotBlank() }?.let(::File)?.isFile == true
        val currentStep = step ?: if (!avatarReady) 1 else 2
        if (currentStep == 2 && backgroundReady) return

        val isAvatarStep = currentStep == 1
        val target = if (isAvatarStep) PersonalImageTarget.T0 else PersonalImageTarget.T1
        val dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(R.layout.dialog_personalization_guide)
            setCancelable(true)
            findViewById<TextView>(R.id.personalizationGuideProgress).text = if (isAvatarStep) "完善主页  1 / 2" else "完善主页  2 / 2"
            findViewById<TextView>(R.id.personalizationGuideTitle).text = if (isAvatarStep) "先选择一个头像" else "再添加血糖背景"
            findViewById<TextView>(R.id.personalizationGuideDescription).apply {
                text = if (isAvatarStep) "头像将展示在个人资料" else ""
                visibility = if (isAvatarStep) View.VISIBLE else View.GONE
            }
            findViewById<TextView>(R.id.personalizationGuideSkip).apply {
                text = "暂不设置"
                setOnClickListener { dismiss() }
            }
            findViewById<TextView>(R.id.personalizationGuideChoose).apply {
                text = if (isAvatarStep) "设置头像" else "设置血糖背景"
                setOnClickListener {
                pendingPersonalizationGuideStep = if (isAvatarStep) 2 else null
                dismiss()
                choosePersonalImage(target)
                }
            }
        }
        dialog.showStyled()
    }

    private fun chooseProfileAvatar() {
        choosePersonalImage(PersonalImageTarget.T0)
    }

    private fun advancePersonalizationGuideIfNeeded() {
        val nextStep = pendingPersonalizationGuideStep ?: return
        pendingPersonalizationGuideStep = null
        binding.root.post { showPersonalizationGuide(nextStep) }
    }

    private fun ensureNotificationAccessForAction(): Boolean {
        if (isNotificationListenerEnabled(this)) return true
        showNotificationAccessRequiredIfNeeded()
        return false
    }

    private fun choosePersonalImage(target: PersonalImageTarget) {
        if (!ensureNotificationAccessForAction()) return
        pendingImageTarget = target
        val access = AppPermissionState.mediaAccess(this)
        val source = "personal_image_${target.name.lowercase(Locale.US)}"
        if (access == AppPermissionState.MediaAccess.FULL) {
            PermissionDiagnostics.record(
                this,
                "FULL_IMAGE_ACCESS",
                "already_granted",
                "GRANTED",
                source,
                beforeState = access.name,
                afterState = access.name
            )
            launchImagePicker()
            return
        }
        PermissionDiagnostics.record(
            this,
            "FULL_IMAGE_ACCESS",
            "request_started",
            "STARTED",
            source,
            beforeState = access.name
        )
        mediaPermissionLauncher.launch(AppPermissionState.mediaRequestPermissions())
    }

    private fun handlePickedImage(uri: android.net.Uri) {
        when (pendingImageTarget) {
            PersonalImageTarget.T0,
            PersonalImageTarget.T2,
            PersonalImageTarget.T1 -> showImageCropDialog(uri, pendingImageTarget)
            PersonalImageTarget.T3 ->
                showFloatingOverlayFaceCrop(uri)
        }
    }

    private fun launchImagePicker() {
        val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        runCatching {
            pickVisualMediaLauncher.launch(request)
        }.onFailure {
            openDocumentLauncher.launch(arrayOf("image/*"))
        }
    }

    private fun onAddAppIconToHomeClicked() {
        if (!ensureNotificationAccessForAction()) return
        val iconFile = UserPreferencesStore.profile(this).appIconPath
            .takeIf { it.isNotBlank() }
            ?.let(::File)
            ?.takeIf(File::isFile)
        if (iconFile != null) {
            showAddShortcutConfirmationDialog(iconFile)
        } else {
            choosePersonalImage(PersonalImageTarget.T2)
        }
    }

    private fun saveSelectedPersonalImage(uri: android.net.Uri, target: PersonalImageTarget) {
        runCatching {
            val imageDirectory = File(filesDir, "personalization").apply { mkdirs() }
            val imageFile = File(imageDirectory, target.fileName)
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(imageFile).use { output -> input.copyTo(output) }
            } ?: error("无法读取所选图片")
            val profile = when (target) {
                PersonalImageTarget.T0 -> UserPreferencesStore.profile(this).copy(avatarPath = imageFile.absolutePath)
                PersonalImageTarget.T1 -> UserPreferencesStore.profile(this).copy(glucoseBackgroundPath = imageFile.absolutePath)
                PersonalImageTarget.T2 -> UserPreferencesStore.profile(this).copy(
                    appIconPath = imageFile.absolutePath,
                    appIconShortcutAdded = false
                )
                PersonalImageTarget.T3 ->
                    error("悬浮球背景需要先裁剪")
            }
            UserPreferencesStore.saveProfile(this, profile)
            if (target == PersonalImageTarget.T1) {
                loadedHomeBackgroundSignature = null
            }
            recordPersonalImageChange(target, imageFile)
            if (target == PersonalImageTarget.T2) {
                onAppIconSaved(imageFile)
            } else {
                renderGlucose()
            }
            renderFirstRunOnboarding()
            advancePersonalizationGuideIfNeeded()
        }.onFailure { error ->
            recordSettingChanged(
                "personal_image_save",
                mapOf("target" to target.name, "outcome" to "FAILED", "errorClass" to error.javaClass.name, "message" to error.message)
            )
            Toast.makeText(this, "图片保存失败，请重新选择", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showFloatingOverlayFaceCrop(uri: android.net.Uri) {
        Toast.makeText(this, "正在定位照片中的人脸", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch(Dispatchers.IO) {
            val source = decodeFloatingOverlaySource(uri)
            val face = source?.let(PortraitFocusAnalyzer::strongestFace)
            val focus = if (source != null && face != null) {
                FloatingOverlayFaceCrop.suggestedBoundsFromEyes(
                    imageWidth = source.width,
                    imageHeight = source.height,
                    eyeMidpointX = face.centerX,
                    eyeMidpointY = face.eyeLineY,
                    eyeDistance = face.eyeDistance
                )
            } else if (source != null) {
                FloatingOverlayFaceCrop.centeredFallback(source.width, source.height)
            } else {
                null
            }
            withContext(Dispatchers.Main) {
                if (source == null) {
                    Toast.makeText(
                        this@PrimarySurface,
                        "图片读取失败，请重新选择",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@withContext
                }
                showFloatingOverlayCropDialog(
                    source = source,
                    focusBounds = requireNotNull(focus),
                    faceDetected = face != null
                )
            }
        }
    }

    private fun decodeFloatingOverlaySource(uri: Uri): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                var sampleSize = 1
                while (info.size.width / sampleSize > FLOATING_OVERLAY_SOURCE_MAX_SIZE ||
                    info.size.height / sampleSize > FLOATING_OVERLAY_SOURCE_MAX_SIZE
                ) {
                    sampleSize *= 2
                }
                decoder.setTargetSampleSize(sampleSize)
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > FLOATING_OVERLAY_SOURCE_MAX_SIZE ||
                bounds.outHeight / sampleSize > FLOATING_OVERLAY_SOURCE_MAX_SIZE
            ) {
                sampleSize *= 2
            }
            contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(
                    it,
                    null,
                    BitmapFactory.Options().apply {
                        inSampleSize = sampleSize
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                )
            }
        }
    }.getOrNull()

    private fun showFloatingOverlayCropDialog(
        source: Bitmap,
        focusBounds: RectF,
        faceDetected: Boolean
    ) {
        val density = resources.displayMetrics.density
        lateinit var dialog: Dialog
        val cropView = IconCropView(this, FloatingGlucoseOverlayStore.ASPECT_RATIO).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (300 * density).roundToInt()
            )
            setBitmap(source)
            post { fitNormalizedBounds(focusBounds) }
        }
        val dialogLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                (18 * density).roundToInt(),
                (18 * density).roundToInt(),
                (18 * density).roundToInt(),
                (12 * density).roundToInt()
            )
            setBackgroundColor(ContextCompat.getColor(this@PrimarySurface, R.color.surface))
            addView(TextView(this@PrimarySurface).apply {
                text = "裁剪悬浮球背景"
                setTextColor(ContextCompat.getColor(this@PrimarySurface, R.color.text_primary))
                textSize = 20f
                typeface = ResourcesCompat.getFont(this@PrimarySurface, R.font.manrope_semibold)
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, (8 * density).roundToInt())
            })
            addView(TextView(this@PrimarySurface).apply {
                text = if (faceDetected) {
                    "已自动定位人脸，可拖动或双指缩放微调"
                } else {
                    "没有识别到清晰人脸，可手动调整或重新选择"
                }
                setTextColor(
                    ContextCompat.getColor(
                        this@PrimarySurface,
                        if (faceDetected) R.color.green_ink else R.color.text_muted_alt
                    )
                )
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, (12 * density).roundToInt())
            })
            addView(cropView)
            addView(LinearLayout(this@PrimarySurface).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                addView(TextView(this@PrimarySurface).apply {
                    text = "取消"
                    textSize = 14f
                    setTextColor(ContextCompat.getColor(this@PrimarySurface, R.color.text_muted_alt))
                    setPadding(
                        (16 * density).roundToInt(),
                        (12 * density).roundToInt(),
                        (16 * density).roundToInt(),
                        (12 * density).roundToInt()
                    )
                    setOnClickListener { dialog.dismiss() }
                })
                addView(TextView(this@PrimarySurface).apply {
                    text = "使用此区域"
                    textSize = 14f
                    setTextColor(ContextCompat.getColor(this@PrimarySurface, R.color.green_primary))
                    setPadding(
                        (16 * density).roundToInt(),
                        (12 * density).roundToInt(),
                        (8 * density).roundToInt(),
                        (12 * density).roundToInt()
                    )
                    setOnClickListener {
                        cropView.croppedBitmap(720, 264)?.let { cropped ->
                            saveFloatingOverlayBackground(cropped)
                            dialog.dismiss()
                        }
                    }
                })
            })
        }
        dialog = Dialog(this)
        dialog.setContentView(dialogLayout)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94f).roundToInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
    }

    private fun saveFloatingOverlayBackground(bitmap: Bitmap) {
        runCatching {
            val file = FloatingGlucoseOverlayStore.backgroundFile(this)
            file.parentFile?.mkdirs()
            FileOutputStream(file).use { output ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            }
            FloatingGlucoseOverlayStore.notifyChanged(this)
            recordSettingChanged(
                "floating_overlay_background",
                mapOf("configured" to true, "storedLocally" to true)
            )
            renderFloatingOverlaySettings()
        }.onSuccess {
            Toast.makeText(this, "悬浮球背景已保存", Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(this, "图片保存失败，请重新选择", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showImageCropDialog(uri: android.net.Uri, target: PersonalImageTarget) {
        val source = runCatching {
            contentResolver.openInputStream(uri)?.use(BitmapFactory::decodeStream)
        }.getOrNull()
        if (source == null) {
            Toast.makeText(this, "图片读取失败，请重新选择", Toast.LENGTH_SHORT).show()
            return
        }

        val density = resources.displayMetrics.density
        lateinit var dialog: Dialog
        val isBackground = target == PersonalImageTarget.T1
        val backgroundHeight = binding.mainContentContainer.height
            .takeIf { it > 0 }
            ?: resources.displayMetrics.heightPixels
        val backgroundRatio = resources.displayMetrics.widthPixels.toFloat() / backgroundHeight
        val detectedContentBounds = BackgroundContrastAnalyzer.contentBounds(source)
        val detectedMatte = detectedContentBounds.left > 0.001f ||
            detectedContentBounds.top > 0.001f ||
            detectedContentBounds.right < 0.999f ||
            detectedContentBounds.bottom < 0.999f
        val portraitFocus = if (isBackground) {
            PortraitFocusAnalyzer.Result(detectedContentBounds, false)
        } else {
            PortraitFocusAnalyzer.analyze(source, detectedContentBounds)
        }
        val cropView = IconCropView(this, if (isBackground) backgroundRatio else 1f).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                ((if (isBackground) 480 else 430) * density).roundToInt()
            )
            setBitmap(source)
            if ((isBackground && detectedMatte) || !isBackground) {
                post { fitNormalizedBounds(portraitFocus.bounds) }
            }
        }
        val dialogLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((18 * density).roundToInt(), (18 * density).roundToInt(), (18 * density).roundToInt(), (12 * density).roundToInt())
            setBackgroundColor(ContextCompat.getColor(this@PrimarySurface, R.color.surface))
            addView(TextView(this@PrimarySurface).apply {
                text = if (isBackground) "裁剪血糖背景" else if (target == PersonalImageTarget.T0) "裁剪头像" else "裁剪桌面图标"
                setTextColor(ContextCompat.getColor(this@PrimarySurface, R.color.text_primary))
                textSize = 20f
                typeface = ResourcesCompat.getFont(this@PrimarySurface, R.font.manrope_semibold)
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, (6 * density).roundToInt())
            })
            if (isBackground) {
                addView(TextView(this@PrimarySurface).apply {
                    text = "请将人物主体完整放进绿色长方形框内"
                    setTextColor(ContextCompat.getColor(this@PrimarySurface, R.color.text_secondary))
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setPadding(0, 0, 0, (12 * density).roundToInt())
                })
                addView(TextView(this@PrimarySurface).apply {
                    text = if (detectedMatte) {
                        "已自动排除识别到的黑边 · 框外内容不会进入血糖页"
                    } else {
                        "绿色框内将铺满血糖页 · 框外内容会被裁掉"
                    }
                    setTextColor(ContextCompat.getColor(this@PrimarySurface, R.color.green_ink))
                    textSize = 12f
                    gravity = Gravity.CENTER
                    background = roundedOverlay(Color.parseColor("#EAF8F2"), 12f)
                    setPadding(
                        (12 * density).roundToInt(),
                        (9 * density).roundToInt(),
                        (12 * density).roundToInt(),
                        (9 * density).roundToInt()
                    )
                }, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = (12 * density).roundToInt()
                })
            }
            addView(cropView)
            addView(TextView(this@PrimarySurface).apply {
                text = when (target) {
                    PersonalImageTarget.T0 -> if (portraitFocus.faceDetected) {
                        "已自动定位人物头像 · 可拖动或双指缩放微调"
                    } else if (detectedMatte) {
                        "已自动排除黑边 · 可拖动或双指缩放微调"
                    } else {
                        "拖动或双指缩放，选择头像主体"
                    }
                    PersonalImageTarget.T2 -> if (portraitFocus.faceDetected) {
                        "已自动定位人物主体 · 可拖动或双指缩放微调"
                    } else if (detectedMatte) {
                        "已自动排除黑边 · 可拖动或双指缩放微调"
                    } else {
                        "拖动或双指缩放，选择图标主体"
                    }
                    PersonalImageTarget.T1 -> "拖动调整人物位置 · 双指缩放 · 不要把黑边留在框内"
                    PersonalImageTarget.T3 ->
                        "已自动定位人脸 · 可拖动或双指缩放微调"
                }
                setTextColor(ContextCompat.getColor(this@PrimarySurface, R.color.text_muted_alt))
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(0, (10 * density).roundToInt(), 0, (4 * density).roundToInt())
            })
            addView(LinearLayout(this@PrimarySurface).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                if (isBackground) {
                    addView(TextView(this@PrimarySurface).apply {
                        text = "自动去黑边"
                        textSize = 14f
                        setTextColor(ContextCompat.getColor(this@PrimarySurface, R.color.green_primary))
                        setPadding(
                            (8 * density).roundToInt(),
                            (12 * density).roundToInt(),
                            (8 * density).roundToInt(),
                            (12 * density).roundToInt()
                        )
                        setOnClickListener {
                            cropView.fitNormalizedBounds(detectedContentBounds)
                        }
                    })
                }
                addView(TextView(this@PrimarySurface).apply {
                    text = "取消"
                    textSize = 14f
                    setTextColor(ContextCompat.getColor(this@PrimarySurface, R.color.text_muted_alt))
                    setPadding((16 * density).roundToInt(), (12 * density).roundToInt(), (16 * density).roundToInt(), (12 * density).roundToInt())
                    setOnClickListener { dialog.dismiss() }
                })
                addView(TextView(this@PrimarySurface).apply {
                    text = "使用此区域"
                    textSize = 14f
                    setTextColor(ContextCompat.getColor(this@PrimarySurface, R.color.green_primary))
                    setPadding((16 * density).roundToInt(), (12 * density).roundToInt(), (8 * density).roundToInt(), (12 * density).roundToInt())
                    setOnClickListener {
                        val outputWidth = if (isBackground) 1080 else 768
                        val outputHeight = if (isBackground) {
                            (outputWidth / backgroundRatio).roundToInt()
                        } else {
                            outputWidth
                        }
                        cropView.croppedBitmap(outputWidth, outputHeight)?.let { cropped ->
                            saveSelectedCroppedImage(cropped, target)
                            dialog.dismiss()
                        }
                    }
                })
            })
        }
        dialog = Dialog(this)
        dialog.setContentView(dialogLayout)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94f).roundToInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94f).roundToInt(),
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
    }

    private fun saveSelectedCroppedImage(bitmap: Bitmap, target: PersonalImageTarget) {
        if (target == PersonalImageTarget.T3) {
            saveFloatingOverlayBackground(bitmap)
            return
        }
        runCatching {
            val imageDirectory = File(filesDir, "personalization").apply { mkdirs() }
            val imageFile = File(imageDirectory, target.fileName)
            FileOutputStream(imageFile).use { output ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            }
            val profile = when (target) {
                PersonalImageTarget.T0 -> UserPreferencesStore.profile(this).copy(avatarPath = imageFile.absolutePath)
                PersonalImageTarget.T1 -> UserPreferencesStore.profile(this).copy(glucoseBackgroundPath = imageFile.absolutePath)
                PersonalImageTarget.T2 -> UserPreferencesStore.profile(this).copy(
                    appIconPath = imageFile.absolutePath,
                    appIconShortcutAdded = false
                )
                PersonalImageTarget.T3 ->
                    error("悬浮球背景已由本地流程处理")
            }
            UserPreferencesStore.saveProfile(this, profile)
            if (target == PersonalImageTarget.T1) {
                loadedHomeBackgroundSignature = null
            }
            recordPersonalImageChange(target, imageFile)
            if (target == PersonalImageTarget.T2) {
                onAppIconSaved(imageFile)
            } else {
                renderGlucose()
            }
            renderFirstRunOnboarding()
            advancePersonalizationGuideIfNeeded()
        }.onFailure { error ->
            val name = when (target) {
                PersonalImageTarget.T0 -> "头像"
                PersonalImageTarget.T2 -> "图标"
                PersonalImageTarget.T1 -> "血糖背景"
                PersonalImageTarget.T3 -> "悬浮球背景"
            }
            recordSettingChanged(
                "personal_image_save",
                mapOf("target" to target.name, "outcome" to "FAILED", "errorClass" to error.javaClass.name, "message" to error.message)
            )
            Toast.makeText(this, "${name}保存失败，请重新选择", Toast.LENGTH_SHORT).show()
        }
    }

    private fun onAppIconSaved(iconFile: File) {
        renderGlucose()
        showAddShortcutConfirmationDialog(iconFile)
    }

    private fun recordPersonalImageChange(target: PersonalImageTarget, file: File) {
        if (target == PersonalImageTarget.T3) return
        recordSettingChanged(
            "personal_image_changed",
            mapOf("target" to target.name, "fileSize" to file.length())
        )
    }

    private fun showAddShortcutConfirmationDialog(iconFile: File) {
        if (!isShortcutPinningSupported()) {
            Toast.makeText(this, "当前桌面不支持创建快捷方式，图标已保存在应用内", Toast.LENGTH_LONG).show()
            return
        }
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_add_shortcut)
        dialog.findViewById<TextView>(R.id.dialogShortcutLater).setOnClickListener { dialog.dismiss() }
        dialog.findViewById<TextView>(R.id.dialogShortcutConfirm).setOnClickListener {
            dialog.dismiss()
            createPinnedShortcut(iconFile)
        }
        dialog.showStyled()
    }

    private fun isShortcutPinningSupported(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return getSystemService(ShortcutManager::class.java)?.isRequestPinShortcutSupported == true
    }

    private fun renderProfileAvatar(profile: UserProfile) {
        val avatarFile = profile.avatarPath.takeIf { it.isNotBlank() }?.let(::File)
        val bitmap = avatarFile?.takeIf(File::isFile)?.let(::decodePreviewBitmap)
        if (bitmap != null) {
            binding.settingsProfileAvatarImage.setImageBitmap(bitmap)
            binding.settingsProfileAvatarImage.visibility = View.VISIBLE
            binding.settingsProfileDefaultIcon.visibility = View.GONE
            binding.profileAvatarImage.setImageBitmap(bitmap)
            binding.profileAvatarImage.visibility = View.VISIBLE
            binding.profileAvatarInitial.visibility = View.GONE
            binding.profileAvatarEditHint.visibility = View.GONE
        } else {
            binding.settingsProfileAvatarImage.setImageDrawable(null)
            binding.settingsProfileAvatarImage.visibility = View.GONE
            binding.settingsProfileDefaultIcon.visibility = View.VISIBLE
            binding.profileAvatarImage.setImageDrawable(null)
            binding.profileAvatarImage.visibility = View.GONE
            binding.profileAvatarInitial.visibility = View.VISIBLE
            binding.profileAvatarEditHint.visibility = View.VISIBLE
        }
    }

    private fun renderPersonalizationPreviews(profile: UserProfile) {
        renderImagePreview(
            profile.glucoseBackgroundPath,
            binding.profileGlucoseBackgroundPreview,
            binding.profileGlucoseBackgroundPlaceholder,
            binding.profileGlucoseBackgroundEditHint,
            binding.profileGlucoseBackgroundResetButton
        )
        renderImagePreview(
            profile.appIconPath,
            binding.profileAppIconPreview,
            binding.profileAppIconPlaceholder,
            binding.profileAppIconEditHint
        )
        renderAppIconActions(profile)
        renderWidgetBackgroundSettings()
    }

    private fun renderWidgetBackgroundSettings() {
        val compactTransparency = GlucoseWidgetBackgroundStore.transparencyPercentForKind(
            this,
            GlucoseWidgetKind.COMPACT
        )
        val wideTransparency = GlucoseWidgetBackgroundStore.transparencyPercentForKind(
            this,
            GlucoseWidgetKind.WIDE
        )
        binding.profileWidgetTransparencySummary.text =
            "背景透明度 2×2 ${compactTransparency}% · 4×2 ${wideTransparency}%"
        val compactSignature = GlucoseWidgetBackgroundStore.previewSignatureForKind(
            this,
            GlucoseWidgetKind.COMPACT
        )
        val wideSignature = GlucoseWidgetBackgroundStore.previewSignatureForKind(
            this,
            GlucoseWidgetKind.WIDE
        )
        val signature = "$compactSignature|$wideSignature"
        val cached = widgetPreviewBitmap?.takeIf {
            widgetPreviewSignature == signature && !it.isRecycled
        }
        val background = cached
            ?: compactSignature?.let {
                GlucoseWidgetBackgroundStore.loadForKind(this, GlucoseWidgetKind.COMPACT)
            }
            ?: wideSignature?.let {
                GlucoseWidgetBackgroundStore.loadForKind(this, GlucoseWidgetKind.WIDE)
            }
        if (background !== widgetPreviewBitmap) {
            val previous = widgetPreviewBitmap
            widgetPreviewBitmap = background
            widgetPreviewSignature = signature
            previous?.takeIf { it !== background && !it.isRecycled }?.recycle()
        }
        if (background == null) {
            binding.profileWidgetBackgroundPreview.setImageDrawable(null)
            binding.profileWidgetBackgroundPreview.visibility = View.GONE
        } else {
            binding.profileWidgetBackgroundPreview.setImageBitmap(background)
            binding.profileWidgetBackgroundPreview.visibility = View.VISIBLE
        }
        val hasBackground = GlucoseWidgetKind.values().any { kind ->
            GlucoseWidgetBackgroundStore.hasBackgroundForKind(this, kind)
        }
        binding.profileWidgetBackgroundResetButton.visibility =
            if (hasBackground) View.VISIBLE else View.GONE
    }

    private fun renderAppIconActions(profile: UserProfile) {
        val shortcutAdded = profile.appIconShortcutAdded
        binding.profileAppIconAddToHomeButton.visibility = if (shortcutAdded) View.GONE else View.VISIBLE
        binding.profileAppIconResetButton.visibility = if (shortcutAdded) View.VISIBLE else View.GONE
    }

    private fun renderImagePreview(
        path: String,
        preview: android.widget.ImageView,
        placeholder: TextView,
        editHint: View,
        resetButton: TextView? = null
    ) {
        val hasSavedImage = path.isNotBlank()
        val bitmap = path.takeIf { it.isNotBlank() }?.let(::File)?.takeIf(File::isFile)?.let(::decodePreviewBitmap)
        if (bitmap != null) {
            preview.setImageBitmap(bitmap)
            preview.visibility = View.VISIBLE
            placeholder.visibility = View.GONE
            editHint.visibility = View.GONE
        } else {
            preview.setImageDrawable(null)
            preview.visibility = View.GONE
            placeholder.visibility = View.VISIBLE
            editHint.visibility = if (hasSavedImage) View.GONE else View.VISIBLE
        }
        resetButton?.visibility = if (hasSavedImage) View.VISIBLE else View.GONE
    }

    private fun resetPersonalImage(target: PersonalImageTarget) {
        if (target == PersonalImageTarget.T3) {
            resetFloatingOverlayBackground()
            return
        }
        if (!ensureNotificationAccessForAction()) return
        val current = UserPreferencesStore.profile(this)
        val pathToDelete = when (target) {
            PersonalImageTarget.T0 -> current.avatarPath
            PersonalImageTarget.T1 -> current.glucoseBackgroundPath
            PersonalImageTarget.T2 -> current.appIconPath
            PersonalImageTarget.T3 ->
                FloatingGlucoseOverlayStore.backgroundFile(this).absolutePath
        }
        pathToDelete.takeIf { it.isNotBlank() }?.let(::File)?.takeIf(File::isFile)?.delete()
        val updated = when (target) {
            PersonalImageTarget.T0 -> current.copy(avatarPath = "")
            PersonalImageTarget.T1 -> current.copy(glucoseBackgroundPath = "")
            PersonalImageTarget.T2 -> current.copy(appIconPath = "", appIconShortcutAdded = false)
            PersonalImageTarget.T3 -> current
        }
        UserPreferencesStore.saveProfile(this, updated)
        if (target == PersonalImageTarget.T2 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(ShortcutManager::class.java)?.disableShortcuts(
                listOf(CUSTOM_ICON_SHORTCUT_ID),
                "已恢复默认图标"
            )
        }
        recordSettingChanged("personal_image_reset", mapOf("target" to target.name))
        renderGlucose()
        Toast.makeText(this, "已恢复默认", Toast.LENGTH_SHORT).show()
    }

    private fun decodePreviewBitmap(file: File): Bitmap? {
        val path = file.absolutePath
        val lastModified = file.lastModified()
        val size = file.length()
        previewBitmapCache[path]?.let { cached ->
            if (cached.lastModified == lastModified && cached.size == size &&
                !cached.bitmap.isRecycled
            ) {
                return cached.bitmap
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > IMAGE_DECODE_SIZE || bounds.outHeight / sampleSize > IMAGE_DECODE_SIZE) {
            sampleSize *= 2
        }
        val decoded = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply {
            inSampleSize = sampleSize
        }) ?: return null
        previewBitmapCache.put(
            path,
            CachedPreviewBitmap(lastModified, size, decoded)
        )?.bitmap?.takeIf { it !== decoded && !it.isRecycled }?.recycle()
        return decoded
    }

    private fun decodeBackgroundBitmap(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val targetWidth = resources.displayMetrics.widthPixels.coerceAtLeast(1)
        val targetHeight = resources.displayMetrics.heightPixels.coerceAtLeast(1)
        val displayScale = minOf(
            targetWidth.toDouble() / bounds.outWidth,
            targetHeight.toDouble() / bounds.outHeight,
            1.0
        )
        val requiredWidth = (bounds.outWidth * displayScale).toInt().coerceAtLeast(1)
        val requiredHeight = (bounds.outHeight * displayScale).toInt().coerceAtLeast(1)
        var sampleSize = 1
        // Select the largest power-of-two sample that still contains every pixel needed by
        // the complete aspect-ratio-preserving display. Advancing while the current bitmap is
        // merely larger than the screen can overshoot one whole sampling level and force
        // Android to enlarge a blurry bitmap.
        while (bounds.outWidth / (sampleSize * 2) >= requiredWidth &&
            bounds.outHeight / (sampleSize * 2) >= requiredHeight
        ) {
            sampleSize *= 2
        }
        return BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        })
    }

    private fun markAppIconShortcutAdded() {
        val profile = UserPreferencesStore.profile(this)
        if (profile.appIconShortcutAdded) {
            renderGlucose()
            return
        }
        UserPreferencesStore.saveProfile(this, profile.copy(appIconShortcutAdded = true))
        recordSettingChanged("app_icon_shortcut", mapOf("added" to true))
        renderGlucose()
    }

    private fun createPinnedShortcut(iconFile: File) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val shortcutManager = getSystemService(ShortcutManager::class.java) ?: return
        if (!shortcutManager.isRequestPinShortcutSupported) return

        val bitmap = decodePreviewBitmap(iconFile) ?: return
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val shortcut = ShortcutInfo.Builder(this, CUSTOM_ICON_SHORTCUT_ID)
            .setShortLabel(getString(R.string.app_name))
            .setLongLabel(getString(R.string.app_name))
            .setIcon(Icon.createWithBitmap(bitmap))
            .setIntent(launchIntent)
            .build()
        val isExisting = shortcutManager.pinnedShortcuts.any { it.id == CUSTOM_ICON_SHORTCUT_ID }
        if (isExisting) {
            shortcutManager.enableShortcuts(listOf(CUSTOM_ICON_SHORTCUT_ID))
            shortcutManager.updateShortcuts(listOf(shortcut))
            markAppIconShortcutAdded()
            return
        }
        val callbackIntent = Intent(ACTION_SHORTCUT_PINNED).setPackage(packageName)
        val pendingIntent = PendingIntent.getBroadcast(
            this,
            REQUEST_SHORTCUT_PINNED,
            callbackIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        shortcutManager.requestPinShortcut(shortcut, pendingIntent.intentSender)
    }

    private fun showPage(page: Page) {
        if (page == Page.INVENTORY && !inventoryVisibilityEnabled) return
        if (page == Page.INVENTORY && inventoryPageController == null) {
            inventoryPageController = InventoryPageController(this, binding.inventoryPage)
        }
        inventoryPageController?.setVisible(page == Page.INVENTORY)
        if (page == Page.ALBUM && !albumVisibilityEnabled) return
        if (page == Page.ALBUM && albumPageController == null) {
            albumPageController = AlbumPageController(this, binding.albumPage)
        }
        albumPageController?.setVisible(page == Page.ALBUM)
        activePage = page

        pageViews().forEach { (candidatePage, view) ->
            view.animate().cancel()
            view.alpha = 1f
            view.translationX = 0f
            view.visibility = when {
                candidatePage == page -> View.VISIBLE
                else -> View.GONE
            }
        }
        binding.homeBackgroundImage.animate().cancel()
        binding.homeBackgroundImage.alpha = 1f
        val profile = UserPreferencesStore.profile(this)
        val hasHomeBackground = hasHomeBackground(profile)
        if (page == Page.HOME && hasHomeBackground) {
            updateHomeBackground(profile.glucoseBackgroundPath)
            binding.homePage.post {
                if (!isFinishing && !isDestroyed && activePage == Page.HOME && hasHomeBackground()) {
                    renderGlucose()
                }
            }
        } else {
            binding.homeBackgroundImage.visibility = View.GONE
        }

        updateAdaptiveChrome(page == Page.HOME && hasHomeBackground)


    }

    private fun pageViews(): List<Pair<Page, View>> = listOf(
        Page.HOME to binding.homePage,
        Page.ALBUM to binding.albumPage,
        Page.INVENTORY to binding.inventoryPage,
        Page.SETTINGS to binding.settingsPage,
        Page.PROFILE to binding.profilePage
    )


    private fun setInventoryVisibilityEnabled(enabled: Boolean) {
        inventoryVisibilityEnabled = enabled
        binding.inventoryTab.visibility = if (enabled) View.VISIBLE else View.GONE
        updatingInventoryVisibilitySwitch = true
        binding.inventoryVisibilitySwitch.isChecked = enabled
        updatingInventoryVisibilitySwitch = false
        if (!enabled && activePage == Page.INVENTORY) showPage(Page.HOME)
    }

    private fun setAlbumVisibilityEnabled(enabled: Boolean) {
        albumVisibilityEnabled = enabled
        binding.albumTab.visibility = if (enabled) View.VISIBLE else View.GONE
        updatingAlbumVisibilitySwitch = true
        binding.albumVisibilitySwitch.isChecked = enabled
        updatingAlbumVisibilitySwitch = false
        if (!enabled && activePage == Page.ALBUM) showPage(Page.HOME)
    }

    private fun editProfileField(label: String) {
        val profile = UserPreferencesStore.profile(this)
        val currentValue = when (label) {
            "姓名" -> profile.name
            "性别" -> profile.gender
            "出生日期" -> profile.birthDate
            "糖尿病类型" -> profile.diabetesType
            else -> ""
        }
        when (label) {
            "性别" -> showProfileChoice(label, currentValue, listOf("男", "女", "未设置"), profile)
            "糖尿病类型" -> showProfileChoice(label, currentValue, listOf("1型糖尿病", "2型糖尿病", "1.5型糖尿病", "未设置"), profile)
            "出生日期" -> showBirthDatePicker(profile)
            else -> showTextProfileEditor(label, currentValue, profile)
        }
    }

    private fun showTextProfileEditor(label: String, currentValue: String, profile: UserProfile) {
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_text_input)
        dialog.findViewById<TextView>(R.id.dialogTitle).text = "编辑$label"
        dialog.findViewById<TextView>(R.id.dialogDescription).apply {
            text = ""
            visibility = View.GONE
        }
        val input = dialog.findViewById<android.widget.EditText>(R.id.dialogInput).apply {
            setText(currentValue)
            setSelectAllOnFocus(true)
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            hint = "请输入$label"
        }
        dialog.findViewById<TextView>(R.id.dialogCancel).setOnClickListener { dialog.dismiss() }
        dialog.findViewById<TextView>(R.id.dialogConfirm).setOnClickListener {
                val value = input.text.toString().trim()
                saveProfileField(profile, label, value)
                dialog.dismiss()
            }
        dialog.showStyled()
    }

    private fun showProfileChoice(label: String, currentValue: String, options: List<String>, profile: UserProfile) {
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_choice)
        dialog.findViewById<TextView>(R.id.dialogTitle).text = "选择$label"
        val rows = dialog.findViewById<LinearLayout>(R.id.choiceRows)
        options.forEach { option ->
            val row = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (48 * resources.displayMetrics.density).toInt()
                ).apply { bottomMargin = (8 * resources.displayMetrics.density).toInt() }
                background = ContextCompat.getDrawable(
                    this@PrimarySurface,
                    if (option == currentValue) R.drawable.bg_dialog_choice_selected else R.drawable.bg_dialog_choice_row
                )
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding((16 * resources.displayMetrics.density).toInt(), 0, (16 * resources.displayMetrics.density).toInt(), 0)
                text = option
                textSize = 15f
                typeface = ResourcesCompat.getFont(this@PrimarySurface, R.font.manrope_medium)
                setTextColor(ContextCompat.getColor(this@PrimarySurface, if (option == currentValue) R.color.green_ink else R.color.text_primary))
                setOnClickListener {
                    saveProfileField(profile, label, option.takeUnless { it == "未设置" }.orEmpty())
                    dialog.dismiss()
                }
            }
            rows.addView(row)
        }
        dialog.findViewById<TextView>(R.id.dialogCancel).setOnClickListener { dialog.dismiss() }
        dialog.showStyled()
    }

    private fun showBirthDatePicker(profile: UserProfile) {
        val calendar = Calendar.getInstance()
        Regex("(\\d{4})-(\\d{2})-(\\d{2})").matchEntire(profile.birthDate)?.let { match ->
            calendar.set(match.groupValues[1].toInt(), match.groupValues[2].toInt() - 1, match.groupValues[3].toInt())
        }
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_birth_date)
        val picker = dialog.findViewById<android.widget.DatePicker>(R.id.birthDatePicker)
        picker.init(calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH), calendar.get(Calendar.DAY_OF_MONTH), null)
        dialog.findViewById<TextView>(R.id.dialogCancel).setOnClickListener { dialog.dismiss() }
        dialog.findViewById<TextView>(R.id.dialogConfirm).setOnClickListener {
            val date = String.format(Locale.US, "%04d-%02d-%02d", picker.year, picker.month + 1, picker.dayOfMonth)
            saveProfileField(profile, "出生日期", date)
            dialog.dismiss()
        }
        dialog.showStyled()
    }

    private fun saveProfileField(profile: UserProfile, label: String, value: String) {
        val updated = when (label) {
            "姓名" -> profile.copy(name = value.ifBlank { "糖友" })
            "性别" -> profile.copy(gender = value)
            "出生日期" -> profile.copy(birthDate = value)
            "糖尿病类型" -> profile.copy(diabetesType = value)
            else -> profile
        }
        UserPreferencesStore.saveProfile(this, updated)
        recordSettingChanged(
            "profile_field",
            mapOf("field" to label, "configured" to value.isNotBlank())
        )
        binding.profileNicknameText.text = updated.name
    }

    private fun editTargetRange() {
        val current = UserPreferencesStore.targetRange(this)
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_threshold)
        val lowPicker = dialog.findViewById<android.widget.NumberPicker>(R.id.lowPicker)
        val highPicker = dialog.findViewById<android.widget.NumberPicker>(R.id.highPicker)
        configureGlucosePicker(lowPicker, current.lowMmolL)
        configureGlucosePicker(highPicker, current.highMmolL)
        dialog.findViewById<TextView>(R.id.dialogCancel).setOnClickListener { dialog.dismiss() }
        dialog.findViewById<TextView>(R.id.dialogConfirm).setOnClickListener {
                val range = GlucoseTargetRange(
                    lowPicker.value / 10.0,
                    highPicker.value / 10.0
                )
                if (UserPreferencesStore.saveTargetRange(this, range)) {
                    recordSettingChanged(
                        "target_range",
                        mapOf("lowMmolL" to range.lowMmolL, "highMmolL" to range.highMmolL)
                    )
                    GlucoseWidgetUpdater.refreshAll(this, trigger = "target_range_changed")
                    renderGlucose()
                    dialog.dismiss()
                }
            }
        dialog.showStyled()
    }

    private fun recordSettingChanged(setting: String, details: Map<String, Any?> = emptyMap()) {
        BridgeEventStore.recordDetailed(
            this,
            "settings",
            "setting_changed",
            details["outcome"]?.toString() ?: "SAVED",
            "闭环助手设置已变更：$setting",
            linkedMapOf<String, Any?>("setting" to setting).apply { putAll(details) }
        )
    }


    private fun editGlucoseAlert() {
        val current = GlucoseAlertStore.config(this)
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_glucose_alert)
        val enabledSwitch = dialog.findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.alertEnabledSwitch)
        val lowPicker = dialog.findViewById<android.widget.NumberPicker>(R.id.alertLowPicker)
        val highPicker = dialog.findViewById<android.widget.NumberPicker>(R.id.alertHighPicker)
        val repeatValue = dialog.findViewById<TextView>(R.id.alertRepeatValue)
        val repeatDecreaseButton = dialog.findViewById<TextView>(R.id.alertRepeatDecreaseButton)
        val repeatIncreaseButton = dialog.findViewById<TextView>(R.id.alertRepeatIncreaseButton)
        val dataLossEnabledSwitch = dialog.findViewById<androidx.appcompat.widget.SwitchCompat>(
            R.id.alertDataLossEnabledSwitch
        )
        val dataLossDelayControls = dialog.findViewById<View>(R.id.alertDataLossDelayControls)
        val dataLossDelayValue = dialog.findViewById<TextView>(R.id.alertDataLossDelayValue)
        val dataLossDelayDecreaseButton = dialog.findViewById<TextView>(
            R.id.alertDataLossDelayDecreaseButton
        )
        val dataLossDelayIncreaseButton = dialog.findViewById<TextView>(
            R.id.alertDataLossDelayIncreaseButton
        )
        val permissionStatus = dialog.findViewById<TextView>(R.id.alertPermissionStatus)
        val quietSwitch = dialog.findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.alertQuietHoursSwitch)
        val quietControls = dialog.findViewById<View>(R.id.alertQuietHoursControls)
        val quietStartButton = dialog.findViewById<TextView>(R.id.alertQuietStartButton)
        val quietEndButton = dialog.findViewById<TextView>(R.id.alertQuietEndButton)
        val lowSoundButton = dialog.findViewById<View>(R.id.alertLowSoundButton)
        val highSoundButton = dialog.findViewById<View>(R.id.alertHighSoundButton)
        val lowSoundValue = dialog.findViewById<TextView>(R.id.alertLowSoundValue)
        val highSoundValue = dialog.findViewById<TextView>(R.id.alertHighSoundValue)
        val lowRecordButton = dialog.findViewById<TextView>(R.id.alertLowRecordButton)
        val highRecordButton = dialog.findViewById<TextView>(R.id.alertHighRecordButton)
        val lowPreviewButton = dialog.findViewById<TextView>(R.id.alertLowPreviewButton)
        val highPreviewButton = dialog.findViewById<TextView>(R.id.alertHighPreviewButton)
        val forceSoundSwitch = dialog.findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.alertForceSoundSwitch)
        val forceSoundDescription = dialog.findViewById<TextView>(R.id.alertForceSoundDescription)
        var activeContinuousPreview: GlucoseAlertZone? = null
        var quietStartMinutes = current.quietStartMinutes
        var quietEndMinutes = current.quietEndMinutes
        var lowSoundUri = current.lowSoundUri
        var lowSoundTitle = resolveStoredGlucoseAlertSoundTitle(current.lowSoundTitle)
            ?: glucoseAlertSoundTitle(lowSoundUri, true)
        var highSoundUri = current.highSoundUri
        var highSoundTitle = resolveStoredGlucoseAlertSoundTitle(current.highSoundTitle)
            ?: glucoseAlertSoundTitle(highSoundUri, false)
        if (!isReadableGlucoseAlertSound(lowSoundUri, true)) lowSoundTitle = "需重新选择"
        if (!isReadableGlucoseAlertSound(highSoundUri, false)) highSoundTitle = "需重新选择"
        enabledSwitch.isChecked = current.enabled
        dataLossEnabledSwitch.isChecked = current.dataLossAlertEnabled
        forceSoundSwitch.isChecked = current.forceAlarmSound
        quietSwitch.isChecked = current.quietHoursEnabled
        configureAlertPicker(lowPicker, 20, 100, current.lowMmolL)
        configureAlertPicker(highPicker, 40, 250, current.highMmolL)
        val repeatOptions = intArrayOf(5, 10, 15, 20, 30, 60)
        var repeatIndex = repeatOptions.indexOf(current.repeatMinutes).takeIf { it >= 0 } ?: 2
        val dataLossDelayOptions =
            com.sam.closedloop.data.GLUCOSE_DATA_LOSS_ALERT_DELAY_OPTIONS
        var dataLossDelayIndex = dataLossDelayOptions
            .indexOf(current.dataLossAlertDelayMinutes)
            .takeIf { it >= 0 }
            ?: 0

        fun updateDialogState() {
            val volume = GlucoseAlertManager.alarmVolumePercent(this)
            val alarmReadinessIssues = buildList {
                if (volume == 0) add("闹钟音量为 0")
                if (!com.sam.closedloop.notification.CriticalLowAlarmNotifier.notificationsEnabled(this@PrimarySurface)) {
                    add("助手通知未开启")
                }
                if (!AppPermissionState.fullScreenIntentAllowed(this@PrimarySurface)) {
                    add("锁屏全屏警告未开启")
                }
                if (!AppPermissionState.notificationPolicyAccessGranted(this@PrimarySurface)) {
                    add("勿扰模式响铃未开启")
                }
            }
            permissionStatus.visibility = View.VISIBLE
            permissionStatus.text = if (alarmReadinessIssues.isEmpty()) {
                "系统报警设置已就绪"
            } else {
                "系统报警设置还需处理：${alarmReadinessIssues.joinToString("、")}。点击前往系统权限管理。"
            }
            permissionStatus.isClickable = alarmReadinessIssues.isNotEmpty()
            permissionStatus.isFocusable = alarmReadinessIssues.isNotEmpty()
            forceSoundDescription.text = if (forceSoundSwitch.isChecked) {
                "普通报警在静音或震动模式下也会播放声音"
            } else {
                "普通报警保持无声"
            }
            repeatValue.text = "${repeatOptions[repeatIndex]} 分钟"
            repeatDecreaseButton.alpha = if (repeatIndex > 0) 1f else 0.35f
            repeatIncreaseButton.alpha = if (repeatIndex < repeatOptions.lastIndex) 1f else 0.35f
            dataLossDelayValue.text = "${dataLossDelayOptions[dataLossDelayIndex]} 分钟"
            dataLossDelayControls.alpha = if (dataLossEnabledSwitch.isChecked) 1f else 0.45f
            dataLossDelayDecreaseButton.isEnabled = dataLossEnabledSwitch.isChecked &&
                dataLossDelayIndex > 0
            dataLossDelayIncreaseButton.isEnabled = dataLossEnabledSwitch.isChecked &&
                dataLossDelayIndex < dataLossDelayOptions.lastIndex
            dataLossDelayDecreaseButton.alpha = if (dataLossDelayDecreaseButton.isEnabled) 1f else 0.35f
            dataLossDelayIncreaseButton.alpha = if (dataLossDelayIncreaseButton.isEnabled) 1f else 0.35f
            lowSoundValue.text = lowSoundTitle
            highSoundValue.text = highSoundTitle
            lowPreviewButton.text = if (activeContinuousPreview == GlucoseAlertZone.LOW) "停止试听" else "试听"
            highPreviewButton.text = if (activeContinuousPreview == GlucoseAlertZone.HIGH) "停止试听" else "试听"
            quietStartButton.text = "开始 ${formatMinutesOfDay(quietStartMinutes)}"
            quietEndButton.text = "结束 ${formatMinutesOfDay(quietEndMinutes)}"
            quietControls.alpha = if (quietSwitch.isChecked) 1f else 0.45f
            quietStartButton.isEnabled = quietSwitch.isChecked
            quietEndButton.isEnabled = quietSwitch.isChecked
        }
        permissionStatus.setOnClickListener {
            startActivity(Intent(this, SystemPermissionActivity::class.java))
        }
        forceSoundSwitch.setOnCheckedChangeListener { _, _ ->
            GlucoseAlertManager.stopPreview()
            activeContinuousPreview = null
            updateDialogState()
        }
        repeatDecreaseButton.setOnClickListener {
            if (repeatIndex > 0) repeatIndex--
            updateDialogState()
        }
        repeatIncreaseButton.setOnClickListener {
            if (repeatIndex < repeatOptions.lastIndex) repeatIndex++
            updateDialogState()
        }
        dataLossEnabledSwitch.setOnCheckedChangeListener { _, _ -> updateDialogState() }
        dataLossDelayDecreaseButton.setOnClickListener {
            if (dataLossEnabledSwitch.isChecked && dataLossDelayIndex > 0) {
                dataLossDelayIndex--
            }
            updateDialogState()
        }
        dataLossDelayIncreaseButton.setOnClickListener {
            if (dataLossEnabledSwitch.isChecked &&
                dataLossDelayIndex < dataLossDelayOptions.lastIndex
            ) {
                dataLossDelayIndex++
            }
            updateDialogState()
        }
        fun chooseQuietTime(currentMinutes: Int, onChosen: (Int) -> Unit) {
            val timeDialog = Dialog(this)
            timeDialog.setContentView(R.layout.dialog_time_picker)
            val timePicker = timeDialog.findViewById<TimePicker>(R.id.dialogTimePicker).apply {
                setIs24HourView(true)
                hour = currentMinutes / 60
                minute = currentMinutes % 60
            }
            timeDialog.findViewById<TextView>(R.id.dialogCancel).setOnClickListener {
                timeDialog.dismiss()
            }
            timeDialog.findViewById<TextView>(R.id.dialogConfirm).setOnClickListener {
                onChosen(timePicker.hour * 60 + timePicker.minute)
                timeDialog.dismiss()
            }
            timeDialog.showStyled()
        }
        updateDialogState()
        quietSwitch.setOnCheckedChangeListener { _, _ -> updateDialogState() }
        quietStartButton.setOnClickListener {
            chooseQuietTime(quietStartMinutes) {
                quietStartMinutes = it
                updateDialogState()
            }
        }
        quietEndButton.setOnClickListener {
            chooseQuietTime(quietEndMinutes) {
                quietEndMinutes = it
                updateDialogState()
            }
        }
        lowSoundButton.setOnClickListener {
            GlucoseAlertManager.stopPreview()
            activeContinuousPreview = null
            showGlucoseAlertSoundChoice(true, lowSoundUri, lowSoundTitle) { uri, returnedTitle, copyIntoApp ->
                val selected = if (copyIntoApp) {
                    importGlucoseAlertSound(uri, true)
                } else {
                    selectSystemGlucoseAlertSound(uri, returnedTitle, true)
                } ?: return@showGlucoseAlertSoundChoice
                lowSoundUri = selected.first
                lowSoundTitle = selected.second
                updateDialogState()
            }
        }
        highSoundButton.setOnClickListener {
            GlucoseAlertManager.stopPreview()
            activeContinuousPreview = null
            showGlucoseAlertSoundChoice(false, highSoundUri, highSoundTitle) { uri, returnedTitle, copyIntoApp ->
                val selected = if (copyIntoApp) {
                    importGlucoseAlertSound(uri, false)
                } else {
                    selectSystemGlucoseAlertSound(uri, returnedTitle, false)
                } ?: return@showGlucoseAlertSoundChoice
                highSoundUri = selected.first
                highSoundTitle = selected.second
                updateDialogState()
            }
        }
        lowRecordButton.setOnClickListener {
            GlucoseAlertManager.stopPreview()
            activeContinuousPreview = null
            requestGlucoseAlarmRecording(GlucoseAlertZone.LOW) { uri, title ->
                lowSoundUri = uri
                lowSoundTitle = title
                updateDialogState()
            }
        }
        highRecordButton.setOnClickListener {
            GlucoseAlertManager.stopPreview()
            activeContinuousPreview = null
            requestGlucoseAlarmRecording(GlucoseAlertZone.HIGH) { uri, title ->
                highSoundUri = uri
                highSoundTitle = title
                updateDialogState()
            }
        }
        lowPreviewButton.setOnClickListener {
            if (activeContinuousPreview == GlucoseAlertZone.LOW) {
                GlucoseAlertManager.stopPreview()
                activeContinuousPreview = null
                updateDialogState()
                return@setOnClickListener
            }
            GlucoseAlertManager.stopPreview()
            activeContinuousPreview = null
            val continuous = Uri.parse(lowSoundUri.orEmpty()).scheme in setOf("file", "android.resource") &&
                !isRecordedGlucoseAlarmUri(lowSoundUri)
            if (!GlucoseAlertManager.preview(
                    this,
                    GlucoseAlertZone.LOW,
                    lowSoundUri,
                    continuous
                )
            ) {
                val message = if (lowSoundTitle == "需重新选择") {
                    "原铃声已失效，请重新选择"
                } else {
                    "低血糖报警声音播放失败，请重新选择或检查闹钟音量"
                }
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            } else if (continuous) {
                activeContinuousPreview = GlucoseAlertZone.LOW
            }
            updateDialogState()
        }
        highPreviewButton.setOnClickListener {
            if (activeContinuousPreview == GlucoseAlertZone.HIGH) {
                GlucoseAlertManager.stopPreview()
                activeContinuousPreview = null
                updateDialogState()
                return@setOnClickListener
            }
            GlucoseAlertManager.stopPreview()
            activeContinuousPreview = null
            val continuous = Uri.parse(highSoundUri.orEmpty()).scheme in setOf("file", "android.resource") &&
                !isRecordedGlucoseAlarmUri(highSoundUri)
            if (!GlucoseAlertManager.preview(
                    this,
                    GlucoseAlertZone.HIGH,
                    highSoundUri,
                    continuous
                )
            ) {
                val message = if (highSoundTitle == "需重新选择") {
                    "原铃声已失效，请重新选择"
                } else {
                    "高血糖报警声音播放失败，请重新选择或检查闹钟音量"
                }
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            } else if (continuous) {
                activeContinuousPreview = GlucoseAlertZone.HIGH
            }
            updateDialogState()
        }
        dialog.findViewById<TextView>(R.id.alertDialogCancel).setOnClickListener {
            dialog.dismiss()
        }
        dialog.findViewById<TextView>(R.id.alertDialogConfirm).setOnClickListener {
            val lowMmolL = lowPicker.value / 10.0
            val highMmolL = highPicker.value / 10.0
            if (lowMmolL >= highMmolL ||
                (quietSwitch.isChecked && quietStartMinutes == quietEndMinutes)
            ) {
                Toast.makeText(this, "请确认高低阈值，并确保免打扰开始和结束时间不同", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val persistedLow = persistGlucoseAlertSound(lowSoundUri, lowSoundTitle, true)
            val persistedHigh = persistGlucoseAlertSound(highSoundUri, highSoundTitle, false)
            if (persistedLow == null || persistedHigh == null) {
                Toast.makeText(this, "铃声保存失败，请重新选择", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val config = GlucoseAlertConfig(
                enabled = enabledSwitch.isChecked,
                lowMmolL = lowMmolL,
                highMmolL = highMmolL,
                repeatMinutes = repeatOptions[repeatIndex],
                dataLossAlertEnabled = dataLossEnabledSwitch.isChecked,
                dataLossAlertDelayMinutes = dataLossDelayOptions[dataLossDelayIndex],
                forceAlarmSound = forceSoundSwitch.isChecked,
                quietHoursEnabled = quietSwitch.isChecked,
                quietStartMinutes = quietStartMinutes,
                quietEndMinutes = quietEndMinutes,
                lowSoundUri = persistedLow.first,
                lowSoundTitle = persistedLow.second,
                highSoundUri = persistedHigh.first,
                highSoundTitle = persistedHigh.second
            )
            if (!GlucoseAlertStore.saveConfig(this, config)) {
                Toast.makeText(this, "请确认高低阈值，并确保免打扰开始和结束时间不同", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            BridgeEventStore.recordDetailed(
                this,
                "glucose_alert",
                "settings_changed",
                "SAVED",
                if (config.enabled) "用户已开启普通血糖报警" else "用户已关闭普通血糖报警",
                mapOf(
                    "enabled" to config.enabled,
                    "lowThreshold" to config.lowMmolL,
                    "highThreshold" to config.highMmolL,
                    "repeatMinutes" to config.repeatMinutes,
                    "dataLossAlertEnabled" to config.dataLossAlertEnabled,
                    "dataLossAlertDelayMinutes" to config.dataLossAlertDelayMinutes,
                    "dataLossAlertForcedSound" to true,
                    "dataLossAlertRepeatMinutes" to config.dataLossAlertDelayMinutes,
                    "dataLossAlertRepeatsUntilFreshReading" to true,
                    "forceAlarmSound" to config.forceAlarmSound,
                    "quietHoursEnabled" to config.quietHoursEnabled,
                    "quietStartMinutes" to config.quietStartMinutes,
                    "quietEndMinutes" to config.quietEndMinutes,
                    "lowSoundConfigured" to !config.lowSoundUri.isNullOrBlank(),
                    "highSoundConfigured" to !config.highSoundUri.isNullOrBlank(),
                    "alarmVolumePercent" to GlucoseAlertManager.alarmVolumePercent(this),
                    "ringerMode" to GlucoseAlarmPlayer.ringerModeName(this),
                    "soundAllowedByRingerMode" to GlucoseAlarmPlayer.isSoundAllowed(this)
                )
            )
            GlucoseAlertManager.stopPreview()
            clearStagedGlucoseAlertSounds()
            GlucoseAlertManager.notifyConfigChanged(
                this,
                dataLossAlertPreviouslyEnabled = current.dataLossAlertEnabled
            )
            renderAll()
            dialog.dismiss()
            Toast.makeText(
                this,
                "设置已保存",
                Toast.LENGTH_SHORT
            ).show()
        }
        dialog.setOnDismissListener {
            GlucoseAlertManager.stopPreview()
            pendingGlucoseAlertSoundResult = null
            clearStagedGlucoseAlertSounds()
        }
        dialog.showStyled()
    }

    private fun requestGlucoseAlarmRecording(
        zone: GlucoseAlertZone,
        onSelected: (String, String) -> Unit
    ) {
        val openDialog = {
            if (!isFinishing && activityResumed) {
                showGlucoseAlarmRecordingDialog(zone, onSelected)
            }
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            openDialog()
            return
        }
        pendingGlucoseAlarmRecordingZone = zone
        pendingGlucoseAlarmRecordingAction = openDialog
        recordGlucoseAlarmRecording(
            stage = "permission_request",
            outcome = "REQUESTED",
            summary = "用户开始申请麦克风权限",
            zone = zone
        )
        glucoseAlarmRecordingPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun showGlucoseAlarmRecordingDialog(
        zone: GlucoseAlertZone,
        onSelected: (String, String) -> Unit
    ) {
        glucoseAlarmRecordingDialog?.dismiss()
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_glucose_alarm_recording)
        dialog.setCanceledOnTouchOutside(false)
        val title = dialog.findViewById<TextView>(R.id.recordingDialogTitle)
        val status = dialog.findViewById<TextView>(R.id.recordingStatus)
        val timer = dialog.findViewById<TextView>(R.id.recordingTimer)
        val primary = dialog.findViewById<TextView>(R.id.recordingPrimaryButton)
        val completedActions = dialog.findViewById<View>(R.id.recordingCompletedActions)
        val preview = dialog.findViewById<TextView>(R.id.recordingPreviewButton)
        val rerecord = dialog.findViewById<TextView>(R.id.recordingRerecordButton)
        val cancel = dialog.findViewById<TextView>(R.id.recordingCancelButton)
        val use = dialog.findViewById<TextView>(R.id.recordingUseButton)
        val handler = Handler(Looper.getMainLooper())
        var session: GlucoseAlarmRecordingSession? = null
        var completed: GlucoseAlarmRecordingSession.Result? = null
        var selected = false
        var dismissed = false
        val zoneName = if (zone == GlucoseAlertZone.LOW) "低血糖" else "高血糖"

        title.text = "录制${zoneName}报警声"

        fun formatElapsed(durationMillis: Long): String {
            val seconds = (durationMillis / 1_000L).coerceIn(0L, 15L)
            return String.format(Locale.CHINA, "00:%02d", seconds)
        }

        fun renderReady() {
            status.text = "准备录音"
            status.setTextColor(ContextCompat.getColor(this, R.color.green_ink))
            timer.text = "00:00"
            primary.text = "开始录音"
            primary.background = ContextCompat.getDrawable(this, R.drawable.bg_dialog_button_primary)
            primary.visibility = View.VISIBLE
            completedActions.visibility = View.GONE
            use.isEnabled = false
            use.alpha = 0.4f
        }

        fun renderCompleted(result: GlucoseAlarmRecordingSession.Result) {
            val seconds = GlucoseAlarmRecordingSession.durationSeconds(result.durationMillis)
            status.text = "录音完成 · ${seconds} 秒"
            status.setTextColor(ContextCompat.getColor(this, R.color.green_ink))
            timer.text = formatElapsed(result.durationMillis)
            primary.visibility = View.GONE
            completedActions.visibility = View.VISIBLE
            use.isEnabled = true
            use.alpha = 1f
        }

        lateinit var timerRunnable: Runnable
        fun finishRecording(reason: String) {
            val active = session ?: return
            session = null
            activeGlucoseAlarmRecordingSession = null
            activeGlucoseAlarmRecordingZone = null
            handler.removeCallbacks(timerRunnable)
            val result = active.stop()
            if (result == null) {
                recordGlucoseAlarmRecording(
                    stage = "record_stop",
                    outcome = "FAILED",
                    summary = "录音无效，未保存",
                    zone = zone,
                    details = mapOf("reason" to reason)
                )
                renderReady()
                Toast.makeText(this, "录音太短，请至少录制 1 秒", Toast.LENGTH_LONG).show()
                return
            }
            completed = result
            renderCompleted(result)
            recordGlucoseAlarmRecording(
                stage = "record_stop",
                outcome = "SUCCESS",
                summary = "报警录音已完成",
                zone = zone,
                details = mapOf(
                    "reason" to reason,
                    "durationMillis" to result.durationMillis,
                    "fileSize" to result.sizeBytes
                )
            )
        }

        timerRunnable = object : Runnable {
            override fun run() {
                val active = session ?: return
                timer.text = "${formatElapsed(active.elapsedMillis())} / 00:15"
                handler.postDelayed(this, 100L)
            }
        }

        fun startRecording() {
            GlucoseAlertManager.stopPreview()
            completed?.file?.delete()
            completed = null
            val stagingDir = File(cacheDir, "glucose_alert_sounds").apply { mkdirs() }
            val output = File.createTempFile(
                if (zone == GlucoseAlertZone.LOW) "low_recording_" else "high_recording_",
                ".m4a",
                stagingDir
            )
            val created = GlucoseAlarmRecordingSession(this, output) {
                runOnUiThread { finishRecording("AUTO_LIMIT") }
            }
            val started = runCatching {
                created.start()
                true
            }.getOrElse { error ->
                created.cancel()
                recordGlucoseAlarmRecording(
                    stage = "record_start",
                    outcome = "FAILED",
                    summary = "报警录音启动失败",
                    zone = zone,
                    details = mapOf(
                        "errorClass" to error.javaClass.name,
                        "message" to error.message
                    )
                )
                false
            }
            if (!started) {
                renderReady()
                Toast.makeText(this, "录音启动失败，请稍后重试", Toast.LENGTH_LONG).show()
                return
            }
            session = created
            activeGlucoseAlarmRecordingSession = created
            activeGlucoseAlarmRecordingZone = zone
            status.text = "● 正在录音"
            status.setTextColor(ContextCompat.getColor(this, R.color.glucose_low_base))
            timer.text = "00:00 / 00:15"
            primary.text = "停止录音"
            primary.background = ContextCompat.getDrawable(this, R.drawable.bg_dialog_button_danger)
            completedActions.visibility = View.GONE
            use.isEnabled = false
            use.alpha = 0.4f
            handler.post(timerRunnable)
            recordGlucoseAlarmRecording(
                stage = "record_start",
                outcome = "STARTED",
                summary = "报警录音已开始",
                zone = zone,
                details = mapOf("maxDurationMillis" to GlucoseAlarmRecordingSession.MAX_DURATION_MILLIS)
            )
        }

        primary.setOnClickListener {
            if (session != null) finishRecording("USER_STOP") else startRecording()
        }
        preview.setOnClickListener {
            val result = completed ?: return@setOnClickListener
            val started = GlucoseAlertManager.preview(
                this,
                zone,
                Uri.fromFile(result.file).toString(),
                continuous = false
            )
            recordGlucoseAlarmRecording(
                stage = "preview",
                outcome = if (started) "STARTED" else "FAILED",
                summary = if (started) "用户开始试听报警录音" else "报警录音试听失败",
                zone = zone,
                details = mapOf(
                    "durationMillis" to result.durationMillis,
                    "fileSize" to result.sizeBytes
                )
            )
            if (!started) Toast.makeText(this, "录音播放失败，请重新录制", Toast.LENGTH_LONG).show()
        }
        rerecord.setOnClickListener {
            GlucoseAlertManager.stopPreview()
            recordGlucoseAlarmRecording(
                stage = "rerecord",
                outcome = "REQUESTED",
                summary = "用户选择重新录制报警声音",
                zone = zone
            )
            completed?.file?.delete()
            completed = null
            renderReady()
            startRecording()
        }
        cancel.setOnClickListener { dialog.dismiss() }
        use.setOnClickListener {
            val result = completed ?: return@setOnClickListener
            selected = true
            val seconds = GlucoseAlarmRecordingSession.durationSeconds(result.durationMillis)
            recordGlucoseAlarmRecording(
                stage = "record_selected",
                outcome = "SELECTED",
                summary = "用户已选择报警录音",
                zone = zone,
                details = mapOf(
                    "durationMillis" to result.durationMillis,
                    "fileSize" to result.sizeBytes
                )
            )
            onSelected(Uri.fromFile(result.file).toString(), "我的录音 · ${seconds}秒")
            dialog.dismiss()
        }
        dialog.setOnDismissListener {
            if (dismissed) return@setOnDismissListener
            dismissed = true
            handler.removeCallbacks(timerRunnable)
            GlucoseAlertManager.stopPreview()
            session?.let { active ->
                val elapsed = active.elapsedMillis()
                active.cancel()
                recordGlucoseAlarmRecording(
                    stage = "record_cancel",
                    outcome = "CANCELLED",
                    summary = "报警录音已取消",
                    zone = zone,
                    details = mapOf(
                        "reason" to if (activityResumed) "USER_CANCEL" else "APP_BACKGROUND",
                        "elapsedMillis" to elapsed
                    )
                )
            }
            session = null
            activeGlucoseAlarmRecordingSession = null
            activeGlucoseAlarmRecordingZone = null
            if (!selected) {
                completed?.file?.delete()
                if (completed != null) {
                    recordGlucoseAlarmRecording(
                        stage = "record_discard",
                        outcome = "DISCARDED",
                        summary = "未使用的报警录音已删除",
                        zone = zone
                    )
                }
            }
            if (glucoseAlarmRecordingDialog === dialog) glucoseAlarmRecordingDialog = null
        }
        renderReady()
        recordGlucoseAlarmRecording(
            stage = "dialog_open",
            outcome = "OPENED",
            summary = "用户打开报警录音",
            zone = zone
        )
        glucoseAlarmRecordingDialog = dialog
        dialog.showStyled()
    }

    private fun recordGlucoseAlarmRecording(
        stage: String,
        outcome: String,
        summary: String,
        zone: GlucoseAlertZone?,
        details: Map<String, Any?> = emptyMap()
    ) {
        BridgeEventStore.recordDetailed(
            applicationContext,
            "glucose_alarm_recording",
            stage,
            outcome,
            summary,
            linkedMapOf<String, Any?>(
                "zone" to zone?.name,
                "foreground" to activityResumed
            ).apply { putAll(details) }
        )
    }


    private fun isRecordedGlucoseAlarmUri(uriText: String?): Boolean {
        val name = Uri.parse(uriText.orEmpty()).path?.let(::File)?.name.orEmpty()
        return name.endsWith("_alarm_recording.m4a") || name.contains("_recording_")
    }

    private fun showGlucoseAlertSoundChoice(
        lowAlarm: Boolean,
        currentUri: String?,
        currentTitle: String,
        onPicked: (String?, String?, Boolean) -> Unit
    ) {
        val dialog = Dialog(this)
        dialog.setContentView(R.layout.dialog_choice)
        dialog.findViewById<TextView>(R.id.dialogTitle).text =
            if (lowAlarm) "选择低血糖报警声音" else "选择高血糖报警声音"
        val rows = dialog.findViewById<LinearLayout>(R.id.choiceRows)
        val builtInTitle = if (lowAlarm) BUILT_IN_LOW_ALERT_SOUND_TITLE else BUILT_IN_HIGH_ALERT_SOUND_TITLE
        val currentScheme = Uri.parse(currentUri.orEmpty()).scheme
        val currentIsLocal = currentScheme == "file" || currentScheme == "android.resource"
        val localTitle = currentTitle.takeIf { currentIsLocal && isMeaningfulSoundTitle(it) }
            ?: builtInTitle
        listOf("选择系统铃声", "本地铃声 · $localTitle").forEach { option ->
            rows.addView(TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (52 * resources.displayMetrics.density).toInt()
                ).apply { bottomMargin = (8 * resources.displayMetrics.density).toInt() }
                background = ContextCompat.getDrawable(this@PrimarySurface, R.drawable.bg_dialog_choice_row)
                gravity = Gravity.CENTER_VERTICAL
                setPadding((16 * resources.displayMetrics.density).toInt(), 0, (16 * resources.displayMetrics.density).toInt(), 0)
                text = option
                textSize = 15f
                typeface = ResourcesCompat.getFont(this@PrimarySurface, R.font.manrope_medium)
                setTextColor(ContextCompat.getColor(this@PrimarySurface, R.color.text_primary))
                setOnClickListener {
                    dialog.dismiss()
                    if (option == "选择系统铃声") {
                        launchSystemGlucoseAlertSoundPicker(lowAlarm) { uri, returnedTitle ->
                            onPicked(uri, returnedTitle, false)
                        }
                    } else {
                        launchGlucoseAlertAudioDocumentPicker { uri ->
                            onPicked(uri, null, true)
                        }
                    }
                }
            })
        }
        dialog.findViewById<TextView>(R.id.dialogCancel).setOnClickListener { dialog.dismiss() }
        dialog.showStyled()
    }

    private fun launchSystemGlucoseAlertSoundPicker(
        lowAlarm: Boolean,
        onPicked: (String?, String?) -> Unit
    ) {
        pendingGlucoseAlertSoundResult = onPicked
        val type = if (lowAlarm) RingtoneManager.TYPE_ALARM else RingtoneManager.TYPE_NOTIFICATION
        val defaultUri = RingtoneManager.getDefaultUri(type)
        glucoseAlertSoundPickerLauncher.launch(
            Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, type)
                putExtra(
                    RingtoneManager.EXTRA_RINGTONE_TITLE,
                    if (lowAlarm) "选择低血糖报警铃声" else "选择高血糖报警铃声"
                )
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, defaultUri)
                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, defaultUri)
            }
        )
    }

    private fun launchGlucoseAlertAudioDocumentPicker(onPicked: (String?) -> Unit) {
        pendingGlucoseAlertSoundResult = { uri, _ -> onPicked(uri) }
        glucoseAlertSoundPickerLauncher.launch(
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "audio/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "application/ogg", "application/octet-stream"))
            }
        )
    }

    private fun selectSystemGlucoseAlertSound(
        uriText: String?,
        returnedTitle: String?,
        lowAlarm: Boolean
    ): Pair<String?, String>? {
        val systemTitle = if (lowAlarm) "系统闹钟" else "系统通知音"
        val defaultUri = RingtoneManager.getDefaultUri(
            if (lowAlarm) RingtoneManager.TYPE_ALARM else RingtoneManager.TYPE_NOTIFICATION
        )?.toString()
        if (uriText.isNullOrBlank() || uriText == defaultUri) return null to systemTitle
        if (!isReadableGlucoseAlertSound(uriText, lowAlarm)) {
            Toast.makeText(this, "该音频无法从系统铃声中读取，请使用“选择音频文件”", Toast.LENGTH_LONG).show()
            return null
        }
        val title = returnedTitle?.takeIf(::isMeaningfulSoundTitle)
            ?: glucoseAlertSoundTitle(uriText, lowAlarm)
        return uriText to title.takeIf(::isMeaningfulSoundTitle).orEmpty().ifBlank { "系统铃声" }
    }

    private fun glucoseAlertSoundTitle(uriText: String?, lowAlarm: Boolean): String {
        val systemTitle = if (lowAlarm) "系统闹钟" else "系统通知音"
        val defaultUri = RingtoneManager.getDefaultUri(
            if (lowAlarm) RingtoneManager.TYPE_ALARM else RingtoneManager.TYPE_NOTIFICATION
        )?.toString()
        if (uriText.isNullOrBlank() || uriText == defaultUri) return systemTitle
        val uri = Uri.parse(uriText)
        val title = runCatching {
            RingtoneManager.getRingtone(this, uri)?.getTitle(this)
        }.getOrNull()?.trim().orEmpty()
        return title.takeIf(::isMeaningfulSoundTitle)
            ?: queryGlucoseAlertSoundTitle(uri)
            ?: if (uri.authority == "media" && uri.path?.contains("/internal/") == true) {
                "系统铃声"
            } else {
                "自选铃声"
            }
    }

    private fun resolveStoredGlucoseAlertSoundTitle(storedTitle: String?): String? {
        if (isMeaningfulSoundTitle(storedTitle)) return storedTitle?.trim()
        val documentId = storedTitle?.trim()
            ?.takeIf { it.matches(Regex("(?i)audio:\\d+")) }
            ?: return null
        val documentUri = DocumentsContract.buildDocumentUri(
            "com.android.providers.media.documents",
            documentId
        )
        return queryGlucoseAlertSoundTitle(documentUri)
    }

    private fun queryGlucoseAlertSoundTitle(uri: Uri): String? = runCatching {
        contentResolver.query(
            uri,
            arrayOf(
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                OpenableColumns.DISPLAY_NAME
            ),
            null,
            null,
            null
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val mediaTitle = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                .takeIf { it >= 0 }
                ?.let(cursor::getString)
                ?.trim()
            if (isMeaningfulSoundTitle(mediaTitle)) {
                val artist = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                    .takeIf { it >= 0 }
                    ?.let(cursor::getString)
                    ?.trim()
                    ?.takeIf { it.isNotBlank() && it != "<unknown>" }
                return@use listOfNotNull(artist, mediaTitle).joinToString(" - ")
            }
            cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                .takeIf { it >= 0 }
                ?.let(cursor::getString)
                ?.substringBeforeLast('.')
                ?.trim()
                ?.replace(Regex("(?i)\\s*\\[mqms\\d*]$"), "")
                ?.takeIf(::isMeaningfulSoundTitle)
        }
    }.getOrNull()

    private fun isReadableGlucoseAlertSound(uriText: String?, lowAlarm: Boolean): Boolean {
        val defaultUri = RingtoneManager.getDefaultUri(
            if (lowAlarm) RingtoneManager.TYPE_ALARM else RingtoneManager.TYPE_NOTIFICATION
        )?.toString()
        if (uriText.isNullOrBlank() || uriText == defaultUri) return true
        val uri = Uri.parse(uriText)
        return when (uri.scheme) {
            "file" -> uri.path?.let(::File)?.let { it.isFile && it.canRead() } == true
            else -> runCatching {
                contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
            }.getOrDefault(false)
        }
    }

    private fun importGlucoseAlertSound(uriText: String?, lowAlarm: Boolean): Pair<String?, String>? {
        val systemTitle = if (lowAlarm) "系统闹钟" else "系统通知音"
        val defaultUri = RingtoneManager.getDefaultUri(
            if (lowAlarm) RingtoneManager.TYPE_ALARM else RingtoneManager.TYPE_NOTIFICATION
        )?.toString()
        if (uriText.isNullOrBlank() || uriText == defaultUri) return null to systemTitle

        val source = Uri.parse(uriText)
        val title = glucoseAlertSoundTitle(uriText, lowAlarm)
        val stagingDir = File(cacheDir, "glucose_alert_sounds").apply { mkdirs() }
        val staged = File.createTempFile(if (lowAlarm) "low_" else "high_", ".audio", stagingDir)
        val copied = runCatching {
            contentResolver.openInputStream(source)?.use { input ->
                staged.outputStream().use(input::copyTo)
            } ?: error("selected sound cannot be opened")
            staged.length() > 0L
        }.getOrDefault(false)
        if (!copied) {
            staged.delete()
            Toast.makeText(this, "无法读取该铃声，请重新选择", Toast.LENGTH_LONG).show()
            return null
        }
        return Uri.fromFile(staged).toString() to title
    }

    private fun persistGlucoseAlertSound(
        uriText: String?,
        title: String,
        lowAlarm: Boolean
    ): Pair<String?, String>? {
        val destinationDir = File(filesDir, "glucose_alert_sounds").apply { mkdirs() }
        val importedDestination = File(
            destinationDir,
            if (lowAlarm) "low_alarm.audio" else "high_alarm.audio"
        )
        val recordedDestination = File(
            destinationDir,
            if (lowAlarm) "low_alarm_recording.m4a" else "high_alarm_recording.m4a"
        )
        if (uriText.isNullOrBlank()) {
            importedDestination.delete()
            recordedDestination.delete()
            return null to title
        }
        val uri = Uri.parse(uriText)
        val source = uri.path?.let(::File)
        val stagingDir = File(cacheDir, "glucose_alert_sounds")
        if (uri.scheme == "file" && source != null && source.parentFile == stagingDir) {
            val recorded = isRecordedGlucoseAlarmUri(uriText)
            val destination = if (recorded) recordedDestination else importedDestination
            val copied = runCatching {
                source.copyTo(destination, overwrite = true)
                destination.length() > 0L
            }.getOrDefault(false)
            if (!copied) return null
            if (recorded) importedDestination.delete() else recordedDestination.delete()
            return Uri.fromFile(destination).toString() to title
        }
        val selectedAppFile = runCatching { source?.canonicalPath }.getOrNull()
        val importedPath = runCatching { importedDestination.canonicalPath }
            .getOrDefault(importedDestination.absolutePath)
        val recordedPath = runCatching { recordedDestination.canonicalPath }
            .getOrDefault(recordedDestination.absolutePath)
        if (selectedAppFile != importedPath &&
            selectedAppFile != recordedPath
        ) {
            importedDestination.delete()
            recordedDestination.delete()
        } else if (selectedAppFile == importedPath) {
            recordedDestination.delete()
        } else if (selectedAppFile == recordedPath) {
            importedDestination.delete()
        }
        return uriText to title
    }

    private fun clearStagedGlucoseAlertSounds() {
        File(cacheDir, "glucose_alert_sounds").listFiles()?.forEach(File::delete)
    }

    private fun configureAlertPicker(
        picker: android.widget.NumberPicker,
        minTenths: Int,
        maxTenths: Int,
        value: Double
    ) {
        picker.minValue = minTenths
        picker.maxValue = maxTenths
        picker.displayedValues = Array(maxTenths - minTenths + 1) { index ->
            String.format(Locale.US, "%.1f", (minTenths + index) / 10.0)
        }
        picker.value = (value * 10).roundToInt().coerceIn(minTenths, maxTenths)
        picker.wrapSelectorWheel = false
    }

    private fun configureGlucosePicker(picker: android.widget.NumberPicker, value: Double) {
        picker.minValue = 0
        picker.maxValue = 250
        picker.displayedValues = Array(251) { index -> String.format(Locale.US, "%.1f", index / 10.0) }
        picker.value = (value * 10).roundToInt().coerceIn(picker.minValue, picker.maxValue)
        picker.wrapSelectorWheel = false
    }

    private fun Dialog.showStyled() {
        show()
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val horizontalMargin = (40 * resources.displayMetrics.density).toInt()
            setLayout(resources.displayMetrics.widthPixels - horizontalMargin, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
            decorView.post { PickerThemeStyler.apply(decorView) }
        }
    }

    private fun selectedSource(): Source {
        val selected = GlucoseSourceStore.selected(this)
        return Source(selected.id, selected.name)
    }

    private fun extractGlucoseNumber(value: String): String? =
        GLUCOSE_VALUE_PATTERN.find(value)?.groupValues?.getOrNull(1)

    private fun formatGlucose(value: Double): String {
        return String.format(Locale.US, "%.1f", value)
    }

    private fun formatSignedOffset(value: Double): String =
        String.format(Locale.US, "%+.1f", value)

    private fun sourcePackageFor(source: Source): String =
        GlucoseSourceStore.packageForId(source.id) ?: source.id

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()

    private fun sourceRows(): List<Pair<Source, ItemSourceRowBinding>> = listOf(
        sources[0] to ItemSourceRowBinding.bind(binding.sourceGuijiQ.root),
        sources[1] to ItemSourceRowBinding.bind(binding.sourceGuijiD.root),
        sources[2] to ItemSourceRowBinding.bind(binding.sourceGuijiHealth.root),
        sources[3] to ItemSourceRowBinding.bind(binding.sourceOmron.root),
        sources[4] to ItemSourceRowBinding.bind(binding.sourceOutai.root),
        sources[5] to ItemSourceRowBinding.bind(binding.sourceYuwell.root),
        sources[6] to ItemSourceRowBinding.bind(binding.sourceWeitai.root),
        sources[7] to ItemSourceRowBinding.bind(binding.sourceWeitaiDongtai.root),
        sources[8] to ItemSourceRowBinding.bind(binding.sourceSannuo.root),
        sources[9] to ItemSourceRowBinding.bind(binding.sourceCofoe.root),
        sources[10] to ItemSourceRowBinding.bind(binding.sourceWondfo.root),
        sources[11] to ItemSourceRowBinding.bind(binding.sourceBeiwen.root)
    )

    companion object {
        // Preview switch: false restores the exact pre-V2 photo text palette and role mapping.
        private const val LOCAL_POLARITY_CONTRAST_PREVIEW_ENABLED = false
        @Volatile private var cachedPhotoContrastSignature: String? = null
        @Volatile private var cachedPhotoContrastProfile: PhotoContrastProfile? = null
        const val PREFERENCES = "ui_preferences"
        const val LISTENER_REBIND_RETRY_MILLIS = 1_500L
        const val NOTIFICATION_RECOVERY_INITIAL_DELAY_MILLIS = 3_000L
        const val NOTIFICATION_RECOVERY_RETRY_MILLIS = 4_000L
        const val RECOVERY_SUCCESS_AUTO_DISMISS_MILLIS = 2_000L
        const val MAX_NOTIFICATION_RECOVERY_ATTEMPTS = 2
        const val FIRST_RUN_RECOVERY_GRACE_MILLIS = 45_000L
        const val LISTENER_INITIALIZATION_GRACE_MILLIS = 12_000L
        const val FOREGROUND_REFRESH_MILLIS = 30_000L
        const val COLLAPSED_SOURCE_ROW_COUNT = 4
        const val DEFAULT_TREND_CHART_HEIGHT_DP = 180
        const val PHOTO_TREND_CHART_HEIGHT_DP = 310
        const val IMAGE_DECODE_SIZE = 256
        const val FLOATING_OVERLAY_SOURCE_MAX_SIZE = 2_048
        private const val FLOATING_SAVE_CONFIRMATION_MILLIS = 360L
        const val CUSTOM_ICON_SHORTCUT_ID = "closed_loop_custom_icon"
        const val ACTION_SHORTCUT_PINNED = "com.sam.closedloop.action.SHORTCUT_PINNED"
        const val ACTION_SHOW_SETUP_GUIDE = "com.sam.closedloop.action.SHOW_SETUP_GUIDE"
        const val REQUEST_SHORTCUT_PINNED = 402
        const val KEY_SELECTED_SOURCE = "selected_source"
        const val KEY_NOTIFICATION_PERMISSION_REQUESTED = "assistant_notification_permission_requested"
        const val KEY_CALENDAR_PERMISSION_REQUESTED = "calendar_permission_requested"
        const val KEY_ONBOARDING_VERSION = "first_run_onboarding_version"
        const val KEY_ONBOARDING_COMPLETED_AT = "first_run_onboarding_completed_at"
        const val FIRST_RUN_ONBOARDING_VERSION = 2
        private const val STATE_ACTIVE_PAGE = "primary.active_page"
        private const val STATE_TREND_RANGE = "primary.trend_range"
        private const val STATE_SOURCES_EXPANDED = "primary.sources_expanded"
        val GLUCOSE_VALUE_PATTERN = Regex("(\\d+(?:\\.\\d+)?)")
        val sources = GlucoseSourceStore.supported().map { source ->
            Source(source.id, source.name)
        }
    }

    data class GlucoseTheme(val base: Int, val wash: Int, val ink: Int)
    data class Source(val id: String, val name: String)
    data class OnboardingPage(
        val imageRes: Int?,
        val title: String,
        val description: String,
        val hint: String,
        val action: OnboardingAction? = null,
        val requiresNotificationAccess: Boolean = false
    )
    data class SourceSyncStatus(
        val label: String,
        val listenerHealthy: Boolean,
        val healthy: Boolean,
        val requiresListenerRepair: Boolean,
        val initializing: Boolean
    )
    enum class OnboardingAction {
        NOTIFICATION_LISTENER,
        BATTERY_OPTIMIZATION,
        EXACT_ALARM,
        PERSONALIZATION,
        SOURCE_APP_ACCESS,
        AAPS_BROADCAST,
        ASSISTANT_NOTIFICATIONS
    }
    enum class PersonalImageTarget(val fileName: String) {
        T0("p0_image"),
        T1("p1_image"),
        T2("p2_image"),
        T3("p3_image")
    }
    enum class Page { HOME, ALBUM, INVENTORY, SETTINGS, PROFILE }
}
