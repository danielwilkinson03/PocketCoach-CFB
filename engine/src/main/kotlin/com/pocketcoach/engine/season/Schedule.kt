package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.DataPackLoader
import kotlin.random.Random

/**
 * Season schedules. The first season is the real 2026 schedule from the data pack (real opponents,
 * dates, neutral sites and bye weeks). Later seasons keep each team's real opponents and calendar but
 * swap home and away every year, the way home-and-home series work. Teams missing from the pack get
 * generated games.
 */
object Schedule {
    fun forSeason(c: Career, rng: Random, season: Int = c.season, preview: Boolean = false): List<ScheduledGame> {
        val pack = DataPackLoader.schedule()
        if (pack == null) {
            if (!preview) c.regularWeeks = REGULAR_WEEKS_GENERATED
            return generate(c, rng)
        }
        if (!preview) c.regularWeeks = pack.regularWeeks
        val known = c.teams.map { it.id }.toSet()
        val flip = (season - pack.season) % 2 != 0
        val games = mutableListOf<ScheduledGame>()
        for (g in pack.games) {
            val home = if (g.home == "fcs" || g.home in known) g.home else "fcs"
            val away = if (g.away == "fcs" || g.away in known) g.away else "fcs"
            if (home == "fcs" && away == "fcs") continue
            // FCS games always stay at the FBS school; neutral-site games stay neutral.
            val swap = flip && !g.neutral && home != "fcs" && away != "fcs"
            val h = if (swap) away else home
            val a = if (swap) home else away
            // Army-Navy is played the week after the conference title games (the second Saturday of December), so
            // Army or Navy can still play in a title game the week before.
            val week = if (g.label == "Army-Navy Game") pack.regularWeeks + 2 else g.week
            val venue = if (swap) "" else g.venue
            val city = if (swap) "" else g.city
            val date = if (season == pack.season) g.date else shiftDate(g.date, season - pack.season)
            games += ScheduledGame(
                week, h, a, g.conference, label = if (g.label == "Army-Navy Game") "" else g.label, neutral = g.neutral,
                venue = venue, city = city, date = date, fcsName = g.fcsName, rivalry = Rivalries.nameFor(h, a),
            )
        }
        if (season > pack.season) applyFuture(c, games, season, rng)
        return games
    }

    /**
     * Put the season's signed non-conference games ([FutureSchedule]) on the calendar. Each one replaces the
     * placeholder non-conference game its schools had that week; a school that would end up with too many games
     * drops a placeholder; schools left without a game that week are paired up (or host an FCS team).
     */
    private fun applyFuture(c: Career, games: MutableList<ScheduledGame>, season: Int, rng: Random) {
        val fixed = FutureSchedule.gamesIn(c, season)
        if (fixed.isEmpty()) return
        val known = c.teams.map { it.id }.toSet()
        val regular = FutureSchedule.regularWeeks()
        // Each school's regular-season game count before any signed game (12, or 13 with a trip to Hawaii).
        val usual = known.associateWith { t -> games.count { it.involves(t) && it.week <= regular } }
        fun replaceable(g: ScheduledGame) = !g.conference && g.week <= regular && !FutureSchedule.isAnnual(g.homeId, g.awayId)
        fun nonConf(t: String) = games.count { it.involves(t) && it.week <= regular && !it.conference }
        val baseCount = mutableMapOf<String, Int>()
        val placed = mutableSetOf<ScheduledGame>()
        val open = mutableListOf<Pair<Int, String>>()
        fun drop(g: ScheduledGame, keep: Collection<String>) {
            games.remove(g)
            for (o in listOf(g.homeId, g.awayId)) if (o != "fcs" && o !in keep) open += g.week to o
        }
        for (f in fixed.sortedBy { it.week }) {
            val teams = listOf(f.homeId, f.awayId).filter { it != "fcs" }
            if (teams.any { it !in known }) continue
            teams.forEach { t -> baseCount.getOrPut(t) { nonConf(t) } }
            val same = games.filter { it.week == f.week && teams.any(it::involves) }
            if (same.any { !replaceable(it) || it in placed }) continue
            same.forEach { drop(it, teams) }
            val g = ScheduledGame(
                f.week, f.homeId, f.awayId, conference = false, label = f.label, neutral = f.neutral, venue = f.venue, city = f.city,
                date = FutureSchedule.weekDate(f.week, season), fcsName = f.fcsName, rivalry = Rivalries.nameFor(f.homeId, f.awayId),
            )
            games += g
            placed += g
        }
        // Keep every school at its usual number of games.
        for ((t, n) in baseCount) {
            while (nonConf(t) > n) {
                val extra = games.filter { it.involves(t) && replaceable(it) && it !in placed }
                    .maxWithOrNull(compareBy({ if (it.opponentOf(t) == "fcs") 1 else 0 }, { it.week })) ?: break
                drop(extra, listOf(t))
            }
        }
        // Fill the open dates the signed games left behind.
        val fcs = FutureSchedule.fcsNames
        for ((week, list) in open.groupBy({ it.first }, { it.second })) {
            val free = list.distinct().filter { t -> games.none { it.week == week && it.involves(t) } }.shuffled(rng).toMutableList()
            while (free.isNotEmpty()) {
                val t = free.removeAt(0)
                val opp = free.firstOrNull { o ->
                    (c.info(o).conference != c.info(t).conference || c.info(t).conference == "Independent") && games.none { it.involves(t) && it.involves(o) }
                }
                if (opp != null) {
                    free.remove(opp)
                    val tHome = rng.nextBoolean()
                    val h = if (tHome) t else opp
                    val a = if (tHome) opp else t
                    games += ScheduledGame(week, h, a, conference = false, date = FutureSchedule.weekDate(week, season), rivalry = Rivalries.nameFor(h, a))
                } else {
                    games += ScheduledGame(week, t, "fcs", conference = false, date = FutureSchedule.weekDate(week, season),
                        fcsName = if (fcs.isEmpty()) "" else fcs[rng.nextInt(fcs.size)])
                }
            }
        }
        balance(c, games, usual, placed, regular, season, rng)
    }

