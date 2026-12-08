package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.PackSchedule
import com.pocketcoach.engine.model.Role
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/** The kinds of non-conference deals a head coach and athletic director can sign. */
@Serializable
enum class FutureKind(val label: String, val blurb: String) {
    REAL("Signed in real life", "The real schools already signed this game. It can't be changed."),
    HOME_AND_HOME("Home-and-home", "Two games, one at each school, in back-to-back seasons. Schools of about the same level."),
    BUY_GAME("Buy game", "A smaller school (or an FCS team) comes to your stadium for one game, and you pay them a guarantee."),
    ROAD_GUARANTEE("Guarantee game", "You visit a much bigger school for one game, and they pay you a guarantee."),
    NEUTRAL("Neutral-site game", "One showcase game at a big stadium away from both campuses. Two big-name programs."),
}

/** One non-conference game signed for a future season. */
@Serializable
class FutureGame(
    val season: Int,
    val homeId: String,
    val awayId: String,
    /** Week of the season calendar (same numbering as the schedule). */
    val week: Int,
    val kind: FutureKind,
    val neutral: Boolean = false,
    val venue: String = "",
    val city: String = "",
    val label: String = "",
    /** Name of an FCS opponent (awayId is "fcs"). */
    val fcsName: String = "",
    /** The school whose head coach signed it ("" for real games). */
    val bookedBy: String = "",
    /** What the home school pays the visitor ($K), for buy and guarantee games. */
    val guaranteeK: Int = 0,
    /** Games of one deal share an id (both halves of a home-and-home); 0 for real games. */
    val dealId: Int = 0,
) {
    fun involves(id: String) = homeId == id || awayId == id
    fun opponentOf(id: String) = if (homeId == id) awayId else homeId
}

/** Future non-conference games (save version 30+). */
@Serializable
class FutureState(
    /** Games head coaches signed in this career (saved). */
    var games: MutableList<FutureGame> = mutableListOf(),
    /** The real signed games apply from [seededFrom] on. */
    var seeded: Boolean = false,
    var seededFrom: Int = 0,
    var nextDealId: Int = 1,
    /** Last season whose game money went into the facilities fund. */
    var settledSeason: Int = 0,
) {
    /**
     * Real games already signed in real life, placed on the calendar from the data pack. Not saved (it would make
     * the save much bigger): rebuilt the same way every time the save is opened.
     */
    @kotlinx.serialization.Transient
    var real: MutableList<FutureGame>? = null

    /** The conference membership [real] was placed with (not saved): a change in membership places them again. */
    @kotlinx.serialization.Transient
    var realKey: String = ""

    /** Real and signed games together. */
    fun all(): List<FutureGame> = (real ?: emptyList<FutureGame>()) + games
}

/** A deal the head coach is thinking about. */
data class Proposal(
    val kind: FutureKind,
    val opponentId: String,
    val season: Int,
    /** Home-and-home: you host the first game. */
    val hostFirst: Boolean = true,
    /** Neutral-site game: index into [FutureSchedule.neutralSites]. */
    val site: Int = 0,
    /** Buy game against an FCS school: its name. */
    val fcsName: String = "",
)

/** A neutral-site classic, taken from the real neutral-site games in the data pack's schedule. */
data class NeutralSite(val venue: String, val city: String, val label: String, val week: Int)

/** One week of a school's schedule in a future season, for the scheduling screen. */
data class FutureWeek(
    val week: Int,
    val date: String,
    /** Opponent id ("fcs" for an FCS school, "" for a bye or an open date). */
    val opponentId: String,
    val home: Boolean,
    val neutral: Boolean,
    val what: Line,
    val game: FutureGame? = null,
    val fcsName: String = "",
    val label: String = "",
) {
    enum class Line { CONFERENCE, ANNUAL, SIGNED, OPEN, BYE }
}

