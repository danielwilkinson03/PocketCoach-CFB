package com.pocketcoach.engine

import com.pocketcoach.engine.sim.DefCall
import com.pocketcoach.engine.sim.Playbook
import com.pocketcoach.engine.sim.PlayType
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The live snap: same dice give the same play, both sides of the field play alike, and calls and talent matter. */
class SnapEngineTest {
    private val off = SnapMeasure.team("texas", 100_000)
    private val def = SnapMeasure.team("texas", 200_000)
    private val regular = setOf(DefCall.BASE_ZONE, DefCall.TWO_DEEP, DefCall.MAN_PRESS, DefCall.BLITZ)

    @Test
    fun recordingTheDotsNeverChangesThePlay() {
        for ((i, p) in Playbook.offense.withIndex()) {
            val d = Playbook.defense[i % Playbook.defense.size]
            val a = SnapMeasure.snap(Random(i), off, def, p, d, i % 2 == 0, anim = false)
            val b = SnapMeasure.snap(Random(i), off, def, p, d, i % 2 == 0, anim = true)
            assertEquals(a.copy(anim = null), b.copy(anim = null), "${p.id} vs ${d.id}")
        }
    }

    /** Corners once crossed the field to the wrong zone when a play was flipped, and deep throws went for 40 a snap. */
    @Test
    fun flippedPlaysGainAboutTheSame() {
        val sum = DoubleArray(2)
        val rng = Random(3)
        var n = 0
        for (p in Playbook.offense) for (d in Playbook.defense) {
            if (p.trick != null || d.category !in regular) continue
            n++
            for (f in 0..1) sum[f] += SnapMeasure.snap(rng, off, def, p, d, f == 1).let { if (it.type == PlayType.INTERCEPTION || it.type == PlayType.INCOMPLETE) 0 else it.yards }.toDouble()
        }
        assertTrue(abs(sum[0] - sum[1]) / n < 1.0, "right ${sum[0] / n} left ${sum[1] / n} yards a play")
    }

    @Test
    fun theDefensiveCallMatters() {
        val t = SnapMeasure.table(12) // a rare call like prevent needs this many to rise above luck
        fun ypp(o: String, d: String) = t.getValue("$o|$d").ypp
        assertTrue(ypp("INSIDE_RUN", "TWO_DEEP") > ypp("INSIDE_RUN", "RUN_STUFF") + 1.0, "a light box should be easier to run on")
        assertTrue(ypp("DEEP_SHOT", "BLITZ") > ypp("DEEP_SHOT", "PREVENT"), "deep shots should beat a blitz more than prevent")
        val long = { d: String -> t.getValue("DEEP_SHOT|$d").let { it.big.toDouble() / it.n } }
        assertTrue(long("BLITZ") > long("PREVENT") * 3, "prevent should take away the long ball a blitz gives up")
        assertTrue(ypp("SCREEN", "BLITZ") > ypp("SCREEN", "MAN_PRESS"), "screens should beat the blitz")
        assertTrue(ypp("QUICK_PASS", "RUN_STUFF") > ypp("QUICK_PASS", "MAN_PRESS"), "quick throws should beat a loaded box")
    }

    @Test
    fun betterPlayersMoveTheBallBetter() {
        val good = SnapMeasure.table(1, off = "texas", def = "kent-state")
        val bad = SnapMeasure.table(1, off = "kent-state", def = "texas")
        for (k in listOf("RUN", "PASS")) assertTrue(good.getValue(k).ypp > bad.getValue(k).ypp + 2.0, "$k ${good.getValue(k).ypp} vs ${bad.getValue(k).ypp}")
    }
}
