package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.PackSchedule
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
        return realign(c, games, pack, rng)
    }

    /**
     * After conference realignment the real schedule's league games no longer fit. For every league that gained or
     * lost a school, its league games are dropped (named rivalries stay on as non-conference games) and a new
     * league slate is drawn in the weeks those schools now have open: each school gets its league's number of
     * conference games where the calendar allows, against teams it has not already played, home and away evened out.
     * Schools left short of 12 games fill an open early week with an FCS home game, the way real schedules do.
     */
    fun realign(c: Career, games: MutableList<ScheduledGame>, pack: PackSchedule, rng: Random): MutableList<ScheduledGame> {
        val packConf = DataPackLoader.load().teams.associate { it.id to it.conference }
        val confOf = { id: String -> if (id == "fcs") "" else c.info(id).conference }
        val changed = c.teams.map { it.id }.filter { packConf[it] != null && packConf[it] != confOf(it) }
        if (changed.isEmpty()) return games
        val leagues = (changed.map { confOf(it) } + changed.mapNotNull { packConf[it] }).filter { it != "Independent" }.toSet()
        val affected = c.teams.map { it.id }.filter { confOf(it) in leagues || it in changed }.toSet()
        val out = mutableListOf<ScheduledGame>()
        for (g in games) {
            val inLeague = g.label.isEmpty() && (g.homeId in affected || g.awayId in affected)
            val same = g.homeId != "fcs" && g.awayId != "fcs" && confOf(g.homeId) == confOf(g.awayId) && confOf(g.homeId) != "Independent"
            val mover = g.homeId in changed || g.awayId in changed
            when {
                !inLeague -> out += g
                g.conference && g.rivalry.isEmpty() && g.week <= pack.regularWeeks -> {} // dropped: redrawn below
                // A mover's non-conference game against its new league becomes a league game; a rivalry kept
                // across leagues becomes non-conference; other non-conference games (Army-Navy) stay as they were.
                else -> out += copyAs(g, conference = if (mover) same else g.conference && same)
            }
        }
        val confGames = DataPackLoader.load().conferences.associate { it.name to it.confGames }
        val busy = mutableMapOf<String, MutableSet<Int>>()
        val met = mutableMapOf<String, MutableSet<String>>()
        val homes = mutableMapOf<String, Int>()
        val need = mutableMapOf<String, Int>()
        for (g in out) for (id in listOf(g.homeId, g.awayId)) {
            busy.getOrPut(id) { mutableSetOf() } += g.week
            met.getOrPut(id) { mutableSetOf() } += g.opponentOf(id)
        }
        out.forEach { homes[it.homeId] = (homes[it.homeId] ?: 0) + 1 }
        for (id in affected) {
            val league = (confGames[confOf(id)] ?: 8) - out.count { it.conference && it.involves(id) }
            val room = FULL_SEASON_GAMES - out.count { it.involves(id) && it.label.isEmpty() && it.week <= pack.regularWeeks }
            need[id] = minOf(league, room)
        }
        // League games fill the calendar from the last week back, so the races are decided late.
        for (week in pack.regularWeeks downTo 1) {
            for (league in leagues.sorted()) {
                val open = affected.filter { confOf(it) == league && week !in busy[it].orEmpty() && (need[it] ?: 0) > 0 }
                    .shuffled(rng).sortedByDescending { need[it] ?: 0 }.toMutableList()
                while (open.size >= 2) {
                    val a = open.removeAt(0)
                    val b = open.firstOrNull { it !in met[a].orEmpty() } ?: continue
                    open.remove(b)
                    val aHome = (homes[a] ?: 0) <= (homes[b] ?: 0)
                    val home = if (aHome) a else b
                    val away = if (aHome) b else a
                    out += ScheduledGame(week, home, away, conference = true, date = dateFor(games, week), rivalry = Rivalries.nameFor(home, away))
                    homes[home] = (homes[home] ?: 0) + 1
                    for (id in listOf(a, b)) { busy.getOrPut(id) { mutableSetOf() } += week; need[id] = (need[id] ?: 0) - 1 }
                    met.getOrPut(a) { mutableSetOf() } += b; met.getOrPut(b) { mutableSetOf() } += a
                }
            }
        }
        for (id in affected) {
            var count = out.count { it.involves(id) && it.label.isEmpty() }
            for (week in 1..pack.regularWeeks) {
                if (count >= FULL_SEASON_GAMES) break
                if (week in busy[id].orEmpty()) continue
                out += ScheduledGame(week, id, "fcs", conference = false, date = dateFor(games, week))
                busy.getOrPut(id) { mutableSetOf() } += week
                count++
            }
        }
        return out.sortedWith(compareBy({ it.week }, { it.homeId })).toMutableList()
    }

    /** Regular-season games a school plays (12 in the real calendar). */
    const val FULL_SEASON_GAMES = 12

    private fun copyAs(g: ScheduledGame, conference: Boolean) = ScheduledGame(
        g.week, g.homeId, g.awayId, conference, g.label, g.neutral, g.homeScore, g.awayScore, g.venue, g.city, g.date, g.fcsName, g.rivalry,
    )

    /** The Saturday of a week, from any real game that week. */
    private fun dateFor(games: List<ScheduledGame>, week: Int): String =
        games.filter { it.week == week && it.date.length >= 10 }.groupingBy { it.date.substring(0, 10) }.eachCount().maxByOrNull { it.value }?.key ?: ""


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
