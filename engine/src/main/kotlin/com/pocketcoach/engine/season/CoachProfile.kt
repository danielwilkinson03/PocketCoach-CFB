package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.Role
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** What kind of game a logged game was. */
@Serializable
enum class CoachGameKind(val label: String) {
    REGULAR("Regular season"), CONF_TITLE("Conference title game"), BOWL("Bowl"), PLAYOFF("Playoff"), TITLE("National title game"),
}

/**
 * One game you coached, kept for your coach profile. Saved as one short delimited string ([CoachGamePacked]) to keep
 * saves small: a 30-year career is about 400 of these.
 */
@Serializable(with = CoachGamePacked::class)
class CoachGame(
    val season: Int,
    val week: Int,
    /** Your school that day. */
    val teamId: String,
    val role: Role,
    val oppId: String,
    /** Real name of an FCS opponent (the game plays them as a generic FCS team). */
    val oppName: String = "",
    val pf: Int,
    val pa: Int,
    /** 0 = home, 1 = away, 2 = neutral site. */
    val site: Int,
    /** AP-style ranks going into the game (0 = unranked). */
    val ourRank: Int = 0,
    val oppRank: Int = 0,
    val kind: CoachGameKind = CoachGameKind.REGULAR,
    val label: String = "",
    val conference: Boolean = false,
    val rivalry: Boolean = false,
) {
    val won get() = pf > pa
    val score get() = "$pf-$pa"
    val siteWord get() = when (site) { 0 -> "vs"; 1 -> "at"; else -> "vs" }
}

/** Packs a [CoachGame] as "season|week|team|role|opp|pf|pa|site|ourRank|oppRank|kind|conf|rivalry|label|fcsName". */
object CoachGamePacked : KSerializer<CoachGame> {
    override val descriptor = PrimitiveSerialDescriptor("CoachGame", PrimitiveKind.STRING)
    private fun clean(s: String) = s.replace('|', '/')
    override fun serialize(encoder: Encoder, value: CoachGame) = encoder.encodeString(
        listOf(
            value.season, value.week, value.teamId, value.role.name, value.oppId, value.pf, value.pa, value.site,
            value.ourRank, value.oppRank, value.kind.ordinal, if (value.conference) 1 else 0, if (value.rivalry) 1 else 0,
            clean(value.label), clean(value.oppName),
        ).joinToString("|").trimEnd('|'),
    )
    override fun deserialize(decoder: Decoder): CoachGame {
        val f = decoder.decodeString().split('|')
        fun at(i: Int) = f.getOrElse(i) { "" }
        return CoachGame(
            season = at(0).toInt(), week = at(1).toInt(), teamId = at(2), role = Role.valueOf(at(3)), oppId = at(4),
            pf = at(5).toInt(), pa = at(6).toInt(), site = at(7).toInt(), ourRank = at(8).toInt(), oppRank = at(9).toInt(),
            kind = CoachGameKind.entries[at(10).toInt()], conference = at(11) == "1", rivalry = at(12) == "1",
            label = at(13), oppName = at(14),
        )
    }
}

@Serializable
class CoachLog(
    val games: MutableList<CoachGame> = mutableListOf(),
    /** First season whose games are all here (older seasons count in the season table only). 0 = not started yet. */
    var since: Int = 0,
)

/** A win-loss record with a name ("vs Top 25", "Bowl games"). */
class Split(val label: String, val wins: Int, val losses: Int, val note: String = "") {
    val games get() = wins + losses
    val record get() = "$wins-$losses"
    val pct get() = if (games == 0) 0.0 else wins.toDouble() / games
}

/** One line of the season-by-season table. */
class ProfileSeason(
    val season: Int,
    val teamId: String,
    val role: Role,
    val wins: Int,
    val losses: Int,
    val finish: String,
    val grade: Int,
    val inProgress: Boolean,
    val confChamp: Boolean,
    /** Final rank (0 = unranked or not known). */
    val rank: Int = 0,
)

/** A run at one school: years, roles, record and titles. */
class Stint(
    val teamId: String,
    val first: Int,
    val last: Int,
    val roles: List<Role>,
    val wins: Int,
    val losses: Int,
    val confTitles: Int,
    val nationalTitles: Int,
    val playoffs: Int,
    val bowls: Int,
) {
    val years get() = if (first == last) "$first" else "$first-${last % 100}"
}

/** A former opponent and your record against them. */
class OpponentLine(val oppId: String, val name: String, val wins: Int, val losses: Int, val last: CoachGame?, val streak: Int) {
    val games get() = wins + losses
}

