package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.Personality
import com.pocketcoach.engine.model.personality

import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Morale
import com.pocketcoach.engine.model.Player
import kotlin.math.min
import kotlin.random.Random

/**
 * Veteran mentors for freshmen.
 *
 * Every freshman on your roster is paired with a junior or senior at his own position. The staff makes the pairs
 * (best available mentor first, at most [MAX_MENTEES] freshmen per veteran); you may swap a freshman to a
 * different veteran, and that is the only thing you ever do. The rest happens on its own:
 *
 * - In season, a freshman's weekly growth chance is multiplied by [weeklyFactor]: about 0.85x under a poor mentor,
 *   1.2x under a great one, 0.9x with nobody to learn from. An average mentor is about 1.0x, so the baseline
 *   (which computer teams use) stays where it was and this never runs away with the game.
 * - In the offseason, a freshman with a good mentor can add an extra point or two of overall ([offseasonExtra]),
 *   never past his potential.
 *
 * A good mentor is a strong, experienced, smart veteran in a good mood. Personalities (leadership, coachability)
 * plug in through [personalityFactor].
 */
object Mentoring {
    const val MAX_MENTEES = 2

    /** Weekly growth multiplier for a freshman with no veteran at his position. */
    const val NO_MENTOR_FACTOR = 0.9
    const val MIN_FACTOR = 0.85
    const val MAX_FACTOR = 1.2

    data class MentorPair(val mentee: Player, val mentor: Player?, val quality: Double, val chosen: Boolean)

    fun isMentee(p: Player): Boolean = p.year == ClassYear.FR

    fun canMentor(p: Player): Boolean = p.year == ClassYear.JR || p.year == ClassYear.SR

    /** Veterans who could mentor [mentee]: juniors and seniors at the same position. */
    fun candidates(roster: List<Player>, mentee: Player): List<Player> =
        roster.filter { it.id != mentee.id && it.position == mentee.position && canMentor(it) }

    /**
     * Personality hook: how a mentor's and a freshman's personalities mix. 1.0 is neutral. Leaders and hard
     * workers make better mentors; coachable freshmen soak it up; a selfish veteran or a stubborn freshman
     * wastes the pairing. Kept in 0.6..1.25.
     */
    fun personalityFactor(mentor: Player, mentee: Player): Double {
        val teaches = when (mentor.personality) {
            Personality.LEADER -> 1.25; Personality.FILM_JUNKIE -> 1.15; Personality.TEAM_FIRST -> 1.1
            Personality.DIVA -> 0.75; Personality.HOTHEAD -> 0.85; Personality.COASTER -> 0.8; Personality.STEADY -> 1.0
        }
        val learns = when (mentee.personality) {
            Personality.FILM_JUNKIE -> 1.15; Personality.TEAM_FIRST -> 1.1; Personality.COASTER -> 0.8; Personality.DIVA -> 0.85
            else -> 1.0
        }
        return (teaches * learns).coerceIn(0.6, 1.25)
    }

    private fun moraleFactor(m: Morale): Double = when (m) { Morale.HAPPY -> 1.1; Morale.NEUTRAL -> 1.0; Morale.UPSET -> 0.6 }

    /** How good a mentor [mentor] is for [mentee], 0..1. */
    fun quality(mentor: Player, mentee: Player): Double {
        val skill = ((mentor.overall - 60) / 30.0).coerceIn(0.0, 1.0)
        val experience = (if (mentor.year == ClassYear.SR) 1.0 else 0.7) + if (mentor.fifthYear) 0.1 else 0.0
        val smarts = ((mentor.ratings.awareness - 50) / 45.0).coerceIn(0.0, 1.0)
        var q = 0.45 * skill + 0.25 * experience.coerceAtMost(1.0) + 0.30 * smarts
        // A freshman who is already better than the veteran learns little from him.
        if (mentor.overall <= mentee.overall) q *= 0.5
        q *= moraleFactor(mentor.morale) * moraleFactor(mentee.morale).coerceAtMost(1.0) * personalityFactor(mentor, mentee)
        return q.coerceIn(0.0, 1.0)
    }

    fun label(q: Double): String = when {
        q >= 0.75 -> "Great fit"
        q >= 0.55 -> "Good fit"
        q >= 0.35 -> "Fair fit"
        else -> "Poor fit"
    }

    /** Every freshman with his mentor. Your choices first, then the staff fills in the rest. */
    fun pairs(c: Career): List<MentorPair> = pairs(c.roster, c.mentorPicks)

