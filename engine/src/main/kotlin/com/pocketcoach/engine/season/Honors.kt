package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.data.Names
import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Role
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt
import kotlin.random.Random

// ---------- saved data ----------

/** Someone who won something: a player (key "team|name|POS") or a coach (key "coach|team|ROLE"). Saved as one short string. */
@Serializable(with = HonoreePacked::class)
class Honoree(
    val key: String,
    val name: String,
    val teamId: String,
    /** Position label ("QB", "HC", "OC"...). */
    val pos: String,
    /** Class year label ("JR"), blank for coaches. */
    val year: String = "",
    /** Short stat line ("4,210 pass yds, 38 TD"). */
    val line: String = "",
    /** True when this is the user. */
    val you: Boolean = false,
)

@Serializable
class AwardResult(val award: Award, val winner: Honoree, val finalists: List<Honoree> = emptyList())

@Serializable
class HeismanVote(val who: Honoree, val first: Int, val second: Int, val third: Int) {
    val points get() = first * 3 + second * 2 + third
}

/** A spot on an All-America or all-conference team. Saved as one short string. */
@Serializable(with = TeamSpotPacked::class)
class TeamSpot(val team: Int, val slot: String, val who: Honoree)

@Serializable
class ConferenceHonors(
    val conference: String,
    val offensivePlayer: Honoree? = null,
    val defensivePlayer: Honoree? = null,
    val freshman: Honoree? = null,
    val coach: Honoree? = null,
    /** First team. Kept for the last 5 seasons (older ones are trimmed to keep saves small). */
    var team: List<TeamSpot> = emptyList(),
)

@Serializable
class LeaderSpot(val stat: Stat, val who: Honoree, val value: Int)

/** Everything handed out in one season. */
@Serializable
class SeasonHonors(
    val season: Int,
    val awards: MutableList<AwardResult> = mutableListOf(),
    val heisman: List<HeismanVote> = emptyList(),
    val allAmerica: List<TeamSpot> = emptyList(),
    val conferences: List<ConferenceHonors> = emptyList(),
    var leaders: List<LeaderSpot> = emptyList(),
    var champion: String = "",
)

@Serializable
enum class RecordScope(val label: String) { GAME("Single game"), SEASON("Single season"), CAREER("Career") }

/** Team records that aren't one player's. */
@Serializable
enum class TeamStat(val label: String, val scope: RecordScope) {
    WINS("Wins", RecordScope.SEASON), POINTS("Points scored", RecordScope.SEASON),
    GAME_POINTS("Points in a game", RecordScope.GAME), MARGIN("Margin of victory", RecordScope.GAME),
}

/**
 * A record set in this career. [book] is a team id, or [FBS] for the national book. Short field names keep saves small
 * (every school has its own book).
 */
@Serializable(with = RecordMarkPacked::class)
class RecordMark(
    val book: String,
    val scope: RecordScope,
    val stat: Stat? = null,
    val teamStat: TeamStat? = null,
    val value: Int,
    val holder: String,
    val holderTeam: String,
    val years: String,
    val detail: String = "",
) {
    companion object { const val FBS = "FBS" }
}

/** A player followed across seasons for career totals, the Ring of Honor and the Hall of Fame. Saved as one short string. */
@Serializable(with = LegacyPacked::class)
class Legacy(
    val key: String,
    val pos: Position,
    var firstSeason: Int,
    var lastSeason: Int,
    var year: ClassYear,
    val totals: IntArray = IntArray(Stat.entries.size),
    val honors: MutableList<String> = mutableListOf(),
    var heismans: Int = 0,
    var allAmericaFirst: Int = 0,
    var allAmerica: Int = 0,
    var nationalAwards: Int = 0,
    var allConference: Int = 0,
    var done: Boolean = false,
    /** Season the career ended (0 while still playing). */
    var finalSeason: Int = 0,
    var ringOfHonor: Boolean = false,
    var hallOfFame: Boolean = false,
    /** Last season whose stats were added to [totals]. */
    var totalsSeason: Int = 0,
) {
    val teamId get() = PlayerKeys.team(key)
    val name get() = PlayerKeys.name(key)
    val years get() = if (firstSeason == lastSeason) "$firstSeason" else "$firstSeason-${lastSeason % 100}"
}

@Serializable
class RingEntry(val teamId: String, val name: String, val pos: String, val years: String, val reason: String, val inducted: Int)

@Serializable
class HallEntry(val classOf: Int, val name: String, val teamId: String, val pos: String, val years: String, val resume: String, val you: Boolean = false)

@Serializable
class HonorsState(
    /** Real box scores of this season's user games (cleared when the season closes). */
    var userLines: MutableList<GameLine> = mutableListOf(),
    var seasons: MutableList<SeasonHonors> = mutableListOf(),
    var records: MutableList<RecordMark> = mutableListOf(),
    var legacies: MutableList<Legacy> = mutableListOf(),
    var ring: MutableList<RingEntry> = mutableListOf(),
    var hall: MutableList<HallEntry> = mutableListOf(),
    /** Seasons a player waits after his last season before Hall of Fame voters can pick him. */
    var hallWait: Int = 3,
    var announced: Int = 0,
    var closed: Int = 0,
    /** Teams the user has already been honored by (Ring of Honor as a coach). */
    var coachRings: MutableList<String> = mutableListOf(),
)

/** Real college football awards, in the order of the awards show. */
@Serializable
enum class Award(val label: String, val blurb: String, val coach: Boolean = false) {
    HEISMAN("Heisman Trophy", "Most outstanding player"),
    MAXWELL("Maxwell Award", "Player of the year"),
    WALTER_CAMP("Walter Camp Award", "Player of the year"),
    OBRIEN("Davey O'Brien Award", "Best quarterback"),
    UNITAS("Johnny Unitas Golden Arm", "Best senior quarterback"),
    DOAK_WALKER("Doak Walker Award", "Best running back"),
    BILETNIKOFF("Biletnikoff Award", "Best receiver"),
    MACKEY("John Mackey Award", "Best tight end"),
    OUTLAND("Outland Trophy", "Best interior lineman"),
    JOE_MOORE("Joe Moore Award", "Best offensive line (unit)"),
    BEDNARIK("Chuck Bednarik Award", "Defensive player of the year"),
    NAGURSKI("Bronko Nagurski Trophy", "Best defensive player"),
    LOMBARDI("Lombardi Award", "Best lineman or linebacker"),
    HENDRICKS("Ted Hendricks Award", "Best defensive end"),
    BUTKUS("Butkus Award", "Best linebacker"),
    THORPE("Jim Thorpe Award", "Best defensive back"),
    GROZA("Lou Groza Award", "Best kicker"),
    RAY_GUY("Ray Guy Award", "Best punter"),
    FRESHMAN("Shaun Alexander Freshman of the Year", "Best freshman"),
    AP_COACH("AP Coach of the Year", "Head coach", true),
    ROBINSON("Eddie Robinson Coach of the Year", "Head coach (writers)", true),
    BRYANT("Paul \"Bear\" Bryant Award", "Head coach", true),
    CAMP_COACH("Walter Camp Coach of the Year", "Head coach", true),
    BROYLES("Broyles Award", "Best assistant coach", true),
}

