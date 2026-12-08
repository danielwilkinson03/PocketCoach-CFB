package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.CrowdSetup
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.GameAction
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.GameStart
import com.pocketcoach.engine.sim.HardCount
import com.pocketcoach.engine.sim.HardCountThen
import com.pocketcoach.engine.sim.KickoffChoice
import com.pocketcoach.engine.sim.PatChoice
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import com.pocketcoach.engine.sim.Tempo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The quarterback's hard count: on a snap, and as a 4th-down bluff followed by a timeout or a delay. */
class HardCountTest {
    private val pack = DataPackLoader.load()
    private val texas = pack.teams.first { it.id == "texas" }
    private val oregon = pack.teams.first { it.id == "oregon" }

    /** The user is the head coach of [side] and calls both sides. */
    private fun hc(seed: Long, st: GameStart, side: TeamSide = TeamSide.HOME, crowd: Int = 40) = GameSim(
        GameSetup(
            TeamFactory.aiTeam(texas, 1L, 2026, idBase = 100_000), TeamFactory.aiTeam(oregon, 1L, 2026, idBase = 200_000),
            side, true, true, true, PlayMode.FULL, seed, crowd = CrowdSetup(base = crowd), start = st,
        ),
    )

    private fun quick(seed: Long, st: GameStart?) = GameSim(
        GameSetup(
            TeamFactory.aiTeam(texas, 1L, 2026, idBase = 100_000), TeamFactory.aiTeam(oregon, 1L, 2026, idBase = 200_000),
            TeamSide.AWAY, false, false, false, PlayMode.QUICK_SIM, seed, start = st,
        ),
    )

    private val fourthAndOne = GameStart(2, 600, 10, 10, TeamSide.HOME, 50, down = 4, distance = 1)

    @Test
    fun bluffThenTimeoutKeepsTheSpotWhenNobodyBites() {
        var jumps = 0; var flinches = 0; var quiet = 0
        repeat(400) { seed ->
            val g = hc(seed.toLong(), fourthAndOne)
            assertTrue(g.pending() is Pending.FourthDown)
            assertTrue(g.canHardCountTimeout && g.canHardCountDelay)
            g.hardCountThen(HardCountThen.TIMEOUT)
            val text = g.plays.last().text
            when {
                text.contains("defense jumps") -> {
                    jumps++
                    assertEquals(55, g.ballOn); assertEquals(1, g.down); assertEquals(3, g.homeTimeouts)
                    assertTrue(g.pending() is Pending.OffenseCall)
                }
                text.contains("flinches") -> {
                    flinches++
                    assertEquals(45, g.ballOn); assertEquals(6, g.distance); assertEquals(3, g.homeTimeouts)
                }
                else -> {
                    quiet++
                    assertTrue(text.contains("Nobody bites") && text.contains("Timeout"), text)
                    assertEquals(50, g.ballOn); assertEquals(4, g.down); assertEquals(2, g.homeTimeouts)
                    // Back to the 4th-down card, and only one bluff a down.
                    assertTrue(g.pending() is Pending.FourthDown)
                    assertFalse(g.canHardCountTimeout || g.canHardCountDelay)
                }
            }
        }
        // Real defenses rarely bite: about 1 in 10 at home on 4th and 1.
        assertTrue(jumps in 20..80, "jumps $jumps of 400")
        assertTrue(flinches in 2..30, "flinches $flinches of 400")
        assertTrue(quiet > 300)
    }

    @Test
    fun bluffThenDelayBacksUpFiveWhenNobodyBites() {
        var seen = false
        for (seed in 0L until 50L) {
            val g = hc(seed, fourthAndOne)
            g.pending()
            g.hardCountThen(HardCountThen.DELAY)
            val t = g.plays.last().text
            if (t.contains("Nobody bites")) {
                assertTrue(t.contains("Delay of game"), t)
                assertEquals(45, g.ballOn); assertEquals(6, g.distance); assertEquals(3, g.homeTimeouts)
                seen = true
                break
            }
        }
        assertTrue(seen)
    }

    @Test
    fun noBluffWithoutATimeoutOrOnDefense() {
        val g = hc(1, fourthAndOne.copy(homeTimeouts = 0))
        g.pending()
        assertFalse(g.canHardCountTimeout)
        assertTrue(g.canHardCountDelay)
        assertTrue(g.hardCountThen(HardCountThen.TIMEOUT).ignored)
        val d = hc(1, GameStart(2, 600, 10, 10, TeamSide.AWAY, 50))
        assertTrue(d.pending() is Pending.DefenseCall)
        assertFalse(d.canHardCountDelay)
    }

