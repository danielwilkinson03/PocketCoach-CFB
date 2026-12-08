package com.pocketcoach.engine.sim

import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Side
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

/**
 * Film-room study: the opponent's calls the user's staff identified on film this week. When the opponent runs
 * one of them, the user's players recognize it a beat sooner: a small edge (smaller than a game plan point).
 */
data class FilmReads(val theirConcepts: Set<OffConcept> = emptySet(), val theirCalls: Set<DefCall> = emptySet()) {
    val isEmpty get() = theirConcepts.isEmpty() && theirCalls.isEmpty()

    companion object {
        val NONE = FilmReads()
        /** Edge per snap when the opponent's call was on the film you studied (game plan points are 0.3 to 0.6). */
        const val EDGE = 0.2
    }
}

/** Who plays in a blowout when the user takes over from the automatic rule (see [GameTeam.subs]). */
enum class SubMode(val label: String) {
    /** The staff decides: starters rest in a blowout and come back if it tightens up. */
    AUTO("Coaches decide"),
    /** The backups play now, whatever the score. */
    BACKUPS("Backups in"),
    /** The starters stay in, whatever the score. */
    STARTERS("Starters in"),
}

/**
 * How a computer head coach calls a game: his 4th-down [boldness] (null = the school's old built-in style), how often
 * he runs trick plays and fakes, and whether he keeps scoring in a blowout. Set from his personality and any feud.
 */
