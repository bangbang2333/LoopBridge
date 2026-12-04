package com.sam.closedloop.notification

import android.content.Context
import android.content.res.Configuration
import android.view.View
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView

internal object SiliconNotificationRemoteViewsReader {
    private data class ResourceKey(val packageName: String, val sourceDir: String, val configuration: String)
    private data class ResourceIds(val controls: Map<String, Int>, val layouts: Map<Int, String?>)
    private val cachedIds = linkedMapOf<ResourceKey, ResourceIds>()
    private val commonNames = listOf(
        SiliconNotificationCardContract.VALUE_VIEW, SiliconNotificationCardContract.TIME_VIEW,
        SiliconNotificationCardContract.TREND_VIEW
    )
    private val healthNames = listOf(
        "tv_value", "tv_unit", "tv_data_time", SiliconNotificationCardContract.TREND_VIEW,
        "tv_status_body", "iv_remaining_row", "tv_remaining_prefix", "tv_remaining_minutes", "tv_remaining_suffix"
    )

    /** Cache only immutable resource IDs, never an inflated card or its previous values/trend.
     * sourceDir identifies the installed APK set; the configuration key handles resources
     * changing for locale, density or night mode. The caller still verifies the package version.
     */
    @Synchronized
    private fun resourceIds(context: Context, remoteViews: RemoteViews): ResourceIds {
        val key = ResourceKey(context.packageName, context.applicationInfo.sourceDir.orEmpty(),
            Configuration(context.resources.configuration).toString())
        val existing = cachedIds[key]
        if (existing != null && existing.layouts.containsKey(remoteViews.layoutId)) return existing
        val controls = existing?.controls ?: (if (context.packageName == SiliconNotificationCardContract.HEALTH_PACKAGE) {
            healthNames
        } else commonNames).associateWith { context.resources.getIdentifier(it, "id", context.packageName) }
        val layoutName = runCatching { context.resources.getResourceEntryName(remoteViews.layoutId) }.getOrNull()
        val ids = ResourceIds(controls, existing?.layouts.orEmpty() + (remoteViews.layoutId to layoutName))
        // There is only one selected source; discard older installations/configurations of it.
        cachedIds.keys.removeAll { it.packageName == key.packageName && it != key }
        if (cachedIds.size >= 4 && key !in cachedIds) cachedIds.remove(cachedIds.keys.first())
        cachedIds[key] = ids
        return ids
    }

    fun isEffectivelyVisible(view: View): Boolean {
        var current: View? = view
        // RemoteViews are inflated off-screen: isShown also requires a window and is unsuitable.
        while (current != null) {
            if (current.visibility != View.VISIBLE) return false
            current = current.parent as? View
        }
        return true
    }

    fun snapshot(
        context: Context,
        remoteViews: RemoteViews,
        root: View,
        trend: String?
    ): SiliconNotificationCardContract.Slot {
        val packageName = context.packageName
        val ids = resourceIds(context, remoteViews)
        fun control(name: String): View? {
            val id = ids.controls[name] ?: 0
            return if (id == 0) null else root.findViewById<View>(id)
        }
        val layoutName = if (remoteViews.`package` == packageName) ids.layouts[remoteViews.layoutId] else null
        if (packageName == SiliconNotificationCardContract.HEALTH_PACKAGE &&
            layoutName == SiliconNotificationCardContract.HEALTH_STATUS_LAYOUT
        ) {
            val body = control("tv_status_body") as? TextView
            val row = control("iv_remaining_row")
            fun visibleText(name: String): String? = (control(name) as? TextView)
                ?.takeIf(::isEffectivelyVisible)?.text?.toString()?.trim()?.takeIf(String::isNotEmpty)
            val remaining = if (row?.let(::isEffectivelyVisible) == true) {
                listOfNotNull(visibleText("tv_remaining_prefix"), visibleText("tv_remaining_minutes"),
                    visibleText("tv_remaining_suffix")).joinToString("").takeIf(String::isNotEmpty)
            } else null
            val bodyText = body?.takeIf(::isEffectivelyVisible)?.text?.toString()?.trim()?.takeIf(String::isNotEmpty)
            val statusText = if (remaining != null && bodyText == "传感器初始化中") {
                remaining
            } else listOfNotNull(bodyText, remaining).distinct().joinToString(" | ").ifBlank { null }
            return SiliconNotificationCardContract.Slot(
                name = "", layoutName = layoutName, controlsPresent = body != null,
                valueText = statusText, timeText = null, valueVisible = statusText != null,
                timeVisible = false, trendVisible = false, trend = null
            )
        }
        val health = packageName == SiliconNotificationCardContract.HEALTH_PACKAGE
        val value = control(if (health) "tv_value" else SiliconNotificationCardContract.VALUE_VIEW) as? TextView
        val time = control(if (health) "tv_data_time" else SiliconNotificationCardContract.TIME_VIEW) as? TextView
        val unit = if (health) control("tv_unit") as? TextView else null
        val arrow = control(SiliconNotificationCardContract.TREND_VIEW) as? ImageView
        val unitVisible = !health || unit?.let(::isEffectivelyVisible) == true
        return SiliconNotificationCardContract.Slot(
            name = "", // Filled by the caller so the snapshot carries its RemoteViews slot.
            layoutName = layoutName,
            controlsPresent = value != null && time != null && arrow != null && (!health || unit != null),
            valueText = if (health) {
                if (unitVisible) "${value?.text?.toString().orEmpty()} ${unit?.text?.toString().orEmpty()}".trim() else null
            } else value?.text?.toString(),
            timeText = time?.text?.toString(),
            valueVisible = value?.let(::isEffectivelyVisible) == true && unitVisible,
            timeVisible = time?.let(::isEffectivelyVisible) == true,
            trendVisible = arrow?.let(::isEffectivelyVisible) == true,
            trend = trend
        )
    }
}
