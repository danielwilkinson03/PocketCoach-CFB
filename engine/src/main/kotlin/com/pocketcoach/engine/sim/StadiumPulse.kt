package com.pocketcoach.engine.sim

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** How loud the home crowd is right now. */
enum class PulseLevel(val label: String, val min: Int) {
    CALM("Calm", 0),
    LOUD("Loud", 35),
    ROCKING("Rocking", 55),
    DEAFENING("Deafening", 75),
    SHAKING("Stadium shaking", 90);

    companion object {
        fun of(v: Double): PulseLevel = entries.last { v >= it.min }
    }
}

/** What the crowd brings into the game before kickoff, and why. */
@Serializable
data class CrowdSetup(
    /** Starting pulse 0..100 (what the crowd settles back to). */
    val base: Int = 40,
    /** Biggest real crowd at this stadium (0 = unknown). */
    val capacity: Int = 0,
    /** Plain-English reasons: "Night game", "Rivalry", "Sellout crowd of 102,000". */
    val reasons: List<String> = emptyList(),
)

/**
 * Stadium pulse: the home crowd's energy, 0..100. Big plays and stops for the home team feed it;
 * road scores and blowouts drain it. When the visitors have the ball, a loud crowd causes false starts,
 * botched snap counts, delay penalties and rattled quarterbacks, and gives the home pass rush a jump.
 * A silent count cuts the false starts but costs the road line its jump off the ball.
 */
class StadiumPulse(val setup: CrowdSetup, val neutral: Boolean) {
    var value: Double = if (neutral) 30.0 else setup.base.toDouble()
        private set
    val level get() = PulseLevel.of(value)
    val percent get() = value.roundToInt()

    /**
     * Crowd noise against the offense this snap, 0..1.15 (fed to the play resolver).
     * The home crowd hushes for its own offense. At a neutral site both fan bases make some noise.
     */
    fun noiseAgainst(offense: TeamSide, down: Int): Double {
        if (neutral) return 0.12
        if (offense == TeamSide.HOME) return 0.03
        val bigDown = if (down >= 3) 1.15 else 1.0
        return min(1.15, value / 100.0 * bigDown)
    }

    /**
     * Update after a play. [offense] had the ball when it started; [downBefore] was the down.
     * Returns true when the crowd just hit Deafening (for the screen to shake and the phone to rumble).
     */
    fun react(
        events: Set<GameEvent>, offense: TeamSide, downBefore: Int, falseStart: Boolean,
        quarter: Int, homeScore: Int, awayScore: Int,
    ): Boolean {
        if (neutral) return false
        val before = level
        val homeBall = offense == TeamSide.HOME
        fun forHome(good: Boolean, up: Double, down: Double) { value += if (good) up else -down }
        val turnover = GameEvent.TURNOVER in events
        when {
            GameEvent.TOUCHDOWN in events -> {
                val homeScored = if (turnover) !homeBall else homeBall
                forHome(homeScored, 14.0, 12.0)
            }
            turnover -> forHome(!homeBall, 15.0, 10.0)
            GameEvent.FIELD_GOAL in events -> forHome(homeBall, 4.0, 3.0)
            GameEvent.FIELD_GOAL_MISSED in events -> forHome(!homeBall, 6.0, 4.0)
            GameEvent.SAFETY in events -> forHome(!homeBall, 12.0, 8.0)
            GameEvent.SACK in events -> forHome(!homeBall, 7.0, 4.0)
            GameEvent.BIG_PLAY in events -> forHome(homeBall, 7.0, 6.0)
            falseStart && !homeBall -> value += 4.0
            GameEvent.FIRST_DOWN in events -> if (homeBall) value += 1.5 else value -= if (downBefore >= 3) 4.0 else 1.0
            downBefore == 3 && !homeBall && GameEvent.PENALTY !in events -> value += 6.0
            GameEvent.PUNT in events && !homeBall -> value += 2.0
        }
        // Settle back toward what the moment deserves.
        val margin = homeScore - awayScore
        var target = setup.base.toDouble()
        if (quarter >= 4 && abs(margin) <= 8) target += 14.0
        else if (quarter >= 3 && abs(margin) <= 8) target += 6.0
        if (margin <= -17) target -= if (quarter >= 4) 32.0 else 20.0 // fans head for the exits
        if (margin >= 24 && quarter >= 3) target -= 10.0
        value += (target - value) * 0.06
        value = max(0.0, min(100.0, value))
        return level >= PulseLevel.DEAFENING && before < PulseLevel.DEAFENING
    }

    companion object {
        /**
         * Pre-game crowd: program brand, stadium size, night games, rivalries and big matchups.
         * Domes trap noise. FCS visitors and early-season cupcakes draw a calmer crowd.
         */
        fun setupFor(
            homeBrand: Int, capacity: Int, night: Boolean, rivalry: String, homeRank: Int, awayRank: Int,
            indoor: Boolean, cupcake: Boolean, lateSeason: Boolean,
        ): CrowdSetup {
            val reasons = mutableListOf<String>()
            var b = 18.0 + homeBrand * 0.22
            if (capacity > 0) {
                b += min(20.0, capacity / 100_000.0 * 18.0)
                if (capacity >= 85_000) reasons += "Crowd of ${"%,d".format(capacity)}"
            }
            if (night) { b += 8; reasons += "Night game" }
            if (rivalry.isNotBlank()) { b += 10; reasons += rivalry }
            val ranked = { r: Int -> r in 1..25 }
            if (ranked(awayRank)) { b += 5; reasons += "Ranked visitor" }
            if (ranked(homeRank) && ranked(awayRank)) { b += 5; reasons += "Top 25 showdown" }
            if (indoor) { b += 4; reasons += "Dome traps the noise" }
            if (lateSeason) b += 3
            if (cupcake) { b -= 10 }
            return CrowdSetup(b.roundToInt().coerceIn(12, 88), capacity, reasons)
        }
    }
}
