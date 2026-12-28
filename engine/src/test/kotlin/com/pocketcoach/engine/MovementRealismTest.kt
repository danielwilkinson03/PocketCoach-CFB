package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.DefLook
import com.pocketcoach.engine.sim.OffenseCall
import com.pocketcoach.engine.sim.PlayAnim
import com.pocketcoach.engine.sim.PlayContext
import com.pocketcoach.engine.sim.PlayResolver
import com.pocketcoach.engine.sim.PlayResult
import com.pocketcoach.engine.sim.PlayType
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.Pt
import com.pocketcoach.engine.sim.TeamFactory
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Checks that the dots look like a real play, not just that they move smoothly:
 * coverage stays close to receivers (separation like real college football), ball carriers are brought down
 * by a defender who is actually there, and nobody runs sideways out of bounds with nobody chasing him.
 */
class MovementRealismTest {
    private val pack = DataPackLoader.load()
    private val home = TeamFactory.aiTeam(pack.teams.first { it.id == "ohio-state" }, 1L, 2026, idBase = 100_000)
    private val away = TeamFactory.aiTeam(pack.teams.first { it.id == "michigan" }, 1L, 2026, idBase = 200_000)

    class Stats {
        val sepDeep = ArrayList<Float>(); val sepMid = ArrayList<Float>(); val sepShort = ArrayList<Float>()
        val sepIncomplete = ArrayList<Float>()
        val tackleGap = ArrayList<Float>(); val oobGap = ArrayList<Float>()
        val oobAngle = ArrayList<Float>()
        val lonelyCuts = ArrayList<String>()
        val examples = HashMap<String, MutableList<String>>()
        fun ex(k: String, v: String) { examples.getOrPut(k) { mutableListOf() }.let { if (it.size < 6) it += v } }
        var plays = 0
    }

    private fun catchFrame(a: PlayAnim, target: List<Pt>): Int? {
        var wasFar = false
        for (i in a.ball.indices) {
            val d = a.ball[i].dist(target[minOf(i, target.size - 1)])
            if (d > 3f) wasFar = true
            if (wasFar && d < 1.0f && i > 5) return i
        }
        return null
    }

    private fun nearestDef(a: PlayAnim, i: Int, p: Pt) =
        a.tracks.filter { !it.offense }.minOf { it.points[minOf(i, it.points.size - 1)].dist(p) }

    private fun measure(r: PlayResult, ballOn: Int, s: Stats) {
        val a = r.anim ?: return
        s.plays++
        val hl = a.tracks.firstOrNull { it.highlight } ?: return
        val whistle = (a.frameCount - 1 - 10).coerceAtLeast(0)
        val td = ballOn + r.yards >= 100
        if (r.type == PlayType.PASS_COMPLETE || r.type == PlayType.INCOMPLETE) {
            val cf = catchFrame(a, hl.points)
            // An off-target ball never reaches him, so there's no catch point to measure.
            if (cf != null && !r.text.contains("throws it away") && !r.text.contains("off target")) {
                val sep = nearestDef(a, cf, hl.points[cf])
                val depth = hl.points[cf].y
                when {
                    r.type == PlayType.INCOMPLETE -> s.sepIncomplete += sep
                    depth >= 15f -> s.sepDeep += sep
                    depth >= 6f -> s.sepMid += sep
                    else -> s.sepShort += sep
                }
                if (sep > 7f) s.ex("wide open", "%.1f ".format(sep) + r.text)
            }
        }
        if ((r.type == PlayType.RUN || r.type == PlayType.PASS_COMPLETE || r.type == PlayType.SCRAMBLE) && !td) {
            val ball = a.ball[whistle]
            val gap = nearestDef(a, whistle, ball)
            if (r.outOfBounds) s.oobGap += gap else s.tackleGap += gap
            if (!r.outOfBounds && gap > 5f) s.ex("no tackler", "%.1f ".format(gap) + r.text)
            if (r.outOfBounds) {
                // Direction of the last 1.5 s before going out: 90 = straight sideways, 0 = straight upfield.
                val from = a.ball[(whistle - 15).coerceAtLeast(0)]
                val d = ball - from
                val ang = Math.toDegrees(atan2(abs(d.x).toDouble(), d.y.coerceAtLeast(0.01f).toDouble())).toFloat()
                s.oobAngle += ang
                if (ang > 70f) s.ex("flat out of bounds", "%.0f ".format(ang) + r.text)
            }
        }
        // Hard cuts away from nobody: the carrier turns more than 70 degrees within 0.4 s while running fast, with no defender within 5 yards.
        if (r.type != PlayType.RUN && r.type != PlayType.PASS_COMPLETE && r.type != PlayType.SCRAMBLE) return
        val pts = hl.points
        val startAt = if (r.type == PlayType.PASS_COMPLETE) (catchFrame(a, pts) ?: whistle) + 3 else 4
        for (i in maxOf(4, startAt) until minOf(whistle, pts.size - 4)) {
            val v0 = pts[i] - pts[i - 4]; val v1 = pts[i + 4] - pts[i]
            val l0 = Math.hypot(v0.x.toDouble(), v0.y.toDouble()); val l1 = Math.hypot(v1.x.toDouble(), v1.y.toDouble())
            if (l0 < 2.4 || l1 < 2.4) continue
            val cos = (v0.x * v1.x + v0.y * v1.y) / (l0 * l1)
            if (cos < 0.34 && pts[i].y > 2f && nearestDef(a, i, pts[i]) > 5f) { s.lonelyCuts += r.text; break }
        }
    }