/** What your programs produced: honors for your players and their NFL careers. */
class Produced(
    val heismans: List<String>,
    val nationalAwards: List<String>,
    val allAmericaFirst: Int,
    val allAmerica: Int,
    val drafted: Int,
    val firstRounders: Int,
    val activePros: Int,
    val proBowls: Int,
    val allPros: Int,
    val superBowlRings: Int,
    val proHallOfFame: Int,
    /** Best draft picks: name, position, school and pick text. */
    val topPicks: List<String>,
)

/**
 * Your coach profile: full record by season, school, role and opponent; bowl, playoff and title-game records;
 * records against ranked teams; your awards; and the players your programs sent to the All-America teams and the NFL.
 * Every game you coach is logged as it's played ([recordGame]); seasons from before this log count in the season table.
 */
object CoachProfile {
    fun log(c: Career): CoachLog {
        val log = c.coachLog
        if (log.since == 0) {
            // First use (a new career, or an older save): start with this season, filling in games already played.
            log.since = c.season
            c.schedule.filter { it.played && it.involves(c.userTeamId) }.sortedBy { it.week }.forEach { add(c, it) }
        }
        return log
    }

    /** Log one of your games once it has a final score (called for every result, any phase). */
    fun recordGame(c: Career, g: ScheduledGame) {
        if (!g.played || !g.involves(c.userTeamId)) return
        log(c)
        add(c, g)
    }

    private fun add(c: Career, g: ScheduledGame) {
        val user = c.userTeamId
        val opp = g.opponentOf(user)
        val log = c.coachLog
        if (log.games.any { it.season == c.season && it.week == g.week && it.oppId == opp && it.teamId == user }) return
        val home = g.homeId == user
        log.games += CoachGame(
            season = c.season, week = g.week, teamId = user, role = c.role, oppId = opp,
            oppName = if (opp == Career.FCS_TEAM.id || c.ts(opp) == null) g.fcsName else "",
            pf = if (home) g.homeScore!! else g.awayScore!!, pa = if (home) g.awayScore!! else g.homeScore!!,
            site = if (g.neutral) 2 else if (home) 0 else 1,
            ourRank = c.ts(user)?.rank ?: 0, oppRank = c.ts(opp)?.rank ?: 0,
            kind = kindOf(c, g), label = g.label, conference = g.conference,
            rivalry = g.rivalry.isNotEmpty() || Rivalries.series(c, g.homeId, g.awayId) != null,
        )
    }

    fun kindOf(c: Career, g: ScheduledGame): CoachGameKind = when {
        g.label == "National Championship" -> CoachGameKind.TITLE
        g.label.startsWith("Playoff") -> CoachGameKind.PLAYOFF
        g.week == c.confChampWeek && g.label.endsWith("Championship") -> CoachGameKind.CONF_TITLE
        g.week > c.confChampWeek && g.label.isNotEmpty() -> CoachGameKind.BOWL
        else -> CoachGameKind.REGULAR
    }

    fun games(c: Career): List<CoachGame> = log(c).games

    // ---------- seasons, schools, roles ----------

    /** Every season of your career, oldest first, with the season in progress last (until it's reviewed). */
    fun seasons(c: Career): List<ProfileSeason> {
        val games = games(c)
        val done = c.history.map { h ->
            val champ = h.confChampion || h.finish == "Conference champion" ||
                games.any { it.season == h.season && it.kind == CoachGameKind.CONF_TITLE && it.won }
            ProfileSeason(h.season, h.teamId, h.role, h.wins, h.losses, h.finish, h.grade, false, champ, h.rank)
        }
        if (c.history.any { it.season == c.season }) return done
        val us = c.ts(c.userTeamId) ?: return done
        if (us.wins + us.losses == 0 && c.phase == SeasonPhase.REGULAR && c.week <= 1) return done
        return done + ProfileSeason(c.season, c.userTeamId, c.role, us.wins, us.losses, "In progress", -1, true, us.confChampion, us.rank)
    }

    fun overall(c: Career): Split {
        val s = seasons(c)
        return Split("Career", s.sumOf { it.wins }, s.sumOf { it.losses })
    }

    fun byRole(c: Career): List<Split> = Role.entries.reversed().mapNotNull { r ->
        val s = seasons(c).filter { it.role == r }
        if (s.isEmpty()) null else Split(r.longLabel, s.sumOf { it.wins }, s.sumOf { it.losses }, "${s.size} season${if (s.size == 1) "" else "s"}")
    }

