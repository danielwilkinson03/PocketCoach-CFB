package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.GameAction
import com.pocketcoach.engine.sim.GameEvent
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PatChoice
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.ReplayReview
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import com.pocketcoach.engine.sim.Tempo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Booth reviews and head coach challenges under the 2026 college rules. */
class ReplayReviewTest {
    private val pack = DataPackLoader.load()
    private val texas = pack.teams.first { it.id == "texas" }
    private val oregon = pack.teams.first { it.id == "oregon" }

    private fun setup(seed: Long, hc: Boolean = true, mode: PlayMode = PlayMode.FULL) = GameSetup(
        TeamFactory.aiTeam(texas, 1L, 2026, idBase = 100_000), TeamFactory.aiTeam(oregon, 1L, 2026, idBase = 200_000),
        TeamSide.HOME, true, true, hc, mode, seed,
    )

    /** One step the way the screen does it, the user calling both sides. */
    private fun step(sim: GameSim, n: Int) {
        when (sim.pending()) {
            is Pending.OffenseCall -> sim.submitOffense(listOf("inside_zone", "mesh", "four_verts", "smash", "power_o", "pa_post")[n % 6], n % 2 == 0, Tempo.NORMAL, 10)
            is Pending.DefenseCall -> sim.submitDefense(listOf("c3_sky", "c1_press", "c2_zone", "c0_blitz")[n % 4], 8)
            is Pending.FourthDown -> sim.decideFourth(if (sim.ballOn > 60) FourthDownChoice.FIELD_GOAL else FourthDownChoice.PUNT)
            is Pending.Pat -> sim.decidePat(PatChoice.KICK)
            is Pending.Kickoff -> sim.decideKickoff(com.pocketcoach.engine.sim.KickoffChoice.entries.first())
            else -> sim.simNext(false)
        }
    }

    @Test
    fun reviewsHappenAboutAsOftenAsOnSaturdays() {
        var reviews = 0; var overturned = 0; var challenges = 0; var won = 0
        val games = 120
        for (seed in 1L..games) {
            val g = GameSim(setup(seed, hc = false, mode = PlayMode.QUICK_SIM))
            g.simToEnd()
            for (p in g.plays) {
                if (GameEvent.REVIEW !in p.events) continue
                reviews++
                if (GameEvent.OVERTURNED in p.events) overturned++
                if (p.text.contains("CHALLENGE")) { challenges++; if (GameEvent.OVERTURNED in p.events) won++ }
            }
        }
        val perGame = reviews.toDouble() / games
        val rate = overturned.toDouble() / reviews
        println("Reviews/game %.2f, overturned %.0f%%, challenges/game %.2f, challenges won %d of %d".format(perGame, rate * 100, challenges.toDouble() / games, won, challenges))
        // Real FBS: a review or two a game, about a third of them overturned; coach challenges are rare.
        assertTrue(perGame in 0.8..2.6, "reviews per game $perGame")
        assertTrue(rate in 0.2..0.55, "overturn rate $rate")
        assertTrue(challenges.toDouble() / games in 0.05..0.8, "challenges per game")
    }

    @Test
    fun aChallengeIsSettledAndSurvivesSaveAndLoad() {
        var tested = 0
        var wins = 0; var losses = 0
        for (seed in 1L..80L) {
            var g = GameSim(setup(seed))
            var n = 0
            var wonThisGame = 0
            while (!g.isOver && n++ < 1500) {
                val offer = g.challengeOffer()
                if (offer != null) {
                    val me = g.userSide
                    val tos = g.timeouts(me)
                    val left = g.challengesLeft(me)
                    assertEquals(left, offer.challengesLeft)
                    val next = assertNotNull(g.challenge())
                    assertEquals(GameAction.CHALLENGE, next.actions.last().kind)
                    assertNull(next.challengeOffer(), "one challenge per play")
                    val last = next.plays.last { it.text.contains("CHALLENGE") }
                    if (GameEvent.OVERTURNED in last.events) {
                        wins++
                        assertEquals(tos, next.timeouts(me), "a won challenge keeps the timeout")
                        // The first win earns the third challenge, so the count stays; a later win just uses one.
                        assertEquals(if (wonThisGame == 0) left else left - 1, next.challengesLeft(me))
                        wonThisGame++
                    } else {
                        losses++
                        assertTrue(next.timeouts(me) == tos - 1 || next.atHalftime, "a lost challenge costs a timeout")
                    }
                    // A saved game rebuilds to the same place.
                    val again = GameSim.replay(next.setup, next.actions)
                    assertEquals(next.plays.size, again.plays.size)
                    assertEquals(next.homeScore to next.awayScore, again.homeScore to again.awayScore)
                    assertEquals(next.ballOn to next.down, again.ballOn to again.down)
                    assertEquals(next.timeouts(me), again.timeouts(me))
                    g = next
                    tested++
                }
                step(g, n)
            }
            if (tested >= 12 && wins > 0 && losses > 0) break
        }
        assertTrue(tested >= 3, "found challenges to test: $tested")
    }

    @Test
    fun nothingToChallengeAfterTheNextSnapOrWithoutTheJob() {
        // The offer ends at the next input.
        for (seed in 1L..60L) {
            val g = GameSim(setup(seed))
            var n = 0
            while (!g.isOver && n++ < 1500) {
                if (g.challengeOffer() != null) {
                    step(g, n)
                    assertNull(g.challengeOffer()?.takeIf { it.snapNo < g.plays.size - 1 })
                    return
                }
                step(g, n)
            }
        }
    }

    @Test
    fun coordinatorsNeverGetTheFlag() {
        for (seed in 1L..20L) {
            val g = GameSim(setup(seed, hc = false))
            var n = 0
            while (!g.isOver && n++ < 1500) {
                assertNull(g.challengeOffer(), "only the head coach challenges")
                step(g, n)
            }
        }
    }

    @Test
    fun respotMovesTheYardage() {
        assertEquals("Power: Smith runs left for 3 yards.", ReplayReview.respot("Power: Smith runs left for 4 yards.", 4, 3))
        assertEquals("Mesh: Ewers to Bond on the drag, 1 yard.", ReplayReview.respot("Mesh: Ewers to Bond on the drag, 2 yards.", 2, 1))
        assertEquals("Zone: QB keeps and runs left for 6.", ReplayReview.respot("Zone: QB keeps and runs left for 5.", 5, 6))
    }
}
