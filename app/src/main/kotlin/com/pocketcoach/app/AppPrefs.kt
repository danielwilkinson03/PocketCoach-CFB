package com.pocketcoach.app

import android.content.Context
import com.pocketcoach.app.ui.A11y

/**
 * Settings that belong to the phone rather than to one career (text size, colorblind-safe colors).
 * Kept in SharedPreferences so they apply on the title screen too, need no save-format change,
 * and are included in Android's automatic backup (see res/xml/backup_rules.xml).
 */
class AppPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

    /** Copy the stored values into [A11y] so every screen picks them up. */
    fun load() {
        A11y.textScale = prefs.getFloat(KEY_TEXT, 1f).let { s -> TEXT_SIZES.minByOrNull { kotlin.math.abs(it.first - s) }!!.first }
        A11y.colorblind = prefs.getBoolean(KEY_CB, false)
    }

    fun setTextScale(scale: Float) {
        A11y.textScale = scale
        prefs.edit().putFloat(KEY_TEXT, scale).apply()
    }

    fun setColorblind(on: Boolean) {
        A11y.colorblind = on
        prefs.edit().putBoolean(KEY_CB, on).apply()
    }

    /** The school whose colors the home-screen icon wears (null = default icon). */
    var iconTeam: String?
        get() = prefs.getString(KEY_ICON, null)
        set(v) { prefs.edit().putString(KEY_ICON, v).apply() }

    companion object {
        private const val KEY_ICON = "icon_team"
        private const val KEY_TEXT = "text_scale"
        private const val KEY_CB = "colorblind"
        /** Choices on the settings screen. On top of the phone's own font size setting. */
        val TEXT_SIZES = listOf(1f to "Normal", 1.15f to "Large", 1.3f to "Largest")
    }
}
