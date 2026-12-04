package com.sam.closedloop.album

import android.content.Context

/** Device-local display preference. It is deliberately independent of server authorization. */
object AlbumVisibilityPreference {
    private const val PREFERENCES = "album_visibility"
    private const val KEY_ENABLED = "enabled"

    fun isEnabled(context: Context): Boolean {
        val preferences = context.applicationContext
            .getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        return resolveEnabled(
            hasUserChoice = preferences.contains(KEY_ENABLED),
            storedEnabled = preferences.getBoolean(KEY_ENABLED, false)
        )
    }

    /** A missing local choice defaults on; an explicit user choice always wins after updates. */
    internal fun resolveEnabled(hasUserChoice: Boolean, storedEnabled: Boolean): Boolean =
        !hasUserChoice || storedEnabled

    fun setEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .commit()
    }
}
