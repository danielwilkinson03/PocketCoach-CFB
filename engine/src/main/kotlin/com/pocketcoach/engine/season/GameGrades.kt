package com.pocketcoach.engine.season

import com.pocketcoach.engine.exhibition.CallGrader
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.sim.CallMoment
import com.pocketcoach.engine.sim.FourthDownChoice
import com.pocketcoach.engine.sim.GameEvent
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.MomentKind
import com.pocketcoach.engine.sim.PatChoice
import com.pocketcoach.engine.sim.PlayKind
import com.pocketcoach.engine.sim.PlayRecord
import com.pocketcoach.engine.sim.PlayType
import com.pocketcoach.engine.sim.TeamSide
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

/** One coach's grade for one game, 0-100 like a player's film grade. */
@Serializable
class CoachGrade(
    val teamId: String,
    val role: Role,
    /** "You", your staff coach's name, or "" for the other sideline's coaches. */
    val name: String,
    val grade: Int,
    /** Your own grade (the role you hold, or a side you called as head coach). */
    val user: Boolean,
    /** Two or three reasons, plain English. */
    val notes: List<String> = emptyList(),
)

/** One key call, graded by simulating the rest of the game for it and every other choice. */
@Serializable
class KeyCallGrade(
    /** "Q4 1:12 · 3rd & 6 at ORE 35" */
    val situation: String,
    /** Who owns this call: OC (offense plays), DC (defense calls) or HC (4th downs and two-point tries). */
    val role: Role,
    val byUser: Boolean,
    val call: String,
    val best: String,
    val winPct: Int,
    val bestPct: Int,
    val grade: Int,
    /** "Great call", "Good call", "Risky call", "Costly call". */
    val verdict: String,
    /** Play-by-play index of the snap, to watch it again while the game is open. */
    val playIndex: Int = -1,
)

/** The report card for one game: every coach on both sidelines, and your team's key calls. */
@Serializable
class GameReport(
    val season: Int,
    val week: Int,
    val teamId: String,
    val opponentId: String,
    val pointsFor: Int,
    val pointsAgainst: Int,
    val home: Boolean,
    val coaches: List<CoachGrade>,
    val keyCalls: List<KeyCallGrade>,
    /** How many key calls were graded (kept when an older season's report is packed down, see [packed]). */
    val keyCallCount: Int = keyCalls.size,
) {
    /** The report without the reasons and key-call details, for seasons gone by (keeps saves small). */
    fun packed(): GameReport = GameReport(season, week, teamId, opponentId, pointsFor, pointsAgainst, home,
        coaches.map { CoachGrade(it.teamId, it.role, it.name, it.grade, it.user) }, emptyList(), keyCallCount)

    fun grade(teamId: String, role: Role): CoachGrade? = coaches.firstOrNull { it.teamId == teamId && it.role == role }
    val won get() = pointsFor > pointsAgainst
}

/** Every report card kept in a career (save version 14+), newest first. */
@Serializable
class GradeBook(val games: MutableList<GameReport> = mutableListOf()) {
    fun season(season: Int) = games.filter { it.season == season }

    /** Season average for one of your team's coaches (by role), or null before any graded game. */
    fun average(season: Int, teamId: String, role: Role): Int? =
        season(season).mapNotNull { it.grade(teamId, role)?.grade }.takeIf { it.isNotEmpty() }?.average()?.roundToInt()

    companion object {
        /** Two seasons of games. */
        const val MAX_REPORTS = 34
    }
}

/**
 * Grades for the head coach and both coordinators of each team after a game, on the same 0-100 scale as player
 * film grades (about 60-70 is an ordinary day, 80+ very good, 90+ elite, under 50 a bad day).
 *
 * - Coordinators: how their unit did against what was expected from both teams' talent (points, snaps won,
 *   3rd downs, turnovers), blended with their key calls when they were graded.
 * - Head coach: the result against the odds before kickoff, both units, 4th-down and two-point decisions, penalties.
 * - Key calls (your team only, whoever made them): the biggest 3rd and 4th downs, two-minute snaps and two-point
 *   decisions, each replayed with every other choice by [CallGrader.gradeMoment].
 */
