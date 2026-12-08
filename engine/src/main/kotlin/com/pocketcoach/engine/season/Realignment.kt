package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.DataPackLoader
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** How conferences change over a long career (a setting). */
@Serializable
enum class RealignMode(val label: String, val blurb: String) {
    REALISTIC("Realistic", "Real announced moves happen, and leagues keep inviting schools over the years."),
    REAL_ONLY("Real moves only", "Only moves already agreed in real life happen."),
    OFF("Off", "Every school stays in the conference it is in now."),
}

@Serializable
enum class MoveStatus { PENDING, DONE, VETOED }

/** One school changing conferences. */
@Serializable
class RealignMove(
    val teamId: String,
    val from: String,
    val to: String,
    /** First football season in the new league. */
    val season: Int,
    /** Season the move was announced. */
    val announced: Int,
    /** A real move agreed in real life (from the data pack), not one the game made up. */
    val real: Boolean = false,
    /** Why it happened, in one line. */
    val reason: String = "",
    var status: MoveStatus = MoveStatus.PENDING,
)

/** Every conference move of the career, announced, done or vetoed (save version 13+). */
@Serializable
class RealignmentState(
    val moves: MutableList<RealignMove> = mutableListOf(),
)

@Serializable
class PackRealignMove(val team: String, val from: String, val to: String, val season: Int, val announced: String = "", val source: String = "")

@Serializable
class PackConferenceMoney(val conference: String, val payout: Double, val minSize: Int = 8, val maxSize: Int = 14)

@Serializable
class PackRealignment(
    val note: String = "",
    val season: Int = 0,
    val announced: List<PackRealignMove> = emptyList(),
    val conferences: List<PackConferenceMoney> = emptyList(),
    val independentPayout: Map<String, Double> = emptyMap(),
    val stays: List<String> = emptyList(),
    val stateCenters: Map<String, List<Double>> = emptyMap(),
)

/**
 * Conference realignment. Real moves agreed in real life (datapack/realignment.json) happen on time, and over a
 * long career leagues keep reshaping the way they do in real life: a richer league invites the most valuable
 * school it can reach (brand, program standing and recent winning, close to its footprint), the school says yes
 * when the money is much better, and a league that drops below its size backfills from the level below. Moves are
 * announced a season or two ahead, and the user can veto any move that has not happened yet.
 */
object Realignment {
    private val json = Json { ignoreUnknownKeys = true }
    val pack: PackRealignment by lazy {
        DataPackLoader.text("realignment.json")?.let { json.decodeFromString(PackRealignment.serializer(), it) } ?: PackRealignment()
    }

    /** Most made-up moves announced in one year. */
    const val MAX_SIMULATED_PER_YEAR = 3
    /** Chance each year that a league with room goes looking for a new member. */
    const val POWER_EXPANSION_CHANCE = 0.06
    const val OTHER_EXPANSION_CHANCE = 0.08
    /** Chance each year that a league below its size backfills. */
    const val BACKFILL_CHANCE = 0.6
    /** A school only moves for at least this much more money. */
    const val MONEY_STEP = 1.4

    fun state(c: Career): RealignmentState {
        val st = c.realignment
        if (c.settings.realignment != RealignMode.OFF) addRealMoves(c, st)
        return st
    }

    /** Real agreed moves still ahead of this career (only for schools still where real life has them). */
    private fun addRealMoves(c: Career, st: RealignmentState) {
        for (m in pack.announced) {
            if (st.moves.any { it.real && it.teamId == m.team && it.to == m.to }) continue
            if (c.ts(m.team) == null || c.info(m.team).conference != m.from) continue
            if (st.moves.any { it.teamId == m.team && it.status == MoveStatus.PENDING }) continue
            st.moves += RealignMove(m.team, m.from, m.to, maxOf(m.season, c.season + 1), c.season, real = true,
                reason = "Agreed in real life (${m.announced.ifBlank { "announced" }}).")
        }
    }

    fun pending(c: Career): List<RealignMove> = state(c).moves.filter { it.status != MoveStatus.DONE }.sortedWith(compareBy({ it.season }, { it.to }))
    fun done(c: Career): List<RealignMove> = state(c).moves.filter { it.status == MoveStatus.DONE }.sortedByDescending { it.season }

    /** The user's school has a pending invitation (or is in a real move). */
    fun userInvite(c: Career): RealignMove? = state(c).moves.firstOrNull { it.teamId == c.userTeamId && it.status == MoveStatus.PENDING }

    fun setVeto(c: Career, move: RealignMove, veto: Boolean) {
        if (move.status == MoveStatus.DONE) return
        move.status = if (veto) MoveStatus.VETOED else MoveStatus.PENDING
    }

    fun payout(conference: String, teamId: String = ""): Double =
        pack.conferences.firstOrNull { it.conference == conference }?.payout ?: pack.independentPayout[teamId] ?: 1.0

    private fun money(conference: String) = pack.conferences.firstOrNull { it.conference == conference }