/** Real history shipped in the data pack (history.json). */
@Serializable
class PackHistory(val heisman: List<PackHeisman> = emptyList(), val nationalRecords: List<PackRecord> = emptyList())

@Serializable
class PackHeisman(val year: Int, val name: String, val school: String, val pos: String, val teamId: String = "")

@Serializable
class PackRecord(val scope: RecordScope, val stat: Stat, val value: Int, val holder: String, val school: String, val years: String, val teamIds: List<String> = emptyList())

/** A record as shown in a record book: real history or set in this career. */
class BookLine(val label: String, val value: Int, val holder: String, val team: String, val years: String, val detail: String, val real: Boolean, val inCareer: Boolean)

/**
 * Awards, All-Americans, all-conference teams, record books, Rings of Honor and the Hall of Fame,
 * following docs/design/season-and-career.md ("Honors and history").
 */
object Honors {
    private val json = Json { ignoreUnknownKeys = true }
    val history: PackHistory by lazy {
        DataPackLoader.text("history.json")?.let { json.decodeFromString(PackHistory.serializer(), it) } ?: PackHistory()
    }

    fun state(c: Career): HonorsState = c.honors

    // ---------- scoring ----------

    private fun prod(r: StatRow): Double = when (r.pos) {
        Position.QB -> r[Stat.PASS_YDS] / 20.0 + r[Stat.PASS_TD] * 4 - r[Stat.INT_THROWN] * 2 + r[Stat.RUSH_YDS] / 10.0 + r[Stat.RUSH_TD] * 6
        Position.RB -> r[Stat.RUSH_YDS] / 10.0 + r[Stat.RUSH_TD] * 6 + r[Stat.REC_YDS] / 10.0 + r[Stat.REC_TD] * 6 + r[Stat.REC] * 0.5
        Position.WR, Position.TE -> r[Stat.REC_YDS] / 10.0 + r[Stat.REC_TD] * 6 + r[Stat.REC] * 0.5 + r[Stat.RUSH_YDS] / 10.0
        Position.DL -> r[Stat.SACKS] * 6.0 + r[Stat.TACKLES] * 0.7 + r[Stat.DEF_INT] * 6
        Position.LB -> r[Stat.TACKLES] * 1.0 + r[Stat.SACKS] * 5 + r[Stat.DEF_INT] * 7
        Position.CB, Position.S -> r[Stat.DEF_INT] * 10.0 + r[Stat.TACKLES] * 0.8 + r[Stat.SACKS] * 5
        else -> 0.0
    }

    private fun teamFactor(c: Career, teamId: String): Double {
        val ts = c.ts(teamId) ?: return 0.8
        val gp = (ts.wins + ts.losses).coerceAtLeast(1)
        return 0.72 + ts.wins.toDouble() / gp * 0.38 + when (ts.rank) { in 1..5 -> 0.14; in 6..12 -> 0.09; in 13..25 -> 0.04; else -> 0.0 } +
            (if (teamId in c.playoffSeeds) 0.04 else 0.0)
    }

    private fun isDefense(p: Position) = p == Position.DL || p == Position.LB || p == Position.CB || p == Position.S

    /** Heisman-style "most outstanding player" score. */
    private fun starScore(c: Career, r: StatRow): Double {
        val mult = when (r.pos) { Position.QB, Position.RB -> 1.0; Position.WR -> 0.93; Position.TE -> 0.75; else -> 0.5 }
        return prod(r) * teamFactor(c, r.teamId) * mult + r.ovr * 0.8
    }

    private fun positionScore(c: Career, r: StatRow): Double = prod(r) * (0.8 + teamFactor(c, r.teamId) * 0.25) + r.ovr * 1.6

    private fun defenseScore(c: Career, r: StatRow): Double {
        val norm = when (r.pos) { Position.DL -> 1.35; Position.LB -> 1.0; Position.CB -> 1.4; Position.S -> 1.15; else -> 0.0 }
        return prod(r) * norm * (0.8 + teamFactor(c, r.teamId) * 0.25) + r.ovr * 1.6
    }

    /** Linemen, kickers and punters have no stats here: talent plus how the team did. */
    private fun noStatScore(c: Career, teamId: String, p: Player): Double {
        val ts = c.ts(teamId) ?: return p.overall * 3.0
        val gp = (ts.wins + ts.losses).coerceAtLeast(1)
        val ppg = ts.pointsFor.toDouble() / gp
        return p.overall * 3.0 + ts.wins * 1.5 + when (p.position) { Position.OL -> ppg * 0.6; Position.K -> ppg * 0.3; else -> 0.0 }
    }

    private fun statLine(r: StatRow): String {
        fun n(v: Int) = "%,d".format(v)
        return when (r.pos) {
            Position.QB -> "${n(r[Stat.PASS_YDS])} pass yds, ${r[Stat.PASS_TD]} TD, ${r[Stat.INT_THROWN]} INT" +
                (if (r[Stat.RUSH_YDS] >= 300) ", ${n(r[Stat.RUSH_YDS])} rush yds" else "")
            Position.RB -> "${n(r[Stat.RUSH_YDS])} rush yds, ${r[Stat.RUSH_TD]} TD" + (if (r[Stat.REC] >= 15) ", ${r[Stat.REC]} rec" else "")
            Position.WR, Position.TE -> "${r[Stat.REC]} rec, ${n(r[Stat.REC_YDS])} yds, ${r[Stat.REC_TD]} TD"
            Position.DL -> "${r[Stat.SACKS]} sacks, ${r[Stat.TACKLES]} tackles"
            Position.LB -> "${r[Stat.TACKLES]} tackles, ${r[Stat.SACKS]} sacks" + (if (r[Stat.DEF_INT] > 0) ", ${r[Stat.DEF_INT]} INT" else "")
            else -> "${r[Stat.DEF_INT]} INT, ${r[Stat.TACKLES]} tackles"
        }
    }

