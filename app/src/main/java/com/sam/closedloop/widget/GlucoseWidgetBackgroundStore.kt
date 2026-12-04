package com.sam.closedloop.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.content.edit
import com.sam.closedloop.ui.BackgroundTransparency
import com.sam.closedloop.data.BridgeStateStore
import java.io.File
import java.io.FileOutputStream

internal enum class GlucoseWidgetKind(
    val outputWidth: Int,
    val outputHeight: Int
) {
    COMPACT(320, 320),
    WIDE(640, 300);

    val aspectRatio: Float
        get() = outputWidth.toFloat() / outputHeight
}

/** Keeps a private, widget-sized copy so launchers never need access to the original photo URI. */
internal object GlucoseWidgetBackgroundStore {
    private const val DIRECTORY_NAME = "widget_backgrounds"
    private const val PREFERENCES_NAME = "widget_background_settings"
    private const val KIND_TRANSPARENCY_PREFIX = "kind_transparency."
    private const val WIDGET_TRANSPARENCY_PREFIX = "widget_transparency."
    private const val KIND_TRANSPARENCY_STATE_PREFIX = "widget.background.transparency.kind."
    private const val WIDGET_TRANSPARENCY_STATE_PREFIX = "widget.background.transparency.id."

    fun kindFor(context: Context, appWidgetId: Int): GlucoseWidgetKind? {
        val provider = AppWidgetManager.getInstance(context)
            .getAppWidgetInfo(appWidgetId)
            ?.provider
            ?.className
        return when (provider) {
            CompactGlucoseWidgetProvider::class.java.name -> GlucoseWidgetKind.COMPACT
            WideGlucoseWidgetProvider::class.java.name -> GlucoseWidgetKind.WIDE
            else -> null
        }
    }

    fun save(context: Context, appWidgetId: Int, bitmap: Bitmap): File {
        gradientMarker(context, appWidgetId).delete()
        return saveBitmap(file(context, appWidgetId), bitmap)
    }

    fun saveForKind(context: Context, kind: GlucoseWidgetKind, bitmap: Bitmap) {
        saveBitmap(defaultFile(context, kind), bitmap)
        appWidgetIds(context, kind).forEach { appWidgetId ->
            save(context, appWidgetId, bitmap)
        }
    }

    fun loadDefault(context: Context, kind: GlucoseWidgetKind): Bitmap? =
        decode(defaultFile(context, kind))

    fun loadForKind(context: Context, kind: GlucoseWidgetKind): Bitmap? {
        return previewFileForKind(context, kind)?.let(::decode)
    }

    fun previewSignatureForKind(context: Context, kind: GlucoseWidgetKind): String? =
        previewFileForKind(context, kind)?.let { file ->
            "${file.absolutePath}:${file.lastModified()}:${file.length()}"
        }

    fun hasBackgroundForKind(context: Context, kind: GlucoseWidgetKind): Boolean =
        defaultFile(context, kind).isFile ||
            appWidgetIds(context, kind).any { appWidgetId -> file(context, appWidgetId).isFile }

    fun hasWidgets(context: Context, kind: GlucoseWidgetKind): Boolean =
        appWidgetIds(context, kind).isNotEmpty()

    fun clearForKind(context: Context, kind: GlucoseWidgetKind) {
        defaultFile(context, kind).delete()
        appWidgetIds(context, kind).forEach { appWidgetId ->
            deleteFilesForWidget(context, appWidgetId)
        }
    }

