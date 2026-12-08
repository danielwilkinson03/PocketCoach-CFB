package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Role
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * The recruiting calendar, following the real NCAA FBS calendar (simplified to the game's weeks):
 * fall evaluation period during the season, a contact period from rivalry week to the early signing period and again
 * in January, dead periods around the bowls and National Signing Day, and a quiet period in spring and summer.
 */
@Serializable
enum class RecruitPeriod(val label: String, val rules: String) {
    EVALUATION("Evaluation period", "Coaches watch prospects play: scouting costs 2 hours. Official visits on home weekends. No in-home visits."),
    CONTACT("Contact period", "In-home visits are open. Official visits too."),
    QUIET("Quiet period", "Prospects can visit campus, but coaches can't visit them at home."),
    DEAD("Dead period", "No in-person contact: calls, film scouting and offers only."),
}

/** What kind of summer camp you hold in June. */
@Serializable
enum class CampKind(val label: String, val blurb: String) {
    MEGA("Mega camp on campus", "About 40 prospects from your state, nearby states and your pipelines. Light scouting on each."),
    POSITION("Elite position camp", "About 18 of the best prospects at one position group, from anywhere. Deep scouting and a bigger boost."),
    SATELLITE("Satellite camp", "Take your staff to one state. About 25 of its prospects come, and the pipeline there grows."),
}

/** Position groups for an elite camp. */
@Serializable
enum class CampGroup(val label: String, val positions: Set<Position>) {
    QB("Quarterbacks", setOf(Position.QB)),
    SKILL("Backs and receivers", setOf(Position.RB, Position.WR, Position.TE)),
    TRENCHES("Linemen", setOf(Position.OL, Position.DL)),
    BACK_SEVEN("Linebackers and DBs", setOf(Position.LB, Position.CB, Position.S)),
}

@Serializable
class CampPlan(val kind: CampKind = CampKind.MEGA, val state: String = "", val group: CampGroup = CampGroup.QB)

/** Your program's recruiting ground, kept across seasons (save version 18). */
@Serializable
class TrailState(
    /** The school these pipelines belong to; they are rebuilt from the data pack after a job change. */
    var schoolId: String = "",
    /** State -> pipeline strength 0..100. */
    val pipelines: MutableMap<String, Int> = mutableMapOf(),
    /** "High school|ST" -> players it has sent you. Two or more makes it a feeder school. */
    val feeders: MutableMap<String, Int> = mutableMapOf(),
    /** The camp to hold next summer (picked during spring practice). Null = staff run a mega camp. */
    var campPlan: CampPlan? = null,
    /** What happened at the last summer camp, for the recruiting board. */
    val campReport: MutableList<String> = mutableListOf(),
    /** Last season the yearly pipeline drift was applied. */
    var driftSeason: Int = 0,
)

/** Recruiting calendar, official visits picked by game, in-home visits, summer camps and pipelines. */
object RecruitingTrail {
    const val FEEDER_MIN = 2

    // ---------- calendar ----------

    fun period(c: Career): RecruitPeriod = when (c.phase) {
        SeasonPhase.REGULAR -> if (c.week >= c.regularWeeks - 1) RecruitPeriod.CONTACT else RecruitPeriod.EVALUATION
        SeasonPhase.CONF_CHAMP -> RecruitPeriod.CONTACT
        SeasonPhase.POSTSEASON, SeasonPhase.REVIEW -> RecruitPeriod.DEAD
        SeasonPhase.OFFSEASON -> when (c.offseasonStep) {
            OffseasonStep.PORTAL_KEEP, OffseasonStep.PORTAL -> RecruitPeriod.CONTACT
            OffseasonStep.SIGNING -> RecruitPeriod.DEAD
            else -> RecruitPeriod.QUIET
        }
    }

    /** A short line about what changes next on the calendar. */
    fun nextChange(c: Career): String? = when {
        c.phase == SeasonPhase.REGULAR && period(c) == RecruitPeriod.EVALUATION ->
            "Contact period opens in week ${c.regularWeeks - 1} (rivalry week): in-home visits start then."
        c.phase == SeasonPhase.REGULAR || c.phase == SeasonPhase.CONF_CHAMP ->
            "Early signing period at the end of conference championship week. Dead period during the bowls."
        c.phase == SeasonPhase.OFFSEASON && period(c) == RecruitPeriod.CONTACT -> "January contact period: last chance for in-home visits before Signing Day."
        else -> null
    }

    /** Hours an action costs right now (scouting is cheaper while coaches can watch games in person). */
    fun hoursFor(c: Career, a: RecruitAction): Int =
        if (a == RecruitAction.SCOUT && period(c) == RecruitPeriod.EVALUATION) 2 else a.hours

    fun inSeason(c: Career) = c.phase == SeasonPhase.REGULAR || c.phase == SeasonPhase.CONF_CHAMP

    // ---------- official visits ----------

    /** Home games a prospect could visit for: this week's and later, not yet played. */
    fun visitGames(c: Career): List<ScheduledGame> =
        if (!inSeason(c)) emptyList()
        else c.schedule.filter { it.homeId == c.userTeamId && !it.neutral && !it.played && it.week >= c.week }.sortedBy { it.week }

    private fun rankOf(c: Career, id: String) = c.ts(id)?.rank ?: 0

    /** How much a game day sells a recruit before kickoff: opponent, rivalry, your ranking. */
    fun gameAppeal(c: Career, g: ScheduledGame): Double {
        val opp = g.opponentOf(c.userTeamId)
        val oppRank = rankOf(c, opp)
        var f = 1.0
        f += when (oppRank) { in 1..10 -> 0.25; in 11..25 -> 0.12; else -> 0.0 }
        if (g.rivalry.isNotEmpty()) f += 0.2
        if (rankOf(c, c.userTeamId) in 1..25) f += 0.1
        if (g.fcsName.isNotEmpty()) f -= 0.15
        return f
    }

    fun appealLabel(f: Double) = when { f >= 1.35 -> "Huge game"; f >= 1.12 -> "Big game"; f >= 0.95 -> "Normal game"; else -> "Small game" }

    /** The final factor for a visit after the game: the appeal, then a win helps and a loss (worse, a blowout) hurts. */
    fun visitFactor(c: Career, g: ScheduledGame?): Double {
        if (g == null || !g.played || g.homeId != c.userTeamId) return 0.75
        val won = g.winnerId() == c.userTeamId
        val margin = abs((g.homeScore ?: 0) - (g.awayScore ?: 0))
        var f = gameAppeal(c, g) + if (won) 0.25 else -0.15
        if (!won && margin >= 21) f -= 0.15
        return f.coerceIn(0.5, 1.8)
    }

    /** Prospects whose official visit falls on this week's game: the visit happens now, after the final whistle. */
    fun hostVisits(c: Career, st: RecruitingState, log: MutableList<String>) {
        val game = c.schedule.firstOrNull { it.week == c.week && it.involves(c.userTeamId) }
        for (p in st.prospects) {
            if (p.visited || p.signed || p.visitWeek <= 0 || p.visitWeek > c.week) continue
            val g = game?.takeIf { p.visitWeek == c.week }
            val f = visitFactor(c, g)
            val base = 230 * Facilities.visitFactor(c, true) * f * (g?.let { atmosphereLift(c, it) } ?: 1.0)
            val gain = (base * (0.45 + Recruiting.fit(c, c.userTeamId, p)) * pipelineFactor(c, p) * PositionCoaches.recruitingFactor(c, p.position)).roundToInt()
            p.visited = true
            p.interest[c.userTeamId] = ((p.interest[c.userTeamId] ?: 0) + gain).coerceAtMost(1000)
            if (p.id in st.board) {
                val opp = g?.let { c.info(it.opponentOf(c.userTeamId)).school }
                val how = when {
                    g == null -> "toured campus"
                    g.winnerId() == c.userTeamId && f >= 1.3 -> "loved the win over $opp"
                    g.winnerId() == c.userTeamId -> "saw the win over $opp"
                    else -> "watched the loss to $opp"
                }
                log += "Official visit: ${p.stars}★ ${p.position.label} ${p.name} $how (interest ${if (gain >= 0) "+" else ""}${gain / 10})."
            }
        }
    }

    /** A packed, loud stadium sells the school: the pregame show on campus, a color-out, prime time, homecoming. */
    private fun atmosphereLift(c: Career, g: ScheduledGame): Double {
        if (g.homeId != c.userTeamId || g.neutral) return 1.0
        val b = Atmosphere.forGame(c, g)
        var m = 1.0
        if (b.showOnCampus) m += 0.1
        if (b.colorOut.isNotBlank()) m += 0.06
        if (b.primeTime) m += 0.04
        if (b.homecoming) m += 0.02
        return m
    }

    // ---------- in-home visits ----------

    fun inHomeGain(c: Career, p: Prospect): Int {
        var add = 150.0
        if (Motive.COACH in p.motives) add *= 1.5
        if (c.role == Role.HC) add *= 1.15
        return add.roundToInt()
    }

    // ---------- high schools and pipelines ----------

    private val hsFirst = listOf(
        "Cedar Ridge", "Lakeview", "North Valley", "South Pointe", "Oak Grove", "Westfield", "Eastside", "Pine Bluff", "River Oaks",
        "Central", "Heritage", "Liberty", "Mount Vernon", "Grace", "Summit", "Bayside", "Stonebridge", "Fairview", "Highland Park",
        "Clearwater", "Red Hill", "Maple Creek", "Northgate", "Crossroads", "Willow Springs", "Iron Mountain", "Kingswood", "Pleasant Valley",
        "St. Augustine", "St. Thomas", "Bishop Kelly", "Trinity", "Sacred Heart", "Hillcrest", "Prairie View", "Canyon",
    )
    private val hsLast = listOf("High", "High", "High", "Academy", "Prep", "Christian")

    /** The (made-up) high schools of a state, biggest football programs first. */
    fun highSchools(state: String): List<String> {
        val rng = Random(state.hashCode().toLong() * 7919)
        val firsts = hsFirst.shuffled(rng).take(12)
        return firsts.map { f -> if (f.startsWith("St.") || f.startsWith("Bishop") || f == "Trinity" || f == "Sacred Heart") "$f ${listOf("Prep", "Academy", "Catholic")[rng.nextInt(3)]}" else "$f ${hsLast[rng.nextInt(hsLast.size)]}" }
    }

    /** A prospect's high school, fixed by his id and class. Transfers come from a college instead. */
    fun highSchool(season: Int, p: Prospect): String {
        if (p.transfer) return ""
        val schools = highSchools(p.state)
        val u = Random(p.id * 104729L + season * 31L).nextDouble()
        return schools[(schools.size * u.pow(1.6)).toInt().coerceIn(0, schools.size - 1)]
    }

    /** The recruiting cycle always belongs to the current season. */
    fun highSchool(c: Career, p: Prospect) = highSchool(c.season, p)

    private fun feederKey(school: String, state: String) = "$school|$state"

    /** State share of a school's real roster (from the data pack), e.g. Texas: TX 0.6. */
    private val rosterShares: Map<String, Map<String, Double>> by lazy {
        DataPackLoader.rosters().mapValues { (_, list) ->
            val states = list.mapNotNull { it.st?.takeIf { s -> s.length == 2 } }
            if (states.isEmpty()) emptyMap() else states.groupingBy { it }.eachCount().filterValues { it >= 3 }.mapValues { it.value.toDouble() / states.size }
        }
    }

    /** Where a school has always recruited: its starting pipelines, from its real roster. */
    fun basePipelines(c: Career, schoolId: String): Map<String, Int> {
        val shares = rosterShares[schoolId].orEmpty()
        val base = shares.mapValues { (it.value * 220).roundToInt().coerceIn(10, 100) }.toMutableMap()
        val home = c.info(schoolId).state
        if (home.isNotEmpty()) base[home] = maxOf(base[home] ?: 0, 40)
        return base
    }

    /** The user's trail state, rebuilt for a new school after a job change. */
    fun ensure(c: Career): TrailState {
        val t = c.trail
        if (t.schoolId != c.userTeamId) {
            t.schoolId = c.userTeamId
            t.pipelines.clear()
            t.pipelines += basePipelines(c, c.userTeamId)
            t.feeders.clear()
            // Every program has a couple of high schools in its home state it always gets players from.
            val home = c.info(c.userTeamId).state
            if (home.isNotEmpty()) highSchools(home).take(2).forEach { t.feeders[feederKey(it, home)] = FEEDER_MIN }
            t.driftSeason = c.season
        }
        return t
    }

    fun pipeline(c: Career, state: String): Int = ensure(c).pipelines[state] ?: 0

    fun isFeeder(c: Career, p: Prospect): Boolean =
        p.origin == RecruitOrigin.HIGH_SCHOOL && !p.transfer && (ensure(c).feeders[feederKey(highSchool(c, p), p.state)] ?: 0) >= FEEDER_MIN

    /** Effort on a prospect from a pipeline state or a feeder school goes further (up to +55%). */
    fun pipelineFactor(c: Career, p: Prospect): Double {
        if (p.transfer) return 1.0
        return 1.0 + pipeline(c, p.state) / 250.0 + if (isFeeder(c, p)) 0.15 else 0.0
    }

    fun pipelineLabel(strength: Int) = when { strength >= 70 -> "Strong"; strength >= 40 -> "Solid"; strength >= 15 -> "Growing"; else -> "Thin" }

    /** A computer school's pull in a state, from its real roster (1.0 = none, up to about 2.2). */
    fun aiPipelineFactor(schoolId: String, state: String): Double = 1.0 + (rosterShares[schoolId]?.get(state) ?: 0.0) * 2.0

    /** Signees grow the pipeline in their state and at their high school. */
    fun recordSignees(c: Career, signees: List<Prospect>) {
        val t = ensure(c)
        // International signees don't build a state pipeline, and only high schools become feeder schools.
        for (p in signees.filter { !it.transfer && !it.international }) {
            t.pipelines[p.state] = ((t.pipelines[p.state] ?: 0) + (if (p.stars >= 5) 12 else if (p.stars == 4) 9 else 6)).coerceAtMost(100)
            if (p.juco) continue
            val key = feederKey(highSchool(c, p), p.state)
            t.feeders[key] = (t.feeders[key] ?: 0) + 1
        }
    }

    /** Once a year pipelines drift back toward where the school has always recruited. */
    fun yearlyDrift(c: Career) {
        val t = ensure(c)
        if (t.driftSeason >= c.season) return
        t.driftSeason = c.season
        val base = basePipelines(c, c.userTeamId)
        for (s in (t.pipelines.keys + base.keys).toSet()) {
            val now = t.pipelines[s] ?: 0
            val b = base[s] ?: 0
            val next = when { now > b -> now - 3; now < b -> minOf(b, now + 2); else -> now }
            if (next <= 0) t.pipelines.remove(s) else t.pipelines[s] = next
        }
    }

    /** Extra starting interest in your school for a prospect from a pipeline state or feeder school. */
    fun startBonus(c: Career, p: Prospect): Int = if (p.transfer) 0 else pipeline(c, p.state) + if (isFeeder(c, p)) 60 else 0

    // ---------- summer camp ----------

    /** Hold last summer's camp: attendees are scouted and warm up to you before the season (and summer commits). */
    fun summerCamp(c: Career, st: RecruitingState) {
        val t = ensure(c)
        yearlyDrift(c)
        val plan = t.campPlan ?: CampPlan(CampKind.MEGA)
        val rng = Random(c.worldSeed * 17 + c.season)
        val home = c.info(c.userTeamId).state
        val pool = st.prospects.filter { !it.transfer && it.committedTo == null && Recruiting.ownsPosition(c.role, it.position) }
        val attendees = when (plan.kind) {
            CampKind.MEGA -> pool.filter { it.state == home || Recruiting.neighbors(home, it.state) || pipeline(c, it.state) >= 15 }.shuffled(rng).take(40)
            CampKind.POSITION -> pool.filter { it.position in plan.group.positions }.sortedBy { it.nationalRank }.take(45).shuffled(rng).take(18)
            CampKind.SATELLITE -> pool.filter { it.state == plan.state }.shuffled(rng).take(25)
        }
        val (scout, boost) = when (plan.kind) { CampKind.MEGA -> 1 to 60; CampKind.POSITION -> 2 to 100; CampKind.SATELLITE -> 1 to 85 }
        for (p in attendees) {
            p.campAttended = true
            p.scouted = (p.scouted + scout).coerceAtMost(3)
            val gain = (boost * (0.45 + Recruiting.fit(c, c.userTeamId, p)) * pipelineFactor(c, p) * PositionCoaches.recruitingFactor(c, p.position)).roundToInt()
            p.interest[c.userTeamId] = ((p.interest[c.userTeamId] ?: 0) + gain).coerceAtMost(1000)
        }
        if (plan.kind == CampKind.SATELLITE && plan.state.isNotEmpty()) t.pipelines[plan.state] = ((t.pipelines[plan.state] ?: 0) + 6).coerceAtMost(100)
        t.campReport.clear()
        val where = when (plan.kind) {
            CampKind.MEGA -> "Mega camp on campus"
            CampKind.POSITION -> "Elite ${plan.group.label.lowercase()} camp"
            CampKind.SATELLITE -> "Satellite camp in ${plan.state}"
        }
        t.campReport += "$where: ${attendees.size} prospects worked out for your staff (${attendees.count { it.stars >= 4 }} with 4 or 5 stars)."
        attendees.sortedBy { it.nationalRank }.take(3).forEach { t.campReport += "Stood out: ${it.stars}★ ${it.position.label} ${it.name} (${it.state})" }
        t.campPlan = null
    }

    /** States the user could take a satellite camp to: the ones with the most prospects, then your pipelines. */
    fun campStates(c: Career): List<String> {
        val t = ensure(c)
        val big = listOf("TX", "FL", "GA", "CA", "AL", "LA", "OH", "NC", "PA", "MS", "TN", "SC", "VA", "AZ", "MI", "NJ", "MD", "IL")
        return (t.pipelines.entries.sortedByDescending { it.value }.map { it.key } + big).distinct().take(16)
    }
}
