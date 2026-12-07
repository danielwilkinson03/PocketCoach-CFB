package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.RosterGen
import com.pocketcoach.engine.model.Morale
import com.pocketcoach.engine.model.Overall
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Ratings
import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.model.Side
import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.random.Random

/** How natural a position switch is. [gap] = technique points lost in the move, [learn] = points still to learn on day one. */
@Serializable
enum class MoveFit(val label: String, val gap: Int, val learn: Int) {
    NATURAL("Natural move", 2, 5),
    GOOD("Good fit", 6, 10),
    STRETCH("Big change", 11, 15),
}

/** A position change made this offseason (kept so it can be undone until spring practice ends). */
@Serializable
class PositionMove(
    val season: Int,
    val playerId: Int,
    val from: Position,
    val to: Position,
    /** The player exactly as he was before the move. */
    val before: Player,
)

/** What a move would do, for the preview card. */
data class MovePreview(
    val to: Position,
    val fit: MoveFit,
    /** Overall at the new spot on day one, and once he has learned it. */
    val nowOverall: Int,
    val learnedOverall: Int,
    val potential: Int,
    /** Where he would land on the new depth chart (1 = starter) once learned, out of how many. */
    val depthSpot: Int,
    val depthOf: Int,
    val starts: Boolean,
    val wasStarter: Boolean,
)

/**
 * Offseason position changes and two-way players.
 *
 * Real staffs move players every winter: a safety bulks up into a linebacker, a corner slides to safety, a big
 * receiver becomes a tight end. A move is only allowed in the offseason (from "keep your players" through spring
 * practice), between positions that use similar skills. The player keeps his body (speed, strength, size); the new
 * position's techniques start from his football talent minus a fit gap, and he has a learning curve: spring practice
 * teaches most of it, and the rest comes in the first weeks of the season.
 *
 * Two-way players (offense and defense) are rare, like real life: only a head coach can make one, only one per
 * roster, and only an elite athlete qualifies. He plays both ways, so he wears down and gets hurt more often.
 */
object PositionChanges {
    /** Where each position can move, and how hard the switch is. */
    val moves: Map<Position, Map<Position, MoveFit>> = mapOf(
        Position.QB to mapOf(Position.WR to MoveFit.GOOD, Position.RB to MoveFit.STRETCH, Position.S to MoveFit.STRETCH, Position.TE to MoveFit.STRETCH),
        Position.RB to mapOf(Position.WR to MoveFit.GOOD, Position.CB to MoveFit.STRETCH, Position.S to MoveFit.STRETCH, Position.LB to MoveFit.STRETCH),
        Position.WR to mapOf(Position.CB to MoveFit.GOOD, Position.RB to MoveFit.GOOD, Position.TE to MoveFit.GOOD, Position.S to MoveFit.STRETCH),
        Position.TE to mapOf(Position.OL to MoveFit.GOOD, Position.WR to MoveFit.GOOD, Position.DL to MoveFit.STRETCH, Position.LB to MoveFit.STRETCH),
        Position.OL to mapOf(Position.DL to MoveFit.GOOD, Position.TE to MoveFit.STRETCH),
        Position.DL to mapOf(Position.OL to MoveFit.GOOD, Position.LB to MoveFit.GOOD, Position.TE to MoveFit.STRETCH),
        Position.LB to mapOf(Position.S to MoveFit.GOOD, Position.DL to MoveFit.GOOD, Position.RB to MoveFit.STRETCH, Position.TE to MoveFit.STRETCH),
        Position.CB to mapOf(Position.S to MoveFit.NATURAL, Position.WR to MoveFit.GOOD, Position.RB to MoveFit.STRETCH),
        Position.S to mapOf(Position.CB to MoveFit.NATURAL, Position.LB to MoveFit.GOOD, Position.WR to MoveFit.STRETCH, Position.RB to MoveFit.STRETCH),
        Position.K to mapOf(Position.P to MoveFit.NATURAL),
        Position.P to mapOf(Position.K to MoveFit.NATURAL),
    )

