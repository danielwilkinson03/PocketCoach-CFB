package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.GameEvent
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.GameStart
import com.pocketcoach.engine.sim.KickoffChoice
import com.pocketcoach.engine.sim.PatChoice
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PlayKind
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import com.pocketcoach.engine.sim.Sideline
import com.pocketcoach.engine.sim.Tempo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Kneel-downs, spikes, run-down-and-timeout, early field goals and the college clock rules. */
class ClockManagementTest {
    private val pack = DataPackLoader.load()
    private val texas = pack.teams.first { it.id == "texas" }
    private val oregon = pack.teams.first { it.id == "oregon" }

    /** The user is the home head coach and calls both sides. */
    private fun hc(seed: Long, st: GameStart) = GameSim(
        GameSetup(
            TeamFactory.aiTeam(texas, 1L, 2026, idBase = 100_000), TeamFactory.aiTeam(oregon, 1L, 2026, idBase = 200_000),
            TeamSide.HOME, true, true, true, PlayMode.FULL, seed, start = st,
        ),
    )

    private fun quick(seed: Long, st: GameStart?) = GameSim(
        GameSetup(
            TeamFactory.aiTeam(texas, 1L, 2026, idBase = 100_000), TeamFactory.aiTeam(oregon, 1L, 2026, idBase = 200_000),
            TeamSide.AWAY, false, false, false, PlayMode.QUICK_SIM, seed, start = st,
        ),
    )

    @Test
    fun kneelingRunsOutTheClock() {
        // Up 4, 1:20 left, the other team out of timeouts: two kneels end it.
        val g = hc(1, GameStart(4, 80, 24, 20, TeamSide.HOME, 50, homeTimeouts = 3, awayTimeouts = 0, clockRunning = true))
        assertTrue(g.pending() is Pending.OffenseCall)
        assertTrue(g.kneelEndsIt)
        g.submitKneel(0)
        assertEquals(80 - 39 - GameSim.KNEEL_SECONDS, g.clock)
        assertEquals(2, g.down)
        assertEquals(49, g.ballOn)
        assertTrue(g.clockRunning, "the clock keeps running after a kneel")
        assertTrue(g.plays.last().text.contains("takes a knee"))
        assertTrue(g.pending() is Pending.OffenseCall)
        g.submitKneel(0)
        assertTrue(g.isOver)
        assertEquals(24, g.homeScore)
        // Not with three timeouts against you and 3:00 left.
        val h = hc(1, GameStart(4, 180, 24, 20, TeamSide.HOME, 50, clockRunning = true))
        h.pending()
        assertFalse(h.kneelEndsIt)
    }

    @Test
    fun spikeStopsTheClockAndCostsADown() {
        val g = hc(2, GameStart(4, 50, 20, 24, TeamSide.HOME, 60, clockRunning = true))
        g.pending()
        assertTrue(g.canSpike)
        g.submitSpike(0)
        assertEquals(50 - GameSim.SPIKE_SETUP_SECONDS - 1, g.clock)
        assertEquals(2, g.down)
        assertEquals(60, g.ballOn)
        assertFalse(g.clockRunning)
        assertEquals(1, g.homeStats.passAtt)
        // Clock stopped: nothing to spike.
        g.pending()
        assertFalse(g.canSpike)
        val f = hc(2, GameStart(4, 50, 20, 24, TeamSide.HOME, 60, down = 4, distance = 2, clockRunning = true))
        assertFalse(f.canSpike, "never on 4th down")
    }

    @Test
    fun runItDownTimeoutAndKick() {
        val g = hc(3, GameStart(4, 30, 20, 22, TeamSide.HOME, 82, homeTimeouts = 1, clockRunning = true))
        assertTrue(g.pending() is Pending.OffenseCall)
        assertTrue(g.canBleed)
        assertTrue(g.bleedAndTimeout())
        assertEquals(GameSim.BLEED_TO, g.clock)
        assertEquals(0, g.homeTimeouts)
        assertFalse(g.clockRunning)
        assertTrue(g.pending() is Pending.OffenseCall)
        assertTrue(g.earlyFieldGoalOffered())
        g.kickFieldGoalEarly(0)
        val kick = g.plays.last { it.kind == PlayKind.FIELD_GOAL }
        assertEquals(GameSim.BLEED_TO, kick.clock)
        // Too far from 0:03 for one play clock.
        val h = hc(3, GameStart(4, 70, 20, 22, TeamSide.HOME, 82, homeTimeouts = 1, clockRunning = true))
        h.pending()
        assertFalse(h.canBleed)
    }

