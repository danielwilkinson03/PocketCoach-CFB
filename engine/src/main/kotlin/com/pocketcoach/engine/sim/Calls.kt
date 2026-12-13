package com.pocketcoach.engine.sim

import kotlinx.serialization.Serializable

@Serializable
enum class OffConcept(val label: String, val isPass: Boolean) {
    INSIDE_RUN("Inside run", false),
    OUTSIDE_RUN("Outside run", false),
    QUICK_PASS("Quick pass", true),
    MEDIUM_PASS("Medium pass", true),
    DEEP_SHOT("Deep shot", true),
    SCREEN("Screen", true),
    PLAY_ACTION("Play action", true),
    QB_OPTION("QB run / option", false),
    /** Trick plays (see [TrickPlay]). Counted as a pass for tendencies; the trick decides how it really plays. */
    TRICK("Trick play", true),
}

@Serializable
enum class DefCall(val label: String, val rushers: Int) {
    BASE_ZONE("Base zone", 4),
    TWO_DEEP("Two-deep shell", 4),
    MAN_PRESS("Man press", 4),
    BLITZ("Blitz", 6),
    RUN_STUFF("Run stuff", 5),
    PREVENT("Prevent", 3),
    GOAL_LINE("Goal line", 5);

    val isMan get() = this == MAN_PRESS || this == BLITZ
}

@Serializable
enum class Aim(val label: String, val sign: Int) { LEFT("Left", -1), MIDDLE("Middle", 0), RIGHT("Right", 1) }

@Serializable
/**
 * How fast the offense gets the snap off. [HURRY]: no huddle, hurry to the line and snap. [NORMAL]: huddle up.
 * [MILK]: huddle, then let the play clock run down and snap with 3 seconds left on it.
 */
enum class Tempo(val label: String) { HURRY("No-huddle"), NORMAL("Huddle"), MILK("Snap at :03") }

/**
 * What the ball carrier does near the sideline. [AUTO]: what a smart player does (get out when behind late,
 * stay in when ahead late). [GET_OUT]: step out of bounds to stop the clock. [STAY_IN]: cut back inside so the
 * clock keeps running, giving up a yard or so.
 */
enum class Sideline(val label: String) { AUTO("Auto"), GET_OUT("Get out"), STAY_IN("Stay in") }

/** Offensive personnel groupings / formations the defense can read pre-snap. */
@Serializable
enum class Formation(val label: String, val short: String, val family: FormationFamily) {
    // New entries go at the end: saved plays store the name.
    SHOTGUN("Gun Trips", "Trips", FormationFamily.GUN),
    SINGLEBACK("Singleback Ace", "Ace", FormationFamily.UNDER_CENTER),
    I_FORM("I-Form Pro", "I-Form", FormationFamily.UNDER_CENTER),
    EMPTY("Gun Empty", "Empty", FormationFamily.GUN),
    PISTOL("Pistol", "Pistol", FormationFamily.PISTOL),
    DOUBLES("Gun Doubles", "Doubles", FormationFamily.GUN),
    BUNCH("Gun Bunch", "Bunch", FormationFamily.GUN),
    GOAL_LINE("Goal Line", "Goal line", FormationFamily.HEAVY),
    GUN_TREY("Gun Trey", "Trey", FormationFamily.GUN),
    GUN_SPLIT("Gun Split Backs", "Split", FormationFamily.GUN),
    PISTOL_WING("Pistol Wing", "Wing", FormationFamily.PISTOL),
    SINGLEBACK_DOUBLES("Singleback Doubles", "SB Doubles", FormationFamily.UNDER_CENTER),
    SINGLEBACK_TRIPS("Singleback Trips", "SB Trips", FormationFamily.UNDER_CENTER),
    I_TWINS("I-Form Twins", "I Twins", FormationFamily.UNDER_CENTER),
    STRONG_I("Strong I", "Strong I", FormationFamily.UNDER_CENTER),
    WEAK_I("Weak I", "Weak I", FormationFamily.UNDER_CENTER),
    ;

    /** QB in the shotgun (5 yards back), so the defense reads "pass" a little more. */
    val gun get() = family == FormationFamily.GUN

    /** A fullback lines up in the backfield (I-form looks and split backs). */
    val fullback get() = this in setOf(I_FORM, I_TWINS, STRONG_I, WEAK_I, GOAL_LINE, GUN_SPLIT)

    /** The I-formation and its offset cousins: a fullback in front of the tailback, under center. */
    val iForm get() = this in setOf(I_FORM, I_TWINS, STRONG_I, WEAK_I)
}

/** Formations that look alike from the defense's side (QB depth and backfield). */
enum class FormationFamily(val label: String) { GUN("Shotgun"), PISTOL("Pistol"), UNDER_CENTER("Under center"), HEAVY("Goal line") }

/** The offense's call: a play from the playbook, possibly flipped to the other side. */
data class OffenseCall(val play: OffPlay, val flipped: Boolean = false) {
    val concept get() = play.concept
    val formation get() = play.formation
    /** Side the play attacks, used by tendencies and aim-like bonuses. */
    val aim: Aim?
        get() {
            val hole = play.run?.holeX
            val x = hole ?: play.reads.firstOrNull()?.let { play.lineup()[it]?.at?.x } ?: return null
            val signed = if (flipped) -x else x
            return when {
                signed < -3f -> Aim.LEFT
                signed > 3f -> Aim.RIGHT
                else -> Aim.MIDDLE
            }
        }
}

/**
 * The call matchup at the heart of the game: positive favors the offense.
 * Rows follow [OffConcept] order, columns follow [DefCall] order.
 */
object Matchups {
    private val table: Array<DoubleArray> = arrayOf(
        //            BASE  2DEEP  MAN  BLITZ  STUFF  PREV   GL
        doubleArrayOf(0.0, 1.0, 0.0, -0.5, -2.0, 1.5, -1.5), // inside run
        doubleArrayOf(0.0, 0.5, 0.5, 0.0, -1.0, 1.0, -0.5), // outside run
        doubleArrayOf(0.5, 0.5, -1.0, 1.0, 1.0, 1.0, 0.5), // quick pass
        doubleArrayOf(0.0, -0.5, 0.0, -1.0, 1.0, 0.5, 0.0), // medium pass
        doubleArrayOf(-1.0, -1.5, 1.0, 2.0, 1.5, -2.0, -0.5), // deep shot
        doubleArrayOf(0.0, 0.0, 0.5, 2.0, -0.5, 1.0, -1.0), // screen
        doubleArrayOf(0.0, 0.0, 0.5, -0.5, 2.0, -1.0, 1.5), // play action
        doubleArrayOf(0.0, 0.5, 1.0, -1.0, -1.0, 1.0, 0.0), // qb option
        doubleArrayOf(0.0, -0.5, 0.5, 0.5, 0.5, -1.0, 0.0), // trick (the trick itself adds its own edge)
    )

    fun edge(o: OffConcept, d: DefCall): Double = table[o.ordinal][d.ordinal]

}
