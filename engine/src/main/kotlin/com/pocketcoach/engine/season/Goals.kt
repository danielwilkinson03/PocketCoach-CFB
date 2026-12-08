package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.Role
import kotlin.math.roundToInt

/**
 * How big a job is, from the school's prestige. Bigger jobs expect more than the roster projects
 * and lose patience faster; small programs give a coach time to build.
 */
enum class JobLevel(
    val label: String,
    val blurb: String,
    /** Wins the boss asks for on top of the preseason projection. */
    val winPremium: Double,
    /** Points per game the boss asks for on top of the projection (coordinators). */
    val pointsPremium: Double,
    /** How hard results move the hot seat (1.0 = normal). */
    val pressure: Double,
) {
    BLUE_BLOOD("Blue-blood job", "Championship or bust. Anything short of the playoff is a bad year.", 1.0, 2.0, 1.35),
    CONTENDER("Contender job", "Fans expect to beat the projections and play in January.", 0.5, 1.0, 1.15),
    SOLID("Solid job", "Win what you should and go bowling.", 0.0, 0.5, 1.0),
    BUILDING("Rebuilding job", "The boss is patient. Show progress and you'll get time.", -0.5, 0.0, 0.8);

    companion object {
        fun of(prestige: Int): JobLevel = when {
            prestige >= 85 -> BLUE_BLOOD
            prestige >= 70 -> CONTENDER
            prestige >= 45 -> SOLID
            else -> BUILDING
        }
    }
}

/** The boss's season goals, sized to the roster you have and the job you hold. */
object Goals {
    /** The boss's preseason read: projected regular-season wins, conference wins and points. */
    class Projection(val wins: Double, val confWins: Double, val games: Int, val pointsFor: Double, val pointsAgainst: Double)

    fun level(c: Career): JobLevel = JobLevel.of(c.userSeason.prestige)

    /** Projects the regular season from both teams' ratings, game by game (the matchup panel's numbers). */
    fun project(c: Career): Projection {
        val games = c.schedule.filter { it.involves(c.userTeamId) && !Postseason.isPostseasonGame(c, it) }
        if (games.isEmpty()) return Projection(6.0, 4.0, 12, 25.0, 25.0)
        var w = 0.0; var cw = 0.0; var pf = 0.0; var pa = 0.0
        for (g in games) {
            val p = Analysis.winChance(c, g)
            w += p
            if (g.conference) cw += p
            val (f, a) = Analysis.projectedScore(c, g)
            pf += f.coerceAtLeast(3.0); pa += a.coerceAtLeast(3.0)
        }
        return Projection(w, cw, games.size, pf / games.size, pa / games.size)
    }

    fun forSeason(c: Career): List<Goal> {
        val lvl = level(c)
        val proj = project(c)
        c.expectedWins = proj.wins
        val maxWins = proj.games
        val confGames = c.schedule.count { it.involves(c.userTeamId) && !Postseason.isPostseasonGame(c, it) && it.conference }
        val wins = (proj.wins + lvl.winPremium).roundToInt().coerceIn(2, maxWins)
        val projNote = "Preseason projection: %.1f wins".format(proj.wins)
        val list = mutableListOf(Goal("Win $wins games", GoalKind.WINS, wins, note = projNote))
        when (c.role) {
            Role.OC -> {
                val ppg = (proj.pointsFor + lvl.pointsPremium).roundToInt().coerceIn(14, 45)
                list += Goal("Score $ppg+ points per game", GoalKind.POINTS_FOR_PER_GAME, ppg,
                    note = "Projection: %.1f a game".format(proj.pointsFor))
            }
            Role.DC -> {
                val ppg = (proj.pointsAgainst - lvl.pointsPremium).roundToInt().coerceIn(10, 40)
                list += Goal("Allow $ppg or fewer points per game", GoalKind.POINTS_AGAINST_PER_GAME, ppg,
                    note = "Projection: %.1f a game".format(proj.pointsAgainst))
            }
            Role.HC -> {
                // Blue bloods and real contenders are judged on the playoff; everyone else on the conference race.
                if (lvl == JobLevel.BLUE_BLOOD || (lvl == JobLevel.CONTENDER && proj.wins >= 9.0)) {
                    list += Goal("Make the playoff", GoalKind.MAKE_PLAYOFF, 1, note = lvl.blurb)
                } else if (confGames > 0) {
                    val cw = (proj.confWins + lvl.winPremium * 0.6).roundToInt().coerceIn(1, confGames)
                    list += Goal("Win $cw conference games", GoalKind.CONF_WINS, cw,
                        note = "Projection: %.1f of $confGames".format(proj.confWins))
                }
            }
        }
        rivalGoal(c, lvl)?.let { list += it }
        return list
    }

    /** "Beat our rival": every fan base has the one game that matters most. */
    private fun rivalGoal(c: Career, lvl: JobLevel): Goal? {
        // Coordinators answer to the head coach, who cares about wins and the unit; the rivalry goal is the AD's.
        if (c.role != Role.HC) return null
        val rivals = c.schedule.filter { it.involves(c.userTeamId) && !Postseason.isPostseasonGame(c, it) && it.rivalry.isNotEmpty() }
        val g = rivals.maxByOrNull { c.ts(it.opponentOf(c.userTeamId))?.prestige ?: 0 } ?: return null
        val opp = g.opponentOf(c.userTeamId)
        val chance = Analysis.winChance(c, g)
        // A rebuilding job doesn't demand an upset of a far better rival.
        if (lvl == JobLevel.BUILDING && chance < 0.35) return null
        return Goal("Beat ${c.info(opp).school}", GoalKind.BEAT_RIVAL, 1, opponentId = opp,
            note = "${g.rivalry}: ${(chance * 100).roundToInt()}% preseason win chance")
    }

