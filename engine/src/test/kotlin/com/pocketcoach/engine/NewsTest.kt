package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Analyst
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.News
import com.pocketcoach.engine.season.NewsCategory
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NewsTest {
    private val pack = DataPackLoader.load()

    private fun playWeek(c: Career) {
        if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); return }
        SeasonEngine.prepareForGame(c)
        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, false))
        sim.simToEnd()
        SeasonEngine.finishUserGame(c, sim)
    }

    @Test
    fun aFullSeasonFillsTheNewsSectionAndEveryWeekHasAShow() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "alabama", Role.HC, Difficulty.NORMAL, 7)
        assertTrue(c.desk.stories.any { it.category == NewsCategory.RANKINGS }, "preseason poll story")
        var shows = 0
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 40) {
            val show = News.previewShow(c)
            if (show != null) {
                shows++
                assertTrue(show.segments.size >= 4, "week ${c.week}: ${show.segments.map { it.title }}")
                show.segments.forEach { s -> assertTrue(s.lines.isNotEmpty() || s.table.isNotEmpty(), s.title) }
                if (c.userGameThisWeek() != null) assertTrue(show.segments.any { it.kicker == "YOUR GAME" || it.title == "Game of the week" })
                if (c.week == 1) show.segments.flatMap { it.lines }.take(3).forEach { println("  ${it.speaker?.display ?: "[graphic]"}: ${it.text}") }
            }
            playWeek(c)
        }
        SeasonEngine.reviewSeason(c)
        val d = c.desk
        assertTrue(shows >= c.regularWeeks, "shows: $shows")
        assertTrue(d.stories.size > 60, "stories: ${d.stories.size}")
        assertTrue(d.stories.any { it.category == NewsCategory.YOUR_TEAM }, "your team recaps")
        assertTrue(d.stories.any { it.category == NewsCategory.UPSET || it.category == NewsCategory.RECAP })
        assertTrue(d.stories.any { it.headline.contains("national championship") }, "title game story")
        // The panel's picks were graded all season.
        Analyst.panel.forEach { a -> val r = d.records[a.name]!!; assertTrue(r.wins + r.losses >= c.regularWeeks * 4, "${a.display}: $r") }
        assertTrue(d.stories.size <= News.MAX_STORIES)
        d.stories.take(12).forEach { println("[${it.weekLabel}] ${it.category.label}: ${it.headline}\n    ${it.body}") }
        com.pocketcoach.engine.season.Honors.heismanWatch(c).forEach { println("Heisman: ${it.name} (${it.teamId}) ${it.line}") }
        // No show in the off-season review.
        assertNull(News.previewShow(c))
        // Picks are deterministic: the show and the grading agree.
        val g = c.schedule.first { it.week == 3 }
        val m = News.matchup(c, g)
        assertEquals(News.pick(c, m, Analyst.LOU), News.pick(c, m, Analyst.LOU))
        // And it all saves.
        val back = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(d.stories.size, back.desk.stories.size)
        assertEquals(d.records[Analyst.TRE.name]!!.wins, back.desk.records[Analyst.TRE.name]!!.wins)
    }

    /** Saves must survive app updates: written by save version 3 (before the news section). */
    @Test
    fun versionThreeSaveLoadsWithAnEmptyNewsDeskAndKeepsPlaying() {
        val text = javaClass.classLoader!!.getResource("saves/v3.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertTrue(c.desk.stories.isEmpty())
        assertNotNull(News.previewShow(c))
        val week = c.week
        playWeek(c)
        assertEquals(week + 1, c.week)
        assertTrue(c.desk.stories.isNotEmpty())
    }
}