    /** Members of a league next season, counting moves already announced. */
    fun futureMembers(c: Career, conference: String): Set<String> {
        val now = c.teams.map { it.id }.filter { c.info(it).conference == conference }.toMutableSet()
        for (m in c.realignment.moves.filter { it.status == MoveStatus.PENDING }) {
            if (m.from == conference) now -= m.teamId
            if (m.to == conference) now += m.teamId
        }
        return now
    }

    // ---------- yearly: announce ----------

    /** At the end of each season: leagues make their moves for the coming years. Returns the news lines. */
    fun announce(c: Career): List<String> {
        if (c.settings.realignment == RealignMode.OFF) return emptyList()
        val st = state(c)
        val lines = mutableListOf<String>()
        if (c.settings.realignment == RealignMode.REALISTIC && st.moves.none { it.announced == c.season && !it.real }) {
            val rng = Random(c.worldSeed + c.season * 4099L + 17)
            val moving = st.moves.filter { it.status == MoveStatus.PENDING }.map { it.teamId }.toMutableSet()
            var made = 0
            val leagues = pack.conferences.sortedByDescending { it.payout }
            for (league in leagues) {
                if (made >= MAX_SIMULATED_PER_YEAR) break
                val members = futureMembers(c, league.conference)
                if (members.isEmpty()) continue
                val chance = when {
                    members.size < league.minSize -> BACKFILL_CHANCE
                    members.size >= league.maxSize -> 0.0
                    league.conference in Postseason.POWER4 -> POWER_EXPANSION_CHANCE
                    else -> OTHER_EXPANSION_CHANCE
                }
                if (rng.nextDouble() >= chance) continue
                val pick = bestCandidate(c, league, members, moving) ?: continue
                val from = c.info(pick).conference
                // A league only lets one school go per year, so nobody collapses overnight.
                if (st.moves.any { it.status == MoveStatus.PENDING && it.from == from && it.announced == c.season }) continue
                val backfill = members.size < league.minSize
                val gap = if (league.conference in Postseason.POWER4 || from in Postseason.POWER4) 2 else 1
                val reason = if (backfill) "${league.conference} replaces a departing school; the move is worth about ${moneyLine(league.payout, payout(from, pick))} a year."
                else "${league.conference} expands; the move is worth about ${moneyLine(league.payout, payout(from, pick))} a year."
                val move = RealignMove(pick, from, league.conference, c.season + gap, c.season, reason = reason)
                st.moves += move
                moving += pick
                made++
                lines += announceStory(c, move)
            }
        }
        // Real moves for next year get their story when they become official.
        for (m in st.moves.filter { it.real && it.status == MoveStatus.PENDING && !c.desk.written.contains("realign-${it.teamId}-${it.to}") }) {
            lines += announceStory(c, m)
        }
        return lines
    }

    private fun moneyLine(newPay: Double, oldPay: Double): String {
        val diff = newPay - oldPay
        return if (diff >= 1) "$${diff.roundToInt()} million more" else "$${(diff * 10).roundToInt() / 10.0} million more"
    }

    private fun announceStory(c: Career, m: RealignMove): String {
        val school = c.info(m.teamId).school
        val user = m.teamId == c.userTeamId
        val head = if (user) "$school is invited to the ${m.to}" else "$school to join the ${m.to}"
        val body = buildString {
            append("$school will leave the ${m.from} and play in the ${m.to} starting in ${m.season}. ")
            append(m.reason)
            if (user) append(" You can turn the invitation down from Career > Conferences before it happens.")
            else append(" You can veto the move from Career > Conferences.")
        }
        c.desk.written += "realign-${m.teamId}-${m.to}"
        News.realignment(c, head, body, listOf(m.teamId), big = user || m.to in Postseason.POWER4 || c.userTeam.conference in setOf(m.from, m.to))
        return if (user) "Conference invite: the ${m.to} wants $school starting in ${m.season} (Career > Conferences)."
        else "Realignment: $school will join the ${m.to} in ${m.season}."
    }

    /** The school a league wants most, among those that would say yes. */
    private fun bestCandidate(c: Career, league: PackConferenceMoney, members: Set<String>, moving: Set<String>): String? {
        val center = center(c, members) ?: return null
        val memberValues = members.map { value(c, it) }.sorted()
        // A league only takes schools about as good as its own bottom tier.
        val bar = (memberValues.getOrNull(memberValues.size / 5) ?: 40.0) - if (league.conference in Postseason.POWER4) 4.0 else 10.0
        val stays = pack.stays.toSet()
        // Power leagues span the country now; the others stay regional.
        val reach = if (league.conference in Postseason.POWER4) 2000.0 else 1100.0
        return c.teams.map { it.id }.asSequence()
            .filter { it !in members && it !in moving && it !in stays }
            .filter { payout(c.info(it).conference, it) * MONEY_STEP <= league.payout }
            .filter { value(c, it) >= bar && miles(c, it, center) <= reach && canLeave(c, it) }
            .maxByOrNull { value(c, it) - miles(c, it, center) / 40.0 }
    }

