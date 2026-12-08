package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import kotlin.test.Test
import kotlin.test.assertTrue

class GameSimTest {
    private val pack = DataPackLoader.load()

    private fun sim(homeId: String, awayId: String, seed: Long): GameSim {
        val home = TeamFactory.aiTeam(pack.teams.first { it.id == homeId }, 1L, 2026, idBase = 100_000)
        val away = TeamFactory.aiTeam(pack.teams.first { it.id == awayId }, 1L, 2026, idBase = 200_000)
        val g = GameSim(GameSetup(home, away, TeamSide.HOME, false, false, false, PlayMode.QUICK_SIM, seed))
        g.simToEnd()
        return g
    }

    @Test
    fun quickSimGamesFinishWithRealisticScores() {
        var pts = 0; var plays = 0; var rushYds = 0; var passYds = 0; var games = 0; var ties = 0
        var comp = 0; var att = 0; var rushAtt = 0; var tos = 0
        repeat(200) { i ->
            val g = sim("ohio-state", "michigan", i.toLong())
            assertTrue(g.isOver, "game $i should finish")
            if (g.homeScore == g.awayScore) ties++
            pts += g.homeScore + g.awayScore
            plays += g.homeStats.plays + g.awayStats.plays
            rushYds += g.homeStats.rushYds + g.awayStats.rushYds
            passYds += g.homeStats.passYds + g.awayStats.passYds
            tos += g.homeStats.turnovers + g.awayStats.turnovers
            g.playerStats.values.forEach { comp += it.passComp; att += it.passAtt; rushAtt += it.rushAtt }
            games++
        }
        val ppg = pts / (2.0 * games)
        val playsPerGame = plays / games.toDouble()
        println("Avg points/team $ppg, plays/game $playsPerGame, rush ypc ${rushYds.toDouble() / rushAtt}, comp% ${comp * 100.0 / att}, pass yds/team ${passYds / (2.0 * games)}, TO/team ${tos / (2.0 * games)}")
        assertTrue(ties == 0, "no ties")
        assertTrue(ppg in 14.0..42.0, "points per team $ppg")
        assertTrue(playsPerGame in 100.0..190.0, "plays per game $playsPerGame")
    }

    @Test
    fun strongerTeamUsuallyWins() {
        var strongWins = 0
        repeat(100) { i ->
            val g = sim("georgia", "kent-state", 1000L + i)
            if (g.homeScore > g.awayScore) strongWins++
        }
        println("Georgia beat Kent State $strongWins / 100")
        assertTrue(strongWins >= 80, "strong team won $strongWins of 100")
    }
}

class UserDrivenGameTest {
    private val pack = DataPackLoader.load()

    /** Drives a game the way the screen does, answering every prompt, for each role setup. */
    @Test
    fun userDrivenGamesAlwaysFinish() {
        val setups = listOf(
            Triple(true, false, false), // OC
            Triple(false, true, false), // DC
            Triple(true, true, true), // HC calling both
            Triple(false, false, true), // HC calling neither
        )
        for ((i, s) in setups.withIndex()) {
            for (mode in listOf(PlayMode.FULL, PlayMode.KEY_MOMENTS)) {
                val home = TeamFactory.aiTeam(pack.teams.first { it.id == "lsu" }, 3L, 2026, idBase = 100_000)
                val away = TeamFactory.aiTeam(pack.teams.first { it.id == "auburn" }, 3L, 2026, idBase = 200_000)
                val g = GameSim(GameSetup(home, away, TeamSide.AWAY, s.first, s.second, s.third, mode, 50L + i))
                var steps = 0
                val rng = kotlin.random.Random(i)
                while (!g.isOver && steps++ < 3000) {
                    when (val p = g.pending()) {
                        is com.pocketcoach.engine.sim.Pending.OffenseCall -> {
                            val play = com.pocketcoach.engine.sim.Playbook.offense.random(rng)
                            val o = g.submitOffense(play.id, rng.nextBoolean(), com.pocketcoach.engine.sim.Tempo.NORMAL, rng.nextInt(5, 30))
                            if (o.anim != null) assertTrue(o.anim!!.frameCount > 5)
                        }
                        is com.pocketcoach.engine.sim.Pending.DefenseCall -> g.submitDefense(com.pocketcoach.engine.sim.Playbook.defense.random(rng).id, rng.nextInt(5, 30))
                        is com.pocketcoach.engine.sim.Pending.FourthDown -> {
                            val o = g.decideFourth(com.pocketcoach.engine.sim.FourthDownChoice.entries.random(rng))
                            if (o == null) assertTrue(g.pending() !is com.pocketcoach.engine.sim.Pending.FourthDown, "going for it must not ask again")
                        }
                        is com.pocketcoach.engine.sim.Pending.Pat -> g.decidePat(com.pocketcoach.engine.sim.PatChoice.entries.random(rng))
                        is com.pocketcoach.engine.sim.Pending.Kickoff -> g.decideKickoff(com.pocketcoach.engine.sim.KickoffChoice.entries.random(rng))
                        is com.pocketcoach.engine.sim.Pending.PuntReturn -> g.decideReturn(com.pocketcoach.engine.sim.ReturnCall.forPunt.random(rng))
                        is com.pocketcoach.engine.sim.Pending.KickReturn -> g.decideReturn(com.pocketcoach.engine.sim.ReturnCall.forKickoff.random(rng))
                        is com.pocketcoach.engine.sim.Pending.IceKicker -> g.decideIce(rng.nextBoolean())
                        com.pocketcoach.engine.sim.Pending.Auto -> g.simNext(withAnimation = rng.nextBoolean())
                        com.pocketcoach.engine.sim.Pending.Over -> {}
                    }
                    if (rng.nextInt(200) == 0) g.delayOfGame()
                }
                assertTrue(g.isOver, "setup $i $mode finished in $steps steps (Q${g.quarter} ${g.clock})")
            }
        }
    }
}
