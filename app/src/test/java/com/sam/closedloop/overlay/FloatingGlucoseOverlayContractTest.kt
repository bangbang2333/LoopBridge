package com.sam.closedloop.overlay

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingGlucoseOverlayContractTest {
    @Test
    fun `manifest and profile display settings expose overlay capability`() {
        val manifest = projectFile("app/src/main/AndroidManifest.xml").readText()
        val layout = projectFile("app/src/main/res/layout/activity_main.xml").readText()
        val surface = projectFile("app/src/main/java/com/sam/closedloop/PrimarySurface.kt").readText()
        assertTrue(manifest.contains("android.permission.SYSTEM_ALERT_WINDOW"))
        assertTrue(layout.contains("floatingOverlaySetting"))
        assertTrue(layout.indexOf("floatingOverlaySetting") < layout.indexOf("profileGlucoseBackgroundSetting"))
        assertTrue(!layout.contains("floatingOverlayBackgroundSetting"))
        assertTrue(surface.contains("showFloatingOverlayFaceCrop"))
        assertTrue(surface.contains("PortraitFocusAnalyzer::strongestFace"))
        assertTrue(surface.contains("FloatingOverlayFaceCrop.suggestedBoundsFromEyes"))
        assertTrue(!surface.contains("com.google.mlkit"))
        assertTrue(!surface.contains("FaceDetection.getClient"))
        assertTrue(layout.contains("悬浮球"))
        assertTrue(!layout.contains("悬浮窗"))
        assertTrue(layout.split("floatingOverlaySetting").size == 2)
        assertTrue(layout.contains("floatingOverlayEditHint"))
        assertTrue(layout.contains("floatingOverlayOpacitySummary"))
        val overlayPreview = layout.substringAfter(
            "android:id=\"@+id/floatingOverlayPreviewContainer\""
        ).substringBefore(">")
        assertTrue(overlayPreview.contains("android:layout_width=\"52dp\""))
        val overlayEditHint = layout.substringAfter("android:id=\"@+id/floatingOverlayEditHint\"")
            .substringBefore("/>")
        assertTrue(overlayEditHint.contains("android:text=\"编辑\""))
        assertTrue(overlayEditHint.contains("@drawable/bg_dialog_button_primary"))
        assertTrue(!layout.contains("floatingOverlayStatusText"))
        assertTrue(!surface.contains("binding.floatingOverlayStatusText"))
        assertTrue(!surface.contains("可拖动，贴边"))
    }

    @Test
    fun `runtime refreshes overlay when glucose or settings change`() {
        val runtime = projectFile(
            "app/src/main/java/com/sam/closedloop/notification/RuntimeService.kt"
        ).readText()
        assertTrue(runtime.contains("NotificationPipelineService.ACTION_GLUCOSE_UPDATED"))
        assertTrue(runtime.contains("FloatingGlucoseOverlayStore.ACTION_SETTINGS_CHANGED"))
        assertTrue(runtime.contains("floatingOverlayController?.refresh()"))
        val store = projectFile(
            "app/src/main/java/com/sam/closedloop/overlay/FloatingGlucoseOverlayStore.kt"
        ).readText()
        assertTrue(store.contains("BridgeStateStore.getBooleanWithLegacy"))
        assertTrue(store.contains("BridgeStateStore.putBoolean(context, STATE_ENABLED, enabled)"))
        assertTrue(store.contains("KEY_BACKGROUND_TRANSPARENCY_PERCENT"))
        assertTrue(store.contains("STATE_BACKGROUND_TRANSPARENCY_PERCENT"))
        assertTrue(store.contains("BridgeStateStore.getLong(context, STATE_BACKGROUND_TRANSPARENCY_PERCENT)"))
        assertTrue(store.contains("prefs(context).getInt("))
        assertTrue(store.contains("BridgeStateStore.putLong("))
        assertTrue(store.contains("BridgeStateStore.putAll"))
        assertTrue(store.contains("edit(commit = true)"))
        assertTrue(store.contains("setBackgroundTransparencyPercent"))
        val surface = projectFile("app/src/main/java/com/sam/closedloop/PrimarySurface.kt").readText()
        assertTrue(surface.contains("RuntimeService.start(this, \"floating_overlay_disabled\")"))
        assertTrue(surface.contains("showFloatingOverlayBackgroundSettings()"))
        assertTrue(surface.contains("背景透明度：\${clamped}%"))
        assertTrue(surface.contains("悬浮球设置已保存"))
        val floatingSettings = surface.substringAfter(
            "private fun showFloatingOverlayBackgroundSettings()"
        ).substringBefore("private fun resetFloatingOverlayBackground()")
        val sliderProgress = floatingSettings.substringAfter(
            "override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean)"
        ).substringBefore("override fun onStartTrackingTouch")
        assertTrue(sliderProgress.contains("pendingPercent"))
        assertTrue(!sliderProgress.contains("setBackgroundTransparencyPercent"))
        assertTrue(!sliderProgress.contains("notifyChanged"))
    }

    @Test
    fun `overlay uses the same freshness decision as widgets`() {
        val controller = projectFile(
            "app/src/main/java/com/sam/closedloop/overlay/FloatingGlucoseOverlayController.kt"
        ).readText()

        assertTrue(controller.contains("BridgeHealthEvaluator.evaluate(appContext)"))
        assertTrue(controller.contains("GlucoseWidgetPolicy.decide("))
        assertTrue(controller.contains("decision.showReading &&"))
        assertTrue(controller.contains("parsedValue != null"))
        assertTrue(controller.contains("parsedMeasuredAt != null"))
        assertTrue(controller.contains("GlucoseSourceStore.selected(appContext)"))
        assertTrue(controller.contains("source.packageName"))
    }

    @Test
    fun `photo background reuses glucose page contrast adaptation`() {
        val controller = projectFile(
            "app/src/main/java/com/sam/closedloop/overlay/FloatingGlucoseOverlayController.kt"
        ).readText()
        assertTrue(controller.contains("BackgroundContrastAnalyzer::analyze"))
        assertTrue(controller.contains("PhotoTextOutlinePolicy.resolve"))
        assertTrue(controller.contains("GlucoseContrastFamily.LOW"))
        assertTrue(controller.contains("GlucoseContrastFamily.VERY_HIGH"))
        assertTrue(controller.contains("valuePaint.measureText(valueText) +"))
        assertTrue(controller.contains("detailLeft = valueLeft + valuePaint.measureText(valueText)"))
        assertTrue(controller.contains("contentRight = 11f * density"))
        assertTrue(controller.contains("LinearGradient("))
        assertTrue(controller.contains("backgroundPaint.alpha = backgroundAlpha"))
        assertTrue(controller.contains("photoPaint.alpha = backgroundAlpha"))
        assertTrue(controller.contains("BackgroundTransparency.scaleAlpha("))
        assertTrue(!controller.contains("view.alpha = BackgroundTransparency"))
        val preview = projectFile(
            "app/src/main/res/drawable/bg_floating_overlay_preview.xml"
        ).readText()
        assertTrue(preview.contains("<gradient"))
        val settings = projectFile(
            "app/src/main/res/layout/dialog_floating_overlay_background.xml"
        ).readText()
        assertTrue(settings.contains("android:max=\"100\""))
        assertTrue(settings.contains("0% 实色"))
        assertTrue(settings.contains("100% 全透明"))
    }

    @Test
    fun `overlay renders a compact supported trend to the left of time without widening`() {
        assertEquals("→", FloatingGlucoseOverlayTrend.displayText("Flat"))
        assertEquals("↗", FloatingGlucoseOverlayTrend.displayText("↗"))
        assertEquals("↑", FloatingGlucoseOverlayTrend.displayText("SingleUp"))
        assertEquals("↘", FloatingGlucoseOverlayTrend.displayText("FortyFiveDown"))
        assertEquals("↓", FloatingGlucoseOverlayTrend.displayText("↓"))
        assertEquals("", FloatingGlucoseOverlayTrend.displayText("up"))

        val controller = projectFile(
            "app/src/main/java/com/sam/closedloop/overlay/FloatingGlucoseOverlayController.kt"
        ).readText()
        assertTrue(controller.contains("latest?.arrowText.takeIf { showReading }"))
        assertTrue(controller.contains("detailRight - detailPaint.measureText(timeText) - trendGap"))
        assertTrue(controller.contains("canvas.drawText(arrowText, arrowRight, 16f * density"))
        assertTrue(!controller.substringAfter("fun requiredExpandedWidthPx()")
            .substringBefore("fun setHiddenState").contains("trendPaint.measureText"))
    }

    @Test
    fun `drag follows display frames and edge hide uses elastic animation`() {
        val controller = projectFile(
            "app/src/main/java/com/sam/closedloop/overlay/FloatingGlucoseOverlayController.kt"
        ).readText()
        assertTrue(controller.contains("view.postOnAnimation(dragFrame)"))
        assertTrue(controller.contains("FloatingOverlayMotionPolicy.follow"))
        assertTrue(controller.contains("animateHide("))
        assertTrue(controller.contains("FloatingOverlayMotionPolicy.edgeSnapProgress"))
        assertTrue(controller.contains("FloatingOverlayMotionPolicy.elasticScale"))
        assertTrue(controller.contains("animateExpand("))
        assertTrue(controller.contains("hiddenWidth = dp(24f)"))
        assertTrue(controller.contains("canvas.drawCircle(handleCenterX"))
    }

    private fun projectFile(path: String): File {
        val direct = File(path)
        if (direct.isFile) return direct
        return File("../$path")
    }
}
