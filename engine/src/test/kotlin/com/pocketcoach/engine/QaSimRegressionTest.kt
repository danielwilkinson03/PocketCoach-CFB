package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.exhibition.CallGrader
import com.pocketcoach.engine.exhibition.Exhibition
import com.pocketcoach.engine.exhibition.ExhibitionConfig
import com.pocketcoach.engine.exhibition.Venue
import com.pocketcoach.engine.sim.CustomDefense
import com.pocketcoach.engine.sim.CustomOffense
import com.pocketcoach.engine.sim.CustomPlaybook
import com.pocketcoach.engine.sim.CustomPlays
import com.pocketcoach.engine.sim.DefJob
import com.pocketcoach.engine.sim.DefLook
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.Formation
import com.pocketcoach.engine.sim.GameEvent
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.GameStart
import com.pocketcoach.engine.sim.KickoffChoice
import com.pocketcoach.engine.sim.OffenseCall
import com.pocketcoach.engine.sim.PatChoice
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayContext
import com.pocketcoach.engine.sim.PlayKind
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.PlayResolver
import com.pocketcoach.engine.sim.PlayType
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.Pt
import com.pocketcoach.engine.sim.Slots
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import com.pocketcoach.engine.sim.Tempo
import com.pocketcoach.engine.sim.TrickPlay
import com.pocketcoach.engine.sim.formationSpots
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Regression tests for the game-day bugs found in QA (see the commit history for each fix). */
class QaSimRegressionTest {
    private val pack = DataPackLoader.load()
    private val texas = pack.teams.first { it.id == "texas" }
    private val oregon = pack.teams.first { it.id == "oregon" }

    private fun setup(
        userSide: TeamSide, off: Boolean, def: Boolean, hc: Boolean, seed: Long, start: GameStart? = null,
        mode: PlayMode = PlayMode.FULL, book: CustomPlaybook = CustomPlaybook(), recordAnims: Boolean = true,
    ) = GameSetup(
        TeamFactory.aiTeam(texas, 1L, 2026, idBase = 100_000), TeamFactory.aiTeam(oregon, 1L, 2026, idBase = 200_000),
        userSide, off, def, hc, mode, seed, start = start, scouting = true, customPlays = book, recordAnims = recordAnims,
    )

    private fun fingerprint(g: GameSim) = "${g.homeScore}-${g.awayScore}|" + g.plays.joinToString("|") { "${it.period}${it.clock}:${it.text}" }

    /** Drive a game the way the screen does, with fixed simple calls. */
    private fun play(g: GameSim, r: Random, maxSteps: Int = 3000, onCall: (GameSim) -> Unit = {}) {
        var steps = 0
        while (!g.isOver && steps++ < maxSteps) {
            when (g.pending()) {
                is Pending.OffenseCall -> { onCall(g); g.submitOffense(listOf("mesh", "four_verts", "slants", "inside_zone", "power_o").random(r), r.nextBoolean(), Tempo.NORMAL, 8) }
                is Pending.DefenseCall -> { onCall(g); g.submitDefense(listOf("c3_sky", "c1_press", "c2_zone", "c0_blitz").random(r), 8) }
                is Pending.FourthDown -> g.decideFourth(if (g.fgDistance() <= 45) FourthDownChoice.FIELD_GOAL else FourthDownChoice.PUNT)
                is Pending.Pat -> g.decidePat(if (r.nextInt(4) == 0) PatChoice.TWO else PatChoice.KICK)
                is Pending.Kickoff -> g.decideKickoff(KickoffChoice.DEEP)
                else -> g.simNext(false)
            }
        }
    }

    // 1. The call grader must never touch the live game.
    @Test
    fun gradingNeverChangesTheLiveGameOrItsReplay() {
        for (seed in 100L until 106L) {
            val st = GameStart(4, 360, 31, 14, TeamSide.AWAY, 25)
            val live = GameSim(setup(TeamSide.AWAY, true, true, true, seed, st))
            play(live, Random(seed)) { g ->
                if (!CallGrader.canGrade(g)) return@play
                if (g.userOnOffense) CallGrader.gradeOffense(g, CallGrader.snapshot(g), "mesh", false, Tempo.NORMAL, sims = 3)
                else CallGrader.gradeDefense(g, CallGrader.snapshot(g), "c3_sky", sims = 3)
            }
            val again = GameSim.replay(setup(TeamSide.AWAY, true, true, true, seed, st), live.actions.toList())
            assertEquals(fingerprint(live), fingerprint(again), "seed $seed: grading changed the live game")
        }
        // A live blowout: starters are resting, and grading leaves them resting.
        val s = setup(TeamSide.AWAY, true, true, true, 77, GameStart(4, 300, 45, 14, TeamSide.AWAY, 25))
        val g = GameSim(s)
        g.pending()
        assertTrue(s.home.resting && s.away.resting)
        CallGrader.gradeOffense(g, CallGrader.snapshot(g), "mesh", false, Tempo.NORMAL, sims = 2)
        assertTrue(s.home.resting && s.away.resting, "the grader's what-if games reset the live teams")
    }

