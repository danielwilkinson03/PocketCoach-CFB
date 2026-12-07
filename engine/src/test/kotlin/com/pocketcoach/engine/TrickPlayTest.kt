package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.DefCall
import com.pocketcoach.engine.sim.DefLook
import com.pocketcoach.engine.sim.OffConcept
import com.pocketcoach.engine.sim.OffenseCall
import com.pocketcoach.engine.sim.PlayContext
import com.pocketcoach.engine.sim.PlayResolver
import com.pocketcoach.engine.sim.PlayType
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TrickPlay
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.KickoffChoice
import com.pocketcoach.engine.sim.Pending
import com.pocketcoach.engine.sim.PatChoice
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.TeamSide
import com.pocketcoach.engine.sim.Tempo
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/** Trick plays: they should hit big against an over-committed defense, flop when sniffed out, and never break the animation. */
class TrickPlayTest {
    private val pack = DataPackLoader.load()
    private val home = TeamFactory.aiTeam(pack.teams.first { it.id == "ohio-state" }, 1L, 2026, idBase = 100_000)
    private val away = TeamFactory.aiTeam(pack.teams.first { it.id == "michigan" }, 1L, 2026, idBase = 200_000)

    private class Tally { var n = 0; var yds = 0; var big = 0; var to = 0; var neg = 0; var comp = 0; var att = 0 }

    private fun run(playId: String, cat: DefCall, seen: Int, n: Int, seed: Int, ballOn: Int = 40): Tally {
        val resolver = PlayResolver(Random(seed))
        val play = Playbook.off(playId)
        val defs = Playbook.forCategory(cat)
        val t = Tally()
        repeat(n) { i ->
            val dp = defs[i % defs.size]
            val ctx = PlayContext(home, away, OffenseCall(play, i % 2 == 0), dp, ballOn = ballOn, down = 2, distance = 8,
                hostileCrowd = 0.2, offenseFatigue = 0.0, defenseFatigue = 0.0, withAnimation = false, trickSeen = seen)
            val r = resolver.resolve(ctx, DefLook.of(cat, emptySet()))
            if (r.type == PlayType.PENALTY) return@repeat
            t.n++
            t.yds += r.yards
            if (r.yards >= 20 || ballOn + r.yards >= 100) t.big++
            if (r.yards < 0) t.neg++
            if (r.type == PlayType.INTERCEPTION || r.type == PlayType.FUMBLE_LOST) t.to++
            if (r.passerId != null && r.type != PlayType.SACK) { t.att++; if (r.type == PlayType.PASS_COMPLETE) t.comp++ }
        }
        return t
    }

    @Test
    fun trickPlaysBeatAggressiveDefensesAndFlopWhenSniffed() {
        val tricks = Playbook.offense.filter { it.trick != null }
        assertTrue(tricks.size >= 10, "playbook has the trick plays")
        assertTrue(tricks.all { it.concept == OffConcept.TRICK && it.trick!!.isPass == it.isPass }, "trick type matches play type")
        val sb = StringBuilder()
        var aggressiveYds = 0.0; var softYds = 0.0; var freshYds = 0.0; var seenYds = 0.0
        for (p in tricks) {
            for (cat in listOf(DefCall.RUN_STUFF, DefCall.BLITZ, DefCall.BASE_ZONE, DefCall.TWO_DEEP, DefCall.PREVENT)) {
                val t = run(p.id, cat, 0, 400, p.id.hashCode() + cat.ordinal)
                val ypp = t.yds.toDouble() / t.n
                sb.append("%-15s %-10s ypp %5.1f  20+ %4.1f%%  loss %4.1f%%  TO %4.1f%%  comp %s\n".format(
                    p.id, cat.name, ypp, t.big * 100.0 / t.n, t.neg * 100.0 / t.n, t.to * 100.0 / t.n,
                    if (t.att > 0) "%.0f%%".format(t.comp * 100.0 / t.att) else "-"))
                if (cat == DefCall.RUN_STUFF || cat == DefCall.BLITZ) aggressiveYds += ypp
                if (cat == DefCall.PREVENT || cat == DefCall.TWO_DEEP) softYds += ypp
                if (cat == DefCall.BASE_ZONE) freshYds += ypp
            }
            seenYds += run(p.id, DefCall.BASE_ZONE, 2, 400, p.id.hashCode() + 99).let { it.yds.toDouble() / it.n }
            // TO rate stays sane even when they know it's coming.
            val known = run(p.id, DefCall.RUN_STUFF, 3, 400, p.id.hashCode() + 7)
            assertTrue(known.to * 100.0 / known.n < 25.0, "${p.id} turnover rate when sniffed ${known.to * 100.0 / known.n}%")
        }
        println(sb)
        val k = tricks.size
        println("Avg ypp vs aggressive ${aggressiveYds / (2 * k)}, vs soft ${softYds / (2 * k)}, base fresh ${freshYds / k}, base after running it twice ${seenYds / k}")
        assertTrue(aggressiveYds / 2 > softYds / 2, "tricks work better against aggressive defenses")
        assertTrue(freshYds > seenYds, "running the same trick again is less effective")
        assertTrue(aggressiveYds / (2 * k) in 6.0..20.0, "trick plays vs aggressive D avg ${aggressiveYds / (2 * k)}")
    }

