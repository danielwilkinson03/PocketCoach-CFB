package com.pocketcoach.engine.sim

import kotlin.math.abs
import kotlin.random.Random

/** What kind of step a [PlayRecord] was. Only [SCRIMMAGE] plays have dots to replay. */
enum class PlayKind { SCRIMMAGE, KICKOFF, PUNT, FIELD_GOAL, PAT, PENALTY, TIMEOUT, PERIOD }

/**
 * One line of the play-by-play: the situation before the snap, what happened, and (for scrimmage plays)
 * the dots exactly as they moved, so any play can be watched again.
 */
class PlayRecord(
    val index: Int,
    /** "Q1".."Q4" or "OT1".. */
    val period: String,
    /** Game clock before the snap (seconds left in the quarter). */
    val clock: Int,
    val offense: TeamSide,
    val down: Int,
    val distance: Int,
    /** Yards from the offense's own goal line before the snap. */
    val ballOn: Int,
    /** "2nd & 7 at ORE 35" (empty for kicks and breaks). */
    val situation: String,
    val text: String,
    val kind: PlayKind,
    val type: PlayType?,
    val yards: Int,
    val events: Set<GameEvent>,
    /** Index into [GameSim.drives], or -1. */
    val drive: Int,
    val anim: PlayAnim?,
    val userInvolved: Boolean,
    /** Score margin (offense minus defense) before the snap. */
    val marginBefore: Int,
    val quarterNumber: Int,
    val overtime: Int,
    /** Who ran or caught the ball, who threw it, and the defender who made the sack or interception (film grades, box scores). */
    val carrierId: Int? = null,
    val passerId: Int? = null,
    val defenderId: Int? = null,
) {
    /** How much of a highlight this play is. 0 = routine. */
    val highlightScore: Int get() = if (anim == null) 0 else potentialScore

    /** Highlight value of the play itself, whether or not its dots were recorded. */
    val potentialScore: Int get() {
        if (kind != PlayKind.SCRIMMAGE) return 0
        var s = 0
        val turnover = type == PlayType.INTERCEPTION || type == PlayType.FUMBLE_LOST
        if (GameEvent.TOUCHDOWN in events) s += if (turnover) 75 else 40 + abs(yards)
        if (turnover) s += 40
        if (yards >= 20 && !turnover) s += yards
        else if (yards in 12..19 && !turnover) s += yards / 2
        if (GameEvent.SACK in events) s += 16
        if (GameEvent.BIG_HIT in events) s += 10
        if (s > 0) {
            if (overtime > 0) s += 25
            else if (quarterNumber >= 4 && abs(marginBefore) <= 8) s += 15 + (if (clock <= 120) 10 else 0)
            // A 4th-down conversion or a goal-line stand matters more.
            if (down == 4) s += 10
        }
        return s
    }

    val canReplay get() = anim != null
}

/** One possession, for the drive chart. */
class DriveRecord(
    val index: Int,
    val team: TeamSide,
    val startPeriod: String,
    val startClock: Int,
    /** Yards from the team's own goal line. */
    val startBallOn: Int,
    internal val startElapsed: Int,
) {
    var plays = 0; internal set
    var endBallOn = startBallOn; internal set
    var result = ""; internal set
    internal var endElapsed = startElapsed
    val open get() = result.isEmpty()
    val yards get() = endBallOn - startBallOn
    /** Game seconds the drive took (0 in overtime). */
    val seconds get() = (endElapsed - startElapsed).coerceAtLeast(0)
    val scored get() = result == "Touchdown" || result == "Field goal"
}

/** A [Random] whose dice can be swapped, so each play's movement gets its own fixed stream. */
internal class SwappableRandom(var inner: Random) : Random() {
    override fun nextBits(bitCount: Int): Int = inner.nextBits(bitCount)
}
