package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Side
import com.pocketcoach.engine.sim.*
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Regression tests for the final QA pass on the game sim (icing, kick clock and spots, two-minute timeout, stray inputs). */
class QaFinalSimRegressionTest {
    private val pack = DataPackLoader.load()
    private val teams = pack.teams
    private val offIds = Playbook.offense.map { it.id }
    private val defIds = Playbook.defense.map { it.id }

    private fun setup(i: Int, side: TeamSide = TeamSide.HOME, off: Boolean = true, def: Boolean = true, hc: Boolean = true,
                      mode: PlayMode = PlayMode.FULL, start: GameStart? = null, injuries: Boolean = false): GameSetup {
        val r = Random(i * 31L + 5)
        val h = teams[r.nextInt(teams.size)]; var a = teams[r.nextInt(teams.size)]
        if (a.id == h.id) a = teams[(teams.indexOf(a) + 1) % teams.size]
        return GameSetup(TeamFactory.aiTeam(h, 1L, 2026, idBase = 100_000), TeamFactory.aiTeam(a, 1L, 2026, idBase = 200_000),
            side, off, def, hc, mode, 9000L + i, injuries = injuries, recordAnims = false, start = start)
    }

    private fun fp(g: GameSim) = "${g.homeScore}-${g.awayScore} q${g.quarter} c${g.clock} d${g.down}&${g.distance}@${g.ballOn} ${g.possession} " +
        "to${g.homeTimeouts}/${g.timeouts(TeamSide.AWAY)}|" + g.plays.joinToString("|") { "${it.period}${it.clock}:${it.text}" }

    /** Answer whatever the game asks, at random. [onIce] runs right after the icing card is answered. */
    private fun respond(g: GameSim, r: Random, onIce: (Int) -> Unit = {}) {
        when (g.pending()) {
            is Pending.OffenseCall -> g.submitOffense(offIds.random(r), r.nextBoolean(), Tempo.entries.random(r), r.nextInt(20))
            is Pending.DefenseCall -> g.submitDefense(defIds.random(r), r.nextInt(20))
            is Pending.FourthDown -> g.decideFourth(FourthDownChoice.entries.random(r))
            is Pending.Pat -> g.decidePat(PatChoice.entries.random(r))
            is Pending.Kickoff -> g.decideKickoff(KickoffChoice.entries.random(r))
            is Pending.PuntReturn -> g.decideReturn(ReturnCall.forPunt.random(r))
            is Pending.KickReturn -> g.decideReturn(ReturnCall.forKickoff.random(r))
            is Pending.IceKicker -> { val before = g.plays.size; g.decideIce(r.nextInt(4) != 0); onIce(before) }
            Pending.Auto -> g.simNext(false)
            Pending.Over -> {}
        }
    }

    @Test
    fun anAcceptedIcingIsAlwaysFollowedByTheKickAndNeverLeaksToTheNextOne() {
        var asked = 0
        for (i in 0 until 160) {
            val r = Random(i * 13L + 3)
            // End of either half, the computer driving in field goal range: the icing card comes on 1st to 3rd down too.
            val q = if (i % 2 == 0) 2 else 4
            val g = GameSim(setup(i, TeamSide.HOME, off = false, def = true, hc = true,
                start = GameStart(q, 15 + r.nextInt(30), 20, 20, TeamSide.AWAY, 62 + r.nextInt(25), down = 1 + r.nextInt(3),
                    distance = 1 + r.nextInt(9), clockRunning = r.nextBoolean())))
            var steps = 0
            while (!g.isOver && steps++ < 3000) {
                respond(g, r) { before ->
                    asked++
                    assertTrue(g.plays.drop(before).any { it.kind == PlayKind.FIELD_GOAL } || g.isOver || g.clock == 0,
                        "game $i: the icing card was answered but no kick followed: ${g.plays.drop(before).map { it.text }}")
                }
            }
            // Every kick that says it was iced comes right after a timeout.
            for (f in g.plays.filter { it.kind == PlayKind.FIELD_GOAL && "to ice the kicker" in it.text }) {
                assertEquals(PlayKind.TIMEOUT, g.plays.getOrNull(f.index - 1)?.kind, "game $i: iced kick without a timeout: ${f.text}")
            }
            assertEquals(fp(g), fp(GameSim.replay(g.setup, g.actions.toList())), "game $i replays the same")
        }
        assertTrue(asked > 10, "the icing card came up ($asked)")
    }

