package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Postseason
import com.pocketcoach.engine.season.ScheduledGame
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.SeasonPhase
import com.pocketcoach.engine.season.TieBreakers
import com.pocketcoach.engine.season.TieStep
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class TieBreakersTest {
    private val pack = DataPackLoader.load()

    /** A fresh career whose schedule is only the given conference games (winner first). */
    private fun career(vararg results: Pair<String, String>): Career {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, 5)
        c.schedule.clear()
        results.forEachIndexed { i, (w, l) ->
            val g = ScheduledGame(1 + i, w, l, conference = true, homeScore = 31, awayScore = 17)
            c.schedule += g
            SeasonEngine.applyResult(c, g)
        }
        return c
    }

    @Test
    fun everyConferenceHasItsRealRules() {
        val confs = pack.teams.map { it.conference }.toSet() - "Independent"
        for (conf in confs) assertEquals(conf, TieBreakers.rules(conf).conference, "$conf rules in conference_rules.json")
        assertEquals(listOf(TieStep.HEAD_TO_HEAD, TieStep.TEAM_RATING, TieStep.DRAW), TieBreakers.rules("ACC").twoTeam)
        assertEquals(TieStep.CAPPED_MARGIN, TieBreakers.rules("SEC").twoTeam[4])
        val sunBelt = TieBreakers.rules("Sun Belt").divisions
        assertEquals(setOf("East", "West"), sunBelt.keys)
        assertEquals(pack.teams.filter { it.conference == "Sun Belt" }.map { it.id }.toSet(), sunBelt.values.flatten().toSet())
    }

    @Test
    fun twoTeamTieGoesToHeadToHeadWinner() {
        // Alabama and Georgia both 1-1; Alabama won the meeting. Texas 1-0 leads.
        val c = career("alabama" to "georgia", "texas" to "alabama", "georgia" to "lsu")
        val s = TieBreakers.standings(c, "SEC")
        assertEquals(listOf("texas", "alabama", "georgia"), s.table.take(3).map { it.id })
        assertEquals(TieStep.HEAD_TO_HEAD, s.decidedBy("alabama", "georgia"))
        assertEquals(null, s.decidedBy("texas", "alabama"), "better record needs no tiebreaker")
    }

    @Test
    fun threeWayTieWithoutRoundRobinUsesASweep() {
        // Georgia beat both Alabama and LSU (who never met); all three finish 2-1.
        val c = career(
            "georgia" to "alabama", "georgia" to "lsu", "florida" to "georgia",
            "alabama" to "auburn", "alabama" to "kentucky",
            "lsu" to "missouri", "lsu" to "arkansas",
            "florida" to "vanderbilt", "florida" to "tennessee",
        )
        val s = TieBreakers.standings(c, "SEC")
        val order = s.table.map { it.id }
        assertEquals("florida", order[0])
        assertEquals("georgia", order[1])
        assertEquals(TieStep.HEAD_TO_HEAD, s.decidedBy("georgia", "alabama"))
        assertEquals(TieStep.HEAD_TO_HEAD, s.decidedBy("georgia", "lsu"))
        // Alabama vs LSU never met: a later step decides, and it is the same every time.
        assertEquals(order, TieBreakers.standings(c, "SEC").table.map { it.id })
        assertNotEquals(TieStep.HEAD_TO_HEAD, s.decidedBy(order[2], order[3]))
    }

    @Test
    fun threeWayRoundRobinThenCommonOpponents() {
        // Alabama > Georgia > LSU > Alabama, all 3-2. Against shared opponents Auburn and Kentucky, LSU went 2-0.
        val c = career(
            "alabama" to "georgia", "georgia" to "lsu", "lsu" to "alabama",
            "lsu" to "auburn", "lsu" to "kentucky", "florida" to "lsu",
            "alabama" to "auburn", "kentucky" to "alabama", "alabama" to "missouri",
            "georgia" to "kentucky", "auburn" to "georgia", "georgia" to "arkansas",
        )
        val s = TieBreakers.standings(c, "SEC")
        assertEquals(listOf("florida", "lsu", "alabama", "georgia"), s.table.take(4).map { it.id })
        assertEquals(TieStep.COMMON_OPPONENTS, s.decidedBy("lsu", "alabama"))
        // Alabama and Georgia restart at step 1 as a two-team tie: Alabama won the meeting.
        assertEquals(TieStep.HEAD_TO_HEAD, s.decidedBy("alabama", "georgia"))
    }

    @Test
    fun accPullsInATeamWithMoreGamesAndUsesTeamRating() {
        // Miami 3-0 and Clemson 3-1: same wins, different number of games, so they are tied under the 2026 ACC rule.
        val c = career(
            "miami" to "duke", "miami" to "stanford", "miami" to "california",
            "clemson" to "virginia", "clemson" to "wake-forest", "clemson" to "syracuse", "smu" to "clemson", "duke" to "smu",
        )
        c.ts("clemson")!!.apply { offense = 99; defense = 99; prestige = 99 }
        c.ts("miami")!!.apply { offense = 40; defense = 40; prestige = 5 }
        val s = TieBreakers.standings(c, "ACC")
        assertEquals(listOf("clemson", "miami"), s.table.take(2).map { it.id })
        assertEquals(TieStep.TEAM_RATING, s.decidedBy("clemson", "miami"))
    }

    @Test
    fun sunBeltTitleGameIsEastVersusWest() {
        val c = career(
            "james-madison" to "marshall", "james-madison" to "old-dominion", "marshall" to "coastal-carolina",
            "troy" to "louisiana", "troy" to "south-alabama", "louisiana" to "ul-monroe",
        )
        val s = TieBreakers.standings(c, "Sun Belt")
        assertEquals(setOf("james-madison", "troy"), s.table.take(2).map { it.id }.toSet())
        assertEquals("East", s.divisionOf["james-madison"])
    }

    @Test
    fun playoffUses2026AutomaticBids() {
        for (seed in 1L..2L) {
            val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "georgia", Role.HC, Difficulty.NORMAL, seed)
            var guard = 0
            // Play the regular season, then the title games, and pick the field (before any playoff game changes the poll).
            while (c.phase == SeasonPhase.REGULAR && guard++ < 40) {
                if (c.userGameThisWeek() == null) { SeasonEngine.endWeek(c); continue }
                SeasonEngine.prepareForGame(c)
                val sim = GameSim(SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, true))
                sim.simToEnd()
                SeasonEngine.finishUserGame(c, sim)
            }
            val rng = kotlin.random.Random(seed)
            for (g in c.schedule.filter { it.week == c.confChampWeek && !it.played }) { SeasonEngine.simOther(c, g, rng); SeasonEngine.applyResult(c, g) }
            Postseason.selectPlayoffAndBowls(c)
            assertEquals(12, c.playoffSeeds.size, "12-team field")
            val field = c.playoffSeeds.map { c.ts(it)!! }
            for (conf in Postseason.POWER4) {
                val champ = c.teams.firstOrNull { it.confChampion && c.info(it.id).conference in setOf(conf) }
                if (champ != null) assertTrue(champ.id in c.playoffSeeds, "$conf champion ${champ.id} gets a bid")
            }
            val g6 = field.filter { c.info(it.id).conference !in Postseason.POWER4 && c.info(it.id).conference != "Independent" }
            assertTrue(g6.isNotEmpty(), "a Group of Six team is in")
            // The selection committee's final ranking (not the poll) picks and seeds the field.
            fun cfp(id: String) = com.pocketcoach.engine.season.Committee.rankOf(c, id)!!.let { if (it == 0) 999 else it }
            if (cfp("notre-dame") <= 12) assertTrue("notre-dame" in c.playoffSeeds, "Notre Dame in the top 12 gets a bid")
            // Straight seeding by ranking.
            val ranks = field.map { cfp(it.id) }
            assertEquals(ranks.sorted(), ranks)
        }
    }
}
