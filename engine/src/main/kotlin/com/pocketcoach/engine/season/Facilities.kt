package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.Role
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * The five parts of a football program's facilities. Each has a level (1 = bare bones, 5 = best in the country)
 * and a condition that wears down every year, so facilities need upkeep to stay current (the "arms race").
 * [costM] is the price in $M of each level step at a Power 4 school (level x costM); smaller programs build smaller.
 */
@Serializable
enum class FacilityArea(
    val label: String,
    val blurb: String,
    val effect: String,
    /** How much recruits weigh this area when they judge your facilities. */
    val recruitWeight: Int,
    val costM: Double,
    /** Offseasons an upgrade takes to build. */
    val buildYears: Int,
) {
    WEIGHT_ROOM("Weight room", "Strength and conditioning center", "More growth every offseason and fewer game injuries", 1, 3.0, 1),
    MEDICAL("Training room", "Sports medicine, rehab and recovery", "Injured players heal faster and fewer get hurt in practice", 1, 3.0, 1),
    INDOOR("Indoor practice facility", "Full indoor field for bad-weather days", "Players improve more from weekly practice", 1, 8.0, 1),
    FOOTBALL_BUILDING("Football building", "Locker room, players' lounge, academic center and recruiting suite", "Recruits care about this most, official visits go better, and the academic center helps grades", 3, 10.0, 1),
    STADIUM("Stadium", "Seating, video board and premium suites", "More donor money each year and better game-day visits", 2, 18.0, 2),
}

@Serializable
enum class ProjectKind(val label: String) { UPGRADE("Upgrade"), RENOVATE("Renovation") }

@Serializable
class FacilityLevel(val area: FacilityArea, var level: Int, var condition: Int)

/** Construction underway: finishes when the season [readySeason] starts. */
@Serializable
class FacilityProject(val area: FacilityArea, val kind: ProjectKind, val costK: Int, val readySeason: Int)

/** The user's school's facilities. Belongs to the school: taking a new job means a new school's facilities. */
@Serializable
class FacilityState(
    val teamId: String,
    val areas: MutableList<FacilityLevel>,
    /** Money in the facilities fund, in $K. */
    var fundK: Int,
    val projects: MutableList<FacilityProject> = mutableListOf(),
    /** The athletic director decides upgrades (always, when you're a coordinator). */
    var adHandles: Boolean = false,
    /** Season of the last donor campaign (one a year). */
    var lastCampaignSeason: Int = 0,
    /** Season whose yearly upkeep and donations were already applied. */
    var lastYearlySeason: Int = 0,
)

/**
 * Facility upgrades (approved feature, December 2026). As head coach you spend the facilities fund (yearly donor
 * money, more after winning and with a bigger stadium, plus a once-a-year donor campaign) on upgrades and
 * renovations. They finish over the offseason and have real effects: recruiting (the Facilities motive and visits),
 * offseason growth, weekly practice growth, injuries and healing. As OC or DC the athletic director decides.
 */
object Facilities {
    const val MAX_LEVEL = 5

    fun state(c: Career): FacilityState {
        val f = c.facilities
        if (f != null && f.teamId == c.userTeamId) return f
        val fresh = initial(c)
        c.facilities = fresh
        return fresh
    }

    /** Build a school's starting facilities from its data pack facilities grade. */
    private fun initial(c: Career): FacilityState {
        val info = c.userTeam
        val rng = Random(c.worldSeed + info.id.hashCode() * 17L)
        val base = (info.facilities - 15) / 16.0
        val areas = FacilityArea.entries.map { a ->
            val lvl = (base + rng.nextDouble(-0.6, 0.6) + (if (a == FacilityArea.STADIUM) (info.brand - 50) / 60.0 else 0.0))
                .roundToInt().coerceIn(1, MAX_LEVEL)
            FacilityLevel(a, lvl, rng.nextInt(60, 96))
        }.toMutableList()
        return FacilityState(info.id, areas, fundK = yearlyIncomeK(c, areas) / 2, adHandles = c.role != Role.HC,
            lastYearlySeason = c.season, lastCampaignSeason = 0)
    }

    fun level(c: Career, a: FacilityArea): FacilityLevel = state(c).areas.first { it.area == a }

    /** 0..99 score for one area: level sets the ceiling, worn-down condition takes up to a fifth off. */
    fun score(f: FacilityLevel): Int = ((15 + f.level * 16) * (0.8 + 0.2 * f.condition / 100.0)).roundToInt().coerceIn(1, 99)

    /** Your facilities grade 1..99 as recruits see it (the same scale as other schools' data pack grade). */
    fun grade(c: Career): Int {
        val areas = state(c).areas
        return (areas.sumOf { score(it) * it.area.recruitWeight }.toDouble() / areas.sumOf { it.area.recruitWeight }).roundToInt()
    }

