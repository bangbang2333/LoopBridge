package com.sam.closedloop.widget

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetGuideContractTest {
    @Test
    fun `display settings exposes widget guide and background actions`() {
        val settings = resource("layout/activity_main.xml")
        val surface = source(
            "app/src/main/java/com/sam/closedloop/PrimarySurface.kt",
            "src/main/java/com/sam/closedloop/PrimarySurface.kt"
        )

        assertTrue(settings.contains("@+id/profileWidgetGuideSetting"))
        assertTrue(settings.contains("android:text=\"桌面小组件\""))
        assertFalse(settings.contains("android:text=\"查看卡片样式与添加方法\""))
        assertTrue(settings.contains("@+id/profileWidgetBackgroundSetting"))
        assertTrue(settings.contains("@+id/profileWidgetBackgroundPreview"))
        assertTrue(settings.contains("@+id/profileWidgetTransparencySummary"))
        assertTrue(settings.contains("android:text=\"背景透明度 2×2 0% · 4×2 0%\""))
        assertTrue(settings.contains("@+id/profileWidgetEditHint"))
        val valuePreview = settings.substringAfter("@+id/profileWidgetValuePreview")
            .substringBefore(">")
        assertTrue(valuePreview.contains("android:layout_gravity=\"top|start\""))
        assertTrue(valuePreview.contains("android:layout_marginTop=\"16dp\""))
        assertTrue(settings.contains("@+id/profileWidgetBackgroundResetButton"))
        assertTrue(settings.contains("android:text=\"编辑\""))
        assertTrue(settings.contains("android:text=\"重置\""))
        assertTrue(surface.contains("WidgetGuideActivity::class.java"))
        assertTrue(surface.contains("showWidgetBackgroundSizeDialog()"))
        assertTrue(surface.contains("showWidgetBackgroundResetDialog()"))
        assertTrue(surface.contains("R.layout.dialog_choice"))
        assertTrue(surface.contains("dialog.showStyled()"))
        assertTrue(surface.contains("编辑小组件背景"))
        assertTrue(surface.contains("当前血糖与三小时趋势"))
        assertFalse(surface.contains("PopupMenu"))
        assertTrue(surface.contains("renderWidgetBackgroundSettings()"))
        assertTrue(surface.contains("GlucoseWidgetBackgroundStore.transparencyPercentForKind"))
        assertTrue(surface.contains("\"背景透明度 2×2 \${compactTransparency}% · 4×2 \${wideTransparency}%\""))
        assertTrue(surface.contains("GlucoseWidgetConfigurationActivity.EXTRA_EDIT_KIND_DEFAULT"))
        assertTrue(surface.contains("GlucoseWidgetKind.COMPACT"))
        assertTrue(surface.contains("GlucoseWidgetKind.WIDE"))

        val guideRow = settings.substringAfter("@+id/profileWidgetGuideSetting")
            .substringBefore("</LinearLayout>\n                    </LinearLayout>")
        assertFalse(guideRow.contains("SwitchCompat"))
        assertFalse(guideRow.contains("android:text=\"删除\""))
    }

    @Test
    fun `guide shows both real widget layouts and vendor neutral add steps`() {
        val manifest = source(
            "app/src/main/AndroidManifest.xml",
            "src/main/AndroidManifest.xml"
        )
        val layout = resource("layout/activity_widget_guide.xml")
        val activity = source(
            "app/src/main/java/com/sam/closedloop/WidgetGuideActivity.kt",
            "src/main/java/com/sam/closedloop/WidgetGuideActivity.kt"
        )
        val updater = source(
            "app/src/main/java/com/sam/closedloop/widget/GlucoseWidgetUpdater.kt",
            "src/main/java/com/sam/closedloop/widget/GlucoseWidgetUpdater.kt"
        )

        assertTrue(manifest.contains("android:name=\".WidgetGuideActivity\""))
        assertTrue(manifest.contains("android:name=\".WidgetGuideActivity\"\n            android:exported=\"false\""))
        assertTrue(layout.contains("@+id/compactPreview"))
        assertTrue(layout.contains("@+id/widePreview"))
        assertTrue(layout.contains("@+id/guideContent"))
        assertFalse(layout.contains("<ScrollView"))
        assertTrue(layout.contains("android:text=\"2×2\""))
        assertTrue(layout.contains("android:text=\"4×2\""))
        assertTrue(layout.contains("小组件/桌面插件 → 闭环助手"))
        assertTrue(activity.contains("GlucoseWidgetUpdater.previewViews"))
        assertTrue(activity.contains("GlucoseWidgetKind.COMPACT"))
        assertTrue(activity.contains("GlucoseWidgetKind.WIDE"))
        assertTrue(activity.contains("preview.apply(applicationContext, container)"))
        assertTrue(activity.contains("WIDE_PREVIEW_WIDTH_DP = 390"))
        assertTrue(activity.contains("view.scaleX = scale"))
        assertTrue(activity.contains("view.scaleY = scale"))
        assertTrue(updater.contains("R.layout.widget_glucose_compact"))
        assertTrue(updater.contains("R.layout.widget_glucose_wide"))
        assertTrue(updater.contains("interactive = false"))
    }

    private fun resource(path: String): String = source(
        "app/src/main/res/$path",
        "src/main/res/$path"
    )

    private fun source(vararg candidates: String): String = candidates
        .asSequence()
        .map(::File)
        .firstOrNull(File::isFile)
        ?.readText()
        ?: error("Cannot locate ${candidates.joinToString()}")
}
