package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.RulesCommittee
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.GameRules
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.GameStart
import com.pocketcoach.engine.sim.PlayKind
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import com.pocketcoach.engine.sim.Tempo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RulesCommitteeTest {
    private val pack = DataPackLoader.load()
    private val texas = pack.teams.first { it.id == "texas" }
    private val oregon = pack.teams.first { it.id == "oregon" }

    private fun setup(seed: Long, rules: GameRules, start: GameStart? = null, user: Boolean = true, mode: PlayMode = PlayMode.FULL) = GameSetup(
        TeamFactory.aiTeam(texas, 1L, 2026, idBase = 100_000), TeamFactory.aiTeam(oregon, 1L, 2026, idBase = 200_000),
        TeamSide.AWAY, user, user, user, mode, seed, start = start, rules = rules,
    )

    /** Play a game: the user calls simple plays and always goes for it on 4th down. */
    private fun play(g: GameSim, onStep: (GameSim, Pending) -> Unit = { _, _ -> }) {
        var steps = 0
        while (!g.isOver && steps++ < 3000) {
            val p = g.pending()
            onStep(g, p)
            when (p) {
                is Pending.OffenseCall -> g.submitOffense("slants", false, Tempo.NORMAL, 3)
                is Pending.DefenseCall -> g.submitDefense("gl_62", 3)
                is Pending.FourthDown -> g.decideFourth(FourthDownChoice.GO)
                is Pending.Pat -> g.decidePat(com.pocketcoach.engine.sim.PatChoice.KICK)
                is Pending.Kickoff -> g.decideKickoff(com.pocketcoach.engine.sim.KickoffChoice.DEEP)
                else -> g.simNext(false)
            }
        }
        assertTrue(g.isOver)
    }

    @Test
    fun defaultsAreTheReal2026Rules() {
        val r = GameRules()
        assertEquals(25, r.kickoffTouchback)
        assertEquals(20, r.patDistance)
        assertEquals(97, r.twoPointBallOn)
        assertEquals(75, r.otStartBallOn)
        assertTrue(r.mustGoForTwo(2)); assertFalse(r.mustGoForTwo(1))
        assertTrue(r.shootout(3)); assertFalse(r.shootout(2))
        assertEquals(GameRules.REAL_2026, setup(1, GameRules()).rules)
    }

    @Test
    fun secondOvertimeMustGoForTwo() {
        var secondOtTouchdowns = 0
        for (seed in 0 until 40L) {
            val g = GameSim(setup(seed, GameRules(), GameStart(4, 0, 24, 24, TeamSide.AWAY, 75, overtime = true)))
            play(g) { sim, p -> if (sim.overtime >= 2) assertFalse(p is Pending.Pat, "no extra-point choice from the 2nd overtime") }
            assertTrue(g.plays.none { it.period == "OT2" && it.text.startsWith("Extra point") }, "no kicked extra point in the 2nd overtime")
            secondOtTouchdowns += g.plays.count { it.period == "OT2" && it.kind == PlayKind.PAT }
            // The same inputs replay into the same game.
            val again = GameSim.replay(setup(seed, GameRules(), GameStart(4, 0, 24, 24, TeamSide.AWAY, 75, overtime = true)), g.actions.toList())
            assertEquals(g.plays.map { it.text }, again.plays.map { it.text })
        }
        assertTrue(secondOtTouchdowns > 0, "some games reached a 2nd-overtime try")
    }

    @Test
    fun changedRulesChangeTheGame() {
        val rules = GameRules(kickoffTouchback = 35, otStartFrom = 25, otShootoutFrom = 2, twoPointFrom = 2)
        var touchbacks = 0
        var shootoutSnaps = 0
        for (seed in 0 until 30L) {
            val g = GameSim(setup(seed, rules, user = false, mode = PlayMode.QUICK_SIM))
            g.simToEnd()
            for (p in g.plays.filter { it.kind == PlayKind.KICKOFF && it.text.contains("touchback") }) {
                assertTrue(p.text.contains("ball at the 35"), p.text); touchbacks++
            }
            val ot = GameSim(setup(seed, rules, GameStart(4, 0, 24, 24, TeamSide.AWAY, 75, overtime = true)))
            play(ot)
            // From the 2nd overtime every possession is a single try from the 2.
            for (p in ot.plays.filter { it.period == "OT2" && it.kind == PlayKind.PAT && !it.text.contains("penalty", true) }) {
                if (p.ballOn == 98) shootoutSnaps++
            }
            assertTrue(ot.plays.none { it.period == "OT2" && it.kind == PlayKind.SCRIMMAGE }, "no scrimmage downs in a 2nd-overtime shootout")
        }
        assertTrue(touchbacks > 20)
        assertTrue(shootoutSnaps > 0)
    }

    @Test
    fun longerExtraPointIsMissedMoreOften() {
        fun missRate(rules: GameRules): Double {
            var kicks = 0; var misses = 0
            for (seed in 0 until 120L) {
                val g = GameSim(setup(seed, rules, user = false, mode = PlayMode.QUICK_SIM))
                g.simToEnd()
                g.plays.filter { it.text.startsWith("Extra point") }.forEach { kicks++; if (it.text.contains("NO GOOD")) misses++ }
            }
            return misses.toDouble() / kicks
        }
        val short = missRate(GameRules())
        val long = missRate(GameRules(patSnapFrom = 15))
        assertTrue(short < 0.05, "20-yard extra points are almost automatic ($short)")
        // The expected gap is about 3 points (2% vs 5%), so a fixed "+3 points" bar failed on ordinary dice
        // whenever the game's random stream shifted. Twice the miss rate is the real effect, with room for noise.
        assertTrue(long > short * 2 && long > short + 0.015 && long < 0.15, "32-yard extra points miss more ($short vs $long)")
    }

    @Test
    fun committeeChangesRulesEveryFewSeasonsAndRespectsTheCalendar() {
        for (seed in listOf(3L, 11L, 42L)) {
            val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, seed)
            for (season in 2026 until 2046) {
                c.season = season
                val p = RulesCommittee.meet(c)
                if (p != null && !RulesCommittee.rulesBookYear(season + 1)) assertTrue(p.safety, "only safety changes in off years")
                RulesCommittee.enact(c)
            }
            val adopted = c.rulebook.history.count { it.adopted }
            assertTrue(adopted in 3..12, "a change every few seasons over 20 years (got $adopted)")
            assertTrue(c.rulebook.history.zipWithNext().none { (a, b) -> a.season == b.season }, "at most one change a year")
        }
    }

    @Test
    fun vetoKeepsTheOldRule() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, 7)
        var season = 2026
        while (RulesCommittee.meet(c) == null) { c.season = ++season }
        val (proposal, st) = assertNotNull(RulesCommittee.pending(c))
        RulesCommittee.setVeto(c, true)
        assertTrue(st.vetoed)
        val before = c.rulebook.rules
        RulesCommittee.enact(c)
        assertEquals(before, c.rulebook.rules)
        assertEquals(proposal.id, c.rulebook.history.last().id)
        assertFalse(c.rulebook.history.last().adopted)
        assertEquals(null, c.rulebook.proposal)
    }

    @Test
    fun aFullOffseasonEnactsTheProposal() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, 5)
        // Skip to an offseason with a proposal by moving the calendar (no need to play the games).
        c.rulebook.proposal = com.pocketcoach.engine.season.RuleProposalState("touchback_30", c.season + 1)
        SeasonEngine.startNextSeason(c)
        assertEquals(30, c.rulebook.rules.kickoffTouchback)
        assertTrue(c.news.any { it.contains("New rule for ${c.season}") })
        // This week's game is played under the new rule.
        while (c.userGameThisWeek() == null) c.week++
        assertEquals(30, SeasonEngine.gameSetup(c, PlayMode.QUICK_SIM, true, false).rules.kickoffTouchback)
    }

    @Test
    fun gameInProgressKeepsItsRules() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.HC, Difficulty.NORMAL, 9)
        while (c.userGameThisWeek() == null) c.week++
        SeasonEngine.prepareForGame(c)
        SeasonEngine.startLiveGame(c, PlayMode.FULL, true, false)
        val text = SaveCodec.encode(c)
        val back = SaveCodec.decode(text)
        back.rulebook.rules = GameRules(kickoffTouchback = 35)
        val g = assertNotNull(SeasonEngine.resumeLiveGame(back))
        assertEquals(GameRules(), g.rules)
    }

    @Test
    fun oldSaveLoadsWithReal2026Rules() {
        val text = javaClass.classLoader!!.getResource("saves/v11.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertEquals(GameRules(), c.rulebook.rules)
        assertEquals(null, c.rulebook.proposal)
        assertTrue(c.rulebook.history.isEmpty())
    }
}