object GameGrades {
    /** Most key calls graded per game (each takes a few hundred quick what-if games). */
    const val MAX_KEY_CALLS = 8

    /** Your team's moments that could be key calls, most important first. */
    fun keyMoments(sim: GameSim, side: TeamSide = sim.userSide): List<CallMoment> =
        sim.moments.filter { it.side == side }
            .mapNotNull { m -> leverage(m)?.let { m to it } }
            .sortedByDescending { it.second }
            .map { it.first }

    /** Most candidate moments looked at per game (decided ones are skipped after a quick look). */
    const val MAX_CANDIDATES = 16

    /** How much a moment matters, or null if it isn't a key call (garbage time, a routine early down). */
    internal fun leverage(m: CallMoment): Int? {
        val st = m.start
        val margin = if (m.side == TeamSide.HOME) st.homeScore - st.awayScore else st.awayScore - st.homeScore
        val close = abs(margin)
        // Garbage time: a lead that's safe for the time left (30 points at kickoff, 19 at the half, 8 at the end).
        val secondsLeft = (4 - st.quarter) * 900 + st.clock
        if (close > 8 + 22 * secondsLeft / 3600) return null
        val late = st.quarter == 4 && st.clock <= 300
        val twoMinute = (st.quarter == 2 || st.quarter == 4) && st.clock <= 120
        val base = when (m.kind) {
            MomentKind.FOURTH -> 40
            MomentKind.TRY -> if (st.quarter >= 3) 34 else return null
            MomentKind.SNAP -> when {
                st.down >= 3 && (st.quarter >= 3 && close <= 14 || st.ballOn >= 80) -> 12
                twoMinute && (st.quarter == 2 || close <= 8) -> 10
                else -> return null
            }
        }
        // The defense's call on a 4th down that went for it counts like a 3rd down.
        return base + st.quarter * 6 + (if (late) 20 else 0) + (if (twoMinute) 6 else 0) - close
    }

    /**
     * Grade your team's key calls. Slow (a few seconds): run it off the main thread. [onProgress] gets (done, total).
     * Pure: the finished game is only read.
     */
    fun gradeKeyCalls(sim: GameSim, sims: Int = 20, onProgress: (Int, Int) -> Unit = { _, _ -> }): List<KeyCallGrade> {
        val candidates = keyMoments(sim).take(MAX_CANDIDATES)
        val graded = mutableListOf<Pair<CallMoment, KeyCallGrade>>()
        val total = minOf(MAX_KEY_CALLS, candidates.size)
        onProgress(0, total)
        for (m in candidates) {
            if (graded.size >= MAX_KEY_CALLS) break
            // A game already all but decided either way: not a key call.
            val quick = runCatching { CallGrader.quickChance(sim, m) }.getOrDefault(-1)
            if (quick < 0 || quick >= 95 || quick <= 3) continue
            val r = runCatching { CallGrader.gradeMoment(sim, m, sims) }.getOrNull() ?: continue
            if (r.chosen.winPct >= 97 && r.best.winPct >= 97) continue
            graded += m to keyCall(sim, m, r)
            onProgress(graded.size, total)
        }
        onProgress(total, total)
        return graded.sortedBy { sim.moments.indexOf(it.first) }.map { it.second }
    }

