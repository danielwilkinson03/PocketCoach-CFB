package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.Personality
import com.pocketcoach.engine.model.personality

import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Morale
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.model.Side
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt
import kotlin.random.Random

/** One player's share of the preseason captain vote. */
@Serializable
data class CaptainVote(val playerId: Int, val percent: Int)

/** This season's team captains (save version 13+). Empty until the first vote. */
@Serializable
class CaptainState(
    /** Season the vote was held (0 = never). A new season holds a new vote. */
    var season: Int = 0,
    /** Captain player ids: offense first, then defense. */
    var captains: MutableList<Int> = mutableListOf(),
    /** The vote, most votes first (the top nominees only). */
    var votes: MutableList<CaptainVote> = mutableListOf(),
    /** The head coach may name one captain of his own each season. */
    var coachPickUsed: Boolean = false,
)

/**
 * Team captains and leaders. Players vote for captains before every season, mostly for experienced, respected
 * starters. Captains steady the locker room: losses and unhappy stars cost less chemistry, low chemistry recovers a
 * little each week, and a captain talks to one unhappy teammate a week.
 *
 * By design (Daniel's call) nothing here is a dice roll, and a hurt captain still leads from the sideline: an
 * injury never costs his leadership.
 */
object Captains {
    const val PER_SIDE = 2
    /** Team chemistry lost when the coach overrides the team's vote. */
    const val COACH_PICK_COST = 2

    /**
     * Leadership, 1..99. Seniors and long-time starters lead; awareness and talent help; and some players are
     * just natural leaders (a fixed trait from the player's id, so it never changes week to week).
     */
    fun leadership(p: Player): Int {
        val year = when (p.year) { ClassYear.FR -> 22; ClassYear.SO -> 36; ClassYear.JR -> 50; ClassYear.SR -> 62 }
        val natural = ((p.id * 2654435761L) ushr 7).mod(23L).toInt() // 0..22
        val v = year + (if (p.fifthYear) 4 else 0) + (p.ratings.awareness - 55) * 0.35 + (p.overall - 65) * 0.3 +
            minOf(p.startStreak, 10) + natural - 6 + (if (p.personality == Personality.LEADER) 10 else 0)
        return v.roundToInt().coerceIn(1, 99)
    }

    /**
     * The current season's captains, holding the vote first if this season has none yet (new and older saves) or
     * none of them is on the roster any more (a new job).
     */
    fun state(c: Career): CaptainState {
        // No vote in the offseason: last season's captains may all be gone, and the new team votes when the season starts.
        // (A vote here would also make a loaded save differ from one that was never closed.)
        if (c.phase == SeasonPhase.OFFSEASON) return c.captains
        if (c.captains.season != c.season || c.captains.captains.none { id -> c.roster.any { it.id == id } }) holdVote(c)
        return c.captains
    }

    fun captainIds(c: Career): List<Int> = state(c).captains.filter { id -> c.roster.any { it.id == id } }
    fun captains(c: Career): List<Player> = captainIds(c).mapNotNull { id -> c.roster.firstOrNull { it.id == id } }
    fun isCaptain(c: Career, playerId: Int) = playerId in captainIds(c)

    /** Leaders who aren't captains: the next most respected players. */
    fun otherLeaders(c: Career, n: Int = 4): List<Player> {
        val caps = captainIds(c).toSet()
        return c.roster.filter { it.id !in caps && leadership(it) >= 60 }.sortedByDescending { leadership(it) }.take(n)
    }

    /** The preseason vote: two captains on offense, two on defense. Teammates mostly agree; a little personal taste. */
    fun holdVote(c: Career) {
        val rng = Random(c.worldSeed + c.season * 6151L)
        val score = c.roster.associate { it.id to leadership(it) + rng.nextInt(-4, 5) }
        val picks = mutableListOf<Int>()
        for (side in listOf(Side.OFFENSE, Side.DEFENSE)) {
            picks += c.roster.filter { it.position.side == side }.sortedByDescending { score[it.id] }.take(PER_SIDE).map { it.id }
        }
        val top = c.roster.sortedByDescending { score[it.id] }.take(8)
            .let { t -> (picks.mapNotNull { id -> c.roster.firstOrNull { it.id == id } } + t).distinctBy { it.id } }
        val weights = top.associate { it.id to Math.pow(maxOf(1, score[it.id]!! - 20).toDouble(), 2.0) }
        val total = weights.values.sum().coerceAtLeast(1.0)
        c.captains = CaptainState(
            season = c.season,
            captains = picks.toMutableList(),
            votes = top.map { CaptainVote(it.id, (weights[it.id]!! / total * 100).roundToInt().coerceAtLeast(1)) }
                .sortedByDescending { it.percent }.toMutableList(),
        )
        val names = captains(c).joinToString(", ") { "${it.position.label} ${it.name}" }
        if (names.isNotEmpty()) c.news.add(0, "Team vote: $names will be your ${c.season} captains.")
    }

