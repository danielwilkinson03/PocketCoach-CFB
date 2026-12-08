package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.DevTrait
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.PositionGroup
import com.pocketcoach.engine.model.personality
import kotlin.random.Random

/**
 * In-season player development, the same rules for every team in the country.
 *
 * Real college players do most of their growing in the offseason (winter strength program, spring ball, fall camp).
 * During the season practice time goes to game prep, so growth is small: about +1 to +2 overall for a typical
 * player, more for freshmen and fast developers, less for seniors. Each game week every healthy player gets one
 * roll; a hit adds about 1 overall, never past his potential.
 *
 * Computer teams practice the staff default every week. Your practice plan scales that up or down: a heavier
 * week or a focus on a group gives a modest edge (at most 40% faster), resting a player leaves only game reps.
 */
object Development {
    /** Chance per game week that a typical (normal trait, sophomore-ish) player gains a point with staff practice. */
    const val BASE_WEEKLY = 0.11

    /** Extra growth for groups that match a specific practice focus. Fundamentals spreads reps evenly. */
    const val FOCUS_MULT = 1.25

    /** The most a practice plan can speed growth up, compared with the staff default. */
    const val MAX_PRACTICE_FACTOR = 1.4

    /** Growth that comes from game reps alone (a rested player, or an all-rest week). */
    const val GAME_REPS_FACTOR = 0.4

    /** Development points in the staff default week (Normal, Hard, Normal, Light). */
    val STAFF_POINTS: Double = WeekPrep.defaultPractice().values.first().sumOf { it.dev }.toDouble()

    fun yearFactor(y: ClassYear): Double = when (y) {
        ClassYear.FR -> 1.3; ClassYear.SO -> 1.1; ClassYear.JR -> 0.9; ClassYear.SR -> 0.7
    }

    fun traitFactor(t: DevTrait): Double = when (t) {
        DevTrait.NORMAL -> 1.0; DevTrait.FAST -> 1.4; DevTrait.ELITE -> 1.8; DevTrait.LATE_BLOOMER -> 0.8
    }

    /** How a week's practice plan for one group compares with the staff default (1.0). */
    fun practiceFactor(days: List<Intensity>, focused: Boolean, rested: Boolean): Double {
        if (rested) return GAME_REPS_FACTOR
        val points = days.sumOf { it.dev } * (if (focused) FOCUS_MULT else 1.0)
        return (GAME_REPS_FACTOR + (1 - GAME_REPS_FACTOR) * points / STAFF_POINTS).coerceAtMost(MAX_PRACTICE_FACTOR)
    }

    fun focusCovers(focus: Focus, g: PositionGroup): Boolean = focus != Focus.FUNDAMENTALS && g in focus.groups

    /** This week's chance that [p] gains a point. */
    /**
     * [personal]: your own players' personalities speed up or slow down their practice growth. Computer teams get the
     * staff-default week for the whole roster (their personalities average out), so the country's balance is untouched.
     */
    fun weeklyChance(p: Player, practice: Double, facility: Double = 1.0, personal: Boolean = true): Double =
        if (p.potential <= p.overall) 0.0
        else BASE_WEEKLY * yearFactor(p.year) * traitFactor(p.devTrait) * (if (personal) p.personality.growth else 1.0) * practice * facility

    /** One game week of growth for [p]. */
    fun growWeek(p: Player, practice: Double, facility: Double, rng: Random, personal: Boolean = true): Player =
        if (rng.nextDouble() < weeklyChance(p, practice, facility, personal)) p.copy(ratings = SeasonEngine.boost(p.ratings, p.position, 1)) else p

    /**
     * A computer team's roster after [weeks] game weeks of staff-default practice. Deterministic for the same
     * [seed], and week N+1 always includes week N's growth, so a team's players only ever get better as the year goes on.
     */
    fun growComputerRoster(players: List<Player>, seed: Long, weeks: Int): List<Player> {
        if (weeks <= 0) return players
        return players.map { p ->
            val rng = Random(seed * 31 + p.id * 7_919L + p.lastName.hashCode())
            var cur = p
            repeat(weeks) { cur = growWeek(cur, 1.0, 1.0, rng, personal = false) }
            cur
        }
    }

    /**
     * Game weeks a team has practiced for so far this season (its games up to and including this week), plus the
     * extra bowl practices every postseason team gets once its bowl or playoff game is on the calendar.
     */
    fun weeksFor(c: Career, teamId: String): Int =
        c.schedule.count { it.involves(teamId) && it.week <= c.week } + bowlWeeks(c, teamId, c.week)

    /** Every week a team practiced this season, bowl practices included (for the January draft board). */
    fun seasonWeeks(c: Career, teamId: String): Int =
        c.schedule.count { it.involves(teamId) } + bowlWeeks(c, teamId, Int.MAX_VALUE)

    /** Bowl practices (up to 15 extra practices in December) count as this many weeks of growth. */
    const val BOWL_PRACTICE_WEEKS = 2

    private fun bowlWeeks(c: Career, teamId: String, upTo: Int): Int =
        if (c.schedule.any { it.involves(teamId) && it.label.isNotEmpty() && it.week >= c.firstPostseasonWeek && it.week <= upTo }) BOWL_PRACTICE_WEEKS else 0
}
