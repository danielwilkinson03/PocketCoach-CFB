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
    companion object {
        const val FBS = "FBS"
        private const val CONF = "conf:"

        /** The book key of a conference's record book ("conf:SEC"). */
        fun conference(name: String) = CONF + name
        fun isConference(book: String) = book.startsWith(CONF)
        fun conferenceOf(book: String) = book.removePrefix(CONF)
    }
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
    /** Real box scores of the user's games in [linesSeason] (kept through the review; dropped at the next season's first game). */
    var userLines: MutableList<GameLine> = mutableListOf(),
    /** Season of [userLines] (0 in saves from before this field: the lines are the current season's). */
    var linesSeason: Int = 0,
    @Serializable(with = com.pocketcoach.engine.save.PackedSeasonHonors::class)
    var seasons: MutableList<SeasonHonors> = mutableListOf(),
    @Serializable(with = com.pocketcoach.engine.save.PackedRecords::class)
    var records: MutableList<RecordMark> = mutableListOf(),
    @Serializable(with = com.pocketcoach.engine.save.PackedLegacies::class)
    var legacies: MutableList<Legacy> = mutableListOf(),
    var ring: MutableList<RingEntry> = mutableListOf(),
    var hall: MutableList<HallEntry> = mutableListOf(),
    /** Seasons a player waits after his last season before Hall of Fame voters can pick him. */
    var hallWait: Int = 3,
    var announced: Int = 0,
    var closed: Int = 0,
    /** Teams the user has already been honored by (Ring of Honor as a coach). */
    var coachRings: MutableList<String> = mutableListOf(),
    /** Conference record books exist (saves from before them are filled once from the school books on load). */
    var confBooks: Boolean = false,
)

/**
 * College football's national awards, in the order of the awards show. Their real names live in the data pack
 * (datapack/awards.json), so they can be swapped with the rest of the real names; the names here are generic
 * stand-ins used only if the pack has none.
 */
@Serializable
enum class Award(private val generic: String, private val genericBlurb: String, val coach: Boolean = false) {
    HEISMAN("National Player of the Year", "Most outstanding player"),
    MAXWELL("Player of the Year Award", "Player of the year"),
    WALTER_CAMP("Writers' Player of the Year", "Player of the year"),
    OBRIEN("Quarterback of the Year", "Best quarterback"),
    UNITAS("Senior Quarterback of the Year", "Best senior quarterback"),
    DOAK_WALKER("Running Back of the Year", "Best running back"),
    BILETNIKOFF("Receiver of the Year", "Best receiver"),
    MACKEY("Tight End of the Year", "Best tight end"),
    OUTLAND("Interior Lineman of the Year", "Best interior lineman"),
    JOE_MOORE("Offensive Line of the Year", "Best offensive line (unit)"),
    BEDNARIK("Defensive Player of the Year", "Defensive player of the year"),
    NAGURSKI("Defender of the Year", "Best defensive player"),
    LOMBARDI("Lineman of the Year", "Best lineman or linebacker"),
    HENDRICKS("Defensive End of the Year", "Best defensive end"),
    BUTKUS("Linebacker of the Year", "Best linebacker"),
    THORPE("Defensive Back of the Year", "Best defensive back"),
    GROZA("Kicker of the Year", "Best kicker"),
    RAY_GUY("Punter of the Year", "Best punter"),
    FRESHMAN("Freshman of the Year", "Best freshman"),
    AP_COACH("Coach of the Year", "Head coach", true),
    ROBINSON("Writers' Coach of the Year", "Head coach (writers)", true),
    BRYANT("Coaches' Coach of the Year", "Head coach", true),
    CAMP_COACH("National Coach of the Year", "Head coach", true),
    BROYLES("Assistant Coach of the Year", "Best assistant coach", true),
    ;

