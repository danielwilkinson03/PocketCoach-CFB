package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.*
import kotlin.random.Random

/**
 * Measures what happens on single snaps (no clock, no score): gains by concept and by defensive call, how much the call
 * matters, and how the dots move, for comparing with published tracking numbers (see docs/design/play-movement.md).
 * Used by [SnapEngineTest]; `SNAP_TABLE=1` there prints the full tables.
 */
object SnapMeasure {
    private val pack = DataPackLoader.load()
    fun team(id: String, base: Int, seed: Long = 1L) = TeamFactory.aiTeam(pack.teams.first { it.id == id }, seed, 2026, idBase = base)

    class Tally {
        var n = 0; var yds = 0.0; var att = 0; var comp = 0; var ints = 0; var sacks = 0; var drop = 0; var big = 0; var scr = 0; var neg = 0
        var compYds = 0.0; var oob = 0; var fum = 0; var press = 0; var stuff = 0; var sq = 0.0
        fun add(r: PlayResult) {
            if (r.type == PlayType.PENALTY && r.durationSeconds == 0) return
            n++; val y = if (r.type == PlayType.INTERCEPTION || r.type == PlayType.INCOMPLETE || r.type == PlayType.PENALTY) 0 else r.yards
            yds += y; sq += y.toDouble() * y; if (y >= 20) big++; if (y < 0) neg++; if (y <= 0) stuff++
            if (r.outOfBounds) oob++
            if (r.film?.pressured == true) press++
            when (r.type) {
                PlayType.PASS_COMPLETE -> { att++; comp++; drop++; compYds += y }
                PlayType.INCOMPLETE -> { att++; drop++ }
                PlayType.INTERCEPTION -> { att++; ints++; drop++ }
                PlayType.SACK -> { sacks++; drop++ }
                PlayType.SCRAMBLE -> { scr++; drop++ }
                PlayType.FUMBLE_LOST -> fum++
                else -> {}
            }
        }
        private fun p(a: Int, b: Int) = if (b == 0) 0.0 else a * 100.0 / b
        val ypp get() = yds / n.coerceAtLeast(1)
        val compPct get() = p(comp, att)
        val sackPct get() = p(sacks, drop)
        val intPct get() = p(ints, att)
        override fun toString() = "n=%d ypp=%.2f comp=%.1f%% ypa=%.1f int=%.1f%% sack=%.1f%% press=%.0f%% scr=%.1f%% 20+=%.1f%% loss=%.1f%% <=0=%.1f%% oob=%.1f%% fum=%.1f%%".format(
            n, ypp, compPct, if (att > 0) compYds / att else 0.0, intPct, sackPct, p(press, drop), p(scr, drop), p(big, n), p(neg, n), p(stuff, n), p(oob, n), p(fum, n))
    }

    fun snap(rng: Random, off: GameTeam, def: GameTeam, play: OffPlay, d: DefPlay, flip: Boolean, ballOn: Int = 35, down: Int = 1, dist: Int = 10, edge: Double = 0.0, anim: Boolean = false) =
        PlayResolver(rng).resolve(
            PlayContext(off, def, OffenseCall(play, flip), d, ballOn, down, dist, 0.0, withAnimation = anim, preSnapEdge = edge),
            DefLook.of(d.category, emptySet()))

    /** Every play against every regular call. Keys: concept, "design|def", "concept|category". */
    fun table(rounds: Int, edge: Double = 0.0, off: String = "texas", def: String = "texas"): Map<String, Tally> {
        val o = team(off, 100_000); val d = team(def, 200_000)
        val out = linkedMapOf<String, Tally>()
        val rng = Random(5)
        for (r in 0 until rounds) for (p in Playbook.offense) for (dp in Playbook.defense) {
            if (p.trick != null) continue
            val res = snap(rng, o, d, p, dp, r % 2 == 1, edge = edge)
            if (dp.category == DefCall.BASE_ZONE || dp.category == DefCall.TWO_DEEP || dp.category == DefCall.MAN_PRESS || dp.category == DefCall.BLITZ) {
                out.getOrPut(p.concept.name) { Tally() }.add(res)
                out.getOrPut(if (p.isPass) "PASS" else "RUN") { Tally() }.add(res)
            }
            out.getOrPut(p.concept.name + "|" + dp.category.name) { Tally() }.add(res)
            out.getOrPut(p.design + "|" + dp.id) { Tally() }.add(res)
        }
        return out
    }