    private fun keyCall(sim: GameSim, m: CallMoment, r: CallGrader.Result): KeyCallGrade {
        val role = when {
            m.kind != MomentKind.SNAP -> Role.HC
            m.offense -> Role.OC
            else -> Role.DC
        }
        val call = when (m.kind) {
            MomentKind.SNAP -> if (m.offense) sim.offPlay(m.call).name else sim.defPlay(m.call).name
            MomentKind.FOURTH -> FourthDownChoice.entries.firstOrNull { it.name == m.call }?.label ?: m.call
            MomentKind.TRY -> PatChoice.entries.firstOrNull { it.name == m.call }?.label ?: m.call
        }
        // Within the what-if games' own luck of the best choice: no better call to name.
        val noBetter = r.grade == CallGrader.Grade.GREAT
        val g = r.score
        val verdict = when { g >= 85 -> "Great call"; g >= 70 -> "Good call"; g >= 55 -> "Risky call"; else -> "Costly call" }
        return KeyCallGrade(m.situation, role, m.byUser, call, if (noBetter) call else r.best.label, r.chosen.winPct,
            if (noBetter) r.chosen.winPct else r.best.winPct, g, verdict, m.playIndex)
    }

    /** Who calls what for one team, for the names on the card. */
    class Sideline(val hc: String, val oc: String, val dc: String, val userRoles: Set<Role>)

    /**
     * Grades for both sidelines. [expectedFor]/[expectedAgainst] = the projected score for the [sim]'s user side
     * before kickoff, [winChance] its odds. [keyCalls] = from [gradeKeyCalls] (may be empty).
     */
    fun grade(
        sim: GameSim, keyCalls: List<KeyCallGrade>, expectedFor: Double, expectedAgainst: Double, winChance: Double,
        user: Sideline, opponent: Sideline,
    ): List<CoachGrade> {
        val us = sim.userSide
        return sideGrades(sim, us, keyCalls, expectedFor, expectedAgainst, winChance, user) +
            // The other sideline's reasons aren't shown or kept: just its grades.
            sideGrades(sim, us.other(), emptyList(), expectedAgainst, expectedFor, 1.0 - winChance, opponent).map { CoachGrade(it.teamId, it.role, it.name, it.grade, it.user) }
    }

    private fun sideGrades(
        sim: GameSim, side: TeamSide, keyCalls: List<KeyCallGrade>, expFor: Double, expAgainst: Double, chance: Double, names: Sideline,
    ): List<CoachGrade> {
        val id = sim.team(side).info.id
        val off = unit(sim, side, expFor)
        val def = unit(sim, side.other(), expAgainst)
        fun calls(role: Role) = keyCalls.filter { it.role == role }
        fun blend(production: Double, role: Role): Int {
            val c = calls(role)
            val v = if (c.isEmpty()) production else production * 0.65 + c.map { it.grade }.average() * 0.35
            return v.roundToInt().coerceIn(20, 99)
        }
        val oc = blend(off.score, Role.OC)
        // A defense's grade is the mirror of the offense it faced.
        val dc = blend(136.0 - def.score, Role.DC)

        val ours = sim.score(side); val theirs = sim.score(side.other())
        val won = if (ours > theirs) 1.0 else 0.0
        val expMargin = expFor - expAgainst
        val result = 62 + 40 * (won - chance) + 0.4 * ((ours - theirs) - expMargin).coerceIn(-25.0, 25.0)
        val ts = sim.stats(side)
        val discipline = (75.0 - 4.0 * (ts.penalties - 6)).coerceIn(40.0, 95.0)
        val decisions = calls(Role.HC)
        val units = (oc + dc) / 2.0
        val hcValue = if (decisions.isEmpty()) result * 0.45 + units * 0.38 + discipline * 0.17
            else result * 0.35 + units * 0.30 + decisions.map { it.grade }.average() * 0.20 + discipline * 0.15
        val hc = hcValue.roundToInt().coerceIn(20, 99)

        val hcNotes = buildList {
            val pct = (chance * 100).roundToInt().coerceIn(1, 99)
            add(when {
                won > 0 && pct < 50 -> "Won as a $pct% underdog."
                won > 0 -> "Won with a $pct% chance before kickoff."
                pct >= 50 -> "Lost as a $pct% favorite."
                else -> "Lost with a $pct% chance before kickoff."
            })
            if (decisions.isNotEmpty()) add("Big decisions: ${decisions.size} graded, average ${decisions.map { it.grade }.average().roundToInt()}.")
            add("${ts.penalties} penalt${if (ts.penalties == 1) "y" else "ies"} for ${ts.penaltyYds} yards.")
        }
        fun withCalls(notes: List<String>, role: Role) = notes + calls(role).let { c ->
            if (c.isEmpty()) emptyList() else listOf("Key calls: ${c.size} graded, average ${c.map { it.grade }.average().roundToInt()}.")
        }
        return listOf(
            CoachGrade(id, Role.HC, names.hc, hc, Role.HC in names.userRoles, hcNotes),
            CoachGrade(id, Role.OC, names.oc, oc, Role.OC in names.userRoles, withCalls(off.offenseNotes(), Role.OC)),
            CoachGrade(id, Role.DC, names.dc, dc, Role.DC in names.userRoles, withCalls(def.defenseNotes(), Role.DC)),
        )
    }