    fun gradeLetter(g: Int): String = when {
        g >= 90 -> "A+"; g >= 83 -> "A"; g >= 77 -> "A-"; g >= 71 -> "B+"; g >= 65 -> "B"; g >= 59 -> "B-"
        g >= 53 -> "C+"; g >= 47 -> "C"; g >= 41 -> "C-"; g >= 33 -> "D"; else -> "F"
    }

    /** Where your facilities rank nationally among the other schools' grades (1 = best). */
    fun nationalRank(c: Career): Int {
        val mine = grade(c)
        return 1 + c.teamInfo.count { it.id != c.userTeamId && it.id in c.teams.map { t -> t.id } && it.facilities > mine }
    }

    // ---------- money ----------

    private fun power4(c: Career) = c.userTeam.conference in Postseason.POWER4

    /** Smaller programs build smaller (and cheaper) buildings. */
    private fun costScale(c: Career) = if (power4(c)) 1.0 else 0.45

    /** Yearly donations to the facilities fund ($K): program size, last season's wins, and stadium size. */
    fun yearlyIncomeK(c: Career, areas: List<FacilityLevel> = state(c).areas): Int {
        val info = c.userTeam
        val nil = if (info.nilBudget > 0) info.nilBudget else 2.0 + c.userSeason.prestige * 0.15
        val wins = c.history.lastOrNull { it.teamId == c.userTeamId }?.wins ?: 6
        val winFactor = (1.0 + (wins - 6) * 0.05).coerceIn(0.7, 1.4)
        val stadium = areas.firstOrNull { it.area == FacilityArea.STADIUM }?.level ?: 2
        val ad = if (c.ad?.teamId == c.userTeamId) AthleticDirectors.facilitiesFactor(c) else 1.0
        return ((nil * 1000 * 1.0 + 2500) * winFactor * (0.92 + stadium * 0.04) * ad).roundToInt()
    }

    fun upgradeCostK(c: Career, a: FacilityArea): Int {
        val next = level(c, a).level + 1
        return (a.costM * next * costScale(c) * 1000).roundToInt()
    }

    /** A renovation brings condition back to 100 for about a quarter of an upgrade's price. */
    fun renovateCostK(c: Career, a: FacilityArea): Int {
        val f = level(c, a)
        return (a.costM * f.level * costScale(c) * 1000 * 0.25 * (100 - f.condition) / 50.0).roundToInt().coerceAtLeast(100)
    }

    fun costK(c: Career, a: FacilityArea, kind: ProjectKind) = if (kind == ProjectKind.UPGRADE) upgradeCostK(c, a) else renovateCostK(c, a)

    fun projectFor(c: Career, a: FacilityArea): FacilityProject? = state(c).projects.firstOrNull { it.area == a }

    /** Why a project can't start, or null when it can. */
    fun canStart(c: Career, a: FacilityArea, kind: ProjectKind): String? {
        val st = state(c)
        val f = level(c, a)
        if (c.role != Role.HC) return "The athletic director and head coach decide facilities"
        if (projectFor(c, a) != null) return "Already under construction"
        if (kind == ProjectKind.UPGRADE && f.level >= MAX_LEVEL) return "Already the best in the country"
        if (kind == ProjectKind.RENOVATE && f.condition >= 90) return "In great shape already"
        if (costK(c, a, kind) > st.fundK) return "Not enough in the fund"
        return null
    }

    /** Start an upgrade or renovation. It opens when the next season starts (stadium upgrades take two). */
    fun start(c: Career, a: FacilityArea, kind: ProjectKind): String {
        canStart(c, a, kind)?.let { return it }
        return build(c, a, kind, "You approved")
    }

    /** Once a year the head coach can hit the road with the boosters. Bigger after winning and with a better reputation. */
    fun canCampaign(c: Career): String? {
        if (c.role != Role.HC) return "Only the head coach leads donor campaigns"
        if (state(c).lastCampaignSeason >= c.season) return "You already held one this year"
        return null
    }

    fun campaign(c: Career): String {
        canCampaign(c)?.let { return it }
        val st = state(c)
        val rng = Random(c.worldSeed + c.season * 53L + c.userTeamId.hashCode())
        val us = c.userSeason
        val momentum = 0.7 + c.reputation / 100.0 + (us.wins - us.losses).coerceIn(-6, 10) * 0.03 + (if (us.rank in 1..25) 0.15 else 0.0)
        val raised = (yearlyIncomeK(c) * 0.35 * momentum * rng.nextDouble(0.75, 1.3)).roundToInt().coerceAtLeast(200)
        st.fundK += raised
        st.lastCampaignSeason = c.season
        val line = "Donor campaign raised ${Recruiting.money(raised)} for facilities."
        c.news.add(0, line)
        return line
    }

    // ---------- yearly upkeep (called when a season starts) ----------

