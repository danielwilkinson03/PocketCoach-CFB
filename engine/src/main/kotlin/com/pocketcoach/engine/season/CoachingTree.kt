package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.Names
import com.pocketcoach.engine.model.Role
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt
import kotlin.random.Random

/** One job on a tree coach's resume: a school, a role and the team's record while he held it. */
@Serializable
class TreeStop(
    val teamId: String,
    val role: Role,
    val from: Int,
    /** Last season of the job (0 = still there). */
    var to: Int = 0,
    var wins: Int = 0,
    var losses: Int = 0,
)

/**
 * A coach in your coaching tree: an assistant who worked under you (generation 1), one of their own assistants who
 * became a head coach (generation 2+), or a head coach you worked under ([mentor]). The computer runs his career
 * every offseason: coordinators get head coaching jobs, head coaches win, move up or get fired, and everyone ages out.
 */
@Serializable
class TreeCoach(
    val id: Int,
    val name: String,
    /** The tree coach he worked under (0 = he worked under you). */
    val parentId: Int = 0,
    /** A head coach you worked under: the roots of your tree, above you. */
    val mentor: Boolean = false,
    /** "OC under you at Toledo, 2027-2029". */
    val servedUnder: String,
    var role: Role,
    /** Current school ("" = between jobs). */
    var teamId: String,
    var calling: Int,
    var recruiting: Int,
    var development: Int,
    var scheme: Scheme,
    var age: Int,
    var retired: Boolean = false,
    var stops: MutableList<TreeStop> = mutableListOf(),
    var confTitles: Int = 0,
    var playoffTrips: Int = 0,
    var natTitles: Int = 0,
    /** Losing seasons in a row in his current head coaching job. */
    var badYears: Int = 0,
    /** Seasons out of coaching in a row. */
    var idleYears: Int = 0,
    /** Former pro player id, when he is an NFL alum of your school. */
    val proId: Int = 0,
) {
    val active get() = !retired
    val hcWins get() = stops.filter { it.role == Role.HC }.sumOf { it.wins }
    val hcLosses get() = stops.filter { it.role == Role.HC }.sumOf { it.losses }
    val current get() = stops.lastOrNull()?.takeIf { it.to == 0 && teamId.isNotEmpty() }
}

@Serializable
class CoachingTreeState(
    val coaches: MutableList<TreeCoach> = mutableListOf(),
    var nextId: Int = 1,
    /** The last offseason the tree was moved on (so it runs once per season). */
    var lastSeason: Int = 0,
)

/**
 * Your coaching tree (docs/design/season-and-career.md). Assistants who coach a season on your staff join it
 * when they leave: hired away, fired, or left behind when you change jobs. Their careers keep going in the
 * background, their own assistants branch off into new head coaches, and you can hire anyone in your tree who
 * isn't a head coach back onto your staff, a little cheaper than the market because they know your system.
 */
object CoachingTree {
    /** Most coaches kept in a tree (new branches stop growing past this). */
    const val MAX_COACHES = 60
    /** Tree coaches take a little less to come back and work for you. */
    const val LOYALTY_DISCOUNT = 0.9

    fun state(c: Career) = c.tree

    fun byId(c: Career, id: Int) = c.tree.coaches.firstOrNull { it.id == id }

    /** Generation in the tree: 1 = worked under you, 2 = worked under one of them, 0 = a mentor above you. */
    fun generation(c: Career, t: TreeCoach): Int {
        if (t.mentor) return 0
        var g = 1
        var p = t.parentId
        while (p != 0 && g < 10) { g++; p = byId(c, p)?.parentId ?: 0 }
        return g
    }

    fun children(c: Career, id: Int) = c.tree.coaches.filter { it.parentId == id && !it.mentor }

    /** A tree coach (not a mentor) currently holding [role] at a school; your own staff excluded. */
    fun coachAt(c: Career, teamId: String, role: Role): TreeCoach? =
        c.tree.coaches.firstOrNull { it.active && it.teamId == teamId && it.role == role && it.current != null }

    fun jobLine(c: Career, t: TreeCoach): String = when {
        t.retired -> "Retired"
        t.teamId.isEmpty() -> "Between jobs"
        t.teamId == c.userTeamId && onYourStaff(c, t) -> "${t.role.longLabel} on your staff"
        else -> "${t.role.longLabel}, ${c.info(t.teamId).school}"
    }

