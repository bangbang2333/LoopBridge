package com.sam.closedloop.widget

import android.app.Dialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.lifecycleScope
import com.sam.closedloop.R
import com.sam.closedloop.data.UserPreferencesStore
import com.sam.closedloop.permission.AppPermissionState
import com.sam.closedloop.permission.PermissionDiagnostics
import com.sam.closedloop.ui.IconCropView
import com.sam.closedloop.ui.BackgroundTransparency
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.sam.closedloop.redirectIfFormallyRestricted

class GlucoseWidgetConfigurationActivity : AppCompatActivity() {
    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private var editsKindDefault = false
    private lateinit var kind: GlucoseWidgetKind
    private lateinit var preview: ImageView
    private lateinit var defaultPreview: ImageView
    private lateinit var emptyPreview: TextView
    private lateinit var selectionStatus: TextView
    private lateinit var transparencyValue: TextView
    private lateinit var transparencySlider: SeekBar
    private lateinit var doneButton: TextView
    private lateinit var doneContainer: View
    private lateinit var savingIndicator: ProgressBar
    private var pinRequestHandled = false
    private var completingConfiguration = false
    private var pendingTransparencyPercent = BackgroundTransparency.DEFAULT_PERCENT

    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let(::openCrop)
    }

    private val fullImagePermission = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val access = AppPermissionState.mediaAccess(this)
        PermissionDiagnostics.record(
            this,
            "FULL_IMAGE_ACCESS",
            "request_result",
            access.name,
            "widget_background",
            afterState = access.name
        )
        if (AppPermissionState.canOpenMediaPicker(access)) {
            launchPhotoPicker()
        } else {
            Toast.makeText(this, "未允许相册访问，无法选择图片", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (redirectIfFormallyRestricted(this)) return
        setResult(RESULT_CANCELED)
        pinRequestHandled = savedInstanceState?.getBoolean(STATE_PIN_REQUEST_HANDLED) == true
        editsKindDefault = intent.getBooleanExtra(EXTRA_EDIT_KIND_DEFAULT, false)
        appWidgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        )
        val requestedKind = intent.getStringExtra(EXTRA_WIDGET_KIND)?.let { value ->
            runCatching { GlucoseWidgetKind.valueOf(value) }.getOrNull()
        }
        val resolvedKind = if (editsKindDefault) {
            requestedKind
        } else {
            GlucoseWidgetBackgroundStore.kindFor(this, appWidgetId) ?: requestedKind
        }
        if ((!editsKindDefault && appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) ||
            resolvedKind == null
        ) {
            finish()
            return
        }
        kind = resolvedKind
        setContentView(R.layout.activity_glucose_widget_configuration)
        preview = findViewById(R.id.widgetConfigPreview)
        defaultPreview = findViewById(R.id.widgetConfigPreviewDefault)
        emptyPreview = findViewById(R.id.widgetConfigPreviewEmpty)
        selectionStatus = findViewById(R.id.widgetConfigSelectionStatus)
        transparencyValue = findViewById(R.id.widgetConfigTransparencyValue)
        transparencySlider = findViewById(R.id.widgetConfigTransparency)
        doneButton = findViewById(R.id.widgetConfigDone)
        doneContainer = findViewById(R.id.widgetConfigDoneContainer)
        savingIndicator = findViewById(R.id.widgetConfigSavingIndicator)
        pendingTransparencyPercent = currentTransparencyPercent()
        findViewById<TextView>(R.id.widgetConfigTitle).text = when (kind) {
            GlucoseWidgetKind.COMPACT -> "设置 2×2 卡片背景"
            GlucoseWidgetKind.WIDE -> "设置 4×2 卡片背景"
        }
        findViewById<View>(R.id.widgetConfigChoosePhoto).setOnClickListener {
            choosePhotoWithFullAccess()
        }
        val homeBackgroundButton = findViewById<View>(R.id.widgetConfigUseGlucoseBackground)
        val homeBackground = homeBackgroundFile()
        homeBackgroundButton.visibility = if (homeBackground != null) View.VISIBLE else View.GONE
        homeBackgroundButton.setOnClickListener {
            homeBackgroundFile()?.let(::decodeFile)?.let(::showCropDialog)
                ?: Toast.makeText(this, "请先设置血糖页背景", Toast.LENGTH_SHORT).show()
        }
        findViewById<View>(R.id.widgetConfigUseDefault).setOnClickListener {
            if (editsKindDefault) {
                GlucoseWidgetBackgroundStore.clearForKind(this, kind)
            } else {
                GlucoseWidgetBackgroundStore.clear(this, appWidgetId)
            }
            updateWidget()
            renderPreview()
        }
        doneContainer.setOnClickListener { completeConfiguration() }
        setupTransparencyControl()
        renderPreview()
    }

    private fun setupTransparencyControl() {
        transparencySlider.progress = pendingTransparencyPercent
        transparencySlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                renderTransparencyPreview(progress)
                if (fromUser) pendingTransparencyPercent = BackgroundTransparency.clamp(progress)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
        renderTransparencyPreview(transparencySlider.progress)
    }

    private fun currentTransparencyPercent(): Int = if (editsKindDefault) {
        GlucoseWidgetBackgroundStore.transparencyPercentForKind(this, kind)
    } else {
        GlucoseWidgetBackgroundStore.transparencyPercent(this, appWidgetId, kind)
    }

    private fun renderTransparencyPreview(percent: Int) {
        val clamped = BackgroundTransparency.clamp(percent)
        transparencyValue.text = "背景透明度：${clamped}%"
        val opacity = BackgroundTransparency.opacityAlpha(clamped) / 255f
        defaultPreview.alpha = opacity
        preview.alpha = opacity
    }

    private fun choosePhotoWithFullAccess() {
        val access = AppPermissionState.mediaAccess(this)
        if (access == AppPermissionState.MediaAccess.FULL) {
            PermissionDiagnostics.record(
                this,
                "FULL_IMAGE_ACCESS",
                "already_granted",
                "GRANTED",
                "widget_background",
                beforeState = access.name,
                afterState = access.name
            )
            launchPhotoPicker()
            return
        }
        PermissionDiagnostics.record(
            this,
            "FULL_IMAGE_ACCESS",
            "request_started",
            "STARTED",
            "widget_background",
            beforeState = access.name
        )
        fullImagePermission.launch(AppPermissionState.mediaRequestPermissions())
    }

    private fun launchPhotoPicker() {
        pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    private fun openCrop(uri: Uri) {
        val source = decodeUri(uri)
        if (source == null) {
            Toast.makeText(this, "无法读取这张照片，请重新选择", Toast.LENGTH_SHORT).show()
        } else {
            showCropDialog(source)
        }
    }

    private fun showCropDialog(source: Bitmap) {
        val density = resources.displayMetrics.density
        lateinit var dialog: Dialog
        val cropView = IconCropView(this, kind.aspectRatio).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (360 * density).roundToInt()
            )
            setBitmap(source)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                (18 * density).roundToInt(),
                (18 * density).roundToInt(),
                (18 * density).roundToInt(),
                (10 * density).roundToInt()
            )
            setBackgroundColor(ContextCompat.getColor(context, R.color.surface))
            addView(TextView(this@GlucoseWidgetConfigurationActivity).apply {
                text = "裁剪卡片背景"
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                typeface = ResourcesCompat.getFont(context, R.font.manrope_semibold)
                setPadding(0, 0, 0, (12 * density).roundToInt())
            })
            addView(cropView)
            addView(TextView(this@GlucoseWidgetConfigurationActivity).apply {
                text = "拖动调整位置 · 双指缩放"
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, R.color.text_muted_alt))
                setPadding(0, (10 * density).roundToInt(), 0, (4 * density).roundToInt())
            })
            addView(LinearLayout(this@GlucoseWidgetConfigurationActivity).apply {
                gravity = Gravity.END
                orientation = LinearLayout.HORIZONTAL
                addView(actionText("取消") { dialog.dismiss() })
                addView(actionText("使用此区域", primary = true) {
                    val cropped = cropView.croppedBitmap(kind.outputWidth, kind.outputHeight)
                    if (cropped == null) {
                        Toast.makeText(context, "无法处理这张照片，请重新选择", Toast.LENGTH_SHORT).show()
                    } else {
                        val needsWidget = editsKindDefault &&
                            !GlucoseWidgetBackgroundStore.hasWidgets(context, kind)
                        if (editsKindDefault) {
                            GlucoseWidgetBackgroundStore.saveForKind(context, kind, cropped)
                        } else {
                            GlucoseWidgetBackgroundStore.save(context, appWidgetId, cropped)
                        }
                        cropped.recycle()
                        updateWidget()
                        renderPreview()
                        dialog.dismiss()
                        if (needsWidget) requestPinWidgetIfNeeded()
                    }
                })
            })
        }
        dialog = Dialog(this)
        dialog.setContentView(content)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94f).roundToInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }



    private fun actionText(
        label: String,
        primary: Boolean = false,
        action: () -> Unit
    ): TextView = TextView(this).apply {
        text = label
        textSize = 14f
        setTextColor(
            ContextCompat.getColor(
                context,
                if (primary) R.color.green_primary else R.color.text_muted_alt
            )
        )
        val horizontal = (16 * resources.displayMetrics.density).roundToInt()
        val vertical = (12 * resources.displayMetrics.density).roundToInt()
        setPadding(horizontal, vertical, horizontal, vertical)
        setOnClickListener { action() }
    }

    private fun renderPreview() {
        val background = if (editsKindDefault) {
            GlucoseWidgetBackgroundStore.loadForKind(this, kind)
        } else {
            GlucoseWidgetBackgroundStore.load(this, appWidgetId)
        }
        preview.setImageBitmap(background)
        preview.visibility = if (background == null) View.GONE else View.VISIBLE
        defaultPreview.visibility = if (background == null) View.VISIBLE else View.GONE
        emptyPreview.visibility = if (background == null) View.VISIBLE else View.GONE
        selectionStatus.text = if (background == null) "正在使用默认渐变" else "已使用照片背景"
        transparencySlider.progress = pendingTransparencyPercent
        renderTransparencyPreview(transparencySlider.progress)
        val previewFrame = findViewById<View>(R.id.widgetConfigPreviewFrame)
        previewFrame.post {
            val width = previewFrame.width.takeIf { it > 0 } ?: return@post
            previewFrame.layoutParams = previewFrame.layoutParams.apply {
                height = (width / kind.aspectRatio).roundToInt()
            }
        }
    }

    private fun updateWidget() {
        if (editsKindDefault) {
            GlucoseWidgetUpdater.refreshAll(
                this,
                trigger = "widget_configuration_kind_default_${kind.name}"
            )
        } else {
            GlucoseWidgetUpdater.updateWidget(
                this,
                appWidgetId,
                kind,
                trigger = "widget_configuration_single_${kind.name}"
            )
        }
    }

    private fun completeConfiguration() {
        if (completingConfiguration) return
        completingConfiguration = true
        doneContainer.apply {
            isEnabled = false
            isClickable = false
            alpha = 0.88f
        }
        savingIndicator.visibility = View.VISIBLE
        doneButton.text = "正在保存，请稍候"
        transparencySlider.isEnabled = false
        lifecycleScope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching {
                    persistPendingTransparency()
                    updateWidget()
                }
            }
            if (isFinishing || isDestroyed) return@launch
            result.onFailure {
                completingConfiguration = false
                transparencySlider.isEnabled = true
                savingIndicator.visibility = View.GONE
                doneContainer.apply {
                    isEnabled = true
                    isClickable = true
                    alpha = 1f
                }
                doneButton.text = "重新保存"
                Toast.makeText(
                    this@GlucoseWidgetConfigurationActivity,
                    "保存失败，请重试",
                    Toast.LENGTH_SHORT
                ).show()
                return@launch
            }
            savingIndicator.visibility = View.GONE
            doneContainer.alpha = 1f
            doneButton.text = "✓ 已保存"
            doneContainer.postDelayed(::finishSavedConfiguration, SAVE_CONFIRMATION_MILLIS)
        }
    }

    private fun persistPendingTransparency() {
        if (editsKindDefault) {
            GlucoseWidgetBackgroundStore.setTransparencyPercentForKind(
                this,
                kind,
                pendingTransparencyPercent
            )
        } else {
            GlucoseWidgetBackgroundStore.setTransparencyPercent(
                this,
                appWidgetId,
                pendingTransparencyPercent
            )
        }
    }

    private fun finishSavedConfiguration() {
        if (isFinishing || isDestroyed) return
        if (editsKindDefault) {
            val pinFeedbackShown = requestPinWidgetIfNeeded()
            if (!pinFeedbackShown) showSavedMessage()
            finish()
            return
        }
        setResult(
            RESULT_OK,
            Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        )
        showSavedMessage()
        finish()
    }

    private fun showSavedMessage() {
        Toast.makeText(this, "卡片设置已保存", Toast.LENGTH_SHORT).show()
    }

    private fun requestPinWidgetIfNeeded(): Boolean {
        if (pinRequestHandled || !editsKindDefault ||
            GlucoseWidgetBackgroundStore.hasWidgets(this, kind) ||
            !GlucoseWidgetBackgroundStore.hasBackgroundForKind(this, kind)
        ) return false

        pinRequestHandled = true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            showManualAddMessage()
            return true
        }
        val manager = AppWidgetManager.getInstance(this)
        if (!manager.isRequestPinAppWidgetSupported) {
            showManualAddMessage()
            return true
        }
        val providerClass = when (kind) {
            GlucoseWidgetKind.COMPACT -> CompactGlucoseWidgetProvider::class.java
            GlucoseWidgetKind.WIDE -> WideGlucoseWidgetProvider::class.java
        }
        val requested = runCatching {
            manager.requestPinAppWidget(ComponentName(this, providerClass), null, null)
        }.getOrDefault(false)
        Toast.makeText(
            this,
            if (requested) {
                "背景已保存，请确认添加到桌面"
            } else {
                "背景已保存，请从桌面的小组件列表添加闭环助手"
            },
            Toast.LENGTH_LONG
        ).show()
        return true
    }

    private fun showManualAddMessage() {
        Toast.makeText(
            this,
            "背景已保存，请从桌面的小组件列表添加闭环助手",
            Toast.LENGTH_LONG
        ).show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(STATE_PIN_REQUEST_HANDLED, pinRequestHandled)
        super.onSaveInstanceState(outState)
    }

    private fun homeBackgroundFile(): File? =
        UserPreferencesStore.profile(this).glucoseBackgroundPath
            .takeIf(String::isNotBlank)
            ?.let(::File)
            ?.takeIf(File::isFile)

    private fun decodeFile(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > MAX_SOURCE_SIZE ||
            bounds.outHeight / sampleSize > MAX_SOURCE_SIZE
        ) sampleSize *= 2
        return BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        )
    }

    private fun decodeUri(uri: Uri): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                var sampleSize = 1
                while (info.size.width / sampleSize > MAX_SOURCE_SIZE ||
                    info.size.height / sampleSize > MAX_SOURCE_SIZE
                ) sampleSize *= 2
                decoder.setTargetSampleSize(sampleSize)
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var sampleSize = 1
            while (bounds.outWidth / sampleSize > MAX_SOURCE_SIZE ||
                bounds.outHeight / sampleSize > MAX_SOURCE_SIZE
            ) sampleSize *= 2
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

    companion object {
        private const val SAVE_CONFIRMATION_MILLIS = 520L
        const val EXTRA_WIDGET_KIND = "widget_kind"
        const val EXTRA_EDIT_KIND_DEFAULT = "edit_kind_default"
        private const val STATE_PIN_REQUEST_HANDLED = "pin_request_handled"
        private const val MAX_SOURCE_SIZE = 2048
    }
}