    // 4. Inputs the game isn't waiting for do nothing and aren't recorded.
    @Test
    fun strayInputsAreIgnored() {
        val g = GameSim(setup(TeamSide.AWAY, true, true, true, 1))
        g.pending()
        assertTrue(g.submitOffense("inside_zone", false, Tempo.NORMAL, 5).ignored, "offense call during the opening kickoff")
        assertTrue(g.actions.isEmpty())
        g.simNext(false)
        assertTrue(g.pending() is Pending.OffenseCall)
        g.submitOffense("mesh", false, Tempo.NORMAL, 5)
        val plays = g.plays.size
        assertTrue(g.submitOffense("mesh", false, Tempo.NORMAL, 5).ignored, "double tap")
        assertTrue(g.submitDefense("c3_sky", 5).ignored, "defense call while on offense")
        assertTrue(g.decidePat(PatChoice.KICK).ignored, "PAT mid-drive")
        assertTrue(g.delayOfGame().ignored && g.expireClock().ignored, "clock inputs with no call pending")
        assertEquals(null, g.decideFourth(FourthDownChoice.FIELD_GOAL), "4th-down call on an early down")
        assertEquals(plays, g.plays.size)
        assertEquals(2, g.actions.size)
        GameSim.replay(setup(TeamSide.AWAY, true, true, true, 1), g.actions.toList())

        val done = GameSim(setup(TeamSide.AWAY, true, true, true, 3))
        done.simToEnd()
        val score = done.homeScore to done.awayScore
        val n = done.actions.size
        listOf(done.submitOffense("mesh", false, Tempo.NORMAL, 5), done.decidePat(PatChoice.KICK), done.delayOfGame(), done.expireClock())
            .forEach { assertTrue(it.ignored) }
        assertEquals(score, done.homeScore to done.awayScore)
        assertEquals(n, done.actions.size)
        // Delays only count when the play clock was running on a call, and stop at half the distance.
        val d = GameSim(setup(TeamSide.AWAY, true, true, true, 4, GameStart(2, 500, 7, 7, TeamSide.AWAY, 4)))
        d.pending(); d.delayOfGame()
        assertTrue(d.delayOfGame().ignored)
        d.pending(); d.delayOfGame()
        assertEquals(1, d.ballOn)
    }

    // 2 and 3. Drawn plays that can't work are caught by the editor, and the resolver never crashes on them.
    @Test
    fun brokenCustomPlaysAreCaughtAndNeverCrash() {
        val allRush = CustomDefense("cd_1", "All rush", CustomPlays.defenseKeys.associateWith { DefJob.RUSH })
        assertTrue(CustomPlays.problems(allRush).isNotEmpty())
        assertTrue(CustomPlays.problems(CustomPlays.fromPlaybook("cd_2", "Copy", Playbook.def("c0_blitz"))).isEmpty())
        val spots = formationSpots(Formation.SHOTGUN).mapValues { it.value.at }
        val tricks = listOf(
            CustomOffense("cp_1", "WR pass", Formation.SHOTGUN, spots, mapOf(Slots.X to listOf(Pt(0f, 0f), Pt(0f, 10f))), trick = TrickPlay.WR_PASS),
            CustomOffense("cp_2", "HB pass", Formation.SHOTGUN, spots, mapOf(Slots.RB to listOf(Pt(0f, 0f), Pt(5f, 3f))), trick = TrickPlay.HB_PASS),
            CustomOffense("cp_3", "Philly", Formation.SHOTGUN, spots, mapOf(Slots.TE to listOf(Pt(0f, 0f), Pt(0f, 10f))), trick = TrickPlay.PHILLY_SPECIAL),
        )
        for (t in tricks) assertTrue(CustomPlays.problems(t).isNotEmpty(), t.name)
        val ok = CustomOffense("cp_4", "Philly ok", Formation.SHOTGUN, spots, mapOf(Slots.TE to listOf(Pt(0f, 0f), Pt(0f, 10f)), Slots.QB to listOf(Pt(0f, 0f), Pt(5f, 6f))), trick = TrickPlay.PHILLY_SPECIAL)
        assertTrue(CustomPlays.problems(ok).isEmpty())
        val s = setup(TeamSide.AWAY, true, true, true, 1)
        val rushAll = CustomPlays.toDefPlay(allRush)
        val offenses = tricks.map { CustomPlays.toOffPlay(it) } + Playbook.offense.filter { it.isPass }
        for ((i, o) in offenses.withIndex()) for (rep in 0 until 4) {
            val res = PlayResolver(Random(i * 31L + rep))
            for (d in listOf(rushAll, Playbook.def("c3_sky"))) {
                val ctx = PlayContext(s.away, s.home, OffenseCall(o, rep % 2 == 0), d, 30, 1, 10, 0.2)
                val r = res.resolve(ctx, DefLook.of(d.category, emptySet()))
                assertTrue(r.yards in -30..70, "${o.id} vs ${d.id}: ${r.text}")
            }
        }
    }