    /** Technique points learned in spring practice (more when the spring focus covers the new spot). */
    const val SPRING_LEARN = 6
    const val SPRING_FOCUS_LEARN = 3
    /** Technique points learned per game week of practice (half when rested). */
    const val WEEK_LEARN = 2

    /** Two-way players: one per roster, and the bar to qualify. */
    const val TWO_WAY_MIN_OVERALL = 85
    const val TWO_WAY_MIN_STAMINA = 88
    const val TWO_WAY_MIN_SECOND = 75
    /** Extra technique gap at the second position: he splits his practice reps. */
    const val TWO_WAY_GAP = 4

    // ---------- skills ----------

    private class Skill(val get: (Ratings) -> Int, val set: (Ratings, Int) -> Ratings)

    private val throwPower = Skill({ it.throwPower }, { r, v -> r.copy(throwPower = v) })
    private val shortAcc = Skill({ it.shortAccuracy }, { r, v -> r.copy(shortAccuracy = v) })
    private val deepAcc = Skill({ it.deepAccuracy }, { r, v -> r.copy(deepAccuracy = v) })
    private val decisions = Skill({ it.decisions }, { r, v -> r.copy(decisions = v) })
    private val carrying = Skill({ it.carrying }, { r, v -> r.copy(carrying = v) })
    private val vision = Skill({ it.vision }, { r, v -> r.copy(vision = v) })
    private val elusiveness = Skill({ it.elusiveness }, { r, v -> r.copy(elusiveness = v) })
    private val catching = Skill({ it.catching }, { r, v -> r.copy(catching = v) })
    private val routeRunning = Skill({ it.routeRunning }, { r, v -> r.copy(routeRunning = v) })
    private val release = Skill({ it.release }, { r, v -> r.copy(release = v) })
    private val blocking = Skill({ it.blocking }, { r, v -> r.copy(blocking = v) })
    private val runBlock = Skill({ it.runBlock }, { r, v -> r.copy(runBlock = v) })
    private val passBlock = Skill({ it.passBlock }, { r, v -> r.copy(passBlock = v) })
    private val blockShedding = Skill({ it.blockShedding }, { r, v -> r.copy(blockShedding = v) })
    private val tackling = Skill({ it.tackling }, { r, v -> r.copy(tackling = v) })
    private val passRush = Skill({ it.passRush }, { r, v -> r.copy(passRush = v) })
    private val runStop = Skill({ it.runStop }, { r, v -> r.copy(runStop = v) })
    private val manCov = Skill({ it.manCoverage }, { r, v -> r.copy(manCoverage = v) })
    private val zoneCov = Skill({ it.zoneCoverage }, { r, v -> r.copy(zoneCoverage = v) })
    private val ballSkills = Skill({ it.ballSkills }, { r, v -> r.copy(ballSkills = v) })
    private val kickPower = Skill({ it.kickPower }, { r, v -> r.copy(kickPower = v) })
    private val kickAcc = Skill({ it.kickAccuracy }, { r, v -> r.copy(kickAccuracy = v) })

    /** The techniques a position has to learn (its body, like speed and strength, comes with the player). */
    private fun techniques(pos: Position): List<Skill> = when (pos) {
        Position.QB -> listOf(throwPower, shortAcc, deepAcc, decisions)
        Position.RB -> listOf(carrying, vision, elusiveness, catching)
        Position.WR -> listOf(catching, routeRunning, release)
        Position.TE -> listOf(catching, routeRunning, blocking, runBlock, passBlock)
        Position.OL -> listOf(runBlock, passBlock, blocking)
        Position.DL -> listOf(passRush, runStop, blockShedding, tackling)
        Position.LB -> listOf(tackling, runStop, zoneCov, blockShedding)
        Position.CB -> listOf(manCov, zoneCov, ballSkills, tackling)
        Position.S -> listOf(zoneCov, manCov, tackling, ballSkills)
        Position.K, Position.P -> listOf(kickPower, kickAcc)
    }

    /** Shift every technique of [pos] by [d] (negative = still learning). */
    fun shiftTechniques(r: Ratings, pos: Position, d: Int): Ratings =
        techniques(pos).fold(r) { acc, s -> s.set(acc, (s.get(acc) + d).coerceIn(15, 99)) }

