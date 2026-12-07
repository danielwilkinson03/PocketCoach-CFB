package com.pocketcoach.engine.exhibition

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * The optional daily phone reminder for the Historic Moment streak. The app decides when to wake up (a daily
 * alarm at the time the player picked); this decides whether a reminder is worth showing then, and what it says.
 * Plain Kotlin so it can be tested without a phone.
 */
object StreakReminder {
    /** Default reminder time: 7:00 PM, late enough to catch most evenings, early enough to play before midnight. */
    const val DEFAULT_MINUTE_OF_DAY = 19 * 60

    /** The time picker moves in these steps. */
    const val STEP_MINUTES = 15

    data class Reminder(val title: String, val text: String)

    /**
     * What to say at reminder time on [today] (days since 1970, the phone's calendar), or null when no reminder
     * is needed because today's moment has already been played (won or lost: only the first try counts).
     * [momentTitle] is today's featured moment, when known.
     */
    fun reminder(save: ExhibitionSave, today: Long, momentTitle: String?): Reminder? {
        if (save.dailyLastDay >= today) return null
        val moment = momentTitle?.let { "Today: $it." } ?: "A new famous finish is waiting."
        val alive = save.dailyStreak > 0 && save.dailyLastWon && save.dailyLastDay == today - 1
        return if (alive) {
            val days = save.dailyStreak
            Reminder(
                "Keep your $days-day streak alive",
                "$moment Win today's Historic Moment before midnight to make it ${days + 1}.",
            )
        } else {
            Reminder(
                "Today's Historic Moment is ready",
                "$moment Win it on your first try to start a streak" +
                    (if (save.dailyBestStreak > 1) " (your best is ${save.dailyBestStreak} days)." else "."),
            )
        }
    }

    /** The next time the reminder should go off, strictly after [now], at [minuteOfDay] (0..1439) local time. */
    fun nextFire(now: LocalDateTime, minuteOfDay: Int): LocalDateTime {
        val m = Math.floorMod(minuteOfDay, 24 * 60)
        val todayAt = now.toLocalDate().atTime(LocalTime.of(m / 60, m % 60))
        return if (todayAt.isAfter(now)) todayAt else todayAt.plusDays(1)
    }

    /** Move a reminder time by [steps] picker steps, wrapping around midnight. */
    fun shift(minuteOfDay: Int, steps: Int): Int = Math.floorMod(minuteOfDay + steps * STEP_MINUTES, 24 * 60)

    /** "7:00 PM" style label for a minute of the day. */
    fun label(minuteOfDay: Int): String {
        val m = Math.floorMod(minuteOfDay, 24 * 60)
        val h = m / 60
        val h12 = if (h % 12 == 0) 12 else h % 12
        return "%d:%02d %s".format(h12, m % 60, if (h < 12) "AM" else "PM")
    }

    /** Days since 1970 for a local date, matching how the daily moment is keyed. */
    fun epochDay(date: LocalDate): Long = date.toEpochDay()
}