class CoachStyle(val boldness: Double? = null, val trickiness: Double = 1.0, val noMercy: Boolean = false) {
    companion object { val DEFAULT = CoachStyle() }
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
    /** The computer head coach's habits (ignored for the user's own calls). */
    val style: CoachStyle = CoachStyle.DEFAULT,
    /** What the players studied in the film room this week (see [FilmReads]). */
    val film: FilmReads = FilmReads.NONE,
) {
    private val byId = players.associateBy { it.id }

    /** How the staff calls each side when the user isn't calling it. Can change at halftime. */
    var offStyle: OffStyle = OffStyle.BALANCED
    var defStyle: DefStyle = DefStyle.BALANCED

    /** Halftime speech lift for the offense and defense right now (fades in the 4th quarter, gone in overtime). */
    var liftOff: Double = 0.0
    var liftDef: Double = 0.0
    /** The one thing a "fix one thing" speech worked on, and how much it helps right now. */
    var fix: FixTarget? = null
    var fixLift: Double = 0.0

    /** The 4th quarter: speeches wear off by half. Overtime: gone. */
    fun fadeHalftime(to: Double) {
        liftOff *= to; liftDef *= to; fixLift *= to
    }

    /** Edge from the halftime fix for this play: [offense] is true when this team has the ball. */
    fun fixEdge(offense: Boolean, isPass: Boolean, blitz: Boolean): Double {
        val f = fix ?: return 0.0
        return when (f) {
            FixTarget.RUN_GAME -> if (offense && !isPass) fixLift else 0.0
            FixTarget.PROTECTION -> if (offense && isPass) fixLift * (if (blitz) 1.0 else 0.4) else 0.0
            FixTarget.RUN_DEFENSE -> if (!offense && !isPass) fixLift else 0.0
            FixTarget.PASS_DEFENSE -> if (!offense && isPass) fixLift else 0.0
            FixTarget.BALL_SECURITY -> 0.0
        }
    }

    /** Fumble odds multiplier: a "hold onto the ball" talk cuts fumbles. */
    val fumbleMult: Double get() = if (fix == FixTarget.BALL_SECURITY) 1.0 - fixLift else 1.0

    private class Start(val plan: Set<GamePlanPoint>, val off: OffStyle, val def: DefStyle, val liftOff: Double, val liftDef: Double, val fix: FixTarget?, val fixLift: Double)
    private var start = Start(gamePlan, offStyle, defStyle, 0.0, 0.0, null, 0.0)
    private fun snapshotStart() { start = Start(gamePlan, offStyle, defStyle, liftOff, liftDef, fix, fixLift) }

    /** Starters are resting (a blowout, the automatic rule): the next men up on the depth chart play instead. Kickers stay. */
    var resting: Boolean = false

    /**
     * Players hurt during this game and not (yet) back in: they sit until the trainers clear them. See
     * [GameSim.injuries].
     */
    val sidelined: MutableSet<Int> = mutableSetOf()

    /** Who was already sidelined when this copy was made (a what-if game starts with the same players out). */
    private val sidelinedAtStart: MutableSet<Int> = mutableSetOf()

    /** Multiplier on this team's chance of injuries in a game (the weight room). */
    var injuryFactor: Double = 1.0

    /** The depth chart for this game only: in-game changes go here, never into the weekly depth chart. */
    private val gameDepth: MutableMap<Position, List<Int>> = depth.toMutableMap()

    /** The user's own call on who plays, per side of the ball (offense, defense). Missing means [SubMode.AUTO]. */
    private val subModes: MutableMap<Side, SubMode> = mutableMapOf()

    fun subs(side: Side): SubMode = subModes[side] ?: SubMode.AUTO

    fun setSubs(side: Side, mode: SubMode) {
        if (mode == SubMode.AUTO) subModes.remove(side) else subModes[side] = mode
    }

    /** Are this side's starters out right now (the user's call, or else the automatic blowout rule)? */
    fun restingNow(side: Side): Boolean = when (subs(side)) {
        SubMode.BACKUPS -> side != Side.SPECIAL
        SubMode.STARTERS -> false
        SubMode.AUTO -> resting && side != Side.SPECIAL
    }

    /** Move [playerId] to spot [to] (0 = starter) at [pos] for the rest of this game. */
    fun moveInDepth(pos: Position, playerId: Int, to: Int) {
        val ids = depthOrder(pos).map { it.id }.toMutableList()
        if (!ids.remove(playerId)) return
        ids.add(to.coerceIn(0, ids.size), playerId)
        gameDepth[pos] = ids
    }

    /** Replace this game's order at [pos] (unknown ids are ignored; anyone left out follows in roster order). */
    fun setDepth(pos: Position, ids: List<Int>) {
        gameDepth[pos] = ids.filter { it in byId }
    }

    /** Start the game over from the weekly depth chart with no subs (a replay builds the game again from the same teams). */
    fun resetForNewGame() {
        resting = false
        gamePlan = start.plan; offStyle = start.off; defStyle = start.def
        liftOff = start.liftOff; liftDef = start.liftDef; fix = start.fix; fixLift = start.fixLift
        gameDepth.clear(); gameDepth.putAll(depth)
        subModes.clear()
        sidelined.clear(); sidelined.addAll(sidelinedAtStart)
    }

    /**
     * The same team as a separate object, for a what-if game (the call grader): a game changes its teams'
     * [resting], depth, subs, [gamePlan] and [chemistry], so a what-if must never share them with the live game.
     */
    fun copyForSim(film: FilmReads = this.film): GameTeam =
        GameTeam(info, players, gameDepth.toMap(), offenseCoach, defenseCoach, defTendencies, offTendencies, gamePlan, chemistry, style, film).also {
            it.resting = resting
            it.subModes.putAll(subModes)
            it.sidelinedAtStart.addAll(sidelined)
            it.sidelined.addAll(sidelined)
            it.injuryFactor = injuryFactor
            it.offStyle = offStyle; it.defStyle = defStyle
            it.liftOff = liftOff; it.liftDef = liftDef; it.fix = fix; it.fixLift = fixLift
            it.snapshotStart()
        }

    /** Everyone at [pos] in this game's order: the depth chart first, then anyone it leaves out. */
    fun depthOrder(pos: Position): List<Player> {
        val listed = gameDepth[pos] ?: emptyList()
        return listed.mapNotNull { byId[it] } + players.filter { it.position == pos && it.id !in listed }
    }

    /** The starters on this game's depth chart, as listed: healthy players in order, ignoring any resting. */
    fun listedStarters(pos: Position, n: Int): List<Player> = pick(pos, n, false)

    fun starters(pos: Position, n: Int): List<Player> = pick(pos, n, restingNow(pos.side))

    private fun pick(pos: Position, n: Int, rest: Boolean): List<Player> {
        val ordered = depthOrder(pos)
        val healthy = ordered.filter { !it.injured && it.id !in sidelined && !it.suspended && !it.academicHold }
        val pick = if (rest && pos != Position.K && pos != Position.P && healthy.size > n) {
            (healthy.drop(n) + healthy.take(n).reversed()).take(n)
        } else healthy.take(n)
        // Pad with anyone (hurt today, then injured) so a lineup is always full.
        return if (pick.size >= n) pick else pick + ordered.filter { it !in pick }.sortedBy { it.injured }.take(n - pick.size)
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