    fun onYourStaff(c: Career, t: TreeCoach) = t.teamId == c.userTeamId && c.staff.any { it.treeId == t.id || (t.mentor && it.role == Role.HC && it.name == t.name) }

    fun seasonsLabel(from: Int, to: Int) = if (from == to) "$from" else "$from-${to % 100}"

    /** Totals for the tree summary card. */
    class Summary(val coaches: Int, val headCoaches: Int, val activeHeadCoaches: Int, val hcWins: Int, val hcLosses: Int, val confTitles: Int, val natTitles: Int)

    fun summary(c: Career): Summary {
        val branch = c.tree.coaches.filter { !it.mentor }
        val hcs = branch.filter { it.stops.any { s -> s.role == Role.HC } }
        return Summary(branch.size, hcs.size, branch.count { it.active && it.role == Role.HC && it.current != null },
            hcs.sumOf { it.hcWins }, hcs.sumOf { it.hcLosses }, branch.sumOf { it.confTitles }, branch.sumOf { it.natTitles })
    }

    // ---------- joining the tree ----------

    /**
     * A coordinator leaves your staff. If he coached at least part of a season with you he joins your tree (or his
     * existing tree entry is updated). [teamId] is where he goes ("" = looking for work) and [role] his new job.
     */
    fun leftStaff(c: Career, co: Coach, teamId: String, role: Role): TreeCoach? {
        if (co.role == Role.HC || c.role != Role.HC) return null
        if (co.since != 0 && co.since > c.season) {
            // Hired for next season and gone before coaching a game: no stint with you, but a tree coach's entry
            // still follows him (else he stays listed at your school and two tree coaches hold one job).
            co.treeId.takeIf { it != 0 }?.let { byId(c, it) }?.let { t ->
                t.stops.lastOrNull()?.takeIf { it.to == 0 && it.teamId == c.userTeamId && it.from > c.season }?.let { t.stops.remove(it) }
                moveTo(c, t, teamId, role)
            }
            return null
        }
        // Coaches from saves before this feature have no start year: count from when you took this job.
        val firstYear = if (co.since != 0) co.since else
            c.history.takeLastWhile { it.teamId == c.userTeamId && it.role == Role.HC }.firstOrNull()?.season ?: c.season
        val lastYear = c.season
        val seasons = c.history.filter { it.season in firstYear..lastYear && it.teamId == c.userTeamId }
        var w = seasons.sumOf { it.wins }
        var l = seasons.sumOf { it.losses }
        if (seasons.none { it.season == c.season }) { w += c.userSeason.wins; l += c.userSeason.losses }
        val existing = co.treeId.takeIf { it != 0 }?.let { byId(c, it) }
        val t = existing ?: TreeCoach(
            c.tree.nextId++, co.name, servedUnder = "${co.role.label} under you at ${c.userTeam.school}, ${seasonsLabel(firstYear, lastYear)}",
            role = co.role, teamId = c.userTeamId, calling = co.calling, recruiting = co.recruiting, development = co.development,
            scheme = co.scheme, age = co.age + (lastYear - firstYear).coerceAtLeast(0), proId = co.proId,
        ).also { c.tree.coaches += it }
        // Close his stint on your staff.
        val stint = t.stops.lastOrNull()?.takeIf { it.to == 0 && it.teamId == c.userTeamId }
            ?: TreeStop(c.userTeamId, co.role, firstYear).also { t.stops += it }
        stint.to = lastYear
        stint.wins = w
        stint.losses = l
        t.retired = false
        t.badYears = 0
        t.idleYears = 0
        moveTo(c, t, teamId, role)
        return t
    }

    /** You leave for another school: your coordinators stay behind at the old one. */
    fun leavingSchool(c: Career) {
        if (c.role != Role.HC) return
        for (co in c.staff.filter { it.role != Role.HC }) leftStaff(c, co, c.userTeamId, co.role)
    }

    /**
     * As a coordinator, the head coach you work for retired or was fired: his entry at the top of your tree leaves
     * your school (retired, or looking for work as a coordinator).
     */
    fun bossLeft(c: Career, name: String, retired: Boolean) {
        for (t in c.tree.coaches.filter { it.mentor && it.active && it.teamId == c.userTeamId && it.role == Role.HC && it.name == name }) {
            if (retired) {
                t.stops.lastOrNull()?.takeIf { it.to == 0 }?.let { it.to = c.season }
                t.retired = true
                t.teamId = ""
            } else {
                moveTo(c, t, "", if (t.scheme.offense) Role.OC else Role.DC)
                t.idleYears = 0
            }
        }
    }

