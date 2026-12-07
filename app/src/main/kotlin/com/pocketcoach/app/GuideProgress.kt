package com.pocketcoach.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pocketcoach.engine.clinic.FirstWeekGuide
import com.pocketcoach.engine.clinic.GuideSpot
import com.pocketcoach.engine.clinic.GuideTip

/**
 * The guided first week (tips from [FirstWeekGuide]). Kept with the phone, not a career, like the clinic:
 * the tour runs once for a new player, starting when they open New career, and can be replayed from the clinic.
 * Lives in SharedPreferences, so it is covered by Auto Backup and needs no save-format change.
 */
class GuideProgress(context: Context) {
    private val prefs = context.getSharedPreferences("first_week_guide", Context.MODE_PRIVATE)

    /** Tips show only while the tour is running. */
    var active by mutableStateOf(prefs.getBoolean(KEY_ACTIVE, false))
        private set

    /** The tour was finished or skipped once; a later new career doesn't start it again. */
    private var finishedOnce = prefs.getBoolean(KEY_FINISHED, false)

    var seen by mutableStateOf(prefs.getStringSet(KEY_SEEN, emptySet())!!.toSet())
        private set

    /** The tip to show at [spot] right now, or null. */
    fun tipAt(spot: GuideSpot?): GuideTip? = if (!active || spot == null) null else FirstWeekGuide.tipFor(spot, seen)

    /** Opening New career for the first time starts the tour. */
    fun startIfNew() {
        if (active || finishedOnce) return
        seen = emptySet()
        storeActive(true)
    }

    /** "Replay the first-week tour" in the clinic: every tip shows again. */
    fun restart() {
        seen = emptySet()
        storeActive(true)
    }

    /** "Got it": the tip is done; the last one ends the tour. */
    fun close(tip: GuideTip) {
        seen = seen + tip.id
        prefs.edit().putStringSet(KEY_SEEN, seen).apply()
        if (tip.last) finish()
    }

    /** "Skip tour", or the last tip closed. */
    fun finish() {
        finishedOnce = true
        prefs.edit().putBoolean(KEY_FINISHED, true).apply()
        storeActive(false)
    }

    private fun storeActive(on: Boolean) {
        active = on
        prefs.edit().putBoolean(KEY_ACTIVE, on).putStringSet(KEY_SEEN, seen).apply()
    }

    private companion object {
        const val KEY_ACTIVE = "active"
        const val KEY_FINISHED = "finished"
        const val KEY_SEEN = "seen"
    }
}
