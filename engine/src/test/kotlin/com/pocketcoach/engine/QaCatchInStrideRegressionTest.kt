package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.DefLook
import com.pocketcoach.engine.sim.OffenseCall
import com.pocketcoach.engine.sim.PlayAnim
import com.pocketcoach.engine.sim.PlayContext
import com.pocketcoach.engine.sim.PlayResolver
import com.pocketcoach.engine.sim.PlayType
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.Track
import com.pocketcoach.engine.sim.TeamFactory
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Dec 13 2026, Daniel: "they're routinely stopping and then catching the ball or getting wide open and dropping it.
 * I want it to look just like actual game dot replays." Receivers stood still for about a second before nearly every
 * catch (even on go routes), and an off-target throw was drawn hitting him in the hands like a drop.
 */
class QaCatchInStrideRegressionTest {
    private val pack = DataPackLoader.load()
    private val home = TeamFactory.aiTeam(pack.teams.first { it.id == "ohio-state" }, 1L, 2026, idBase = 100_000)
    private val away = TeamFactory.aiTeam(pack.teams.first { it.id == "michigan" }, 1L, 2026, idBase = 200_000)

    /** Frame where the ball reaches the highlighted receiver after being thrown. */
    private fun catchFrame(a: PlayAnim, hl: Track): Int? {
        var wasFar = false
        for (i in a.ball.indices) {
            val d = a.ball[i].dist(hl.points[minOf(i, hl.points.size - 1)])
            if (d > 3f) wasFar = true
            if (wasFar && d < 1f && i > 5) return i
        }
        return null
    }

    private fun speed(t: Track, i: Int, dt: Float) = t.points[minOf(i, t.points.size - 1)].dist(t.points[minOf(i - 1, t.points.size - 1)]) / dt

    @Test
    fun receiversCatchInStrideAndDropsAreContested() {
        val breaking = setOf("go", "post", "slant", "dig", "drag", "seam", "deep cross", "shallow", "wheel", "in", "corner", "screen", "tunnel", "bubble", "quick out", "flat")
        var breakingCatches = 0; var breakingStopped = 0
        var drops = 0; var openDrops = 0; var breakups = 0; var incompletions = 0
        var offTarget = 0; var offTargetInHands = 0
        val resolver = PlayResolver(Random(7))
        for (op in Playbook.offense) for (dp in Playbook.defense) {
            if (op.run != null) continue
            val ctx = PlayContext(home, away, OffenseCall(op, false), dp, ballOn = 35, down = 1, distance = 10, hostileCrowd = 0.2)
            val r = resolver.resolve(ctx, DefLook.of(dp.category, emptySet()))
            val a = r.anim ?: continue
            val hl = a.tracks.firstOrNull { it.highlight } ?: continue
            if (r.type == PlayType.INCOMPLETE && !r.text.contains("throws it away")) {
                incompletions++
                when {
                    r.text.contains("dropped") -> {
                        drops++
                        val cf = catchFrame(a, hl)
                        val screen = r.text.contains("Screen")
                        if (cf != null && !screen && a.tracks.filter { !it.offense }.minOf { it.points[minOf(cf, it.points.size - 1)].dist(hl.points[minOf(cf, hl.points.size - 1)]) } > 5f) openDrops++
                    }
                    r.text.contains("broken up") -> breakups++
                    r.text.contains("off target") -> {
                        offTarget++
                        // The ball never comes within a yard of him while it's in the air.
                        if (catchFrame(a, hl)?.let { cf -> a.ball[cf].dist(a.ball[cf - 1]) > 0.5f } == true) offTargetInHands++
                    }
                }
            }
            if (r.type != PlayType.PASS_COMPLETE) continue
            val route = Regex("on the ([a-z &-]+),").find(r.text)?.groupValues?.get(1) ?: continue
            if (route !in breaking) continue
            val cf = catchFrame(a, hl) ?: continue
            breakingCatches++
            if (speed(hl, cf, a.dt) < 2f && speed(hl, cf - 3, a.dt) < 2f) breakingStopped++
        }
        println("INSTRIDE breaking-route catches=$breakingCatches stopped=$breakingStopped incompletions=$incompletions drops=$drops (open $openDrops) breakups=$breakups offTarget=$offTarget (in hands $offTargetInHands)")
        assertTrue(breakingCatches > 300, "too few catches measured: $breakingCatches")
        assertTrue(breakingStopped * 100 < breakingCatches * 8, "receivers standing still at the catch on breaking routes: $breakingStopped of $breakingCatches")
        // Real FBS: roughly one incompletion in eight is a drop and one in four or five is a breakup.
        assertTrue(drops * 100 in incompletions * 5..incompletions * 20, "drop share off: $drops of $incompletions")
        assertTrue(breakups * 100 in incompletions * 10..incompletions * 35, "breakup share off: $breakups of $incompletions")
        assertTrue(openDrops * 100 <= drops * 10, "too many drops with nobody near: $openDrops of $drops")
        // Most misses are visibly wide. Some are overthrows, which from above do pass over his head on the way out.
        assertTrue(offTargetInHands * 100 <= offTarget * 40, "off-target throws drawn hitting his hands: $offTargetInHands of $offTarget")
    }
}
