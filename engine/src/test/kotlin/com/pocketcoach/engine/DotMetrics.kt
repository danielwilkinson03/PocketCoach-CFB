package com.pocketcoach.engine

import com.pocketcoach.engine.sim.*
import kotlin.math.abs

/**
 * Measures the three things that make dots look fake (Dec 14 2026, Daniel): receivers standing still waiting for the
 * ball, ball carriers stepping out of bounds with nobody near them, and ball carriers slowing down and waiting for the
 * tackler to arrive.
 */
class DotMetrics {
    var plays = 0
    var catches = 0; var stalledCatches = 0
    val stalledByRoute = HashMap<String, Int>(); val catchesByRoute = HashMap<String, Int>()
    var oob = 0; var oobLonely = 0; val oobGaps = ArrayList<Float>()
    var tackles = 0; var waited = 0; val waitTimes = ArrayList<Float>()
    var otherRecvFrames = 0; var otherRecvStill = 0
    var dumped = 0
    var dumpDir: java.io.File? = null
    private fun dump(kind: String, r: PlayResult) {
        val d = dumpDir ?: return
        if (dumped >= 40) return
        dumped++
        d.mkdirs()
        java.io.File(d, "${kind}_$dumped.json").writeText(kotlinx.serialization.json.Json.encodeToString(PlayAnim.serializer(), r.anim!!).let { "{\"text\":" + kotlinx.serialization.json.JsonPrimitive(r.text).toString() + ",\"anim\":" + it + "}" })
    }
    val waitedBy = HashMap<String, Int>()
    val examples = HashMap<String, MutableList<String>>()
    private fun ex(k: String, v: String) { examples.getOrPut(k) { mutableListOf() }.let { if (it.size < 8) it += v } }

    private fun at(t: Track, i: Int) = t.points[i.coerceIn(0, t.points.size - 1)]
    private fun speed(t: Track, i: Int, dt: Float) = at(t, i).dist(at(t, i - 1)) / dt
    private fun nearestDef(a: PlayAnim, i: Int, p: Pt) = a.tracks.filter { !it.offense }.minOf { at(it, i).dist(p) }

    fun catchFrame(a: PlayAnim, hl: Track): Int? {
        var wasFar = false
        for (i in a.ball.indices) {
            val d = a.ball[i].dist(at(hl, i))
            if (d > 3f) wasFar = true
            if (wasFar && d < 1f && i > 5) return i
        }
        return null
    }

    fun add(r: PlayResult, ballOn: Int) {
        val a = r.anim ?: return
        plays++
        val hl = a.tracks.firstOrNull { it.highlight } ?: return
        val whistle = (a.frameCount - 1 - 10).coerceAtLeast(1)
        val td = ballOn + r.yards >= 100
        val passLike = r.type == PlayType.PASS_COMPLETE || r.type == PlayType.INCOMPLETE
        var cf: Int? = null
        if (passLike && !r.text.contains("throws it away") && !r.text.contains("off target")) {
            cf = catchFrame(a, hl)
            if (cf != null) {
                catches++
                // How long he stood (under 1.5 yd/s) right before the ball got there.
                var k = cf; var still = 0
                while (k > 1 && speed(hl, k, a.dt) < 1.5f) { still++; k-- }
                val route = Regex("on the ([a-z &-]+)[,.!]").find(r.text)?.groupValues?.get(1) ?: "?"
                catchesByRoute.merge(route, 1, Int::plus)
                if (still * a.dt >= 0.4f) { stalledCatches++; stalledByRoute.merge(route, 1, Int::plus); ex("stalled", "${"%.1f".format(still * a.dt)}s ${r.text}"); if (stalledCatches % 40 == 1) dump("stall", r) }
                // Other receivers still running routes: how often are they standing around while the ball is up?
                val tgtStart = a.tracks.filter { it.offense && it.label in setOf("WR", "TE", "RB") && it !== hl }
                for (o in tgtStart) for (i in 12..cf) { otherRecvFrames++; if (speed(o, i, a.dt) < 1f) otherRecvStill++ }
            }
        }
        val carried = r.type == PlayType.RUN || r.type == PlayType.PASS_COMPLETE || r.type == PlayType.SCRAMBLE
        if (!carried || td) return
        val from = if (r.type == PlayType.PASS_COMPLETE) (cf ?: return) + 2 else 3
        if (r.outOfBounds) {
            oob++
            val out = (from until a.frameCount).firstOrNull { abs(at(hl, it).x) >= 25.5f } ?: whistle
            val gap = nearestDef(a, out, at(hl, out))
            oobGaps += gap
            if (gap > 4f) { oobLonely++; ex("lonely oob", "%.1f ".format(gap) + r.text); if (oobLonely % 25 == 1) dump("oob", r) }
        } else {
            tackles++
            // Slowing down with nobody touching him (no defender within 1.5 yd) in the 2 s before the whistle. Behind the
            // line a back really does slow down to wait for his blocks, so it only counts once he's through it.
            var w = 0
            for (i in maxOf(from + 2, whistle - 20)..whistle) {
                if (at(hl, i).y > 1.5f && speed(hl, i, a.dt) < speed(hl, i - 1, a.dt) - 0.25f && nearestDef(a, i, at(hl, i)) > 1.5f) w++
            }
            waitTimes += w * a.dt
            if (w * a.dt >= 0.3f) { waited++; waitedBy.merge(r.text.substringBefore(":"), 1, Int::plus); ex("waited", "${"%.1f".format(w * a.dt)}s ${r.text}"); if (waited % 40 == 1) dump("wait", r) }
        }
    }

    fun pct(n: Int, d: Int) = if (d == 0) 0.0 else n * 100.0 / d

    fun report() {
        println("DOTS plays=$plays")
        println("DOTS catches=$catches stalled>=0.4s=$stalledCatches (${"%.1f".format(pct(stalledCatches, catches))}%)")
        for ((k, v) in stalledByRoute.entries.sortedByDescending { it.value }) println("DOTS   stalled route $k: $v of ${catchesByRoute[k]}")
        println("DOTS other receivers standing while ball is live: ${"%.1f".format(pct(otherRecvStill, otherRecvFrames))}% of frames")
        println("DOTS oob=$oob lonely(>4yd)=$oobLonely (${"%.1f".format(pct(oobLonely, oob))}%) avgGap=${"%.1f".format(oobGaps.average())}")
        println("DOTS tackles=$tackles slowed-untouched>=0.3s=$waited (${"%.1f".format(pct(waited, tackles))}%) avgWait=${"%.2f".format(waitTimes.average())}")
        println("DOTS   slowed by play: " + waitedBy.entries.sortedByDescending { it.value }.take(14).joinToString { "${it.key} ${it.value}" })
        for ((k, v) in examples) for (e in v) println("DOTS e.g. $k: $e")
    }
}
