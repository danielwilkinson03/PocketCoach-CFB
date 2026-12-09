package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.sim.AiCoach
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.GameStart
import com.pocketcoach.engine.sim.GameTeam
import com.pocketcoach.engine.sim.PlayKind
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The computer head coach's big decisions: 4th downs, field goal vs punt, two-point tries and timeouts.
 * Season-level counts are checked against real FBS numbers (2024-25: about 4.2 punts, 1.8 fourth-down tries
 * converted ~54% of the time, and 1.6-1.8 field goal tries per team per game); single situations are checked
 * against what a sensible real coach does.
 */
class AiDecisionTest {
    private val pack = DataPackLoader.load()

    private fun team(id: String, base: Int): GameTeam =
        if (id == "fcs") TeamFactory.aiTeam(Career.FCS_TEAM, 5L, 2026, 8, idBase = base)
        else TeamFactory.aiTeam(pack.teams.first { it.id == id }, 1L, 2026, idBase = base)

    private fun game(start: GameStart?, seed: Long = 7L, home: String = "texas", away: String = "texas"): GameSim =
        GameSim(GameSetup(team(home, 100_000), team(away, 200_000), TeamSide.HOME, true, true, true, PlayMode.QUICK_SIM, seed, start = start))

    class Counts(val games: Int) {
        var punts = 0; var fgs = 0; var fourthTries = 0; var fourthConv = 0; var twoPt = 0; var timeouts = 0; var points = 0
        fun per(n: Int) = n.toDouble() / (2 * games)
        override fun toString() = "punts %.2f, FG att %.2f, 4th tries %.2f (conv %.0f%%), 2-pt tries %.2f, timeouts %.2f, pts %.1f per team per game"
            .format(per(punts), per(fgs), per(fourthTries), fourthConv * 100.0 / fourthTries.coerceAtLeast(1), per(twoPt), per(timeouts), per(points))
    }

    val fourthLog = sortedMapOf<String, Int>()

    private fun counts(matchups: List<Pair<String, String>>, perMatchup: Int): Counts {
        val c = Counts(matchups.size * perMatchup)
        var seed = 1000L
        for ((h, a) in matchups) repeat(perMatchup) {
            val g = game(null, seed++, h, a)
            g.simToEnd()
            c.punts += g.plays.count { it.kind == PlayKind.PUNT }
            c.fgs += g.plays.count { it.kind == PlayKind.FIELD_GOAL }
            c.timeouts += g.plays.count { it.kind == PlayKind.TIMEOUT }
            c.fourthTries += g.homeStats.fourthAtt + g.awayStats.fourthAtt
            c.fourthConv += g.homeStats.fourthConv + g.awayStats.fourthConv
            c.twoPt += g.log.count { it.contains("Two-point try is GOOD") || it.contains("Two-point try fails") }
            c.points += g.homeScore + g.awayScore
            g.plays.filter { it.kind == PlayKind.SCRIMMAGE && it.down == 4 }.forEach { r ->
                val key = "${r.period} ${if (r.ballOn < 40) "own" else if (r.ballOn < 60) "mid" else if (r.ballOn < 80) "opp" else "red"} d${minOf(r.distance, 10)}"
                fourthLog[key] = (fourthLog[key] ?: 0) + 1
            }
        }
        return c
    }

    @Test
    fun aSeasonOfDecisionsLooksLikeRealCollegeFootball() {
        val c = counts(
            listOf("texas" to "texas", "ohio-state" to "michigan", "kent-state" to "utep", "georgia" to "kent-state", "akron" to "miami", "oklahoma" to "notre-dame"),
            100,
        )
        println("Decisions: $c")
        println("4th tries: $fourthLog")
        assertTrue(c.per(c.punts) in 3.0..6.0, "punts: $c")
        assertTrue(c.per(c.fourthTries) in 1.1..2.8, "fourth-down tries: $c")
        assertTrue(c.per(c.fgs) in 1.1..2.5, "field goal tries: $c")
        // Real FBS teams went for two about 0.25 times a game in regulation in 2024 (416 tries).
        assertTrue(c.per(c.twoPt) in 0.1..0.6, "two-point tries: $c")
    }

    private fun fourth(q: Int, clock: Int, us: Int, them: Int, ballOn: Int, dist: Int, ourTimeouts: Int = 3): FourthDownChoice =
        AiCoach.fourthDown(game(GameStart(q, clock, us, them, TeamSide.HOME, ballOn, 4, dist, homeTimeouts = ourTimeouts)))