    /** As a coordinator, the head coach you work under joins the top of your tree. */
    fun noteMentor(c: Career) {
        if (c.role == Role.HC) return
        val hc = Staff.coach(c, Role.HC)?.takeIf { it.treeId == 0 } ?: return
        val t = c.tree.coaches.firstOrNull { it.mentor && it.name == hc.name && it.teamId == c.userTeamId }
            ?: TreeCoach(
                c.tree.nextId++, hc.name, mentor = true, servedUnder = "You were his ${c.role.label} at ${c.userTeam.school}",
                role = Role.HC, teamId = c.userTeamId, calling = hc.calling, recruiting = hc.recruiting, development = hc.development,
                scheme = hc.scheme, age = hc.age, stops = mutableListOf(TreeStop(c.userTeamId, Role.HC, c.season)),
            ).also { c.tree.coaches += it }
        val first = t.stops.first().from
        val label = "You were his ${c.role.label} at ${c.userTeam.school}, ${seasonsLabel(first, c.season)}"
        if (t.servedUnder != label) {
            val i = c.tree.coaches.indexOf(t)
            c.tree.coaches[i] = t.copyLabel(label)
        }
    }

    private fun TreeCoach.copyLabel(label: String) = TreeCoach(id, name, parentId, mentor, label, role, teamId, calling, recruiting, development,
        scheme, age, retired, stops, confTitles, playoffTrips, natTitles, badYears, idleYears, proId)

    private fun moveTo(c: Career, t: TreeCoach, teamId: String, role: Role) {
        t.stops.lastOrNull()?.takeIf { it.to == 0 }?.let { it.to = c.season }
        t.teamId = teamId
        t.role = role
        t.badYears = 0
        if (teamId.isNotEmpty()) t.stops += TreeStop(teamId, role, c.season + 1)
    }

    // ---------- every offseason ----------

    /**
     * Season over: every tree coach's team record is added to his resume, then the carousel moves them.
     * Runs once per season, before your own staff changes. Returns news lines about your tree.
     */
    fun endOfSeason(c: Career): List<String> {
        if (c.tree.lastSeason >= c.season) return emptyList()
        c.tree.lastSeason = c.season
        noteMentor(c)
        val rng = Random(c.worldSeed + c.season * 409L)
        val news = mutableListOf<String>()
        for (t in c.tree.coaches.toList()) {
            if (t.retired) continue
            // Record the season he just coached.
            val stop = t.current
            val ts = stop?.let { c.ts(it.teamId) }
            if (stop != null && ts != null && stop.from <= c.season) {
                stop.wins += ts.wins
                stop.losses += ts.losses
                if (t.role == Role.HC) {
                    if (ts.confChampion) t.confTitles++
                    if (ts.id in c.playoffSeeds) t.playoffTrips++
                    if (c.champion == ts.id) t.natTitles++
                    val pct = ts.wins.toDouble() / (ts.wins + ts.losses).coerceAtLeast(1)
                    t.badYears = if (pct < 0.42) t.badYears + 1 else if (pct >= 0.5) 0 else t.badYears
                }
                if (!t.mentor || t.parentId == 0) treeNews(c, t, ts)?.let { news += it }
            }
            t.age++
            grow(t, rng)
            // Coaches with you right now stay put; their careers move when they leave.
            if (onYourStaff(c, t)) continue
            moveCareer(c, t, ts, rng, news)
        }
        branchOut(c, rng, news)
        return news.take(4)
    }

    private fun treeNews(c: Career, t: TreeCoach, ts: TeamSeason): String? {
        if (t.role != Role.HC) return null
        val who = if (t.mentor) "Your old boss" else if (generation(c, t) == 1) "Your coaching tree" else "Your coaching tree (2nd generation)"
        val school = c.info(ts.id).school
        return when {
            c.champion == ts.id -> "$who: ${t.name} won the national title at $school!"
            ts.confChampion -> "$who: ${t.name} won the ${c.info(ts.id).conference} title at $school (${ts.record})."
            ts.wins >= 10 -> "$who: ${t.name} went ${ts.record} at $school."
            else -> null
        }
    }

    private fun grow(t: TreeCoach, rng: Random) {
        val d = when {
            t.age < 45 -> rng.nextInt(0, 3)
            t.age < 58 -> rng.nextInt(0, 2)
            t.age >= 64 -> -rng.nextInt(0, 2)
            else -> 0
        }
        t.calling = (t.calling + d).coerceIn(30, 97)
    }

