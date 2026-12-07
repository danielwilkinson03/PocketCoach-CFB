package com.pocketcoach.engine

import com.pocketcoach.engine.exhibition.ExhibitionSave
import com.pocketcoach.engine.exhibition.StreakReminder
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StreakReminderTest {
    private val today = 20_000L

    @Test
    fun noReminderOnceTodayIsPlayed() {
        assertNull(StreakReminder.reminder(ExhibitionSave(dailyLastDay = today, dailyLastWon = true, dailyStreak = 3), today, "The Kick"))
        assertNull(StreakReminder.reminder(ExhibitionSave(dailyLastDay = today, dailyLastWon = false), today, null))
    }

    @Test
    fun liveStreakIsNamed() {
        val r = assertNotNull(StreakReminder.reminder(ExhibitionSave(dailyLastDay = today - 1, dailyLastWon = true, dailyStreak = 4), today, "Boise's Statue of Liberty"))
        assertTrue("4-day streak" in r.title, r.title)
        assertTrue("make it 5" in r.text, r.text)
        assertTrue("Boise's Statue of Liberty" in r.text, r.text)
    }

    @Test
    fun brokenOrNoStreakInvitesAFreshStart() {
        // Missed yesterday: the old streak is gone.
        val missed = assertNotNull(StreakReminder.reminder(ExhibitionSave(dailyLastDay = today - 2, dailyLastWon = true, dailyStreak = 6, dailyBestStreak = 6), today, null))
        assertTrue("ready" in missed.title)
        assertTrue("best is 6" in missed.text, missed.text)
        // Never played.
        val fresh = assertNotNull(StreakReminder.reminder(ExhibitionSave(), today, null))
        assertTrue("start a streak" in fresh.text, fresh.text)
    }

    @Test
    fun nextFireIsAlwaysInTheFuture() {
        val now = LocalDateTime.of(2026, 12, 7, 18, 30)
        assertEquals(LocalDateTime.of(2026, 12, 7, 19, 0), StreakReminder.nextFire(now, 19 * 60))
        assertEquals(LocalDateTime.of(2026, 12, 8, 18, 0), StreakReminder.nextFire(now, 18 * 60))
        // Exactly at the time: tomorrow, so a reminder that just went off doesn't repeat.
        assertEquals(LocalDateTime.of(2026, 12, 8, 18, 30), StreakReminder.nextFire(now, 18 * 60 + 30))
        // New Year's Eve rolls into the next year.
        assertEquals(LocalDateTime.of(2027, 1, 1, 8, 0), StreakReminder.nextFire(LocalDateTime.of(2026, 12, 31, 9, 0), 8 * 60))
    }

    @Test
    fun timePickerWrapsAndLabels() {
        assertEquals(0, StreakReminder.shift(23 * 60 + 45, 1))
        assertEquals(23 * 60 + 45, StreakReminder.shift(0, -1))
        assertEquals("7:00 PM", StreakReminder.label(StreakReminder.DEFAULT_MINUTE_OF_DAY))
        assertEquals("12:00 AM", StreakReminder.label(0))
        assertEquals("12:15 PM", StreakReminder.label(12 * 60 + 15))
    }
}