    fun honoree(c: Career, r: StatRow) = Honoree(r.key, r.name, r.teamId, r.pos.label, r.year.label, statLine(r), you = false)

    private fun honoree(c: Career, teamId: String, p: Player, line: String = "${p.overall} overall"): Honoree =
        Honoree(PlayerKeys.of(teamId, p), p.name, teamId, p.position.label, p.year.label, line)

    // ---------- coaches ----------

    /** A coach's name: you, your own staff, or a made-up (but consistent) coach at a computer school. */
    fun coachName(c: Career, teamId: String, role: Role): Pair<String, Boolean> {
        if (teamId == c.userTeamId) {
            if (c.role == role) return "You" to true
            Staff.coach(c, role)?.let { return it.name to false }
        }
        val rng = Random(c.worldSeed xor (teamId.hashCode().toLong() * 31 + role.ordinal))
        return "${Names.first[rng.nextInt(Names.first.size)]} ${Names.last[rng.nextInt(Names.last.size)]}" to false
    }

    private fun coachHonoree(c: Career, teamId: String, role: Role, line: String): Honoree {
        val (name, you) = coachName(c, teamId, role)
        return Honoree("coach|$teamId|${role.name}", name, teamId, role.label, "", line, you)
    }

    private fun expectedWins(c: Career, ts: TeamSeason): Double {
        val avg = c.teams.map { if (it.rating > 0) it.rating else 75 }.average()
        val gp = (ts.wins + ts.losses).coerceAtLeast(1)
        return ((6.5 + ((if (ts.rating > 0) ts.rating else 75) - avg) * 0.42) * gp / 12.0).coerceIn(1.0, gp - 0.5)
    }

    private fun coachScore(c: Career, ts: TeamSeason, rng: Random): Double =
        ts.wins - expectedWins(c, ts) + (if (ts.confChampion) 1.5 else 0.0) + (if (ts.id in c.playoffSeeds) 1.0 else 0.0) +
            (if (ts.rank in 1..10) 1.0 else 0.0) + rng.nextDouble() * 1.2

    // ---------- the awards show (after the conference title games) ----------

    private val allAmericaSlots = listOf(
        Position.QB to 1, Position.RB to 2, Position.WR to 3, Position.TE to 1, Position.OL to 5, Position.K to 1,
        Position.DL to 4, Position.LB to 3, Position.CB to 2, Position.S to 2, Position.P to 1,
    )

    private class Candidates(val rows: List<StatRow>, val noStat: List<Triple<String, Player, Double>>)

    private fun candidates(c: Career, table: SeasonTable): Candidates {
        val rows = table.rows.values.filter { it.games > 0 && c.ts(it.teamId) != null }
        val noStat = mutableListOf<Triple<String, Player, Double>>()
        for (t in c.teams) {
            val team = NationalStats.lineup(c, t.id) ?: continue
            (team.ol + listOf(team.kicker, team.punter)).forEach { p -> noStat += Triple(t.id, p, noStatScore(c, t.id, p)) }
        }
        return Candidates(rows, noStat)
    }

    /** Ranked candidates at a position (stat players by position score, linemen and specialists by talent and team). */
    private fun ranked(c: Career, cand: Candidates, pos: Position, filter: (String) -> Boolean = { true }): List<Honoree> =
        if (pos == Position.OL || pos == Position.K || pos == Position.P) {
            cand.noStat.filter { it.second.position == pos && filter(it.first) }.sortedByDescending { it.third }.map { honoree(c, it.first, it.second) }
        } else {
            val rows = cand.rows.filter { it.pos == pos && filter(it.teamId) }
            (if (isDefense(pos)) rows.sortedByDescending { defenseScore(c, it) } else rows.sortedByDescending { positionScore(c, it) }).map { honoree(c, it) }
        }

    private fun pickTeams(c: Career, cand: Candidates, teams: Int, filter: (String) -> Boolean): List<TeamSpot> {
        val out = mutableListOf<TeamSpot>()
        for ((pos, n) in allAmericaSlots) {
            val list = ranked(c, cand, pos, filter)
            for (team in 1..teams) list.drop((team - 1) * n).take(n).forEach { out += TeamSpot(team, pos.label, it) }
        }
        return out
    }

    /** Leaders now, for the "Heisman watch" during the season. */
    fun heismanWatch(c: Career, n: Int = 5): List<Honoree> {
        val t = NationalStats.table(c)
        return t.rows.values.filter { c.ts(it.teamId) != null }.sortedByDescending { starScore(c, it) }.take(n).map { honoree(c, it) }
    }

