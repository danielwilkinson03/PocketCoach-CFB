package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.Names
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.PositionGroup
import com.pocketcoach.engine.model.Role
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt
import kotlin.random.Random

/** A position coach (QB coach, OL coach and so on). Ratings 1..99. */
@Serializable
class PositionCoach(
    val name: String,
    val group: PositionGroup,
    /** How well he sells the school to players at his position. */
    val recruiting: Int,
    /** How fast his players grow. */
    val development: Int,
    /** Yearly salary in $K. */
    val salaryK: Int,
    val age: Int,
    /** Seasons on your staff. */
    val years: Int = 0,
) {
    val overall get() = ((recruiting + development) / 2.0).roundToInt()
    val title get() = PositionCoaches.title(group)

    fun copyWith(salaryK: Int = this.salaryK, years: Int = this.years, age: Int = this.age) =
        PositionCoach(name, group, recruiting, development, salaryK, age, years)
}

/**
 * Position coaches, one per practice group, working under the coordinators (docs/design/season-and-career.md).
 *
 * Each one only touches his own group, and only a little, measured against the staff a school of your size
 * usually has (so a computer team, which has a typical staff, is the even line):
 * - Development: in-season growth for his players is up to 15% faster (or slower), and a coach well above the
 *   usual level adds 1 point of offseason growth to his players with room to grow.
 * - Recruiting: interest from your calls, visits, offers and camps for prospects at his positions is up to 20% higher
 *   (or 15% lower).
 *
 * The head coach hires and fires all of them. The OC runs the offensive position coaches and the DC the
 * defensive ones; the special teams coach answers to the head coach. They have their own budget.
 * Good ones get hired away as coordinators after the season. An open spot is filled by a graduate
 * assistant (weak ratings) until the next season starts, when the school hires someone.
 */
object PositionCoaches {
    /** Ratings an empty spot counts as (a graduate assistant filling in). */
    const val VACANT_RATING = 40
    const val MIN_SALARY_K = 60

    val OFFENSE = listOf(PositionGroup.QB, PositionGroup.RB, PositionGroup.WR, PositionGroup.TE, PositionGroup.OL)
    val DEFENSE = listOf(PositionGroup.DL, PositionGroup.LB, PositionGroup.DB)

    fun title(g: PositionGroup) = when (g) {
        PositionGroup.QB -> "Quarterbacks coach"
        PositionGroup.RB -> "Running backs coach"
        PositionGroup.WR -> "Wide receivers coach"
        PositionGroup.TE -> "Tight ends coach"
        PositionGroup.OL -> "Offensive line coach"
        PositionGroup.DL -> "Defensive line coach"
        PositionGroup.LB -> "Linebackers coach"
        PositionGroup.DB -> "Defensive backs coach"
        PositionGroup.ST -> "Special teams coordinator"
    }

    /** Who a position coach answers to. */
    fun boss(g: PositionGroup): Role = when (g) {
        in OFFENSE -> Role.OC
        in DEFENSE -> Role.DC
        else -> Role.HC
    }

    /** Can the user hire and fire this group's coach? Head coach: all. Coordinators: their own side. */
    fun canManage(c: Career, g: PositionGroup) = c.role == Role.HC || boss(g) == c.role

    /** The rating a school of this size usually has on its staff (computer teams' even line). */
    fun usualLevel(c: Career): Int = (40 + c.userSeason.prestige / 2).coerceIn(35, 90)

    fun coach(c: Career, g: PositionGroup): PositionCoach? = c.positionCoaches.firstOrNull { it.group == g }

    /** In-season growth speed for a group (1.0 = a typical staff). */
    fun developmentFactor(c: Career, g: PositionGroup): Double =
        (1 + ((coach(c, g)?.development ?: VACANT_RATING) - usualLevel(c)) * 0.006).coerceIn(0.85, 1.15)

    /** Extra offseason growth points for a group's players with room to grow (0 or 1). */
    fun offseasonBonus(c: Career, g: PositionGroup): Int =
        if ((coach(c, g)?.development ?: VACANT_RATING) - usualLevel(c) >= 10) 1 else 0

    /** Recruiting interest multiplier for prospects at [pos] (1.0 = a typical staff). */
    fun recruitingFactor(c: Career, pos: Position): Double =
        (1 + ((coach(c, pos.group)?.recruiting ?: VACANT_RATING) - usualLevel(c)) * 0.008).coerceIn(0.85, 1.2)

    /** Percent text for a factor, like "+6%" or "-3%". */
    fun edgeText(f: Double): String = ((f - 1) * 100).roundToInt().let { if (it >= 0) "+$it%" else "$it%" }

    /** Yearly budget for all nine position coaches, in $K. Real Power 4 assistants earn about $400K-$1.2M. */
    fun budgetK(c: Career): Int {
        val info = c.userTeam
        val brand = if (info.brand > 0) info.brand else c.userSeason.prestige
        val p4 = info.conference in Postseason.POWER4
        // Never less than every spot at the minimum salary.
        return ((if (p4) 2600 else 800) + brand * (if (p4) 45 else 14)).toInt().coerceAtLeast(PositionGroup.entries.size * MIN_SALARY_K)
    }

    fun payrollK(c: Career) = c.positionCoaches.sumOf { it.salaryK }

    private fun salaryFor(c: Career, overall: Int, rng: Random): Int {
        val p4 = c.userTeam.conference in Postseason.POWER4
        return if (p4) 150 + (overall - 40).coerceAtLeast(0) * 14 + rng.nextInt(0, 80)
        else 70 + (overall - 40).coerceAtLeast(0) * 4 + rng.nextInt(0, 40)
    }