    /** Your runs at each school, in order (a school you return to later counts as a new run). */
    fun stints(c: Career): List<Stint> {
        val out = mutableListOf<Stint>()
        val games = games(c)
        var run = mutableListOf<ProfileSeason>()
        fun close() {
            if (run.isEmpty()) return
            val id = run.first().teamId
            val years = run.map { it.season }.toSet()
            val post = games.filter { it.teamId == id && it.season in years }
            out += Stint(
                id, run.first().season, run.last().season, run.map { it.role }.distinct(),
                run.sumOf { it.wins }, run.sumOf { it.losses },
                run.count { it.confChamp }, run.count { it.finish == "National champion" },
                run.count { it.finish.startsWith("Playoff") || it.finish == "National champion" },
                post.count { it.kind == CoachGameKind.BOWL },
            )
            run = mutableListOf()
        }
        for (s in seasons(c)) {
            if (run.isNotEmpty() && run.last().teamId != s.teamId) close()
            run += s
        }
        close()
        return out
    }

    // ---------- splits from the game log ----------

    private fun split(label: String, games: List<CoachGame>, note: String = "") = Split(label, games.count { it.won }, games.count { !it.won }, note)

    /** Records by situation. Empty splits are left out. */
    fun splits(c: Career): List<Split> {
        val g = games(c)
        return listOf(
            split("Home", g.filter { it.site == 0 }),
            split("Away", g.filter { it.site == 1 }),
            split("Neutral site", g.filter { it.site == 2 }),
            split("Conference games", g.filter { it.conference }),
            split("Non-conference", g.filter { !it.conference && it.kind == CoachGameKind.REGULAR }),
            split("Rivalry games", g.filter { it.rivalry }),
            split("vs ranked teams", g.filter { it.oppRank in 1..25 }),
            split("vs top 10", g.filter { it.oppRank in 1..10 }),
            split("vs top 5", g.filter { it.oppRank in 1..5 }),
            split("As a ranked team", g.filter { it.ourRank in 1..25 }),
            split("Unranked vs ranked", g.filter { it.ourRank !in 1..25 && it.oppRank in 1..25 }, "upset chances"),
            split("One-score games", g.filter { kotlin.math.abs(it.pf - it.pa) <= 8 }),
            split("Blowouts (21+)", g.filter { kotlin.math.abs(it.pf - it.pa) >= 21 }),
        ).filter { it.games > 0 }
    }

    /** Conference title games, bowls, playoff and national title games. */
    fun postseason(c: Career): List<Split> {
        val g = games(c)
        return listOf(
            split("Conference title games", g.filter { it.kind == CoachGameKind.CONF_TITLE }),
            split("Bowl games", g.filter { it.kind == CoachGameKind.BOWL }),
            split("Playoff games", g.filter { it.kind == CoachGameKind.PLAYOFF || it.kind == CoachGameKind.TITLE }),
            split("National title games", g.filter { it.kind == CoachGameKind.TITLE }),
        )
    }

    fun postseasonGames(c: Career): List<CoachGame> = games(c).filter { it.kind != CoachGameKind.REGULAR }.sortedWith(compareByDescending<CoachGame> { it.season }.thenByDescending { it.week })

    /** Your best wins: over the highest-ranked opponents, then the biggest postseason wins. */
    fun bestWins(c: Career, n: Int = 5): List<CoachGame> = games(c).filter { it.won && (it.oppRank in 1..25 || it.kind != CoachGameKind.REGULAR) }
        .sortedWith(compareBy<CoachGame> { if (it.kind == CoachGameKind.TITLE) 0 else 1 }.thenBy { if (it.oppRank in 1..25) it.oppRank else 40 }.thenByDescending { it.season })
        .take(n)

    /** Your toughest losses: to unranked teams as a ranked team, worst ranking gap first. */
    fun worstLosses(c: Career, n: Int = 3): List<CoachGame> = games(c).filter { !it.won && it.ourRank in 1..25 && (it.oppRank == 0 || it.oppRank > it.ourRank + 10) }
        .sortedWith(compareBy<CoachGame> { it.ourRank }.thenByDescending { it.pa - it.pf })
        .take(n)

    // ---------- opponents ----------

    fun opponentName(c: Career, g: CoachGame): String = g.oppName.ifEmpty { c.info(g.oppId).school }

