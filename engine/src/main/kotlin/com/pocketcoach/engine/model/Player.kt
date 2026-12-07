package com.pocketcoach.engine.model

import kotlinx.serialization.Serializable

/** Position on the depth chart. */
@Serializable
enum class Position(val label: String, val group: PositionGroup, val side: Side) {
    QB("QB", PositionGroup.QB, Side.OFFENSE),
    RB("RB", PositionGroup.RB, Side.OFFENSE),
    WR("WR", PositionGroup.WR, Side.OFFENSE),
    TE("TE", PositionGroup.TE, Side.OFFENSE),
    OL("OL", PositionGroup.OL, Side.OFFENSE),
    DL("DL", PositionGroup.DL, Side.DEFENSE),
    LB("LB", PositionGroup.LB, Side.DEFENSE),
    CB("CB", PositionGroup.DB, Side.DEFENSE),
    S("S", PositionGroup.DB, Side.DEFENSE),
    K("K", PositionGroup.ST, Side.SPECIAL),
    P("P", PositionGroup.ST, Side.SPECIAL),
}

@Serializable
enum class Side { OFFENSE, DEFENSE, SPECIAL }

/** Practice groups from the weekly practice design. */
@Serializable
enum class PositionGroup(val label: String) {
    QB("QB"), RB("RB"), WR("WR"), TE("TE"), OL("OL"), DL("DL"), LB("LB"), DB("DB"), ST("Special teams")
}

@Serializable
enum class ClassYear(val label: String) { FR("FR"), SO("SO"), JR("JR"), SR("SR") }

@Serializable
enum class DevTrait { NORMAL, FAST, LATE_BLOOMER, ELITE }

@Serializable
enum class Morale { HAPPY, NEUTRAL, UPSET }

/** Every rating runs 1..99. Position skills that don't apply to a position stay low and unused. */
@Serializable
data class Ratings(
    val speed: Int,
    val acceleration: Int,
    val strength: Int,
    val agility: Int,
    val stamina: Int,
    val injury: Int,
    val awareness: Int,
    // QB
    val throwPower: Int = 30,
    val shortAccuracy: Int = 30,
    val deepAccuracy: Int = 30,
    val decisions: Int = 30,
    // ball carriers / receivers
    val carrying: Int = 30,
    val vision: Int = 30,
    val elusiveness: Int = 30,
    val catching: Int = 30,
    val routeRunning: Int = 30,
    val release: Int = 30,
    val blocking: Int = 30,
    // OL
    val runBlock: Int = 30,
    val passBlock: Int = 30,
    // front seven
    val blockShedding: Int = 30,
    val tackling: Int = 30,
    val passRush: Int = 30,
    val runStop: Int = 30,
    // coverage
    val manCoverage: Int = 30,
    val zoneCoverage: Int = 30,
    val ballSkills: Int = 30,
    // kickers
    val kickPower: Int = 30,
    val kickAccuracy: Int = 30,
)

@Serializable
data class Player(
    val id: Int,
    val firstName: String,
    val lastName: String,
    val position: Position,
    val year: ClassYear,
    val redshirted: Boolean = false,
    val homeState: String,
    val ratings: Ratings,
    val potential: Int,
    val devTrait: DevTrait,
    /** 0..100, game-day energy. */
    val energy: Int = 100,
    /** Weeks left injured; 0 = healthy. */
    val injuryWeeks: Int = 0,
    val morale: Morale = Morale.NEUTRAL,
    /** Hidden until revealed in a season review. */
    val devTraitRevealed: Boolean = false,
    /** Weeks in a row this player has started (feeds group chemistry). */
    val startStreak: Int = 0,
    /** Inches and pounds (0 = unknown) and jersey number. */
    val height: Int = 0,
    val weight: Int = 0,
    val jersey: Int = 0,
    /** Technique points still to learn after an offseason position change (0 = knows his position). Save v20+. */
    val learning: Int = 0,
    /** The position he played before his latest position change, if any. Save v20+. */
    val movedFrom: Position? = null,
    /** A rare two-way player also plays this position on the other side of the ball. Save v20+. */
    val twoWay: Position? = null,
) {
    val name: String get() = "$firstName $lastName"
    val shortName: String get() = "${firstName.first()}. $lastName"
    val overall: Int get() = Overall.of(position, ratings)
    /** How good he is at [pos] (his own position, or a two-way player's second one). */
    fun overallAt(pos: Position): Int = if (pos == position) overall else Overall.of(pos, ratings)
    /** Does he play [pos] (his position, or his second position as a two-way player)? */
    fun plays(pos: Position): Boolean = position == pos || twoWay == pos
    val injured: Boolean get() = injuryWeeks > 0
}

object Overall {
    fun of(pos: Position, r: Ratings): Int {
        val v: Double = when (pos) {
            Position.QB -> 0.25 * r.shortAccuracy + 0.2 * r.deepAccuracy + 0.2 * r.decisions + 0.15 * r.throwPower + 0.1 * r.awareness + 0.1 * r.speed
            Position.RB -> 0.2 * r.speed + 0.15 * r.acceleration + 0.15 * r.carrying + 0.15 * r.vision + 0.15 * r.elusiveness + 0.1 * r.strength + 0.1 * r.catching
            Position.WR -> 0.25 * r.catching + 0.2 * r.routeRunning + 0.25 * r.speed + 0.1 * r.release + 0.1 * r.acceleration + 0.1 * r.agility
            Position.TE -> 0.2 * r.catching + 0.15 * r.routeRunning + 0.25 * r.blocking + 0.15 * r.strength + 0.15 * r.speed + 0.1 * r.awareness
            Position.OL -> 0.35 * r.runBlock + 0.35 * r.passBlock + 0.2 * r.strength + 0.1 * r.awareness
            Position.DL -> 0.25 * r.passRush + 0.25 * r.runStop + 0.2 * r.blockShedding + 0.2 * r.strength + 0.1 * r.tackling
            Position.LB -> 0.2 * r.tackling + 0.2 * r.runStop + 0.15 * r.zoneCoverage + 0.15 * r.blockShedding + 0.15 * r.speed + 0.15 * r.awareness
            Position.CB -> 0.25 * r.manCoverage + 0.2 * r.zoneCoverage + 0.25 * r.speed + 0.1 * r.ballSkills + 0.1 * r.agility + 0.1 * r.tackling
            Position.S -> 0.25 * r.zoneCoverage + 0.15 * r.manCoverage + 0.2 * r.tackling + 0.15 * r.speed + 0.15 * r.awareness + 0.1 * r.ballSkills
            Position.K, Position.P -> 0.55 * r.kickPower + 0.45 * r.kickAccuracy
        }
        return v.toInt().coerceIn(1, 99)
    }
}
