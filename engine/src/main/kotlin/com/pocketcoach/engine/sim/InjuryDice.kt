package com.pocketcoach.engine.sim

import com.pocketcoach.engine.model.InjuryType
import com.pocketcoach.engine.model.Position
import kotlin.math.min
import kotlin.random.Random

/** Which injury a player gets and for how long. Shared by games, practice and the computer teams' injury reports. */
object InjuryDice {
    /** Some injuries hit some positions more: quarterbacks' shoulders, linemen's hands and backs, skill players' hamstrings. */
    private fun positionMult(pos: Position, t: InjuryType): Double = when (pos) {
        Position.QB -> when (t) { InjuryType.SHOULDER -> 2.2; InjuryType.BROKEN_HAND, InjuryType.RIBS -> 1.6; InjuryType.HIGH_ANKLE_SPRAIN -> 1.4; InjuryType.COLLARBONE -> 1.6; else -> 1.0 }
        Position.OL, Position.DL -> when (t) { InjuryType.BROKEN_HAND, InjuryType.WRIST -> 2.0; InjuryType.KNEE_MCL -> 1.6; InjuryType.BACK -> 2.0; InjuryType.HAMSTRING -> 0.5; InjuryType.CONCUSSION -> 0.8; else -> 1.0 }
        Position.WR, Position.CB, Position.S -> when (t) { InjuryType.HAMSTRING, InjuryType.GROIN -> 2.0; InjuryType.CONCUSSION -> 1.3; InjuryType.BACK -> 0.5; else -> 1.0 }
        Position.RB, Position.LB, Position.TE -> when (t) { InjuryType.KNEE_MCL, InjuryType.ANKLE_SPRAIN -> 1.3; InjuryType.CONCUSSION -> 1.2; else -> 1.0 }
        Position.K, Position.P -> when (t) { InjuryType.GROIN -> 4.0; InjuryType.HAMSTRING -> 2.0; else -> 0.3 }
    }

    fun type(pos: Position, rng: Random, inGame: Boolean, allowMinor: Boolean = true): InjuryType {
        val pool = InjuryType.entries
            .filter { allowMinor || it.maxWeeks > 0 }
            .map { it to (if (inGame) it.gameWeight else it.practiceWeight) * positionMult(pos, it) }
            .filter { it.second > 0 }
        var roll = rng.nextDouble() * pool.sumOf { it.second }
        for ((t, w) in pool) { roll -= w; if (roll <= 0) return t }
        return pool.last().first
    }

    /**
     * Weeks out (0 = back later in the same game). Most injuries land at the short end of their range. Each
     * concussion in a season ([priorConcussions]) takes longer to clear, and a third shuts a player down for weeks.
     */
    fun weeks(t: InjuryType, rng: Random, priorConcussions: Int = 0): Int {
        if (t.seasonEnding) return InjuryType.SEASON
        if (t == InjuryType.CONCUSSION) {
            val base = rng.nextDouble().let { if (it < 0.55) 1 else if (it < 0.9) 2 else 3 }
            return when (priorConcussions) { 0 -> base; 1 -> base + 1; else -> base + 3 }.coerceAtMost(8)
        }
        if (t == InjuryType.BRUISE) return if (rng.nextDouble() < 0.75) 0 else 1
        val a = rng.nextInt(t.minWeeks, t.maxWeeks + 1)
        val b = rng.nextInt(t.minWeeks, t.maxWeeks + 1)
        return if (rng.nextDouble() < 0.6) min(a, b) else a
    }
}