    // 5. Computer timeouts while the user calls the snap.
    @Test
    fun computerCoachesUseTimeoutsOnUserCalledSnaps() {
        var opp = 0; var ownHc = 0
        for (seed in 0 until 8L) {
            // User leads by 4 and milks the clock: the trailing opponent stops it.
            val g = GameSim(setup(TeamSide.HOME, true, true, true, seed, GameStart(4, 150, 24, 20, TeamSide.HOME, 30, clockRunning = true)))
            var steps = 0
            while (!g.isOver && steps++ < 100 && g.possession == TeamSide.HOME) {
                when (g.pending()) {
                    is Pending.OffenseCall -> g.submitOffense("inside_zone", false, Tempo.MILK, 40)
                    is Pending.FourthDown -> g.decideFourth(FourthDownChoice.PUNT)
                    else -> g.simNext(false)
                }
            }
            opp += 3 - g.awayTimeouts
            // User is the OC, trailing late with the clock running: his computer head coach stops it.
            val h = GameSim(setup(TeamSide.HOME, true, false, false, seed, GameStart(4, 50, 20, 24, TeamSide.HOME, 50, clockRunning = true)))
            steps = 0
            while (!h.isOver && steps++ < 100 && h.possession == TeamSide.HOME) {
                when (h.pending()) {
                    is Pending.OffenseCall -> h.submitOffense("inside_zone", false, Tempo.HURRY, 2)
                    is Pending.FourthDown -> h.decideFourth(FourthDownChoice.GO)
                    else -> h.simNext(false)
                }
            }
            ownHc += 3 - h.homeTimeouts
        }
        assertTrue(opp >= 8, "opponent timeouts on user snaps: $opp in 8 games")
        assertTrue(ownHc >= 8, "head coach timeouts for the user's offense: $ownHc in 8 games")
    }

    private fun quick(seed: Long, st: GameStart): GameSim = GameSim(
        GameSetup(TeamFactory.aiTeam(texas, 1L, 2026, idBase = 100_000), TeamFactory.aiTeam(oregon, 1L, 2026, idBase = 200_000),
            TeamSide.AWAY, false, false, false, PlayMode.QUICK_SIM, seed, start = st),
    )

    // 6. Last-play field goals before 4th down.
    @Test
    fun computerKicksTheLastPlayFieldGoal() {
        for (seed in 0 until 12L) {
            val g = quick(seed, GameStart(4, 3, 20, 22, TeamSide.HOME, 85, 1, 10, 0, 0))
            g.simToEnd()
            assertTrue(g.plays.first().kind == PlayKind.FIELD_GOAL, "down 2 at the 15 with 0:03: ${g.plays.first().text}")
            val h = quick(seed, GameStart(2, 4, 7, 7, TeamSide.HOME, 80, 2, 6, 0, 0))
            h.simNext(false)
            assertTrue(h.plays.first().kind == PlayKind.FIELD_GOAL)
            // Clock running with a timeout left: timeout, then the kick.
            val t = quick(seed, GameStart(4, 15, 20, 22, TeamSide.HOME, 80, 1, 10, 1, 0, clockRunning = true))
            t.simNext(false)
            assertEquals(listOf(PlayKind.TIMEOUT, PlayKind.FIELD_GOAL), t.plays.take(2).map { it.kind })
        }
    }

