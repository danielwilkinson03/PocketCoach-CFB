package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.sim.GameTeam
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** One unit-vs-unit comparison for the matchup panel. [edge] is the user's rating minus the opponent's. */
data class UnitEdge(val label: String, val yours: Int, val theirs: Int) {
    val edge get() = yours - theirs
}

/** The pre-game read on this week's opponent: win chance, projected score and unit edges. */
data class MatchupReport(
    val winPercent: Int,
    val projectedFor: Int,
    val projectedAgainst: Int,
    val edges: List<UnitEdge>,
)

/**
 * Pre-game numbers for the week hub and scouting panels. Uses the same team strengths as the
 * score model for other games, and the real starters of both teams for the unit edges.
 */
object Analysis {
    /** Spread of a single game's margin in the score model (two teams' noise combined). */
    private val MARGIN_SD = 9.0 * sqrt(2.0)

    /** Average points per team in a played-out game of yours. */
    private const val BASE_POINTS = 25.0

    /**
     * How far a played-out game of yours runs behind the score model's margin, on average. Re-measured in
     * December 2026 over 16 quick-simmed seasons (about 200 games, all levels and roles): your side now runs
     * level with the score model, so the old 3-point handicap made every projection about a win too low.
     */
    private const val USER_GAME_EDGE = 0.0

    fun matchup(c: Career): MatchupReport? {
        val game = c.userGameThisWeek() ?: return null
        val oppId = game.opponentOf(c.userTeamId)
        val me = SeasonEngine.userGameTeam(c, c.prep.gamePlan)
        val opp = SeasonEngine.opponentGameTeam(c, oppId)
        val (pf, pa) = projectedScore(c, game)
        return MatchupReport(
            winPercent = (normalCdf((pf - pa) / MARGIN_SD) * 100).roundToInt().coerceIn(1, 99),
            projectedFor = pf.roundToInt().coerceAtLeast(0),
            projectedAgainst = pa.roundToInt().coerceAtLeast(0),
            edges = edges(me, opp),
        )
    }

    /**
     * Projected points for and against the user's team in [game], from both teams' current ratings
     * (the same numbers the matchup panel shows). Also used for the boss's preseason expectations.
     */
    fun projectedScore(c: Career, game: ScheduledGame): Pair<Double, Double> {
        val oppId = game.opponentOf(c.userTeamId)
        val us = c.userSeason
        val them = c.ts(oppId)
        val ourOff = us.offense; val ourDef = us.defense
        val theirOff = them?.offense ?: 50; val theirDef = them?.defense ?: 50
        val home = when {
            game.neutral -> 0.0
            game.homeId == c.userTeamId -> 1.5
            else -> -1.5
        }
        // Calibrated against quick-simmed games of your own: they score a little less than computer-vs-computer
        // games (BASE_POINTS), and your side's margin runs [USER_GAME_EDGE] behind the plain score model.
        val pf = BASE_POINTS + (ourOff - theirDef) * 0.9 + home - USER_GAME_EDGE / 2
        val pa = BASE_POINTS + (theirOff - ourDef) * 0.9 - home + USER_GAME_EDGE / 2
        return pf to pa
    }

    /** The user's chance (0-1) of winning [game], from the projected score. */
    fun winChance(c: Career, game: ScheduledGame): Double {
        val (pf, pa) = projectedScore(c, game)
        return normalCdf((pf - pa) / MARGIN_SD)
    }

    /** Unit edges from both teams' current starters (injured players sit, like on game day). */
    fun edges(me: GameTeam, opp: GameTeam): List<UnitEdge> {
        fun run(t: GameTeam) = avg(listOf(t.starter(Position.RB).let { (it.ratings.carrying + it.ratings.vision + it.ratings.elusiveness) / 3 }) + ol(t).map { it.ratings.runBlock })
        fun pass(t: GameTeam): Int {
            val qb = t.starter(Position.QB).ratings
            val qbr = (qb.throwPower + qb.shortAccuracy + qb.deepAccuracy + qb.decisions * 2) / 5
            val wr = t.starters(Position.WR, 3).map { (it.ratings.catching + it.ratings.routeRunning + it.ratings.release) / 3 }
            return (qbr * 2 + avg(wr)) / 3
        }
        fun protect(t: GameTeam) = avg(ol(t).map { it.ratings.passBlock })
        fun runD(t: GameTeam) = avg(front(t).map { (it.ratings.runStop + it.ratings.blockShedding + it.ratings.tackling) / 3 })
        fun rush(t: GameTeam) = avg(front(t).map { it.ratings.passRush })
        fun cover(t: GameTeam) = avg(t.starters(Position.CB, 3).map { (it.ratings.manCoverage + it.ratings.zoneCoverage + it.ratings.ballSkills) / 3 } +
            t.starters(Position.S, 2).map { (it.ratings.zoneCoverage + it.ratings.ballSkills + it.ratings.tackling) / 3 })
        fun kick(t: GameTeam) = t.starter(Position.K).ratings.let { (it.kickPower + it.kickAccuracy) / 2 }
        return listOf(
            UnitEdge("Run game", run(me), runD(opp)),
            UnitEdge("Pass game", pass(me), cover(opp)),
            UnitEdge("Pass protection", protect(me), rush(opp)),
            UnitEdge("Run defense", runD(me), run(opp)),
            UnitEdge("Pass defense", cover(me), pass(opp)),
            UnitEdge("Pass rush", rush(me), protect(opp)),
            UnitEdge("Kicking", kick(me), kick(opp)),
        )
    }

    private fun ol(t: GameTeam): List<Player> = t.starters(Position.OL, 5)
    private fun front(t: GameTeam): List<Player> = t.starters(Position.DL, 4) + t.starters(Position.LB, 3)
    private fun avg(xs: List<Int>): Int = if (xs.isEmpty()) 50 else xs.average().roundToInt()

    /** Standard normal CDF (Abramowitz-Stegun logistic approximation, plenty for a percent). */
    private fun normalCdf(z: Double): Double = 1.0 / (1.0 + exp(-1.702 * z))
}
