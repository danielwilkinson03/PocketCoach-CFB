package com.pocketcoach.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pocketcoach.engine.clinic.ClinicLessons
import com.pocketcoach.engine.clinic.DrillKind

/**
 * Coach's clinic progress. Kept outside the save slots (it belongs to the person, not a career),
 * so it never touches the save format and survives deleting a career.
 */
class ClinicProgress(context: Context) {
    private val prefs = context.getSharedPreferences("clinic", Context.MODE_PRIVATE)

    var done by mutableStateOf(prefs.getStringSet("done", emptySet())!!.toSet())
        private set

    /** The new-coach tip on the Week screen was closed. */
    var tipDismissed by mutableStateOf(prefs.getBoolean("tipDismissed", false))
        private set

    var bestStreaks by mutableStateOf(DrillKind.entries.associateWith { prefs.getInt("streak_${it.name}", 0) })
        private set

    val total get() = ClinicLessons.all.size
    val doneCount get() = ClinicLessons.all.count { it.id in done }

    /** First lesson not finished yet, for the "continue" button. */
    val nextLesson get() = ClinicLessons.all.firstOrNull { it.id !in done }

    fun complete(id: String) {
        done = done + id
        prefs.edit().putStringSet("done", done).apply()
    }

    fun dismissTip() {
        tipDismissed = true
        prefs.edit().putBoolean("tipDismissed", true).apply()
    }

    fun recordStreak(kind: DrillKind, streak: Int) {
        if (streak <= (bestStreaks[kind] ?: 0)) return
        bestStreaks = bestStreaks + (kind to streak)
        prefs.edit().putInt("streak_${kind.name}", streak).apply()
    }
}