    @Test
    fun clockToolsReplayExactly() {
        val st = GameStart(4, 100, 20, 22, TeamSide.HOME, 60, homeTimeouts = 2, clockRunning = true)
        val g = hc(4, st)
        var steps = 0
        while (!g.isOver && steps++ < 200) {
            when (g.pending()) {
                is Pending.OffenseCall -> when {
                    g.canBleed -> g.bleedAndTimeout()
                    g.earlyFieldGoalOffered() && g.fgDistance() <= 35 -> g.kickFieldGoalEarly(3)
                    g.canSpike && g.down == 1 -> g.submitSpike(2)
                    steps % 7 == 0 -> g.submitKneel(1)
                    else -> g.submitOffense("slants", false, Tempo.HURRY, 4)
                }
                is Pending.DefenseCall -> g.submitDefense("c3_sky", 5)
                is Pending.FourthDown -> g.decideFourth(FourthDownChoice.GO)
                is Pending.Pat -> g.decidePat(PatChoice.KICK)
                is Pending.Kickoff -> g.decideKickoff(KickoffChoice.DEEP)
                else -> g.simNext(false)
            }
        }
        val r = GameSim.replay(g.setup, g.actions.toList())
        fun print(x: GameSim) = "${x.homeScore}-${x.awayScore}|" + x.plays.joinToString("|") { "${it.period}${it.clock}:${it.text}" }
        assertEquals(print(g), print(r))
    }

    @Test
    fun twoMinuteTimeoutStopsTheClock() {
        val g = hc(5, GameStart(4, 125, 14, 14, TeamSide.HOME, 40, clockRunning = true))
        g.pending()
        assertEquals(GameSim.TWO_MINUTE_MARK, g.clockFloor())
        g.submitOffense("inside_zone", false, Tempo.NORMAL, 12)
        assertTrue(g.plays.any { it.kind == PlayKind.TIMEOUT && it.text == "Two-minute timeout." })
        assertTrue(g.clock < GameSim.TWO_MINUTE_MARK)
        // A play that runs across 2:00 stops the clock after it.
        var crossed = 0
        for (seed in 0 until 20L) {
            val h = hc(seed, GameStart(2, 123, 7, 7, TeamSide.HOME, 30, clockRunning = false))
            h.pending()
            val o = h.submitOffense("inside_zone", false, Tempo.NORMAL, 0)
            if (h.clock in 1..119 && GameEvent.TURNOVER !in o.events && GameEvent.TOUCHDOWN !in o.events) {
                crossed++
                assertFalse(h.clockRunning, "clock stops for the two-minute timeout: ${o.text}")
                assertTrue(o.text.contains("Two-minute timeout"))
            }
        }
        assertTrue(crossed > 5)
    }

    @Test
    fun lateFirstDownsRestartOnTheReadySignal() {
        var seen = 0
        for (seed in 0 until 40L) {
            val g = hc(seed, GameStart(4, 100, 14, 17, TeamSide.HOME, 50, 1, 1, clockRunning = true))
            g.pending()
            val o = g.submitOffense("qb_sneak", false, Tempo.HURRY, 0)
            if (GameEvent.FIRST_DOWN in o.events && g.clockRunning) {
                seen++
                assertEquals(25, g.playClockSeconds, "chains move, then a 25-second play clock with the game clock running")
            }
        }
        assertTrue(seen > 5, "first downs seen: $seen")
        // Earlier in the half: a normal 40-second play clock.
        val e = hc(1, GameStart(4, 600, 14, 17, TeamSide.HOME, 50, clockRunning = true))
        e.pending()
        assertEquals(40, e.playClockSeconds)
    }