    @JvmStatic
    fun main(a: Array<String>) {
        when (a.getOrElse(0) { "table" }) {
            "table" -> {
                val t0 = System.nanoTime()
                val t = table(a.getOrElse(1) { "4" }.toInt())
                println("seconds ${(System.nanoTime() - t0) / 1e9}")
                for ((k, v) in t) if (!k.contains("|")) println("%-14s %s".format(k, v))
                println("%-14s".format("ypp") + DefCall.entries.joinToString("") { "%11s".format(it.name) })
                for (c in OffConcept.entries) if (c != OffConcept.TRICK) println("%-14s".format(c.name) + DefCall.entries.joinToString("") { d -> t[c.name + "|" + d.name]?.let { "%11.2f".format(it.ypp) } ?: "" })
            }
            "designs" -> {
                val t = table(a.getOrElse(1) { "20" }.toInt())
                for (d in Playbook.offense.map { it.design }.distinct()) {
                    if (t["$d|c3_sky"] == null) continue
                    println("%-14s".format(d) + listOf("c3_sky", "c2_zone", "tampa2", "c4", "c1_press", "c1_robber", "2_man", "c0_blitz", "fire_zone", "nickel_blitz", "pinch", "robber_44", "prevent").joinToString("") { "%7.1f".format(t["$d|$it"]!!.ypp) })
                }
            }
            // One design against one call, many times, both ways round: "one <play> <def> [n]".
            "one" -> {
                val o = team("texas", 100_000); val d = team("texas", 200_000); val dp = Playbook.defense.first { it.id == a[2] }
                for (pl in Playbook.offense.filter { it.design == a[1] }) for (flip in listOf(false, true)) {
                    val t = Tally(); val rng = Random(9); repeat(a.getOrElse(3) { "300" }.toInt()) { t.add(snap(rng, o, d, pl, dp, flip)) }
                    println("%-24s flip=%-5s %s".format(pl.id, flip, t))
                }
            }
            "edge" -> for (e in listOf(-1.0, 0.0, 1.0)) { val t = table(4, e); println("edge $e RUN ${t["RUN"]}\n          PASS ${t["PASS"]}") }
            "talent" -> for ((o, d) in listOf("texas" to "kent-state", "ohio-state" to "michigan", "kent-state" to "texas", "kent-state" to "kent-state")) {
                val t = table(3, 0.0, o, d); println("$o v $d RUN ${t["RUN"]}\n          PASS ${t["PASS"]}") }
            // Who makes the tackles on runs, and where; plus gains by design.
            "runs" -> {
                val o = team("texas", 100_000); val d = team("texas", 200_000); val rng = Random(3); SnapEngine.DBG = java.util.TreeMap()
                val who = sortedMapOf<String, Int>(); val hist = sortedMapOf<Int, Int>(); val by = linkedMapOf<String, Tally>()
                for (i in 0 until a.getOrElse(1) { "3" }.toInt()) for (p in Playbook.offense) for (dp in Playbook.defense) {
                    if (p.isPass || p.trick != null || dp.category == DefCall.PREVENT || dp.category == DefCall.GOAL_LINE) continue
                    val r = snap(rng, o, d, p, dp, i % 2 == 1)
                    val pos = d.players.firstOrNull { it.id == r.tacklerId }?.position?.name ?: if (r.outOfBounds) "OOB" else "TD"
                    val z = if (r.yards <= 0) "a<=0" else if (r.yards < 8) "b1-7" else if (r.yards < 20) "c8-19" else "d20+"
                    who.merge("$z $pos", 1, Int::plus); hist.merge(r.yards.coerceIn(-6, 30), 1, Int::plus)
                    by.getOrPut(p.design) { Tally() }.add(r)
                }
                val n = hist.values.sum(); println(SnapEngine.DBG!!.entries.joinToString(" ") { "${it.key}:%.1f".format(it.value * 100.0 / n) })
                println(hist.entries.joinToString(" ") { "${it.key}:%.1f".format(it.value * 100.0 / n) }); println(who.entries.joinToString(" ") { "${it.key}:%.1f".format(it.value * 100.0 / n) })
                for ((k, v) in by) println("%-16s ypp=%.1f <=0 %.0f%% 20+ %.0f%%".format(k, v.ypp, v.stuff * 100.0 / v.n, v.big * 100.0 / v.n))
            }
            // Pass plays: throw time, depth of target, result by design.
            "passes" -> {
                val o = team("texas", 100_000); val d = team("texas", 200_000); val rng = Random(3)
                val by = linkedMapOf<String, Tally>(); val hist = sortedMapOf<Int, Int>(); val how = sortedMapOf<String, Int>(); var n = 0
                SnapEngine.LOG = ArrayList()
                for (i in 0 until a.getOrElse(1) { "3" }.toInt()) for (p in Playbook.offense) for (dp in Playbook.defense) {
                    if (!p.isPass || p.trick != null || dp.category == DefCall.PREVENT || dp.category == DefCall.GOAL_LINE || dp.category == DefCall.RUN_STUFF) continue
                    val r = snap(rng, o, d, p, dp, i % 2 == 1); n++
                    if (r.type == PlayType.PENALTY) continue
                    val k = r.type.name + (if (r.type == PlayType.INCOMPLETE) " " + r.film?.miss else "")
                    how.merge(k, 1, Int::plus)
                    if (r.type == PlayType.PASS_COMPLETE) hist.merge(r.yards.coerceIn(-8, 40), 1, Int::plus)
                    by.getOrPut(p.design) { Tally() }.add(r)
                }
                println(how.entries.joinToString(" ") { "${it.key}:%.1f".format(it.value * 100.0 / n) }); println(hist.entries.joinToString(" ") { "${it.key}:%.1f".format(it.value * 100.0 / n) })
                val log = SnapEngine.LOG!!.filter { !it.screen }
                fun q(f: (SnapEngine.Companion.Log) -> Float) = log.map(f).sorted().let { l -> "mean %.2f p10 %.2f p50 %.2f p90 %.2f".format(l.average(), l[l.size / 10], l[l.size / 2], l[l.size * 9 / 10]) }
                println("time to throw ${q { it.time }}\nair yards ${q { it.air }}\nseparation at arrival ${q { it.sep }}\nyac ${q { if (it.caught) it.yac else 0f }}\ntight (<1 yd) %.1f%%".format(log.count { it.sep < 1f } * 100.0 / log.size))
                for ((k, l) in log.groupBy { it.route }.entries.sortedBy { -it.value.size }) if (l.size > 20) println("  %-14s n=%d air %.1f sep %.1f yac %.1f catch %.0f%% pressured %.0f%%".format(k, l.size, l.map { it.air }.average(), l.map { it.sep }.average(), l.filter { it.caught }.map { it.yac }.average(), l.count { it.caught } * 100.0 / l.size, l.count { it.pressured } * 100.0 / l.size))
                for ((k, v) in by) println("%-16s %s".format(k, v))
            }
            // One line per snap: result, then every track, then the ball; for drawing the play and looking at it.
            "film" -> {
                val o = team("texas", 100_000); val d = team(a.getOrElse(4) { "ohio-state" }, 200_000)
                val pl = Playbook.offense.first { it.id == a[1] || it.design == a[1] }; val dp = Playbook.defense.first { it.id == a[2] }
                for (seed in 0 until a.getOrElse(3) { "6" }.toInt()) {
                    val r = snap(Random(seed), o, d, pl, dp, a.getOrElse(5) { "" } == "flip", anim = true); val an = r.anim ?: continue
                    println(r.type.name + " " + r.yards + " " + r.text + "\t" + an.tracks.joinToString("|") { t -> t.label + ";" + (if (t.offense) 1 else 0) + ";" + t.points.joinToString(" ") { "%.2f,%.2f".format(it.x, it.y) } } +
                        "\t" + an.ball.joinToString(" ") { "%.2f,%.2f".format(it.x, it.y) })
                }
            }
            "games" -> println(RealismMeasure.measure(a.getOrElse(1) { "200" }.toInt()))
        }
    }
}
