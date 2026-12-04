package com.sam.closedloop.ui

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit

/** Follows the system by default, while preserving every explicit user choice across updates. */
object ThemePreferenceStore {
    private const val PREFERENCES = "appearance_preferences"
    private const val KEY_FOLLOW_SYSTEM = "follow_system"
    private const val DEFAULT_FOLLOW_SYSTEM = true

    fun followsSystem(context: Context): Boolean =
        resolveStoredChoice(readStoredChoice(context).getOrNull())

    private fun readStoredChoice(context: Context): Result<Boolean?> = runCatching {
        val preferences = context.applicationContext
            .getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        if (preferences.contains(KEY_FOLLOW_SYSTEM)) {
            preferences.getBoolean(KEY_FOLLOW_SYSTEM, DEFAULT_FOLLOW_SYSTEM)
        } else {
            null
        }
    }

    fun setFollowsSystem(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit(commit = true) { putBoolean(KEY_FOLLOW_SYSTEM, enabled) }
    }

    fun apply(context: Context) {
        // Unlike normal appearance reads, startup deliberately surfaces a corrupt preference to
        // RuntimeApplication so it can persist the exact failure and continue with the manifest
        // theme. Other callers use followsSystem(), which safely falls back to the system theme.
        val desiredMode = resolveNightMode(resolveStoredChoice(readStoredChoice(context).getOrThrow()))
        if (AppCompatDelegate.getDefaultNightMode() != desiredMode) {
            AppCompatDelegate.setDefaultNightMode(desiredMode)
        }
    }

    fun themedContext(context: Context): Context {
        val configuration = Configuration(context.resources.configuration)
        val nightMode = if (followsSystem(context)) {
            configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        } else {
            Configuration.UI_MODE_NIGHT_NO
        }
        configuration.uiMode =
            (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightMode
        return context.createConfigurationContext(configuration)
    }

    fun isDark(context: Context): Boolean {
        val themed = themedContext(context)
        return themed.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
    }

    internal fun resolveNightMode(followsSystem: Boolean): Int =
        if (followsSystem) {
            AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        } else {
            AppCompatDelegate.MODE_NIGHT_NO
        }

    internal fun resolveStoredChoice(storedChoice: Boolean?): Boolean =
        storedChoice ?: DEFAULT_FOLLOW_SYSTEM
}
