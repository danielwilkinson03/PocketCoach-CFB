package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.exhibition.Exhibition
import com.pocketcoach.engine.exhibition.ExhibitionConfig
import com.pocketcoach.engine.exhibition.Venue
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.model.Side
import com.pocketcoach.engine.save.SaveCodec
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.WeekPlanner
import com.pocketcoach.engine.sim.GameAction
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.MatchupAdjustment
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.PlayType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Matchup adjustments: shadow / double their best receiver, spy the QB, chip their best rusher, feed your star. */
class MatchupAdjustmentTest {
    private val pack = DataPackLoader.load()

    /** Computer vs computer, with the matchups of both teams set by hand (empty = none). */
    private fun setup(home: String, away: String, seed: Long, homeM: Set<MatchupAdjustment>, awayM: Set<MatchupAdjustment>): GameSetup {
        val s = Exhibition.setup(pack, ExhibitionConfig(home, away, Venue.HOME, callsOffense = false, callsDefense = false, mode = PlayMode.QUICK_SIM, seed = seed))
        s.home.matchups = homeM
        s.away.matchups = awayM
        return s
    }

    private class Totals { var starYds = 0; var starCatches = 0; var otherRecYds = 0; var qbScrambleYds = 0; var sacksByTop = 0; var sacks = 0; var rushYds = 0; var rushes = 0 }

    /** Run [games] games and add up what the home offense did against the away defense. */
    private fun measure(games: Int, homeM: Set<MatchupAdjustment>, awayM: Set<MatchupAdjustment>, home: String = "ohio-state", away: String = "northwestern"): Totals {
        val t = Totals()
        repeat(games) { i ->
            val s = setup(home, away, 1000L + i, homeM, awayM)
            val sim = GameSim(s)
            val star = MatchupAdjustment.topReceiver(s.home)!!
            val rusher = MatchupAdjustment.topRusher(s.away)!!
            sim.simToEnd()
            val homePlayers = s.home.players.map { it.id }.toSet()
            for ((id, st) in sim.playerStats) {
                if (id == star.id) { t.starYds += st.recYds; t.starCatches += st.rec } else if (id in homePlayers) t.otherRecYds += st.recYds
                if (id == rusher.id) t.sacksByTop += st.sacks
            }
            for (p in sim.plays) {
                if (p.offense != com.pocketcoach.engine.sim.TeamSide.HOME) continue
                if (p.type == PlayType.SCRAMBLE) t.qbScrambleYds += p.yards
                if (p.type == PlayType.SACK) t.sacks++
                if (p.type == PlayType.RUN) { t.rushYds += p.yards; t.rushes++ }
            }
        }
        return t
    }

    @Test
    fun doublingTheirStarReceiverSlowsHimDownButOpensTheRest() {
        // One long touchdown is worth two ordinary games, so 40 games can't tell a double team from luck.
        val base = measure(150, emptySet(), emptySet())
        val doubled = measure(150, emptySet(), setOf(MatchupAdjustment.DOUBLE_TOP_RECEIVER))
        println("star yds ${base.starYds} -> ${doubled.starYds}, others ${base.otherRecYds} -> ${doubled.otherRecYds}, run ${base.rushYds}/${base.rushes} -> ${doubled.rushYds}/${doubled.rushes}")
        assertTrue(doubled.starYds < base.starYds * 0.85, "the doubled star gains clearly less (${base.starYds} -> ${doubled.starYds})")
        assertTrue(doubled.otherRecYds + doubled.rushYds > base.otherRecYds + base.rushYds - 1500, "the rest of the offense isn't shut down too")
    }

    @Test
    fun chippingTheirBestRusherCutsHisSacks() {
        val base = measure(150, emptySet(), emptySet(), home = "northwestern", away = "ohio-state")
        val chipped = measure(150, setOf(MatchupAdjustment.DOUBLE_TOP_RUSHER), emptySet(), home = "northwestern", away = "ohio-state")
        println("top rusher sacks ${base.sacksByTop} -> ${chipped.sacksByTop}, team sacks ${base.sacks} -> ${chipped.sacks}")
        assertTrue(chipped.sacksByTop < base.sacksByTop, "their best rusher gets home less (${base.sacksByTop} -> ${chipped.sacksByTop})")
        // Sacks are rare enough that even 150 games swing the team total by about 5% from luck alone.
        assertTrue(chipped.sacks <= base.sacks * 1.1, "and the line gives up no more sacks overall (${base.sacks} -> ${chipped.sacks})")
    }

    @Test
    fun spyingTheQuarterbackCutsScrambles() {
        val base = measure(40, emptySet(), emptySet())
        val spied = measure(40, emptySet(), setOf(MatchupAdjustment.SPY_QB))
        println("scramble yds ${base.qbScrambleYds} -> ${spied.qbScrambleYds}")
        assertTrue(spied.qbScrambleYds < base.qbScrambleYds, "scrambles go for less against a spy")
    }