    // 7. Onside kicks only when the clock and timeouts leave no other way.
    @Test
    fun onsideKicksOnlyWhenNeeded() {
        var early = 0; var late = 0
        for (seed in 0 until 40L) {
            // Home scores from the 1 to cut it to 3 (or tie) with 5:30 left and 3 timeouts.
            val g = quick(seed, GameStart(4, 330, 14, 24, TeamSide.HOME, 99, 1, 1, 3, 3))
            var steps = 0
            while (!g.isOver && steps++ < 30 && g.plays.none { it.kind == PlayKind.KICKOFF }) g.simNext(false)
            // Only count it if real time is still left (a stalled drive that scores at 0:40 should go onside).
            if (g.clock > 180 && g.plays.lastOrNull { it.kind == PlayKind.KICKOFF }?.text?.contains("nside", true) == true) early++
            // Down 7 with 1:20 left: always onside.
            val h = quick(seed, GameStart(4, 85, 10, 24, TeamSide.HOME, 99, 1, 1, 3, 3))
            steps = 0
            while (!h.isOver && steps++ < 30 && h.plays.none { it.kind == PlayKind.KICKOFF }) h.simNext(false)
            val k = h.plays.lastOrNull { it.kind == PlayKind.KICKOFF }
            if (h.homeScore == 17 && k?.text?.contains("nside", true) == true) late++
            else if (h.homeScore != 17) late++ // missed PAT or failed try: still trailing, not counted
        }
        assertTrue(early <= 2, "onside with 5:30 left down 3: $early of 40")
        assertEquals(40, late)
    }

    // 8 and 18. An end-zone interception is a touchback, and the text always matches where the ball ends up.
    @Test
    fun endZoneInterceptionsAreTouchbacksAndTextMatchesResult() {
        var picks = 0; var touchbacks = 0
        for (seed in 0 until 1000L) {
            val g = GameSim(setup(TeamSide.AWAY, true, true, true, seed, GameStart(2, 500, 7, 7, TeamSide.AWAY, 88)))
            g.pending()
            val o = g.submitOffense(if (seed % 2 == 0L) "fades" else "four_verts", false, Tempo.NORMAL, 3)
            val p = g.plays.last()
            if (p.type != PlayType.INTERCEPTION) continue
            picks++
            val td = GameEvent.TOUCHDOWN in o.events
            assertEquals(p.text.contains("TOUCHDOWN"), td, p.text)
            // Caught in the end zone (the throw's yards are capped at the goal line): a touchback unless he brings it out past the 20.
            if (!td && p.yards == 12) assertTrue(g.ballOn >= GameSim.TOUCHBACK_SPOT, "end-zone pick, defense starts at its own ${g.ballOn}: ${p.text}")
            if (p.text.contains("ouchback")) { touchbacks++; assertEquals(GameSim.TOUCHBACK_SPOT, g.ballOn) }
        }
        assertTrue(picks >= 10 && touchbacks >= 1, "picks $picks touchbacks $touchbacks")
    }

