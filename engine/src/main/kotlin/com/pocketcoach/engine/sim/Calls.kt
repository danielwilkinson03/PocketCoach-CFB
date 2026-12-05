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
enum class Tempo(val label: String) { HURRY("Hurry-up"), NORMAL("Normal"), MILK("Milk clock") }

/** Offensive personnel groupings / formations the defense can read pre-snap. */
@Serializable
enum class Formation(val label: String) {
    SHOTGUN("Shotgun 3 WR"),
    SINGLEBACK("Singleback 2 TE"),
    I_FORM("I-formation"),
    EMPTY("Empty"),
    PISTOL("Pistol"),
}

data class OffenseCall(val concept: OffConcept, val aim: Aim? = null, val formation: Formation)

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
    )

    fun edge(o: OffConcept, d: DefCall): Double = table[o.ordinal][d.ordinal]

    /** Which formations the offense uses for each concept, most likely first. */
    fun formationsFor(c: OffConcept): List<Formation> = when (c) {
        OffConcept.INSIDE_RUN -> listOf(Formation.I_FORM, Formation.SINGLEBACK, Formation.PISTOL, Formation.SHOTGUN)
        OffConcept.OUTSIDE_RUN -> listOf(Formation.SINGLEBACK, Formation.PISTOL, Formation.I_FORM, Formation.SHOTGUN)
        OffConcept.QUICK_PASS -> listOf(Formation.SHOTGUN, Formation.EMPTY, Formation.PISTOL)
        OffConcept.MEDIUM_PASS -> listOf(Formation.SHOTGUN, Formation.SINGLEBACK, Formation.EMPTY)
        OffConcept.DEEP_SHOT -> listOf(Formation.SHOTGUN, Formation.SINGLEBACK, Formation.PISTOL)
        OffConcept.SCREEN -> listOf(Formation.SHOTGUN, Formation.PISTOL, Formation.EMPTY)
        OffConcept.PLAY_ACTION -> listOf(Formation.I_FORM, Formation.SINGLEBACK, Formation.PISTOL)
        OffConcept.QB_OPTION -> listOf(Formation.PISTOL, Formation.SHOTGUN)
    }
}
