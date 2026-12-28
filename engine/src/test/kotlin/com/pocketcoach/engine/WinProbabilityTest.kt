package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import com.pocketcoach.engine.sim.WinProbability
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WinProbabilityTest {
    private val pack = DataPackLoader.load()

    private fun game(i: Int, rng: Random): GameSim {
        val h = pack.teams[rng.nextInt(pack.teams.size)]
        val a = pack.teams.filter { it.id != h.id }[rng.nextInt(pack.teams.size - 1)]
        val home = TeamFactory.aiTeam(h, i.toLong(), 2026, idBase = 100_000)
        val away = TeamFactory.aiTeam(a, i + 9L, 2026, idBase = 200_000)
        return GameSim(GameSetup(home, away, TeamSide.HOME, false, false, false, PlayMode.QUICK_SIM, 4000L + i))
    }

    /** When the chart says a side has about X%, that side should win about X% of the time. */
    @Test
    fun chartIsCalibrated() {
        val rng = Random(21)
        val buckets = Array(10) { IntArray(2) }
        // 1,500 games: every snap of a game shares one result, so with 500 the middle buckets still swing by 5-8 points from luck alone.
        repeat(1500) { i ->
            val g = game(i, rng)
            g.simToEnd()
            val won = g.homeScore > g.awayScore
            g.winChart(TeamSide.HOME).dropLast(1).forEach { p ->
                val b = (p / 10).coerceIn(0, 9); buckets[b][0]++; if (won) buckets[b][1]++
            }
        }
        buckets.forEachIndexed { b, c ->
            val rate = c[1] * 100.0 / c[0]
            println("bucket ${b * 10}-${b * 10 + 9}: n=${c[0]} won=%.1f%%".format(rate))
            assertTrue(c[0] > 500, "bucket $b has enough snaps")
            assertTrue(rate in (b * 10 + 5 - 11.0)..(b * 10 + 5 + 11.0), "bucket ${b * 10}% won $rate%")
        }
    }

    @Test
    fun chartEndsAtResultAndListsSwings() {
        val g = game(3, Random(3))
        g.simToEnd()
        val chart = g.winChart(TeamSide.HOME)
        assertEquals(g.plays.size + 1, chart.size)
        val homeWon = g.homeScore > g.awayScore
        assertEquals(if (homeWon) 100 else 0, chart.last())
        assertEquals(100 - chart.last(), g.winChart(TeamSide.AWAY).last())
        val swings = g.swingPlays(TeamSide.HOME)
        assertTrue(swings.isNotEmpty())
        assertTrue(swings.zipWithNext().all { (a, b) -> a.size >= b.size })
        assertTrue(chart.first() in 1..99)
    }

    @Test
    fun replayRebuildsTheSameChart() {
        val g = game(7, Random(7))
        repeat(60) { if (!g.isOver) g.simToEnd() }
        val again = GameSim.replay(g.setup, g.actions)
        assertEquals(g.winChart(TeamSide.HOME), again.winChart(TeamSide.HOME))
    }

    @Test
    fun formulaBasics() {
        fun s(home: Int, away: Int, secs: Int, ball: TeamSide = TeamSide.HOME, value: Double = 1.0, pre: Double = 0.0) =
            WinProbability.homeChance(WinProbability.State(home, away, secs, 0, ball, value, false, false, pre))
        assertTrue(s(0, 0, 3600, value = 0.0) in 0.49..0.51)
        assertTrue(s(0, 0, 3600, pre = 10.0) > 0.7, "a 10-point favorite")
        assertTrue(s(7, 0, 300) > s(7, 0, 1800), "a lead is worth more late")
        assertTrue(s(0, 3, 30, value = 4.5) > 0.6, "down 3 at their 25 with 30 seconds left: the kick ties it or better")
        assertTrue(WinProbability.canKneelOut(true, 1, 100, 0, true))
        assertTrue(!WinProbability.canKneelOut(true, 1, 100, 3, true))
    }
}