    // 9 and 10. Player lines add up to the team box score, and sacks look like real college football.
    @Test
    fun boxScoresAddUpAndSacksAreRealistic() {
        var dropbacks = 0; var sacks = 0; var maxPlayer = 0; var maxTeam = 0; var games = 0
        val ids = listOf("ohio-state", "georgia", "kent-state", "lsu", "army", "umass", "alabama", "wyoming").filter { id -> pack.teams.any { it.id == id } }
        for (i in 0 until 60) {
            val r = Random(500L + i)
            val h = ids.random(r); var a = ids.random(r); if (a == h) a = ids[(ids.indexOf(h) + 1) % ids.size]
            val user = i % 3 == 0
            val g = GameSim(GameSetup(
                TeamFactory.aiTeam(pack.teams.first { it.id == h }, 1L, 2026, idBase = 100_000), TeamFactory.aiTeam(pack.teams.first { it.id == a }, 1L, 2026, idBase = 200_000),
                TeamSide.HOME, user, user, user, if (user) PlayMode.FULL else PlayMode.QUICK_SIM, 31L * i + 7,
            ))
            if (user) {
                var steps = 0
                while (!g.isOver && steps++ < 3000) {
                    when (g.pending()) {
                        is Pending.OffenseCall -> g.submitOffense(Playbook.offense.random(r).id, r.nextBoolean(), Tempo.NORMAL, 10)
                        is Pending.DefenseCall -> g.submitDefense(Playbook.defense.random(r).id, 10)
                        // Plenty of fakes, so their box score lines are checked too.
                        is Pending.FourthDown -> g.decideFourth(FourthDownChoice.entries.random(r))
                        is Pending.Pat -> g.decidePat(PatChoice.KICK)
                        is Pending.Kickoff -> g.decideKickoff(KickoffChoice.DEEP)
                        else -> g.simNext(false)
                    }
                }
            } else g.simToEnd()
            games++
            for (s in TeamSide.entries) {
                val st = g.stats(s)
                val mine = g.team(s).players.map { it.id }.toSet()
                val theirs = g.team(s.other()).players.map { it.id }.toSet()
                val pl = g.playerStats.filterKeys { it in mine }.values
                val opp = g.playerStats.filterKeys { it in theirs }.values
                val tag = "game $i $s"
                assertEquals(st.passAtt, pl.sumOf { it.passAtt }, "$tag pass attempts")
                assertEquals(st.passComp, pl.sumOf { it.passComp }, "$tag completions")
                assertEquals(st.passComp, pl.sumOf { it.rec }, "$tag receptions")
                assertEquals(st.rushAtt, pl.sumOf { it.rushAtt }, "$tag rush attempts")
                assertEquals(st.rushYds, pl.sumOf { it.rushYds }, "$tag rush yards")
                assertEquals(pl.sumOf { it.passYds }, pl.sumOf { it.recYds }, "$tag receiving yards")
                assertEquals(g.stats(s.other()).sacks, opp.sumOf { it.sacks }, "$tag sacks")
                assertEquals(pl.sumOf { it.ints }, opp.sumOf { it.defInts }, "$tag interceptions")
                if (!user) { dropbacks += st.passAtt; sacks += g.stats(s.other()).sacks; maxTeam = maxOf(maxTeam, st.sacks) }
            }
            if (!user) maxPlayer = maxOf(maxPlayer, g.playerStats.values.maxOf { it.sacks })
        }
        val rate = sacks.toDouble() / (dropbacks + sacks)
        println("sack rate ${"%.1f".format(rate * 100)}% of dropbacks, most by a team $maxTeam, by a player $maxPlayer")
        assertTrue(rate in 0.035..0.08, "sack rate $rate")
        assertTrue(maxPlayer <= 6, "one player had $maxPlayer sacks in a game")
        assertTrue(maxTeam <= 11, "one team had $maxTeam sacks in a game")
    }

    // 11. The user calls two-point tries, and a defensive foul replays the try.
    @Test
    fun userCallsTwoPointTries() {
        var asked = 0; var shootouts = 0
        for (seed in 0 until 40L) {
            val st = GameStart(4, 0, 24, 24, TeamSide.AWAY, 75, overtime = true)
            val g = GameSim(setup(TeamSide.AWAY, true, true, true, seed, st))
            var steps = 0
            while (!g.isOver && steps++ < 600) {
                val p = g.pending()
                if (g.overtime >= 3 && (p is Pending.OffenseCall || p is Pending.DefenseCall)) asked++
                when (p) {
                    is Pending.OffenseCall -> g.submitOffense("slants", false, Tempo.NORMAL, 3)
                    is Pending.DefenseCall -> g.submitDefense("gl_62", 3)
                    is Pending.FourthDown -> g.decideFourth(FourthDownChoice.GO)
                    else -> g.simNext(false)
                }
            }
            assertTrue(g.isOver)
            if (g.overtime >= 3) shootouts++
            assertEquals(fingerprint(g), fingerprint(GameSim.replay(setup(TeamSide.AWAY, true, true, true, seed, st), g.actions.toList())))
            // A defensive foul never ends a try.
            for ((k, p) in g.plays.withIndex()) if (p.kind == PlayKind.PAT && p.text.contains("on the defense")) {
                assertEquals(PlayKind.PAT, g.plays[k + 1].kind)
            }
        }
        assertTrue(shootouts > 0 && asked >= shootouts, "asked $asked times in $shootouts shootouts")
        // Going for two in regulation: the head coach who calls the offense then calls the play.
        val g = (0 until 20L).asSequence().map { seed ->
            val t = GameSim(setup(TeamSide.AWAY, true, true, true, seed, GameStart(4, 200, 20, 14, TeamSide.AWAY, 99, 1, 1)))
            var steps = 0
            while (t.pending().let { it is Pending.OffenseCall || it is Pending.FourthDown } && steps++ < 8) {
                if (t.pending() is Pending.FourthDown) t.decideFourth(FourthDownChoice.GO) else t.submitOffense("qb_sneak", false, Tempo.NORMAL, 3)
            }
            t
        }.first { it.pending() is Pending.Pat }
        val before = g.awayScore
        g.decidePat(PatChoice.TWO)
        assertTrue(g.pending() is Pending.OffenseCall, "the user calls the two-point play")
        val o = g.submitOffense("slants", false, Tempo.NORMAL, 3)
        assertTrue(g.awayScore == before || g.awayScore == before + 2 || o.text.contains("again"), o.text)
    }