    /** Raise [pos]'s techniques to at least [talent] minus [gap] (a small, steady per-player wobble). */
    private fun carryOver(p: Player, pos: Position, gap: Int): Ratings {
        val talent = p.overall + p.learning / 2
        val rng = Random(p.id * 7_919L + pos.ordinal * 31L + p.lastName.hashCode())
        return techniques(pos).fold(p.ratings) { acc, s ->
            val est = (talent - gap + rng.nextInt(-2, 3)).coerceIn(15, 95)
            s.set(acc, max(s.get(acc), est))
        }
    }

    // ---------- when moves are allowed ----------

    fun windowOpen(c: Career): Boolean =
        c.phase == SeasonPhase.OFFSEASON && c.offseasonStep in setOf(OffseasonStep.PORTAL_KEEP, OffseasonStep.PORTAL, OffseasonStep.SIGNING, OffseasonStep.SPRING)

    /** You can only move players you coach (the head coach can move anyone, even across the ball). */
    fun controls(role: Role, from: Position, to: Position): Boolean = when (role) {
        Role.HC -> true
        Role.OC -> from.side == Side.OFFENSE && to.side == Side.OFFENSE
        Role.DC -> from.side == Side.DEFENSE && to.side == Side.DEFENSE
    }

    /** Why [p] can't change positions right now, or null if he can. */
    fun blocker(c: Career, p: Player): String? {
        val st = Recruiting.state(c)
        return when {
            !windowOpen(c) -> "Position changes happen in the offseason, before spring practice ends."
            !FifthYears.hasYearLeft(p, FifthYears.movingOn(c)) -> "He's out of eligibility and moving on."
            p.id in st.departing -> "He's in the transfer portal."
            p.id in Pros.declaredJuniorIds(c) -> "He's leaving for the NFL Draft."
            moveThisOffseason(c, p.id) != null -> "He already changed positions this offseason (undo it first)."
            else -> null
        }
    }

    fun moveThisOffseason(c: Career, playerId: Int): PositionMove? = c.positionMoves.lastOrNull { it.playerId == playerId && it.season == c.season }

    /** The positions [p] could move to, with how natural each one is. */
    fun options(c: Career, p: Player): List<Pair<Position, MoveFit>> =
        (moves[p.position] ?: emptyMap()).filter { (to, _) -> controls(c.role, p.position, to) }.toList()

    // ---------- previews and moves ----------

    private fun moved(p: Player, to: Position, fit: MoveFit): Player {
        val learned = carryOver(p, to, fit.gap)
        val learnedOverall = Overall.of(to, learned)
        val potential = (p.potential + learnedOverall - p.overall).coerceIn(learnedOverall, 99)
        return p.copy(
            position = to,
            ratings = shiftTechniques(learned, to, -fit.learn),
            potential = potential,
            learning = fit.learn,
            movedFrom = p.position,
            twoWay = p.twoWay?.takeIf { it.side != to.side && it.side != Side.SPECIAL && to.side != Side.SPECIAL },
        )
    }

    /** Overall once the current position is fully learned. */
    fun learnedOverall(p: Player): Int = if (p.learning <= 0) p.overall else Overall.of(p.position, shiftTechniques(p.ratings, p.position, p.learning))

    private fun startersFor(pos: Position) = RosterGen.startersAt(pos).let { if (pos == Position.CB) 2 else it }

    private fun isStarter(c: Career, p: Player): Boolean =
        (c.depth[p.position] ?: emptyList()).take(startersFor(p.position)).contains(p.id)

    fun preview(c: Career, p: Player, to: Position): MovePreview? {
        val fit = moves[p.position]?.get(to) ?: return null
        val m = moved(p, to, fit)
        val learned = learnedOverall(m)
        val gone = c.roster.filter { !FifthYears.hasYearLeft(it, FifthYears.movingOn(c)) }.map { it.id }.toSet()
        val rivals = c.roster.filter { it.id != p.id && (it.position == to || it.twoWay == to) && it.id !in gone && it.id !in Recruiting.state(c).departing }
            .map { if (it.position == to) learnedOverall(it) else it.overallAt(to) }
        val spot = rivals.count { it > learned } + 1
        return MovePreview(to, fit, m.overall, learned, m.potential, spot, rivals.size + 1, spot <= startersFor(to), isStarter(c, p))
    }

