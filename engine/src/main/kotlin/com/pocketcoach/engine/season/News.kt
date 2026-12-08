package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.sim.TeamFactory
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

@Serializable
enum class NewsCategory(val label: String) {
    TOP("Top story"),
    RECAP("Recap"),
    UPSET("Upset"),
    RANKINGS("Rankings"),
    PLAYOFF("Playoff race"),
    CONFERENCE("Conference race"),
    STREAK("Streaks"),
    RIVALRY("Rivalries"),
    COACHING("Coaching"),
    PLAYERS("Players"),
    RECRUITING("Recruiting"),
    YOUR_TEAM("Your team"),
    REALIGNMENT("Realignment"),
}

/** One article in the news section. */
@Serializable
class NewsStory(
    val season: Int,
    val week: Int,
    val weekLabel: String,
    val category: NewsCategory,
    val headline: String,
    val body: String,
    val teams: List<String> = emptyList(),
    /** Big stories are shown first and highlighted. */
    val big: Boolean = false,
)

@Serializable
class PickRecord(var wins: Int = 0, var losses: Int = 0) {
    override fun toString() = "$wins-$losses"
}

/** The news desk: stored stories, last week's poll (for movement arrows) and the show panel's pick records. */
@Serializable
class NewsDesk(
    val stories: MutableList<NewsStory> = mutableListOf(),
    /** The latest poll, as of the last time the rankings came out. */
    var ranks: MutableMap<String, Int> = mutableMapOf(),
    /** The poll before that, for the show's movement arrows. */
    var prevRanks: MutableMap<String, Int> = mutableMapOf(),
    /** Picks as the panel made them ("season:week:home:away:ANALYST" to the winner's id), graded as they were shown. */
    val picks: MutableMap<String, String> = mutableMapOf(),
    var recordsSeason: Int = 0,
    val records: MutableMap<String, PickRecord> = mutableMapOf(),
    /** Keys of one-time stories already written (streak milestones, hot seats, recruit commitments). */
    val written: MutableSet<String> = mutableSetOf(),
    /** Stories added since the news section was last opened. */
    var unread: Int = 0,
)

/** The preview show's panel. Fictional people. */
enum class Analyst(val display: String, val tag: String) {
    HOST("Mike Callahan", "Host"),
    TRE("Tre Whitfield", "Former college QB"),
    RACHEL("Rachel Ortiz", "Analytics desk"),
    LOU("Lou Brannigan", "Former head coach"),
    ;

    companion object { val panel = listOf(TRE, RACHEL, LOU) }
}

/** One line of the show: who says it (null = on-screen graphic text) and what. */
class ShowLine(val speaker: Analyst?, val text: String)

class ShowSegment(val title: String, val kicker: String, val lines: List<ShowLine>, val table: List<List<String>> = emptyList())

class PreviewShow(val title: String, val subtitle: String, val segments: List<ShowSegment>)

/** A forecast for one game, from the teams' current strength (same model the season sim uses). */
class Matchup(
    val game: ScheduledGame, val favId: String, val dogId: String, val favProb: Double, val favScore: Int, val dogScore: Int,
    /** The model's margin before rounding to whole points. */
    val margin: Double = (favScore - dogScore).toDouble(),
) {
    /** Point spread to the nearest half point, like a real betting line (at least 1). */
    val line: Double get() = ((margin * 2).roundToInt() / 2.0).coerceAtLeast(1.0)

    /** The spread as people write it: "7", "3.5". */
    val lineText: String get() = line.let { if (it % 1.0 == 0.0) "${it.toInt()}" else "%.1f".format(it) }
}

/**
 * Writes the news section after every week and builds the readable weekly preview show.
 * Stories come only from what really happened in the career (scores, rankings, streaks, recruiting);
 * season stat lines come from the national stats (NationalStats); only a recap's one-game line for a computer game is
 * estimated from player ratings, because those games are not simulated snap by snap.
 */
object News {
    const val MAX_STORIES = 300
    private val POWER4 = listOf("SEC", "Big Ten", "Big 12", "ACC")

    fun desk(c: Career): NewsDesk = c.desk

    // ---------- names ----------

    fun teamName(c: Career, id: String, g: ScheduledGame? = null): String =
        if (id == "fcs" && g != null && g.fcsName.isNotBlank()) g.fcsName else c.info(id).school

    private fun ranked(c: Career, id: String, ranks: Map<String, Int>, g: ScheduledGame? = null): String {
        val r = ranks[id] ?: 0
        return if (r in 1..25) "No. $r ${teamName(c, id, g)}" else teamName(c, id, g)
    }

    private fun currentRanks(c: Career): Map<String, Int> = c.teams.filter { it.rank in 1..25 }.associate { it.id to it.rank }

    fun weekLabel(c: Career, week: Int): String = when {
        week <= c.regularWeeks -> "Week $week"
        week == c.confChampWeek -> "Championship week"
        else -> c.schedule.filter { it.week == week }.map { it.label }.firstOrNull { it.startsWith("Playoff") || it == "National Championship" } ?: "Bowl season"
    }

    // ---------- forecasts ----------

    fun matchup(c: Career, g: ScheduledGame): Matchup {
        val h = c.ts(g.homeId); val a = c.ts(g.awayId)
        val hOff = h?.offense ?: 50; val hDef = h?.defense ?: 50
        val aOff = a?.offense ?: 50; val aDef = a?.defense ?: 50
        val edge = if (g.neutral) 0.0 else 1.5
        val hs = (27 + (hOff - aDef) * 0.9 + edge).coerceAtLeast(3.0)
        val asc = (27 + (aOff - hDef) * 0.9 - edge).coerceAtLeast(3.0)
        val pHome = 1.0 / (1.0 + exp(-(hs - asc) / 7.5))
        return if (pHome >= 0.5) Matchup(g, g.homeId, g.awayId, pHome, hs.roundToInt(), asc.roundToInt(), hs - asc)
        else Matchup(g, g.awayId, g.homeId, 1 - pHome, asc.roundToInt(), hs.roundToInt(), asc - hs)
    }

    private fun gameSeed(c: Career, g: ScheduledGame): Long =
        c.worldSeed xor (c.season * 1_000_003L) xor (g.week * 7_919L) xor (g.homeId.hashCode() * 31L + g.awayId.hashCode())

    /** Each analyst's pick (the winner's id). Deterministic, so the show and the grading always agree. */
    fun pick(c: Career, m: Matchup, a: Analyst): String {
        val rng = Random(gameSeed(c, m.game) xor (a.ordinal * 104_729L))
        val upset = when (a) {
            Analyst.RACHEL -> if (m.favProb < 0.56) 0.35 else 0.0
            Analyst.TRE -> if (m.favProb < 0.66) 0.3 else 0.04
            Analyst.LOU -> if (m.favProb < 0.75) 0.45 else 0.08
            Analyst.HOST -> 0.0
        }
        return if (rng.nextDouble() < upset) m.dogId else m.favId
    }

    private fun pickKey(c: Career, g: ScheduledGame, a: Analyst) = "${c.season}:${g.week}:${g.homeId}:${g.awayId}:${a.name}"

    /**
     * The pick as the panel made it: the first time a game's pick is shown (or graded) it is written down, so later
     * rating changes and injuries during the week can't change a pick after it went on the air.
     */
    fun publishedPick(c: Career, m: Matchup, a: Analyst): String =
        c.desk.picks.getOrPut(pickKey(c, m.game, a)) { pick(c, m, a) }