    // 12 and 17. Overtime: a new timeout every period, defensive touchdowns end it, safeties don't kick off.
    @Test
    fun overtimeRules() {
        for (seed in 0 until 60L) {
            val g = quick(seed, GameStart(4, 0, 24, 24, TeamSide.AWAY, 75, homeTimeouts = 0, awayTimeouts = 0, overtime = true))
            var ot = g.overtime
            var steps = 0
            while (!g.isOver && steps++ < 600) {
                g.simNext(false)
                if (g.overtime != ot && !g.isOver) {
                    assertEquals(1 to 1, g.homeTimeouts to g.awayTimeouts, "new overtime period")
                    ot = g.overtime
                }
            }
        }
        var defTds = 0; var safeties = 0
        for (seed in 0 until 1500L) {
            // Backed up at their own 1 in overtime: strip-sacks score for the defense, tackles in the end zone are safeties.
            val g = GameSim(setup(TeamSide.AWAY, true, true, true, seed, GameStart(4, 0, 24, 24, TeamSide.AWAY, 1, overtime = true)))
            g.pending()
            val o = g.submitOffense(if (seed % 2 == 0L) "four_verts" else "inside_zone", false, Tempo.NORMAL, 3)
            if (GameEvent.TOUCHDOWN in o.events && GameEvent.TURNOVER in o.events) {
                defTds++
                assertTrue(g.isOver, "a defensive touchdown ends overtime")
                assertEquals(30 to 24, g.homeScore to g.awayScore)
            }
            if (GameEvent.SAFETY in o.events) {
                safeties++
                assertFalse(g.isOver)
                assertTrue(g.atScrimmage, "overtime safety must not lead to a kickoff: ${g.situationText()}")
                assertEquals(TeamSide.HOME to 75, g.possession to g.ballOn)
                assertEquals(26 to 24, g.homeScore to g.awayScore)
            }
        }
        assertTrue(defTds > 0 && safeties > 0, "defensive TDs $defTds safeties $safeties")
    }

    // 13 and 15. Half the distance near the goal line; a missed kick from deep in your own end stays on the field.
    @Test
    fun penaltiesAndMissedKicksStayOnTheField() {
        var offside = 0
        for (seed in 0 until 400L) {
            val g = GameSim(setup(TeamSide.AWAY, true, true, true, seed, GameStart(2, 500, 7, 7, TeamSide.AWAY, 97, 1, 3)))
            g.pending()
            g.submitOffense("inside_zone", false, Tempo.NORMAL, 3)
            if (g.plays.last().text.startsWith("Offside")) { offside++; assertEquals(98, g.ballOn) }
        }
        assertTrue(offside > 0)
        val g = GameSim(setup(TeamSide.AWAY, true, true, true, 3, GameStart(2, 500, 7, 7, TeamSide.AWAY, 5, 4, 10)))
        assertTrue(g.pending() is Pending.FourthDown)
        g.decideFourth(FourthDownChoice.FIELD_GOAL)
        assertTrue(g.ballOn in 1..99, "ball at ${g.ballOn}")
    }

    // 14. Drawing a play never changes what happens next.
    @Test
    fun recordingAnimationsNeverChangesTheGame() {
        for (seed in 0 until 4L) {
            fun run(rec: Boolean): GameSim {
                val g = GameSim(setup(TeamSide.HOME, false, false, false, seed, recordAnims = rec))
                var steps = 0
                while (!g.isOver && steps++ < 3000) { g.pending(); g.simNext(false) }
                return g
            }
            assertEquals(fingerprint(run(true)), fingerprint(run(false)), "seed $seed")
        }
    }

