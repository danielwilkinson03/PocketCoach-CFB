package com.pocketcoach.engine.sim

import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import kotlinx.serialization.Serializable

/**
 * How hard one position group rotates during a game. A fresh backup can beat a gassed starter, but every
 * snap a backup plays is a snap your best player isn't on the field. [subAt]: a player on the field with less
 * energy than this comes out at the next substitution chance; he goes back in once he's back to [backAt].
 */
@Serializable
enum class RotationPlan(val label: String, val blurb: String, val subAt: Int) {
    STARTERS("Ride starters", "Starters stay in until they're gassed", 35),
    LIGHT("Light", "A breather now and then", 60),
    NORMAL("Normal", "Sub when they're tired", 75),
    HEAVY("Heavy", "Waves of fresh legs", 85);

    val backAt: Int get() = minOf(96, subAt + 16)
}

/**
 * In-game energy and substitution rules (one game only; the weekly energy from practice is separate and stays on
 * the player). Players tire on every snap they play, more at tiring positions, on long plays, in the heat and
 * without the stamina rating; they get their wind back on the sideline, a little between snaps, at timeouts,
 * quarter breaks and halftime. Nobody can substitute while the offense goes hurry-up (NCAA: the defense only gets
 * to sub when the offense does, and an up-tempo offense doesn't), so tempo wears out a defense that can't rotate.
 */
object Rotation {
    /** The groups with a rotation setting and an energy bar, in screen order. */
    val groups: List<Position> = listOf(Position.QB, Position.RB, Position.WR, Position.TE, Position.OL, Position.DL, Position.LB, Position.CB, Position.S)

    /** What real staffs do: quarterbacks and linemen up front play every snap, the defensive line rotates in waves. */
    fun default(pos: Position): RotationPlan = when (pos) {
        Position.QB, Position.OL, Position.K, Position.P -> RotationPlan.STARTERS
        Position.TE, Position.LB, Position.CB, Position.S -> RotationPlan.LIGHT
        Position.RB, Position.WR -> RotationPlan.NORMAL
        Position.DL -> RotationPlan.HEAVY
    }

    /** Energy one snap costs at each position, before stamina, play length and heat. */
    fun drainBase(pos: Position): Double = when (pos) {
        Position.QB -> 0.9
        Position.RB -> 5.0
        Position.WR -> 3.5
        Position.TE -> 2.6
        Position.OL -> 2.0
        Position.DL -> 4.6
        Position.LB -> 3.2
        Position.CB -> 2.8
        Position.S -> 2.5
        Position.K, Position.P -> 0.0
    }

    /** Between snaps: what a player on the field gets back in the huddle at each tempo. */
    fun huddleRecovery(tempo: Tempo): Double = when (tempo) {
        Tempo.HURRY -> 0.0
        Tempo.NORMAL -> 1.3
        Tempo.MILK -> 1.8
    }

    /** What a player on the sideline gets back per snap. */
    const val SIDELINE_RECOVERY = 2.6
    /**
     * Extra energy a running back spends on a carry. Sized so the lead back gets about 58% of the non-quarterback
     * carries and 200-yard rushing games stay near the real rate (about 2% of team games).
     */
    const val RB_CARRY = 8.0
    const val TIMEOUT_RECOVERY = 3.0
    const val QUARTER_RECOVERY = 5.0
    /** Share of the missing energy that comes back at halftime. */
    const val HALFTIME_SHARE = 0.75

    /**
     * Energy one snap costs [p]: position, stamina (a 90-stamina player tires about 40% slower than a 50),
     * coming into the game worn down from the week, a long play, carrying the ball (a back's carry costs the most), and heat or thin air.
     */
    fun drain(p: Player, playSeconds: Int, carrier: Boolean, weather: Double): Double {
        val stamina = 1.5 - p.ratings.stamina / 100.0
        val week = 1.3 - 0.3 * p.energy / 100.0
        val length = (0.55 + playSeconds / 12.0).coerceIn(0.7, 1.5)
        // Running backs take a pounding on every carry; a catch-and-run costs less.
        val carry = if (!carrier) 0.0 else if (p.position == Position.RB) RB_CARRY else 2.5
        return (drainBase(p.position) * length + carry) * stamina * week * weather
    }

    /** How well a player plays at [energy] (0..100): 1.0 fresh, about 0.86 at half a tank, 0.72 empty. */
    fun performance(energy: Double): Double = 1.0 - 0.28 * (100.0 - energy.coerceIn(0.0, 100.0)) / 100.0
}
