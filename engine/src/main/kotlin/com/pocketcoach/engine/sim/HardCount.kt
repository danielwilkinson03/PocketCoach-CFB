package com.pocketcoach.engine.sim

import com.pocketcoach.engine.model.Player
import kotlin.math.max
import kotlin.math.min

/** What the offense does after a hard count that was never meant to be snapped (the clock menu and the 4th-down card). */
enum class HardCountThen(val label: String) {
    TIMEOUT("Hard count + timeout"),
    DELAY("Hard count + delay"),
}

/**
 * The quarterback's hard count: he barks the cadence louder or with a hitch to get the defense to jump before the
 * snap. Two ways to use it, like real offenses:
 *
 * - On a play: a hard count before the snap. Now and then a defender jumps (5 free yards), and the rush has to wait
 *   on the ball, which helps the line a little. The price: your own line can flinch too, more on the road where the
 *   crowd drowns out the cadence. A hard count can't go with a silent count (it needs a cadence to hear).
 * - As a bluff (4th and short, or any snap you don't want to run): the offense lines up as if going for it, the
 *   quarterback barks until the play clock is almost gone, and if nobody bites the offense calls timeout or takes the
 *   delay of game on purpose (a punter's 5 yards of room). Real defenses rarely bite: about 1 in 10 at home for an
 *   average quarterback.
 *
 * What makes it work: a smart, experienced quarterback (awareness and decisions), an undisciplined defensive front,
 * and a quiet stadium. On the road in a loud stadium the defense can't hear the cadence, so they just watch the ball.
 * Defenses catch on: every hard count in the game makes the next one less likely to work.
 */
object HardCount {
    /** Chance the defense jumps on a hard count bluff, before the quarterback, defense, crowd and repeat factors. */
    const val BLUFF_BASE = 0.10
    /** Extra chance of a defensive offside on a snap with a hard count. */
    const val SNAP_BASE = 0.035

    /** 0.7 for a raw quarterback up to 1.6 for an elite one. */
    fun qbFactor(qb: Player): Double {
        val r = qb.ratings
        val iq = (r.awareness + r.decisions) / 2.0
        return (1.0 + (iq - 70.0) / 50.0).coerceIn(0.7, 1.6)
    }

    /** A veteran, disciplined front holds; a young, undisciplined one jumps. 0.7..1.35. */
    fun disciplineFactor(defense: GameTeam): Double {
        val front = defense.dl + defense.lbs
        if (front.isEmpty()) return 1.0
        val aw = front.map { it.ratings.awareness }.average()
        return (1.0 - (aw - 70.0) / 60.0).coerceIn(0.7, 1.35)
    }

    /** The defense has to hear the cadence to jump at it. [noise] is crowd noise against the offense (0..1.15). */
    fun crowdFactor(noise: Double): Double = max(0.15, 1.0 - noise * 0.85)

    /** Defenses learn: each earlier hard count by this offense in the game cuts the odds. */
    fun repeatFactor(used: Int): Double = 1.0 / (1.0 + 0.35 * used)

    /**
     * On a bluff, the defense knows a long-yardage 4th down won't be snapped. Shorter is better: 4th and 1 is the
     * classic spot, because a defense that guesses wrong gives up the first down.
     */
    fun distanceFactor(distance: Int): Double = when {
        distance <= 1 -> 1.15
        distance <= 2 -> 1.0
        distance <= 4 -> 0.7
        else -> 0.4
    }

    /** Chance the defense jumps on a hard count bluff. */
    fun bluffJump(qb: Player, defense: GameTeam, noise: Double, used: Int, distance: Int): Double =
        min(0.3, BLUFF_BASE * qbFactor(qb) * disciplineFactor(defense) * crowdFactor(noise) * repeatFactor(used) * distanceFactor(distance))

    /** Extra chance of a defensive offside when a real snap uses a hard count. */
    fun snapJump(qb: Player, defense: GameTeam, noise: Double, used: Int): Double =
        min(0.1, SNAP_BASE * qbFactor(qb) * disciplineFactor(defense) * crowdFactor(noise) * repeatFactor(used))

    /** Your own line flinching at the changed cadence: rare at home, real on the road. */
    fun flinch(offense: GameTeam, noise: Double, bluff: Boolean): Double {
        val ol = offense.ol
        val aw = if (ol.isEmpty()) 70.0 else ol.map { it.ratings.awareness }.average()
        val disc = (1.0 - (aw - 70.0) / 80.0).coerceIn(0.7, 1.3)
        val base = if (bluff) 0.025 else 0.008
        return (base + noise * (if (bluff) 0.07 else 0.03)) * disc
    }

    /** What the quarterback says in the play-by-play when the bluff gets nothing. */
    fun nobodyBites(abbr: String) = "$abbr goes to the hard count. Nobody bites."

    /** The penalty text when the defense jumps. */
    fun jumpText(rnd: Int) = listOf("Offside", "Encroachment", "Neutral zone infraction")[rnd.mod(3)]
}