    fun startOfSeason(c: Career) {
        val st = state(c)
        if (st.lastYearlySeason >= c.season) return
        st.lastYearlySeason = c.season
        val rng = Random(c.worldSeed + c.season * 61L)
        // Everything wears down, and rivals keep building: an untouched facility slips about a level every 8-10 years.
        st.areas.forEach { it.condition = (it.condition - rng.nextInt(5, 10)).coerceAtLeast(0) }
        val done = st.projects.filter { it.readySeason <= c.season }
        for (p in done) {
            val f = st.areas.first { it.area == p.area }
            if (p.kind == ProjectKind.UPGRADE) f.level = (f.level + 1).coerceAtMost(MAX_LEVEL)
            f.condition = 100
            c.news.add(0, if (p.kind == ProjectKind.UPGRADE) "The upgraded ${p.area.label.lowercase()} is open (level ${f.level})." else "The renovated ${p.area.label.lowercase()} is open.")
        }
        st.projects.removeAll(done.toSet())
        st.fundK += yearlyIncomeK(c)
        if (st.adHandles || c.role != Role.HC) adSpends(c)
    }

    /** The athletic director's plan: fix anything badly worn, then upgrade what recruits care about most. */
    fun adSpends(c: Career) {
        val st = state(c)
        val byNeed = st.areas.filter { projectFor(c, it.area) == null }
        val worn = byNeed.filter { it.condition < 55 }.minByOrNull { it.condition }
        if (worn != null && renovateCostK(c, worn.area) <= st.fundK) build(c, worn.area, ProjectKind.RENOVATE, "The athletic director approved")
        val up = byNeed.filter { it.level < MAX_LEVEL && projectFor(c, it.area) == null }
            .sortedWith(compareBy<FacilityLevel> { it.level }.thenByDescending { it.area.recruitWeight })
            .firstOrNull { upgradeCostK(c, it.area) <= st.fundK * 0.8 }
        if (up != null) build(c, up.area, ProjectKind.UPGRADE, "The athletic director approved")
    }

    private fun build(c: Career, a: FacilityArea, kind: ProjectKind, who: String): String {
        val st = state(c)
        val cost = costK(c, a, kind)
        st.fundK -= cost
        val years = if (kind == ProjectKind.UPGRADE) a.buildYears else 1
        st.projects += FacilityProject(a, kind, cost, c.season + years)
        val noun = kind.label.lowercase()
        val line = "$who ${if (noun.first() in "aeiou") "an" else "a"} $noun of the ${a.label.lowercase()} (${Recruiting.money(cost)}), ready for the ${c.season + years} season."
        c.news.add(0, line)
        return line
    }

    // ---------- effects on the rest of the game ----------

    private fun lvl(c: Career, a: FacilityArea) = level(c, a).let { it.level - (if (it.condition < 40) 1 else 0) }.coerceIn(1, MAX_LEVEL)

    /** Extra offseason growth points for every returning player (weight room). */
    fun offseasonGrowthBonus(c: Career): Int = when (lvl(c, FacilityArea.WEIGHT_ROOM)) { 5 -> 2; 4 -> 1; else -> 0 }

    /** Multiplier on game injury chance (weight room): 1.09 at level 1, 0.85 at level 5. */
    fun gameInjuryFactor(c: Career): Double = 1.15 - 0.06 * lvl(c, FacilityArea.WEIGHT_ROOM)

    /** Multiplier on practice injury chance (training room): 1.12 at level 1, 0.80 at level 5. */
    fun practiceInjuryFactor(c: Career): Double = 1.2 - 0.08 * lvl(c, FacilityArea.MEDICAL)

    /** Chance each week that an injured player heals an extra week (training room). */
    fun fastHealChance(c: Career): Double = when (lvl(c, FacilityArea.MEDICAL)) { 5 -> 0.45; 4 -> 0.3; 3 -> 0.15; else -> 0.0 }

    /** Multiplier on weekly practice growth (indoor facility): 0.95 at level 1, 1.15 at level 5. */
    fun practiceGrowthFactor(c: Career): Double = 0.9 + 0.05 * lvl(c, FacilityArea.INDOOR)

    /** Multiplier on official visits: the football building always matters, the stadium on home game days. */
    fun visitFactor(c: Career, homeGame: Boolean): Double {
        val building = score(level(c, FacilityArea.FOOTBALL_BUILDING))
        val stadium = score(level(c, FacilityArea.STADIUM))
        val s = if (homeGame) (building + stadium) / 2.0 else building.toDouble()
        return 0.85 + 0.3 * s / 100.0
    }

    /** Home crowd boost 0..0.15 from the stadium, for the game-day crowd model. */
    /** Academic center in the football building: a small lift to every player's semester grades (GPA x100). */
    fun academicBonus(c: Career): Int = (lvl(c, FacilityArea.FOOTBALL_BUILDING) - 1) * 3

    fun stadiumCrowdBonus(c: Career): Double = (lvl(c, FacilityArea.STADIUM) - 1) * 0.0375
}