    /** A league never drops more than one school below its size (and never below 8, the FBS minimum). */
    private fun canLeave(c: Career, id: String): Boolean {
        val from = c.info(id).conference
        val league = money(from) ?: return true
        return futureMembers(c, from).size - 1 >= maxOf(8, league.minSize - 1)
    }

    /** What a school is worth to a league: brand, program standing and this season's winning. */
    fun value(c: Career, id: String): Double {
        val ts = c.ts(id) ?: return 0.0
        val info = c.info(id)
        val brand = if (info.brand > 0) info.brand else ts.prestige
        val success = (ts.wins * 7 + if (ts.rank in 1..25) 26 - ts.rank else 0).coerceAtMost(100)
        return brand * 0.5 + ts.prestige * 0.3 + success * 0.2
    }

    // ---------- yearly: apply ----------

    /** At the start of a new season: moves due this year happen. Returns the news lines. */
    fun applyDue(c: Career): List<String> {
        if (c.settings.realignment == RealignMode.OFF) return emptyList()
        val st = state(c)
        val lines = mutableListOf<String>()
        for (m in st.moves.filter { it.status == MoveStatus.PENDING && it.season <= c.season }) {
            val info = c.teamInfo.firstOrNull { it.id == m.teamId }
            if (info == null || info.conference != m.from) { m.status = MoveStatus.VETOED; continue }
            // Money follows the league: NIL pools drift halfway toward the new league's.
            val peers = c.teamInfo.filter { it.conference == m.to && it.id != m.teamId }
            val nil = if (peers.isEmpty()) info.nilBudget else ((info.nilBudget + peers.map { it.nilBudget }.average()) / 2 * 10).roundToInt() / 10.0
            c.teamInfo = c.teamInfo.map { if (it.id == m.teamId) it.copy(conference = m.to, nilBudget = nil) else it }
            m.status = MoveStatus.DONE
            val school = c.info(m.teamId).school
            News.realignment(c, "$school is officially in the ${m.to}", "$school leaves the ${m.from} and starts ${m.season} as a member of the ${m.to}.",
                listOf(m.teamId), big = m.teamId == c.userTeamId || c.userTeam.conference in setOf(m.from, m.to))
            lines += if (m.teamId == c.userTeamId) "Your school now plays in the ${m.to}." else "$school now plays in the ${m.to} (from the ${m.from})."
        }
        return lines
    }

    // ---------- geography ----------

    private fun point(c: Career, id: String): Pair<Double, Double>? =
        pack.stateCenters[c.info(id).state]?.takeIf { it.size == 2 }?.let { it[0] to it[1] }

    fun center(c: Career, ids: Collection<String>): Pair<Double, Double>? {
        val pts = ids.mapNotNull { point(c, it) }
        if (pts.isEmpty()) return null
        return pts.map { it.first }.average() to pts.map { it.second }.average()
    }

    fun miles(c: Career, id: String, to: Pair<Double, Double>): Double {
        val p = point(c, id) ?: return 1500.0
        return miles(p, to)
    }

    fun miles(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
        val r = PI / 180
        val dLat = (b.first - a.first) * r
        val dLon = (b.second - a.second) * r
        val h = sin(dLat / 2).pow(2) + cos(a.first * r) * cos(b.first * r) * sin(dLon / 2).pow(2)
        return 2 * 3959 * asin(sqrt(h))
    }

    /**
     * A league's divisions with this career's members: schools that left drop out, newcomers join the division
     * closest to them, and the two sides are evened up by moving the school nearest the other side.
     */
    fun divisions(c: Career, conference: String, packDivisions: Map<String, List<String>>): Map<String, List<String>> {
        if (packDivisions.isEmpty()) return packDivisions
        val members = c.teamInfo.filter { it.conference == conference }.map { it.id }.filter { c.ts(it) != null }.toSet()
        val divs = packDivisions.mapValues { (_, ids) -> ids.filter { it in members }.toMutableList() }.toMutableMap()
        val placed = divs.values.flatten().toSet()
        if (members.all { it in placed } && placed.size == members.size) return divs
        for (id in members.filter { it !in placed }.sorted()) {
            val best = divs.entries.minByOrNull { (_, ids) -> center(c, ids)?.let { miles(c, id, it) + ids.size * 60.0 } ?: (ids.size * 60.0) }!!
            best.value += id
        }
        // Even the sides (at most one apart).
        repeat(members.size) {
            val big = divs.entries.maxBy { it.value.size }
            val small = divs.entries.minBy { it.value.size }
            if (big.value.size - small.value.size <= 1) return divs
            val target = center(c, small.value) ?: (0.0 to 0.0)
            val mover = big.value.minBy { miles(c, it, target) }
            big.value -= mover
            small.value += mover
        }
        return divs
    }
}