    /**
     * Last pass: every school ends with its usual number of regular-season games. A school with too many drops a
     * placeholder game (an FCS one first, since that touches nobody else; a signed game only if nothing else is left);
     * schools left one short play each other on a shared open date, or host an FCS team.
     */
    private fun balance(c: Career, games: MutableList<ScheduledGame>, usual: Map<String, Int>, placed: Set<ScheduledGame>, regular: Int, season: Int, rng: Random) {
        fun count(t: String) = games.count { it.involves(t) && it.week <= regular }
        fun droppable(g: ScheduledGame) = !g.conference && g.week <= regular && !FutureSchedule.isAnnual(g.homeId, g.awayId)
        for (t in usual.keys.sorted()) {
            while (count(t) > usual.getValue(t)) {
                val extra = games.filter { it.involves(t) && droppable(it) }.maxWithOrNull(compareBy(
                    { if (it in placed) 0 else 1 },
                    { if (it.opponentOf(t) == "fcs") 1 else 0 },
                    { val o = it.opponentOf(t); if (o != "fcs" && count(o) > (usual[o] ?: 0)) 1 else 0 },
                    { it.week },
                )) ?: break
                games.remove(extra)
            }
        }
        val fcs = FutureSchedule.fcsNames
        fun free(t: String) = (1..regular).filter { w -> games.none { it.week == w && it.involves(t) } }
        val short = usual.keys.filter { count(it) < usual.getValue(it) }.shuffled(rng).toMutableList()
        while (short.isNotEmpty()) {
            val t = short.removeAt(0)
            val opp = short.firstOrNull { o ->
                (c.info(o).conference != c.info(t).conference || c.info(t).conference == "Independent") &&
                    games.none { it.involves(t) && it.involves(o) } && free(t).any { it in free(o) }
            }
            val week = if (opp != null) free(t).first { it in free(opp) } else free(t).firstOrNull() ?: continue
            if (opp != null) {
                val tHome = rng.nextBoolean()
                val h = if (tHome) t else opp
                val a = if (tHome) opp else t
                games += ScheduledGame(week, h, a, conference = false, date = FutureSchedule.weekDate(week, season), rivalry = Rivalries.nameFor(h, a))
                if (count(opp) >= usual.getValue(opp)) short.remove(opp)
            } else {
                games += ScheduledGame(week, t, "fcs", conference = false, date = FutureSchedule.weekDate(week, season), fcsName = if (fcs.isEmpty()) "" else fcs[rng.nextInt(fcs.size)])
            }
            if (count(t) < usual.getValue(t)) short += t
        }
    }

    /** Same week of the calendar in a later year (football Saturdays drift about a day per year). */
    fun shiftDate(date: String, years: Int): String {
        if (date.length < 10) return ""
        return try {
            val d = java.time.LocalDate.parse(date.substring(0, 10))
            val moved = d.plusYears(years.toLong())
            // Keep the same weekday.
            val shift = (d.dayOfWeek.value - moved.dayOfWeek.value + 7) % 7
            moved.plusDays(if (shift > 3) (shift - 7).toLong() else shift.toLong()).toString()
        } catch (e: Exception) {
            ""
        }
    }

    const val REGULAR_WEEKS_GENERATED = 12

    /** Generated schedule (used when the data pack has no real schedule). */
    fun generate(c: Career, rng: Random): List<ScheduledGame> {
        val ids = c.teams.map { it.id }
        val conf = ids.associateWith { c.info(it).conference }
        val played = ids.associateWith { mutableSetOf<String>() }
        val homeCount = ids.associateWith { 0 }.toMutableMap()
        val confGames = ids.associateWith { 0 }.toMutableMap()
        val games = mutableListOf<ScheduledGame>()
        for (week in 1..c.regularWeeks) {
            val unmatched = ids.shuffled(rng).toMutableList()
            val confWeek = week >= 4
            while (unmatched.isNotEmpty()) {
                val t = unmatched.removeAt(0)
                val sameConf = { o: String -> conf[o] == conf[t] && conf[t] != "Independent" }
                val fresh = unmatched.filter { it !in played[t]!! }
                val preferred = if (confWeek && confGames[t]!! < 9) fresh.filter(sameConf) else fresh.filterNot(sameConf)
                val opp = preferred.randomOrNull(rng) ?: fresh.filterNot(sameConf).randomOrNull(rng) ?: fresh.randomOrNull(rng)
                if (opp == null) {
                    games += ScheduledGame(week, t, "fcs", conference = false)
                    homeCount[t] = homeCount[t]!! + 1
                    continue
                }
                unmatched.remove(opp)
                played[t]!!.add(opp); played[opp]!!.add(t)
                val isConf = sameConf(opp)
                if (isConf) { confGames[t] = confGames[t]!! + 1; confGames[opp] = confGames[opp]!! + 1 }
                val tHome = homeCount[t]!! <= homeCount[opp]!!
                val home = if (tHome) t else opp
                val away = if (tHome) opp else t
                homeCount[home] = homeCount[home]!! + 1
                games += ScheduledGame(week, home, away, conference = isConf, rivalry = Rivalries.nameFor(home, away))
            }
        }
        return games
    }
}