    /** Predicted final for an analyst's pick, e.g. "Georgia 31-20". */
    fun predictedScore(c: Career, m: Matchup, a: Analyst): String {
        val rng = Random(gameSeed(c, m.game) xor (a.ordinal * 7_777L))
        val winner = publishedPick(c, m, a)
        val hi = max(m.favScore, m.dogScore) + rng.nextInt(-3, 6)
        val lo = min(m.favScore, m.dogScore) + rng.nextInt(-4, 4)
        val w = snap(max(hi, 10))
        var l = snap(lo.coerceIn(0, w - 1))
        if (l >= w) l = max(0, w - 3)
        return "${teamName(c, winner, m.game)} $w-$l"
    }

    private fun snap(p: Int): Int = when (p) {
        1 -> 0; 2 -> 3; 4, 5 -> 3; 8 -> 7; 9 -> 10; 11 -> 10; 12 -> 13; 15 -> 14; 16 -> 17; 18 -> 17; 19 -> 20; 22 -> 21; 25 -> 24; 26 -> 27; 29 -> 28; 32 -> 31; 33 -> 34; 36 -> 35; 39 -> 38; 40 -> 41
        else -> p
    }

    /** How interesting a game is (ranked teams, rivalries, the postseason, your game). */
    private fun interest(c: Career, g: ScheduledGame, ranks: Map<String, Int>): Int {
        fun rs(id: String) = (ranks[id] ?: 0).let { if (it in 1..25) 30 - it else 0 }
        val both = if ((ranks[g.homeId] ?: 0) > 0 && (ranks[g.awayId] ?: 0) > 0) 20 else 0
        return rs(g.homeId) + rs(g.awayId) + both + (if (g.rivalry.isNotBlank()) 12 else 0) +
            (if (g.label.isNotBlank()) 15 else 0) + (if (g.involves(c.userTeamId)) 200 else 0)
    }

    /** The games the panel picks this week: the best few, always including yours. */
    fun featuredGames(c: Career, week: Int = c.week, ranks: Map<String, Int> = currentRanks(c)): List<ScheduledGame> =
        c.schedule.filter { it.week == week && it.homeId != "fcs" && it.awayId != "fcs" || (it.week == week && it.involves(c.userTeamId)) }
            .sortedByDescending { interest(c, it, ranks) }.take(7)

    // ---------- players and stat lines ----------

