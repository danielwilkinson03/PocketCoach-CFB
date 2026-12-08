package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.season.Career
import com.pocketcoach.engine.season.CareerMode
import com.pocketcoach.engine.season.Committee
import com.pocketcoach.engine.season.Difficulty
import com.pocketcoach.engine.season.Postseason
import com.pocketcoach.engine.season.ScheduledGame
import com.pocketcoach.engine.season.SeasonEngine
import com.pocketcoach.engine.season.TeamSeason
import com.pocketcoach.engine.season.TieBreakers
import com.pocketcoach.engine.sim.TeamFactory
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Final QA balance pass: the country keeps the data pack's level and spread through the offseason (no inflation,
 * no squeeze to the middle), and the playoff committee ranks résumés the way the real one does (Group of 6 teams
 * don't crowd the top 12; Power 4 teams that survived brutal schedules stay ranked).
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

    // ---------- the playoff committee ----------

    /**
     * A regular season decided by rating dice (no game sims, so a dozen seasons take seconds): every FBS game is
     * won by the better team about as often as real ratings say, and each league's best conference record is its
     * champion.
     */
    private fun dicedSeason(seed: Long): Career {
        val c = SeasonEngine.newCareer(pack, CareerMode.PICK_ANY, "kent-state", Role.OC, Difficulty.NO_FIRING, seed)
        val rng = Random(seed * 77)
        for (g in c.schedule.filter { it.week <= c.regularWeeks }) {
            val home = c.ts(g.homeId); val away = c.ts(g.awayId)
            val edge = (home?.rating ?: 50) + (if (g.neutral) 0 else 2) - (away?.rating ?: 50)
            val base = 14 + rng.nextInt(14)
            val margin = 3 + rng.nextInt(26)
            if (rng.nextDouble() < 1.0 / (1.0 + Math.exp(-edge / 5.0))) { g.homeScore = base + margin; g.awayScore = base } else { g.homeScore = base; g.awayScore = base + margin }
            val w = g.winnerId()!!
            c.ts(w)?.let { it.wins++; if (g.conference) it.confWins++ }
            c.ts(g.opponentOf(w))?.let { it.losses++; if (g.conference) it.confLosses++ }
        }
        c.teams.groupBy { c.info(it.id).conference }.filter { it.key != "Independent" }.values.forEach { league ->
            league.maxWith(compareBy<TeamSeason> { it.confWins - it.confLosses }.thenBy { it.wins }.thenBy { it.rating }).confChampion = true
        }
        return c
    }

    private fun regular(c: Career, id: String): List<ScheduledGame> = c.schedule.filter { it.played && it.involves(id) && it.week <= c.regularWeeks }
    private fun losses(c: Career, id: String) = regular(c, id).count { it.winnerId() != id }

    /** Schedule strength ranks the way the committee shows them: average opponent by committee order, 1 = toughest. */
    private fun scheduleRanks(c: Career, order: List<TeamSeason>): Map<String, Int> {
        val q = order.withIndex().associate { (i, t) -> t.id to 1.0 - i.toDouble() / (order.size - 1) }
        return c.teams.map { t -> t.id to regular(c, t.id).map { q[it.opponentOf(t.id)] ?: 0.0 }.average() }
            .sortedByDescending { it.second }.withIndex().associate { (i, p) -> p.first to i + 1 }
    }

    @Test
    fun theCommitteeWeighsWhoYouBeatAndWhoYouPlayed() {
        val nonPower = { c: Career, id: String -> c.info(id).conference !in Postseason.POWER4 && id !in TieBreakers.playoffRules().autoBidIfTop12 }
        var inTop12 = 0
        var nearTop = 0
        val seasons = 12
        for (seed in 1L..seasons) {
            val c = dicedSeason(seed)
            val order = Committee.order(c)
            val rank = order.withIndex().associate { it.value.id to it.index + 1 }
            val sos = scheduleRanks(c, order)
            val line = order.take(25).joinToString(" ") { t -> "${rank[t.id]}.${t.id}(${t.wins}-${t.losses},sos${sos[t.id]})" }
            println("season $seed: $line")
            inTop12 += order.take(12).count { nonPower(c, it.id) }
            for (t in order.take(6).filter { nonPower(c, it.id) }) {
                nearTop++
                // A Group of 6 team in the top four needs an unbeaten record with a win over a ranked team.
                val qualityWin = regular(c, t.id).any { it.winnerId() == t.id && (rank[it.opponentOf(t.id)] ?: 99) <= 25 }
                assertTrue(rank[t.id]!! > 4 || (losses(c, t.id) == 0 && qualityWin), "season $seed: ${t.id} at No. ${rank[t.id]}: $line")
            }
            // Power 4 teams with three or four losses against a top-10 schedule stay ahead of two-loss teams with
            // schedules outside the top 100, and the three-loss ones stay in the top 25.
            val tough = order.filter { !nonPower(c, it.id) && sos[it.id]!! <= 10 && losses(c, it.id) in 3..4 }
            val soft = order.filter { sos[it.id]!! >= 100 && losses(c, it.id) == 2 }
            for (a in tough) for (b in soft) assertTrue(rank[a.id]!! < rank[b.id]!!, "season $seed: ${a.id} (${a.wins}-${a.losses}, sos ${sos[a.id]}) behind ${b.id} (${b.wins}-${b.losses}, sos ${sos[b.id]})")
            for (a in tough.filter { losses(c, it.id) == 3 }) assertTrue(rank[a.id]!! <= 25, "season $seed: ${a.id} (${a.wins}-${a.losses}, sos ${sos[a.id]}) at No. ${rank[a.id]}")

            // Every automatic bid still holds: the four Power 4 champions and the best Group of 6 team, plus Notre
            // Dame in the top 12 in the 12-team field.
            for (size in listOf(12, 24)) {
                val field = Committee.pickField(c, order, size, final = true)
                val ids = field.map { it.first.id }
                assertTrue(ids.size == size, "a full field of $size")
                val p4Champs = c.teams.filter { it.confChampion && c.info(it.id).conference in Postseason.POWER4 }
                assertTrue(p4Champs.size == 4 && ids.containsAll(p4Champs.map { it.id }), "every Power 4 champion is in the $size-team field")
                val g6 = order.first { c.info(it.id).conference !in Postseason.POWER4 && c.info(it.id).conference != "Independent" && c.info(it.id).conference != "FCS" }
                assertTrue(g6.id in ids, "the best Group of 6 team is in the $size-team field")
                if (size == 12) order.take(12).filter { it.id in TieBreakers.playoffRules().autoBidIfTop12 }.forEach { assertTrue(it.id in ids, "${it.id} in the top 12 gets in") }
                if (size == 24) assertTrue(ids.count { nonPower(c, it) } <= 5, "season $seed: ${ids.filter { nonPower(c, it) }} in the 24-team field")
            }
        }
        println("non-Power 4 teams in the top 12: ${inTop12.toDouble() / seasons} a season; in the top 6: $nearTop in $seasons seasons")
        assertTrue(inTop12.toDouble() / seasons <= 1.0, "about one Group of 6 team in the top 12 at most: ${inTop12.toDouble() / seasons}")
        assertTrue(nearTop <= 2, "a Group of 6 team in the top 6 is rare: $nearTop in $seasons seasons")
    }
}
