package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.Role
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Coach reputation and school prestige, built like the real thing.
 *
 * Reputation (0-100) is what the country thinks of you right now. It is not a running total: each season gets a
 * grade (0-100) from the size of the job, how far you beat what the program should win, and what you won. Your
 * reputation then moves part of the way toward your recent resume (the last four seasons, newest counting most)
 * plus a little career legacy for titles. So a solid coach settles where their resume says they belong, gains slow
 * down near the top (only titles keep you in the 90s), and a bad year costs you.
 *
 * Prestige (5-99) is the program's national standing. Each offseason every school is graded by where it finished
 * nationally, and its prestige drifts toward that grade and its long-term brand. Blue bloods stay near the top
 * through a bad year, a rising program climbs a few points a year, and it takes years of winning to become elite.
 */
object Reputation {
    /** How many recent seasons make up the resume, newest first, and their weights. */
    private val RESUME_WEIGHTS = listOf(4, 3, 2, 1)

    /** Share of the gap to the resume closed each season, going up and going down. */
    private const val RISE = 0.40
    private const val FALL = 0.50

    /** Wins a program of this prestige is expected to get in a 12-game season. */
    fun expectedWins(prestige: Int): Double = (2.5 + prestige * 0.095).coerceIn(3.0, 11.5)

    /** Playoff games this team won this season. */
    fun playoffWins(c: Career, teamId: String): Int = c.schedule.count {
        it.played && it.involves(teamId) && it.winnerId() == teamId &&
            (it.label.startsWith("Playoff") || it.label == "National Championship")
    }

    /**
     * The season's grade for the user's coaching, 0-100. 50 is a solid year at a mid-sized program;
     * 100 takes a national title (or a run like it at a big school).
     */
    fun seasonGrade(c: Career, goalsMet: Int, goalsTotal: Int): Int {
        val us = c.userSeason
        val games = (us.wins + us.losses).coerceAtLeast(1)
        val prestige = us.prestige
        val stage = 15 + prestige * 0.35
        val overperform = ((us.wins - expectedWins(prestige) * games / 12.0) * 3.0).coerceIn(-18.0, 15.0)
        val record = us.wins.toDouble() / games * 25
        val inPlayoff = c.userTeamId in c.playoffSeeds
        var won = 0.0
        if (us.confChampion) won += 8
        if (inPlayoff) won += 8 + playoffWins(c, c.userTeamId) * 4
        if (c.champion == c.userTeamId) won += 14
        won += when (us.rank) { in 1..10 -> 5; in 11..25 -> 2; else -> 0 }
        val goals = (goalsMet * 2 - (goalsTotal - goalsMet) * 2).toDouble()
        val losing = if (us.wins < us.losses) -5 else 0
        var grade = stage + overperform + record + won + goals + losing
        // Coordinators get some of the credit (and some of the blame); the head coach's name is on the door.
        if (c.role != Role.HC) grade = 50 + (grade - 50) * 0.85 - 4
        // A perfect grade takes the title: without it, even a great year tops out a little lower.
        val cap = if (c.champion == c.userTeamId) 100 else 94
        return grade.roundToInt().coerceIn(0, cap)
    }

    /** Career legacy: national and conference titles keep a coach's name warm even after a down year. */
    fun legacy(c: Career): Int {
        val titles = c.history.count { it.finish == "National champion" }
        val confTitles = c.history.count { it.finish == "Conference champion" }
        return (titles * 4).coerceAtMost(12) + confTitles.coerceAtMost(4)
    }

    /** What the user's resume says their reputation should be. Old saves without grades lean on today's reputation. */
    fun resumeTarget(c: Career): Int {
        val grades = c.history.sortedByDescending { it.season }.mapNotNull { it.grade.takeIf { g -> g >= 0 } }
        var sum = 0.0
        var weight = 0.0
        grades.take(RESUME_WEIGHTS.size).forEachIndexed { i, g -> sum += g * RESUME_WEIGHTS[i]; weight += RESUME_WEIGHTS[i] }
        // A short resume is filled out by what people already thought of you.
        val missing = RESUME_WEIGHTS.drop(grades.size.coerceAtMost(RESUME_WEIGHTS.size)).sum()
        sum += c.reputation * missing
        weight += missing
        return (sum / weight + legacy(c)).roundToInt().coerceIn(0, 100)
    }

    /** End of season, after the year is in [Career.history] with its grade: move reputation toward the resume. */
    fun closeSeason(c: Career) {
        val target = resumeTarget(c)
        val gap = target - c.reputation
        val move = gap * (if (gap >= 0) RISE else FALL)
        c.reputation = (c.reputation + move).roundToInt().coerceIn(0, 100)
    }

    /**
     * A small in-season bump (press conferences, promises, a star's big day). Gains shrink near the top:
     * one good answer means a lot for an unknown coordinator and very little for a coach with rings.
     */
    fun nudge(c: Career, delta: Int) {
        if (delta == 0) return
        val change = if (delta > 0) {
            when {
                c.reputation >= 90 -> 0
                c.reputation >= 75 -> delta / 2
                c.reputation >= 50 -> (delta + 1) / 2
                else -> delta
            }
        } else delta
        c.reputation = (c.reputation + change).coerceIn(0, 100)
    }

    /**
     * Every school's season grade on the prestige scale. Schools are ordered by their national power score
     * (record, strength, schedule, titles) and each gets the prestige of the school at that spot today,
     * so the spread of prestige across the country stays the same while schools trade places.
     */
    fun programGrades(c: Career): Map<String, Int> {
        val order = SeasonEngine.powerScores(c).map { it.first.id }
        val ladder = c.teams.map { it.prestige }.sortedDescending()
        return order.mapIndexed { i, id ->
            val bonus = (if (c.champion == id) 6 else 0) + (if (id in c.playoffSeeds) 2 else 0)
            id to (ladder[i] + bonus).coerceAtMost(99)
        }.toMap()
    }

    /**
     * Offseason: every program's prestige drifts toward this season's grade and its long-term brand. The new
     * order is then laid back onto the real country's prestige ladder, so schools trade places but the nation
     * keeps its shape: a handful of blue bloods, a broad middle and a real bottom (averaging alone would squeeze
     * everyone toward the middle over a long career).
     */
    fun updatePrestige(c: Career, rng: Random) {
        val grades = programGrades(c)
        val drifted = c.teams.associate { t ->
            val info = c.info(t.id)
            val brand = if (info.brand > 0) info.brand else info.prestige
            val grade = grades[t.id] ?: t.prestige
            t.id to t.prestige * 0.80 + grade * 0.12 + brand * 0.08 + rng.nextDouble(-1.0, 1.0)
        }
        val ladder = c.teams.map { c.info(it.id).prestige }.sortedDescending()
        c.teams.sortedWith(compareByDescending<TeamSeason> { drifted[it.id]!! }.thenByDescending { it.prestige })
            .forEachIndexed { i, t ->
                // Halfway between the drifted value and the ladder spot keeps small moves small.
                t.prestige = ((drifted[t.id]!! + ladder[i]) / 2).roundToInt().coerceIn(5, 99)
            }
    }
}