/**
 * Non-conference scheduling (Daniel's pick, December 2026). Conference games follow the league's rotation and
 * a few non-conference rivals meet every year; everything else is signed years ahead by athletic directors and
 * head coaches. Games already signed in real life come from the data pack (future_games.json) and are locked.
 * As head coach you can sign home-and-home series, buy games, guarantee games and neutral-site classics up to
 * [YEARS_AHEAD] seasons out. Any open date left when a season starts is filled by the athletic director.
 *
 * Each school keeps its real number of non-conference games and its real conference weeks (from the data pack's
 * season). Home games bring gate money into the facilities fund; buy games cost a guarantee.
 */
object FutureSchedule {
    const val YEARS_AHEAD = 10
    /** How close (in prestige) two schools must be for each to agree to a home-and-home. */
    const val HOME_AND_HOME_GAP = 15
    /** How much stronger a school must be to pay a guarantee (or to be paid one). */
    const val BUY_GAP = 10
    const val NEUTRAL_GAP = 20
    const val NEUTRAL_MIN_PRESTIGE = 40

    // ---------- the data pack's calendar ----------

    private class Pattern(
        val pack: PackSchedule,
        /** Weeks each school plays a conference game or an every-year rival. */
        val busy: Map<String, Set<Int>>,
        /** Weeks each school plays its other non-conference games in the pack's season. */
        val slots: Map<String, List<Int>>,
        val weekDates: Map<Int, String>,
        val annual: Set<Set<String>>,
    )

    private val pattern: Pattern? by lazy {
        val pack = DataPackLoader.schedule() ?: return@lazy null
        val annual = DataPackLoader.future().annual.filter { it.size == 2 }.map { it.toSet() }.toSet()
        val busy = mutableMapOf<String, MutableSet<Int>>()
        val slots = mutableMapOf<String, MutableList<Int>>()
        for (g in pack.games) {
            val fixed = g.conference || setOf(g.home, g.away) in annual || g.label == ARMY_NAVY
            for (t in listOf(g.home, g.away)) {
                if (t == "fcs") continue
                if (g.label == ARMY_NAVY) continue
                if (fixed) busy.getOrPut(t) { mutableSetOf() }.add(g.week) else slots.getOrPut(t) { mutableListOf() }.add(g.week)
            }
        }
        val dates = pack.games.filter { it.date.length >= 10 }.groupBy { it.week }
            .mapValues { (_, gs) -> gs.groupingBy { it.date.substring(0, 10) }.eachCount().maxBy { it.value }.key }
        Pattern(pack, busy, slots, dates, annual)
    }

    private const val ARMY_NAVY = "Army-Navy Game"

    fun available(): Boolean = pattern != null

    /** Two schools that meet every season outside conference play. */
    fun isAnnual(a: String, b: String): Boolean = pattern?.annual?.contains(setOf(a, b)) == true

    /** How many non-conference games (besides every-year rivals) a school plays each season. */
    fun slotCount(team: String): Int = pattern?.slots?.get(team)?.size ?: 0

    fun regularWeeks(): Int = pattern?.pack?.regularWeeks ?: Schedule.REGULAR_WEEKS_GENERATED

    /** The Saturday of a week in a given season. */
    fun weekDate(week: Int, season: Int): String {
        val p = pattern ?: return ""
        val d = p.weekDates[week] ?: return ""
        return if (season == p.pack.season) d else Schedule.shiftDate(d, season - p.pack.season)
    }