    // 16 and 19. Grades name drawn plays correctly and don't call equal options risky by chance.
    @Test
    fun gradesUseRealNamesAndIgnoreNoise() {
        var b = CustomPlaybook()
        b = b.save(CustomPlays.fromPlaybook("cp_1", "My Verts", Playbook.off("four_verts")))
        b = b.save(CustomPlays.fromPlaybook("cd_2", "My Zero", Playbook.def("c0_blitz")))
        val g = GameSim(setup(TeamSide.AWAY, true, true, true, 5, GameStart(4, 200, 24, 20, TeamSide.AWAY, 40), book = b))
        g.pending()
        assertEquals("My Verts", CallGrader.gradeOffense(g, CallGrader.snapshot(g), "cp_1", false, Tempo.NORMAL, sims = 4).chosen.label)
        val d = GameSim(setup(TeamSide.AWAY, true, true, true, 5, GameStart(4, 200, 24, 20, TeamSide.HOME, 40), book = b))
        d.pending()
        assertEquals("My Zero", CallGrader.gradeDefense(d, CallGrader.snapshot(d), "cd_2", sims = 4).chosen.label)

        // "Giant killer": no concept is clearly better here, so no call is risky. (100 what-if games each: with the
        // screen's 40, one unlucky set of dice can still open a gap on any rules change.)
        val sim = Exhibition.start(pack, ExhibitionConfig(pack.teams[3].id, pack.teams[40].id, Venue.AWAY, scenarioId = "upset", seed = 5L))
        sim.pending()
        val snap = CallGrader.snapshot(sim)
        for (id in listOf("inside_zone", "slants", "mesh", "rb_screen", "pa_post")) {
            val r = CallGrader.gradeOffense(sim, snap, id, false, Tempo.NORMAL, sims = 100)
            assertTrue(r.grade == CallGrader.Grade.GREAT || r.grade == CallGrader.Grade.GOOD, "$id: ${r.text}")
        }
        // A clearly worse call is still flagged (a screen on 2nd and goal from the 7, down 4 with 24 seconds left).
        val rz = Exhibition.start(pack, ExhibitionConfig(pack.teams[3].id, pack.teams[40].id, Venue.HOME, scenarioId = "red_zone", seed = 5L))
        rz.pending()
        val bad = CallGrader.gradeOffense(rz, CallGrader.snapshot(rz), "rb_screen", false, Tempo.NORMAL, sims = 200)
        assertNotNull(bad)
        assertTrue(bad.grade == CallGrader.Grade.RISKY || bad.grade == CallGrader.Grade.COSTLY, bad.text)
    }

