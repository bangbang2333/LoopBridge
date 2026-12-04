package com.sam.closedloop.widget

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlucoseWidgetContractTest {
    @Test
    fun `manifest publishes separate 2x2 and 4x2 widget providers`() {
        val manifest = sourceFile(
            "app/src/main/AndroidManifest.xml",
            "src/main/AndroidManifest.xml"
        ).readText()

        assertTrue(manifest.contains(".widget.CompactGlucoseWidgetProvider"))
        assertTrue(manifest.contains("@xml/widget_glucose_compact_info"))
        assertTrue(manifest.contains(".widget.WideGlucoseWidgetProvider"))
        assertTrue(manifest.contains("@xml/widget_glucose_wide_info"))
        assertTrue(manifest.contains(".widget.GlucoseWidgetConfigurationActivity"))
        assertTrue(manifest.contains("android.appwidget.action.APPWIDGET_CONFIGURE"))
    }

    @Test
    fun `widget sizes and layouts keep the approved information hierarchy`() {
        val compactInfo = resource("xml/widget_glucose_compact_info.xml")
        val wideInfo = resource("xml/widget_glucose_wide_info.xml")
        val compactLayout = resource("layout/widget_glucose_compact.xml")
        val wideLayout = resource("layout/widget_glucose_wide.xml")
        val updater = sourceFile(
            "app/src/main/java/com/sam/closedloop/widget/GlucoseWidgetUpdater.kt",
            "src/main/java/com/sam/closedloop/widget/GlucoseWidgetUpdater.kt"
        ).readText()

        assertTrue(compactInfo.contains("android:targetCellWidth=\"2\""))
        assertTrue(compactInfo.contains("android:targetCellHeight=\"2\""))
        assertTrue(compactInfo.contains("android:configure=\"com.sam.closedloop.widget.GlucoseWidgetConfigurationActivity\""))
        assertTrue(compactInfo.contains("reconfigurable|configuration_optional"))
        assertTrue(wideInfo.contains("android:targetCellWidth=\"4\""))
        assertTrue(wideInfo.contains("android:targetCellHeight=\"2\""))
        assertTrue(wideInfo.contains("android:configure=\"com.sam.closedloop.widget.GlucoseWidgetConfigurationActivity\""))
        assertTrue(wideInfo.contains("reconfigurable|configuration_optional"))
        assertTrue(compactLayout.contains("@+id/widgetBackgroundPhoto"))
        assertTrue(compactLayout.contains("@+id/widgetBackgroundDefault"))
        assertTrue(compactLayout.contains("@+id/widgetBackgroundScrim"))
        assertTrue(compactLayout.contains("@+id/widgetTrendArrow"))
        assertTrue(compactLayout.contains("@+id/widgetTime"))
        assertTrue(compactLayout.contains("@+id/widgetLogo"))
        assertTrue(compactLayout.contains("android:layout_alignParentStart=\"true\""))
        assertFalse(compactLayout.contains("android:layout_centerHorizontal=\"true\""))
        assertTrue(compactLayout.contains("android:layout_width=\"32dp\""))
        assertTrue(compactLayout.contains("android:text=\"硅基动感健康\""))
        assertTrue(wideLayout.contains("@+id/widgetChart"))
        assertTrue(wideLayout.contains("@+id/widgetBackgroundPhoto"))
        assertTrue(wideLayout.contains("@+id/widgetBackgroundDefault"))
        assertTrue(wideLayout.contains("@+id/widgetBackgroundScrim"))
        assertTrue(wideLayout.contains("@+id/widgetDivider"))
        assertFalse(wideLayout.contains("@+id/widgetTargetRange"))
        assertTrue(wideLayout.contains("@+id/widgetLogo"))
        assertTrue(wideLayout.contains("android:layout_width=\"34dp\""))
        assertTrue(wideLayout.contains("android:layout_weight=\"0.93\""))
        assertFalse(wideLayout.contains("目标 4.0–10.0"))
        assertFalse(wideLayout.contains("widget_recent_three_hours"))
        assertFalse(compactLayout.contains("闭环助手 ·"))
        assertFalse(wideLayout.contains("闭环助手 ·"))
        assertFalse(compactLayout.contains("校准"))
        assertFalse(wideLayout.contains("校准"))
        assertFalse(updater.contains("compactTitle"))
        assertFalse(updater.contains("compactSourceName"))
        assertTrue(updater.contains("GlucoseWidgetAppearanceResolver.resolve"))
        assertTrue(updater.contains("setColorFilter"))
    }

    @Test
    fun `personal widget photos upload only cropped private copies and support size defaults`() {
        val store = sourceFile(
            "app/src/main/java/com/sam/closedloop/widget/GlucoseWidgetBackgroundStore.kt",
            "src/main/java/com/sam/closedloop/widget/GlucoseWidgetBackgroundStore.kt"
        ).readText()
        val configuration = sourceFile(
            "app/src/main/java/com/sam/closedloop/widget/GlucoseWidgetConfigurationActivity.kt",
            "src/main/java/com/sam/closedloop/widget/GlucoseWidgetConfigurationActivity.kt"
        ).readText()

        assertTrue(store.contains("widget_\$appWidgetId.jpg"))
        assertTrue(store.contains("default_\${kind.name.lowercase()}.jpg"))
        assertTrue(store.contains("fun saveForKind"))
        assertTrue(store.contains("fun clearForKind"))
        assertTrue(store.contains("fun hasBackgroundForKind"))
        assertTrue(store.contains("fun hasWidgets"))
        assertTrue(store.contains("getAppWidgetIds"))
        assertTrue(store.contains("context.filesDir"))
        assertTrue(configuration.contains("EXTRA_EDIT_KIND_DEFAULT"))
        assertTrue(configuration.contains("saveForKind"))
        assertTrue(configuration.contains("clearForKind"))
        assertTrue(configuration.contains("GlucoseWidgetUpdater.refreshAll"))
        assertTrue(configuration.contains("requestPinAppWidget"))
        assertTrue(configuration.contains("isRequestPinAppWidgetSupported"))
        assertTrue(configuration.contains("背景已保存，请确认添加到桌面"))
        assertTrue(configuration.contains("请从桌面的小组件列表添加闭环助手"))
        assertTrue(configuration.contains("choosePhotoWithFullAccess()"))
        assertTrue(configuration.contains("AppPermissionState.mediaAccess(this)"))
        assertTrue(configuration.contains("fullImagePermission.launch(AppPermissionState.mediaRequestPermissions())"))
        assertTrue(configuration.contains("access == AppPermissionState.MediaAccess.FULL"))
        assertTrue(configuration.contains("AppPermissionState.canOpenMediaPicker(access)"))
        assertTrue(configuration.contains("launchPhotoPicker()"))
        assertFalse(configuration.contains("showFullImageAccessRequired"))
        assertTrue(configuration.contains("widgetConfigTransparency"))
        assertTrue(configuration.contains("setTransparencyPercentForKind"))
        assertTrue(configuration.contains("setTransparencyPercent("))
        assertTrue(configuration.contains("completingConfiguration"))
        assertTrue(configuration.contains("isClickable = false"))
        assertTrue(configuration.contains("savingIndicator.visibility = View.VISIBLE"))
        assertTrue(configuration.contains("doneButton.text = \"正在保存，请稍候\""))
        assertTrue(configuration.contains("doneButton.text = \"✓ 已保存\""))
        assertTrue(configuration.contains("doneButton.text = \"重新保存\""))
        assertTrue(configuration.contains("withContext(Dispatchers.Default)"))
        assertTrue(configuration.contains("postDelayed(::finishSavedConfiguration"))
        assertTrue(configuration.contains("卡片设置已保存"))
        val sliderProgress = configuration.substringAfter(
            "override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean)"
        ).substringBefore("override fun onStartTrackingTouch")
        assertTrue(sliderProgress.contains("pendingTransparencyPercent"))
        assertFalse(sliderProgress.contains("setTransparencyPercent"))
        assertFalse(sliderProgress.contains("updateWidget()"))
        val completion = configuration.substringAfter("private fun completeConfiguration()")
            .substringBefore("private fun finishSavedConfiguration()")
        assertTrue(
            completion.indexOf("doneButton.text = \"正在保存，请稍候\"") <
                completion.indexOf("persistPendingTransparency()")
        )
        val configurationLayout = resource("layout/activity_glucose_widget_configuration.xml")
        assertTrue(configurationLayout.contains("android:max=\"100\""))
        assertTrue(configurationLayout.contains("0% 实色"))
        assertTrue(configurationLayout.contains("100% 全透明"))
        assertTrue(configurationLayout.contains("widgetConfigSavingIndicator"))
        assertTrue(store.contains("KIND_TRANSPARENCY_PREFIX"))
        assertTrue(store.contains("WIDGET_TRANSPARENCY_PREFIX"))
        assertTrue(store.contains("KIND_TRANSPARENCY_STATE_PREFIX"))
        assertTrue(store.contains("WIDGET_TRANSPARENCY_STATE_PREFIX"))
        assertTrue(store.contains("edit(commit = true)"))
        assertTrue(store.contains("BridgeStateStore.putAll"))
        assertTrue(store.contains("BridgeStateStore.getLong"))
    }

    @Test
    fun `accepted glucose submits one full update and alternates equivalent layout ids`() {
        val pipeline = sourceFile(
            "app/src/main/java/com/sam/closedloop/notification/NotificationPipelineService.kt",
            "src/main/java/com/sam/closedloop/notification/NotificationPipelineService.kt"
        ).readText()
        val persistentNotification = sourceFile(
            "app/src/main/java/com/sam/closedloop/notification/AssistantPersistentStatusNotification.kt",
            "src/main/java/com/sam/closedloop/notification/AssistantPersistentStatusNotification.kt"
        ).readText()
        val updater = sourceFile(
            "app/src/main/java/com/sam/closedloop/widget/GlucoseWidgetUpdater.kt",
            "src/main/java/com/sam/closedloop/widget/GlucoseWidgetUpdater.kt"
        ).readText()
        val bridgeState = sourceFile(
            "app/src/main/java/com/sam/closedloop/data/BridgeStateStore.kt",
            "src/main/java/com/sam/closedloop/data/BridgeStateStore.kt"
        ).readText()
        val aliases = resource("values/widget_layout_aliases.xml")

        assertTrue(pipeline.contains("trigger = \"accepted_glucose_source_recovered\""))
        val acceptedCard = persistentNotification.substringAfter("fun requestAcceptedRefresh(")
            .substringBefore("private fun refreshInternal(")
        assertTrue(acceptedCard.contains("refreshWidgets = false"))
        assertFalse(pipeline.contains("scheduleRecovery = true"))
        assertTrue(persistentNotification.contains("changed && refreshWidgets"))
        assertTrue(persistentNotification.contains("publish(notification)"))
        assertTrue(persistentNotification.contains("lastSignature = signature"))
        assertFalse(persistentNotification.contains("verifySystemRegistrationLater"))
        assertFalse(persistentNotification.contains("persistent-notification-verifier"))
        assertTrue(updater.contains("nextWidgetLayout"))
        assertTrue(updater.contains("FULL_ALTERNATING_LAYOUT"))
        assertTrue(updater.contains("widget_glucose_compact_a"))
        assertTrue(updater.contains("widget_glucose_compact_b"))
        assertTrue(updater.contains("widget_glucose_wide_a"))
        assertTrue(updater.contains("widget_glucose_wide_b"))
        assertTrue(updater.contains("setImageAlpha\", appearance.backgroundAlpha"))
        assertTrue(updater.contains("R.id.widgetBackgroundDefault"))
        assertFalse(updater.contains("R.id.widgetContent, \"setAlpha\""))
        assertFalse(updater.contains("partiallyUpdateAppWidget"))
        assertFalse(updater.contains("DELAYED_RECOVERY"))
        assertTrue(bridgeState.contains("fun toggleBoolean"))
        assertTrue(aliases.contains("@layout/widget_glucose_compact"))
        assertTrue(aliases.contains("@layout/widget_glucose_wide"))
    }

    @Test
    fun `widget diagnostics retain rendered data remote views size and unverified host boundary`() {
        val updater = sourceFile(
            "app/src/main/java/com/sam/closedloop/widget/GlucoseWidgetUpdater.kt",
            "src/main/java/com/sam/closedloop/widget/GlucoseWidgetUpdater.kt"
        ).readText()

        assertTrue(updater.contains("refresh_requested"))
        assertTrue(updater.contains("state_built"))
        assertTrue(updater.contains("update_submitted"))
        assertFalse(updater.contains("stage = \"remote_views_built\""))
        assertFalse(updater.contains("stage = \"refresh_completed\""))
        assertTrue(updater.contains("remoteViewsBuiltAt"))
        assertTrue(updater.contains("remoteViewsParcelBytes"))
        assertTrue(updater.contains("submissionIndex"))
        assertTrue(updater.contains("submissionCount"))
        assertTrue(updater.contains("refreshCompleted"))
        assertTrue(updater.contains("refreshDurationMillis"))
        assertTrue(updater.contains("operation = \"update_submit\""))
        assertTrue(updater.contains("trace.diagnosticDetails() + state.diagnosticDetails()"))
        assertFalse(updater.contains("val renderDetails = state.diagnosticDetails()"))
        assertTrue(updater.contains("renderSignature"))
        assertTrue(updater.contains("\"value\" to valueMmolL"))
        assertTrue(updater.contains("\"measuredAt\" to measuredAtMillis"))
        assertTrue(updater.contains("SUBMITTED_NOT_HOST_VERIFIED"))
        assertTrue(updater.contains("hostAcknowledgementAvailable"))
    }

    private fun resource(path: String): String = sourceFile(
        "app/src/main/res/$path",
        "src/main/res/$path"
    ).readText()

    private fun sourceFile(vararg candidates: String): File =
        candidates.asSequence().map(::File).firstOrNull(File::isFile)
            ?: error("Cannot locate ${candidates.joinToString()}")
}