    /**
     * Move [playerId] to [to]. Returns a line for the news, or the reason it can't happen.
     * He lands on the new depth chart where his learned rating puts him. A starter moved to a backup spot is unhappy;
     * a backup who gets a starting job is happy (and much less likely to transfer).
     */
    fun move(c: Career, playerId: Int, to: Position): Result<String> {
        val p = c.roster.firstOrNull { it.id == playerId } ?: return Result.failure(IllegalArgumentException("He's not on the roster."))
        blocker(c, p)?.let { return Result.failure(IllegalStateException(it)) }
        val fit = options(c, p).firstOrNull { it.first == to }?.second
            ?: return Result.failure(IllegalStateException("${p.position.label} to ${to.label} isn't a move your staff can make."))
        val pv = preview(c, p, to)!!
        var m = moved(p, to, fit)
        m = m.copy(morale = when {
            pv.wasStarter && !pv.starts -> Morale.UPSET
            !pv.wasStarter && pv.starts -> Morale.HAPPY
            else -> p.morale
        })
        c.positionMoves += PositionMove(c.season, p.id, p.position, to, p)
        c.roster = c.roster.map { if (it.id == p.id) m else it }.toMutableList()
        c.depth[p.position]?.remove(p.id)
        p.twoWay?.let { if (m.twoWay == null) c.depth[it]?.remove(p.id) }
        placeInDepth(c, m, to)
        return Result.success("${p.name} moves from ${p.position.label} to ${to.label} (${fit.label.lowercase()}).")
    }

    /** Undo this offseason's move for [playerId]: he goes back exactly as he was. */
    fun undo(c: Career, playerId: Int): Boolean {
        if (!windowOpen(c)) return false
        val mv = moveThisOffseason(c, playerId) ?: return false
        c.positionMoves.remove(mv)
        c.depth[mv.to]?.remove(playerId)
        c.roster = c.roster.map { if (it.id == playerId) mv.before else it }.toMutableList()
        placeInDepth(c, mv.before, mv.from)
        mv.before.twoWay?.let { placeInDepth(c, mv.before, it) }
        return true
    }

    /** Put [p] into [pos]'s depth chart by learned rating, without reshuffling anyone else. */
    private fun placeInDepth(c: Career, p: Player, pos: Position) {
        val list = c.depth.getOrPut(pos) { mutableListOf() }
        list.remove(p.id)
        val mine = if (p.position == pos) learnedOverall(p) else p.overallAt(pos)
        val byId = c.roster.associateBy { it.id }
        val at = list.indexOfFirst { id -> byId[id]?.let { o -> (if (o.position == pos) learnedOverall(o) else o.overallAt(pos)) < mine } ?: true }
        list.add(if (at < 0) list.size else at, p.id)
    }

    // ---------- two-way players ----------

    /** The positions on the other side of the ball [p] could also play. */
    fun twoWayOptions(p: Player): List<Position> =
        (moves[p.position] ?: emptyMap()).keys.filter { it.side != p.position.side && it.side != Side.SPECIAL && p.position.side != Side.SPECIAL }

    private fun skillSpot(pos: Position) = pos in setOf(Position.QB, Position.RB, Position.WR, Position.CB, Position.S)

    /** He would be this good at [second] as a two-way player. */
    fun twoWayOverall(p: Player, second: Position): Int {
        val fit = moves[p.position]?.get(second) ?: return 0
        return Overall.of(second, carryOver(p, second, fit.gap + TWO_WAY_GAP))
    }