    /** Hand out the season's awards. Real ceremonies happen in December, after the conference title games. */
    fun announceAwards(c: Career) {
        val st = state(c)
        if (st.announced >= c.season) return
        st.announced = c.season
        val table = NationalStats.table(c)
        val cand = candidates(c, table)
        val rng = Random(c.worldSeed + c.season * 4243L)
        val rows = cand.rows
        val result = SeasonHonors(c.season)

        fun noisy(s: Double) = s * (0.94 + rng.nextDouble() * 0.12)
        fun award(a: Award, list: List<Honoree>) { if (list.isNotEmpty()) result.awards += AwardResult(a, list.first(), list.take(3)) }
        fun byScore(filter: (StatRow) -> Boolean, score: (StatRow) -> Double): List<Honoree> =
            rows.filter(filter).map { it to noisy(score(it)) }.sortedByDescending { it.second }.map { honoree(c, it.first) }

        // Heisman: top 10 in the voting; points are 3-2-1 from about 870 ballots.
        val heis = rows.map { it to starScore(c, it) }.sortedByDescending { it.second }.take(10)
        val votes = if (heis.isEmpty()) emptyList() else {
            // 870 ballots, each naming a 1st, 2nd and 3rd choice (3-2-1 points), leaning on how good each season was.
            val top = heis.first().second
            val weight = heis.map { kotlin.math.exp((it.second - top) / (top * 0.07)) }
            val tally = Array(heis.size) { IntArray(3) }
            val ballotRng = Random(rng.nextLong())
            repeat(870) {
                val left = heis.indices.toMutableList()
                for (place in 0..2) {
                    if (left.isEmpty()) break
                    var roll = ballotRng.nextDouble() * left.sumOf { weight[it] }
                    val pick = left.firstOrNull { roll -= weight[it]; roll <= 0 } ?: left.last()
                    tally[pick][place]++
                    left.remove(pick)
                }
            }
            heis.mapIndexed { i, (r, _) -> HeismanVote(honoree(c, r), tally[i][0], tally[i][1], tally[i][2]) }.sortedByDescending { it.points }
        }
        if (votes.isNotEmpty()) result.awards += AwardResult(Award.HEISMAN, votes.first().who, votes.take(if (votes.size > 3 && votes[3].points > votes[0].points * 0.4) 4 else 3).map { it.who })
        award(Award.MAXWELL, byScore({ true }) { starScore(c, it) })
        award(Award.WALTER_CAMP, byScore({ true }) { starScore(c, it) })
        award(Award.OBRIEN, byScore({ it.pos == Position.QB }) { positionScore(c, it) })
        award(Award.UNITAS, byScore({ it.pos == Position.QB && it.year == ClassYear.SR }) { positionScore(c, it) })
        award(Award.DOAK_WALKER, byScore({ it.pos == Position.RB }) { positionScore(c, it) })
        award(Award.BILETNIKOFF, byScore({ it.pos == Position.WR || it.pos == Position.TE }) { positionScore(c, it) * (if (it.pos == Position.TE) 0.85 else 1.0) })
        award(Award.MACKEY, byScore({ it.pos == Position.TE }) { positionScore(c, it) })
        // Outland: interior linemen on either side of the ball, by talent and team.
        val interior = (cand.noStat.filter { it.second.position == Position.OL }.map { honoree(c, it.first, it.second) to noisy(it.third) } +
            rows.filter { it.pos == Position.DL }.map { r -> honoree(c, r) to noisy(r.ovr * 3.0 + r[Stat.TACKLES] * 0.3 + (c.ts(r.teamId)?.wins ?: 0) * 1.5) })
            .sortedByDescending { it.second }.map { it.first }
        award(Award.OUTLAND, interior)
        // Joe Moore Award: an offensive line as a unit.
        val lines = c.teams.mapNotNull { t ->
            val team = NationalStats.lineup(c, t.id) ?: return@mapNotNull null
            val gp = (t.wins + t.losses).coerceAtLeast(1)
            Triple(t.id, team.ol.map { it.overall }.average(), noisy(team.ol.map { it.overall }.average() * 3 + t.pointsFor.toDouble() / gp + t.wins * 1.5))
        }.sortedByDescending { it.third }
        if (lines.isNotEmpty()) {
            val l = lines.take(3).map { (id, ovr, _) -> Honoree("unit|$id|OL", "${c.info(id).school} offensive line", id, "OL", "", "line average ${ovr.roundToInt()} overall") }
            result.awards += AwardResult(Award.JOE_MOORE, l.first(), l)
        }
        award(Award.BEDNARIK, byScore({ isDefense(it.pos) }) { defenseScore(c, it) })
        award(Award.NAGURSKI, byScore({ isDefense(it.pos) }) { defenseScore(c, it) })
        award(Award.LOMBARDI, byScore({ it.pos == Position.DL || it.pos == Position.LB }) { defenseScore(c, it) })
        award(Award.HENDRICKS, byScore({ it.pos == Position.DL }) { it[Stat.SACKS] * 8.0 + defenseScore(c, it) * 0.5 })
        award(Award.BUTKUS, byScore({ it.pos == Position.LB }) { defenseScore(c, it) })
        award(Award.THORPE, byScore({ it.pos == Position.CB || it.pos == Position.S }) { defenseScore(c, it) })
        fun specialist(pos: Position) = cand.noStat.filter { it.second.position == pos }.map { it to noisy(it.third) }.sortedByDescending { it.second }.map { honoree(c, it.first.first, it.first.second) }
        award(Award.GROZA, specialist(Position.K))
        award(Award.RAY_GUY, specialist(Position.P))
        award(Award.FRESHMAN, byScore({ it.year == ClassYear.FR }) { starScore(c, it) * (if (isDefense(it.pos)) 1.5 else 1.0) })

        // Coaches.
        val coachRng = Random(rng.nextLong())
        for (a in listOf(Award.AP_COACH, Award.ROBINSON, Award.BRYANT, Award.CAMP_COACH)) {
            val ranked = c.teams.map { it to coachScore(c, it, coachRng) }.sortedByDescending { it.second }.take(3)
            val list = ranked.map { (ts, _) -> coachHonoree(c, ts.id, Role.HC, "${ts.wins}-${ts.losses}${if (ts.rank in 1..25) ", No. ${ts.rank}" else ""}") }
            if (list.isNotEmpty()) result.awards += AwardResult(a, list.first(), list)
        }
        // Broyles: best assistant. Coordinators of good teams, judged by their side of the ball.
        val asst = c.teams.filter { it.rank in 1..30 || it.id == c.userTeamId }.flatMap { ts ->
            val gp = (ts.wins + ts.losses).coerceAtLeast(1)
            val ppg = ts.pointsFor.toDouble() / gp
            val papg = ts.pointsAgainst.toDouble() / gp
            listOf(
                Triple(ts, Role.OC, (ppg - 28) * 0.5 + ts.wins + coachRng.nextDouble() * 2),
                Triple(ts, Role.DC, (24 - papg) * 0.6 + ts.wins + coachRng.nextDouble() * 2),
            )
        }.sortedByDescending { it.third }.take(3).map { (ts, role, _) ->
            val gp = (ts.wins + ts.losses).coerceAtLeast(1)
            val line = if (role == Role.OC) "%.1f points per game".format(ts.pointsFor.toDouble() / gp) else "%.1f points allowed per game".format(ts.pointsAgainst.toDouble() / gp)
            coachHonoree(c, ts.id, role, line)
        }
        if (asst.isNotEmpty()) result.awards += AwardResult(Award.BROYLES, asst.first(), asst)

        val allAmerica = pickTeams(c, cand, 3) { true }
        val confs = c.teamInfo.filter { c.ts(it.id) != null }.map { it.conference }.distinct().filter { it != "Independent" }.sorted()
        val conferences = confs.map { conf ->
            val inConf: (String) -> Boolean = { c.info(it).conference == conf }
            val confRows = rows.filter { inConf(it.teamId) }
            val coach = c.teams.filter { inConf(it.id) }.maxByOrNull { coachScore(c, it, coachRng) }
            ConferenceHonors(
                conference = conf,
                offensivePlayer = confRows.filter { !isDefense(it.pos) }.maxByOrNull { starScore(c, it) }?.let { honoree(c, it) },
                defensivePlayer = confRows.filter { isDefense(it.pos) }.maxByOrNull { defenseScore(c, it) }?.let { honoree(c, it) },
                freshman = confRows.filter { it.year == ClassYear.FR }.maxByOrNull { starScore(c, it) * (if (isDefense(it.pos)) 1.5 else 1.0) }?.let { honoree(c, it) },
                coach = coach?.let { coachHonoree(c, it.id, Role.HC, "${it.wins}-${it.losses}, ${it.confWins}-${it.confLosses} in conference") },
                team = pickTeams(c, cand, 1, inConf),
            )
        }
        val done = SeasonHonors(c.season, result.awards, votes, allAmerica, conferences)
        st.seasons.removeAll { it.season == c.season }
        st.seasons += done

        // Credit players' legacies and tell the user.
        for (a in done.awards) if (!a.award.coach && a.award != Award.JOE_MOORE) credit(c, a.winner, "${c.season} ${a.award.label}", national = true, heisman = a.award == Award.HEISMAN)
        for (s in allAmerica) credit(c, s.who, "${c.season} All-America (${ordinal(s.team)} team)", aa = s.team)
        for (ch in conferences) for (s in ch.team.filter { it.team == 1 }) credit(c, s.who, "${c.season} All-${ch.conference} (1st team)", allConf = true)
        val heisman = done.awards.firstOrNull { it.award == Award.HEISMAN }?.winner
        if (heisman != null) c.news.add(0, "Heisman Trophy: ${heisman.name} (${heisman.pos}, ${c.info(heisman.teamId).school}) wins college football's top award.")
        val ours = done.awards.filter { it.winner.teamId == c.userTeamId && it.award != Award.HEISMAN }
        if (ours.isNotEmpty()) c.news.add(0, "Awards: " + ours.joinToString("; ") { "${it.winner.name} wins the ${it.award.label}" } + ".")
        val aa = allAmerica.count { it.who.teamId == c.userTeamId }
        if (aa > 0) c.news.add(0, "$aa of your players made the All-America teams (${allAmerica.count { it.who.teamId == c.userTeamId && it.team == 1 }} on the first team).")
    }