    internal fun taken(c: Career, teamId: String, role: Role) =
        teamId == c.userTeamId || c.tree.coaches.any { it.active && it.teamId == teamId && it.role == role && it.current != null }

    private fun moveCareer(c: Career, t: TreeCoach, ts: TeamSeason?, rng: Random, news: MutableList<String>) {
        val direct = !t.mentor && t.parentId == 0
        // Retirement.
        if (t.age >= 72 || t.age >= 64 && rng.nextInt(100) < 25 || t.teamId.isEmpty() && t.idleYears >= 3) {
            t.stops.lastOrNull()?.takeIf { it.to == 0 }?.let { it.to = c.season }
            t.retired = true
            t.teamId = ""
            if (direct && t.hcWins + t.hcLosses > 0) news += "Your coaching tree: ${t.name} retired with a ${t.hcWins}-${t.hcLosses} record as a head coach."
            return
        }
        val prestige = ts?.prestige ?: 40
        when {
            t.teamId.isEmpty() -> {
                t.idleYears++
                if (rng.nextInt(100) < 55) {
                    val dest = pick(c, Role.OC.takeIf { t.scheme.offense } ?: Role.DC, rng) { it.prestige in 25..70 }
                    if (dest != null) { t.idleYears = 0; moveTo(c, t, dest.id, if (t.scheme.offense) Role.OC else Role.DC) }
                }
            }
            t.role == Role.HC -> {
                val stop = t.current!!
                val tenure = c.season - stop.from + 1
                if (t.badYears >= 3 || t.badYears >= 2 && tenure >= 3) {
                    if (direct) news += "Your coaching tree: ${t.name} was fired at ${c.info(t.teamId).school} (${stop.wins}-${stop.losses})."
                    val side = if (t.scheme.offense) Role.OC else Role.DC
                    val dest = if (rng.nextInt(100) < 70) pick(c, side, rng) { it.prestige >= prestige - 10 } else null
                    moveTo(c, t, dest?.id ?: "", side)
                } else if (ts != null && ts.wins >= 10 && prestige < 85 && rng.nextInt(100) < 35) {
                    val dest = pick(c, Role.HC, rng) { it.prestige in (prestige + 5)..(prestige + 25) }
                    if (dest != null) {
                        if (direct || t.mentor) news += "${if (t.mentor) "Your old boss" else "Your coaching tree"}: ${t.name} left ${c.info(t.teamId).school} to become head coach at ${c.info(dest.id).school}."
                        moveTo(c, t, dest.id, Role.HC)
                    }
                }
            }
            else -> {
                val tenure = c.season - (t.current?.from ?: c.season) + 1
                val wins = ts?.wins ?: 0
                val chance = ((t.calling - 58).coerceAtLeast(0) + (if (wins >= 10) 10 else if (wins >= 8) 5 else 0) + (if (tenure >= 3) 3 else 0)).coerceAtMost(35)
                if (rng.nextInt(100) < chance) {
                    val dest = pick(c, Role.HC, rng) { it.prestige <= (prestige - 5).coerceAtLeast(35) }
                    if (dest != null) {
                        if (direct) news += "Your coaching tree: ${t.name} is the new head coach at ${c.info(dest.id).school}."
                        moveTo(c, t, dest.id, Role.HC)
                    }
                } else if (rng.nextInt(100) < 10) {
                    val dest = pick(c, t.role, rng) { it.prestige in (prestige + 5)..(prestige + 30) }
                    if (dest != null) moveTo(c, t, dest.id, t.role)
                }
            }
        }
    }

    private fun pick(c: Career, role: Role, rng: Random, ok: (TeamSeason) -> Boolean): TeamSeason? =
        c.teams.filter { ok(it) && !taken(c, it.id, role) }.randomOrNull(rng)