    /** One offense's day against what its talent and the matchup projected. */
    internal class UnitDay(
        val snaps: Int, val won: Int, val expectedRate: Double, val points: Int, val expectedPoints: Double,
        val drives: Int, val scores: Int, val turnovers: Int, val thirdAtt: Int, val thirdConv: Int, val sacks: Int,
    ) {
        val rate get() = if (snaps == 0) expectedRate else won.toDouble() / snaps
        val thirdRate get() = if (thirdAtt == 0) 0.40 else thirdConv.toDouble() / thirdAtt

        /** Offensive production on the film-grade scale (about 68 = what was expected). */
        val score: Double get() = 68.0 + 100.0 * (rate - expectedRate) + 0.5 * (points - expectedPoints).coerceIn(-20.0, 20.0) -
            3.5 * (turnovers - 1.3) + 10.0 * (thirdRate - 0.40) * (thirdAtt.coerceAtMost(10) / 10.0)

        private fun pct(x: Double) = (x * 100).roundToInt()
        fun offenseNotes() = listOf(
            "Scored $points (projected ${expectedPoints.roundToInt()}), points on $scores of $drives drives.",
            "Won ${pct(rate)}% of snaps (${pct(expectedRate)}% expected against this defense).",
            "$thirdConv of $thirdAtt on 3rd down, $turnovers turnover${if (turnovers == 1) "" else "s"}.",
        )
        fun defenseNotes() = listOf(
            "Allowed $points (projected ${expectedPoints.roundToInt()}), points on $scores of $drives drives.",
            "Won ${pct(1 - rate)}% of snaps (${pct(1 - expectedRate)}% expected against this offense).",
            "Stopped ${thirdAtt - thirdConv} of $thirdAtt 3rd downs, $turnovers takeaway${if (turnovers == 1) "" else "s"}, $sacks sack${if (sacks == 1) "" else "s"}.",
        )
    }

    /** A snap the offense "won": 40% of the distance on 1st down, 60% on 2nd, a first down or score on 3rd and 4th. */
    internal fun success(p: PlayRecord): Boolean {
        if (p.type == PlayType.INTERCEPTION || p.type == PlayType.FUMBLE_LOST) return false
        if (GameEvent.TOUCHDOWN in p.events) return true
        return when (p.down) {
            1 -> p.yards >= p.distance * 0.4
            2 -> p.yards >= p.distance * 0.6
            else -> p.yards >= p.distance
        }
    }

    private fun isClockPlay(p: PlayRecord) = p.anim == null && (p.text.contains("takes a knee") || p.text.contains("spikes it"))

    internal fun unit(sim: GameSim, side: TeamSide, expectedPoints: Double): UnitDay {
        val snaps = sim.plays.filter { it.kind == PlayKind.SCRIMMAGE && it.offense == side && it.type != PlayType.PENALTY && !isClockPlay(it) }
        val drives = sim.drives.filter { it.team == side && it.plays > 0 }
        val points: Int = drives.sumOf { d -> if (d.result == "Touchdown") 7.toInt() else if (d.result == "Field goal") 3 else 0 }
        val ts = sim.stats(side)
        val oppSacks = sim.stats(side.other()).sacks
        // A typical offense in this game wins about half its snaps; more when it was projected to score more.
        val expRate = (0.375 + 0.0045 * expectedPoints).coerceIn(0.33, 0.65)
        return UnitDay(
            snaps = snaps.size, won = snaps.count(::success), expectedRate = expRate, points = points, expectedPoints = expectedPoints,
            drives = drives.size, scores = drives.count { it.scored }, turnovers = ts.turnovers,
            thirdAtt = ts.thirdAtt, thirdConv = ts.thirdConv, sacks = oppSacks,
        )
    }

