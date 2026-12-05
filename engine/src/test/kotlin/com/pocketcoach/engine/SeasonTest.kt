package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SeasonTest {
    private val pack = DataPackLoader.load()

    /** Plays one season the way the app does, quick-simming the user's games. Returns games the user played. */
    private fun playSeason(c: Career): Int {
        var games = 0
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 40) {
            val g = c.userGameThisWeek()
            if (g == null) {
                SeasonEngine.endWeek(c)
                continue
            }
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, false))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
            games++
        }
        SeasonEngine.reviewSeason(c)
        return games
    }

    @Test
    fun dataPackHasAllFbsTeamsInOneFile() {
        assertTrue(pack.teams.size >= 130, "teams: ${pack.teams.size}")
        assertEquals(pack.teams.size, pack.teams.map { it.id }.toSet().size, "unique ids")
        pack.teams.forEach { assertTrue(it.primaryColor.matches(Regex("#[0-9A-Fa-f]{6}")), it.school) }
    }

    @Test
    fun scheduleGivesEveryTeamTwelveGames() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, 42)
        for (t in c.teams) {
            val n = c.schedule.count { it.involves(t.id) }
            assertEquals(12, n, "${t.id} games")
            val weeks = c.schedule.filter { it.involves(t.id) }.map { it.week }.toSet()
            assertEquals(12, weeks.size, "${t.id} plays once per week")
        }
    }

    @Test
    fun fullSeasonRunsThroughPostseasonAndIntoNextSeason() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "georgia", Role.OC, Difficulty.NORMAL, 7)
        val games = playSeason(c)
        assertTrue(games >= 12, "user played $games games")
        assertEquals(SeasonPhase.REVIEW, c.phase)
        assertNotNull(c.champion, "a champion was crowned")
        assertEquals(12, c.playoffSeeds.size)
        assertEquals(1, c.history.size)
        val totalWins = c.teams.sumOf { it.wins }
        val totalLosses = c.teams.sumOf { it.losses }
        assertTrue(totalWins > 0 && totalLosses > 0)
        println("Season 1: ${c.userSeason.record}, ${c.history.last().finish}. Champion ${c.champion}. Offers ${c.offers.size}")

        val rosterBefore = c.roster.size
        SeasonEngine.runOffseason(c, null)
        assertEquals(2027, c.season)
        assertEquals(SeasonPhase.REGULAR, c.phase)
        assertEquals(rosterBefore, c.roster.size, "roster refilled to full size")
        playSeason(c)
        assertEquals(2, c.history.size)
    }

    @Test
    fun saveRoundTripKeepsEverything() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "tulane", Role.DC, Difficulty.RUTHLESS, 99)
        repeat(3) {
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, false, true))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
        val text = SaveCodec.encode(c)
        val back = SaveCodec.decode(text)
        assertEquals(text, SaveCodec.encode(back))
        assertEquals(4, back.week)
        if (System.getenv("WRITE_SAVE_FIXTURE") != null) File("src/test/resources/saves/v1.json").writeText(text)
    }

    /** Saves must survive app updates: this file was written by save version 1 and must always load. */
    @Test
    fun oldVersionOneSaveStillLoads() {
        val text = javaClass.classLoader!!.getResource("saves/v1.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertEquals("tulane", c.userTeamId)
        assertEquals(4, c.week)
        // And the loaded career can keep playing.
        SeasonEngine.prepareForGame(c)
        val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, false, true))
        sim.simToEnd()
        SeasonEngine.finishUserGame(c, sim)
        assertEquals(5, c.week)
    }
}
