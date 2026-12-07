package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.exhibition.Exhibition
import com.pocketcoach.engine.exhibition.ExhibitionSave
import com.pocketcoach.engine.exhibition.Historic
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.HomeWidget
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.WidgetStat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HomeWidgetTest {
    private val pack = DataPackLoader.load()

    @Test
    fun careerSnapshotHasEveryCareerLineAndSurvivesTheFile() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "georgia", Role.HC, Difficulty.NORMAL, 42)
        val w = HomeWidget.career(c)
        for (s in WidgetStat.entries.filter { it.career }) assertNotNull(w.lines[s.name], "missing ${s.name}")
        assertEquals("Georgia", w.school)
        assertTrue(w.lines[WidgetStat.RECORD.name]!!.value.startsWith("0-0"))
        val next = w.lines[WidgetStat.NEXT_GAME.name]!!.value
        assertTrue(next.startsWith("vs ") || next.startsWith("at "), next)
        assertEquals("No games yet", w.lines[WidgetStat.LAST_GAME.name]!!.value)
        assertEquals(w, HomeWidget.decode(HomeWidget.encode(w)))
    }

    @Test
    fun lastGameAndRecordFollowResults() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.OC, Difficulty.NORMAL, 7)
        val g = c.schedule.filter { it.involves(c.userTeamId) }.minByOrNull { it.week }!!
        if (g.homeId == c.userTeamId) { g.homeScore = 35; g.awayScore = 14 } else { g.homeScore = 14; g.awayScore = 35 }
        SeasonEngine.applyResult(c, g)
        val w = HomeWidget.career(c)
        assertTrue(w.lines[WidgetStat.LAST_GAME.name]!!.value.startsWith("W 35-14"), w.lines[WidgetStat.LAST_GAME.name]!!.value)
        assertTrue(w.lines[WidgetStat.RECORD.name]!!.value.startsWith("1-0"))
        assertTrue(w.lines[WidgetStat.CAREER.name]!!.value == "1-0")
    }

    @Test
    fun dailyStreakShowsOnlyWhileItCanGrow() {
        val save = ExhibitionSave()
        Exhibition.recordDaily(save, 100, true)
        Exhibition.recordDaily(save, 101, true)
        assertEquals("2 days", HomeWidget.standalone(save, 101)[WidgetStat.STREAK.name]!!.value)
        assertEquals("Won today", HomeWidget.standalone(save, 101)[WidgetStat.DAILY.name]!!.hint)
        assertEquals("2 days", HomeWidget.standalone(save, 102)[WidgetStat.STREAK.name]!!.value)
        assertEquals("Not played yet", HomeWidget.standalone(save, 102)[WidgetStat.DAILY.name]!!.hint)
        // Missed a whole day: the streak is gone, the best stays.
        val gone = HomeWidget.standalone(save, 103)[WidgetStat.STREAK.name]!!
        assertEquals("0 days", gone.value)
        assertEquals("Best 2", gone.hint)
        // Today's moment is the same one the app offers.
        assertEquals(Historic.daily(103)?.title, HomeWidget.standalone(save, 103)[WidgetStat.DAILY.name]!!.value)
    }

    @Test
    fun savedChoiceParsesSafely() {
        assertEquals(WidgetStat.DEFAULTS, WidgetStat.parse(null))
        assertEquals(listOf(WidgetStat.STREAK, WidgetStat.RECORD), WidgetStat.parse("STREAK,SOMETHING_NEW,RECORD,STREAK"))
        assertEquals(emptyList(), WidgetStat.parse(""))
    }
}
