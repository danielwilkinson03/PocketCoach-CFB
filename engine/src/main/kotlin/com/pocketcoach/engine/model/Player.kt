@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.pocketcoach.engine.model

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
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
    P("P", PositionGroup.ST, Side.SPECIAL);

    /** The label with "a" or "an" as it is said out loud: "an OL", "an LB", "a QB". */
    val withArticle: String get() = (if (label.first() in "AEFHILMNORSX") "an " else "a ") + label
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

/** Position-change fields are left out of the save when unused, to keep saves small. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
/**
 * Fields at their usual value (full energy, healthy, no suspension...) are left out of the save file, which keeps
 * the thousands of recruits and prospects in a save small; they read back as the same defaults.
 */
data class Player(
    val id: Int,
    val firstName: String,
    val lastName: String,
    val position: Position,
    val year: ClassYear,
    /** Unused since the NCAA's 2026 five-in-five rule ended redshirts; kept so old saves load. */
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val redshirted: Boolean = false,
    val homeState: String,
    val ratings: Ratings,
    val potential: Int,
    val devTrait: DevTrait,
    /** 0..100, game-day energy. */
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val energy: Int = 100,
    /** Weeks left injured; 0 = healthy. */
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val injuryWeeks: Int = 0,
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val morale: Morale = Morale.NEUTRAL,
    /** Hidden until revealed in a season review. */
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val devTraitRevealed: Boolean = false,
    /** Weeks in a row this player has started (feeds group chemistry). */
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val startStreak: Int = 0,
    /** Inches and pounds (0 = unknown) and jersey number. */
    val height: Int = 0,
    val weight: Int = 0,
    val jersey: Int = 0,
    /** Technique points still to learn after an offseason position change (0 = knows his position). Save v46+. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val learning: Int = 0,
    /** The position he played before his latest position change, if any. Save v46+. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val movedFrom: Position? = null,
    /** A rare two-way player also plays this position on the other side of the ball. Save v46+. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val twoWay: Position? = null,
    /** Games left to sit out for a suspension (team, conference or NCAA). [Discipline.INDEFINITE] = until further notice. Save v25+. */
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val suspendedGames: Int = 0,
    /** Academically ineligible right now (grades). Save v25+. */
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val academicHold: Boolean = false,
    /** Cumulative GPA x100 (e.g. 285 = 2.85); 0 = not set yet (filled in on first use). Save v25+. */
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val gpa: Int = 0,
    /** A senior playing his fifth and last season (NCAA five-in-five rule, see [Eligibility]). */
    @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.NEVER)
    val fifthYear: Boolean = false,
    /** What the injury is (null with [injuryWeeks] > 0 = an injury from before injury types existed). */
    // Left out of the save while at the default: every roster in the country carries these fields.
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val injuryType: InjuryType? = null,
    /** Concussions this season: each one takes longer to clear. Reset every offseason. */
    // Left out of the save while at the default: every roster in the country carries these fields.
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val concussions: Int = 0,
    /** Played through a minor knock last game: listed probable this week. */
    // Left out of the save while at the default: every roster in the country carries these fields.
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val knock: Boolean = false,
) {
    val name: String get() = "$firstName $lastName"
    val shortName: String get() = "${firstName.first()}. $lastName"
    val overall: Int get() = Overall.of(position, ratings)
    /** How good he is at [pos] (his own position, or a two-way player's second one). */
    fun overallAt(pos: Position): Int = if (pos == position) overall else Overall.of(pos, ratings)
    /** Does he play [pos] (his position, or his second position as a two-way player)? */
    fun plays(pos: Position): Boolean = position == pos || twoWay == pos
    val injured: Boolean get() = injuryWeeks > 0
    val suspended: Boolean get() = suspendedGames > 0
    /** Can play this week: healthy, not suspended and academically eligible. */
    val available: Boolean get() = !injured && !suspended && !academicHold
    /** Why he can't play, or null when he can ("Injured, 2 wk", "Suspended, 1 game", "Academically ineligible"). */
    val outReason: String?
        get() = when {
            injured -> "Injured, $injuryWeeks wk"
            suspendedGames >= 99 -> "Suspended indefinitely"
            suspended -> "Suspended, $suspendedGames game${if (suspendedGames == 1) "" else "s"}"
            academicHold -> "Academically ineligible"
            else -> null
        }
    /** "SR", or "5th" for a senior in his fifth season. */
    val classLabel: String get() = if (fifthYear && year == ClassYear.SR) "5th" else year.label
}

/**
 * College eligibility under the NCAA's age-based model, adopted June 23, 2026: five seasons to play five. There are
 * no redshirts, no four-game limit and no medical hardship waivers any more; every season on a roster counts, played
 * or not. A player runs FR, SO, JR, SR, then a fifth season as a senior ([Player.fifthYear]).
 *
 * After his fourth season a senior chooses: the NFL Draft, a fifth season, or moving on (graduating). Starters
 * usually come back; deep backups often move on.
 */
object Eligibility {
    /** Seasons he can still play after this one. */
    fun seasonsLeftAfter(p: Player): Int = when (p.year) {
        ClassYear.FR -> 4; ClassYear.SO -> 3; ClassYear.JR -> 2; ClassYear.SR -> if (p.fifthYear) 0 else 1
    }

    /** This is his last college season. */
    fun finalSeason(p: Player) = seasonsLeftAfter(p) == 0

    /** A senior in his fourth season, with a fifth still to use. */
    fun fourthYearSenior(p: Player) = p.year == ClassYear.SR && !p.fifthYear

    /** Old enough for the NFL Draft and still able to come back to school: a junior or a fourth-year senior. */
    fun draftChoice(p: Player) = p.year == ClassYear.JR || fourthYearSenior(p)

    /**
     * Chance a fourth-year senior who isn't turning pro comes back for his fifth season, by where he sits on the depth
     * chart: 0 = a starter, 1 = second string, 2 = deeper.
     */
    fun returnChance(depthTier: Int): Double = when (depthTier) { 0 -> 0.85; 1 -> 0.65; else -> 0.4 }

    /** Next season's class: up one year, or a senior's fifth season. */
    fun nextClass(p: Player): Player = when (p.year) {
        ClassYear.FR -> p.copy(year = ClassYear.SO)
        ClassYear.SO -> p.copy(year = ClassYear.JR)
        ClassYear.JR -> p.copy(year = ClassYear.SR)
        ClassYear.SR -> p.copy(fifthYear = true)
    }

    /** Fraction of the data pack's listed seniors who are already in their fifth season (the free data doesn't say). */
    const val PACK_FIFTH_YEAR_SHARE = 0.4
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