    /**
     * Your record against every opponent, most-played first. Wins and losses come from the rivalry book (kept since
     * save version 8), so they reach back further than the game log; the log adds the last meeting and the streak.
     */
    fun opponents(c: Career): List<OpponentLine> {
        val games = games(c)
        val ids = (Rivalries.state(c).coachVs.map { it.teamId } + games.map { it.oppId }).distinct()
        return ids.map { id ->
            val mine = games.filter { it.oppId == id }.sortedWith(compareBy<CoachGame> { it.season }.thenBy { it.week })
            val book = Rivalries.coachVs(c, id)
            val w = maxOf(book?.wins ?: 0, mine.count { it.won })
            val l = maxOf(book?.losses ?: 0, mine.count { !it.won })
            var streak = 0
            for (g in mine.asReversed()) {
                if (streak == 0) streak = if (g.won) 1 else -1
                else if (g.won && streak > 0) streak++ else if (!g.won && streak < 0) streak-- else break
            }
            val name = mine.lastOrNull()?.let { opponentName(c, it) } ?: c.info(id).school
            OpponentLine(id, name, w, l, mine.lastOrNull(), streak)
        }.filter { it.games > 0 }.sortedWith(compareByDescending<OpponentLine> { it.games }.thenBy { it.name })
    }

    // ---------- honors and players produced ----------

    /** Which school you coached each season. */
    private fun schoolBySeason(c: Career): Map<Int, String> = c.history.associate { it.season to it.teamId } + (c.season to c.userTeamId)

    /** Your coaching awards ("2029 AP Coach of the Year"), newest first. */
    fun coachAwards(c: Career): List<String> {
        val out = mutableListOf<Pair<Int, String>>()
        for (s in Honors.state(c).seasons) {
            s.awards.filter { it.award.coach && it.winner.you }.forEach { out += s.season to "${s.season} ${it.award.label}" }
            s.conferences.filter { it.coach?.you == true }.forEach { out += s.season to "${s.season} ${it.conference} Coach of the Year" }
        }
        Honors.state(c).ring.filter { it.pos == "HC" && it.name.startsWith("You") }.forEach { out += it.inducted to "${it.inducted} ${c.info(it.teamId).school} Ring of Honor" }
        return out.sortedByDescending { it.first }.map { it.second }
    }

    fun produced(c: Career): Produced {
        val bySeason = schoolBySeason(c)
        val heismans = mutableListOf<String>()
        val awards = mutableListOf<String>()
        var aa1 = 0
        var aa = 0
        for (s in Honors.state(c).seasons) {
            val team = bySeason[s.season] ?: continue
            for (a in s.awards) {
                if (a.award.coach || a.winner.teamId != team) continue
                val line = "${s.season} ${a.award.label}: ${a.winner.name} (${a.winner.pos})"
                if (a.award == Award.HEISMAN) heismans += line else awards += line
            }
            s.allAmerica.filter { it.who.teamId == team }.forEach { aa++; if (it.team == 1) aa1++ }
        }
        val pros = c.pros.players.filter { it.coached && !it.legacy }
        val drafted = pros.filter { it.round > 0 }
        return Produced(
            heismans = heismans.reversed(), nationalAwards = awards.reversed(), allAmericaFirst = aa1, allAmerica = aa,
            drafted = drafted.size, firstRounders = drafted.count { it.round == 1 }, activePros = pros.count { it.active },
            proBowls = pros.sumOf { it.proBowls }, allPros = pros.sumOf { it.allPro }, superBowlRings = pros.sumOf { it.rings },
            proHallOfFame = pros.count { it.hallOfFame > 0 },
            topPicks = drafted.sortedWith(compareBy({ it.pick }, { it.draftYear })).take(5)
                .map { "${it.name}, ${it.position.label}, ${c.info(it.school).abbr} · ${it.draftYear} pick ${it.pick}" },
        )
    }

    /** National titles, conference titles and playoff trips across the career. */
    fun titles(c: Career): Triple<Int, Int, Int> {
        val s = seasons(c)
        return Triple(
            s.count { it.finish == "National champion" },
            s.count { it.confChamp },
            s.count { it.finish.startsWith("Playoff") || it.finish == "National champion" },
        )
    }

    /** Win percentage as baseball-style text: ".667". */
    fun pctText(s: Split): String = if (s.games == 0) "---" else if (s.wins == s.games) "1.000" else ".%03d".format(kotlin.math.round(s.pct * 1000).toInt().coerceAtMost(999))

    fun streakText(n: Int): String = when {
        n > 0 -> "Won $n"
        n < 0 -> "Lost ${-n}"
        else -> "-"
    }
}
