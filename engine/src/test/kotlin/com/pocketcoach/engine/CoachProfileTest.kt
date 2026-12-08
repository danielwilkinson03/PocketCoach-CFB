package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.CoachGameKind
import com.pocketcoach.engine.season.CoachProfile
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CoachProfileTest {
    private val pack = DataPackLoader.load()

    private fun playSeason(c: Career) {
        var guard = 0
        while (c.phase != SeasonPhase.REVIEW && guard++ < 60) {
            if (c.userGameThisWeek() == null) {
                if (c.phase == SeasonPhase.POSTSEASON && c.champion != null) break
                SeasonEngine.endWeek(c); continue
            }
            SeasonEngine.prepareForGame(c)
            val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
            sim.simToEnd()
            SeasonEngine.finishUserGame(c, sim)
        }
        SeasonEngine.reviewSeason(c)
    }

    @Test
    fun everyGameIsLoggedAndTheTotalsAddUp() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "georgia", Role.HC, Difficulty.NO_FIRING, 11)
        repeat(3) { n ->
            playSeason(c)
            if (n < 2) SeasonEngine.runOffseason(c, null)
        }
        val games = CoachProfile.games(c)
        val total = CoachProfile.overall(c)
        assertEquals(3, c.history.size)
        assertEquals(c.history.sumOf { it.wins }, total.wins)
        assertEquals(c.history.sumOf { it.losses }, total.losses)
        assertEquals(total.games, games.size, "one log line per game")
        // Each season's log matches its record.
        for (h in c.history) {
            val g = games.filter { it.season == h.season }
            assertEquals(h.wins, g.count { it.won }, "${h.season} wins")
            assertEquals(h.losses, g.count { !it.won }, "${h.season} losses")
        }
        // Home + away + neutral covers every game; the postseason splits match the kinds.
        val sites = CoachProfile.splits(c).filter { it.label in setOf("Home", "Away", "Neutral site") }.sumOf { it.games }
        assertEquals(games.size, sites)
        val post = CoachProfile.postseason(c)
        assertEquals(games.count { it.kind == CoachGameKind.BOWL }, post.first { it.label == "Bowl games" }.games)
        // Georgia plays ranked teams in a 3-season run.
        assertTrue(games.any { it.oppRank in 1..25 }, "ranked opponents are logged")
        val opps = CoachProfile.opponents(c)
        assertEquals(games.size, opps.sumOf { it.games })
        assertEquals(1, CoachProfile.stints(c).size)
        // The log survives a save round trip.
        val again = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(games.size, CoachProfile.games(again).size)
        assertEquals(CoachProfile.splits(c).map { it.record }, CoachProfile.splits(again).map { it.record })
    }

    @Test
    fun olderSaveStartsTheLogWithTheSeasonInProgress() {
        val text = javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(Career.CURRENT_SAVE_VERSION, c.saveVersion)
        assertEquals(0, c.coachLog.since)
        val played = c.schedule.count { it.played && it.involves(c.userTeamId) }
        assertEquals(played, CoachProfile.games(c).size)
        assertEquals(c.season, c.coachLog.since)
        // Career totals still include every older season.
        val us = c.userSeason
        val expected = c.history.sumOf { it.wins } + (if (c.history.any { it.season == c.season }) 0 else us.wins)
        assertEquals(expected, CoachProfile.overall(c).wins)
    }
}
