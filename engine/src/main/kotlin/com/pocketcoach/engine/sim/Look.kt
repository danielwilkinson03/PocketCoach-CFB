package com.pocketcoach.engine.sim

import kotlinx.serialization.Serializable

/** Individual defender habits the offense can spot and attack. */
@Serializable
enum class DefTendency(val scoutLine: String) {
    LEFT_CB_SHADES_INSIDE("Their left corner shades inside: attack him outside."),
    RIGHT_CB_SHADES_INSIDE("Their right corner shades inside: attack him outside."),
    SAFETY_BITES_RUN("Their safety bites hard on run fakes: play action can beat him deep."),
    BLITZ_HAPPY_ON_3RD("Their coordinator blitzes a lot on 3rd and long."),
    SOFT_VS_RUN("Their front is weak against the run."),
}

/** Offense habits the defense can spot. */
@Serializable
enum class OffTendency(val scoutLine: String) {
    RUNS_FROM_I_FORM("They almost always run out of the I-formation."),
    PASS_HEAVY_SHOTGUN("They throw most of the time from shotgun."),
    LOVES_DEEP_SHOTS("They take deep shots after a big gain."),
    SCREENS_VS_PRESSURE("They throw screens when they expect pressure."),
}

/** What the defense shows before the snap. May be a disguise. */
@Serializable
data class DefLook(
    val shownCall: DefCall,
    val deepSafeties: Int,
    val boxDefenders: Int,
    val cornersPress: Boolean,
    val linebackerWalkUp: Boolean,
    val safetyCreep: Boolean,
    val leftCbInside: Boolean,
    val rightCbInside: Boolean,
    /** A late, subtle hint at the real call when the look is a disguise. */
    val lateHint: String? = null,
) {
    /** Plain-English read of the look, like a coach in your ear. */
    fun describe(): List<String> = buildList {
        add(
            when (deepSafeties) {
                0 -> "No deep safety"
                1 -> "One deep safety"
                else -> "Two deep safeties"
            }
        )
        add("$boxDefenders in the box")
        if (cornersPress) add("Corners pressing") else add("Corners playing off")
        if (linebackerWalkUp) add("Linebacker walking up: blitz look")
        if (safetyCreep) add("Safety creeping down")
        if (leftCbInside) add("Left corner shading inside")
        if (rightCbInside) add("Right corner shading inside")
        lateHint?.let { add(it) }
    }

    companion object {
        fun of(call: DefCall, tendencies: Set<DefTendency>, lateHint: String? = null) = DefLook(
            shownCall = call,
            deepSafeties = when (call) {
                DefCall.TWO_DEEP, DefCall.PREVENT -> 2
                DefCall.BLITZ, DefCall.GOAL_LINE -> 0
                else -> 1
            },
            boxDefenders = when (call) {
                DefCall.RUN_STUFF, DefCall.GOAL_LINE -> 8
                DefCall.BLITZ -> 8
                DefCall.PREVENT -> 5
                DefCall.TWO_DEEP -> 6
                else -> 7
            },
            cornersPress = call == DefCall.MAN_PRESS || call == DefCall.BLITZ || call == DefCall.GOAL_LINE,
            linebackerWalkUp = call == DefCall.BLITZ,
            safetyCreep = call == DefCall.RUN_STUFF || call == DefCall.BLITZ,
            leftCbInside = DefTendency.LEFT_CB_SHADES_INSIDE in tendencies,
            rightCbInside = DefTendency.RIGHT_CB_SHADES_INSIDE in tendencies,
            lateHint = lateHint,
        )
    }
}