    @Test
    fun freeKicksLeaveTheClockStoppedAndMissedFieldGoalsGoBackToTheLine() {
        var kickoffs = 0; var misses = 0
        for (i in 0 until 40) {
            val g = GameSim(setup(i, mode = PlayMode.QUICK_SIM))
            var steps = 0
            while (!g.isOver && steps++ < 4000) {
                val before = g.ballOn; val q = g.quarter; val ot = g.overtime
                val n = g.plays.size
                g.pending(); g.simNext(false)
                val last = g.plays.lastOrNull() ?: continue
                if (g.isOver || g.quarter != q || g.overtime != ot) continue
                if (g.plays.drop(n).any { it.kind == PlayKind.KICKOFF } && last.kind == PlayKind.KICKOFF && g.atScrimmage) {
                    kickoffs++
                    assertFalse(g.clockRunning, "game $i: the clock starts on the snap after a kickoff: ${last.text}")
                }
                if (last.kind == PlayKind.FIELD_GOAL && "NO GOOD" in last.text && ot == 0 && g.atScrimmage) {
                    misses++
                    assertEquals((100 - before).coerceIn(20, 99), g.ballOn, "game $i: missed kick from the ${before}: ${last.text}")
                }
            }
        }
        assertTrue(kickoffs > 100 && misses > 5, "kickoffs=$kickoffs misses=$misses")
    }

    @Test
    fun everyRegulationHalfHasExactlyOneTwoMinuteTimeout() {
        for (i in 0 until 60) {
            val g = GameSim(setup(i, mode = PlayMode.QUICK_SIM))
            g.simToEnd()
            if (g.overtime > 0) continue
            for (period in listOf(2, 4)) {
                val n = g.plays.count { it.period == "Q$period" && "Two-minute timeout" in it.text }
                assertEquals(1, n, "game $i quarter $period: ${g.plays.filter { it.period == "Q$period" && it.clock in 100..140 }.map { "${it.clock}:${it.text}" }}")
            }
        }
    }

    @Test
    fun aHardCountSetForTheTwoPointTryIsUsedUpThere() {
        var checked = 0
        for (i in 0 until 20) {
            val g = GameSim(setup(i, start = GameStart(3, 400, 20, 14, TeamSide.HOME, 97, pat = true)))
            if (g.pending() !is Pending.Pat) continue
            g.decidePat(PatChoice.TWO)
            if (g.pending() !is Pending.OffenseCall) continue
            g.setHardCount(true)
            g.submitOffense("inside_zone", false, Tempo.NORMAL, 5)
            assertFalse(g.hardCountNext, "game $i: the hard count carried past the try")
            checked++
        }
        assertTrue(checked > 10)
    }

    @Test
    fun strayInputsAfterTheGameOrOutsideHalftimeRecordNothing() {
        val g = GameSim(setup(1, mode = PlayMode.QUICK_SIM))
        g.simToEnd()
        assertTrue(g.isOver)
        val n = g.actions.size
        g.setSilentCount(true); g.setHardCount(true)
        assertFalse(g.callTimeout(g.userSide))
        g.halftimeChanges(true, true, emptySet(), null, HalftimeChoices(HalftimeSpeech.entries.last(), null, OffStyle.entries.first(), DefStyle.entries.first()))
        assertEquals(n, g.actions.size)

        // Halftime changes count once, and only at halftime.
        val h = GameSim(setup(2, start = GameStart(2, 20, 7, 7, TeamSide.AWAY, 30)))
        h.halftimeChanges(true, true, emptySet())
        assertTrue(h.actions.none { it.kind == GameAction.HALF })
        val r = Random(2)
        var steps = 0
        while (!h.atHalftime && !h.isOver && steps++ < 500) respond(h, r)
        assertTrue(h.atHalftime)
        val choices = HalftimeChoices(HalftimeSpeech.entries.last(), null, OffStyle.entries.first(), DefStyle.entries.first())
        h.halftimeChanges(true, true, emptySet(), null, choices)
        val speech = h.userSpeech
        h.halftimeChanges(true, true, emptySet(), null, choices)
        assertEquals(1, h.actions.count { it.kind == GameAction.HALF })
        assertTrue(speech === h.userSpeech)

        // A coordinator can't call timeouts: the computer head coach owns them.
        val c = GameSim(setup(3, off = true, def = true, hc = false))
        c.pending()
        val before = c.actions.size
        assertFalse(c.callTimeout(c.userSide))
        assertEquals(before, c.actions.size)
        assertEquals(3, c.timeouts(c.userSide))
    }

