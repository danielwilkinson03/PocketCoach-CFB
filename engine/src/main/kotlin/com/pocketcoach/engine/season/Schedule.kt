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
            // A game played after the conference title games (Army-Navy, the second Saturday of December) stays the
            // week after title weekend, so its teams can still play in a title game the week before.
            val week = if (g.afterTitleGames) pack.regularWeeks + 2 else g.week
            val venue = if (swap) "" else g.venue
            val city = if (swap) "" else g.city
            val date = if (season == pack.season) g.date else shiftDate(g.date, season - pack.season)
            games += ScheduledGame(
                week, h, a, g.conference, label = if (g.afterTitleGames) "" else g.label, neutral = g.neutral,
                venue = venue, city = city, date = date, fcsName = g.fcsName, rivalry = Rivalries.nameFor(h, a),
            )
        }
        val locked = if (season > pack.season) applyFuture(c, games, season, rng) else emptySet()
        return realign(c, games, pack, rng, locked)
    }

    /**
     * After conference realignment the real schedule's league games no longer fit. For every league that gained or
     * lost a school, its league games are dropped (named rivalries stay on as non-conference games) and a new
     * league slate is drawn in the weeks those schools now have open: each school gets its league's number of
     * conference games where the calendar allows, against teams it has not already played, home and away evened out.
     * A school whose kept games leave no room for its league slate drops non-conference placeholder games first.
     * Schools left short of their usual game count (12, or 13 with a trip to Hawaii) play each other on a shared
     * open date, visit a school that had an FCS team coming that week, or host an FCS team, the way real schedules do.
     */
    fun realign(
        c: Career, games: MutableList<ScheduledGame>, pack: PackSchedule, rng: Random, locked: Set<ScheduledGame> = emptySet(),
    ): MutableList<ScheduledGame> {
        val packConf = DataPackLoader.load().teams.associate { it.id to it.conference }
        val confOf = { id: String -> if (id == "fcs") "" else c.info(id).conference }
        val changed = c.teams.map { it.id }.filter { packConf[it] != null && packConf[it] != confOf(it) }
        if (changed.isEmpty()) return games
        val regular = pack.regularWeeks
        val all = c.teams.map { it.id }
        // Every school keeps its game total from before the redraw, counting every game it plays (kickoff classics too).
        val target = all.associateWith { id -> games.count { it.involves(id) }.coerceIn(FULL_SEASON_GAMES, allowance(c, games, id)) }
        val leagues = (changed.map { confOf(it) } + changed.mapNotNull { packConf[it] }).filter { it != "Independent" }.toSet()
        val affected = all.filter { confOf(it) in leagues || it in changed }.toSet()
        val out = mutableListOf<ScheduledGame>()
        for (g in games) {
            val inLeague = g.label.isEmpty() && (g.homeId in affected || g.awayId in affected)
            val same = g.homeId != "fcs" && g.awayId != "fcs" && confOf(g.homeId) == confOf(g.awayId) && confOf(g.homeId) != "Independent"
            val mover = g.homeId in changed || g.awayId in changed
            when {
                !inLeague -> out += g
                g.conference && g.rivalry.isEmpty() && g.week <= regular -> {} // dropped: redrawn below
                // A mover's non-conference game against its new league becomes a league game; a rivalry kept
                // across leagues becomes non-conference; other non-conference games (Army-Navy) stay as they were.
                else -> {
                    val conf = if (mover) same else g.conference && same
                    out += if (conf == g.conference) g else copyAs(g, conference = conf)
                }
            }
        }
        val confGames = DataPackLoader.load().conferences.associate { it.name to it.confGames }
        fun count(id: String) = out.count { it.involves(id) }
        fun leagueGames(id: String) = if (confOf(id) == "Independent") 0 else confGames[confOf(id)] ?: 8
        fun placeholder(g: ScheduledGame) = !g.conference && g.label.isEmpty() && g.rivalry.isEmpty() && !g.neutral && g.week <= regular &&
            g !in locked && !FutureSchedule.isAnnual(g.homeId, g.awayId)
        // Room for the league slate: drop non-conference placeholders (an FCS game first, then the latest).
        for (id in affected.sorted()) {
            while (leagueGames(id) - out.count { it.conference && it.involves(id) } > target.getValue(id) - count(id)) {
                val drop = out.filter { it.involves(id) && placeholder(it) }
                    .maxWithOrNull(compareBy({ if (it.opponentOf(id) == "fcs") 1 else 0 }, { it.week })) ?: break
                out.remove(drop)
            }
        }
        val need0 = affected.associateWith { id ->
            minOf(leagueGames(id) - out.count { it.conference && it.involves(id) }, target.getValue(id) - count(id)).coerceAtLeast(0)
        }
        // The league slate: several draws, keeping the one that leaves the fewest schools short.
        var best: List<ScheduledGame> = emptyList()
        var bestShort = Int.MAX_VALUE
        for (attempt in 0 until LEAGUE_DRAWS) {
            val drawn = drawLeagues(out, affected, leagues, need0, confOf, regular, games, rng)
            val short = affected.sumOf { id -> need0.getValue(id) - drawn.count { it.involves(id) } }
            if (short < bestShort) { best = drawn; bestShort = short }
            // Done when no league has more than one school a game short (an odd-sized league can't do better).
            val perLeague = affected.groupBy { confOf(it) }.values.map { ids -> ids.sumOf { id -> need0.getValue(id) - drawn.count { it.involves(id) } } }
            if (perLeague.all { it <= 1 }) { best = drawn; break }
        }
        out += best
        // Still short of the league slate: two league mates that haven't met clear a non-conference placeholder
        // (or use an open date) in a week both can, and play then.
        val tgt = target.toMutableMap()
        fun confShort(id: String) = id in affected && out.count { it.conference && it.involves(id) } < leagueGames(id)
        fun slot(id: String, week: Int): Int {
            val g = out.firstOrNull { it.week == week && it.involves(id) }
            return when {
                g == null -> if (count(id) < tgt.getValue(id)) 0 else -1
                placeholder(g) -> 1
                else -> -1
            }
        }
        for (a in affected.sorted()) {
            while (confShort(a)) {
                val pick = affected.filter { b -> b != a && confOf(b) == confOf(a) && confShort(b) && out.none { it.involves(a) && it.involves(b) } }
                    .flatMap { b -> (1..regular).map { w -> Triple(b, w, slot(a, w) to slot(b, w)) } }
                    .filter { it.third.first >= 0 && it.third.second >= 0 }
                    .minByOrNull { it.third.first + it.third.second } ?: break
                leagueGame(out, pick.second, a, pick.first, games)
            }
        }
        // Two short schools that have already met (or share no week): a third league mate plays one of them, and
        // the game it gives up goes to the other.
        for (a in affected.sorted()) {
            while (confShort(a)) {
                val league = affected.filter { confOf(it) == confOf(a) }
                fun metEach(p: String, q: String) = out.any { it.involves(p) && it.involves(q) }
                var done = false
                // A school two games short can take both ends itself.
                val twoShort = out.count { it.conference && it.involves(a) } <= leagueGames(a) - 2
                search@ for (b in league.filter { (it != a || twoShort) && confShort(it) }) {
                    for (x in league.filter { it != a && it != b && !metEach(a, it) }) {
                        for (w in 1..regular) {
                            if (slot(a, w) < 0) continue
                            val xAt = out.firstOrNull { it.week == w && it.involves(x) }
                            if (xAt != null && !placeholder(xAt)) continue
                            for (g in out.filter { it.conference && it.involves(x) && it.week != w && it !in locked }) {
                                val y = g.opponentOf(x)
                                if (y == a || y == b || y == x || metEach(b, y) || slot(b, g.week) < 0) continue
                                out.remove(g)
                                leagueGame(out, w, a, x, games)
                                leagueGame(out, g.week, b, y, games)
                                done = true
                                break@search
                            }
                        }
                    }
                }
                if (!done) break
            }
        }
        // A 13th game only with a trip to Hawaii in the new slate.
        for (id in all) {
            tgt[id] = minOf(tgt.getValue(id), allowance(c, out, id))
            while (count(id) > tgt.getValue(id)) {
                val drop = out.filter { it.involves(id) && placeholder(it) }
                    .maxWithOrNull(compareBy({ if (it.opponentOf(id) == "fcs") 1 else 0 }, { it.week })) ?: break
                out.remove(drop)
            }
        }
        fillShort(c, out, all, tgt, locked, regular, rng) { week -> dateFor(games, week) }
        evenHomeAndRoad(c, out, locked, regular, all)
        return out.sortedWith(compareBy({ it.week }, { it.homeId })).toMutableList()
    }

    private const val LEAGUE_DRAWS = 40

    /** A league game in a week: whatever the two schools had that week makes way; the one with fewer home games hosts. */
    private fun leagueGame(out: MutableList<ScheduledGame>, week: Int, a: String, b: String, real: List<ScheduledGame>) {
        out.removeAll { it.week == week && (it.involves(a) || it.involves(b)) }
        val aHome = out.count { it.homeId == a && !it.neutral } <= out.count { it.homeId == b && !it.neutral }
        val home = if (aHome) a else b
        val away = if (aHome) b else a
        out += ScheduledGame(week, home, away, conference = true, date = dateFor(real, week), rivalry = Rivalries.nameFor(home, away))
    }

    /** One draw of the league games: from the last week back, schools with the least room to spare first. */
    private fun drawLeagues(
        kept: List<ScheduledGame>, affected: Set<String>, leagues: Set<String>, need0: Map<String, Int>, confOf: (String) -> String,
        regular: Int, real: List<ScheduledGame>, rng: Random,
    ): List<ScheduledGame> {
        val busy = mutableMapOf<String, MutableSet<Int>>()
        val met = mutableMapOf<String, MutableSet<String>>()
        val homes = mutableMapOf<String, Int>()
        for (g in kept) for (id in listOf(g.homeId, g.awayId)) {
            busy.getOrPut(id) { mutableSetOf() } += g.week
            met.getOrPut(id) { mutableSetOf() } += g.opponentOf(id)
        }
        kept.filter { !it.neutral }.forEach { homes[it.homeId] = (homes[it.homeId] ?: 0) + 1 }
        val need = need0.toMutableMap()
        val drawn = mutableListOf<ScheduledGame>()
        fun freeUpTo(id: String, week: Int) = (1..week).count { it !in busy[id].orEmpty() }
        fun add(week: Int, a: String, b: String) {
            val aHome = (homes[a] ?: 0) <= (homes[b] ?: 0)
            val home = if (aHome) a else b
            val away = if (aHome) b else a
            drawn += ScheduledGame(week, home, away, conference = true, date = dateFor(real, week), rivalry = Rivalries.nameFor(home, away))
            homes[home] = (homes[home] ?: 0) + 1
            for (id in listOf(a, b)) { busy.getOrPut(id) { mutableSetOf() } += week; need[id] = (need[id] ?: 0) - 1 }
            met.getOrPut(a) { mutableSetOf() } += b; met.getOrPut(b) { mutableSetOf() } += a
        }
        for (week in regular downTo 1) {
            for (league in leagues.sorted()) {
                val open = affected.filter { confOf(it) == league && week !in busy[it].orEmpty() && (need[it] ?: 0) > 0 }
                    .shuffled(rng).sortedBy { freeUpTo(it, week) - (need[it] ?: 0) }.toMutableList()
                while (open.size >= 2) {
                    val a = open.removeAt(0)
                    val b = open.firstOrNull { it !in met[a].orEmpty() } ?: continue
                    open.remove(b)
                    add(week, a, b)
                }
            }
        }
        // Repair: two schools still short that haven't met and share an open week play then.
        for (a in affected.sorted()) {
            while ((need[a] ?: 0) > 0) {
                val pick = affected.filter { b -> b != a && confOf(b) == confOf(a) && (need[b] ?: 0) > 0 && b !in met[a].orEmpty() }
                    .firstNotNullOfOrNull { b -> (1..regular).firstOrNull { it !in busy[a].orEmpty() && it !in busy[b].orEmpty() }?.let { b to it } } ?: break
                add(pick.second, a, pick.first)
            }
        }
        return drawn
    }

    /**
     * Schools left short of their game total: two short schools from different leagues meet on a shared open date;
     * a school with more home games than road games visits a school that had an FCS team coming that week (that
     * school still hosts a game); anyone else hosts an FCS team.
     */
    private fun fillShort(
        c: Career, games: MutableList<ScheduledGame>, teams: List<String>, target: Map<String, Int>, locked: Set<ScheduledGame>,
        regular: Int, rng: Random, dateOf: (Int) -> String,
    ) {
        fun count(t: String) = games.count { it.involves(t) }
        fun free(t: String) = (1..regular).filter { w -> games.none { it.week == w && it.involves(t) } }
        fun home(t: String) = games.count { it.homeId == t && !it.neutral }
        fun road(t: String) = games.count { it.awayId == t && !it.neutral }
        fun canMeet(a: String, b: String) = a != b && (c.info(a).conference != c.info(b).conference || c.info(a).conference == "Independent") &&
            games.none { it.involves(a) && it.involves(b) }
        val fcs = FutureSchedule.fcsNames
        val short = teams.filter { count(it) < target.getValue(it) }.shuffled(rng).toMutableList()
        while (short.isNotEmpty()) {
            val t = short.removeAt(0)
            val tFree = free(t)
            if (tFree.isEmpty()) continue
            val opp = short.firstOrNull { o -> canMeet(t, o) && free(o).any { it in tFree } }
            if (opp != null) {
                val week = tFree.first { it in free(opp) }
                val tHome = home(t) - road(t) <= home(opp) - road(opp)
                val h = if (tHome) t else opp
                val a = if (tHome) opp else t
                games += ScheduledGame(week, h, a, conference = false, date = dateOf(week), rivalry = Rivalries.nameFor(h, a))
                if (count(opp) >= target.getValue(opp)) short.remove(opp)
            } else {
                val visit = if (home(t) > road(t)) games.filter { g ->
                    g.awayId == "fcs" && g.week in tFree && g.week <= regular && g !in locked && !g.played && canMeet(t, g.homeId)
                }.minByOrNull { it.week } else null
                if (visit != null) {
                    games.remove(visit)
                    games += ScheduledGame(visit.week, visit.homeId, t, conference = false, venue = visit.venue, city = visit.city, date = visit.date,
                        rivalry = Rivalries.nameFor(visit.homeId, t))
                } else {
                    val week = tFree.first()
                    games += ScheduledGame(week, t, "fcs", conference = false, date = dateOf(week), fcsName = if (fcs.isEmpty()) "" else fcs[rng.nextInt(fcs.size)])
                }
            }
            if (count(t) < target.getValue(t)) short += t
        }
    }

    /** Fewest true home games, and fewest true road games, a school should have in a season. */
    const val MIN_HOME_OR_ROAD = 4

    /**
     * Every school gets at least [MIN_HOME_OR_ROAD] true home and road games where it can: a game that isn't locked
     * (a real signed game, a kickoff classic, a neutral site) changes ends when the other school can spare it, or a
     * school with too few road games visits a school that was hosting an FCS team the same week it was.
     */
    private fun evenHomeAndRoad(c: Career, games: MutableList<ScheduledGame>, locked: Set<ScheduledGame>, regular: Int, teams: List<String>) {
        fun home(t: String) = games.count { it.homeId == t && !it.neutral }
        fun road(t: String) = games.count { it.awayId == t && !it.neutral }
        fun flippable(g: ScheduledGame) = g !in locked && !g.neutral && !g.played && g.label.isEmpty() && g.homeId != "fcs" && g.awayId != "fcs" && g.week <= regular
        fun flip(g: ScheduledGame) {
            games.remove(g)
            games += ScheduledGame(g.week, g.awayId, g.homeId, g.conference, g.label, false, date = g.date, fcsName = g.fcsName, rivalry = Rivalries.nameFor(g.awayId, g.homeId))
        }
        for (t in teams.sorted()) {
            while (road(t) < MIN_HOME_OR_ROAD && home(t) > MIN_HOME_OR_ROAD) {
                val g = games.filter { it.homeId == t && flippable(it) && road(it.awayId) > MIN_HOME_OR_ROAD && home(it.awayId) < home(t) }
                    .maxWithOrNull(compareBy({ if (it.conference) 0 else 1 }, { road(it.awayId) - home(it.awayId) }))
                if (g != null) { flip(g); continue }
                // Two schools hosting FCS teams the same week: one visits the other instead.
                val mine = games.filter { it.homeId == t && it.awayId == "fcs" && it !in locked && !it.played && it.week <= regular }
                val swap = mine.firstNotNullOfOrNull { f ->
                    games.firstOrNull { o ->
                        o.week == f.week && o.awayId == "fcs" && o.homeId != t && o !in locked && !o.played &&
                            (c.info(o.homeId).conference != c.info(t).conference || c.info(t).conference == "Independent") &&
                            games.none { it.involves(t) && it.involves(o.homeId) }
                    }?.let { f to it }
                } ?: break
                games.remove(swap.first)
                games.remove(swap.second)
                val o = swap.second
                games += ScheduledGame(o.week, o.homeId, t, conference = false, venue = o.venue, city = o.city, date = o.date, rivalry = Rivalries.nameFor(o.homeId, t))
            }
            while (home(t) < MIN_HOME_OR_ROAD && road(t) > MIN_HOME_OR_ROAD) {
                val g = games.filter { it.awayId == t && flippable(it) && home(it.homeId) > MIN_HOME_OR_ROAD && road(it.homeId) < road(t) }
                    .maxWithOrNull(compareBy({ if (it.conference) 0 else 1 }, { home(it.homeId) - road(it.homeId) })) ?: break
                flip(g)
            }
        }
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
    private fun applyFuture(c: Career, games: MutableList<ScheduledGame>, season: Int, rng: Random): Set<ScheduledGame> {
        val fixed = FutureSchedule.gamesIn(c, season)
        val known = c.teams.map { it.id }.toSet()
        val regular = FutureSchedule.regularWeeks()
        // Each school's regular-season game count before any signed game (12, or 13 with a trip to Hawaii; whether
        // this season has that trip is checked again in [balance]).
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
            // The two schools already meet another week (last year's game flipped): that one gives way, or this one does.
            val again = if (teams.size == 2) games.filter { it.week != f.week && it.involves(teams[0]) && it.involves(teams[1]) } else emptyList()
            if (again.any { !replaceable(it) || it in placed }) continue
            same.forEach { drop(it, teams) }
            again.forEach { drop(it, emptyList()) }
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
        return placed
    }

    /**
     * Last pass: every school ends with its usual number of regular-season games. A school with too many drops a
     * placeholder game (an FCS one first, since that touches nobody else; a signed game only if nothing else is left);
     * schools left one short play each other on a shared open date, or host an FCS team.
     */
    private fun balance(c: Career, games: MutableList<ScheduledGame>, base: Map<String, Int>, placed: Set<ScheduledGame>, regular: Int, season: Int, rng: Random) {
        fun count(t: String) = games.count { it.involves(t) && it.week <= regular }
        // A 13th game only for a school that really goes to Hawaii this season (or Hawaii itself).
        val usual = base.mapValues { (t, n) -> minOf(n, allowance(c, games, t)) }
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
        evenHomeAndRoad(c, games, placed, regular, usual.keys.toList())
    }

    /**
     * Most regular-season games a school may play: 12, or 13 for Hawaii and for a school that visits Hawaii that
     * season (the NCAA's Hawaii exemption).
     */
    fun allowance(c: Career, games: List<ScheduledGame>, id: String): Int {
        fun hawaii(t: String) = t != "fcs" && c.info(t).state == HAWAII_STATE
        val exempt = hawaii(id) || games.any { it.awayId == id && !it.neutral && hawaii(it.homeId) }
        return FULL_SEASON_GAMES + if (exempt) 1 else 0
    }

    private const val HAWAII_STATE = "HI"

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