    /** The week of the calendar closest to a real date. */
    fun weekOf(date: String, season: Int): Int? {
        val p = pattern ?: return null
        val d = try { java.time.LocalDate.parse(date.take(10)) } catch (e: Exception) { return null }
        return (1..p.pack.regularWeeks).minByOrNull { w ->
            val wd = weekDate(w, season)
            if (wd.isEmpty()) Long.MAX_VALUE else abs(java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.parse(wd), d))
        }
    }

    // ---------- state ----------

    /** The career's future games, with the real signed games copied in the first time (older saves too). */
    fun state(c: Career, from: Int = c.season + 1): FutureState {
        val st = c.future
        if (!st.seeded) {
            st.seeded = true
            st.seededFrom = from
        }
        // Which real games fit depends on who is in which conference (two league mates don't sign a non-conference
        // game), so they are placed again whenever realignment moves a school: a career that was never reloaded
        // then has exactly the games a reloaded one has.
        val key = st.seededFrom.toString() + "|" + c.teams.joinToString(",") { it.id + ":" + c.info(it.id).conference }
        if (st.real == null || st.realKey != key) {
            // Placed with only the other real games in view, so the result is the same every time.
            val tmp = FutureState().also { it.real = mutableListOf() }
            seedReal(c, tmp, st.seededFrom)
            st.real = tmp.real
            st.realKey = key
        }
        return st
    }

    private fun seedReal(c: Career, st: FutureState, from: Int) {
        val p = pattern ?: return
        val out = st.real!!
        val known = c.teams.map { it.id }.toSet()
        val real = DataPackLoader.future().games
            .filter { it.season >= from && it.season > p.pack.season && it.season <= from + YEARS_AHEAD + 5 }
            .sortedWith(compareBy({ it.season }, { it.date }))
        for (g in real) {
            val home = g.home
            val away = g.away
            if (home != "fcs" && home !in known) continue
            if (away != "fcs" && away !in known) continue
            if (home == "fcs" && away == "fcs") continue
            if (home != "fcs" && away != "fcs") {
                if (c.info(home).conference == c.info(away).conference && c.info(home).conference != "Independent") continue
                if (isAnnual(home, away)) continue
            }
            val teams = listOf(home, away).filter { it != "fcs" }
            if (teams.any { openSlots(c, it, g.season, st) <= 0 }) continue
            if (out.any { it.season == g.season && it.involves(teams[0]) && teams.size > 1 && it.involves(teams[1]) }) continue
            val want = weekOf(g.date, g.season)
            val free = teams.map { freeWeeks(c, it, g.season, st) }.reduce { a, b -> a intersect b }
            val week = want?.takeIf { it in free } ?: pickWeek(teams, free) ?: continue
            out += FutureGame(g.season, home, away, week, FutureKind.REAL, g.neutral, g.venue, g.city, g.label, g.fcsName)
        }
    }

    fun gamesIn(c: Career, season: Int): List<FutureGame> = state(c, season).all().filter { it.season == season }

    fun gamesOf(c: Career, team: String, season: Int, st: FutureState = state(c)): List<FutureGame> =
        st.all().filter { it.season == season && it.involves(team) }

    fun openSlots(c: Career, team: String, season: Int, st: FutureState = state(c)): Int =
        if (team == "fcs") 99 else slotCount(team) - gamesOf(c, team, season, st).size

    fun freeWeeks(c: Career, team: String, season: Int, st: FutureState = state(c)): Set<Int> {
        val p = pattern ?: return emptySet()
        val all = (1..p.pack.regularWeeks).toSet()
        if (team == "fcs") return all
        return all - (p.busy[team] ?: emptySet()) - gamesOf(c, team, season, st).map { it.week }.toSet()
    }

    /** A week both schools can play: their usual non-conference weeks first, earliest first. */
    private fun pickWeek(teams: List<String>, free: Set<Int>): Int? {
        val p = pattern ?: return null
        if (free.isEmpty()) return null
        val usual = teams.map { (p.slots[it] ?: emptyList()).toSet() }
        val both = free.filter { w -> usual.all { w in it } }
        val either = free.filter { w -> usual.any { w in it } }
        return both.minOrNull() ?: either.minOrNull() ?: free.min()
    }

    // ---------- what the head coach can sign ----------

    fun seasonsOpen(c: Career): IntRange = (c.season + 1)..(c.season + YEARS_AHEAD)

    /** Neutral-site classics: the real neutral-site non-conference games of the pack's season, one per stadium. */
    val neutralSites: List<NeutralSite> by lazy {
        val p = pattern ?: return@lazy emptyList()
        p.pack.games.filter { it.neutral && !it.conference && it.venue.isNotBlank() && it.label != ARMY_NAVY && it.week <= 6 }
            .distinctBy { it.venue }.map { NeutralSite(it.venue, it.city, it.label, it.week) }
    }

    /** FCS schools that play FBS teams (names from the real schedule). */
    val fcsNames: List<String> by lazy {
        DataPackLoader.schedule()?.games?.map { it.fcsName }?.filter { it.isNotBlank() }?.distinct()?.sorted() ?: emptyList()
    }

    private fun prestige(c: Career, id: String): Int = if (id == "fcs") Career.FCS_TEAM.prestige else c.ts(id)?.prestige ?: c.info(id).prestige

    private fun power4(c: Career, id: String) = c.info(id).conference in Postseason.POWER4

    /** The seasons a proposal covers (two for a home-and-home). */
    fun seasonsOf(p: Proposal): List<Int> = if (p.kind == FutureKind.HOME_AND_HOME) listOf(p.season, p.season + 1) else listOf(p.season)

    /** Why the deal can't happen, or null when the other school would sign it. */
    fun check(c: Career, p: Proposal): String? {
        if (pattern == null) return "No schedule data"
        val me = c.userTeamId
        val opp = p.opponentId
        if (c.role != Role.HC) return "Only the head coach signs non-conference games"
        if (p.kind == FutureKind.REAL) return "Real games come from real life"
        val seasons = seasonsOf(p)
        if (seasons.any { it !in seasonsOpen(c) }) return "Games can be signed up to $YEARS_AHEAD seasons ahead"
        if (opp == me) return "That's your own team"
        if (opp == "fcs" && (p.kind != FutureKind.BUY_GAME || p.fcsName.isBlank())) return "FCS schools only play buy games"
        if (opp != "fcs") {
            if (c.info(opp).conference == c.info(me).conference && c.info(me).conference != "Independent") return "A conference opponent: the league sets that game"
            if (isAnnual(me, opp)) return "You already play every year"
        }
        val st = state(c)
        for (s in seasons) {
            if (openSlots(c, me, s, st) <= 0) return "You have no open dates in $s"
            if (opp != "fcs" && openSlots(c, opp, s, st) <= 0) return "${c.info(opp).school} has no open dates in $s"
            if (opp != "fcs" && gamesOf(c, me, s, st).any { it.involves(opp) }) return "You already play them in $s"
            if (commonWeeks(c, me, opp, s, st).isEmpty()) return "No week both schools are free in $s"
        }
        val mine = prestige(c, me)
        val theirs = prestige(c, opp)
        val name = if (opp == "fcs") p.fcsName else c.info(opp).school
        return when (p.kind) {
            FutureKind.HOME_AND_HOME -> if (theirs > mine + HOME_AND_HOME_GAP) "$name won't make a return trip to a smaller program" else null
            FutureKind.BUY_GAME -> if (opp != "fcs" && theirs > mine - BUY_GAP) "$name wants a game at home too. Offer a home-and-home." else null
            FutureKind.ROAD_GUARANTEE -> if (theirs < mine + BUY_GAP) "$name won't pay a school at your level. Offer a home-and-home." else null
            FutureKind.NEUTRAL -> when {
                neutralSites.isEmpty() -> "No neutral sites available"
                minOf(mine, theirs) < NEUTRAL_MIN_PRESTIGE -> "The organizers want two big-name programs"
                abs(mine - theirs) > NEUTRAL_GAP -> "Too lopsided for a showcase game"
                else -> null
            }
            FutureKind.REAL -> "Real games come from real life"
        }
    }

    private fun commonWeeks(c: Career, a: String, b: String, season: Int, st: FutureState): Set<Int> =
        freeWeeks(c, a, season, st) intersect freeWeeks(c, b, season, st)

    /** Opponents for a kind of deal in a season: the ones who'd sign first, then by prestige. */
    fun candidates(c: Career, kind: FutureKind, season: Int): List<Pair<String, String?>> {
        val me = c.userTeamId
        return c.teams.map { it.id }.filter { it != me && (c.info(it).conference != c.info(me).conference || c.info(me).conference == "Independent") }
            .map { it to check(c, Proposal(kind, it, season)) }
            .sortedWith(compareBy({ if (it.second == null) 0 else 1 }, { -prestige(c, it.first) }))
    }

    /** What the home school pays a visitor in a buy or guarantee game ($K). */
    fun guaranteeK(c: Career, home: String, visitor: String): Int =
        ((300 + prestige(c, visitor) * 15) * (if (power4(c, home)) 1.0 else 0.6)).roundToInt()

    /** Gate money from one home game for the user's school ($K). */
    fun gateK(c: Career): Int = (Facilities.yearlyIncomeK(c) * 0.10).roundToInt()

    /** What a game does for the user's facilities fund ($K). */
    fun moneyK(c: Career, g: FutureGame): Int {
        val me = c.userTeamId
        if (!g.involves(me)) return 0
        return when {
            g.neutral -> (gateK(c) * 1.5).roundToInt()
            g.homeId == me -> gateK(c) - g.guaranteeK
            g.kind == FutureKind.ROAD_GUARANTEE -> g.guaranteeK
            else -> 0
        }
    }

    /** The games a proposal would add (not yet saved). */
    fun gamesFor(c: Career, p: Proposal, dealId: Int = 0): List<FutureGame> {
        val me = c.userTeamId
        val opp = p.opponentId
        val st = state(c)
        fun week(s: Int) = pickWeek(listOf(me, opp).filter { it != "fcs" }, commonWeeks(c, me, opp, s, st)) ?: 1
        return when (p.kind) {
            FutureKind.HOME_AND_HOME -> listOf(
                FutureGame(p.season, if (p.hostFirst) me else opp, if (p.hostFirst) opp else me, week(p.season), p.kind, bookedBy = me, dealId = dealId),
                FutureGame(p.season + 1, if (p.hostFirst) opp else me, if (p.hostFirst) me else opp, week(p.season + 1), p.kind, bookedBy = me, dealId = dealId),
            )
            FutureKind.BUY_GAME -> listOf(FutureGame(p.season, me, opp, week(p.season), p.kind, fcsName = if (opp == "fcs") p.fcsName else "",
                bookedBy = me, guaranteeK = guaranteeK(c, me, opp), dealId = dealId))
            FutureKind.ROAD_GUARANTEE -> listOf(FutureGame(p.season, opp, me, week(p.season), p.kind, bookedBy = me, guaranteeK = guaranteeK(c, opp, me), dealId = dealId))
            FutureKind.NEUTRAL -> {
                val site = neutralSites.getOrNull(p.site) ?: neutralSites.firstOrNull()
                val free = commonWeeks(c, me, opp, p.season, st)
                val w = site?.week?.takeIf { it in free } ?: week(p.season)
                listOf(FutureGame(p.season, me, opp, w, p.kind, neutral = true, venue = site?.venue ?: "", city = site?.city ?: "",
                    label = site?.label ?: "", bookedBy = me, dealId = dealId))
            }
            FutureKind.REAL -> emptyList()
        }
    }

    fun dealMoneyK(c: Career, p: Proposal): Int = gamesFor(c, p).sumOf { moneyK(c, it) }

    /** Sign the deal. Returns a message for the screen. */
    fun book(c: Career, p: Proposal): String {
        check(c, p)?.let { return it }
        val st = state(c)
        val games = gamesFor(c, p, st.nextDealId++)
        st.games += games
        val me = c.userTeam.school
        val opp = if (p.opponentId == "fcs") p.fcsName else c.info(p.opponentId).school
        val line = when (p.kind) {
            FutureKind.HOME_AND_HOME -> "$me and $opp agree to a home-and-home series: " +
                games.joinToString(" and ") { "${it.season} at ${c.info(it.homeId).school}" } + "."
            FutureKind.BUY_GAME -> "$opp will visit $me in ${p.season} for a ${Recruiting.money(games[0].guaranteeK)} guarantee."
            FutureKind.ROAD_GUARANTEE -> "$me will play at $opp in ${p.season} for a ${Recruiting.money(games[0].guaranteeK)} guarantee."
            FutureKind.NEUTRAL -> "$me and $opp will meet at ${games[0].venue} in ${games[0].city} to open ${p.season}" +
                (if (games[0].label.isNotBlank()) " (${games[0].label})." else ".")
            FutureKind.REAL -> ""
        }
        c.news.add(0, line)
        return line
    }

    /** Backing out of a deal costs a buyout ($K) per game left. */
    fun buyoutK(c: Career, dealId: Int): Int =
        state(c).games.filter { it.dealId == dealId && it.season > c.season }.sumOf { 400 + prestige(c, it.opponentOf(c.userTeamId)) * 10 }

    fun canCancel(c: Career, g: FutureGame): String? {
        if (g.kind == FutureKind.REAL || g.dealId == 0) return "Signed in real life: locked"
        if (c.role != Role.HC) return "Only the head coach can cancel games"
        if (g.bookedBy != c.userTeamId) return "Signed by an earlier staff"
        val left = state(c).games.filter { it.dealId == g.dealId && it.season > c.season }
        if (left.any { it.season < c.season + 2 }) return "Too late: next season's schedule is set"
        if (buyoutK(c, g.dealId) > Facilities.state(c).fundK) return "The facilities fund can't cover the buyout"
        return null
    }

    fun cancel(c: Career, g: FutureGame): String {
        canCancel(c, g)?.let { return it }
        val cost = buyoutK(c, g.dealId)
        Facilities.state(c).fundK -= cost
        state(c).games.removeAll { it.dealId == g.dealId && it.season > c.season }
        val opp = if (g.opponentOf(c.userTeamId) == "fcs") g.fcsName else c.info(g.opponentOf(c.userTeamId)).school
        val line = "${c.userTeam.school} paid a ${Recruiting.money(cost)} buyout to cancel its games with $opp."
        c.news.add(0, line)
        return line
    }

    // ---------- season start ----------

    /** Game money for this season's signed games goes into the facilities fund (once a season). */
    fun settle(c: Career) {
        val st = state(c)
        if (st.settledSeason >= c.season) return
        st.settledSeason = c.season
        val total = st.games.filter { it.season == c.season && it.kind != FutureKind.REAL && it.involves(c.userTeamId) }.sumOf { moneyK(c, it) }
        if (total == 0) return
        Facilities.state(c).fundK += total
        c.news.add(0, "Non-conference game money: ${if (total > 0) "+" else "-"}${Recruiting.money(abs(total))} for the facilities fund.")
        // Games long past are dropped so the save stays small.
        st.games.removeAll { it.season < c.season - 1 }
    }

    /** A school's season, week by week, as it stands now. */
    fun weeks(c: Career, team: String, season: Int): List<FutureWeek> {
        val p = pattern ?: return emptyList()
        val st = state(c)
        val sched = Schedule.forSeason(c, Random(season * 7L), season, preview = true).filter { it.involves(team) }
        val signed = gamesOf(c, team, season, st)
        return (1..p.pack.regularWeeks).map { w ->
            val date = weekDate(w, season)
            val f = signed.firstOrNull { it.week == w }
            val g = sched.firstOrNull { it.week == w }
            when {
                f != null -> FutureWeek(w, date, f.opponentOf(team), f.homeId == team, f.neutral, FutureWeek.Line.SIGNED, f, f.fcsName, f.label)
                g == null -> FutureWeek(w, date, "", false, false, FutureWeek.Line.BYE)
                g.conference -> FutureWeek(w, date, g.opponentOf(team), g.homeId == team, g.neutral, FutureWeek.Line.CONFERENCE, label = g.label)
                isAnnual(g.homeId, g.awayId) -> FutureWeek(w, date, g.opponentOf(team), g.homeId == team, g.neutral, FutureWeek.Line.ANNUAL, label = g.rivalry)
                else -> FutureWeek(w, date, "", false, false, FutureWeek.Line.OPEN)
            }
        }
    }
}