    /** Players the coach may name captain in place of [outId]: same side of the ball, not already captains. */
    fun coachPickOptions(c: Career, outId: Int, n: Int = 8): List<Player> {
        val out = c.roster.firstOrNull { it.id == outId } ?: return emptyList()
        val caps = captainIds(c).toSet()
        val side = if (out.position.side == Side.DEFENSE) Side.DEFENSE else Side.OFFENSE
        return c.roster.filter { it.id !in caps && (it.position.side == side || (side == Side.OFFENSE && it.position.side == Side.SPECIAL)) }
            .sortedByDescending { leadership(it) }.take(n)
    }

    /**
     * Only the head coach may overrule the team's captain vote (Daniel's call, December 2026). As OC or DC the
     * computer head coach owns captains, like in real college programs.
     */
    fun canPickCaptain(role: Role) = role == Role.HC

    /** Once a season the head coach may replace one voted captain with his own pick. The locker room notices a little. */
    fun coachPick(c: Career, outId: Int, inId: Int): Boolean {
        if (!canPickCaptain(c.role)) return false
        val s = state(c)
        if (s.coachPickUsed || outId !in s.captains || inId in s.captains) return false
        val newGuy = c.roster.firstOrNull { it.id == inId } ?: return false
        val oldGuy = c.roster.firstOrNull { it.id == outId }
        s.captains[s.captains.indexOf(outId)] = inId
        s.coachPickUsed = true
        c.chemistry = (c.chemistry - COACH_PICK_COST).coerceIn(0, 100)
        c.news.add(0, "You named ${newGuy.name} a captain${oldGuy?.let { " in place of ${it.name}" } ?: ""}, and some players wanted their vote to stand.")
        return true
    }

    /**
     * How steady the captains keep the room, 0.0..1.0, from their average leadership. Injured captains count in
     * full: they still lead in meetings and on the sideline.
     */
    fun steadiness(c: Career): Double {
        val caps = captains(c)
        if (caps.isEmpty()) return 0.0
        return ((caps.map { leadership(it) }.average() - 45) / 40.0).coerceIn(0.0, 1.0)
    }

    fun steadinessLabel(c: Career) = steadiness(c).let { s ->
        when { s >= 0.7 -> "Strong"; s >= 0.4 -> "Solid"; else -> "Young" }
    }

    /** After a game: how much the captains soften a chemistry drop (never turns a drop into a gain). */
    fun softenDrop(c: Career, delta: Int): Int {
        if (delta >= 0) return delta
        val cut = (steadiness(c) * 2).roundToInt() // 0..2 points
        return minOf(0, delta + cut).coerceAtLeast(delta)
    }

    /**
     * Start of each week: captains pull low chemistry back toward normal, and one captain talks to the best upset
     * teammate (he's no longer upset for this week's game; benching him again can upset him again).
     */
    fun weekly(c: Career) {
        if (c.roster.isEmpty()) return
        val s = steadiness(c)
        if (c.chemistry < 50 && s >= 0.3) c.chemistry = (c.chemistry + if (s >= 0.7) 2 else 1).coerceAtMost(50)
        if (s < 0.4) return
        val caps = captains(c)
        val upset = c.roster.filter { it.morale == Morale.UPSET && it.id !in captainIds(c) }.maxByOrNull { it.overall } ?: return
        val talker = caps.firstOrNull { it.position.side == upset.position.side } ?: caps.maxByOrNull { leadership(it) } ?: return
        c.roster = c.roster.map { if (it.id == upset.id) it.copy(morale = Morale.NEUTRAL) else it }.toMutableList()
        c.news.add(0, "Captain ${talker.name} talked with ${upset.name}, who has calmed down for now.")
    }
}