    /** Head coaches in your tree send their own assistants out into head coaching jobs: new branches. */
    private fun branchOut(c: Career, rng: Random, news: MutableList<String>) {
        for (t in c.tree.coaches.toList()) {
            if (c.tree.coaches.size >= MAX_COACHES) return
            if (t.retired || t.mentor || t.role != Role.HC) continue
            val stop = t.current ?: continue
            if (c.season - stop.from < 1) continue
            val ts = c.ts(stop.teamId) ?: continue
            val chance = 6 + (if (ts.wins >= 10) 8 else if (ts.wins >= 8) 4 else 0) + children(c, t.id).size.coerceAtMost(3) * -1
            if (rng.nextInt(100) >= chance) continue
            val dest = pick(c, Role.HC, rng) { it.prestige <= (ts.prestige - 5).coerceAtLeast(35) } ?: continue
            val role = if (rng.nextBoolean()) Role.OC else Role.DC
            val schemes = Scheme.entries.filter { it.offense == (role == Role.OC) }
            val level = (55 + ts.prestige / 4 + rng.nextInt(-6, 7)).coerceIn(45, 88)
            val name = "${Names.first[rng.nextInt(Names.first.size)]} ${Names.last[rng.nextInt(Names.last.size)]}"
            val from = (c.season - rng.nextInt(1, 4)).coerceAtLeast(stop.from)
            val kid = TreeCoach(
                c.tree.nextId++, name, parentId = t.id, servedUnder = "${role.label} under ${t.name} at ${c.info(stop.teamId).school}, ${seasonsLabel(from, c.season)}",
                role = role, teamId = stop.teamId, calling = level, recruiting = (level + rng.nextInt(-10, 11)).coerceIn(35, 95),
                development = (level + rng.nextInt(-10, 11)).coerceIn(35, 95), scheme = schemes[rng.nextInt(schemes.size)], age = rng.nextInt(34, 52),
                stops = mutableListOf(TreeStop(stop.teamId, role, from, c.season, ts.wins, ts.losses)),
            )
            c.tree.coaches += kid
            kid.teamId = dest.id
            kid.role = Role.HC
            kid.stops += TreeStop(dest.id, Role.HC, c.season + 1)
            if (generation(c, kid) == 2) news += "Your coaching tree grows: ${t.name}'s ${role.label} $name is the new head coach at ${c.info(dest.id).school}."
        }
    }

    // ---------- hiring from your tree ----------

    /** Tree coaches who would come work for you as [role]: not head coaches, not already on your staff, right side of the ball. */
    fun candidates(c: Career, role: Role): List<Coach> {
        if (c.role != Role.HC) return emptyList()
        val p4 = c.userTeam.conference in Postseason.POWER4
        val mine = c.userSeason.prestige
        return c.tree.coaches.filter { t ->
            t.active && t.role != Role.HC && t.scheme.offense == (role == Role.OC) && !onYourStaff(c, t) &&
                (t.teamId.isEmpty() || (c.ts(t.teamId)?.prestige ?: 0) <= mine + 5 || t.role != role)
        }.sortedByDescending { it.calling }.take(2).map { t ->
            val market = ((t.calling - 40) * (if (p4) 45 else 12) + 200).coerceAtLeast(150)
            Coach(
                t.name, role, t.calling, t.recruiting, t.development, t.scheme, (market * LOYALTY_DISCOUNT).roundToInt().coerceAtLeast(Staff.MIN_SALARY_K),
                t.age, proId = t.proId, alumNote = "Your coaching tree: ${t.servedUnder}. Now: ${jobLine(c, t).lowercaseFirst()}.",
                since = c.season + 1, treeId = t.id,
            )
        }
    }

    private fun String.lowercaseFirst() = if (startsWith("Between") || startsWith("Retired")) lowercase() else this

    /**
     * You just took a new job. A tree coach who held your new job is let go; any other tree coach already at the
     * school stays on and joins your staff.
     */
    fun arrived(c: Career) {
        for (t in c.tree.coaches.filter { it.active && it.teamId == c.userTeamId && it.current != null }) {
            if (t.role == c.role) {
                moveTo(c, t, "", if (t.scheme.offense) Role.OC else Role.DC)
                c.news.add(0, "${t.name} from your coaching tree was let go when you took his job.")
            } else if (c.staff.none { it.role == t.role }) {
                val p4 = c.userTeam.conference in Postseason.POWER4
                c.staff += Coach(t.name, t.role, t.calling, t.recruiting, t.development, t.scheme,
                    if (t.role == Role.HC) 0 else ((t.calling - 40) * (if (p4) 45 else 12) + 200).coerceAtLeast(150),
                    t.age, proId = t.proId, since = c.season + 1, treeId = t.id)
                c.news.add(0, "${t.name} from your coaching tree is already on staff here as ${t.role.longLabel}.")
            }
        }
    }

    /** You hired a tree coach back onto your staff. */
    fun rejoined(c: Career, co: Coach) {
        val t = byId(c, co.treeId) ?: return
        moveTo(c, t, c.userTeamId, co.role)
        t.idleYears = 0
    }
}
