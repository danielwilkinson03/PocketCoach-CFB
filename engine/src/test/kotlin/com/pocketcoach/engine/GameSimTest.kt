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
