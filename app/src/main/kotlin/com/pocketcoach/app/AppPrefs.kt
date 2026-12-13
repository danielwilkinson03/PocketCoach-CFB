package com.pocketcoach.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pocketcoach.app.ui.A11y
import com.pocketcoach.engine.exhibition.StreakReminder
import com.pocketcoach.engine.season.Settings

/**
 * Settings that belong to the phone rather than to one career (text size, colorblind-safe colors,
 * vibration). Kept in SharedPreferences so they apply on the title screen, in exhibitions and
 * Historic Moments too, need no save-format change, and are included in Android's automatic backup
 * (see res/xml/backup_rules.xml).
 */
class AppPrefs(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Vibration (phone-wide since December 2026; careers still carry their old copies, unread). */
    var vibration by mutableStateOf(true)
        private set
    /** The play picker opens on personnel packages instead of concepts. */
    var pickByPersonnel by mutableStateOf(false)
        private set
    /** How the offense play picker groups plays first: by concept, formation or personnel. */
    var offenseGroup by mutableStateOf(com.pocketcoach.app.ui.PlayGroup.CONCEPT)
        private set

    /** Copy the stored values into [A11y] so every screen picks them up. */
    fun load() {
        A11y.textScale = prefs.getFloat(KEY_TEXT, 1f).let { s -> TEXT_SIZES.minByOrNull { kotlin.math.abs(it.first - s) }!!.first }
        A11y.colorblind = prefs.getBoolean(KEY_CB, false)
        vibration = prefs.getBoolean(KEY_VIBRATION, true)
        loadReminder()
        pickByPersonnel = prefs.getBoolean(KEY_PICK_PERSONNEL, false)
        // Before the formation choice existed, the offense followed the By personnel switch.
        offenseGroup = prefs.getString(KEY_OFFENSE_GROUP, null)?.let { n -> com.pocketcoach.app.ui.PlayGroup.entries.firstOrNull { it.name == n } }
            ?: if (pickByPersonnel) com.pocketcoach.app.ui.PlayGroup.PERSONNEL else com.pocketcoach.app.ui.PlayGroup.CONCEPT
    }

    fun saveOffenseGroup(g: com.pocketcoach.app.ui.PlayGroup) {
        offenseGroup = g
        prefs.edit().putString(KEY_OFFENSE_GROUP, g.name).apply()
    }

    fun savePickByPersonnel(on: Boolean) {
        pickByPersonnel = on
        prefs.edit().putBoolean(KEY_PICK_PERSONNEL, on).apply()
    }

    /** True once vibration lives here (first run after the update copies them from the last career). */
    val audioSeeded: Boolean get() = prefs.getBoolean(KEY_AUDIO_SEEDED, false)

    /**
     * First run after the update: take vibration from the career that was open last, so nobody's
     * settings change. With no career, the defaults stay. Runs once.
     */
    fun seedAudio(from: Settings?) {
        if (audioSeeded) return
        if (from != null) {
            vibration = from.vibration
        }
        prefs.edit()
            .putBoolean(KEY_VIBRATION, vibration)
            .putBoolean(KEY_AUDIO_SEEDED, true)
            .apply()
    }

    /** Push the vibration setting into [haptics]. */
    fun applyAudio(haptics: Haptics) {
        haptics.enabled = vibration
    }

    fun saveVibration(on: Boolean) {
        vibration = on
        prefs.edit().putBoolean(KEY_VIBRATION, on).apply()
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

    /** Daily Historic Moment reminder: on/off and the time of day (minutes after midnight). Off until turned on. */
    var reminderOn by mutableStateOf(false)
        private set
    var reminderMinute by mutableIntStateOf(StreakReminder.DEFAULT_MINUTE_OF_DAY)
        private set

    fun loadReminder() {
        reminderOn = prefs.getBoolean(KEY_REMINDER, false)
        reminderMinute = prefs.getInt(KEY_REMINDER_MIN, StreakReminder.DEFAULT_MINUTE_OF_DAY)
    }

    fun saveReminderOn(on: Boolean) {
        reminderOn = on
        prefs.edit().putBoolean(KEY_REMINDER, on).commit()
    }

    fun saveReminderMinute(m: Int) {
        reminderMinute = Math.floorMod(m, 24 * 60)
        prefs.edit().putInt(KEY_REMINDER_MIN, reminderMinute).commit()
    }

    companion object {
        private const val PREFS = "app_prefs"
        private const val KEY_REMINDER = "daily_reminder"
        private const val KEY_REMINDER_MIN = "daily_reminder_minute"

        /** Read straight from storage, for the alarm receivers (which run without the app's screens). */
        fun reminderOn(context: Context): Boolean =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_REMINDER, false)

        fun reminderMinute(context: Context): Int =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_REMINDER_MIN, StreakReminder.DEFAULT_MINUTE_OF_DAY)

        private const val KEY_ICON = "icon_team"
        private const val KEY_PICK_PERSONNEL = "pick_by_personnel"
        private const val KEY_OFFENSE_GROUP = "offense_group"
        private const val KEY_TEXT = "text_scale"
        private const val KEY_CB = "colorblind"
        private const val KEY_VIBRATION = "vibration"
        private const val KEY_AUDIO_SEEDED = "audio_seeded"
        /** Choices on the settings screen. On top of the phone's own font size setting. */
        val TEXT_SIZES = listOf(1f to "Normal", 1.15f to "Large", 1.3f to "Largest")
    }
}