    /** Why [p] can't play both ways at [second], or null if he can. */
    fun twoWayBlocker(c: Career, p: Player, second: Position): String? {
        val r = p.ratings
        val other = c.roster.firstOrNull { it.twoWay != null && it.id != p.id }
        return when {
            c.role != Role.HC -> "Only the head coach can make a player go both ways."
            !windowOpen(c) -> "Two-way roles are set in the offseason."
            !FifthYears.hasYearLeft(p, FifthYears.movingOn(c)) || p.id in Recruiting.state(c).departing || p.id in Pros.declaredJuniorIds(c) -> "He won't be on next year's roster."
            second !in twoWayOptions(p) -> "${p.position.label} to ${second.label} isn't a two-way pairing."
            other != null -> "${other.name} is already your two-way player. One per roster: it's that rare."
            p.learning > 0 -> "He's still learning ${p.position.label}."
            p.overall < TWO_WAY_MIN_OVERALL -> "Only a star (overall $TWO_WAY_MIN_OVERALL+) gets snaps on both sides."
            r.stamina < TWO_WAY_MIN_STAMINA -> "He doesn't have the stamina (needs $TWO_WAY_MIN_STAMINA+)."
            (skillSpot(p.position) || skillSpot(second)) && (r.speed < 92 || r.agility < 90) -> "He isn't a rare enough athlete (needs speed 92+ and agility 90+)."
            !(skillSpot(p.position) || skillSpot(second)) && (r.strength < 92 || (r.agility < 75 && r.speed < 72)) -> "He isn't a rare enough athlete to hold up on both lines (needs strength 92+ and quick feet)."
            twoWayOverall(p, second) < TWO_WAY_MIN_SECOND -> "He'd only be a ${twoWayOverall(p, second)} at ${second.label} (needs $TWO_WAY_MIN_SECOND+)."
            else -> null
        }
    }

    /** Make [playerId] a two-way player at [second], or (null) end his two-way role. Returns the reason on failure. */
    fun setTwoWay(c: Career, playerId: Int, second: Position?): String? {
        val p = c.roster.firstOrNull { it.id == playerId } ?: return "He's not on the roster."
        if (second == null) {
            if (!windowOpen(c)) return "Two-way roles are set in the offseason."
            val old = p.twoWay ?: return null
            c.roster = c.roster.map { if (it.id == p.id) it.copy(twoWay = null) else it }.toMutableList()
            c.depth[old]?.remove(p.id)
            return null
        }
        twoWayBlocker(c, p, second)?.let { return it }
        val fit = moves[p.position]!![second]!!
        val m = p.copy(twoWay = second, ratings = carryOver(p, second, fit.gap + TWO_WAY_GAP))
        c.roster = c.roster.map { if (it.id == p.id) m else it }.toMutableList()
        placeInDepth(c, m, second)
        return null
    }

    // ---------- learning and growth ----------

    /** [p] learns [points] of his new position. */
    fun learn(p: Player, points: Int): Player {
        if (p.learning <= 0 || points <= 0) return p
        val n = minOf(points, p.learning)
        return p.copy(ratings = shiftTechniques(p.ratings, p.position, n), learning = p.learning - n)
    }

    /** Spring practice: moved players learn most of their new position. Returns news lines. */
    fun springLearning(c: Career, focus: Focus): List<String> {
        val news = mutableListOf<String>()
        c.roster = c.roster.map { p ->
            if (p.learning <= 0) return@map p
            val n = SPRING_LEARN + (if (focus != Focus.FUNDAMENTALS && p.position.group in focus.groups) SPRING_FOCUS_LEARN else 0)
            val l = learn(p, n)
            news += if (l.learning == 0) "Spring practice: ${p.name} has the ${p.position.label} job down (${l.overall})."
            else "Spring practice: ${p.name} is still learning ${p.position.label} (${l.overall} now, ${learnedOverall(l)} once he has it)."
            l
        }.toMutableList()
        return news
    }

    /** A two-way player's second position grows at half the rate of his first. */
    fun shareGrowth(before: Player, after: Player): Player {
        val second = after.twoWay ?: return after
        val gain = (after.overall - before.overall) / 2
        return if (gain <= 0) after else after.copy(ratings = shiftTechniques(after.ratings, second, gain))
    }
}