    /** Projected points for each side from the two teams' ratings, when no season projection is at hand. */
    fun ratingProjection(sim: GameSim): Pair<Double, Double> {
        val us = sim.team(sim.userSide); val them = sim.team(sim.userSide.other())
        val pf = (28.0 + 0.9 * (us.offenseRating - them.defenseRating)).coerceIn(7.0, 56.0)
        val pa = (28.0 + 0.9 * (them.offenseRating - us.defenseRating)).coerceIn(7.0, 56.0)
        return pf to pa
    }

    fun chanceFromMargin(margin: Double): Double = 1.0 / (1.0 + exp(-margin / 8.5))

    /** One word for a 0-100 grade, the same words as player film grades. */
    fun word(g: Int): String = com.pocketcoach.engine.sim.FilmGrader.label(g)

    // ---------- career ----------

    /**
     * The report card for your game this week, kept in [Career.grades]. [calls] = your key calls graded with
     * [gradeKeyCalls] (empty for a sim-ahead game: then the grades come from the stats alone).
     * Call before the result is applied (uses the pre-game projection).
     */
    fun forCareer(c: Career, sim: GameSim, game: ScheduledGame, calls: List<KeyCallGrade>, preChance: Double, prePf: Double, prePa: Double): GameReport {
        val report = build(c, sim, game, calls, preChance, prePf, prePa)
        // Older seasons keep their grades but not the reasons or key-call details.
        c.grades.games.replaceAll { if (it.season < c.season && (it.keyCalls.isNotEmpty() || it.coaches.any { g -> g.notes.isNotEmpty() })) it.packed() else it }
        c.grades.games.add(0, report)
        while (c.grades.games.size > GradeBook.MAX_REPORTS) c.grades.games.removeAt(c.grades.games.lastIndex)
        return report
    }

    /** The report card for the finished game on the post-game screen, before it is recorded (nothing is changed). */
    fun preview(c: Career, sim: GameSim, calls: List<KeyCallGrade>): GameReport? {
        val game = c.userGameThisWeek() ?: return null
        val (pf, pa) = Analysis.projectedScore(c, game)
        return build(c, sim, game, calls, Analysis.winChance(c, game), pf, pa)
    }

    private fun build(c: Career, sim: GameSim, game: ScheduledGame, calls: List<KeyCallGrade>, preChance: Double, prePf: Double, prePa: Double): GameReport {
        val oppId = game.opponentOf(c.userTeamId)
        fun staffName(role: Role) = if (role == c.role) "You" else Staff.coach(c, role)?.name ?: ""
        val userRoles = buildSet {
            add(c.role)
            // A head coach calling a side owns that side's grade too.
            if (c.role == Role.HC) {
                if (sim.setup.userCallsOffense) add(Role.OC)
                if (sim.setup.userCallsDefense) add(Role.DC)
            }
        }
        fun caller(role: Role) = if (role in userRoles && role != c.role) "You (calling ${if (role == Role.OC) "offense" else "defense"})" else staffName(role)
        val mine = Sideline(staffName(Role.HC), caller(Role.OC), caller(Role.DC), userRoles)
        val theirs = Sideline("", "", "", emptySet())
        val coaches = grade(sim, calls, prePf, prePa, preChance, mine, theirs)
        val home = game.homeId == c.userTeamId
        return GameReport(c.season, c.week, c.userTeamId, oppId, sim.score(sim.userSide), sim.score(sim.userSide.other()), home, coaches, calls)
    }
}
