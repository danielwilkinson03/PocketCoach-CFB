package com.pocketcoach.engine.sim

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Live win probability, the way TV broadcasts show it: the score, the time left, who has the ball and where, and
 * how much better one team is before kickoff. It is a quick formula (no what-if games), so it can run after every
 * snap of every game, and it is fixed math with no dice, so it never changes how a game plays out.
 *
 * The idea (Stern's model, used by most broadcast win probability charts): the final margin is the margin now,
 * plus what the current possession is worth, plus the part of the pregame edge still to be played, give or take a
 * spread that shrinks as the clock runs down. The numbers were fit to thousands of this game's own simulated games
 * and are checked by `WinProbabilityTest` (when it says 70%, that side wins about 70% of the time).
 */
object WinProbability {
    /** Spread of a full game's final margin around the pregame expectation, in points. */
    internal const val FULL_GAME_SD = 15.0
    /** Points of final margin per point of rating edge (offense vs the other defense, both ways). */
    internal const val POINTS_PER_RATING = 0.94
    /** Home field, in points (none at a neutral site). */
    internal const val HOME_FIELD = 1.9
    private const val GAME_SECONDS = 3600
    /** What the receiving team's drive after a kickoff is worth, like [AiCoach]'s 4th-down math. */
    private const val KICKOFF_VALUE = 1.1
    /** An extra point attempt is worth almost a point; a two-point try about as much on average. */
    private const val PAT_VALUE = 0.95

    /** The home team's expected margin before kickoff, from both teams' starters. */
    fun pregameHomeMargin(home: GameTeam, away: GameTeam, neutral: Boolean): Double {
        val homeEdge = (home.offenseRating - away.defenseRating) - (away.offenseRating - home.defenseRating)
        return homeEdge * POINTS_PER_RATING + if (neutral) 0.0 else HOME_FIELD
    }

    /** One moment of the game, as the formula needs it. */
    data class State(
        val homeScore: Int,
        val awayScore: Int,
        /** Seconds of regulation left (0 in overtime). */
        val secondsLeft: Int,
        val overtime: Int,
        /** Who has (or is about to get) the ball. */
        val ballSide: TeamSide,
        /** What having the ball is worth to [ballSide], in points. */
        val possessionValue: Double,
        /** The team with the ball leads and can kneel the rest of the clock away. */
        val canKneelOut: Boolean,
        val over: Boolean,
        val pregameHomeMargin: Double,
    )

    /** What a snap at [ballOn] on [down] and [distance] is worth to the offense, in points. */
    fun scrimmageValue(ballOn: Int, down: Int, distance: Int): Double {
        val firstDown = AiCoach.expectedPoints(ballOn)
        val downCost = when (down) { 1 -> 0.0; 2 -> 0.35; 3 -> 0.9; else -> 1.6 }
        val distCost = 0.05 * (distance.coerceIn(1, 25) - 10)
        return firstDown - downCost - distCost
    }

    fun kickoffValue() = KICKOFF_VALUE
    fun patValue() = PAT_VALUE

    /** The home team's chance of winning, 0..1. */
    fun homeChance(s: State): Double {
        val margin = (s.homeScore - s.awayScore).toDouble()
        if (s.over) return when { margin > 0 -> 1.0; margin < 0 -> 0.0; else -> 0.5 }
        val sign = if (s.ballSide == TeamSide.HOME) 1.0 else -1.0
        if (s.canKneelOut) return if (sign * margin > 0) 0.995 else 0.005
        val mu: Double
        val sd: Double
        if (s.overtime > 0) {
            // Overtime: a possession each from the 25, so the ball and the score decide almost everything.
            mu = margin + sign * s.possessionValue + s.pregameHomeMargin * 0.04
            sd = 5.5
        } else {
            val f = s.secondsLeft.coerceIn(0, GAME_SECONDS) / GAME_SECONDS.toDouble()
            mu = margin + sign * s.possessionValue + s.pregameHomeMargin * f
            // Never quite zero: even with no time left there can be an untimed down or overtime to play.
            sd = FULL_GAME_SD * sqrt(f.coerceAtLeast(0.0025))
        }
        return normalCdf(mu / sd).coerceIn(0.005, 0.995)
    }

    /** True when the team with the ball leads and can run every second off with kneels. */
    fun canKneelOut(leading: Boolean, down: Int, secondsLeft: Int, defenseTimeouts: Int, clockRunning: Boolean): Boolean {
        if (!leading) return false
        val kneels = 5 - down.coerceIn(1, 4)
        // Each kneel takes about 40 seconds off a running clock; each defensive timeout gives about 40 back.
        val burn = kneels * 40 - defenseTimeouts * 40 - (if (clockRunning) 0 else 3)
        return secondsLeft <= burn
    }

    private fun normalCdf(z: Double): Double = 1.0 / (1.0 + exp(-1.702 * z))

    /** A play that moved the needle: [index] into [GameSim.plays], change in [side]'s chance in points. */
    data class Swing(val play: PlayRecord, val before: Int, val after: Int) {
        val change get() = after - before
        val size get() = abs(change)
    }
}
