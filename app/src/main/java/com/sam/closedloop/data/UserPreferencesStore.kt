package com.sam.closedloop.data

import android.content.Context
import androidx.core.content.edit

data class UserProfile(
    val name: String = "糖友",
    val gender: String = "",
    val birthDate: String = "",
    val diabetesType: String = "",
    val avatarPath: String = "",
    val glucoseBackgroundPath: String = "",
    val appIconPath: String = "",
    val appIconShortcutAdded: Boolean = false
)

data class GlucoseTargetRange(val lowMmolL: Double = 4.0, val highMmolL: Double = 10.0)

object UserPreferencesStore {
    private const val PREFS = "user_preferences"
    private const val KEY_NAME = "name"
    private const val KEY_GENDER = "gender"
    private const val KEY_BIRTH_DATE = "birth_date"
    private const val KEY_DIABETES_TYPE = "diabetes_type"
    private const val KEY_AVATAR_PATH = "avatar_path"
    private const val KEY_GLUCOSE_BACKGROUND_PATH = "glucose_background_path"
    private const val KEY_APP_ICON_PATH = "app_icon_path"
    private const val KEY_APP_ICON_SHORTCUT_ADDED = "app_icon_shortcut_added"
    private const val KEY_LOW = "target_low"
    private const val KEY_HIGH = "target_high"

    fun profile(context: Context): UserProfile = prefs(context).run {
        UserProfile(
            getString(KEY_NAME, "糖友") ?: "糖友",
            getString(KEY_GENDER, "") ?: "",
            getString(KEY_BIRTH_DATE, "") ?: "",
            getString(KEY_DIABETES_TYPE, "") ?: "",
            getString(KEY_AVATAR_PATH, "") ?: "",
            getString(KEY_GLUCOSE_BACKGROUND_PATH, "") ?: "",
            getString(KEY_APP_ICON_PATH, "") ?: "",
            getBoolean(KEY_APP_ICON_SHORTCUT_ADDED, false)
        )
    }

    fun saveProfile(context: Context, profile: UserProfile) {
        prefs(context).edit {
            putString(KEY_NAME, profile.name)
            putString(KEY_GENDER, profile.gender)
            putString(KEY_BIRTH_DATE, profile.birthDate)
            putString(KEY_DIABETES_TYPE, profile.diabetesType)
            putString(KEY_AVATAR_PATH, profile.avatarPath)
            putString(KEY_GLUCOSE_BACKGROUND_PATH, profile.glucoseBackgroundPath)
            putString(KEY_APP_ICON_PATH, profile.appIconPath)
            putBoolean(KEY_APP_ICON_SHORTCUT_ADDED, profile.appIconShortcutAdded)
        }
    }

    fun targetRange(context: Context): GlucoseTargetRange = prefs(context).run {
        GlucoseTargetRange(
            getFloat(KEY_LOW, 4.0f).toDouble().roundedToGlucoseTenth(),
            getFloat(KEY_HIGH, 10.0f).toDouble().roundedToGlucoseTenth()
        )
    }

    fun saveTargetRange(context: Context, range: GlucoseTargetRange): Boolean {
        val low = range.lowMmolL.roundedToGlucoseTenth()
        val high = range.highMmolL.roundedToGlucoseTenth()
        if (low >= high) return false
        prefs(context).edit {
            putFloat(KEY_LOW, low.toFloat())
            putFloat(KEY_HIGH, high.toFloat())
        }
        return true
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

}
