package com.pocketcoach.engine.model

import kotlinx.serialization.Serializable

/**
 * Kinds of football injuries, with how long each usually keeps a player out (in weeks, which are games in season).
 * Ranges follow typical return-to-play times in college football. [SEASON] weeks means out for the rest of the
 * season. [canPlayHurt]: in the last week or two of recovery the player can be listed questionable or doubtful and
 * play at less than full speed (a sprain or strain), unlike a fracture, a tear or a concussion.
 *
 * New entries go at the end: saves store the name.
 */
@Serializable
enum class InjuryType(
    val label: String,
    val minWeeks: Int,
    val maxWeeks: Int,
    val canPlayHurt: Boolean,
    /** How often it happens in games and in practice, relative to the other kinds. */
    val gameWeight: Double,
    val practiceWeight: Double,
) {
    SHAKEN_UP("Shaken up", 0, 0, true, 30.0, 0.0),
    STINGER("Stinger", 0, 0, true, 10.0, 1.0),
    CRAMPS("Cramps", 0, 0, true, 10.0, 0.0),
    BRUISE("Bruise", 0, 1, true, 18.0, 3.0),
    CONCUSSION("Concussion", 1, 3, false, 13.0, 1.5),
    ANKLE_SPRAIN("Ankle sprain", 1, 3, true, 12.0, 5.0),
    HIGH_ANKLE_SPRAIN("High ankle sprain", 3, 6, true, 5.0, 1.0),
    HAMSTRING("Hamstring strain", 1, 4, true, 7.0, 7.0),
    GROIN("Groin strain", 1, 3, true, 3.0, 3.0),
    KNEE_MCL("Knee sprain (MCL)", 2, 6, true, 7.0, 2.0),
    MENISCUS("Torn meniscus", 3, 6, false, 2.0, 1.0),
    ACL("Torn ACL", 40, 40, false, 1.5, 0.6),
    ACHILLES("Torn Achilles", 40, 40, false, 0.5, 0.6),
    SHOULDER("Shoulder sprain", 1, 4, true, 7.0, 2.0),
    COLLARBONE("Broken collarbone", 6, 10, false, 1.2, 0.0),
    BROKEN_HAND("Broken hand", 2, 5, false, 2.5, 1.0),
    WRIST("Wrist sprain", 1, 2, true, 3.0, 1.0),
    RIBS("Rib injury", 1, 3, true, 4.0, 0.0),
    TURF_TOE("Turf toe", 1, 4, true, 3.0, 1.0),
    BACK("Back spasms", 1, 2, true, 2.0, 3.0),
    BROKEN_FOOT("Broken foot", 6, 10, false, 1.2, 0.8),
    ;

    val seasonEnding get() = minWeeks >= SEASON

    companion object {
        /** Weeks out that stand for "the rest of the season" (healed by next season). */
        const val SEASON = 40 // same number as the season-ending entries above
    }
}

/**
 * The weekly availability report's labels. Since 2025 every FBS conference and the College Football Playoff
 * publish one before each game with these same tags.
 */
enum class InjuryStatus(val label: String, val short: String) {
    AVAILABLE("Available", ""),
    PROBABLE("Probable", "P"),
    QUESTIONABLE("Questionable", "Q"),
    DOUBTFUL("Doubtful", "D"),
    OUT("Out", "OUT"),
}

/** The user's (or the staff's) call on a questionable or doubtful player for this week's game. */
@Serializable
enum class InjuryCall(val label: String) {
    /** The medical staff makes a game-time decision. */
    TRAINERS("Trainers decide"),
    PLAY("Play him"),
    SIT("Sit him"),
}

/**
 * This player's line on the availability report. A sprain or strain with one week left is questionable (a
 * game-time decision), with two weeks left doubtful. A concussion, a fracture or a tear is out until healed.
 */
val Player.injuryStatus: InjuryStatus
    get() = when {
        !injured -> if (knock) InjuryStatus.PROBABLE else InjuryStatus.AVAILABLE
        injuryType?.canPlayHurt == true && injuryWeeks == 1 -> InjuryStatus.QUESTIONABLE
        injuryType?.canPlayHurt == true && injuryWeeks == 2 -> InjuryStatus.DOUBTFUL
        else -> InjuryStatus.OUT
    }
