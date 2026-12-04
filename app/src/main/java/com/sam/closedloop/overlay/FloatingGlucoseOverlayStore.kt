package com.sam.closedloop.overlay

import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import com.sam.closedloop.data.BridgeStateStore
import com.sam.closedloop.ui.BackgroundTransparency
import java.io.File

object FloatingGlucoseOverlayStore {
    const val ACTION_SETTINGS_CHANGED =
        "com.sam.closedloop.action.FLOATING_GLUCOSE_OVERLAY_SETTINGS_CHANGED"
    const val ASPECT_RATIO = 120f / 44f

    private const val PREFS = "floating_glucose_overlay"
    private const val STATE_ENABLED = "floating_overlay.enabled"
    private const val STATE_BACKGROUND_TRANSPARENCY_PERCENT =
        "floating_overlay.background_transparency_percent"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_X = "x"
    private const val KEY_Y = "y"
    private const val KEY_HIDDEN = "hidden"
    private const val KEY_SIDE = "side"
    private const val KEY_BACKGROUND_TRANSPARENCY_PERCENT = "background_transparency_percent"
    private const val BACKGROUND_DIRECTORY = "floating_overlay"
    private const val BACKGROUND_FILE = "face_background.png"

    enum class Side { LEFT, RIGHT }

    fun isEnabled(context: Context): Boolean = BridgeStateStore.getBooleanWithLegacy(
        context = context,
        key = STATE_ENABLED,
        legacyPrefsName = PREFS,
        legacyKey = KEY_ENABLED,
        defaultValue = false
    )

    fun setEnabled(context: Context, enabled: Boolean) {
        BridgeStateStore.putBoolean(context, STATE_ENABLED, enabled)
        prefs(context).edit {
            putBoolean(KEY_ENABLED, enabled)
            if (!enabled) putBoolean(KEY_HIDDEN, false)
        }
    }

    fun x(context: Context): Int = prefs(context).getInt(KEY_X, Int.MIN_VALUE)

    fun y(context: Context): Int = prefs(context).getInt(KEY_Y, Int.MIN_VALUE)

    fun savePosition(context: Context, x: Int, y: Int) {
        prefs(context).edit {
            putInt(KEY_X, x)
            putInt(KEY_Y, y)
        }
    }

    fun isHidden(context: Context): Boolean = prefs(context).getBoolean(KEY_HIDDEN, false)

    fun hiddenSide(context: Context): Side = runCatching {
        Side.valueOf(prefs(context).getString(KEY_SIDE, Side.RIGHT.name) ?: Side.RIGHT.name)
    }.getOrDefault(Side.RIGHT)

    fun saveHidden(context: Context, hidden: Boolean, side: Side) {
        prefs(context).edit {
            putBoolean(KEY_HIDDEN, hidden)
            putString(KEY_SIDE, side.name)
        }
    }

    fun backgroundTransparencyPercent(context: Context): Int {
        BridgeStateStore.getLong(context, STATE_BACKGROUND_TRANSPARENCY_PERCENT)?.let { stored ->
            return BackgroundTransparency.clamp(stored.coerceIn(0L, 100L).toInt())
        }
        val legacy = BackgroundTransparency.clamp(
            prefs(context).getInt(
                KEY_BACKGROUND_TRANSPARENCY_PERCENT,
                BackgroundTransparency.DEFAULT_PERCENT
            )
        )
        BridgeStateStore.putLong(
            context,
            STATE_BACKGROUND_TRANSPARENCY_PERCENT,
            legacy.toLong()
        )
        return legacy
    }

    fun setBackgroundTransparencyPercent(context: Context, percent: Int) {
        val clamped = BackgroundTransparency.clamp(percent)
        check(
            BridgeStateStore.putAll(
                context,
                mapOf(STATE_BACKGROUND_TRANSPARENCY_PERCENT to clamped.toString())
            )
        ) { "floating overlay transparency state write failed" }
        prefs(context).edit(commit = true) {
            putInt(KEY_BACKGROUND_TRANSPARENCY_PERCENT, clamped)
        }
    }

    fun backgroundFile(context: Context): File =
        File(File(context.filesDir, BACKGROUND_DIRECTORY), BACKGROUND_FILE)

    fun notifyChanged(context: Context) {
        context.applicationContext.sendBroadcast(
            Intent(ACTION_SETTINGS_CHANGED).setPackage(context.packageName)
        )
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
