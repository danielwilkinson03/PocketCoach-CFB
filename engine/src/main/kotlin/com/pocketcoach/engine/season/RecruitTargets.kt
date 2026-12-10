package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.RosterGen
import com.pocketcoach.engine.model.Position
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

/** How likely you are to land a recommended recruit, as the Recommended page shows it. */
enum class LandingChance(val label: String) { STRONG("Strong chance"), GOOD("Good chance"), FAIR("Fair chance"), LONG_SHOT("Long shot") }

/** How much your roster needs a position next season. */
enum class PositionNeed(val label: String) { BIG("Big need"), NEED("Need"), DEPTH("Depth"), SET("Set") }

/** One reason on a recommendation: good for you, a worry, or plain information. */
class TargetReason(val text: String, val good: Boolean?)

/** One recommended recruit: your rough chance, how much you need him, and why. */
class RecruitTarget(
    val prospect: Prospect,
    /** 0-100: a rough chance of landing him if you work him every week from now on. */
    val chancePct: Int,
    val chance: LandingChance,
    val need: PositionNeed,
    val reasons: List<TargetReason>,
    /** Ranking score: chance times how much he'd help. */
    val score: Double,
)

/**
 * The Recommended page on the Recruiting tab: which open recruits you can realistically land and would help you.
 *
 * Reads only what the recruiting race itself runs on, so the advice is honest: your grades on what he cares about
 * against the schools chasing him (that sets how fast each side gains interest each week), where the race stands now,
 * your pipeline and feeder schools in his state, distance from campus, whether his star level fits your program,
 * whether you can afford what he asks, and how many players you'll have at his position next season. Nothing here
 * changes a recruit; it never uses his hidden ratings (stars and the scouted range only, like the board).
 */
object RecruitTargets {
    /** Weeks of work the estimate looks ahead. */
    const val HORIZON_WEEKS = 8
    /** Base interest a week of steady work earns you (about a call, a scouting trip and a visit spread over weeks). */
    private const val WEEKLY_EFFORT = 45.0
    /** A computer school's average weekly gain before its fit (its weekly roll is 20-70). */
    private const val RIVAL_WEEKLY = 45.0
    const val MAX_SHOWN = 40

    fun recommend(c: Career): List<RecruitTarget> {
        val st = Recruiting.state(c)
        val needs = positionNeeds(c, st)
        val strength = League.recruitPull(c, c.userTeamId)
        val moneyK = (Recruiting.nilLeftK(c, st) + RevenueShare.nextRoomK(c)).coerceAtLeast(0)
        val home = stateCenter(c.userTeam.state)
        return st.prospects.asSequence()
            .filter { it.committedTo == null && !it.signed && it.fromTeam != c.userTeamId && Recruiting.ownsPosition(c.role, it.position) }
            .map { evaluate(c, it, needs[it.position] ?: PositionNeed.DEPTH, strength, moneyK, home) }
            .filter { it.chancePct >= 8 }
            .sortedByDescending { it.score }
            .take(MAX_SHOWN)
            .toList()
    }

    private fun evaluate(c: Career, p: Prospect, need: PositionNeed, strength: Double, moneyK: Int, home: Pair<Double, Double>?): RecruitTarget {
        val me = c.userTeamId
        val reasons = mutableListOf<TargetReason>()
        val myFit = Recruiting.fit(c, me, p)
        val pipe = RecruitingTrail.pipelineFactor(c, p) * PositionCoaches.recruitingFactor(c, p.position) * Retirement.recruitingFactor(c)
        val mine = p.interest[me] ?: 0
        // Where each school ends up after the horizon if you work him every week and they keep their usual pace.
        val myEnd = mine + HORIZON_WEEKS * WEEKLY_EFFORT * (0.45 + myFit) * pipe
        val rivals = p.interest.filterKeys { it != me }
        val rivalEnd = rivals.map { (id, v) ->
            val gain = HORIZON_WEEKS * RIVAL_WEEKLY * (0.4 + Recruiting.fit(c, id, p)) * (if (id in p.offers) 1.0 else 0.8)
            Triple(id, v, v + gain)
        }
        val best = rivalEnd.maxByOrNull { it.third }
        val gap = myEnd - (best?.third ?: 0.0)
        // More schools in the race means more ways to lose it.
        val crowd = 1.0 - (rivals.size - 3).coerceAtLeast(0) * 0.04
        var chance = 1.0 / (1.0 + exp(-gap / 140.0)) * crowd
        // A recruit who cares about money won't commit to a lowball, and you can't offer what you don't have.
        val canAfford = p.nilAsk * 0.8 <= moneyK + (if (me in p.offers) p.userTotal else 0)
        if (!canAfford) chance *= if (Motive.NIL in p.motives) 0.25 else 0.6
        if (Recruiting.classRoom(c) <= 0) chance *= 0.3
        // Star level against your program: blue-chip recruits draw more big schools as the year goes on, so a
        // program below their level rarely keeps one even when it leads early.
        val tier = Recruiting.tierFit(p.stars, strength)
        if (p.stars >= 4) chance *= 0.3 + 0.7 * tier.coerceAtMost(1.0)
        val pct = (chance * 100).roundToInt().coerceIn(1, 95)

        // ---- reasons, best first ----
        val pipeStrength = RecruitingTrail.pipeline(c, p.state)
        if (!p.transfer && RecruitingTrail.isFeeder(c, p)) reasons += TargetReason("Feeder school: ${RecruitingTrail.highSchool(c, p)}", true)
        if (!p.transfer && pipeStrength >= 15) reasons += TargetReason("${RecruitingTrail.pipelineLabel(pipeStrength)} pipeline in ${p.state}", true)
        reasons += distanceReason(c, p, home)
        when {
            p.stars >= 4 && tier < 0.5 -> reasons += TargetReason("Above your program's level", false)
            p.stars <= 2 && strength >= 80 -> reasons += TargetReason("Below your usual level", null)
            p.stars >= 4 && tier >= 1.0 -> reasons += TargetReason("Right at your program's level", true)
        }
        val grades = p.motives.map { it to Recruiting.grade(c, me, p, it) }
        grades.maxByOrNull { it.second }?.takeIf { it.second >= 70 }?.let { (m, g) -> reasons += TargetReason("Wants ${wants(m)}: you grade ${letter(g)}", true) }
        grades.minByOrNull { it.second }?.takeIf { it.second < 50 }?.let { (m, g) -> reasons += TargetReason("Wants ${wants(m)}: you grade ${letter(g)}", false) }
        val leader = best?.takeIf { it.second > mine + 120 }
        when {
            leader != null -> reasons += TargetReason("${c.info(leader.first).school} leads the race", false)
            mine > 0 && (best == null || mine >= best.second) -> reasons += TargetReason("You lead the race", true)
        }
        if (rivals.size >= 5) reasons += TargetReason("${rivals.size} schools after him", false)
        if (!canAfford) reasons += TargetReason("Asks ${Recruiting.money(p.nilAsk)} a year: more than you have left", false)

        val value = when (p.stars) { 5 -> 1.0; 4 -> 0.82; 3 -> 0.62; else -> 0.42 } * (if (p.juco || p.transfer) 1.05 else 1.0)
        val needF = when (need) { PositionNeed.BIG -> 1.0; PositionNeed.NEED -> 0.85; PositionNeed.DEPTH -> 0.6; PositionNeed.SET -> 0.35 }
        return RecruitTarget(p, pct, chanceFor(pct), need, reasons, pct * value * needF)
    }