    @Test
    fun changingModeWithoutAskingFirstStillReplaysTheSame() {
        for (i in 0 until 12) {
            val g = GameSim(setup(i, side = TeamSide.entries[i % 2], hc = i % 3 != 0))
            val r = Random(i + 50L)
            var steps = 0
            while (!g.isOver && steps++ < 4000) {
                if (r.nextInt(25) == 0) g.changeMode(if (r.nextBoolean()) PlayMode.FULL else PlayMode.KEY_MOMENTS)
                if (g.atHalftime && r.nextBoolean()) g.halftimeChanges(true, true, emptySet())
                respond(g, r)
                if (steps % 150 == 0) assertEquals(fp(g), fp(GameSim.replay(g.setup, g.actions.toList())), "game $i step $steps")
            }
            assertEquals(fp(g), fp(GameSim.replay(g.setup, g.actions.toList())), "game $i")
        }
    }

    @Test
    fun whatIfGamesKeepTheHalftimeMatchups() {
        val g = GameSim(setup(4, start = GameStart(2, 20, 7, 7, TeamSide.AWAY, 30)))
        val r = Random(4)
        var steps = 0
        while (!g.atHalftime && !g.isOver && steps++ < 500) respond(g, r)
        assertTrue(g.atHalftime)
        val picks = MatchupAdjustment.entries.filter { it.side == Side.DEFENSE }.take(1).toSet() +
            MatchupAdjustment.entries.filter { it.side == Side.OFFENSE }.take(1).toSet()
        g.halftimeChanges(true, true, emptySet(), picks)
        val me = g.team(g.userSide)
        assertEquals(MatchupAdjustment.capped(picks), me.liveMatchups)
        val copy = GameSim(g.setup.copy(home = g.setup.home.copyForSim(), away = g.setup.away.copyForSim(), seed = 1, start = GameStart(3, 900, 7, 7, TeamSide.HOME, 25)))
        assertEquals(me.liveMatchups, copy.team(g.userSide).liveMatchups)
        // The live game is untouched.
        assertEquals(MatchupAdjustment.capped(picks), me.liveMatchups)
    }

    private fun statKey(s: StatLine) = listOf(s.passAtt, s.passComp, s.passYds, s.passTd, s.ints, s.rushAtt, s.rushYds, s.rushTd,
        s.rec, s.recYds, s.recTd, s.tackles, s.sacks, s.defInts).joinToString(",")

    @Test
    fun aPlayerRuledOutNeverRecordsAnotherStat() {
        val n = (System.getenv("QA_INJURY_GAMES") ?: "60").toInt()
        var outs = 0
        for (i in 0 until n) {
            val g = GameSim(setup(i, mode = PlayMode.QUICK_SIM, injuries = true))
            val frozen = mutableMapOf<Int, String>()
            var steps = 0
            while (!g.isOver && steps++ < 4000) {
                g.pending(); g.simNext(false)
                for ((id, key) in frozen) {
                    val now = g.playerStats[id]?.let(::statKey) ?: ""
                    assertEquals(key, now, "game $i: player $id was ruled out but recorded a stat: ${g.plays.takeLast(2).map { it.text }}")
                }
                for (inj in g.injuries) {
                    if (inj.settled && !inj.comesBack && !inj.returned && inj.playerId !in frozen) {
                        frozen[inj.playerId] = g.playerStats[inj.playerId]?.let(::statKey) ?: ""
                        outs++
                    }
                }
            }
        }
        assertTrue(outs > 0)
    }
}
