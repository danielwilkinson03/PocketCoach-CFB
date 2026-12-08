package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.data.RosterGen
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.sim.TeamFactory
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * December 2026 tuning left open by the final QA pass: red zone touchdowns ran about 70% (real FBS 62.1%), and the
 * country's rating spread sagged from 7.0 to about 6.0 over a career's first three seasons before recovering.
 */
class QaFinalTuningRegressionTest {
    private val pack = DataPackLoader.load()

    /** The short field: fewer red zone trips end in touchdowns, more in field goals, like real FBS (62.1% / 83.9%). */
    @Test
    fun redZoneScoresLikeRealFbs() {
        val a = RealismMeasure.measure(300, seed = 41L)
        println("red zone: TD %.1f%%, scored %.1f%%, points %.1f".format(a["rzTd%"], a["rzScore%"], a["points"]))
        assertTrue(a["rzTd%"] in 57.0..67.0, "red zone touchdown rate ${a["rzTd%"]}")
        assertTrue(a["rzScore%"] in 79.0..88.0, "red zone scoring rate ${a["rzScore%"]}")
        assertTrue(a["points"] in 25.0..31.0, "points per team game ${a["points"]}")
    }

    /** An elite team's backups sit closer to its starters than a weak team's do. */
    @Test
    fun eliteTeamsHaveDeeperTwoDeeps() {
        assertTrue(RosterGen.depthScale(86) < 0.7 && RosterGen.depthScale(57) > 1.3, "depth scale by talent")
        fun gap(id: String): Double {
            val players = TeamFactory.aiRoster(pack.teams.first { it.id == id }, 3L, pack.season).players
            return listOf(Position.QB, Position.WR, Position.OL, Position.DL, Position.LB, Position.CB).map { pos ->
                val group = players.filter { it.position == pos }.sortedByDescending { it.overall }
                val n = RosterGen.startersAt(pos)
                group.take(n).map { it.overall }.average() - group.drop(n).take(n).map { it.overall }.average()
            }.average()
        }
        val top = pack.teams.sortedByDescending { it.overall }.first().id
        val bottom = pack.teams.sortedBy { it.overall }.first().id
        println("starter-to-backup gap: $top ${"%.1f".format(gap(top))}, $bottom ${"%.1f".format(gap(bottom))}")
        assertTrue(gap(top) + 2 < gap(bottom), "the best team's backups are closer to its starters")
    }

    /** Over four seasons the spread of team ratings stays near the data pack's (it used to sag to about 6.0 by year 3). */
    @Test
    fun ratingSpreadHoldsThroughEarlySeasons() {
        val r = LeagueMeasure.run(4, seed = 9L)
        val sd = r.seasons.indices.map { r.ratingSpread(it).second }
        println("rating spread by season: ${sd.map { "%.2f".format(it) }}")
        assertTrue(sd.all { kotlin.math.abs(it - sd[0]) <= 0.6 }, "spread holds: $sd")
    }
}