    @Test
    fun fourthDownsFollowTheSituation() {
        // Early, own territory, long: punt.
        assertEquals(FourthDownChoice.PUNT, fourth(1, 800, 0, 0, 25, 8))
        // Early, 4th and 1 near midfield: go.
        assertEquals(FourthDownChoice.GO, fourth(1, 800, 0, 0, 52, 1))
        // Early, 4th and 9 at their 20: kick the field goal.
        assertEquals(FourthDownChoice.FIELD_GOAL, fourth(2, 500, 7, 7, 80, 9))
        // 4th and goal at the 1: go for the touchdown.
        assertEquals(FourthDownChoice.GO, fourth(1, 600, 0, 0, 99, 1))
        // Down 10 with 2:00 left: a punt loses the game.
        assertEquals(FourthDownChoice.GO, fourth(4, 120, 14, 24, 35, 7))
        // Down 2 with 0:20 left in range: kick the winner.
        assertEquals(FourthDownChoice.FIELD_GOAL, fourth(4, 20, 21, 23, 75, 6))
        // Down 2 with 1:10 left, out of range at midfield: go.
        assertEquals(FourthDownChoice.GO, fourth(4, 70, 21, 23, 50, 6))
        // Up 4 with 3:00 left at their 30 on 4th and 6: take the points (a 7-point lead).
        assertEquals(FourthDownChoice.FIELD_GOAL, fourth(4, 180, 24, 20, 70, 6))
        // Up 7 late on 4th and 8 at our 40: punt and make them drive.
        assertEquals(FourthDownChoice.PUNT, fourth(4, 200, 21, 14, 40, 8))
        // Down 24 midway through the 4th: kicking or punting is no help.
        assertEquals(FourthDownChoice.GO, fourth(4, 400, 7, 31, 55, 6))
    }

    private fun goForTwo(q: Int, clock: Int, us: Int, them: Int): Boolean =
        AiCoach.goForTwo(game(GameStart(q, clock, us, them, TeamSide.HOME, 97)))

    @Test
    fun twoPointTriesFollowTheChart() {
        // Scores include the touchdown just scored.
        assertTrue(goForTwo(4, 300, 21, 23), "down 2: go for the tie")
        assertTrue(goForTwo(4, 400, 20, 25), "down 5: go to make it a field goal game")
        assertTrue(goForTwo(4, 400, 14, 24), "down 10: go to make it one score")
        assertTrue(goForTwo(4, 400, 25, 24), "up 1: go to make it a field goal lead")
        assertTrue(goForTwo(4, 400, 30, 25), "up 5: go to make it a 7-point lead")
        assertTrue(!goForTwo(4, 400, 26, 24), "up 2: kick")
        assertTrue(!goForTwo(4, 30, 20, 21), "down 1 at the end: kick to tie")
        assertTrue(!goForTwo(1, 800, 6, 0), "first quarter: kick")
        assertTrue(!goForTwo(2, 300, 14, 17), "first half, down 3: kick")
        assertTrue(goForTwo(4, 400, 14, 22), "down 8: go, so the next touchdown and kick wins")
        assertTrue(goForTwo(3, 400, 14, 22), "second half, down 8: go")
        assertTrue(goForTwo(4, 400, 33, 21), "up 12: go to make it a 14-point lead")
        assertTrue(!goForTwo(4, 400, 21, 30), "down 9: kick to make it one score")
    }

    @Test
    fun trailingDefenseUsesItsTimeoutsToGetTheBallBack() {
        // Down 4 with 2:30 left, the leader running the ball: the trailing defense stops the clock.
        val g = GameSim(GameSetup(team("texas", 100_000), team("texas", 200_000), TeamSide.HOME, true, true, true, PlayMode.QUICK_SIM, 3L,
            start = GameStart(4, 150, 20, 24, TeamSide.AWAY, 40, clockRunning = true)))
        assertEquals(TeamSide.HOME, AiCoach.maybeTimeout(g))
        // A comfortable leader never burns its own timeouts on offense.
        val h = GameSim(GameSetup(team("texas", 100_000), team("texas", 200_000), TeamSide.HOME, true, true, true, PlayMode.QUICK_SIM, 3L,
            start = GameStart(4, 80, 31, 10, TeamSide.HOME, 40, clockRunning = true)))
        assertEquals(null, AiCoach.maybeTimeout(h))
        // Backed up at our own 15 with 40 seconds before the half: no timeouts, run it out.
        val k = GameSim(GameSetup(team("texas", 100_000), team("texas", 200_000), TeamSide.HOME, true, true, true, PlayMode.QUICK_SIM, 3L,
            start = GameStart(2, 40, 7, 7, TeamSide.HOME, 15, clockRunning = true)))
        assertEquals(null, AiCoach.maybeTimeout(k))
    }
}