    fun ordinal(n: Int) = when (n) { 1 -> "1st"; 2 -> "2nd"; 3 -> "3rd"; else -> "${n}th" }

    private fun legacy(c: Career, key: String, pos: Position, year: ClassYear): Legacy {
        val st = state(c)
        return st.legacies.firstOrNull { it.key == key && !it.done } ?: Legacy(key, pos, c.season, c.season, year).also { st.legacies += it }
    }

    private fun credit(c: Career, h: Honoree, text: String, national: Boolean = false, heisman: Boolean = false, aa: Int = 0, allConf: Boolean = false) {
        if (h.key.startsWith("coach|") || h.key.startsWith("unit|")) return
        val pos = Position.entries.firstOrNull { it.label == h.pos } ?: return
        val year = ClassYear.entries.firstOrNull { it.label == h.year } ?: ClassYear.FR
        val l = legacy(c, h.key, pos, year)
        if (text !in l.honors) l.honors += text
        if (national) l.nationalAwards++
        if (heisman) l.heismans++
        if (aa == 1) l.allAmericaFirst++
        if (aa > 0) l.allAmerica++
        if (allConf) l.allConference++
    }

    // ---------- records ----------

    fun realNational(scope: RecordScope, stat: Stat): PackRecord? = history.nationalRecords.firstOrNull { it.scope == scope && it.stat == stat }

    private fun current(c: Career, book: String, scope: RecordScope, stat: Stat?, teamStat: TeamStat?): RecordMark? =
        state(c).records.firstOrNull { it.book == book && it.scope == scope && it.stat == stat && it.teamStat == teamStat }

    /** The value to beat in a book: this career's record, else the real one. */
    fun toBeat(c: Career, book: String, scope: RecordScope, stat: Stat): Int {
        val mine = current(c, book, scope, stat, null)?.value ?: 0
        val real = if (book == RecordMark.FBS) realNational(scope, stat)?.value ?: 0
        else history.nationalRecords.filter { it.scope == scope && it.stat == stat && book in it.teamIds }.maxOfOrNull { it.value } ?: 0
        return maxOf(mine, real)
    }

    /** Set a record if [value] beats it. Returns true when it did. */
    private fun offer(c: Career, book: String, scope: RecordScope, stat: Stat?, teamStat: TeamStat?, value: Int, holder: String, holderTeam: String, years: String, detail: String): Boolean {
        val beat = if (stat != null) toBeat(c, book, scope, stat) else current(c, book, scope, null, teamStat)?.value ?: 0
        if (value <= beat || value <= 0) return false
        val st = state(c)
        st.records.removeAll { it.book == book && it.scope == scope && it.stat == stat && it.teamStat == teamStat }
        st.records += RecordMark(book, scope, stat, teamStat, value, holder, holderTeam, years, detail)
        return true
    }

    /** A record the user's team set in the game just played, for a headline right away. */
    fun recordWatch(c: Career, week: Int): List<String> {
        val news = mutableListOf<String>()
        val lines = state(c).userLines.filter { it.week == week && PlayerKeys.team(it.key) == c.userTeamId }
        for (l in lines) for (s in Stat.RECORDS) {
            val v = l.v[s.ordinal]
            if (v <= 0) continue
            val name = PlayerKeys.name(l.key)
            when {
                v > toBeat(c, RecordMark.FBS, RecordScope.GAME, s) && toBeat(c, RecordMark.FBS, RecordScope.GAME, s) > 0 -> news += "NATIONAL RECORD! $name: $v ${s.label.lowercase()} in one game."
                v > toBeat(c, c.userTeamId, RecordScope.GAME, s) && current(c, c.userTeamId, RecordScope.GAME, s, null) != null -> news += "School record: $name, $v ${s.label.lowercase()} in one game."
            }
        }
        return news
    }