    private fun make(c: Career, g: PositionGroup, level: Int, rng: Random): PositionCoach {
        val rec = (level + rng.nextInt(-12, 13)).coerceIn(30, 97)
        val dev = (level + rng.nextInt(-12, 13)).coerceIn(30, 97)
        val name = "${Names.first[rng.nextInt(Names.first.size)]} ${Names.last[rng.nextInt(Names.last.size)]}"
        return PositionCoach(name, g, rec, dev, salaryFor(c, (rec + dev) / 2, rng), rng.nextInt(28, 64))
    }

    /** Fill empty spots (new careers, old saves, a new job, a new season) within the budget, and make sure there's a pool. */
    fun ensure(c: Career) {
        val rng = Random(c.worldSeed + c.season * 307L + c.userTeamId.hashCode())
        val level = usualLevel(c)
        val hired = PositionGroup.entries.filter { coach(c, it) == null }.map { make(c, it, level, rng) }
        if (hired.isNotEmpty()) {
            // The school pays what the budget allows: new hires' salaries are scaled to fit, leaving about a tenth
            // of the budget free so there's room to upgrade a spot.
            // Use the reserve too when that's what it takes to pay everyone the minimum within the budget.
            val room = maxOf((budgetK(c) * 0.9).toInt() - payrollK(c), minOf(budgetK(c) - payrollK(c), hired.size * MIN_SALARY_K))
            val asked = hired.sumOf { it.salaryK }
            var scaled = hired.map { it.copyWith(salaryK = (it.salaryK.toLong() * room.coerceAtLeast(0) / asked).toInt().coerceAtLeast(MIN_SALARY_K)) }
            // The minimum salary floor must not push the new hires past the room: everyone gets the minimum plus a share of the rest.
            if (scaled.sumOf { it.salaryK } > room) {
                val spare = (room - hired.size * MIN_SALARY_K).coerceAtLeast(0)
                scaled = hired.map { it.copyWith(salaryK = MIN_SALARY_K + (it.salaryK.toLong() * spare / asked).toInt()) }
            }
            c.positionCoaches += if (asked > room) scaled else hired
        }
        if (c.positionPool.isEmpty()) buildPool(c, rng)
    }

    /** Two or three candidates for every spot, from a bit below the usual level to well above it. */
    fun buildPool(c: Career, rng: Random) {
        val level = usualLevel(c)
        c.positionPool = PositionGroup.entries.flatMap { g -> List(2 + rng.nextInt(2)) { i -> make(c, g, (level - 6 + i * 8 + rng.nextInt(-3, 4)).coerceIn(35, 92), rng) } }.toMutableList()
    }

    /** A new job: the old school's position coaches stay behind. */
    fun newJob(c: Career) {
        c.positionCoaches.clear()
        c.positionPool.clear()
        ensure(c)
    }

    /**
     * Season end: everyone gets a year older, good position coaches may leave to become coordinators (more likely
     * after a winning year), and a fresh pool of candidates is built. Returns news lines.
     */
    fun carousel(c: Career): List<String> {
        val rng = Random(c.worldSeed + c.season * 317L + 5)
        val news = mutableListOf<String>()
        val level = usualLevel(c)
        val good = c.userSeason.wins >= 9
        c.positionCoaches = c.positionCoaches.mapNotNull { co ->
            val chance = ((co.overall - level - 4) * 2).coerceAtLeast(0) + (if (good) 8 else 0) + (if (co.age >= 62) 15 else 0)
            if (rng.nextInt(100) < chance.coerceAtMost(40)) {
                news += if (co.age >= 62) "Your ${co.title.lowercase()} ${co.name} retired."
                else {
                    val dest = c.teams.filter { it.id != c.userTeamId }.randomOrNull(rng)?.let { c.info(it.id).school } ?: "another school"
                    "Your ${co.title.lowercase()} ${co.name} left to become a coordinator at $dest."
                }
                null
            } else co.copyWith(years = co.years + 1, age = co.age + 1)
        }.toMutableList()
        buildPool(c, rng)
        return news
    }

    /** Hire from the pool, replacing the current coach. Returns a problem, or null when hired. A cheaper hire is always allowed. */
    fun hire(c: Career, co: PositionCoach): String? {
        if (!canManage(c, co.group)) return "The ${boss(co.group).longLabel.lowercase()} hires this coach"
        val replacing = coach(c, co.group)
        val payroll = payrollK(c) - (replacing?.salaryK ?: 0) + co.salaryK
        val cheaper = replacing != null && co.salaryK <= replacing.salaryK
        // Empty spots are filled at the minimum salary when the season starts, so that money is kept back.
        val stillOpen = PositionGroup.entries.count { it != co.group && coach(c, it) == null }
        if (payroll + stillOpen * MIN_SALARY_K > budgetK(c) && !cheaper) return "Over the position coach budget"
        replacing?.let { c.positionCoaches.remove(it) }
        c.positionCoaches += co
        c.positionPool.remove(co)
        c.news.add(0, "You hired ${co.name} as ${co.title.lowercase()}.")
        return null
    }

    /** Let a position coach go. A graduate assistant fills in until you hire someone or the next season starts. */
    fun fire(c: Career, co: PositionCoach) {
        if (!canManage(c, co.group)) return
        c.positionCoaches.remove(co)
        c.news.add(0, "You fired ${co.title.lowercase()} ${co.name}.")
    }

    fun candidates(c: Career, g: PositionGroup) = c.positionPool.filter { it.group == g }.sortedByDescending { it.overall }
}