    @Test
    fun oddsFollowTheQuarterbackCrowdAndRepeats() {
        val team = TeamFactory.aiTeam(texas, 1L, 2026, idBase = 100_000)
        val def = TeamFactory.aiTeam(oregon, 1L, 2026, idBase = 200_000)
        val qb = team.qb
        val home = HardCount.bluffJump(qb, def, 0.03, 0, 1)
        val loudRoad = HardCount.bluffJump(qb, def, 0.95, 0, 1)
        val third = HardCount.bluffJump(qb, def, 0.03, 2, 1)
        assertTrue(home in 0.05..0.2, "home $home")
        assertTrue(loudRoad < home / 3, "road $loudRoad vs home $home")
        assertTrue(third < home * 0.7)
        val rookie = qb.copy(ratings = qb.ratings.copy(awareness = 45, decisions = 45))
        val vet = qb.copy(ratings = qb.ratings.copy(awareness = 95, decisions = 95))
        assertTrue(HardCount.bluffJump(vet, def, 0.03, 0, 1) > HardCount.bluffJump(rookie, def, 0.03, 0, 1) * 1.8)
        assertTrue(HardCount.flinch(team, 0.95, true) > HardCount.flinch(team, 0.03, true) * 2)
    }

    @Test
    fun hardCountOnASnapDrawsMoreOffsidesAndLastsOneSnap() {
        fun offsides(hard: Boolean): Int {
            var n = 0
            repeat(600) { seed ->
                val g = hc(seed.toLong(), GameStart(1, 800, 0, 0, TeamSide.HOME, 30))
                g.pending()
                if (hard) g.setHardCount(true)
                g.submitOffense("inside_zone", false, Tempo.NORMAL, 5)
                assertFalse(g.hardCountNext, "the hard count is used up by the snap")
                if (g.plays.any { it.text.contains("on the defense, 5 yards") && !it.text.contains("Holding") }) n++
            }
            return n
        }
        val plain = offsides(false)
        val hard = offsides(true)
        assertTrue(hard > plain + 8, "hard count $hard vs plain $plain of 600")
        assertTrue(hard < 70, "hard count offsides $hard of 600")
    }

    @Test
    fun computerCoachesBluffOnFourthAndShort() {
        var bluffs = 0
        repeat(200) { seed ->
            val g = quick(seed.toLong(), GameStart(2, 600, 10, 10, TeamSide.HOME, 32, down = 4, distance = 2))
            g.simNext(false)
            if (g.plays.first().text.contains("hard count")) bluffs++
        }
        // The computer head coach doesn't always go for it here; when it punts, it sometimes bluffs first.
        assertTrue(bluffs in 5..120, "bluffs $bluffs of 200")
    }

    @Test
    fun hardCountsReplayExactly() {
        val g = hc(21, GameStart(2, 500, 14, 10, TeamSide.HOME, 30, homeTimeouts = 3, clockRunning = true))
        var steps = 0
        while (!g.isOver && steps++ < 300) {
            when (val p = g.pending()) {
                is Pending.OffenseCall -> {
                    if (steps % 3 == 0) g.setHardCount(true)
                    if (steps % 7 == 0 && g.canHardCountDelay) g.hardCountThen(HardCountThen.DELAY)
                    else g.submitOffense(listOf("slants", "inside_zone", "quick_outs")[steps % 3], false, Tempo.NORMAL, 3)
                }
                is Pending.DefenseCall -> g.submitDefense("c3_sky", 5)
                is Pending.FourthDown -> when {
                    !p.suggestOnly && g.canHardCountTimeout && steps % 2 == 0 -> g.hardCountThen(HardCountThen.TIMEOUT)
                    !p.suggestOnly && g.canHardCountDelay -> g.hardCountThen(HardCountThen.DELAY)
                    else -> g.decideFourth(FourthDownChoice.PUNT)
                }
                is Pending.Pat -> g.decidePat(PatChoice.KICK)
                is Pending.Kickoff -> g.decideKickoff(KickoffChoice.DEEP)
                else -> g.simNext(false)
            }
        }
        val r = GameSim.replay(g.setup, g.actions.toList())
        fun print(x: GameSim) = "${x.homeScore}-${x.awayScore}|" + x.plays.joinToString("|") { "${it.period}${it.clock}:${it.text}" }
        assertEquals(print(g), print(r))
        assertTrue(g.actions.any { it.kind == GameAction.HARD_COUNT_THEN })
        assertTrue(g.plays.any { it.text.contains("hard count", ignoreCase = true) })
    }
}