    private fun opponentText(c: Career, oppId: String, week: Int) = "vs ${c.info(oppId).school}, week $week"

    // ---------- closing the season (after the national championship) ----------

    fun closeSeason(c: Career) {
        val st = state(c)
        if (st.closed >= c.season) return
        if (st.announced < c.season) announceAwards(c)
        st.closed = c.season
        val table = NationalStats.table(c)
        val season = c.season
        val news = mutableListOf<String>()
        val honors = st.seasons.firstOrNull { it.season == season }
        honors?.champion = c.champion ?: ""
        honors?.leaders = Stat.RECORDS.flatMap { s -> table.leaders(s, 5).map { LeaderSpot(s, honoree(c, it), it[s]) } }

        // Single-game records.
        for ((k, m) in table.teamBests) {
            val (teamId, stat) = k
            val name = PlayerKeys.name(m.key)
            val detail = opponentText(c, m.oppId, m.week)
            if (offer(c, teamId, RecordScope.GAME, stat, null, m.value, name, teamId, "$season", detail) && teamId == c.userTeamId) Unit
            if (offer(c, RecordMark.FBS, RecordScope.GAME, stat, null, m.value, name, teamId, "$season", detail)) news += "National record: $name (${c.info(teamId).school}), ${m.value} ${stat.label.lowercase()} in one game."
        }
        for (m in table.teamPoints.values) {
            offer(c, m.teamId, RecordScope.GAME, null, TeamStat.GAME_POINTS, m.points, c.info(m.teamId).school, m.teamId, "$season", opponentText(c, m.oppId, m.week))
            offer(c, RecordMark.FBS, RecordScope.GAME, null, TeamStat.GAME_POINTS, m.points, c.info(m.teamId).school, m.teamId, "$season", opponentText(c, m.oppId, m.week))
        }
        for (m in table.teamMargins.values) {
            offer(c, m.teamId, RecordScope.GAME, null, TeamStat.MARGIN, m.margin, c.info(m.teamId).school, m.teamId, "$season", opponentText(c, m.oppId, m.week))
            offer(c, RecordMark.FBS, RecordScope.GAME, null, TeamStat.MARGIN, m.margin, c.info(m.teamId).school, m.teamId, "$season", opponentText(c, m.oppId, m.week))
        }
        // Single-season records.
        val byTeam = table.rows.values.filter { c.ts(it.teamId) != null }.groupBy { it.teamId }
        for ((teamId, rows) in byTeam) for (s in Stat.RECORDS) {
            val best = rows.maxByOrNull { it[s] } ?: continue
            val schoolBefore = current(c, teamId, RecordScope.SEASON, s, null)
            if (offer(c, teamId, RecordScope.SEASON, s, null, best[s], best.name, teamId, "$season", "") && teamId == c.userTeamId && schoolBefore != null)
                news += "School record: ${best.name}, ${"%,d".format(best[s])} ${s.label.lowercase()} this season."
            if (offer(c, RecordMark.FBS, RecordScope.SEASON, s, null, best[s], best.name, teamId, "$season", ""))
                news += "National record: ${best.name} (${c.info(teamId).school}), ${"%,d".format(best[s])} ${s.label.lowercase()} in a season."
        }
        for (t in c.teams) {
            offer(c, t.id, RecordScope.SEASON, null, TeamStat.WINS, t.wins, c.info(t.id).school, t.id, "$season", "${t.wins}-${t.losses}")
            offer(c, t.id, RecordScope.SEASON, null, TeamStat.POINTS, t.pointsFor, c.info(t.id).school, t.id, "$season", "")
            offer(c, RecordMark.FBS, RecordScope.SEASON, null, TeamStat.WINS, t.wins, c.info(t.id).school, t.id, "$season", "${t.wins}-${t.losses}")
            offer(c, RecordMark.FBS, RecordScope.SEASON, null, TeamStat.POINTS, t.pointsFor, c.info(t.id).school, t.id, "$season", "")
        }

        // Careers: follow every notable player (top 80 nationally in a category, honored, or on your team).
        val notable = HashSet<String>()
        for (s in Stat.RECORDS) table.leaders(s, 80).forEach { notable += it.key }
        table.rows.values.filter { it.teamId == c.userTeamId }.forEach { notable += it.key }
        st.legacies.filter { !it.done }.forEach { notable += it.key }
        for (key in notable) {
            val r = table.rows[key] ?: continue
            val l = legacy(c, key, r.pos, r.year)
            if (l.totalsSeason == season) continue
            for (i in r.v.indices) l.totals[i] += r.v[i]
            l.totalsSeason = season
            l.lastSeason = season
            l.year = r.year
        }
        // Career records (active players count too, like real record books).
        for (l in st.legacies.filter { it.lastSeason == season }) for (s in Stat.RECORDS) {
            val v = l.totals[s.ordinal]
            if (v <= 0) continue
            val before = current(c, l.teamId, RecordScope.CAREER, s, null)
            if (offer(c, l.teamId, RecordScope.CAREER, s, null, v, l.name, l.teamId, l.years, "") && l.teamId == c.userTeamId && before != null && l.year == ClassYear.SR)
                news += "School record: ${l.name} finishes with ${"%,d".format(v)} career ${s.label.lowercase()}."
            if (offer(c, RecordMark.FBS, RecordScope.CAREER, s, null, v, l.name, l.teamId, l.years, ""))
                news += "National record: ${l.name} (${c.info(l.teamId).school}) now has ${"%,d".format(v)} career ${s.label.lowercase()}."
        }
        // Careers end: seniors this season, and anyone who left (early to the NFL, the portal) before it.
        for (l in st.legacies.filter { !it.done }) {
            if ((l.lastSeason == season && l.year == ClassYear.SR) || l.lastSeason < season) {
                l.done = true
                l.finalSeason = l.lastSeason
                ringOfHonor(c, l)?.let { if (l.teamId == c.userTeamId) news += it }
            }
        }
        news += hallOfFameClass(c, season + 1)
        // Forget role players who never did anything worth remembering, to keep the save small.
        st.legacies.removeAll { it.done && it.honors.isEmpty() && !holdsRecord(c, it) }
        st.userLines.clear()
        st.seasons.filter { it.season <= season - 5 }.forEach { old -> old.conferences.forEach { it.team = emptyList() } }
        c.news.addAll(0, news.distinct().take(8))
    }

