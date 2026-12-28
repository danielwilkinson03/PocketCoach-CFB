package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.sim.*
import kotlin.math.abs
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
            "edge" -> for (e in listOf(-1.0, 0.0, 1.0)) { val t = table(4, e); println("edge $e RUN ${t["RUN"]}\n          PASS ${t["PASS"]}") }
            "talent" -> for ((o, d) in listOf("texas" to "kent-state", "ohio-state" to "michigan", "kent-state" to "texas", "kent-state" to "kent-state")) {
                val t = table(3, 0.0, o, d); println("$o v $d RUN ${t["RUN"]}\n          PASS ${t["PASS"]}") }
            "games" -> println(RealismMeasure.measure(a.getOrElse(1) { "200" }.toInt()))
        }
    }
}