    /** The award's real name from the data pack ("Heisman Trophy"). */
    val label: String get() = AwardNames.of(this)?.name?.ifBlank { null } ?: generic
    val blurb: String get() = AwardNames.of(this)?.blurb?.ifBlank { null } ?: genericBlurb
    /** The name for tight spaces and talk ("Heisman"). */
    val short: String get() = AwardNames.of(this)?.short?.ifBlank { null } ?: label
}

/** One award's names in datapack/awards.json. */
@Serializable
class PackAward(val id: String, val name: String = "", val short: String = "", val blurb: String = "")

@Serializable
class PackAwards(val awards: List<PackAward> = emptyList())

/** Real award names from datapack/awards.json. */
object AwardNames {
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private val byId: Map<String, PackAward> by lazy {
        DataPackLoader.text("awards.json")?.let { json.decodeFromString(PackAwards.serializer(), it) }?.awards
            ?.associateBy { it.id } ?: emptyMap()
    }

    fun of(a: Award): PackAward? = byId[a.name]
}

/** Real history shipped in the data pack (history.json). */
@Serializable
class PackHistory(
    val heisman: List<PackHeisman> = emptyList(),
    val nationalRecords: List<PackRecord> = emptyList(),
    /**
     * Marks a career has to beat before the national book takes notice, in categories with no official record we can
     * cite (the NCAA only began keeping FBS tackle and sack records in 2000). Never shown as anyone's record.
     */
    val recordFloors: List<PackFloor> = emptyList(),
)

