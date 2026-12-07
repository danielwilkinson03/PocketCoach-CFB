package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.exhibition.Exhibition
import com.pocketcoach.engine.exhibition.ExhibitionConfig
import com.pocketcoach.engine.exhibition.ExhibitionLive
import com.pocketcoach.engine.exhibition.ExhibitionSave
import com.pocketcoach.engine.exhibition.Matchup
import com.pocketcoach.engine.exhibition.Venue
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.TeamSide
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ExhibitionTest {
    private val pack = DataPackLoader.load()

    @Test
    fun quickSimExhibitionFinishesBetweenAnyTwoTeams() {
        val cfg = ExhibitionConfig("georgia", "kent-state", Venue.NEUTRAL, mode = PlayMode.QUICK_SIM, seed = 5)
        val sim = Exhibition.start(pack, cfg)
        assertEquals("georgia", sim.setup.home.info.id)
        assertTrue(sim.setup.neutralSite)
        sim.simToEnd()
        assertTrue(sim.isOver)
        assertTrue(sim.homeScore != sim.awayScore)
    }

    @Test
    fun awayVenuePutsUserOnTheRoad() {
        val sim = Exhibition.start(pack, ExhibitionConfig("ohio-state", "michigan", Venue.AWAY, seed = 2))
        assertEquals(TeamSide.AWAY, sim.userSide)
        assertEquals("michigan", sim.setup.home.info.id)
        assertEquals("ohio-state", sim.setup.away.info.id)
    }

    @Test
    fun everyScenarioStartsInItsSituationAndFinishes() {
        for (sc in Exhibition.scenarios) {
            for (venue in listOf(sc.venue, if (sc.venue == Venue.HOME) Venue.AWAY else Venue.HOME)) {
                val cfg = ExhibitionConfig("texas", "oklahoma", venue, seed = 11, scenarioId = sc.id)
                val sim = Exhibition.start(pack, cfg)
                val us = sim.userSide
                assertEquals(sc.userScore, sim.score(us), "${sc.id} user score")
                assertEquals(sc.oppScore, sim.score(us.other()), "${sc.id} opponent score")
                assertEquals(if (sc.userHasBall) us else us.other(), sim.possession, "${sc.id} possession")
                assertEquals(sc.ballOn, sim.ballOn, "${sc.id} ball")
                if (sc.overtime) {
                    assertEquals(1, sim.overtime)
                } else {
                    assertEquals(sc.quarter, sim.quarter)
                    assertEquals(sc.clock, sim.clock)
                    assertEquals(sc.down, sim.down)
                    assertEquals(sc.distance, sim.distance)
                    assertEquals(sc.userTimeouts, sim.timeouts(us))
                    assertEquals(sc.oppTimeouts, sim.timeouts(us.other()))
                }
                // The user calls the snaps: the first thing the game asks is a real decision, not a kickoff.
                val p = sim.pending()
                assertTrue(p is Pending.OffenseCall || p is Pending.DefenseCall || p is Pending.FourthDown, "${sc.id} first pending $p")
                sim.simToEnd()
                assertTrue(sim.isOver, "${sc.id} finishes")
                assertTrue(sim.homeScore != sim.awayScore, "${sc.id} has a winner")
            }
        }
    }

    @Test
    fun scenariosAreWinnableAndLosable() {
        // Simulated with both sides on autopilot, each scenario should go both ways over many tries.
        for (sc in Exhibition.scenarios) {
            var wins = 0
            val n = 60
            repeat(n) { i ->
                val sim = Exhibition.start(pack, ExhibitionConfig("texas", "oklahoma", sc.venue, seed = 100L + i, scenarioId = sc.id))
                sim.simToEnd()
                if (Exhibition.userWon(sim)) wins++
            }
            println("Scenario ${sc.id}: autopilot won $wins / $n")
            // A last-play touchdown can fail every time on autopilot; protecting a lead can succeed every time.
            if (sc.id != "hail_mary") assertTrue(wins >= 1, "${sc.id} won $wins of $n")
            if (sc.id !in setOf("ice_it", "defend_lead")) assertTrue(wins < n, "${sc.id} won $wins of $n")
        }
    }

    @Test
    fun exhibitionInProgressResumesOnTheSameSnap() {
        val cfg = ExhibitionConfig("alabama", "lsu", Venue.HOME, callsOffense = true, callsDefense = true, seed = 77)
        val sim = Exhibition.start(pack, cfg)
        drive(sim, 40)
        val save = ExhibitionSave(live = ExhibitionLive(cfg, sim.actions.toMutableList()))
        val back = Exhibition.decode(Exhibition.encode(save))
        val again = assertNotNull(Exhibition.resume(pack, back.live!!))
        assertEquals(sim.homeScore, again.homeScore)
        assertEquals(sim.awayScore, again.awayScore)
        assertEquals(sim.clock, again.clock)
        assertEquals(sim.ballOn, again.ballOn)
        assertEquals(sim.quarter, again.quarter)
    }

    @Test
    fun scenarioReplayIsExact() {
        val cfg = ExhibitionConfig("usc", "oregon", Venue.AWAY, seed = 9, scenarioId = "two_minute")
        val sim = Exhibition.start(pack, cfg)
        drive(sim, 12)
        val again = GameSim.replay(Exhibition.setup(pack, cfg), sim.actions)
        assertEquals(sim.clock, again.clock)
        assertEquals(sim.ballOn, again.ballOn)
        assertEquals(sim.score(TeamSide.AWAY), again.score(TeamSide.AWAY))
    }

    @Test
    fun suggestedMatchupsFitTheScenario() {
        repeat(20) { i ->
            val (a, b) = Exhibition.suggestMatchup(pack, Matchup.EVEN, i.toLong())
            assertTrue(a.id != b.id)
            val (dog, fav) = Exhibition.suggestMatchup(pack, Matchup.UNDERDOG, i.toLong())
            assertTrue(fav.overall > dog.overall, "underdog ${dog.id} ${dog.overall} vs ${fav.id} ${fav.overall}")
        }
    }

    /** Make the user's calls with simple picks for up to [snaps] decisions. */
    private fun drive(sim: GameSim, snaps: Int) {
        var n = 0
        while (!sim.isOver && n < snaps) {
            when (val p = sim.pending()) {
                is Pending.OffenseCall -> { sim.submitOffense(if (n % 2 == 0) "inside_zone" else listOf("mesh", "four_verts").random(), false, com.pocketcoach.engine.sim.Tempo.NORMAL, 8); n++ }
                is Pending.DefenseCall -> { sim.submitDefense("c3_sky", 8); n++ }
                is Pending.FourthDown -> sim.decideFourth(com.pocketcoach.engine.sim.FourthDownChoice.PUNT)
                is Pending.Pat -> sim.decidePat(com.pocketcoach.engine.sim.PatChoice.KICK)
                is Pending.Kickoff -> sim.decideKickoff(com.pocketcoach.engine.sim.KickoffChoice.DEEP)
                is Pending.PuntReturn, is Pending.KickReturn, is Pending.IceKicker -> sim.simNext(false)
                Pending.Auto -> sim.simNext(false)
                Pending.Over -> {}
            }
        }
    }
}