    @Test
    fun staffPickOnlyAgainstPlayersWorthIt() {
        val s = setup("ohio-state", "northwestern", 3, emptySet(), emptySet())
        val star = MatchupAdjustment.topReceiver(s.home)!!
        val vsStar = MatchupAdjustment.staffPicks(s.away, s.home, Side.DEFENSE)
        if (star.overall >= 84) assertTrue(vsStar.any { it == MatchupAdjustment.SHADOW_TOP_RECEIVER || it == MatchupAdjustment.DOUBLE_TOP_RECEIVER })
        for (side in listOf(Side.OFFENSE, Side.DEFENSE)) {
            val picks = MatchupAdjustment.staffPicks(s.home, s.away, side)
            assertTrue(picks.size <= MatchupAdjustment.MAX_PER_SIDE && picks.all { it.side == side })
        }
        // A null choice means the staff decides at kickoff.
        val auto = Exhibition.setup(pack, ExhibitionConfig("ohio-state", "northwestern", Venue.HOME, callsOffense = false, callsDefense = false, seed = 3))
        val g = GameSim(auto)
        assertEquals(
            MatchupAdjustment.staffPicks(auto.away, auto.home, Side.OFFENSE) + MatchupAdjustment.staffPicks(auto.away, auto.home, Side.DEFENSE),
            g.team(com.pocketcoach.engine.sim.TeamSide.AWAY).liveMatchups,
        )
    }

    @Test
    fun weeklyPicksReachTheGameAndHalftimeChangesReplay() {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "texas", Role.DC, Difficulty.NORMAL, 7)
        while (c.userGameThisWeek() == null) SeasonEngine.endWeek(c)
        val (me, opp) = WeekPlanner.matchupTeams(c)!!
        val staff = WeekPlanner.staffMatchups(c, me, opp)
        assertTrue(staff.all { it.side == Side.DEFENSE }, "a DC's staff picks are for the defense only")
        // Choose: spy on, everything else as the staff had it. Offense matchups can't be set by a DC.
        WeekPlanner.toggleMatchup(c, MatchupAdjustment.FEED_TOP_RECEIVER, staff)
        assertFalse(c.prep.matchupsSet)
        if (MatchupAdjustment.SPY_QB in staff) WeekPlanner.toggleMatchup(c, MatchupAdjustment.SPY_QB, staff)
        WeekPlanner.toggleMatchup(c, MatchupAdjustment.SPY_QB, staff)
        assertTrue(c.prep.matchupsSet && MatchupAdjustment.SPY_QB in c.prep.matchups)
        // The choice survives a save.
        val back = SaveCodec.decode(SaveCodec.encode(c))
        assertEquals(c.prep.matchups, back.prep.matchups)

        SeasonEngine.prepareForGame(c)
        val setup = SeasonEngine.gameSetup(c, PlayMode.FULL, false, true)
        val sim = GameSim(setup)
        assertTrue(MatchupAdjustment.SPY_QB in sim.team(setup.userSide).liveMatchups)
        // Play to halftime, switch to doubling their best receiver, finish, and replay from the inputs.
        var n = 0
        while (!sim.atHalftime && !sim.isOver && n < 400) {
            when (sim.pending()) {
                is Pending.DefenseCall -> sim.submitDefense(listOf("c3_sky", "c1_press", "c2_zone")[n % 3], 8)
                else -> sim.simNext(false)
            }
            n++
        }
        assertTrue(sim.atHalftime)
        sim.halftimeChanges(false, true, emptySet(), setOf(MatchupAdjustment.DOUBLE_TOP_RECEIVER))
        assertEquals(setOf(MatchupAdjustment.DOUBLE_TOP_RECEIVER), sim.team(setup.userSide).liveMatchups)
        repeat(60) { i ->
            if (sim.isOver) return@repeat
            when (sim.pending()) {
                is Pending.DefenseCall -> sim.submitDefense(listOf("c3_sky", "c1_press", "c2_zone")[i % 3], 8)
                else -> sim.simNext(false)
            }
        }
        val again = GameSim.replay(SeasonEngine.gameSetup(c, PlayMode.FULL, false, true), sim.actions)
        assertEquals(sim.homeScore to sim.awayScore, again.homeScore to again.awayScore)
        assertEquals(sim.plays.size, again.plays.size)
        assertEquals(setOf(MatchupAdjustment.DOUBLE_TOP_RECEIVER), again.team(setup.userSide).liveMatchups)
    }

    @Test
    fun oldHalftimeInputKeepsTheMatchups() {
        val s = setup("texas", "oklahoma", 5, setOf(MatchupAdjustment.SPY_QB), emptySet())
        val g = GameSim.replay(s, listOf(GameAction(GameAction.HALF, "POUND_THE_RUN", flag = false, n = 0)))
        assertEquals(setOf(MatchupAdjustment.SPY_QB), g.team(com.pocketcoach.engine.sim.TeamSide.HOME).liveMatchups)
    }

    @Test
    fun saveFromBeforeMatchupsLoadsWithTheStaffDeciding() {
        val text = javaClass.classLoader!!.getResource("saves/v12-before-roster-ageing.json")!!.readText()
        val c = SaveCodec.decode(text)
        assertFalse(c.prep.matchupsSet)
        assertTrue(c.prep.matchups.isEmpty())
    }
}
