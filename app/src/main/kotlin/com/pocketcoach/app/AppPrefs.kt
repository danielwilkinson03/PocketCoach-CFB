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
 * sound and vibration). Kept in SharedPreferences so they apply on the title screen, in exhibitions and
 * Historic Moments too, need no save-format change, and are included in Android's automatic backup
 * (see res/xml/backup_rules.xml).
 */
class AppPrefs(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Sound and vibration (phone-wide since December 2026; careers still carry their old copies, unread). */
    var vibration by mutableStateOf(true)
        private set
    var sound by mutableStateOf(true)
        private set
    /** Crowd and band volume, 0..100. */
    var crowdVolume by mutableIntStateOf(80)
        private set
    var bandVolume by mutableIntStateOf(70)
        private set
    /** The play picker opens on personnel packages instead of concepts. */
    var pickByPersonnel by mutableStateOf(false)
        private set

    /** The stadium PA announcer and the radio play-by-play under the field (written lines). */
    var paAnnouncer by mutableStateOf(true)
        private set
    var radioCall by mutableStateOf(true)
        private set
    /** Which call the phone reads out loud: [VOICE_OFF], [VOICE_PA] or [VOICE_RADIO]. */
    var boothVoice by mutableIntStateOf(VOICE_OFF)
        private set

    fun saveBooth(pa: Boolean = paAnnouncer, radio: Boolean = radioCall, voice: Int = boothVoice) {
        paAnnouncer = pa; radioCall = radio; boothVoice = voice.coerceIn(0, 2)
        prefs.edit().putBoolean(KEY_PA, pa).putBoolean(KEY_RADIO, radio).putInt(KEY_VOICE, boothVoice).apply()
    }

    /** Copy the stored values into [A11y] so every screen picks them up. */
    fun load() {
        A11y.textScale = prefs.getFloat(KEY_TEXT, 1f).let { s -> TEXT_SIZES.minByOrNull { kotlin.math.abs(it.first - s) }!!.first }
        A11y.colorblind = prefs.getBoolean(KEY_CB, false)
        vibration = prefs.getBoolean(KEY_VIBRATION, true)
        sound = prefs.getBoolean(KEY_SOUND, true)
        crowdVolume = prefs.getInt(KEY_CROWD, 80)
        bandVolume = prefs.getInt(KEY_BAND, 70)
        paAnnouncer = prefs.getBoolean(KEY_PA, true)
        radioCall = prefs.getBoolean(KEY_RADIO, true)
        boothVoice = prefs.getInt(KEY_VOICE, VOICE_OFF).coerceIn(0, 2)
        loadReminder()
        pickByPersonnel = prefs.getBoolean(KEY_PICK_PERSONNEL, false)
    }

    fun savePickByPersonnel(on: Boolean) {
        pickByPersonnel = on
        prefs.edit().putBoolean(KEY_PICK_PERSONNEL, on).apply()
    }

    /** True once sound and vibration live here (first run after the update copies them from the last career). */
    val audioSeeded: Boolean get() = prefs.getBoolean(KEY_AUDIO_SEEDED, false)

    /**
     * First run after the update: take sound and vibration from the career that was open last, so nobody's
     * settings change. With no career, the defaults stay. Runs once.
     */
    fun seedAudio(from: Settings?) {
        if (audioSeeded) return
        if (from != null) {
            vibration = from.vibration
            sound = from.sound
            crowdVolume = from.crowdVolume.coerceIn(0, 100)
            bandVolume = from.bandVolume.coerceIn(0, 100)
        }
        prefs.edit()
            .putBoolean(KEY_VIBRATION, vibration).putBoolean(KEY_SOUND, sound)
            .putInt(KEY_CROWD, crowdVolume).putInt(KEY_BAND, bandVolume)
            .putBoolean(KEY_AUDIO_SEEDED, true)
            .apply()
    }

    /** Push the sound and vibration settings into the players that use them. */
    fun applyAudio(soundPlayer: Sound, haptics: Haptics) {
        haptics.enabled = vibration
        soundPlayer.enabled = sound
        soundPlayer.crowdVolume = crowdVolume / 100f
        soundPlayer.bandVolume = bandVolume / 100f
    }

    fun saveVibration(on: Boolean) {
        vibration = on
        prefs.edit().putBoolean(KEY_VIBRATION, on).apply()
    }

    fun saveSound(on: Boolean) {
        sound = on
        prefs.edit().putBoolean(KEY_SOUND, on).apply()
    }

    fun saveCrowdVolume(v: Int) {
        crowdVolume = v.coerceIn(0, 100)
        prefs.edit().putInt(KEY_CROWD, crowdVolume).apply()
    }

    fun saveBandVolume(v: Int) {
        bandVolume = v.coerceIn(0, 100)
        prefs.edit().putInt(KEY_BAND, bandVolume).apply()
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
        private const val KEY_TEXT = "text_scale"
        private const val KEY_CB = "colorblind"
        private const val KEY_VIBRATION = "vibration"
        private const val KEY_SOUND = "sound"
        private const val KEY_CROWD = "crowd_volume"
        private const val KEY_BAND = "band_volume"
        private const val KEY_AUDIO_SEEDED = "audio_seeded"
        private const val KEY_PA = "booth_pa"
        private const val KEY_RADIO = "booth_radio"
        private const val KEY_VOICE = "booth_voice"
        const val VOICE_OFF = 0
        const val VOICE_PA = 1
        const val VOICE_RADIO = 2
        /** Choices on the settings screen. On top of the phone's own font size setting. */
        val TEXT_SIZES = listOf(1f to "Normal", 1.15f to "Large", 1.3f to "Largest")
    }
}
