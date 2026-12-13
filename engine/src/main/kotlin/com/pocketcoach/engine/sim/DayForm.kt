package com.pocketcoach.engine.sim

import kotlin.random.Random

/**
 * Game-day form: every team plays a little above or below its ratings on a given Saturday (travel, a sick
 * quarterback, a sloppy week of practice, a hot hand). Rolled once per game from the game's seed, before kickoff,
 * and the same for the whole game: it never looks at the score, so it cannot stage a comeback or a collapse.
 *
 * Without it, the gap between ratings decided games more tightly than real college football: 17-35 point underdogs
 * won about half as often as real ones (Phil Steele's records of every FBS line since 1997). [SPREAD] is set so the
 * spread of final margins around the expected margin matches the real ~15 points.
 */
object DayForm {
    /** Standard deviation of a team's form, in play-edge units (a halftime "fire them up" speech is worth up to 0.3).
     * At 0.28 final margins sit 15.4 points around the expected margin (real FBS 15.35) over 6,000 simulated games.. */
    const val SPREAD = 0.28
    /** Most a team can be off its normal level either way. */
    const val CAP = 0.5

    /** Home and away form for a game with this [seed]: its own dice, so the game's play-by-play dice are untouched. */
    fun roll(seed: Long): Pair<Double, Double> {
        val r = Random(seed * 0x9E3779B97F4A7C15uL.toLong() + 0x5EED)
        fun one() = (gauss(r) * SPREAD).coerceIn(-CAP, CAP)
        return one() to one()
    }

    private fun gauss(r: Random): Double {
        val u = r.nextDouble().coerceAtLeast(1e-12)
        return kotlin.math.sqrt(-2.0 * kotlin.math.ln(u)) * kotlin.math.cos(2 * Math.PI * r.nextDouble())
    }
}