    fun chanceFor(pct: Int) = when { pct >= 65 -> LandingChance.STRONG; pct >= 40 -> LandingChance.GOOD; pct >= 20 -> LandingChance.FAIR; else -> LandingChance.LONG_SHOT }

    private fun distanceReason(c: Career, p: Prospect, home: Pair<Double, Double>?): TargetReason {
        if (p.international) return TargetReason("From ${p.country.ifEmpty { "abroad" }}", null)
        if (p.state == c.userTeam.state) return TargetReason("In-state: close to home", true)
        val there = stateCenter(p.state)
        val miles = if (home != null && there != null) Realignment.miles(home, there) else null
        return when {
            miles == null -> TargetReason("From ${p.state}", null)
            miles < 350 -> TargetReason("About ${round50(miles)} miles from campus", true)
            miles < 800 -> TargetReason("About ${round50(miles)} miles from campus", null)
            else -> TargetReason("Far from home: about ${round50(miles)} miles", if (Motive.PROXIMITY in p.motives) false else null)
        }
    }

    private fun wants(m: Motive) = when (m) {
        Motive.PLAYING_TIME -> "early playing time"; Motive.PROXIMITY -> "to stay close to home"; Motive.NIL -> "NIL money"
        Motive.CONTENDER -> "a title contender"; Motive.ACADEMICS -> "strong academics"; Motive.COACH -> "a coach he trusts"
        Motive.FACILITIES -> "top facilities"; Motive.CONFERENCE -> "a big conference"; Motive.PRO_PIPELINE -> "an NFL pipeline"
    }

    private fun round50(m: Double) = max(50, (m / 50).roundToInt() * 50)

    private fun stateCenter(state: String): Pair<Double, Double>? =
        Realignment.pack.stateCenters[state]?.takeIf { it.size == 2 }?.let { it[0] to it[1] }

    private fun letter(g: Int) = when { g >= 90 -> "A"; g >= 80 -> "B+"; g >= 70 -> "B"; g >= 60 -> "C+"; g >= 50 -> "C"; g >= 40 -> "D"; else -> "F" }

    /**
     * Each position's need next season: players with a year left (not seniors moving on, transfers out or juniors
     * turning pro) plus your commits, against the usual roster depth and the starters you must replace.
     */
    fun positionNeeds(c: Career, st: RecruitingState = Recruiting.state(c)): Map<Position, PositionNeed> {
        val gone = FifthYears.movingOn(c)
        val pros = Pros.declaredJuniorIds(c)
        val staying = c.roster.filter { FifthYears.hasYearLeft(it, gone) && it.id !in st.departing && it.id !in pros }
        val commits = st.prospects.filter { it.committedTo == c.userTeamId && it.fromTeam != c.userTeamId }
        return Position.entries.associateWith { pos ->
            val want = RosterGen.rosterShape[pos] ?: 2
            val starters = RosterGen.startersAt(pos)
            val have = staying.count { it.position == pos } + commits.count { it.position == pos }
            val startersBack = c.roster.filter { it.position == pos }.sortedByDescending { it.overall }.take(starters).count { it in staying }
            val short = want - have
            when {
                short >= 2 || startersBack < starters - 1 -> PositionNeed.BIG
                short >= 1 || startersBack < starters -> PositionNeed.NEED
                short >= -1 -> PositionNeed.DEPTH
                else -> PositionNeed.SET
            }
        }
    }

    /** Positions on your side of the ball, for the page's filter chips. */
    fun positions(c: Career): List<Position> = Position.entries.filter { Recruiting.ownsPosition(c.role, it) }
}