    private fun holdsRecord(c: Career, l: Legacy) = state(c).records.any { it.holder == l.name && it.holderTeam == l.teamId && it.scope == RecordScope.CAREER }

    private fun schoolCareerRecords(c: Career, l: Legacy) =
        state(c).records.filter { it.book == l.teamId && it.scope == RecordScope.CAREER && it.holder == l.name && it.holderTeam == l.teamId }

    /** A school honors its greats when their careers end. */
    private fun ringOfHonor(c: Career, l: Legacy): String? {
        val records = schoolCareerRecords(c, l).size
        val worthy = l.heismans > 0 || l.allAmericaFirst >= 2 || (l.allAmericaFirst >= 1 && (l.nationalAwards >= 1 || records >= 1)) ||
            l.nationalAwards >= 2 || (records >= 2 && l.allAmerica >= 1)
        if (!worthy || l.ringOfHonor) return null
        l.ringOfHonor = true
        val reason = buildList {
            if (l.heismans > 0) add(if (l.heismans > 1) "${l.heismans}x Heisman Trophy" else "Heisman Trophy")
            if (l.allAmericaFirst > 0) add("${l.allAmericaFirst}x first-team All-American")
            if (l.nationalAwards - l.heismans > 0) add("${l.nationalAwards - l.heismans} national awards")
            if (records > 0) add("$records school career records")
        }.joinToString(", ")
        state(c).ring += RingEntry(l.teamId, l.name, l.pos.label, l.years, reason, c.season)
        return "${c.info(l.teamId).school} adds ${l.name} to its Ring of Honor."
    }

    /** You join a school's Ring of Honor as a coach after a great run there. */
    fun coachRing(c: Career) {
        val st = state(c)
        val stints = c.history.groupBy { it.teamId }
        for ((teamId, seasons) in stints) {
            if (teamId in st.coachRings) continue
            val titles = seasons.count { it.finish == "National champion" }
            val hc = seasons.filter { it.role == Role.HC }
            val wins = hc.sumOf { it.wins }; val losses = hc.sumOf { it.losses }
            val worthy = (titles >= 1 && hc.isNotEmpty()) || (hc.size >= 8 && wins >= (wins + losses) * 0.65)
            if (!worthy) continue
            st.coachRings += teamId
            val years = "${seasons.minOf { it.season }}-${seasons.maxOf { it.season } % 100}"
            val reason = (if (titles > 0) "$titles national title${if (titles > 1) "s" else ""}, " else "") + "$wins-$losses as head coach"
            st.ring += RingEntry(teamId, "You (head coach)", "HC", years, reason, c.season)
            c.news.add(0, "${c.info(teamId).school} puts you in its Ring of Honor.")
        }
    }

    /**
     * The College Football Hall of Fame's real rule: first-team All-Americans only, chosen some seasons after their
     * career ends ([HonorsState.hallWait]). Up to 6 players a year.
     */
    private fun hallOfFameClass(c: Career, classOf: Int): List<String> {
        val st = state(c)
        val eligible = st.legacies.filter { it.done && !it.hallOfFame && it.allAmericaFirst >= 1 && classOf - it.finalSeason > st.hallWait }
        val picked = eligible.map { it to (it.heismans * 60 + it.allAmericaFirst * 30 + (it.nationalAwards - it.heismans) * 18 + it.allAmerica * 6 + schoolCareerRecords(c, it).size * 8) }
            .filter { it.second >= 45 }.sortedByDescending { it.second }.take(6).map { it.first }
        val news = mutableListOf<String>()
        for (l in picked) {
            l.hallOfFame = true
            val resume = buildList {
                if (l.heismans > 0) add("Heisman Trophy ${l.honors.filter { "Heisman" in it }.joinToString(", ") { it.take(4) }}")
                add("${l.allAmericaFirst}x first-team All-American")
                if (l.nationalAwards - l.heismans > 0) add("${l.nationalAwards - l.heismans} national awards")
            }.joinToString(", ")
            st.hall += HallEntry(classOf, l.name, l.teamId, l.pos.label, l.years, resume)
            if (l.teamId == c.userTeamId || c.history.any { it.teamId == l.teamId && it.season in l.firstSeason..l.lastSeason }) news += "Hall of Fame: ${l.name} (${c.info(l.teamId).school}), who played for you, is in the class of $classOf."
        }
        if (picked.isNotEmpty() && news.isEmpty()) news += "College Football Hall of Fame class of $classOf: ${picked.joinToString(", ") { it.name }}."
        return news
    }

    /** The real coaching rule (10 seasons as head coach, 100 games, .600 winning percentage), for the Hall of Fame screen. */
    class CoachResume(val seasons: Int, val games: Int, val pct: Double, val titles: Int) {
        val meets get() = seasons >= 10 && games >= 100 && pct >= 0.6
    }

    fun coachResume(c: Career): CoachResume {
        val hc = c.history.filter { it.role == Role.HC }
        val w = hc.sumOf { it.wins }; val l = hc.sumOf { it.losses }
        return CoachResume(hc.size, w + l, if (w + l == 0) 0.0 else w.toDouble() / (w + l), hc.count { it.finish == "National champion" })
    }

    // ---------- record books for the screens ----------

    /** A book's lines for one scope: every player category and team category, real history first where it still stands. */
    fun book(c: Career, book: String, scope: RecordScope): List<BookLine> {
        val out = mutableListOf<BookLine>()
        for (s in Stat.RECORDS) {
            val mine = current(c, book, scope, s, null)
            val real = if (book == RecordMark.FBS) realNational(scope, s)
            else history.nationalRecords.filter { it.scope == scope && it.stat == s && book in it.teamIds }.maxByOrNull { it.value }
            when {
                mine != null && (real == null || mine.value > real.value) -> out += BookLine(s.label, mine.value, mine.holder, c.info(mine.holderTeam).school, mine.years, mine.detail, false, true)
                real != null -> out += BookLine(s.label, real.value, real.holder, real.school, real.years, if (book != RecordMark.FBS) "National record" else "", true, false)
            }
        }
        for (t in TeamStat.entries.filter { it.scope == scope }) {
            val mine = current(c, book, scope, null, t) ?: continue
            out += BookLine(t.label, mine.value, mine.holder, c.info(mine.holderTeam).school, mine.years, mine.detail, false, true)
        }
        return out
    }