    @Test
    fun tenSecondRunoff() {
        // Trailing offense lets the play clock run out with 0:58 left: 39 seconds, then 10 more come off.
        val g = hc(6, GameStart(4, 58, 20, 24, TeamSide.HOME, 50, clockRunning = true))
        g.pending()
        val o = g.delayOfGame()
        assertTrue(o.text.contains("10-second runoff"), o.text)
        assertEquals(58 - 39 - 10, g.clock)
        assertTrue(g.clockRunning)
        assertEquals(25, g.playClockSeconds)
        // Leading offense: the trailing defense keeps the time.
        val h = hc(6, GameStart(4, 58, 24, 20, TeamSide.HOME, 50, clockRunning = true))
        h.pending()
        val p = h.delayOfGame()
        assertFalse(p.text.contains("runoff"), p.text)
        assertEquals(58 - 39, h.clock)
    }

    @Test
    fun computerCoachesUseTheClockTools() {
        var kneels = 0; var spikes = 0; var bled = 0
        for (seed in 0 until 10L) {
            // Leading with 1:10 left and the other team out of timeouts: victory formation.
            val k = quick(seed, GameStart(4, 70, 24, 20, TeamSide.HOME, 40, awayTimeouts = 0, clockRunning = true))
            k.simToEnd()
            assertTrue(k.homeScore > k.awayScore)
            if (k.plays.any { it.text.contains("takes a knee") }) kneels++
            assertFalse(k.plays.any { it.kind == PlayKind.PUNT }, "no punt when kneeling ends it")
            // Trailing, first down, no timeouts, clock running: spike.
            val s = quick(seed, GameStart(4, 50, 20, 24, TeamSide.HOME, 55, homeTimeouts = 0, clockRunning = true))
            s.simNext(false)
            // A spike, or now and then a fake spike.
            if (s.plays.first().text.contains("spike")) spikes++
            // Down 2, sure kick, a timeout and 0:40: run it to 0:03, timeout, kick.
            val b = quick(seed, GameStart(4, 40, 20, 22, TeamSide.HOME, 85, homeTimeouts = 1, clockRunning = true))
            b.simNext(false)
            val kick = b.plays.firstOrNull { it.kind == PlayKind.FIELD_GOAL }
            if (kick != null && kick.clock == GameSim.BLEED_TO && b.plays.first().kind == PlayKind.TIMEOUT) bled++
        }
        assertEquals(10, kneels)
        assertEquals(10, spikes)
        assertEquals(10, bled)
    }

    @Test
    fun fullGamesEndInVictoryFormation() {
        var kneelEndings = 0; var games = 0; var close = 0
        for (seed in 0 until 60L) {
            val g = quick(seed, null)
            g.simToEnd()
            games++
            if (g.overtime > 0) continue
            close++
            val lastSnaps = g.plays.filter { it.kind == PlayKind.SCRIMMAGE }.takeLast(3)
            if (lastSnaps.any { it.text.contains("takes a knee") }) kneelEndings++
        }
        println("$kneelEndings of $close regulation games ended with a kneel-down ($games games)")
        assertTrue(kneelEndings >= close / 4, "kneel endings $kneelEndings of $close")
    }

    @Test
    fun snapAtThreeRunsThePlayClockDown() {
        val g = hc(7, GameStart(3, 600, 14, 10, TeamSide.HOME, 40, clockRunning = true))
        g.pending()
        g.submitOffense("inside_zone", false, Tempo.MILK, 0)
        assertEquals(600 - (40 - GameSim.SNAP_AT), g.plays.first { it.kind == PlayKind.SCRIMMAGE }.clock)
        // After a late first down the play clock is 25: snap at :03 burns 22.
        val h = hc(7, GameStart(3, 600, 14, 10, TeamSide.HOME, 40, clockRunning = true))
        h.pending()
        h.submitOffense("inside_zone", false, Tempo.HURRY, 0)
        assertEquals(600 - 6, h.plays.first { it.kind == PlayKind.SCRIMMAGE }.clock)
    }