    fun pairs(roster: List<Player>, picks: Map<Int, Int>): List<MentorPair> {
        val byId = roster.associateBy { it.id }
        val load = mutableMapOf<Int, Int>()
        val out = mutableMapOf<Int, MentorPair>()
        val mentees = roster.filter(::isMentee)
        // Your picks stand (even past the usual limit: you chose it).
        for (fr in mentees) {
            val m = picks[fr.id]?.let { byId[it] } ?: continue
            if (!canMentor(m) || m.position != fr.position) continue
            out[fr.id] = MentorPair(fr, m, quality(m, fr), chosen = true)
            load[m.id] = (load[m.id] ?: 0) + 1
        }
        // Staff: the best prospects get first pick of the veterans.
        for (fr in mentees.filter { it.id !in out }.sortedWith(compareByDescending<Player> { it.potential }.thenBy { it.id })) {
            val best = candidates(roster, fr).filter { (load[it.id] ?: 0) < MAX_MENTEES }
                .maxWithOrNull(compareBy<Player> { quality(it, fr) }.thenBy { -it.id })
            if (best != null) load[best.id] = (load[best.id] ?: 0) + 1
            out[fr.id] = MentorPair(fr, best, best?.let { quality(it, fr) } ?: 0.0, chosen = false)
        }
        return mentees.mapNotNull { out[it.id] }
    }

    fun pairFor(c: Career, menteeId: Int): MentorPair? = pairs(c).firstOrNull { it.mentee.id == menteeId }

    /** Freshmen [mentorId] is mentoring right now. */
    fun menteesOf(c: Career, mentorId: Int): List<Player> = pairs(c).filter { it.mentor?.id == mentorId }.map { it.mentee }

    /** You can pair players on the side of the ball you run (everyone as head coach). */
    fun canChoose(c: Career, mentee: Player): Boolean = WeekPlanner.controlsPosition(c.role, mentee.position)

    /** Pair [menteeId] with [mentorId]; null hands the choice back to the staff. */
    fun choose(c: Career, menteeId: Int, mentorId: Int?) {
        val fr = c.roster.firstOrNull { it.id == menteeId } ?: return
        if (!canChoose(c, fr)) return
        if (mentorId == null) { c.mentorPicks.remove(menteeId); return }
        val m = c.roster.firstOrNull { it.id == mentorId } ?: return
        if (m.position != fr.position || !canMentor(m)) return
        c.mentorPicks[menteeId] = mentorId
    }

    /** Weekly growth multiplier from a mentor of [quality] (null = no veteran to learn from). */
    fun weeklyFactor(quality: Double?): Double =
        if (quality == null) NO_MENTOR_FACTOR else MIN_FACTOR + (MAX_FACTOR - MIN_FACTOR) * quality

    /** Weekly growth multiplier for each freshman on the roster (everyone else is 1.0). */
    fun weeklyFactors(c: Career): Map<Int, Double> =
        pairs(c).associate { it.mentee.id to weeklyFactor(if (it.mentor == null) null else it.quality) }

    /** Extra offseason overall for a freshman under a mentor of [quality]: 0, 1 or 2. */
    fun offseasonExtra(quality: Double, rng: Random): Int {
        var extra = 0
        if (rng.nextDouble() < quality * 0.8) extra++
        if (quality >= 0.75 && rng.nextDouble() < 0.5) extra++
        return extra
    }

    /**
     * Offseason: each freshman's extra growth from his mentor, by player id, capped by his room to grow
     * (the caller applies it after normal growth). Also writes one news line about the best pairing.
     */
    fun offseasonBonus(c: Career, rng: Random): Map<Int, Int> {
        val out = mutableMapOf<Int, Int>()
        var best: Triple<Player, Player, Int>? = null
        for (pr in pairs(c)) {
            val m = pr.mentor ?: continue
            val room = (pr.mentee.potential - pr.mentee.overall).coerceAtLeast(0)
            val extra = min(room, offseasonExtra(pr.quality, rng))
            if (extra <= 0) continue
            out[pr.mentee.id] = extra
            if (best == null || extra > best.third || (extra == best.third && pr.mentee.potential > best.first.potential)) best = Triple(pr.mentee, m, extra)
        }
        best?.let { (fr, m, _) ->
            c.news.add(0, endSentence("Mentoring: ${fr.position.label} ${fr.name} grew up fast learning from ${m.year.label} ${m.name}"))
        }
        // Pairs start over each year: last year's freshmen are sophomores now.
        c.mentorPicks.clear()
        return out
    }
}
