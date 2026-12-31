package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.DefLook
import com.pocketcoach.engine.sim.OffenseCall
import com.pocketcoach.engine.sim.PlayContext
import com.pocketcoach.engine.sim.PlayResolver
import com.pocketcoach.engine.sim.PlayType
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.TeamFactory
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/** Checks that play movement looks like football: no teleporting, no end-of-play swarm, the ball ends where the result says. */
class AnimationRealismTest {
    private val pack = DataPackLoader.load()
    private val home = TeamFactory.aiTeam(pack.teams.first { it.id == "ohio-state" }, 1L, 2026, idBase = 100_000)
    private val away = TeamFactory.aiTeam(pack.teams.first { it.id == "michigan" }, 1L, 2026, idBase = 200_000)

    @Test
    fun everyPlayAgainstEveryDefenseMovesRealistically() {
        val resolver = PlayResolver(Random(7))
        var plays = 0
        var swarmTotal = 0
        var worstSpeed = 0f
        for (op in Playbook.offense) for (dp in Playbook.defense) for (flip in listOf(false, true)) {
            val ctx = PlayContext(home, away, OffenseCall(op, flip), dp, ballOn = 35, down = 1, distance = 10,
                hostileCrowd = 0.2)
            val r = resolver.resolve(ctx, DefLook.of(dp.category, emptySet()))
            val a = r.anim ?: continue
            plays++
            // This also caught a scramble that ran out of recording time 60 yards downfield and was ruled a throwaway.
            // 1) No teleporting: nobody covers more than 1.25 yards in a tenth of a second (12.5 yd/s).
            for (t in a.tracks) for (i in 1 until t.points.size) {
                val d = t.points[i].dist(t.points[i - 1])
                if (d > worstSpeed) worstSpeed = d
                assertTrue(d <= 1.25f, "${op.id} vs ${dp.id}: ${t.label} jumped $d yd in one frame at $i/${t.points.size} hl=${t.highlight} ${t.points.subList(maxOf(0,i-3), minOf(t.points.size,i+3))} (${r.text})")
            }
            // 2) No swarm: in the last second, players far from the ball don't all converge on it.
            val ball = a.ball.last()
            val back = (a.frameCount - 1 - 10).coerceAtLeast(0)
            val zoomers = a.tracks.count { it.points.last().dist(ball) < 3f && it.points[back].dist(ball) > 8f }
            swarmTotal += zoomers
            assertTrue(zoomers <= 3, "${op.id} vs ${dp.id}: $zoomers players converged on the ball at the end (${r.text})")
            // 3) The ball ends where the result says (runs and completions).
            if (r.type == PlayType.RUN || r.type == PlayType.PASS_COMPLETE || r.type == PlayType.SCRAMBLE) {
                val td = 35 + r.yards >= 100
                if (!td) assertTrue(abs(ball.y - r.yards) < 1.6f, "${op.id} vs ${dp.id}: ball ended at ${ball.y}, result ${r.yards} (${r.text})")
            }
        }
        println("Checked $plays animated plays. Avg players converging on the ball in the last second: ${swarmTotal.toDouble() / plays}. Fastest frame step: $worstSpeed yd")
        assertTrue(swarmTotal.toDouble() / plays < 1.0, "average converging players")
    }
}
