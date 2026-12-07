package com.pocketcoach.engine.sim

import kotlinx.serialization.Serializable

/**
 * The parts of the college football rulebook a game is played under that the NCAA rules committee can change
 * over a long career (see [com.pocketcoach.engine.season.RulesCommittee]). The defaults are the real 2026 rules.
 *
 * Saved in the career (and in a game in progress), so new fields need defaults equal to the real 2026 rule.
 */
@Serializable
data class GameRules(
    /** Where a kickoff touchback (or a fair catch inside it) is placed: yards from the receiving team's goal. */
    val kickoffTouchback: Int = 25,
    /** The extra-point kick is snapped from this yard line (the 3 makes it a 20-yard kick). */
    val patSnapFrom: Int = 3,
    /** Two-point tries are snapped from this yard line. */
    val twoPointFrom: Int = 3,
    /** Overtime possessions start at the opponent's this-yard line. */
    val otStartFrom: Int = 25,
    /** From this overtime period on, a touchdown must be followed by a two-point try (no kick). */
    val otTwoRequiredFrom: Int = 2,
    /** From this overtime period on, each possession is one two-point play (the shootout). */
    val otShootoutFrom: Int = 3,
    /** Late in each half (the last two minutes) the clock stops briefly on a first down to move the chains. */
    val lateFirstDownStop: Boolean = true,
) {
    /** Length of the extra-point kick: the snap spot plus 10 yards of end zone and the 7-yard hold. */
    val patDistance get() = patSnapFrom + 17

    /** Where a two-point try starts, in yards from the offense's own goal. */
    val twoPointBallOn get() = 100 - twoPointFrom

    /** Where an overtime possession starts, in yards from the offense's own goal. */
    val otStartBallOn get() = 100 - otStartFrom

    fun shootout(overtime: Int) = overtime >= otShootoutFrom

    fun mustGoForTwo(overtime: Int) = overtime >= otTwoRequiredFrom

    /** Plain-English lines for the rulebook screen. */
    fun summary(): List<Pair<String, String>> = listOf(
        "Kickoff touchback" to "Ball at the $kickoffTouchback",
        "Extra point" to "Snapped from the $patSnapFrom ($patDistance-yard kick)",
        "Two-point try" to "From the $twoPointFrom",
        "Overtime" to "Possessions from the $otStartFrom; must go for two from the ${ordinal(otTwoRequiredFrom)} overtime; " +
            "two-point shootout from the ${ordinal(otShootoutFrom)}",
        "First downs late in a half" to if (lateFirstDownStop) "Clock stops briefly to move the chains" else "Clock keeps running",
        "Two-minute timeout" to "Clock stops at 2:00 of each half",
    )

    companion object {
        /** The real 2026 college rules. */
        val REAL_2026 = GameRules()

        fun ordinal(n: Int) = when (n) { 1 -> "1st"; 2 -> "2nd"; 3 -> "3rd"; else -> "${n}th" }
    }
}