    // 20. A head coach who calls his own offense can kick a field goal before 4th down.
    @Test
    fun userKicksAFieldGoalBeforeFourthDown() {
        var made = 0
        for (seed in 0 until 20L) {
            // 2nd and 8 at the opponent's 20 (37-yard kick), 0:20 left in the half, clock stopped.
            val st = GameStart(2, 20, 7, 10, TeamSide.AWAY, 80, 2, 8)
            val g = GameSim(setup(TeamSide.AWAY, true, true, true, seed, st))
            assertTrue(g.pending() is Pending.OffenseCall)
            assertTrue(g.earlyFieldGoalOffered(), "offered with 0:20 left in range")
            val before = g.awayScore
            val o = g.kickFieldGoalEarly()
            assertFalse(o.ignored)
            assertTrue(GameEvent.FIELD_GOAL in o.events || GameEvent.FIELD_GOAL_MISSED in o.events, o.text)
            if (GameEvent.FIELD_GOAL in o.events) { made++; assertEquals(before + 3, g.awayScore) }
            // A second tap does nothing and records nothing.
            val n = g.actions.size
            assertTrue(g.kickFieldGoalEarly().ignored)
            assertEquals(n, g.actions.size)
            // Play on, then the whole game replays exactly from its inputs.
            play(g, Random(seed))
            assertTrue(g.isOver)
            assertEquals(fingerprint(g), fingerprint(GameSim.replay(setup(TeamSide.AWAY, true, true, true, seed, st), g.actions.toList())))
        }
        assertTrue(made >= 12, "a 37-yarder is good most of the time: $made of 20")

        // With the clock running the kick team hurries on (8 seconds); too late and the half just ends.
        val run = GameSim(setup(TeamSide.AWAY, true, true, true, 3, GameStart(2, 30, 7, 10, TeamSide.AWAY, 80, 2, 8, clockRunning = true)))
        run.pending()
        val k = run.kickFieldGoalEarly(elapsed = 3)
        assertTrue(GameEvent.FIELD_GOAL in k.events || GameEvent.FIELD_GOAL_MISSED in k.events, k.text)
        // Time spent deciding runs off too: 31 seconds on a running 0:30 clock and the half is over.
        val slow = GameSim(setup(TeamSide.AWAY, true, true, true, 3, GameStart(2, 30, 7, 10, TeamSide.AWAY, 80, 2, 8, clockRunning = true)))
        slow.pending()
        assertTrue(GameEvent.HALFTIME in slow.kickFieldGoalEarly(elapsed = 31).events)
        val late = GameSim(setup(TeamSide.AWAY, true, true, true, 3, GameStart(2, 6, 7, 10, TeamSide.AWAY, 80, 2, 8, clockRunning = true)))
        late.pending()
        val l = late.kickFieldGoalEarly()
        assertTrue(GameEvent.HALFTIME in l.events, l.text)
        assertEquals(10, late.awayScore)

        // Not offered mid-half (the engine still allows it); offered in overtime.
        val early = GameSim(setup(TeamSide.AWAY, true, true, true, 3, GameStart(2, 300, 7, 10, TeamSide.AWAY, 80, 2, 8)))
        early.pending()
        assertFalse(early.earlyFieldGoalOffered())
        val ot = GameSim(setup(TeamSide.AWAY, true, true, true, 3, GameStart(4, 0, 24, 24, TeamSide.AWAY, 75, overtime = true)))
        assertTrue(ot.pending() is Pending.OffenseCall)
        assertTrue(ot.earlyFieldGoalOffered(), "offered in overtime (58 yards)")

        // Ignored and unrecorded when not allowed.
        fun refused(g: GameSim, why: String) {
            g.pending()
            assertFalse(g.canKickFieldGoalEarly(), why)
            val n = g.actions.size
            assertTrue(g.kickFieldGoalEarly().ignored, why)
            assertEquals(n, g.actions.size, why)
        }
        // Offensive coordinator: the head coach makes that call.
        refused(GameSim(setup(TeamSide.AWAY, true, false, false, 3, GameStart(2, 20, 7, 10, TeamSide.AWAY, 80, 2, 8))), "OC")
        // Head coach whose staff calls the offense: no play-call screen to kick from.
        refused(GameSim(setup(TeamSide.AWAY, false, true, true, 3, GameStart(2, 20, 7, 10, TeamSide.AWAY, 80, 2, 8))), "staff calls offense")
        // Out of range (70 yards).
        refused(GameSim(setup(TeamSide.AWAY, true, true, true, 3, GameStart(2, 20, 7, 10, TeamSide.AWAY, 47, 2, 8))), "out of range")
        // The other team has the ball.
        refused(GameSim(setup(TeamSide.AWAY, true, true, true, 3, GameStart(2, 20, 7, 10, TeamSide.HOME, 80, 2, 8))), "on defense")
        // 4th down goes through the 4th-down card.
        refused(GameSim(setup(TeamSide.AWAY, true, true, true, 3, GameStart(2, 20, 7, 10, TeamSide.AWAY, 80, 4, 8))), "4th down")
    }

    // 21. An offensive foul on a two-point try is walked off and the try is snapped again (it used to end the try).
    @Test
    fun offensiveFoulOnATwoPointTryReplaysItFromFartherBack() {
        var fouls = 0
        for (seed in 0 until 300L) {
            val st = GameStart(4, 0, 24, 24, TeamSide.AWAY, 75, overtime = true)
            val g = GameSim(setup(TeamSide.AWAY, true, true, true, seed, st))
            var steps = 0
            while (!g.isOver && steps++ < 600) {
                when (g.pending()) {
                    is Pending.OffenseCall -> g.submitOffense(if (seed % 2 == 0L) "slants" else "inside_zone", false, Tempo.NORMAL, 3)
                    is Pending.DefenseCall -> g.submitDefense("gl_62", 3)
                    is Pending.FourthDown -> g.decideFourth(FourthDownChoice.GO)
                    else -> g.simNext(false)
                }
            }
            assertTrue(g.isOver)
            var found = false
            for ((k, p) in g.plays.withIndex()) if (p.kind == PlayKind.PAT && p.text.contains("on the offense")) {
                found = true
                fouls++
                assertTrue(p.text.contains("5 yards") || p.text.contains("10 yards"), p.text)
                val from = Regex("from the (\\d+)").find(p.text)!!.groupValues[1].toInt()
                // 5 or 10 back from wherever the try was (a defensive foul before it can move it as close as the 1).
                assertTrue(from in 6..33, p.text)
                assertEquals(PlayKind.PAT, g.plays[k + 1].kind, "the try is snapped again after: ${p.text}")
            }
            if (found) assertEquals(fingerprint(g), fingerprint(GameSim.replay(setup(TeamSide.AWAY, true, true, true, seed, st), g.actions.toList())))
        }
        assertTrue(fouls > 0, "some offensive fouls on tries in 300 overtime games")
    }
}