    private val rosterCache = object : LinkedHashMap<String, List<Player>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Player>>?) = size > 80
    }

    fun players(c: Career, id: String): List<Player> {
        if (id == c.userTeamId) return c.roster
        if (id == "fcs") return emptyList()
        val ts = c.ts(id) ?: return emptyList()
        val key = "${c.worldSeed}:${c.season}:$id:${ts.rating}:${Development.weeksFor(c, id)}"
        synchronized(rosterCache) {
            return rosterCache.getOrPut(key) { SeasonEngine.computerTeam(c, id).players }
        }
    }

    fun best(c: Career, id: String, vararg pos: Position): Player? =
        players(c, id).filter { it.position in pos && !it.injured }.maxByOrNull { it.overall }



    /** A player's real season so far (from the national stats), or null before he has played. */
    fun seasonLine(c: Career, teamId: String, p: Player): String? {
        val r = NationalStats.table(c).rows[PlayerKeys.of(teamId, p)] ?: return null
        return if (r.games > 0) Honors.statLine(r) else null
    }

    /** A team's most productive player this season at one of [pos], from the real stats (null before any games). */
    private fun statStar(c: Career, teamId: String, vararg pos: Position): StatRow? =
        NationalStats.table(c).team(teamId).filter { it.pos in pos && it.games > 0 }.maxByOrNull { Honors.production(it) }

    /** A star to talk about: the most productive player by the real stats, else the best player on paper. */
    private class Star(val name: String, val pos: Position, val line: String?)

    private fun star(c: Career, teamId: String, vararg pos: Position): Star? =
        statStar(c, teamId, *pos)?.let { Star(it.name, it.pos, Honors.statLine(it)) }
            ?: best(c, teamId, *pos)?.let { Star(it.name, it.position, null) }

    private fun fmt(n: Int) = "%,d".format(n)

    /** A plausible one-game line for the winner's star, scaled by points scored. */
    private fun gameLine(c: Career, teamId: String, points: Int, rng: Random): Pair<Player, String>? {
        val qb = best(c, teamId, Position.QB)
        val rb = best(c, teamId, Position.RB)
        val wr = best(c, teamId, Position.WR)
        val scale = (points / 28.0).coerceIn(0.5, 1.6)
        val td = max(1, (points / 7.0 * (0.4 + rng.nextDouble() * 0.4)).roundToInt())
        return when (rng.nextInt(10)) {
            in 0..4 -> qb?.let { it to "${(((180 + (it.overall - 65) * 5) * scale) * (0.8 + rng.nextDouble() * 0.4)).roundToInt()} passing yards and ${plural(td, "touchdown")}" }
            in 5..7 -> rb?.let { it to "${((70 + (it.overall - 65) * 4) * scale * (0.7 + rng.nextDouble() * 0.6)).roundToInt()} rushing yards and ${max(1, td - 1)} touchdown${if (td > 2) "s" else ""}" }
            else -> wr?.let { it to "${4 + rng.nextInt(6)} catches for ${((60 + (it.overall - 65) * 4) * scale * (0.8 + rng.nextDouble() * 0.6)).roundToInt()} yards" }
        }
    }

    // ---------- streaks ----------

    /** Current streak: +N wins in a row or -N losses in a row this season. */
    fun streak(c: Career, id: String): Int {
        val games = c.schedule.filter { it.played && it.involves(id) }.sortedByDescending { it.week }
        if (games.isEmpty()) return 0
        val firstWin = games.first().winnerId() == id
        val n = games.takeWhile { (it.winnerId() == id) == firstWin }.size
        return if (firstWin) n else -n
    }

    // ---------- writing stories ----------

    private fun post(c: Career, week: Int, cat: NewsCategory, headline: String, body: String, teams: List<String>, big: Boolean = false) {
        val d = c.desk
        d.stories.add(0, NewsStory(c.season, week, weekLabel(c, week), cat, headline, body, teams, big))
        d.unread++
        while (d.stories.size > MAX_STORIES) d.stories.removeAt(d.stories.lastIndex)
    }

    /** A conference realignment story (invites, moves becoming official). */
    fun realignment(c: Career, headline: String, body: String, teams: List<String>, big: Boolean = false) {
        val d = c.desk
        val label = if (c.phase == SeasonPhase.REVIEW || c.phase == SeasonPhase.OFFSEASON) "Offseason" else weekLabel(c, c.week)
        d.stories.add(0, NewsStory(c.season, c.week, label, NewsCategory.REALIGNMENT, headline, body, teams, big))
        d.unread++
        while (d.stories.size > MAX_STORIES) d.stories.removeAt(d.stories.lastIndex)
    }
    /** A coaching story: the carousel, a feud, a handshake. */
    fun coaching(c: Career, headline: String, body: String, teams: List<String>, big: Boolean = false) =
        post(c, c.week, NewsCategory.COACHING, headline, body, teams.filter { it != "fcs" }, big)

    /** A story about your own program (press conference quotes, player storylines). */
    fun yourTeam(c: Career, headline: String, body: String, big: Boolean = false) =
        post(c, c.week, NewsCategory.YOUR_TEAM, headline, body, listOf(c.userTeamId), big)

    private fun once(c: Career, key: String): Boolean = c.desk.written.add(key)

    /** A rivalry story: trophy changing hands, a long series streak, a program streak snapped. */
    fun rivalry(c: Career, g: ScheduledGame, headline: String) {
        val body = listOfNotNull(
            g.rivalry.takeIf { it.isNotBlank() }?.let { "$it, ${c.season}." },
            Rivalries.matchupLine(c, g.homeId, g.awayId)?.let { "$it." },
        ).joinToString(" ").ifBlank { headline }
        post(c, c.week, NewsCategory.RIVALRY, headline, body, listOf(g.homeId, g.awayId).filter { it != "fcs" }, big = g.involves(c.userTeamId))
    }

    /** Rivalry week: the hate-week buildup for your rivalry game (and the heads-up a week before). */
    fun hateWeek(c: Career, g: ScheduledGame, headline: String, body: String) =
        post(c, c.week, NewsCategory.RIVALRY, headline, body, listOf(g.homeId, g.awayId).filter { it != "fcs" }, big = true)

    /** Saturday Countdown announces where it will broadcast live this week. */
    fun showSite(c: Career, g: ScheduledGame, primeTime: Boolean) {
        if (!once(c, "show:${c.season}:${g.week}")) return
        val ranks = currentRanks(c)
        val place = if (g.neutral) venueName(g.venue).ifBlank { g.city.ifBlank { "the ${g.label.ifBlank { "big game" }}" } }
            else c.info(g.homeId).city.ifBlank { teamName(c, g.homeId, g) }
        val game = "${ranked(c, g.awayId, ranks, g)} ${if (g.neutral) "vs." else "at"} ${ranked(c, g.homeId, ranks, g)}"
        val body = buildString {
            append("Saturday Countdown will broadcast live from $place before $game")
            append(if (g.label.isNotBlank()) " in the ${g.label}." else if (g.rivalry.isNotBlank()) " in the ${g.rivalry}." else ".")
            if (primeTime) append(" The network has moved the kickoff to prime time.")
            if (!g.neutral) append(" Expect a packed, rowdy crowd from sunrise on.")
        }
        post(c, g.week, NewsCategory.TOP, "Saturday Countdown heads to $place for $game", body, listOf(g.homeId, g.awayId).filter { it != "fcs" }, big = g.involves(c.userTeamId))
    }

    /** A story from the NFL side (Super Bowl, early entries, draft night), written once per key. */
    fun nflStory(c: Career, key: String, headline: String, body: String, teams: List<String>, big: Boolean = false) {
        if (!once(c, "nfl:${c.season}:$key")) return
        post(c, c.week, NewsCategory.PLAYERS, headline, body, teams, big)
    }

    /** Start of a season: remember the preseason poll and reset the panel's records. */
    fun seasonStart(c: Career) {
        val d = c.desk
        d.ranks = currentRanks(c).toMutableMap()
        d.prevRanks = d.ranks.toMutableMap()
        d.picks.clear()
        trimFeed(c)
        d.recordsSeason = c.season
        d.records.clear()
        d.written.removeAll { !it.contains(":${c.season}:") && !it.contains(":${c.season - 1}:") }
        val top = SeasonEngine.top25(c).take(5)
        if (top.isNotEmpty()) {
            post(c, 1, NewsCategory.RANKINGS, "${c.info(top[0].id).school} opens ${c.season} at No. 1 in the preseason poll",
                "The preseason top five: " + top.joinToString(", ") { "${it.rank}. ${c.info(it.id).school}" } + ". " +
                    "${c.userTeam.school} starts the year ${SeasonEngine.rankText(c, c.userTeamId)}.", top.map { it.id }, big = true)
        }
    }

    /**
     * After a week's games are final and before the new poll: recaps, upsets, streaks, hot seats,
     * conference races, recruiting commitments, and grading the show's picks.
     */
    fun weekResults(c: Career) {
        val w = c.week
        val ranks = currentRanks(c)
        val games = c.schedule.filter { it.week == w && it.played }
        if (games.isEmpty()) return
        gradePicks(c, w, ranks)
        val rng = Random(c.worldSeed xor (c.season * 4_441L) xor (w * 131L))
        val recaps = games.filter { g ->
            g.involves(c.userTeamId) || g.label.isNotBlank() || g.rivalry.isNotBlank() ||
                (ranks[g.homeId] ?: 0) > 0 || (ranks[g.awayId] ?: 0) > 0
        }.sortedByDescending { interest(c, it, ranks) }.take(12)
        for (g in recaps) recap(c, g, ranks, rng)
        if (c.phase == SeasonPhase.REGULAR || c.phase == SeasonPhase.CONF_CHAMP) streakStories(c, w, games)
        if (c.phase == SeasonPhase.REGULAR) {
            hotSeats(c, w)
            if (w >= c.regularWeeks - 4) conferenceRaces(c, w)
            if (w >= 6) unbeatenWatch(c, w)
        }
        recruitingStories(c, w)
    }

    private fun recap(c: Career, g: ScheduledGame, ranks: Map<String, Int>, rng: Random) {
        val win = g.winnerId() ?: return
        val lose = g.opponentOf(win)
        val ws = max(g.homeScore!!, g.awayScore!!)
        val ls = min(g.homeScore!!, g.awayScore!!)
        val margin = ws - ls
        val wr = ranks[win] ?: 0
        val lr = ranks[lose] ?: 0
        val wName = ranked(c, win, ranks, g)
        val lName = ranked(c, lose, ranks, g)
        val upset = lr in 1..25 && (wr == 0 || wr > lr + 5) && lose != "fcs"
        val title = g.label
        val user = g.involves(c.userTeamId)
        val verb = when {
            margin >= 28 -> listOf("routs", "demolishes", "buries").random(rng)
            margin >= 14 -> listOf("rolls past", "handles", "pulls away from").random(rng)
            margin <= 3 -> listOf("survives", "edges", "holds off").random(rng)
            else -> listOf("beats", "tops", "takes down").random(rng)
        }
        val headline = when {
            title == "National Championship" -> "${teamName(c, win)} wins the national championship, beating ${teamName(c, lose)} $ws-$ls"
            title.endsWith("Championship") -> "${teamName(c, win)} wins the ${title.removeSuffix(" Championship")} title over ${teamName(c, lose)}, $ws-$ls"
            title.startsWith("Playoff") -> "$wName ${if (margin <= 7) "survives" else "advances past"} $lName in the ${title.lowercase().removePrefix("playoff ")}, $ws-$ls"
            upset && lr <= 10 -> "UPSET: ${teamName(c, win, g)} stuns $lName, $ws-$ls"
            upset -> "${teamName(c, win, g)} knocks off $lName, $ws-$ls"
            g.rivalry.isNotBlank() -> "$wName $verb ${teamName(c, lose, g)} in the ${g.rivalry}, $ws-$ls"
            title.isNotBlank() -> "$wName $verb $lName in the $title, $ws-$ls"
            else -> "$wName $verb $lName $ws-$ls"
        }
        val body = buildString {
            val where = listOf(venueName(g.venue), g.city).filter { it.isNotBlank() }.joinToString(" in ")
            if (g.label.isNotBlank() && g.neutral && g.city.isNotBlank()) append("In ${g.city}, ")
            else if (where.isNotBlank()) append("At $where, ") else append(if (g.homeId == win && !g.neutral) "At home, " else if (!g.neutral) "On the road, " else "")
            append("${teamName(c, win, g)} ")
            append(when {
                margin <= 3 -> "needed every last snap to beat ${teamName(c, lose, g)}. "
                margin >= 21 -> "was in control from the opening drive against ${teamName(c, lose, g)}. "
                else -> "got the job done against ${teamName(c, lose, g)}. "
            })
            gameLine(c, win, ws, rng)?.let { (p, line) -> append("${p.position.label} ${p.name} led the way with $line. ") }
            val wts = c.ts(win); val lts = c.ts(lose)
            if (wts != null) append("${teamName(c, win)} moves to ${wts.record}")
            if (lts != null) append(if (wts != null) "; ${teamName(c, lose)} falls to ${lts.record}. " else "${teamName(c, lose)} falls to ${lts.record}. ") else if (wts != null) append(". ")
            if (title.startsWith("Playoff")) append("${teamName(c, lose)}'s season is over. ")
            else if (upset) append(if (lr <= 10) "It's the kind of loss that can wreck a playoff resume. " else "Expect ${teamName(c, lose)} to slide in the poll. ")
            if (g.rivalry.isNotBlank() && !upset) append("Bragging rights in the ${g.rivalry} stay with the winner for another year. ")
        }.trim()
        val cat = when {
            user -> NewsCategory.YOUR_TEAM
            title == "National Championship" || title.endsWith("Championship") -> NewsCategory.TOP
            title.startsWith("Playoff") -> NewsCategory.PLAYOFF
            upset -> NewsCategory.UPSET
            else -> NewsCategory.RECAP
        }
        val big = title == "National Championship" || title.endsWith("Championship") || (upset && lr <= 10) || (wr in 1..5 && lr in 1..10)
        post(c, g.week, cat, headline, body, listOf(win, lose).filter { it != "fcs" }, big)
    }

    private fun streakStories(c: Career, w: Int, games: List<ScheduledGame>) {
        val ids = games.flatMap { listOf(it.homeId, it.awayId) }.filter { it != "fcs" }.distinct()
        for (id in ids) {
            val s = streak(c, id)
            val ts = c.ts(id) ?: continue
            val school = c.info(id).school
            if (s in listOf(6, 9, 12, 15) && once(c, "streak:${c.season}:$id:$s")) {
                val unbeaten = ts.losses == 0
                post(c, w, NewsCategory.STREAK,
                    if (unbeaten) "$school is ${ts.wins}-0 and rolling" else "$school has won $s straight",
                    "${if (unbeaten) "Still perfect" else "Red hot"}: $school has won $s in a row and sits ${SeasonEngine.rankText(c, id)}. " +
                        (statStar(c, id, Position.QB)?.let { "Quarterback ${it.name} has been steady all year (${Honors.statLine(it)}). " } ?: "") +
                        "Opponents are averaging ${ts.pointsAgainst / max(1, ts.wins + ts.losses)} points a game against them.",
                    listOf(id), big = unbeaten && s >= 9)
            }
            if (s <= -4 && ts.prestige >= 55 && id != c.userTeamId && once(c, "skid:${c.season}:$id:${-s}")) {
                post(c, w, NewsCategory.COACHING, "$school has lost ${-s} in a row",
                    "The skid drops $school to ${ts.record}. Fans of a program with these expectations are getting restless, and the staff is running out of answers.",
                    listOf(id))
            }
        }
    }

    private fun hotSeats(c: Career, w: Int) {
        val hot = c.teams.filter { it.id != c.userTeamId && it.prestige >= 62 && it.losses >= 4 && it.losses > it.wins }
            .sortedByDescending { it.prestige }.take(2)
        for (t in hot) {
            if (!once(c, "hotseat:${c.season}:${t.id}")) continue
            val school = c.info(t.id).school
            post(c, w, NewsCategory.COACHING, "Hot seat: pressure mounts at $school",
                "At ${t.record}, $school is well short of what its boosters expect. Sources around the program say the athletic director's patience is wearing thin, and a coaching change after the season is on the table.",
                listOf(t.id))
        }
    }

    private fun conferenceRaces(c: Career, w: Int) {
        for (conf in POWER4) {
            val table = SeasonEngine.standings(c, conf)
            if (table.size < 2) continue
            val lead = table[0]; val second = table[1]
            if (lead.confWins < 4) continue
            val lName = c.info(lead.id).school
            val tied = lead.confWins == second.confWins && lead.confLosses == second.confLosses
            if (tied) {
                post(c, w, NewsCategory.CONFERENCE, "$conf race: $lName and ${c.info(second.id).school} tied at the top",
                    "Both sit at ${lead.confWins}-${lead.confLosses} in league play with ${c.regularWeeks - w} week${if (c.regularWeeks - w == 1) "" else "s"} left. Tiebreakers could decide who plays for the $conf title.",
                    listOf(lead.id, second.id))
            } else if (lead.confLosses == 0) {
                post(c, w, NewsCategory.CONFERENCE, "$lName still perfect in the $conf",
                    "$lName is ${lead.confWins}-0 in conference play, a game clear of ${c.info(second.id).school} (${second.confWins}-${second.confLosses}). One more slip by the chasers and the title-game spot is all but locked.",
                    listOf(lead.id))
            }
        }
    }

    private fun unbeatenWatch(c: Career, w: Int) {
        val perfect = c.teams.filter { it.losses == 0 && it.wins >= 5 }.sortedBy { if (it.rank == 0) 99 else it.rank }
        if (perfect.isEmpty() || perfect.size > 10) return
        post(c, w, NewsCategory.STREAK, "Unbeaten watch: ${perfect.size} perfect team${if (perfect.size == 1) "" else "s"} left",
            perfect.joinToString(", ") { "${c.info(it.id).school} (${it.record})" } + ".", perfect.map { it.id })
    }

    private fun recruitingStories(c: Career, w: Int) {
        val st = c.recruiting ?: return
        val big = st.prospects.filter { !it.transfer && it.committedTo != null && it.nationalRank in 1..40 }
            .filter { once(c, "commit:${c.season}:${st.season}:${it.id}") }
            .sortedBy { it.nationalRank }.take(4)
        for (p in big) {
            val school = c.info(p.committedTo!!).school
            val mine = p.committedTo == c.userTeamId
            post(c, w, if (mine) NewsCategory.YOUR_TEAM else NewsCategory.RECRUITING,
                "${p.stars}-star ${p.position.label} ${p.name} commits to $school",
                "The No. ${p.nationalRank} prospect in the country, from ${p.player.homeState}, picked $school" +
                    (p.offers.filter { it != p.committedTo }.take(2).takeIf { it.isNotEmpty() }?.let { o -> " over ${o.joinToString(" and ") { c.info(it).school }}" } ?: "") + ".",
                listOf(p.committedTo!!), big = p.nationalRank <= 5)
        }
    }

    /** After the new poll: No. 1 changes and the week's biggest movers. */
    /** A committee ranking came out: one story with the top four, the bubble and the user's spot. */
    fun committeeOut(c: Career, r: CommitteeRelease) {
        val e = r.entries
        if (e.isEmpty()) return
        val top4 = e.take(4).joinToString(", ") { "${c.info(it.teamId).school} (${it.record})" }
        val mine = e.firstOrNull { it.teamId == c.userTeamId }
        val body = (if (r.final) "The committee's final ranking sets the playoff. " else "If the season ended today, the field would be led by ") +
            (if (r.final) "The top four: " else "") + top4 + ". " +
            (if (r.out.isNotEmpty()) "${if (r.final) "Left out" else "First teams out"}: " + r.out.joinToString(", ") { c.info(it).school } + ". " else "") +
            (mine?.let { "${c.userTeam.school} is No. ${it.rank}: ${it.reason}" } ?: "")
        val head = if (r.final) "Selection Sunday: ${c.info(e[0].teamId).school} is the No. 1 seed"
        else if (r.number == 1) "First playoff rankings: ${c.info(e[0].teamId).school} is No. 1"
        else "Playoff rankings: ${c.info(e[0].teamId).school} ${if (e[0].prev == 1) "stays" else "moves up to"} No. 1"
        post(c, r.week, NewsCategory.PLAYOFF, head, body.trim(), e.take(4).map { it.teamId }, big = r.number == 1 || r.final)
    }

    fun rankingsOut(c: Career) {
        val d = c.desk
        val old = d.ranks
        val now = currentRanks(c)
        val w = c.week
        if (old.isNotEmpty() && now.isNotEmpty() && c.phase != SeasonPhase.REVIEW) {
            val oldOne = old.entries.firstOrNull { it.value == 1 }?.key
            val newOne = now.entries.first { it.value == 1 }.key
            if (oldOne != null && oldOne != newOne) {
                post(c, w, NewsCategory.RANKINGS, "${c.info(newOne).school} takes over No. 1",
                    "${c.info(newOne).school} (${c.ts(newOne)?.record}) climbs to the top of the poll, replacing ${c.info(oldOne).school}" +
                        ((now[oldOne] ?: 0).let { if (it in 1..25) ", which drops to No. $it." else ", which falls out of the top 25." }),
                    listOf(newOne, oldOne), big = true)
            }
            val moves = (now.keys + old.keys).distinct().map { id -> id to ((old[id] ?: 26) - (now[id] ?: 26)) }
            val up = moves.filter { it.second >= 5 }.sortedByDescending { it.second }.take(3)
            val down = moves.filter { it.second <= -5 }.sortedBy { it.second }.take(3)
            val newIn = now.keys.filter { it !in old }.take(4)
            if (up.isNotEmpty() || down.isNotEmpty()) {
                val parts = mutableListOf<String>()
                if (up.isNotEmpty()) parts += "Climbing: " + up.joinToString(", ") { (id, n) -> "${c.info(id).school} (up $n to No. ${now[id]})" } + "."
                if (down.isNotEmpty()) parts += "Sliding: " + down.joinToString(", ") { (id, _) -> "${c.info(id).school} (" + ((now[id] ?: 0).let { if (it > 0) "to No. $it" else "out of the poll" }) + ")" } + "."
                if (newIn.isNotEmpty()) parts += "New to the top 25: " + newIn.joinToString(", ") { c.info(it).school } + "."
                val top = up.firstOrNull() ?: down.first()
                post(c, w, NewsCategory.RANKINGS, "Poll movers: ${c.info(top.first).school} ${if (top.second > 0) "jumps" else "tumbles"} ${abs(top.second)} spots",
                    parts.joinToString(" "), (up + down).map { it.first })
            }
            // The playoff picture comes from the committee's own ranking from early November (committeeOut).
        }
        d.prevRanks = old.toMutableMap()
        d.ranks = now.toMutableMap()
        trimFeed(c)
    }

    /** The short news feed (Career.news) keeps about the last two seasons. */
    const val MAX_FEED = 250

    fun trimFeed(c: Career) {
        while (c.news.size > MAX_FEED) c.news.removeAt(c.news.lastIndex)
    }

    private fun gradePicks(c: Career, w: Int, ranks: Map<String, Int>) {
        val d = c.desk
        if (d.recordsSeason != c.season) { d.recordsSeason = c.season; d.records.clear() }
        for (g in featuredGames(c, w, ranks).filter { it.played }) {
            val m = matchup(c, g)
            val winner = g.winnerId() ?: continue
            for (a in Analyst.panel) {
                val r = d.records.getOrPut(a.name) { PickRecord() }
                if (publishedPick(c, m, a) == winner) r.wins++ else r.losses++
            }
        }
        // Graded picks are no longer needed.
        d.picks.keys.removeAll { k -> k.split(':').let { it[0] != "${c.season}" || (it.getOrNull(1)?.toIntOrNull() ?: 0) <= w } }
    }

    // ---------- the preview show ----------

    /** True when there is a preview show this week (cheap check, for buttons). */
    fun hasShow(c: Career): Boolean =
        c.phase != SeasonPhase.REVIEW && c.phase != SeasonPhase.OFFSEASON && c.schedule.any { it.week == c.week && !it.played }

    /** This week's preview show, built from the current state of the season. Null when there are no games ahead. */
    fun previewShow(c: Career): PreviewShow? {
        if (!hasShow(c)) return null
        val games = c.schedule.filter { it.week == c.week && !it.played }
        if (games.isEmpty()) return null
        val ranks = currentRanks(c)
        val rng = Random(c.worldSeed xor (c.season * 9_973L) xor (c.week * 557L))
        val featured = featuredGames(c, c.week, ranks).filter { !it.played }
        val userGame = c.userGameThisWeek()
        val gotw = featured.filter { it !== userGame }.maxByOrNull { interest(c, it, ranks) } ?: featured.firstOrNull()
        val segs = mutableListOf<ShowSegment>()
        val label = weekLabel(c, c.week)
        val one = SeasonEngine.top25(c).firstOrNull()

        // 1. Cold open.
        segs += ShowSegment("Welcome to Saturday Countdown", label.uppercase(), buildList {
            add(ShowLine(Analyst.HOST, "Good morning and welcome to Saturday Countdown, ${label.lowercase().let { if (it.startsWith("week")) it.replaceFirstChar { ch -> ch.uppercase() } else it }} of the ${c.season} college football season. I'm ${Analyst.HOST.display}, and with me as always: ${Analyst.TRE.display}, ${Analyst.RACHEL.display} and Coach ${Analyst.LOU.display}."))
            if (gotw != null) add(ShowLine(Analyst.HOST, "Our game of the week: ${ranked(c, gotw.awayId, ranks, gotw)} ${if (gotw.neutral) "vs." else "at"} ${ranked(c, gotw.homeId, ranks, gotw)}${if (gotw.label.isNotBlank()) " in the ${gotw.label}" else if (gotw.rivalry.isNotBlank()) " in the ${gotw.rivalry}" else ""}."))
            one?.let { add(ShowLine(Analyst.TRE, "${c.info(it.id).school} is No. 1 at ${it.record}, and everybody's chasing them. ${if (it.losses == 0 && it.wins >= 4) "Nobody has figured them out yet." else "But I don't think they're unbeatable."}")) }
            if (userGame != null) add(ShowLine(Analyst.HOST, "And we'll break down ${ranked(c, c.userTeamId, ranks)} against ${ranked(c, userGame.opponentOf(c.userTeamId), ranks, userGame)}."))
        })

        // 1b. Live on campus: the show's site this week, the crowd behind the set, signs and the guest picker.
        val site = Atmosphere.showGame(c)?.takeIf { !it.played }
        if (site != null) segs += campusSegment(c, site, ranks, rng)

        // 2. Last week in review.
        val last = c.desk.stories.filter { it.season == c.season && it.week == c.week - 1 }.sortedByDescending { it.big }.take(4)
        if (last.isNotEmpty()) {
            segs += ShowSegment("Last week in 60 seconds", "RECAP", buildList {
                add(ShowLine(Analyst.HOST, "First, a quick look back at what happened last week."))
                last.forEach { add(ShowLine(null, it.headline)) }
                last.firstOrNull { it.category == NewsCategory.UPSET }?.let { add(ShowLine(Analyst.LOU, "I told you guys. Nobody's safe on the road in this sport. ${it.headline.substringBefore(",").removePrefix("UPSET: ")}, and I loved every second of it.")) }
                    ?: add(ShowLine(Analyst.RACHEL, "Mostly chalk last week. The numbers held up, which tells you the top of the sport is separating."))
            })
        }

        // 3. Rankings rundown.
        val top = SeasonEngine.top25(c).take(10)
        if (top.isNotEmpty()) {
            // This week's poll is already out, so movement is measured against the poll before it.
            val old = c.desk.prevRanks
            segs += ShowSegment("The top 10", "RANKINGS", listOf(
                ShowLine(Analyst.HOST, "Here's how the top of the poll looks this week."),
                ShowLine(Analyst.RACHEL, top.getOrNull(1)?.let { "The gap between No. 1 and ${c.info(it.id).school} at No. 2 is closer than people think. By my numbers ${c.info(top.maxByOrNull { it.strength }!!.id).school} is the best team on paper." } ?: "One team stands alone."),
            ), table = top.map { t ->
                val was = old[t.id]
                val move = when { old.isEmpty() -> "–"; was == null -> "NEW"; was > t.rank -> "▲${was - t.rank}"; was < t.rank -> "▼${t.rank - was}"; else -> "–" }
                listOf("${t.rank}", c.info(t.id).school, t.record, move)
            })
        }

        // 4. Game of the week.
        if (gotw != null) segs += gameSegment(c, gotw, ranks, "Game of the week", "FEATURE", rng)

        // 5. Your game.
        if (userGame != null && userGame !== gotw) segs += gameSegment(c, userGame, ranks, "Spotlight: ${c.userTeam.school}", "YOUR GAME", rng, user = true)

        // 5b. Hate week: your rivalry game's history, past meetings and the week's talk.
        RivalryWeek.thisWeek(c)?.let { cd -> RivalryWeek.buildup(c, cd) }?.let { b ->
            val opp = b.countdown.opponentId
            segs += ShowSegment("Hate week: ${b.name}", "RIVALRY", buildList {
                add(ShowLine(Analyst.HOST, "It's rivalry week for ${teamName(c, c.userTeamId)}. The ${b.name} against ${teamName(c, opp)}${b.trophy.takeIf { it.isNotEmpty() }?.let { ", with the $it on the line" } ?: ""}."))
                b.seriesLine?.let { add(ShowLine(Analyst.RACHEL, "The numbers: $it.")) }
                b.storylines.take(2).forEachIndexed { i, line -> add(ShowLine(if (i == 0) Analyst.TRE else Analyst.LOU, line)) }
                add(ShowLine(Analyst.LOU, "Throw out the records. I've coached in games like this. The team that keeps its head wins it."))
            }, table = b.meetings.take(5).map { m ->
                listOf("${m.season}", c.info(m.winnerId).school, "${m.winnerScore}-${m.loserScore}")
            }.let { if (it.isEmpty()) it else listOf(listOf("Year", "Winner", "Score")) + it })
        }

        // 6. Upset alert.
        val alerts = games.filter { it !== gotw }.map { matchup(c, it) }
            .filter { (ranks[it.favId] ?: 0) in 1..25 && (ranks[it.dogId] ?: 0) == 0 && it.dogId != "fcs" && it.favProb < 0.8 }
            .sortedBy { it.favProb }.take(2)
        if (alerts.isNotEmpty()) {
            segs += ShowSegment("Upset alert", "WATCH OUT", buildList {
                add(ShowLine(Analyst.HOST, "Coach, every week you find us a trap game. What have you got?"))
                alerts.forEachIndexed { i, m ->
                    val road = m.game.awayId == m.favId && !m.game.neutral
                    add(ShowLine(Analyst.LOU, (if (i == 0) "" else "And keep an eye on this one. ") +
                        "${ranked(c, m.favId, ranks, m.game)} ${if (road) "has to go to ${venueName(c.info(m.dogId).stadium).ifBlank { teamName(c, m.dogId) }}" else "hosts ${teamName(c, m.dogId, m.game)}"}. " +
                        "${teamName(c, m.dogId, m.game)} ${upsetReason(c, m)}. I think they win it outright."))
                    add(ShowLine(null, "Line: ${teamName(c, m.favId)} -${m.lineText} · Win chance ${(m.favProb * 100).roundToInt()}% for ${teamName(c, m.favId)}"))
                }
                add(ShowLine(Analyst.RACHEL, "For the record, the model still likes the favorites. But ${(100 - alerts.first().favProb * 100).roundToInt()}% isn't nothing."))
            })
        }

        // 7. Rivalry corner.
        val rivals = games.filter { it.rivalry.isNotBlank() && it !== gotw && it !== userGame }.take(3)
        if (rivals.isNotEmpty()) {
            segs += ShowSegment("Rivalry corner", "HATE WEEK", buildList {
                add(ShowLine(Analyst.HOST, "It's rivalry week in a few places. Throw the records out."))
                rivals.forEach { g ->
                    val m = matchup(c, g)
                    add(ShowLine(null, "${g.rivalry}: ${ranked(c, g.awayId, ranks, g)} ${if (g.neutral) "vs." else "at"} ${ranked(c, g.homeId, ranks, g)}"))
                    add(ShowLine(Analyst.panel[rng.nextInt(3)], "${teamName(c, m.favId)} has the better roster, but in the ${g.rivalry} that only gets you so far. ${if (m.favProb < 0.62) "This one goes down to the wire." else "I still expect ${teamName(c, m.favId)} to pull away late."}"))
                }
            })
        }

        // 8. Heisman watch: the same stats-based race as the awards screen; once the trophy is handed out, the winner.
        val heisman = Honors.season(c, c.season)?.awards?.firstOrNull { it.award == Award.HEISMAN }
        if (heisman != null) {
            val w = heisman.winner
            segs += ShowSegment("The Heisman winner", "PLAYERS", listOf(
                ShowLine(Analyst.HOST, "Congratulations to this year's Heisman Trophy winner."),
                ShowLine(Analyst.TRE, endSentence("${w.name}, ${w.pos} at ${c.info(w.teamId).school}") + (if (w.line.isNotBlank()) " ${w.line}. " else " ") + "He earned every vote."),
            ), table = heisman.finalists.mapIndexed { i, h -> listOf(if (i == 0) "Winner" else "Finalist", "${h.name}, ${h.pos}", c.info(h.teamId).school, h.line) })
        } else {
            val heis = if (c.week >= 3) Honors.heismanWatch(c, 5) else emptyList()
            if (heis.isNotEmpty()) {
                val lead = heis[0]
                segs += ShowSegment("Heisman watch", "PLAYERS", listOf(
                    ShowLine(Analyst.HOST, "The race for the Heisman Trophy. Tre, who's leading?"),
                    ShowLine(Analyst.TRE, endSentence("Right now it's ${lead.name}") + " ${lead.pos} at ${c.info(lead.teamId).school}, ${lead.line}. ${if (lead.pos == Position.QB.label) "He makes the throws nobody else can make." else "You can't take your eyes off him."}"),
                ), table = heis.mapIndexed { i, h -> listOf("${i + 1}", "${h.name}, ${h.pos}", c.info(h.teamId).school, h.line) })
            }
        }

        // 9. Hot seat.
        val hot = c.teams.filter { it.id != c.userTeamId && it.prestige >= 60 && it.losses >= 3 && it.losses >= it.wins }.sortedByDescending { it.prestige - it.wins * 4 }.take(3)
        // Only when the record backs it up: a hot seat carried over from last season doesn't make an 8-1 staff news.
        val userHot = c.hotSeat >= 60 && c.userSeason.losses >= 2 && c.userSeason.wins < c.userSeason.losses * 2
        if (hot.isNotEmpty() || userHot) {
            segs += ShowSegment("The hot seat", "COACHING", buildList {
                add(ShowLine(Analyst.HOST, "Not every coach is enjoying the season."))
                hot.forEach { t -> add(ShowLine(Analyst.LOU, "${c.info(t.id).school} at ${t.record}? With that budget and that recruiting? I've been in that seat. When the boosters stop calling you, that's when you worry.")) }
                if (userHot) add(ShowLine(Analyst.RACHEL, "And I'd put the staff at ${c.userTeam.school} on this list too. At ${c.userSeason.record}, they need wins soon."))
            })
        }

        // 10. Playoff picture: the committee's projected field once its rankings are out, the poll's top teams before that.
        val committee = Committee.latest(c)
        if (committee != null && (c.phase == SeasonPhase.REGULAR || c.phase == SeasonPhase.CONF_CHAMP)) {
            segs += ShowSegment("Playoff picture", "COMMITTEE · ${committee.label.uppercase()}", listOf(
                ShowLine(Analyst.HOST, "Rachel, the committee's latest ranking. What's the bracket look like?"),
                ShowLine(Analyst.RACHEL, "If the season ended today, this is the field. The highest-ranked team in each league stands in as its champion, so a title-game upset can still bump someone."),
            ), table = committee.field.mapIndexed { i, id ->
                val e = committee.entries.firstOrNull { it.teamId == id }
                listOf("${i + 1}", c.info(id).school, c.ts(id)?.record ?: "", committee.bids[i].ifBlank { e?.let { "CFP No. ${it.rank}" } ?: "At-large" })
            })
        } else if (c.phase == SeasonPhase.REGULAR && c.week >= c.regularWeeks / 2) {
            val size = Postseason.playoffSize(c)
            val field = SeasonEngine.top25(c).take(size)
            if (field.isNotEmpty()) segs += ShowSegment("Playoff picture", "IF THE SEASON ENDED TODAY", listOf(
                ShowLine(Analyst.HOST, "Rachel, the committee hasn't spoken yet. Project the $size-team field for us."),
                ShowLine(Analyst.RACHEL, "Going off the poll for now. The committee's first ranking comes out in early November, and it starts from a clean slate."),
            ), table = field.mapIndexed { i, t -> listOf("${i + 1}", c.info(t.id).school, t.record, c.info(t.id).conference) })
        }

        // 11. Panel picks.
        if (featured.isNotEmpty()) {
            val recs = c.desk.records.takeIf { c.desk.recordsSeason == c.season }
            segs += ShowSegment("Panel picks", "PICKS", buildList {
                add(ShowLine(Analyst.HOST, "Time to put it on the record. Here are this week's picks."))
                recs?.takeIf { it.isNotEmpty() }?.let { r ->
                    val leader = Analyst.panel.maxByOrNull { r[it.name]?.wins ?: 0 }!!
                    add(ShowLine(null, "Season records: " + Analyst.panel.joinToString(" · ") { "${it.display.substringBefore(" ")} ${r[it.name] ?: PickRecord()}" }))
                    add(ShowLine(leader, "Not that anyone's counting, but I'm leading the desk."))
                }
            }, table = listOf(listOf("Game") + Analyst.panel.map { it.display.substringBefore(" ") }) + featured.map { g ->
                val m = matchup(c, g)
                listOf("${c.info(g.awayId).abbr.ifBlank { teamName(c, g.awayId, g) }} ${if (g.neutral) "vs" else "at"} ${c.info(g.homeId).abbr.ifBlank { teamName(c, g.homeId, g) }}") +
                    Analyst.panel.map { a -> publishedPick(c, m, a).let { id -> c.info(id).abbr.ifBlank { teamName(c, id, g) } } }
            })
        }

        // 12. Sign-off.
        segs += ShowSegment("Final word", "SIGN-OFF", buildList {
            gotw?.let { g ->
                val m = matchup(c, g)
                add(ShowLine(Analyst.LOU, "Lock of the week? ${teamName(c, publishedPick(c, m, Analyst.LOU), g)}. Write it down."))
            }
            add(ShowLine(Analyst.HOST, "That's our show. Enjoy the games, and we'll see you next ${if (c.phase == SeasonPhase.REGULAR) "Saturday" else "time"}."))
        })

        return PreviewShow("Saturday Countdown", "$label · ${c.season}", segs)
    }

    /** The show is live from this game's campus (or the neutral site): crowd, signs, the guest picker. */
    private fun campusSegment(c: Career, g: ScheduledGame, ranks: Map<String, Int>, rng: Random): ShowSegment {
        val big = Atmosphere.forGame(c, g)
        val home = c.info(g.homeId)
        val place = if (g.neutral) venueName(g.venue).ifBlank { g.city.ifBlank { "the ${g.label}" } } else home.city.ifBlank { home.school }
        val m = matchup(c, g)
        val guestHost = if (g.neutral) null else g.homeId
        val heis = guestHost?.let { id -> Honors.history.heisman.filter { it.teamId == id && it.year >= 1985 } }.orEmpty()
        val guest = heis.takeIf { it.isNotEmpty() }?.let { it[rng.nextInt(it.size)] }
        val fans = if (g.neutral) "both fan bases" else "${home.school} fans"
        val abbrH = home.abbr.ifBlank { home.school }
        val abbrA = c.info(g.awayId).abbr.ifBlank { teamName(c, g.awayId, g) }
        val signs = listOf(
            "\"$abbrH > YOUR GPA\"",
            "\"I SKIPPED MY OWN WEDDING FOR THIS\"",
            "\"$abbrA: PLEASE READ THE DEFENSE\"",
            "\"MOM, SEND MONEY. GO ${home.nickname.uppercase().ifBlank { abbrH }}\"",
            "\"RACHEL'S MODEL CAN'T MEASURE HEART\"",
            "\"COACH LOU, PICK US AND I'LL NAME MY DOG AFTER YOU\"",
        ).shuffled(rng).take(2)
        val lines = buildList {
            add(ShowLine(Analyst.HOST, "We are live this morning from $place for ${ranked(c, g.awayId, ranks, g)} ${if (g.neutral) "against" else "at"} ${ranked(c, g.homeId, ranks, g)}, and $fans have been here since before sunrise."))
            if (big.primeTime) add(ShowLine(null, "Kickoff moved to prime time for a national TV audience"))
            if (big.colorOut.isNotBlank()) add(ShowLine(Analyst.TRE, "And it's a ${big.colorOut.lowercase()} tonight. Every seat, one color. I played in one of these. You can't hear yourself think on that sideline."))
            if (big.homecoming) add(ShowLine(Analyst.LOU, "It's homecoming weekend too. The alumni are back, the tailgates started Thursday, and nobody here wants to go home unhappy."))
            add(ShowLine(null, "Signs in the crowd: ${signs.joinToString("  ·  ")}"))
            add(ShowLine(Analyst.RACHEL, "For the record, home teams with a crowd like this pick up about a field goal's worth of edge in my numbers. Visitors: practice that silent count."))
            if (guest != null) {
                val pick = if (rng.nextDouble() < 0.85) g.homeId else m.favId
                add(ShowLine(Analyst.HOST, "Our guest picker this week is ${guest.year} Heisman Trophy winner ${guest.name}. Welcome home."))
                add(ShowLine(null, "${guest.name} picks ${teamName(c, pick, g)}. The crowd goes wild."))
            } else if (!g.neutral) {
                add(ShowLine(Analyst.HOST, "Our guest picker is the ${home.school} student body president, who has been told the whole country is watching."))
                add(ShowLine(null, "Guest picker takes ${teamName(c, g.homeId, g)}. Of course."))
            }
        }
        return ShowSegment("Live from $place", "ON CAMPUS", lines)
    }

    private fun upsetReason(c: Career, m: Matchup): String {
        val dog = c.ts(m.dogId); val fav = c.ts(m.favId)
        return when {
            dog == null || fav == null -> "has nothing to lose"
            dog.offense > fav.defense -> "can score on anybody, and that defense hasn't seen an offense like this"
            dog.defense >= fav.offense -> "plays the kind of defense that makes you earn every yard"
            streak(c, m.dogId) >= 3 -> "has won ${streak(c, m.dogId)} straight and is playing with confidence"
            else -> "will have that crowd rocking, and weird things happen in places like that"
        }
    }

    private fun gameSegment(c: Career, g: ScheduledGame, ranks: Map<String, Int>, title: String, kicker: String, rng: Random, user: Boolean = false): ShowSegment {
        val m = matchup(c, g)
        val home = g.homeId; val away = g.awayId
        val hts = c.ts(home); val ats = c.ts(away)
        val fav = teamName(c, m.favId, g); val dog = teamName(c, m.dogId, g)
        val lines = mutableListOf<ShowLine>()
        val where = listOf(venueName(g.venue), g.city).filter { it.isNotBlank() }.joinToString(", ")
        lines += ShowLine(Analyst.HOST, "${ranked(c, away, ranks, g)} ${if (g.neutral) "meets" else "visits"} ${ranked(c, home, ranks, g)}${if (where.isNotBlank()) " at $where" else ""}." +
            (if (g.rivalry.isNotBlank()) " It's the ${g.rivalry}." else "") + (if (g.label.isNotBlank()) " The stakes: the ${g.label}." else ""))
        // Key players.
        val favStar = star(c, m.favId, Position.QB)
        val dogDef = star(c, m.dogId, Position.DL, Position.LB)
        favStar?.let { lines += ShowLine(Analyst.TRE, endSentence("Start with ${it.name}") + " $fav's quarterback " + (it.line?.let { l -> "has $l" } ?: "hasn't taken a snap yet this season") + ". If he gets time, this is over early.") }
        val favTs = c.ts(m.favId); val dogTs = c.ts(m.dogId)
        if (favTs != null && dogTs != null) {
            val edge = when {
                favTs.offense - dogTs.defense >= 8 -> "$fav's offense has a big edge against that $dog defense"
                dogTs.offense - favTs.defense >= 2 -> "$dog can move the ball on $fav, and that's where this gets interesting"
                else -> "This one is going to be decided in the trenches"
            }
            lines += ShowLine(Analyst.RACHEL, "$edge. Our model makes $fav a ${m.lineText}-point favorite with a ${(m.favProb * 100).roundToInt()}% chance to win.")
        }
        dogDef?.let { lines += ShowLine(Analyst.LOU, "Don't sleep on $dog. ${it.pos.label} ${it.name}${it.line?.let { l -> " ($l)" } ?: ""} is the kind of player who wrecks a game plan.") }
        if (user) {
            val opp = g.opponentOf(c.userTeamId)
            val oppTs = c.ts(opp); val us = c.userSeason
            if (oppTs != null) {
                val key = when {
                    us.offense > oppTs.defense + 4 -> "be aggressive. Your offense should be able to move the ball"
                    oppTs.offense > us.defense + 4 -> "shorten the game. Long drives keep their offense on the sideline"
                    else -> "win the turnover battle. On paper it's close"
                }
                lines += ShowLine(Analyst.LOU, "If I'm coaching ${c.userTeam.school} this week, my message is simple: $key.")
            }
            RivalCoaches.coachAt(c, opp)?.let { h ->
                val feud = when {
                    h.heat >= RivalCoaches.BITTER -> "And let's be honest, these two head coaches can't stand each other. ${h.notes.firstOrNull()?.substringAfter(": ")?.let { n -> "Ever since $n, " } ?: ""}${h.name} has had this one circled. Watch the handshake."
                    h.heat >= RivalCoaches.HEATED -> "There's some bad blood between the coaches here. ${h.name} hasn't forgotten the last one, and his kids will play like it."
                    else -> "${h.name} is a ${h.personality.label.lowercase()} type. ${RivalCoaches.styleLine(h)}"
                }
                lines += ShowLine(Analyst.LOU, feud)
            }
            star(c, opp, Position.QB, Position.RB, Position.WR)?.let { lines += ShowLine(Analyst.TRE, "The player to stop on the other side is ${it.pos.label} ${endSentence(it.name + (it.line?.let { l -> ", $l" } ?: ""))}") }
        }
        Analyst.panel.forEach { a -> lines += ShowLine(a, "My pick: ${predictedScore(c, m, a)}.") }
        val table = listOf(
            listOf("", c.info(away).abbr.ifBlank { teamName(c, away, g) }, c.info(home).abbr.ifBlank { teamName(c, home, g) }),
            listOf("Record", ats?.record ?: "-", hts?.record ?: "-"),
            listOf("Rank", (ranks[away] ?: 0).let { if (it > 0) "No. $it" else "-" }, (ranks[home] ?: 0).let { if (it > 0) "No. $it" else "-" }),
            listOf("Offense", "${ats?.offense ?: "-"}", "${hts?.offense ?: "-"}"),
            listOf("Defense", "${ats?.defense ?: "-"}", "${hts?.defense ?: "-"}"),
            listOf("Points/game", ats?.let { ppg(it) } ?: "-", hts?.let { ppg(it) } ?: "-"),
            listOf("Allowed/game", ats?.let { papg(it) } ?: "-", hts?.let { papg(it) } ?: "-"),
            listOf("Streak", streakText(c, away), streakText(c, home)),
        )
        if (rng.nextBoolean() && g.rivalry.isBlank()) lines.add(1, ShowLine(Analyst.HOST, "Here's the tale of the tape."))
        return ShowSegment(title, kicker, lines, table)
    }

    /** A stadium name for reading ("Memorial Stadium", not ESPN's "Memorial Stadium (Clemson, SC)"). */
    fun venueName(v: String): String = v.replace(Regex("\\s*\\([^)]*\\)"), "").trim()

    private fun ppg(t: TeamSeason) = if (t.wins + t.losses == 0) "-" else "%.1f".format(t.pointsFor.toDouble() / (t.wins + t.losses))
    private fun papg(t: TeamSeason) = if (t.wins + t.losses == 0) "-" else "%.1f".format(t.pointsAgainst.toDouble() / (t.wins + t.losses))
    private fun streakText(c: Career, id: String) = streak(c, id).let { if (it > 0) "W$it" else if (it < 0) "L${-it}" else "-" }
}
