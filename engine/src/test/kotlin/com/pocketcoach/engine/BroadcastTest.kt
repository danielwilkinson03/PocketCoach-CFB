package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.Broadcast
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import kotlin.test.Test
import kotlin.test.assertTrue

class BroadcastTest {
    private val pack = DataPackLoader.load()

    private fun game(homeId: String, awayId: String, user: TeamSide, seed: Long): Pair<GameSim, List<Pair<String?, String?>>> {
        val home = TeamFactory.aiTeam(pack.teams.first { it.id == homeId }, 1L, 2026, idBase = 100_000)
        val away = TeamFactory.aiTeam(pack.teams.first { it.id == awayId }, 1L, 2026, idBase = 200_000)
        val g = GameSim(GameSetup(home, away, user, false, false, false, PlayMode.QUICK_SIM, seed))
        val calls = mutableListOf<Pair<String?, String?>>()
        var guard = 0
        while (!g.isOver && guard++ < 2000) {
            val before = g.plays.size
            g.simNext(withAnimation = false)
            val c = Broadcast.callFor(g, before)
            calls += c.pa to c.radio
        }
        return g to calls
    }

    @Test
    fun everySchoolInTraditionsIsReal() {
        val ids = pack.teams.map { it.id }.toSet()
        val bad = Broadcast.schoolsWithTraditions - ids
        assertTrue(bad.isEmpty(), "unknown schools in traditions.json: $bad")
        assertTrue(Broadcast.schoolsWithTraditions.size >= 60, "most big programs have traditions")
        assertTrue(Broadcast.tradition("penn-state").firstDownCrowd == "PENN STATE!")
    }

    @Test
    fun callsAreCleanAndCoverEverySnap() {
        for ((i, matchup) in listOf("penn-state" to "ohio-state", "kent-state" to "akron", "tennessee" to "georgia").withIndex()) {
            for (user in TeamSide.values()) {
                val (g, calls) = game(matchup.first, matchup.second, user, 50L + i)
                assertTrue(g.isOver)
                val all = calls.flatMap { listOf(it.first, it.second) }.filterNotNull()
                for (line in all) {
                    assertTrue("null" !in line && "{name}" !in line && "?." !in line && "  " !in line.trim(), "bad line: $line")
                }
                assertTrue(calls.count { it.first != null } >= calls.size * 8 / 10, "PA speaks on most snaps")
                assertTrue(calls.count { it.second != null } >= calls.size * 7 / 10, "radio speaks on most snaps")
                if (i == 0 && user == TeamSide.HOME) {
                    calls.filter { c -> listOf("TOUCHDOWN","INTERCEPT","SACK","FUMBLE","quarter","half","game","Final","FIRST DOWN").any { k -> (c.first ?: "").contains(k) || (c.second ?: "").contains(k) } }.take(45).forEach { println("PA:    ${it.first}\nRADIO: ${it.second}\n") }
                    assertTrue(calls.any { it.first?.contains("PENN STATE!") == true }, "Penn State's first-down call shows up")
                }
            }
        }
    }
}