    fun transparencyPercent(
        context: Context,
        appWidgetId: Int,
        kind: GlucoseWidgetKind
    ): Int {
        if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            storedTransparency(
                context,
                widgetTransparencyStateKey(appWidgetId),
                widgetTransparencyKey(appWidgetId)
            )?.let { return it }
        }
        return storedTransparency(
            context,
            kindTransparencyStateKey(kind),
            kindTransparencyKey(kind)
        ) ?: BackgroundTransparency.DEFAULT_PERCENT
    }

    fun transparencyPercentForKind(context: Context, kind: GlucoseWidgetKind): Int =
        storedTransparency(
            context,
            kindTransparencyStateKey(kind),
            kindTransparencyKey(kind)
        ) ?: BackgroundTransparency.DEFAULT_PERCENT

    fun setTransparencyPercent(context: Context, appWidgetId: Int, percent: Int) {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        val clamped = BackgroundTransparency.clamp(percent)
        check(
            BridgeStateStore.putAll(
                context,
                mapOf(widgetTransparencyStateKey(appWidgetId) to clamped.toString())
            )
        ) { "widget transparency state write failed" }
        preferences(context).edit(commit = true) {
            putInt(widgetTransparencyKey(appWidgetId), clamped)
        }
    }

    fun setTransparencyPercentForKind(
        context: Context,
        kind: GlucoseWidgetKind,
        percent: Int
    ) {
        val clamped = BackgroundTransparency.clamp(percent)
        val widgetIds = appWidgetIds(context, kind)
        val stateValues = buildMap {
            put(kindTransparencyStateKey(kind), clamped.toString())
            widgetIds.forEach { appWidgetId ->
                put(widgetTransparencyStateKey(appWidgetId), clamped.toString())
            }
        }
        check(BridgeStateStore.putAll(context, stateValues)) {
            "widget kind transparency state write failed"
        }
        preferences(context).edit(commit = true) {
            putInt(kindTransparencyKey(kind), clamped)
            widgetIds.forEach { appWidgetId ->
                putInt(widgetTransparencyKey(appWidgetId), clamped)
            }
        }
    }

    fun load(context: Context, appWidgetId: Int): Bitmap? {
        decode(file(context, appWidgetId))?.let { return it }
        if (gradientMarker(context, appWidgetId).isFile) return null
        val kind = kindFor(context, appWidgetId) ?: return null
        return loadDefault(context, kind)
    }

    fun clear(context: Context, appWidgetId: Int) {
        file(context, appWidgetId).delete()
        val marker = gradientMarker(context, appWidgetId)
        marker.parentFile?.mkdirs()
        if (!marker.exists()) marker.createNewFile()
    }

    fun deleteForWidget(context: Context, appWidgetId: Int) {
        deleteFilesForWidget(context, appWidgetId)
        BridgeStateStore.remove(context, widgetTransparencyStateKey(appWidgetId))
        preferences(context).edit(commit = true) {
            remove(widgetTransparencyKey(appWidgetId))
        }
    }

    private fun deleteFilesForWidget(context: Context, appWidgetId: Int) {
        file(context, appWidgetId).delete()
        gradientMarker(context, appWidgetId).delete()
    }

    private fun saveBitmap(destination: File, bitmap: Bitmap): File {
        val directory = checkNotNull(destination.parentFile).apply { mkdirs() }
        val staging = File(directory, "${destination.nameWithoutExtension}.tmp")
        FileOutputStream(staging).use { output ->
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output))
        }
        if (!staging.renameTo(destination)) {
            staging.copyTo(destination, overwrite = true)
            staging.delete()
        }
        check(destination.isFile && destination.length() > 0L)
        return destination
    }

    private fun decode(file: File): Bitmap? {
        if (!file.isFile) return null
        return BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
        )
    }

    private fun previewFileForKind(context: Context, kind: GlucoseWidgetKind): File? {
        defaultFile(context, kind).takeIf(File::isFile)?.let { return it }
        return appWidgetIds(context, kind)
            .asSequence()
            .map { appWidgetId -> file(context, appWidgetId) }
            .firstOrNull(File::isFile)
    }

    private fun appWidgetIds(context: Context, kind: GlucoseWidgetKind): IntArray {
        val provider = when (kind) {
            GlucoseWidgetKind.COMPACT -> CompactGlucoseWidgetProvider::class.java
            GlucoseWidgetKind.WIDE -> WideGlucoseWidgetProvider::class.java
        }
        return AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, provider))
    }

    private fun defaultFile(context: Context, kind: GlucoseWidgetKind): File =
        File(File(context.filesDir, DIRECTORY_NAME), "default_${kind.name.lowercase()}.jpg")

    private fun file(context: Context, appWidgetId: Int): File =
        File(File(context.filesDir, DIRECTORY_NAME), "widget_$appWidgetId.jpg")

    private fun gradientMarker(context: Context, appWidgetId: Int): File =
        File(File(context.filesDir, DIRECTORY_NAME), "widget_$appWidgetId.gradient")

    private fun preferences(context: Context) = context.applicationContext
        .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    private fun storedTransparency(
        context: Context,
        stateKey: String,
        legacyPreferenceKey: String
    ): Int? {
        BridgeStateStore.getLong(context, stateKey)?.let { stored ->
            return BackgroundTransparency.clamp(stored.coerceIn(0L, 100L).toInt())
        }
        val legacyPreferences = preferences(context)
        if (!legacyPreferences.contains(legacyPreferenceKey)) return null
        return BackgroundTransparency.clamp(
            legacyPreferences.getInt(
                legacyPreferenceKey,
                BackgroundTransparency.DEFAULT_PERCENT
            )
        ).also { migrated ->
            BridgeStateStore.putLong(context, stateKey, migrated.toLong())
        }
    }

    private fun kindTransparencyKey(kind: GlucoseWidgetKind): String =
        "$KIND_TRANSPARENCY_PREFIX${kind.name}"

    private fun widgetTransparencyKey(appWidgetId: Int): String =
        "$WIDGET_TRANSPARENCY_PREFIX$appWidgetId"

    private fun kindTransparencyStateKey(kind: GlucoseWidgetKind): String =
        "$KIND_TRANSPARENCY_STATE_PREFIX${kind.name}"

    private fun widgetTransparencyStateKey(appWidgetId: Int): String =
        "$WIDGET_TRANSPARENCY_STATE_PREFIX$appWidgetId"
}
