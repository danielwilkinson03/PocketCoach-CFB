package com.pocketcoach.engine

import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.sim.Playbook
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Fixes from the QA pass before the first official release (December 31 2026). */
class QaReleaseRegressionTest {
    /** A speed option from the split gun used to gain about 28 yards a snap against a nickel blitz, with over half of them going 20 or more. */
    @Test
    fun speedOptionsBeatABlitzWithoutBreakingItEveryTime() {
        val o = SnapMeasure.team("texas", 100_000); val d = SnapMeasure.team("texas", 200_000)
        val design = Playbook.offense.first { "speed" in it.id && "option" in it.id }.design
        for ((call, mostYards, mostBig) in listOf(Triple("nickel_blitz", 9.0, 16.0), Triple("c0_blitz", 13.0, 21.0))) {
            val dp = Playbook.defense.first { it.id == call }
            val yards = Playbook.offense.filter { it.design == design }.flatMap { p ->
                val rng = Random(9)
                (0 until 300).map { SnapMeasure.snap(rng, o, d, p, dp, it % 2 == 1).yards }
            }
            val big = yards.count { it >= 20 } * 100.0 / yards.size
            println("speed option vs $call: ${yards.average()} yards, $big% go 20+")
            assertTrue(yards.average() < mostYards, "speed option vs $call gains ${yards.average()} a snap")
            assertTrue(big < mostBig, "speed option vs $call goes 20+ on $big% of snaps")
        }
    }

    @Test
    fun positionsReadRightInASentence() {
        assertEquals("an OL", Position.OL.withArticle)
        assertEquals("an LB", Position.LB.withArticle)
        assertEquals("a QB", Position.QB.withArticle)
        assertEquals("a CB", Position.CB.withArticle)
    }
}