@Serializable
class PackFloor(val scope: RecordScope, val stat: Stat, val value: Int)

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

    /** How productive a stat line is, by position (the basis of every player award). */
    fun production(r: StatRow): Double = prod(r)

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

    /** A player's season in a few words ("4,210 pass yds, 38 TD, 6 INT"). */
    fun statLine(r: StatRow): String {
        fun n(v: Int) = "%,d".format(v)
        return when (r.pos) {
            Position.QB -> "${n(r[Stat.PASS_YDS])} pass yds, ${r[Stat.PASS_TD]} TD, ${r[Stat.INT_THROWN]} INT" +
                (if (r[Stat.RUSH_YDS] >= 300) ", ${n(r[Stat.RUSH_YDS])} rush yds" else "")
            Position.RB -> "${n(r[Stat.RUSH_YDS])} rush yds, ${r[Stat.RUSH_TD]} TD" + (if (r[Stat.REC] >= 15) ", ${r[Stat.REC]} rec" else "")
            Position.WR, Position.TE -> "${r[Stat.REC]} rec, ${n(r[Stat.REC_YDS])} yds, ${r[Stat.REC_TD]} TD"
            Position.DL -> "${plural(r[Stat.SACKS], "sack")}, ${plural(r[Stat.TACKLES], "tackle")}"
            Position.LB -> "${plural(r[Stat.TACKLES], "tackle")}, ${plural(r[Stat.SACKS], "sack")}" + (if (r[Stat.DEF_INT] > 0) ", ${r[Stat.DEF_INT]} INT" else "")
            else -> "${r[Stat.DEF_INT]} INT, ${plural(r[Stat.TACKLES], "tackle")}"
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
        CoachingTree.coachAt(c, teamId, role)?.let { return it.name to false }
        if (role == Role.HC) RivalCoaches.coachAt(c, teamId)?.let { return it.name to false }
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
        return ((6.5 + ((if (ts.rating > 0) ts.rating else 75) - avg) * 0.42) * gp / 12.0).coerceIn(1.0, (gp - 0.5).coerceAtLeast(1.0))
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
        return t.rows.values.filter { it.games > 0 && c.ts(it.teamId) != null }.sortedByDescending { starScore(c, it) }.take(n).map { honoree(c, it) }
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
        if (heisman != null) c.news.add(0, "${Award.HEISMAN.label}: ${heisman.name} (${heisman.pos}, ${c.info(heisman.teamId).school}) wins college football's top award.")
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
        // Linemen and specialists have no stat rows, so an honor is also proof he played this season.
        if (c.season >= l.lastSeason) { l.lastSeason = c.season; l.year = year }
        if (text !in l.honors) l.honors += text
        if (national) l.nationalAwards++
        if (heisman) l.heismans++
        if (aa == 1) l.allAmericaFirst++
        if (aa > 0) l.allAmerica++
        if (allConf) l.allConference++
    }

    // ---------- records ----------

    fun realNational(scope: RecordScope, stat: Stat): PackRecord? = history.nationalRecords.firstOrNull { it.scope == scope && it.stat == stat }

    /** The national book's minimum for a category without an official record (0 when there is a real one). */
    fun floor(scope: RecordScope, stat: Stat): Int = history.recordFloors.firstOrNull { it.scope == scope && it.stat == stat }?.value ?: 0

    private fun current(c: Career, book: String, scope: RecordScope, stat: Stat?, teamStat: TeamStat?): RecordMark? =
        state(c).records.firstOrNull { it.book == book && it.scope == scope && it.stat == stat && it.teamStat == teamStat }

    /** The value to beat in a book: this career's record, else the real one. */
    fun toBeat(c: Career, book: String, scope: RecordScope, stat: Stat): Int {
        val mine = current(c, book, scope, stat, null)?.value ?: 0
        val real = if (book == RecordMark.FBS) maxOf(realNational(scope, stat)?.value ?: 0, floor(scope, stat))
        else realHeldBy(c, book, scope, stat)?.value ?: 0
        return maxOf(mine, real)
    }

    /** Schools a book covers: one school, or a conference's current members. */
    private fun bookSchools(c: Career, book: String): Set<String> =
        if (RecordMark.isConference(book)) RecordMark.conferenceOf(book).let { conf -> c.teamInfo.filter { it.conference == conf }.map { it.id }.toSet() }
        else setOf(book)

    /** The best real national record held by a player from one of the book's schools. */
    private fun realHeldBy(c: Career, book: String, scope: RecordScope, stat: Stat): PackRecord? {
        val schools = bookSchools(c, book)
        return history.nationalRecords.filter { it.scope == scope && it.stat == stat && it.teamIds.any { id -> id in schools } }.maxByOrNull { it.value }
    }

    /** The conference record book a school's marks also go into (none for independents). */
    fun conferenceBook(c: Career, teamId: String): String? =
        c.info(teamId).conference.takeIf { it.isNotBlank() && it != "Independent" }?.let { RecordMark.conference(it) }

    /** Conferences with a record book, the user's first. */
    fun conferenceBooks(c: Career): List<String> {
        val all = c.teams.map { c.info(it.id).conference }.distinct().filter { it.isNotBlank() && it != "Independent" }.sorted()
        val mine = c.userTeam.conference
        return (listOfNotNull(mine.takeIf { it in all }) + all.filter { it != mine })
    }

    /** A record book's name in a sentence: "FBS", "SEC" or "Alabama". */
    fun bookName(c: Career, book: String): String = when {
        book == RecordMark.FBS -> "FBS"
        RecordMark.isConference(book) -> RecordMark.conferenceOf(book)
        else -> c.info(book).school
    }

    /**
     * Fill the conference books once for a save from before they existed: each conference takes the best marks its
     * current schools already hold in their own books. Safe to call more than once.
     */
    fun ensureConferenceBooks(c: Career) {
        val st = state(c)
        if (st.confBooks) return
        val schoolMarks = st.records.filter { it.book != RecordMark.FBS && !RecordMark.isConference(it.book) }
        // Nothing to copy yet (a new career): the first season close turns the books on.
        if (schoolMarks.isEmpty()) return
        st.confBooks = true
        for (m in schoolMarks.sortedByDescending { it.value }) {
            val conf = conferenceBook(c, m.book) ?: continue
            offer(c, conf, m.scope, m.stat, m.teamStat, m.value, m.holder, m.holderTeam, m.years, m.detail)
        }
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

    /**
     * A record the user's team set in the game just played, for a headline right away. Records are written into the
     * books when the season closes, so the best marks earlier this season count too (a lower mark is never announced).
     */
    fun recordWatch(c: Career, week: Int): List<String> {
        val news = mutableListOf<String>()
        val all = NationalStats.userLines(c).filter { PlayerKeys.team(it.key) == c.userTeamId }
        val lines = all.filter { it.week == week }
        val earlier = all.filter { it.week != week }
        val elsewhere by lazy { NationalStats.table(c).teamBests.values.filter { PlayerKeys.team(it.key) != c.userTeamId } }
        // Two players can reach the same number in one game: only the best of the week is announced.
        val announced = HashMap<Stat, Int>()
        for (l in lines.sortedByDescending { it.v.sum() }) for (s in Stat.RECORDS) {
            val v = l.v[s.ordinal]
            if (v <= 0 || v <= (announced[s] ?: 0)) continue
            val before = news.size
            val name = PlayerKeys.name(l.key)
            val schoolSeasonBest = earlier.maxOfOrNull { it.v[s.ordinal] } ?: 0
            val fbs = toBeat(c, RecordMark.FBS, RecordScope.GAME, s)
            when {
                fbs > 0 && v > fbs && v > schoolSeasonBest && v > (elsewhere.filter { it.stat == s }.maxOfOrNull { it.value } ?: 0) ->
                    news += "NATIONAL RECORD! $name: ${s.amount(v)} in one game."
                v > toBeat(c, c.userTeamId, RecordScope.GAME, s) && v > schoolSeasonBest && current(c, c.userTeamId, RecordScope.GAME, s, null) != null ->
                    news += "School record: $name, ${s.amount(v)} in one game."
            }
            if (news.size > before) announced[s] = v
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
        ensureConferenceBooks(c)
        st.confBooks = true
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
            if (offer(c, RecordMark.FBS, RecordScope.GAME, stat, null, m.value, name, teamId, "$season", detail)) news += "National record: $name (${c.info(teamId).school}), ${stat.amount(m.value)} in one game."
            conferenceBook(c, teamId)?.let { conf ->
                if (offer(c, conf, RecordScope.GAME, stat, null, m.value, name, teamId, "$season", detail) && teamId == c.userTeamId)
                    news += "${RecordMark.conferenceOf(conf)} record: $name, ${stat.amount(m.value)} in one game."
            }
        }
        for (m in table.teamPoints.values) {
            conferenceBook(c, m.teamId)?.let { offer(c, it, RecordScope.GAME, null, TeamStat.GAME_POINTS, m.points, c.info(m.teamId).school, m.teamId, "$season", opponentText(c, m.oppId, m.week)) }
            offer(c, m.teamId, RecordScope.GAME, null, TeamStat.GAME_POINTS, m.points, c.info(m.teamId).school, m.teamId, "$season", opponentText(c, m.oppId, m.week))
            offer(c, RecordMark.FBS, RecordScope.GAME, null, TeamStat.GAME_POINTS, m.points, c.info(m.teamId).school, m.teamId, "$season", opponentText(c, m.oppId, m.week))
        }
        for (m in table.teamMargins.values) {
            conferenceBook(c, m.teamId)?.let { offer(c, it, RecordScope.GAME, null, TeamStat.MARGIN, m.margin, c.info(m.teamId).school, m.teamId, "$season", opponentText(c, m.oppId, m.week)) }
            offer(c, m.teamId, RecordScope.GAME, null, TeamStat.MARGIN, m.margin, c.info(m.teamId).school, m.teamId, "$season", opponentText(c, m.oppId, m.week))
            offer(c, RecordMark.FBS, RecordScope.GAME, null, TeamStat.MARGIN, m.margin, c.info(m.teamId).school, m.teamId, "$season", opponentText(c, m.oppId, m.week))
        }
        // Single-season records.
        val byTeam = table.rows.values.filter { c.ts(it.teamId) != null }.groupBy { it.teamId }
        for ((teamId, rows) in byTeam) for (s in Stat.RECORDS) {
            val best = rows.maxByOrNull { it[s] } ?: continue
            val schoolBefore = current(c, teamId, RecordScope.SEASON, s, null)
            if (offer(c, teamId, RecordScope.SEASON, s, null, best[s], best.name, teamId, "$season", "") && teamId == c.userTeamId && schoolBefore != null)
                news += "School record: ${best.name}, ${s.amount(best[s])} this season."
            if (offer(c, RecordMark.FBS, RecordScope.SEASON, s, null, best[s], best.name, teamId, "$season", ""))
                news += "National record: ${best.name} (${c.info(teamId).school}), ${s.amount(best[s])} in a season."
            conferenceBook(c, teamId)?.let { conf ->
                if (offer(c, conf, RecordScope.SEASON, s, null, best[s], best.name, teamId, "$season", "") && teamId == c.userTeamId)
                    news += "${RecordMark.conferenceOf(conf)} record: ${best.name}, ${s.amount(best[s])} this season."
            }
        }
        for (t in c.teams) {
            conferenceBook(c, t.id)?.let { conf ->
                offer(c, conf, RecordScope.SEASON, null, TeamStat.WINS, t.wins, c.info(t.id).school, t.id, "$season", "${t.wins}-${t.losses}")
                offer(c, conf, RecordScope.SEASON, null, TeamStat.POINTS, t.pointsFor, c.info(t.id).school, t.id, "$season", "")
            }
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
                news += "School record: ${l.name} finishes his career with ${s.amount(v)}."
            if (offer(c, RecordMark.FBS, RecordScope.CAREER, s, null, v, l.name, l.teamId, l.years, ""))
                news += "National record: ${l.name} (${c.info(l.teamId).school}) now has ${s.amount(v)} in his career."
            conferenceBook(c, l.teamId)?.let { offer(c, it, RecordScope.CAREER, s, null, v, l.name, l.teamId, l.years, "") }
        }
        // Careers end by the roster, not the stat sheet (linemen and specialists have no stat rows): a senior's career
        // ends with his last season (his fifth, or his fourth if he moves on), and anyone no longer on his school's roster (early to the NFL, the portal) is done.
        val rosters = HashMap<String, Map<String, Player>>()
        fun onRoster(teamId: String, key: String): Player? = rosters.getOrPut(teamId) {
            NationalStats.lineup(c, teamId)?.players?.associateBy { PlayerKeys.of(teamId, it) } ?: emptyMap()
        }[key]
        for (l in st.legacies.filter { !it.done }) {
            val p = onRoster(l.teamId, l.key)
            if (p != null) {
                l.lastSeason = season
                l.year = p.year
            }
            // A fourth-year senior may come back for a fifth season; if he doesn't, he's off the roster next year.
            if (p == null || com.pocketcoach.engine.model.Eligibility.finalSeason(p)) {
                l.done = true
                l.finalSeason = l.lastSeason
                ringOfHonor(c, l)?.let { if (l.teamId == c.userTeamId) news += it }
            }
        }
        news += hallOfFameClass(c, season + 1)
        // Forget role players who never did anything worth remembering, to keep the save small. Careers that ended
        // before this season with only all-conference or second/third-team All-America honors go too (the NFL board has
        // already read them; the Ring of Honor was decided when they finished, and the Hall of Fame needs a first-team
        // All-American), unless they were All-Americans for you (your career yearbook lists them). A finished career
        // that only holds a record book mark goes as well: the record book keeps the mark, name, school and years itself.
        st.legacies.removeAll {
            it.done && (it.honors.isEmpty() ||
                it.finalSeason < season && it.allAmericaFirst == 0 && it.nationalAwards == 0 && !it.ringOfHonor && !it.hallOfFame &&
                !(it.allAmerica > 0 && coachedThere(c, it)))
        }
        if (st.linesSeason == 0) st.linesSeason = season
        st.seasons.filter { it.season <= season - 5 }.forEach { old -> old.conferences.forEach { it.team = emptyList() } }
        // Last season's national stat leaders are kept; older lists are never shown, so they go.
        st.seasons.filter { it.season < season }.forEach { it.leaders = emptyList() }
        c.news.addAll(0, news.distinct().take(8))
        News.trimFeed(c)
    }

    /** You coached at his school while he played there (the yearbook's test). */
    private fun coachedThere(c: Career, l: Legacy) = c.history.any { it.teamId == l.teamId && it.season in l.firstSeason..l.lastSeason } ||
        (l.teamId == c.userTeamId && c.season in l.firstSeason..l.lastSeason)

    /**
     * School career records that mean something: school books start empty with the career, so a mark only counts
     * toward the Ring of Honor and the Hall of Fame once it is a career a program would really celebrate.
     */
    private val careerMarkFloor = mapOf(
        Stat.PASS_YDS to 9_000, Stat.PASS_TD to 70, Stat.RUSH_YDS to 3_800, Stat.RUSH_TD to 40, Stat.REC to 200,
        Stat.REC_YDS to 3_000, Stat.REC_TD to 30, Stat.TACKLES to 350, Stat.SACKS to 25, Stat.DEF_INT to 14,
    )

    private fun schoolCareerRecords(c: Career, l: Legacy) =
        state(c).records.filter {
            it.book == l.teamId && it.scope == RecordScope.CAREER && it.holder == l.name && it.holderTeam == l.teamId &&
                it.stat != null && it.value >= (careerMarkFloor[it.stat] ?: Int.MAX_VALUE)
        }

    /** A school honors its greats when their careers end. */
    private fun ringOfHonor(c: Career, l: Legacy): String? {
        val records = schoolCareerRecords(c, l).size
        val worthy = l.heismans > 0 || l.allAmericaFirst >= 2 || (l.allAmericaFirst >= 1 && (l.nationalAwards >= 1 || records >= 1)) ||
            l.nationalAwards >= 2 || (records >= 2 && l.allAmerica >= 1)
        if (!worthy || l.ringOfHonor) return null
        l.ringOfHonor = true
        val reason = buildList {
            if (l.heismans > 0) add(if (l.heismans > 1) "${l.heismans}x ${Award.HEISMAN.label}" else Award.HEISMAN.label)
            if (l.allAmericaFirst > 0) add("${l.allAmericaFirst}x first-team All-American")
            if (l.nationalAwards - l.heismans > 0) add(plural(l.nationalAwards - l.heismans, "national award"))
            if (records > 0) add(plural(records, "school career record"))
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
        News.trimFeed(c)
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
                if (l.heismans > 0) add("${Award.HEISMAN.label} ${l.honors.filter { Award.HEISMAN.short in it }.joinToString(", ") { it.take(4) }}")
                add("${l.allAmericaFirst}x first-team All-American")
                if (l.nationalAwards - l.heismans > 0) add(plural(l.nationalAwards - l.heismans, "national award"))
            }.joinToString(", ")
            st.hall += HallEntry(classOf, l.name, l.teamId, l.pos.label, l.years, resume)
            // Only players the user actually coached (a school's stars from before he arrived are not "yours").
            if (c.history.any { it.teamId == l.teamId && it.season in l.firstSeason..l.lastSeason }) news += "Hall of Fame: ${l.name} (${c.info(l.teamId).school}), who played for you, is in the class of $classOf."
        }
        if (picked.isNotEmpty() && news.isEmpty()) news += endSentence("College Football Hall of Fame class of $classOf: ${picked.joinToString(", ") { it.name }}")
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
            val real = if (book == RecordMark.FBS) realNational(scope, s) else realHeldBy(c, book, scope, s)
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
            RingEntry(teamId, name, wins.first().pos, wins.joinToString(", ") { "${it.year}" }, Award.HEISMAN.label + if (wins.size > 1) " (twice)" else "", 0)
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
