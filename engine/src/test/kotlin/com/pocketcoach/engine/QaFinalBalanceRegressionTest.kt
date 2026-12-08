package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.season.Postseason
import com.pocketcoach.engine.sim.TeamFactory
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Final QA balance pass: the country keeps the data pack's level and spread through the offseason (no inflation,
 * no squeeze to the middle).
 */
class QaFinalBalanceRegressionTest {
    private val pack = DataPackLoader.load()

    /** Real-roster players start with growth room by class: upperclassmen have used most of theirs. */
    @Test
    fun upperclassmenStartCloserToTheirCeiling() {
        val room = mutableMapOf<String, MutableList<Int>>()
        for (info in pack.teams.take(40)) {
            for (p in TeamFactory.aiRoster(info, 7L, pack.season).players) {
                val key = if (p.fifthYear) "5th" else p.year.name
                room.getOrPut(key) { mutableListOf() } += (p.potential - p.overall).coerceAtLeast(0)
            }
        }
        val avg = room.mapValues { it.value.average() }
        println("growth room by class: $avg")
        assertTrue(avg.getValue("5th") == 0.0, "fifth-year seniors have no growth left: $avg")
        assertTrue(avg.getValue(ClassYear.FR.name) > avg.getValue(ClassYear.SO.name) + 2, "freshmen have the most room: $avg")
        assertTrue(avg.getValue(ClassYear.SO.name) > avg.getValue(ClassYear.JR.name) + 1, "then sophomores: $avg")
        assertTrue(avg.getValue(ClassYear.JR.name) > avg.getValue(ClassYear.SR.name), "then juniors: $avg")
        assertTrue(avg.getValue(ClassYear.SR.name) < 1.0, "fourth-year seniors are nearly done growing: $avg")
    }

    /**
     * The first offseason used to lift the whole country about three points (mean 75.7 to 78.7), weak schools most,
     * shrinking the spread from 7.0 to 6.0. Now the level carries over and small schools don't catch up for free.
     */
    @Test
    fun theFirstOffseasonKeepsTheCountrysLevel() {
        val r = LeagueMeasure.run(2, seed = 21L)
        val (m0, sd0) = r.ratingSpread(0)
        val (m1, sd1) = r.ratingSpread(1)
        val bottom = r.seasons.map { s -> s.rating.values.sorted().take(10).average() }
        fun power(id: String) = pack.teams.first { it.id == id }.conference in Postseason.POWER4
        fun change(p4: Boolean) = r.seasons[0].rating.keys.filter { power(it) == p4 }.map { r.seasons[1].rating[it]!! - r.seasons[0].rating[it]!! }.average()
        println("mean %.2f -> %.2f, sd %.2f -> %.2f, bottom 10 $bottom, Power 4 change %.2f, others %.2f".format(m0, m1, sd0, sd1, change(true), change(false)))
        assertTrue(kotlin.math.abs(m1 - m0) <= 1.0, "national average holds: $m0 -> $m1")
        // Elite rosters lose juniors to the NFL draft and only reload with freshmen, so the spread still dips (7.0 to
        // about 6.3; it used to fall to 6.0 and keep shrinking).
        assertTrue(kotlin.math.abs(sd1 - sd0) <= 0.85, "spread holds: $sd0 -> $sd1")
        assertTrue(bottom[1] <= 65.0, "the bottom ten stay near their start: $bottom")
        assertTrue(change(false) - change(true) <= 1.5, "smaller schools don't gain much more than the Power 4: ${change(false)} vs ${change(true)}")
    }
}