    @Test
    fun trickPlayAnimationsAreSmoothAndEndOnTheResult() {
        val tricks = Playbook.offense.filter { it.trick != null }
        for (seed in 0 until 6) {
            val resolver = PlayResolver(Random(seed))
            for (op in tricks) for (dp in Playbook.defense) {
                val flip = seed % 2 == 1
                val ctx = PlayContext(home, away, OffenseCall(op, flip), dp, ballOn = 35, down = 1, distance = 10,
                    hostileCrowd = 0.2, offenseFatigue = 0.0, defenseFatigue = 0.0, trickSeen = seed % 3)
                val r = resolver.resolve(ctx, DefLook.of(dp.category, emptySet()))
                val a = r.anim ?: continue
                for (tr in a.tracks) for (i in 1 until tr.points.size) {
                    val d = tr.points[i].dist(tr.points[i - 1])
                    assertTrue(d <= 1.25f, "${op.id} vs ${dp.id}: ${tr.label} jumped $d yd at frame $i (${r.text})")
                }
                for (i in 1 until a.ball.size) {
                    val d = a.ball[i].dist(a.ball[i - 1])
                    assertTrue(d <= 3.5f, "${op.id} vs ${dp.id}: ball jumped $d yd at frame $i/${a.ball.size} (${r.text})")
                }
                if (r.type == PlayType.RUN || r.type == PlayType.PASS_COMPLETE || r.type == PlayType.SCRAMBLE) {
                    val td = 35 + r.yards >= 100
                    if (!td) assertTrue(abs(a.ball.last().y - r.yards) < 1.6f, "${op.id} vs ${dp.id}: ball ended at ${a.ball.last().y}, result ${r.yards} (${r.text})")
                }
            }
        }
        // Who throws: the trick's passer gets the passing stats.
        val resolver = PlayResolver(Random(3))
        val hb = Playbook.off("hb_pass")
        var rbThrows = 0
        repeat(60) {
            val ctx = PlayContext(home, away, OffenseCall(hb), Playbook.def("pinch"), 40, 1, 10, 0.0, 0.0, 0.0, withAnimation = false)
            val r = resolver.resolve(ctx, DefLook.of(DefCall.RUN_STUFF, emptySet()))
            if (r.passerId != null && r.passerId == home.rb.id) rbThrows++
        }
        assertTrue(rbThrows > 20, "the running back throws the halfback pass ($rbThrows)")
        assertTrue(TrickPlay.entries.size == 10)
        // Philly Special near the goal line: the quarterback is often left alone.
        var tds = 0; var tries = 0
        for (cat in listOf(DefCall.GOAL_LINE, DefCall.MAN_PRESS, DefCall.BLITZ)) {
            val t = run("philly_special", cat, 0, 200, 11 + cat.ordinal, ballOn = 97)
            tries += t.n; tds += t.big
        }
        val r2 = PlayResolver(Random(5))
        repeat(8) { i ->
            val ctx = PlayContext(home, away, OffenseCall(Playbook.off("philly_special")), Playbook.def(if (i % 2 == 0) "gl_62" else "c1_press"), 97, 1, 3, 0.0, 0.0, 0.0, withAnimation = false)
            println("PHILLY " + r2.resolve(ctx, DefLook.of(DefCall.GOAL_LINE, emptySet())).text)
        }
        println("Philly Special from the 3 scores ${tds * 100.0 / tries}%")
        assertTrue(tds * 100.0 / tries > 35.0, "Philly Special scores near the goal line (${tds * 100.0 / tries}%)")
    }