    private fun pct(l: List<Float>, over: Float) = if (l.isEmpty()) 0.0 else l.count { it > over } * 100.0 / l.size
    private fun avg(l: List<Float>) = if (l.isEmpty()) 0.0 else l.average()

    fun run(seeds: Int = 3): Stats {
        val s = Stats()
        for (seed in 1..seeds) {
            val resolver = PlayResolver(Random(seed * 101))
            // A goal line front at midfield really does leave people wide open, so it doesn't count here.
            for (op in Playbook.offense) for (dp in Playbook.defense.filter { it.category != com.pocketcoach.engine.sim.DefCall.GOAL_LINE }) for (flip in listOf(false, true)) {
                val ctx = PlayContext(home, away, OffenseCall(op, flip), dp, ballOn = 35, down = 1, distance = 10,
                    hostileCrowd = 0.2)
                measure(resolver.resolve(ctx, DefLook.of(dp.category, emptySet())), 35, s)
            }
        }
        return s
    }

    @Test
    fun playsLookLikeRealFootball() {
        val s = run()
        val f = { l: List<Float> -> "n=${l.size} avg=${"%.1f".format(avg(l))} >4yd=${"%.0f".format(pct(l, 4f))}% >7yd=${"%.0f".format(pct(l, 7f))}%" }
        println("MOVEMENT plays=${s.plays}")
        println("MOVEMENT separation at catch, short: ${f(s.sepShort)}")
        println("MOVEMENT separation at catch, 6-15: ${f(s.sepMid)}")
        println("MOVEMENT separation at catch, deep: ${f(s.sepDeep)}")
        println("MOVEMENT separation on incompletions: ${f(s.sepIncomplete)}")
        println("MOVEMENT nearest defender at tackle: n=${s.tackleGap.size} avg=${"%.1f".format(avg(s.tackleGap))} >2.5=${"%.0f".format(pct(s.tackleGap, 2.5f))}% >5=${"%.0f".format(pct(s.tackleGap, 5f))}%")
        println("MOVEMENT nearest defender going out of bounds: n=${s.oobGap.size} avg=${"%.1f".format(avg(s.oobGap))} >5=${"%.0f".format(pct(s.oobGap, 5f))}%")
        println("MOVEMENT angle going out of bounds: avg=${"%.0f".format(avg(s.oobAngle))} >70deg=${"%.0f".format(pct(s.oobAngle, 70f))}%")
        println("MOVEMENT lonely hard cuts: ${s.lonelyCuts.size} e.g. ${s.lonelyCuts.take(5)}")
        for ((k, v) in s.examples) println("MOVEMENT e.g. $k: $v")
        // Real targets (NFL Next Gen Stats style): about 2-3 yards of separation at the catch, a deep ball is
        // contested, and "wide open" (7+ yards) is rare and mostly screens.
        assertTrue(avg(s.sepDeep) < 4.0 && pct(s.sepDeep, 7f) < 5.0, "deep receivers too open: ${f(s.sepDeep)}")
        assertTrue(avg(s.sepMid) < 4.0 && pct(s.sepMid, 7f) < 5.0, "intermediate receivers too open: ${f(s.sepMid)}")
        assertTrue(avg(s.sepIncomplete) < 3.5, "defender not near incompletions: ${f(s.sepIncomplete)}")
        // Somebody actually makes the tackle, and somebody runs him out of bounds.
        assertTrue(avg(s.tackleGap) < 2.5 && pct(s.tackleGap, 5f) < 3.0, "tackles with no defender near")
        assertTrue(avg(s.oobGap) < 4.0 && pct(s.oobGap, 5f) < 5.0, "out of bounds with nobody chasing")
        assertTrue(avg(s.oobAngle) < 60.0, "runs go out of bounds too flat")
        assertTrue(s.lonelyCuts.size < s.plays / 100, "hard cuts away from nobody: ${s.lonelyCuts.size}")
    }
}