    /** A school's Ring of Honor: its real Heisman winners, then everyone honored in this career. */
    fun ringFor(c: Career, teamId: String): List<RingEntry> =
        history.heisman.filter { it.teamId == teamId }.groupBy { it.name }.map { (name, wins) ->
            RingEntry(teamId, name, wins.first().pos, wins.joinToString(", ") { "${it.year}" }, "Heisman Trophy" + if (wins.size > 1) " (twice)" else "", 0)
        } + state(c).ring.filter { it.teamId == teamId }

    /** Season awards for a past season or this one. */
    fun season(c: Career, season: Int): SeasonHonors? = state(c).seasons.firstOrNull { it.season == season }

    /** How a player's honors read on his player card. */
    fun honorsFor(c: Career, teamId: String, p: Player): Legacy? {
        val key = PlayerKeys.of(teamId, p)
        return state(c).legacies.lastOrNull { it.key == key }
    }
}

// ---------- compact save format ----------
// Every school has a record book and hundreds of players are followed each season, so these are saved as
// one delimited string each instead of JSON objects (about a third of the size).

private abstract class PackedSerializer<T>(name: String) : KSerializer<T> {
    override val descriptor = PrimitiveSerialDescriptor(name, PrimitiveKind.STRING)
    abstract fun pack(v: T): String
    abstract fun unpack(s: String): T
    override fun serialize(encoder: Encoder, value: T) = encoder.encodeString(pack(value))
    override fun deserialize(decoder: Decoder): T = unpack(decoder.decodeString())
}

private fun clean(s: String) = s.replace('|', '/').replace(';', ',').replace('^', ' ')

private object HonoreeCodec {
    fun pack(v: Honoree): String {
        val derived = !v.key.startsWith("coach|") && !v.key.startsWith("unit|") && PlayerKeys.name(v.key) == v.name && PlayerKeys.team(v.key) == v.teamId
        return listOf(v.key.replace('|', '^'), if (derived) "" else clean(v.name), if (derived) "" else v.teamId, v.pos, v.year, clean(v.line), if (v.you) "1" else "")
            .joinToString("|").trimEnd('|')
    }
    fun unpack(s: String): Honoree {
        val f = s.split('|')
        fun at(i: Int) = f.getOrElse(i) { "" }
        val key = at(0).replace('^', '|')
        return Honoree(key, at(1).ifEmpty { PlayerKeys.name(key) }, at(2).ifEmpty { PlayerKeys.team(key) }, at(3), at(4), at(5), at(6) == "1")
    }
}

object HonoreePacked : KSerializer<Honoree> by object : PackedSerializer<Honoree>("Honoree") {
    override fun pack(v: Honoree) = HonoreeCodec.pack(v)
    override fun unpack(s: String) = HonoreeCodec.unpack(s)
}

object TeamSpotPacked : KSerializer<TeamSpot> by object : PackedSerializer<TeamSpot>("TeamSpot") {
    override fun pack(v: TeamSpot) = "${v.team};${v.slot};${HonoreeCodec.pack(v.who)}"
    override fun unpack(s: String): TeamSpot {
        val f = s.split(';', limit = 3)
        return TeamSpot(f[0].toInt(), f[1], HonoreeCodec.unpack(f[2]))
    }
}

object RecordMarkPacked : KSerializer<RecordMark> by object : PackedSerializer<RecordMark>("RecordMark") {
    override fun pack(v: RecordMark) = listOf(
        v.book, v.scope.ordinal.toString(), v.stat?.name ?: "", v.teamStat?.name ?: "", v.value.toString(), clean(v.holder),
        if (v.holderTeam == v.book) "" else v.holderTeam, v.years, clean(v.detail),
    ).joinToString("|").trimEnd('|')
    override fun unpack(s: String): RecordMark {
        val f = s.split('|')
        fun at(i: Int) = f.getOrElse(i) { "" }
        return RecordMark(at(0), RecordScope.entries[at(1).toInt()], at(2).ifEmpty { null }?.let { Stat.valueOf(it) },
            at(3).ifEmpty { null }?.let { TeamStat.valueOf(it) }, at(4).toInt(), at(5), at(6).ifEmpty { at(0) }, at(7), at(8))
    }
}

object LegacyPacked : KSerializer<Legacy> by object : PackedSerializer<Legacy>("Legacy") {
    override fun pack(v: Legacy) = listOf(
        v.key.replace('|', '^'), v.pos.name, v.firstSeason, v.lastSeason, v.year.name,
        v.totals.toList().dropLastWhile { it == 0 }.joinToString(","),
        v.honors.joinToString(";") { clean(it) },
        listOf(v.heismans, v.allAmericaFirst, v.allAmerica, v.nationalAwards, v.allConference).joinToString(","),
        listOf(if (v.done) 1 else 0, v.finalSeason, if (v.ringOfHonor) 1 else 0, if (v.hallOfFame) 1 else 0, v.totalsSeason).joinToString(","),
    ).joinToString("|")
    override fun unpack(s: String): Legacy {
        val f = s.split('|')
        val totals = IntArray(Stat.entries.size)
        f[5].split(',').forEachIndexed { i, n -> if (i < totals.size) totals[i] = n.toIntOrNull() ?: 0 }
        val counts = f[7].split(',').map { it.toInt() }
        val flags = f[8].split(',').map { it.toInt() }
        return Legacy(
            f[0].replace('^', '|'), Position.valueOf(f[1]), f[2].toInt(), f[3].toInt(), ClassYear.valueOf(f[4]), totals,
            f[6].split(';').filter { it.isNotEmpty() }.toMutableList(),
            counts[0], counts[1], counts[2], counts[3], counts[4], flags[0] == 1, flags[1], flags[2] == 1, flags[3] == 1, flags[4],
        )
    }
}