    fun evaluate(c: Career) {
        val t = c.userSeason
        val games = (t.wins + t.losses).coerceAtLeast(1)
        for (g in c.goals) {
            g.met = when (g.kind) {
                GoalKind.WINS -> t.wins >= g.target
                GoalKind.POINTS_FOR_PER_GAME -> t.pointsFor.toDouble() / games >= g.target
                GoalKind.POINTS_AGAINST_PER_GAME -> t.pointsAgainst.toDouble() / games <= g.target
                GoalKind.BOWL_ELIGIBLE -> t.wins >= 6
                GoalKind.MAKE_PLAYOFF -> c.userTeamId in c.playoffSeeds
                GoalKind.CONF_WINS -> t.confWins >= g.target
                GoalKind.BEAT_RIVAL -> rivalResult(c, g) == true
            }
        }
    }

    /** true = beat them, false = lost to them, null = not played yet. Counts every meeting (a title-game rematch too). */
    private fun rivalResult(c: Career, g: Goal): Boolean? {
        val played = c.schedule.filter { it.played && it.involves(c.userTeamId) && it.involves(g.opponentId) }
        if (played.isEmpty()) return null
        return played.any { it.winnerId() == c.userTeamId }
    }

    /** Progress line for the week hub. */
    fun progress(c: Career, g: Goal): String {
        val t = c.userSeason
        val games = (t.wins + t.losses).coerceAtLeast(1)
        return when (g.kind) {
            GoalKind.WINS -> "${t.wins} of ${g.target} wins"
            GoalKind.POINTS_FOR_PER_GAME -> "%.1f per game".format(t.pointsFor.toDouble() / games)
            GoalKind.POINTS_AGAINST_PER_GAME -> "%.1f per game".format(t.pointsAgainst.toDouble() / games)
            GoalKind.BOWL_ELIGIBLE -> "${t.wins} of 6 wins"
            GoalKind.MAKE_PLAYOFF -> if (t.rank in 1..12) "Ranked No. ${t.rank}" else "Outside the top 12"
            GoalKind.CONF_WINS -> "${t.confWins} of ${g.target} conference wins"
            GoalKind.BEAT_RIVAL -> when (rivalResult(c, g)) { true -> "Won"; false -> "Lost"; null -> "Not played yet" }
        }
    }

    /**
     * Seasons in a row the user has held this job before the current one (0 = first season here).
     * New coaches get a honeymoon year: real schools almost never fire a coach after one season.
     */
    fun seasonsInJob(c: Career): Int =
        c.history.filter { it.season < c.season }.sortedByDescending { it.season }
            .takeWhile { it.teamId == c.userTeamId && it.role == c.role }.size

    /**
     * Hot seat change after one game: losing as a big favorite hurts, an upset win helps, and bigger jobs
     * react harder. Coordinators are also judged on their own unit's points against the projection.
     */
    fun hotSeatAfterGame(c: Career, won: Boolean, us: Int, them: Int, winChance: Double, pf: Double, pa: Double): Int {
        val lvl = level(c)
        val roleWeight = if (c.role == Role.HC) 1.0 else 0.6
        var delta = ((if (won) 0.0 else 1.0) - (1.0 - winChance)) * 8.0 * lvl.pressure * roleWeight
        // A win is never bad news and a loss never good news.
        delta = if (won) delta.coerceAtMost(-1.0) else delta.coerceAtLeast(1.0)
        val unit = when (c.role) {
            Role.OC -> (pf - us) / 7.0 * 1.5
            Role.DC -> (them - pa) / 7.0 * 1.5
            Role.HC -> 0.0
        }.coerceIn(-3.0, 3.0)
        return (delta + unit * lvl.pressure).roundToInt()
    }

    /**
     * Hot seat change at season end: each missed goal raises it, each met goal lowers it, plus how far the
     * record landed from the preseason projection. Bigger jobs move it more; a first season here moves it less.
     */
    fun hotSeatAtSeasonEnd(c: Career, met: Int, total: Int): Int {
        val lvl = level(c)
        val expected = if (c.expectedWins > 0) c.expectedWins else c.goals.firstOrNull { it.kind == GoalKind.WINS }?.target?.toDouble() ?: 6.0
        val vsProjection = (expected + lvl.winPremium - c.userSeason.wins) * 3.0
        var delta = ((total - met) * 12 - met * 10 + vsProjection) * lvl.pressure
        if (seasonsInJob(c) == 0) delta *= if (delta > 0) 0.5 else 1.0
        return delta.roundToInt()
    }

    /** Whether the boss lets you go at season end, by the firing setting. A first season here is safe below Ruthless. */
    fun firedAtSeasonEnd(c: Career): Boolean {
        val honeymoon = seasonsInJob(c) == 0
        val lvl = level(c)
        // Years of guaranteed money left buy a little patience: a big buyout is expensive to pay.
        val shield = Contracts.buyoutShield(c)
        // Big jobs run out of patience a year sooner on Relaxed; small jobs give a year more on Normal.
        return when (c.difficulty) {
            Difficulty.NO_FIRING -> false
            Difficulty.RELAXED -> !honeymoon && c.missedGoalSeasons >= (if (lvl == JobLevel.BLUE_BLOOD) 2 else 3)
            Difficulty.NORMAL -> !honeymoon && (c.missedGoalSeasons >= (if (lvl == JobLevel.BUILDING) 3 else 2) || c.hotSeat >= 90 + shield)
            Difficulty.RUTHLESS -> c.missedGoalSeasons >= 1 && (!honeymoon || lvl == JobLevel.BLUE_BLOOD) || c.hotSeat >= 75 + shield
        }
    }
}