    @Test
    fun timeoutWithThreeOnThePlayClock() {
        val g = hc(8, GameStart(4, 300, 21, 17, TeamSide.HOME, 40, clockRunning = true))
        assertTrue(g.pending() is Pending.OffenseCall)
        assertTrue(g.canTimeoutAtThree)
        assertTrue(g.timeoutAtThree())
        assertEquals(300 - 37, g.clock)
        assertEquals(2, g.homeTimeouts)
        assertFalse(g.clockRunning)
        assertTrue(g.pending() is Pending.OffenseCall)
        assertFalse(g.canTimeoutAtThree, "clock stopped: nothing to burn")
        // The two-minute timeout comes first: it stops the clock and the timeout is saved.
        val h = hc(8, GameStart(4, 140, 21, 17, TeamSide.HOME, 40, clockRunning = true))
        h.pending()
        assertTrue(h.timeoutAtThree())
        assertEquals(GameSim.TWO_MINUTE_MARK, h.clock)
        assertEquals(3, h.homeTimeouts)
        // Not for a coordinator (timeouts are the head coach's).
        val oc = GameSim(GameSetup(
            TeamFactory.aiTeam(texas, 1L, 2026, idBase = 100_000), TeamFactory.aiTeam(oregon, 1L, 2026, idBase = 200_000),
            TeamSide.HOME, true, false, false, PlayMode.FULL, 8, start = GameStart(4, 300, 21, 17, TeamSide.HOME, 40, clockRunning = true),
        ))
        oc.pending()
        assertFalse(oc.canTimeoutAtThree)
    }

    @Test
    fun fakeSpikeThrowsInstead() {
        var fooled = 0
        for (seed in 0 until 30L) {
            val g = hc(seed, GameStart(4, 50, 20, 24, TeamSide.HOME, 60, clockRunning = true))
            g.pending()
            val o = g.submitFakeSpike(0)
            // A false start before the snap: no fake.
            val snap = g.plays.firstOrNull { it.kind == PlayKind.SCRIMMAGE } ?: continue
            assertTrue(o.text.startsWith("Fake spike") && snap.text.startsWith("Fake spike"), o.text)
            assertEquals(50 - GameSim.SPIKE_SETUP_SECONDS, snap.clock)
            assertFalse(snap.text.contains("spikes it"))
            if (o.text.startsWith("Fake spike!")) fooled++
        }
        assertTrue(fooled in 10..28, "fooled $fooled of 30")
        // Never on 4th down, like a real spike.
        val f = hc(1, GameStart(4, 50, 20, 24, TeamSide.HOME, 60, down = 4, distance = 2, clockRunning = true))
        f.pending()
        assertTrue(f.submitFakeSpike(0).ignored)
    }

    @Test
    fun delayOfGameOnPurpose() {
        // Before the two-minute timeout: the play clock runs off, back 5, and the clock starts on the ready signal.
        val g = hc(9, GameStart(3, 480, 21, 14, TeamSide.HOME, 40, down = 3, distance = 8, clockRunning = true))
        g.pending()
        assertTrue(g.canTakeDelay)
        val o = g.takeDelay()
        assertTrue(o.text.contains("on purpose"), o.text)
        assertEquals(480 - 39, g.clock)
        assertEquals(35, g.ballOn)
        assertEquals(13, g.distance)
        assertTrue(g.clockRunning)
        assertEquals(25, g.playClockSeconds)
        assertTrue(g.pending() is Pending.OffenseCall)
        assertFalse(g.canTakeDelay, "one a down")
        // 4th down, punt formation: the clock starts on the snap, and the 4th-down card comes back.
        val p = hc(9, GameStart(4, 300, 21, 14, TeamSide.HOME, 55, down = 4, distance = 9, clockRunning = true))
        assertTrue(p.pending() is Pending.FourthDown)
        assertTrue(p.canTakeDelay)
        p.takeDelay()
        assertEquals(300 - 39, p.clock)
        assertEquals(50, p.ballOn)
        assertFalse(p.clockRunning)
        assertTrue(p.pending() is Pending.FourthDown)
        // An accidental delay before 2:00 also restarts on the ready signal now (college rule).
        val d = hc(9, GameStart(3, 480, 21, 14, TeamSide.HOME, 40, clockRunning = true))
        d.pending()
        d.delayOfGame()
        assertTrue(d.clockRunning)
    }

