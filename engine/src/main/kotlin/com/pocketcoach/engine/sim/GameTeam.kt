package com.pocketcoach.engine.sim

import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.TeamInfo

/** Game-plan points the player can prepare during the week (see weekly design). */
enum class GamePlanPoint(val label: String) {
    BEAT_THE_BLITZ("Beat their blitz (quick game and screens)"),
    ATTACK_SHADING_CORNER("Attack the corner who shades inside"),
    PLAY_ACTION_SHOTS("Play action shots over the top"),
    POUND_THE_RUN("Pound the run at their weak front"),
    STOP_THE_I_FORM_RUN("Load up against I-formation runs"),
    SIT_ON_SHOTGUN_PASSES("Sit on shotgun passes"),
    BRACKET_DEEP_SHOTS("Keep a lid on deep shots"),
    SNIFF_OUT_SCREENS("Sniff out screens"),
}

/** One team as it takes the field for a single game. */
class GameTeam(
    val info: TeamInfo,
    val players: List<Player>,
    private val depth: Map<Position, List<Int>>,
    /** Play-calling / scheme skill of the coordinators, 1..99. */
    val offenseCoach: Int,
    val defenseCoach: Int,
    val defTendencies: Set<DefTendency>,
    val offTendencies: Set<OffTendency>,
    /** Can change at halftime (adjustments). */
    var gamePlan: Set<GamePlanPoint> = emptySet(),
    /** -1 low, 0 OK, 1 high team chemistry (a fired-up opponent plays at +1). */
    var chemistry: Int = 0,
) {
    private val byId = players.associateBy { it.id }

    /** Starters are resting (a blowout): the next men up on the depth chart play instead. Kickers stay. */
    var resting: Boolean = false

    /**
     * The same team as a separate object, for a what-if game (the call grader): a game changes its teams'
     * [resting], [gamePlan] and [chemistry], so a what-if must never share them with the live game.
     */
    fun copyForSim(): GameTeam =
        GameTeam(info, players, depth, offenseCoach, defenseCoach, defTendencies, offTendencies, gamePlan, chemistry).also { it.resting = resting }

    fun starters(pos: Position, n: Int): List<Player> {
        val ordered = (depth[pos] ?: emptyList()).mapNotNull { byId[it] } +
            players.filter { it.position == pos && it.id !in (depth[pos] ?: emptyList()) }
        val healthy = ordered.filter { !it.injured }
        val pick = if (resting && pos != Position.K && pos != Position.P && healthy.size > n) {
            (healthy.drop(n) + healthy.take(n).reversed()).take(n)
        } else healthy.take(n)
        // Pad with anyone (injured or out of position) so a lineup is always full.
        return if (pick.size >= n) pick else pick + ordered.filter { it !in pick }.take(n - pick.size)
    }

    fun starter(pos: Position): Player = starters(pos, 1).firstOrNull()
        ?: players.first { it.position.side == pos.side }

    val qb get() = starter(Position.QB)
    val rb get() = starter(Position.RB)
    val wrs get() = starters(Position.WR, 3)
    val tes get() = starters(Position.TE, 2)
    val ol get() = starters(Position.OL, 5)
    val dl get() = starters(Position.DL, 4)
    val lbs get() = starters(Position.LB, 3)
    val cbs get() = starters(Position.CB, 3)
    val safeties get() = starters(Position.S, 2)
    val kicker get() = starter(Position.K)
    val punter get() = starter(Position.P)

    val offenseRating: Int
        get() = ((qb.overall * 3 + rb.overall + wrs.sumOf { it.overall } + tes.first().overall + ol.sumOf { it.overall }) / 13.0).toInt()
    val defenseRating: Int
        get() = ((dl.sumOf { it.overall } + lbs.sumOf { it.overall } + cbs.take(2).sumOf { it.overall } + safeties.sumOf { it.overall }) / 11.0).toInt()
}
