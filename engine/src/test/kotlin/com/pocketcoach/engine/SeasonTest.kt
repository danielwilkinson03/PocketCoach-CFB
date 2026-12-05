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
    fun realScheduleGivesEveryTeamAFullSeasonWithByes() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, 42)
        assertEquals(14, c.regularWeeks)
        for (t in c.teams) {
            val games = c.schedule.filter { it.involves(t.id) }
            assertTrue(games.size in 11..13, "${t.id} games: ${games.size}")
            assertEquals(games.size, games.map { it.week }.toSet().size, "${t.id} plays once per week")
        }
        // The real 2026 opener and rivalry week.
        val osu = c.schedule.filter { it.involves("ohio-state") }.sortedBy { it.week }
        assertEquals("michigan", osu.last().opponentOf("ohio-state"))
        assertEquals("The Game", osu.last().rivalry)
        // Next season swaps home and away.
        c.season++
        val next = com.pocketcoach.engine.season.Schedule.forSeason(c, kotlin.random.Random(1))
        val game = next.first { it.involves("ohio-state") && it.involves("michigan") }
        assertEquals("michigan", game.homeId)
    }

    @Test
    fun teamRatingsFollowRealStanding() {
        val byId = pack.teams.associateBy { it.id }
        // Today's powers rate higher than today's strugglers, in EA-style 60-95 overalls with star tiers.
        assertTrue(byId["georgia"]!!.overall > byId["kent-state"]!!.overall + 20)
        assertTrue(pack.teams.all { it.overall in 55..96 })
        assertTrue(byId["georgia"]!!.starTier >= 4.5)
        assertTrue(byId["notre-dame"]!!.nilBudget > byId["kent-state"]!!.nilBudget * 4)
        // Real rosters are in the pack.
        val roster = DataPackLoader.rosters()["ohio-state"]!!
        assertTrue(roster.size >= 70)
    }

    @Test
    fun fullSeasonRunsThroughPostseasonAndIntoNextSeason() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "georgia", Role.OC, Difficulty.NORMAL, 7)
        val games = playSeason(c)
        assertTrue(games >= 12, "user played $games games")
        assertEquals(SeasonPhase.REVIEW, c.phase)
        assertNotNull(c.champion, "a champion was crowned")
        assertEquals(12, c.playoffSeeds.size)
        assertTrue(c.schedule.any { it.label == "Playoff quarterfinal" && it.venue.contains("Bowl") }, "quarterfinals in the New Year's Six bowls")
        assertTrue(c.schedule.any { it.label.contains("Citrus") }, "real bowls")
        assertEquals(1, c.history.size)
        val totalWins = c.teams.sumOf { it.wins }
        val totalLosses = c.teams.sumOf { it.losses }
        assertTrue(totalWins > 0 && totalLosses > 0)
        println("Season 1: ${c.userSeason.record}, ${c.history.last().finish}. Champion ${c.champion}. Offers ${c.offers.size}")

        val rosterBefore = c.roster.size
        SeasonEngine.runOffseason(c, null)
        assertEquals(2027, c.season)
        assertEquals(SeasonPhase.REGULAR, c.phase)
        assertTrue(c.roster.size >= com.pocketcoach.engine.data.RosterGen.rosterShape.values.sum(), "roster refilled ($rosterBefore before, ${c.roster.size} after)")
        playSeason(c)
        assertEquals(2, c.history.size)
        // 2027: the real 24-team playoff, no Power 4 title games.
        assertEquals(24, c.playoffSeeds.size)
        assertNotNull(c.champion)
        assertTrue(c.schedule.none { it.label == "SEC Championship" })
        assertTrue(c.schedule.any { it.label == "Playoff second round" })
        println("Season 2: champion ${c.champion}")
    }

    @Test
    fun saveRoundTripKeepsEverything() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "tulane", Role.DC, Difficulty.RUTHLESS, 99)
        repeat(3) {
            while (c.userGameThisWeek() == null) SeasonEngine.endWeek(c) // bye week
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, false, true))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
        val text = SaveCodec.encode(c)
        val back = SaveCodec.decode(text)
        assertEquals(text, SaveCodec.encode(back))
        assertEquals(c.week, back.week)
        assertEquals(c.roster.map { it.name }, back.roster.map { it.name })
        if (System.getenv("WRITE_SAVE_FIXTURE") != null) File("src/test/resources/saves/v${Career.CURRENT_SAVE_VERSION}.json").writeText(text)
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