    @Test
    fun computerCoachesUseTricksAndFakesRarely() {
        var tricks = 0; var fakes = 0; var onsides = 0; var squibs = 0; var games = 0
        val trickNames = Playbook.offense.filter { it.trick != null }.map { it.name + ":" }
        repeat(150) { i ->
            val h = TeamFactory.aiTeam(pack.teams.first { it.id == "texas" }, 1L, 2026, idBase = 100_000)
            val a = TeamFactory.aiTeam(pack.teams.first { it.id == "oklahoma" }, 1L, 2026, idBase = 200_000)
            val g = GameSim(GameSetup(h, a, TeamSide.HOME, false, false, false, PlayMode.QUICK_SIM, 9000L + i))
            g.simToEnd()
            assertTrue(g.isOver)
            games++
            tricks += g.log.count { line -> trickNames.any { line.startsWith(it) } || line.startsWith("They sniffed out") }
            fakes += g.log.count { it.startsWith("FAKE ") }
            onsides += g.log.count { it.contains("nside kick") }
            squibs += g.log.count { it.startsWith("Squib") }
        }
        println("Per game: trick plays ${tricks.toDouble() / games}, fakes ${fakes.toDouble() / games}, onside kicks ${onsides.toDouble() / games}, squibs ${squibs.toDouble() / games}")
        assertTrue(tricks.toDouble() / games in 0.5..5.0, "trick plays per game ${tricks.toDouble() / games}")
        assertTrue(fakes.toDouble() / games < 0.6, "fakes per game ${fakes.toDouble() / games}")
        assertTrue(onsides > 0, "someone tried an onside kick")
    }

    /** A head coach who fakes kicks, onside kicks and calls trick plays: the game finishes and replays exactly from its saved inputs. */
    @Test
    fun fakesAndOnsideKicksReplayExactly() {
        for (seed in 0 until 6) {
            val h = TeamFactory.aiTeam(pack.teams.first { it.id == "alabama" }, 2L, 2026, idBase = 100_000)
            val a = TeamFactory.aiTeam(pack.teams.first { it.id == "georgia" }, 2L, 2026, idBase = 200_000)
            val setup = GameSetup(h, a, TeamSide.HOME, true, true, true, PlayMode.FULL, 777L + seed)
            val g = GameSim(setup)
            val rng = Random(seed)
            val tricks = Playbook.offense.filter { it.trick != null }
            var steps = 0
            var fakeTries = 0; var kickChoices = 0
            while (!g.isOver && steps++ < 4000) {
                when (g.pending()) {
                    is Pending.OffenseCall -> {
                        val play = if (rng.nextInt(4) == 0) tricks.random(rng) else Playbook.offense.random(rng)
                        g.submitOffense(play.id, rng.nextBoolean(), Tempo.NORMAL, rng.nextInt(5, 30))
                    }
                    is Pending.DefenseCall -> g.submitDefense(Playbook.defense.random(rng).id, rng.nextInt(5, 30))
                    is Pending.FourthDown -> {
                        val c = if (rng.nextBoolean()) listOf(FourthDownChoice.FAKE_PUNT, FourthDownChoice.FAKE_FIELD_GOAL).random(rng) else FourthDownChoice.entries.random(rng)
                        if (c.isFake) fakeTries++
                        g.decideFourth(c)
                    }
                    is Pending.Pat -> g.decidePat(PatChoice.entries.random(rng))
                    is Pending.Kickoff -> { kickChoices++; g.decideKickoff(KickoffChoice.entries.random(rng)) }
                    is Pending.PuntReturn, is Pending.KickReturn, is Pending.IceKicker -> g.simNext(false)
                    Pending.Auto -> g.simNext(withAnimation = false)
                    Pending.Over -> {}
                }
            }
            assertTrue(g.isOver, "game $seed finished")
            assertTrue(fakeTries > 0 && kickChoices > 0, "exercised fakes ($fakeTries) and kickoff choices ($kickChoices)")
            val again = GameSim.replay(setup, g.actions.toList())
            assertTrue(again.homeScore == g.homeScore && again.awayScore == g.awayScore && again.log == g.log, "game $seed replays the same")
        }
    }
}