    @Test
    fun ballCarriersGetOutOrStayIn() {
        fun outOfBounds(sideline: Sideline): Int {
            var n = 0
            for (seed in 0 until 150L) {
                val g = hc(seed, GameStart(3, 600, 14, 14, TeamSide.HOME, 40, clockRunning = true))
                g.pending()
                val o = g.submitOffense("quick_outs", false, Tempo.NORMAL, 0, sideline)
                if (o.text.contains("out of bounds") || o.text.contains("steps out")) n++
            }
            return n
        }
        val out = outOfBounds(Sideline.GET_OUT)
        val stay = outOfBounds(Sideline.STAY_IN)
        val auto = outOfBounds(Sideline.AUTO)
        println("out of bounds on 150 quick outs: get out $out, auto $auto, stay in $stay")
        assertTrue(out > auto, "get out $out vs auto $auto")
        assertTrue(stay * 3 < auto, "stay in $stay vs auto $auto")
    }

    @Test
    fun computerCoachesUseTheNewTools() {
        var delays = 0
        for (seed in 0 until 10L) {
            // Ahead late, punting from midfield: a delay on purpose first.
            val g = quick(seed, GameStart(4, 240, 24, 20, TeamSide.HOME, 52, down = 4, distance = 14, clockRunning = true))
            g.simNext(false)
            if (g.plays.first().text.contains("on purpose")) {
                delays++
                g.simNext(false)
                assertEquals(PlayKind.PUNT, g.plays.last().kind, "then the punt")
            }
        }
        assertEquals(10, delays)
        // Fake spikes show up now and then over many late drives.
        var fakes = 0
        for (seed in 0 until 200L) {
            val s = quick(seed, GameStart(4, 50, 20, 24, TeamSide.HOME, 55, homeTimeouts = 0, clockRunning = true))
            s.simNext(false)
            if (s.plays.first().text.startsWith("Fake spike")) fakes++
        }
        assertTrue(fakes in 8..50, "fake spikes $fakes of 200")
    }

    @Test
    fun newClockToolsReplayExactly() {
        val st = GameStart(4, 290, 20, 22, TeamSide.HOME, 40, homeTimeouts = 3, clockRunning = true)
        val g = hc(11, st)
        var steps = 0
        while (!g.isOver && steps++ < 300) {
            when (val p = g.pending()) {
                is Pending.OffenseCall -> when {
                    steps % 9 == 1 && g.canTakeDelay -> g.takeDelay()
                    steps % 5 == 0 && g.canTimeoutAtThree -> g.timeoutAtThree()
                    g.canSpike && steps % 4 == 0 -> g.submitFakeSpike(1)
                    else -> g.submitOffense(listOf("slants", "inside_zone", "quick_outs")[steps % 3], false, Tempo.entries[steps % 3], 3, Sideline.entries[steps % 3])
                }
                is Pending.DefenseCall -> g.submitDefense("c3_sky", 5)
                is Pending.FourthDown -> if (!p.suggestOnly && g.canTakeDelay && steps % 2 == 0) g.takeDelay() else g.decideFourth(FourthDownChoice.PUNT)
                is Pending.Pat -> g.decidePat(PatChoice.KICK)
                is Pending.Kickoff -> g.decideKickoff(KickoffChoice.DEEP)
                else -> g.simNext(false)
            }
        }
        val r = GameSim.replay(g.setup, g.actions.toList())
        fun print(x: GameSim) = "${x.homeScore}-${x.awayScore}|" + x.plays.joinToString("|") { "${it.period}${it.clock}:${it.text}" }
        assertEquals(print(g), print(r))
        assertTrue(g.actions.any { it.kind == com.pocketcoach.engine.sim.GameAction.OFF && it.n >= 10 })
    }
}
