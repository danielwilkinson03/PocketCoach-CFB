package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.sim.Clip
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.PlayRecord
import com.pocketcoach.engine.sim.PlayType
import com.pocketcoach.engine.sim.TeamSide
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

// ---------- saved data ----------

/** One game on a yearbook page. Saved as one short string (see [YearbookGamePacked]). */
@Serializable(with = YearbookGamePacked::class)
class YearbookGame(
    val week: Int,
    val oppId: String,
    /** Opponent's name as it reads on the page (FCS schools keep their real name). */
    val opponent: String,
    /** "vs", "at" or "vs" (neutral site, with [neutral] set). */
    val home: Boolean,
    val neutral: Boolean,
    val us: Int,
    val them: Int,
    /** Bowl, playoff round or title game name; blank in the regular season. */
    val label: String = "",
    /** Opponent's final ranking that season (0 = unranked). */
    val oppRank: Int = 0,
    val oppRecord: String = "",
    val rivalry: String = "",
) {
    val won get() = us > them
    val score get() = "${if (won) "W" else "L"} $us-$them"
    val where get() = if (neutral) "vs" else if (home) "vs" else "at"
    // Bowls are only played in the postseason weeks (week 14 or later with any regular season length);
    // labelled September games (Aflac Kickoff...) are not bowls. See [Postseason.isBowlGame].
    val bowl get() = week >= Schedule.REGULAR_WEEKS_GENERATED + 2 && label.isNotEmpty() && !label.startsWith("Playoff") && !label.endsWith("Championship")
    val confTitleGame get() = label.endsWith("Championship") && label != "National Championship"
}

/** A standout player on a yearbook page. Saved as one short string (see [YearbookStarPacked]). */
@Serializable(with = YearbookStarPacked::class)
class YearbookStar(
    val name: String,
    val pos: String,
    val year: String,
    /** Season stat line ("3,410 pass yds, 31 TD, 7 INT"). */
    val line: String,
    /** Honors that season ("Heisman Trophy", "1st-team All-American"). */
    val honors: List<String> = emptyList(),
)

/** One season's page in the career scrapbook, written when the season is reviewed. */
@Serializable
class YearbookPage(
    val season: Int,
    val teamId: String,
    val role: Role,
    val wins: Int,
    val losses: Int,
    val confWins: Int = 0,
    val confLosses: Int = 0,
    /** Final ranking (0 = unranked). */
    val finalRank: Int = 0,
    val pointsFor: Int = 0,
    val pointsAgainst: Int = 0,
    val finish: String,
    /** The big title on the page ("National champions!"). */
    val headline: String,
    /** One sentence under it. */
    val story: String = "",
    val grade: Int = -1,
    val games: List<YearbookGame> = emptyList(),
    val stars: List<YearbookStar> = emptyList(),
    /**
     * Awards and honors for the team and its coaches, and rivalry trophies won or kept. Not saved with the page: the
     * season's awards and the trophy case are already in the save, so [Scrapbook.pages] fills these in when read.
     */
    val awards: List<String> = emptyList(),
    val trophies: List<String> = emptyList(),
    /** School and national records set. */
    val records: List<String> = emptyList(),
    /** The season's signature play (the dots, to watch again), if one was recorded. */
    val signature: Clip? = null,
    /** True for seasons before the yearbook existed (rebuilt from what the save still knows). */
    val partial: Boolean = false,
) {
    val record get() = "$wins-$losses"
    /** The season's best wins, best first ("31-24 over No. 4 Georgia (11-2)"), worked out from [games] (not saved). */
    val bestWins: List<String> get() = Scrapbook.bestWins(games)
}

/** A first in your coaching career ("First bowl win"). */
class Milestone(val season: Int, val title: String, val detail: String)

/** Every yearbook page, plus the season's best play so far (save version 13+). */
@Serializable
class YearbookState(
    val pages: MutableList<YearbookPage> = mutableListOf(),
    /** The best play your team made this season, kept until the page is written. */
    var bestPlay: Clip? = null,
    /** [bestPlay]'s weighted score (bigger games count more). */
    var bestScore: Int = 0,
)

/** The career scrapbook's front cover. */
class ScrapbookCover(
    val seasons: Int,
    val wins: Int,
    val losses: Int,
    val nationalTitles: Int,
    val confTitles: Int,
    val playoffs: Int,
    val bowlWins: Int,
    val bowlLosses: Int,
    val trophies: Int,
    val awardWinners: Int,
    val schools: List<String>,
)

/**
 * The yearly yearbook and the career scrapbook: after every season a page is written with the record, every
 * result, the best wins, the team's stars, awards, trophies and records, and the season's signature play.
 */
object Scrapbook {
    fun state(c: Career): YearbookState = c.yearbook

    // ---------- during the season ----------

    /** After one of your games: keep its best play if it beats the season's signature play so far. */
    fun noteGame(c: Career, sim: GameSim, game: ScheduledGame, clipId: (Int) -> Long) {
        val st = state(c)
        if (st.bestPlay?.season != c.season) { st.bestPlay = null; st.bestScore = 0 }
        val us = if (sim.setup.home.info.id == c.userTeamId) TeamSide.HOME else TeamSide.AWAY
        val won = game.winnerId() == c.userTeamId
        val bonus = (if (won) 15 else 0) +
            (if (game.label.isNotEmpty()) 25 else 0) +
            (if (game.rivalry.isNotEmpty() || Rivalries.series(c, game.homeId, game.awayId)?.trophy?.isNotEmpty() == true) 10 else 0)
        val best = sim.plays.filter { it.highlightScore >= 30 && madeBy(it) == us }.maxByOrNull { it.highlightScore } ?: return
        val score = best.highlightScore + bonus
        if (score <= st.bestScore) return
        val clip = Clip.of(best, sim, c.season, c.week, TopPlays.gameLine(c, game), userGame = true, id = clipId(best.index)) ?: return
        st.bestPlay = clip
        st.bestScore = score
    }

    /** The side that made the play: the defense on takeaways and sacks, else the offense. */
    private fun madeBy(r: PlayRecord): TeamSide =
        if (r.type == PlayType.INTERCEPTION || r.type == PlayType.FUMBLE_LOST || r.type == PlayType.SACK) r.offense.other() else r.offense

    // ---------- the page ----------

    /** Write this season's page (called from the season review, after awards, records and trophies are settled). */
    fun writePage(c: Career) {
        val st = state(c)
        if (st.pages.any { it.season == c.season }) return
        st.pages += buildPage(c)
        st.bestPlay = null
        st.bestScore = 0
    }

    private fun buildPage(c: Career): YearbookPage {
        val teamId = c.userTeamId
        val ts = c.userSeason
        val rec = c.history.lastOrNull { it.season == c.season }
        val games = c.gamesFor(teamId).filter { it.played }.map { g ->
            val home = g.homeId == teamId
            val oppId = g.opponentOf(teamId)
            val opp = c.ts(oppId)
            YearbookGame(
                week = g.week, oppId = oppId,
                opponent = if (oppId == "fcs" && g.fcsName.isNotEmpty()) g.fcsName else c.info(oppId).school,
                home = home, neutral = g.neutral,
                us = if (home) g.homeScore!! else g.awayScore!!, them = if (home) g.awayScore!! else g.homeScore!!,
                label = g.label, oppRank = opp?.rank?.takeIf { it in 1..25 } ?: 0, oppRecord = opp?.record ?: "",
                rivalry = g.rivalry.ifEmpty { Rivalries.series(c, g.homeId, g.awayId)?.trophy ?: "" },
            )
        }
        val finish = rec?.finish ?: ""
        val (headline, story) = headline(c, ts, finish, games)
        return YearbookPage(
            season = c.season, teamId = teamId, role = c.role, wins = ts.wins, losses = ts.losses,
            confWins = ts.confWins, confLosses = ts.confLosses, finalRank = ts.rank.takeIf { it in 1..25 } ?: 0,
            pointsFor = ts.pointsFor, pointsAgainst = ts.pointsAgainst, finish = finish,
            headline = headline, story = story, grade = rec?.grade ?: -1, games = games,
            stars = stars(c, teamId), records = records(c, c.season, teamId),
            signature = state(c).bestPlay?.takeIf { it.season == c.season },
        )
    }

    private fun headline(c: Career, ts: TeamSeason, finish: String, games: List<YearbookGame>): Pair<String, String> {
        val school = c.info(ts.id).school
        val conf = c.info(ts.id).conference
        val bowl = games.lastOrNull { it.bowl }
        val title = when {
            c.champion == ts.id -> "National champions!"
            ts.id in c.playoffSeeds -> "Playoff bound"
            ts.confChampion -> "$conf champions"
            ts.wins >= 10 -> "A ${ts.wins}-win season"
            bowl != null && bowl.won -> "${bowl.label} champions"
            ts.wins >= 6 -> "Bowl eligible"
            ts.wins <= 3 -> "A season to learn from"
            else -> "A building year"
        }
        val big = games.filter { it.won }.maxByOrNull { winValue(it) }
        val story = buildString {
            append("$school went ${ts.wins}-${ts.losses}")
            if (ts.confWins + ts.confLosses > 0) append(" (${ts.confWins}-${ts.confLosses} $conf)")
            if (ts.rank in 1..25) append(" and finished No. ${ts.rank}")
            append(". ")
            if (big != null && winValue(big) >= 60) append("The signature win: ${big.us}-${big.them} over ${rankName(big)}${if (big.label.isNotEmpty()) " in the ${big.label}" else ""}.")
            else if (finish.isNotEmpty()) append(endSentence("Finish: ${finish.lowercase().replaceFirstChar { it.uppercase() }}"))
        }.trim()
        return title to story
    }

    /** How big a win was: opponent's final rank, record, the stage and the rivalry. */
    private fun winValue(g: YearbookGame): Int {
        val (w, l) = g.oppRecord.split('-').mapNotNull { it.toIntOrNull() }.let { (it.getOrNull(0) ?: 0) to (it.getOrNull(1) ?: 0) }
        return (if (g.oppRank > 0) 60 + (26 - g.oppRank) * 3 else 0) + (w - l) * 3 +
            (if (g.label.isNotEmpty()) 30 else 0) + (if (g.rivalry.isNotEmpty()) 15 else 0)
    }

    private fun rankName(g: YearbookGame) = (if (g.oppRank > 0) "No. ${g.oppRank} " else "") + g.opponent

    fun bestWins(games: List<YearbookGame>): List<String> =
        games.filter { it.won && it.oppId != "fcs" }.sortedByDescending { winValue(it) }.take(3).map { g ->
            buildString {
                append("${g.us}-${g.them} ${if (g.where == "at") "at" else "over"} ${rankName(g)}")
                if (g.oppRecord.isNotEmpty()) append(" (${g.oppRecord})")
                if (g.label.isNotEmpty()) append(", ${g.label}") else if (g.rivalry.isNotEmpty()) append(", ${g.rivalry}")
            }
        }

    /** Up to five standouts: honored players first, then the most productive. */
    private fun stars(c: Career, teamId: String): List<YearbookStar> {
        val honors = playerHonors(c, c.season, teamId)
        val rows = NationalStats.table(c).team(teamId)
        val byKey = rows.associateBy { it.key }
        val picks = LinkedHashMap<String, YearbookStar>()
        // Honored players (including linemen and kickers, who have no stat line).
        honors.entries.sortedByDescending { e -> e.value.sumOf { honorWeight(it) } }.forEach { (key, list) ->
            val r = byKey[key]
            val pos = key.substringAfterLast('|')
            picks[key] = YearbookStar(PlayerKeys.name(key), r?.pos?.label ?: posLabel(pos), r?.year?.label ?: "", r?.let { Honors.statLine(it) } ?: "", list)
        }
        rows.filter { it.games > 0 }.sortedByDescending { Honors.production(it) }.forEach { r ->
            if (picks.size >= 5 || r.key in picks) return@forEach
            picks[r.key] = YearbookStar(r.name, r.pos.label, r.year.label, Honors.statLine(r))
        }
        return picks.values.take(5)
    }

    private fun posLabel(name: String) = runCatching { com.pocketcoach.engine.model.Position.valueOf(name).label }.getOrDefault(name)

    private fun honorWeight(h: String) = when {
        h.startsWith(Award.HEISMAN.short) -> 100
        h.startsWith("1st-team All") -> 30
        h.contains("All-American") -> 15
        h.contains("All-") -> 5
        else -> 20
    }

    /** Player key -> honors that season, for one team. */
    private fun playerHonors(c: Career, season: Int, teamId: String): Map<String, List<String>> {
        val s = Honors.season(c, season) ?: return emptyMap()
        val out = LinkedHashMap<String, MutableList<String>>()
        fun add(h: Honoree, text: String) { if (h.teamId == teamId && !h.key.startsWith("coach|")) out.getOrPut(h.key) { mutableListOf() } += text }
        s.awards.forEach { add(it.winner, it.award.label) }
        s.heisman.drop(1).take(3).forEach { add(it.who, "${Award.HEISMAN.short} finalist") }
        s.allAmerica.forEach { add(it.who, "${Honors.ordinal(it.team)}-team All-American") }
        s.conferences.forEach { ch ->
            ch.offensivePlayer?.let { add(it, "${ch.conference} Offensive Player of the Year") }
            ch.defensivePlayer?.let { add(it, "${ch.conference} Defensive Player of the Year") }
            ch.freshman?.let { add(it, "${ch.conference} Freshman of the Year") }
            ch.team.forEach { add(it.who, "All-${ch.conference}") }
        }
        return out
    }

    /** Award lines for the page: team awards first, then the coaches. */
    private fun awards(c: Career, season: Int, teamId: String): List<String> {
        val s = Honors.season(c, season) ?: return emptyList()
        val out = mutableListOf<String>()
        s.awards.filter { it.winner.teamId == teamId }.forEach { a ->
            out += "${a.award.label}: ${if (a.winner.you) "you" else a.winner.name}${if (a.award.coach) "" else " (${a.winner.pos})"}"
        }
        val aa = s.allAmerica.filter { it.who.teamId == teamId }
        if (aa.isNotEmpty()) {
            val first = aa.count { it.team == 1 }
            out += "${plural(aa.size, "All-American")}" + if (first > 0) " ($first on the first team)" else ""
        }
        s.conferences.forEach { ch ->
            ch.coach?.takeIf { it.teamId == teamId }?.let { out += "${ch.conference} Coach of the Year: ${if (it.you) "you" else it.name}" }
            val n = ch.team.count { it.who.teamId == teamId }
            if (n > 0) out += "${plural(n, "first-team all-${ch.conference} pick")}"
        }
        return out
    }

    private fun trophies(c: Career, season: Int, teamId: String): List<String> =
        Rivalries.state(c).trophyCase.filter { it.season == season && it.teamId == teamId }.map { t ->
            "${if (t.won) "Won back" else "Kept"} the ${t.trophy.removePrefix("The ")}, ${t.score} vs ${c.info(t.opponentId).school}"
        }

    /**
     * National records, and school records once the school's book has an earlier season to beat (books start empty
     * with the career, so everything in the first season would "set a record"). At most six, national first.
     */
    private fun records(c: Career, season: Int, teamId: String): List<String> {
        val firstBook = Honors.state(c).seasons.minOfOrNull { it.season } ?: season
        return Honors.state(c).records.filter {
            it.years == "$season" && it.holderTeam == teamId && (it.book == RecordMark.FBS || (it.book == teamId && season > firstBook))
        }
            .sortedBy { if (it.book == RecordMark.FBS) 0 else 1 }
            .map { m ->
                val what = m.stat?.amount(m.value) ?: "${m.value} ${m.teamStat?.label?.lowercase() ?: ""}".trim()
                val book = if (m.book == RecordMark.FBS) "National record" else "School record"
                val who = if (m.teamStat != null) "" else "${m.holder}, "
                "$book (${m.scope.label.lowercase()}): $who$what" + if (m.detail.isNotEmpty()) " (${m.detail})" else ""
            }.distinct().take(6)
    }

    // ---------- the scrapbook ----------

    /**
     * Every page, newest first. Seasons coached before the yearbook existed get a shorter page rebuilt from what the
     * save still knows (record, finish, awards and trophies).
     */
    fun pages(c: Career): List<YearbookPage> {
        val st = state(c)
        val have = st.pages.map { it.season }.toSet()
        val old = c.history.filter { it.season !in have }.map { h ->
            YearbookPage(
                season = h.season, teamId = h.teamId, role = h.role, wins = h.wins, losses = h.losses, finish = h.finish,
                headline = when {
                    h.finish.startsWith("National") -> "National champions!"
                    h.finish.startsWith("Playoff") -> "Playoff bound"
                    h.finish.startsWith("Conference") -> "${c.info(h.teamId).conference} champions"
                    h.wins >= 10 -> "A ${h.wins}-win season"
                    h.wins >= 6 -> "Bowl eligible"
                    else -> "A building year"
                },
                story = "${c.info(h.teamId).school} went ${h.wins}-${h.losses}. ${endSentence("Finish: ${h.finish.lowercase()}")}",
                grade = h.grade, awards = awards(c, h.season, h.teamId), trophies = trophies(c, h.season, h.teamId),
                records = records(c, h.season, h.teamId), partial = true,
            )
        }
        return (st.pages.map { withHonors(c, it) } + old).sortedByDescending { it.season }
    }

    /** A saved page with its awards and trophies filled in from the season's honors and the trophy case. */
    private fun withHonors(c: Career, p: YearbookPage) = YearbookPage(
        season = p.season, teamId = p.teamId, role = p.role, wins = p.wins, losses = p.losses, confWins = p.confWins,
        confLosses = p.confLosses, finalRank = p.finalRank, pointsFor = p.pointsFor, pointsAgainst = p.pointsAgainst,
        finish = p.finish, headline = p.headline, story = p.story, grade = p.grade, games = p.games, stars = p.stars,
        awards = p.awards.ifEmpty { awards(c, p.season, p.teamId) }, trophies = p.trophies.ifEmpty { trophies(c, p.season, p.teamId) },
        records = p.records, signature = p.signature, partial = p.partial,
    )

    /** Won the conference that season (title game win, or the "Conference champion" finish on older pages). */
    fun confTitle(c: Career, p: YearbookPage): Boolean =
        p.finish.startsWith("Conference") || p.headline == "${c.info(p.teamId).conference} champions" || p.games.any { it.won && it.confTitleGame }

    fun page(c: Career, season: Int): YearbookPage? = pages(c).firstOrNull { it.season == season }

    fun cover(c: Career): ScrapbookCover {
        val p = pages(c)
        val bowls = p.flatMap { it.games }.filter { it.bowl }
        return ScrapbookCover(
            seasons = p.size, wins = p.sumOf { it.wins }, losses = p.sumOf { it.losses },
            nationalTitles = p.count { it.finish.startsWith("National") },
            confTitles = p.count { confTitle(c, it) },
            playoffs = p.count { it.finish.startsWith("Playoff") || it.finish.startsWith("National") },
            bowlWins = bowls.count { it.won }, bowlLosses = bowls.count { !it.won },
            trophies = p.sumOf { it.trophies.size },
            awardWinners = p.sumOf { pg -> pg.awards.count { ':' in it } },
            schools = p.sortedBy { it.season }.map { it.teamId }.distinct(),
        )
    }

    /** Career firsts, oldest first. */
    fun milestones(c: Career): List<Milestone> {
        val out = mutableListOf<Milestone>()
        val seen = HashSet<String>()
        fun first(key: String, season: Int, title: String, detail: String) { if (seen.add(key)) out += Milestone(season, title, detail) }
        for (p in pages(c).sortedBy { it.season }) {
            val school = c.info(p.teamId).school
            first("job-${p.teamId}-${p.role}", p.season, "First season at $school", "${p.role.longLabel}, ${p.record}")
            p.games.sortedBy { it.week }.forEach { g ->
                if (g.won) first("win", p.season, "First win", "${g.us}-${g.them} ${if (g.where == "at") "at" else "over"} ${g.opponent}")
                if (g.won && g.oppRank in 1..25) first("ranked", p.season, "First ranked win", "${g.us}-${g.them} over ${rankName(g)}")
                if (g.won && g.oppRank in 1..5) first("top5", p.season, "First top-5 win", "${g.us}-${g.them} over ${rankName(g)}")
                if (g.won && g.bowl) first("bowl", p.season, "First bowl win", "${g.label}, ${g.us}-${g.them} over ${g.opponent}")
            }
            if (p.wins >= 10) first("ten", p.season, "First 10-win season", "$school went ${p.record}")
            if (p.trophies.isNotEmpty()) first("trophy", p.season, "First rivalry trophy", p.trophies.first())
            if (confTitle(c, p)) first("conf", p.season, "First conference title", "$school, ${p.record}")
            if (p.finish.startsWith("Playoff") || p.finish.startsWith("National")) first("playoff", p.season, "First playoff trip", "$school, ${p.record}")
            if (p.finish.startsWith("National")) first("title", p.season, "First national title", "$school, ${p.record}")
            p.awards.firstOrNull { it.startsWith(Award.HEISMAN.label) }?.let { first("heisman", p.season, "First ${Award.HEISMAN.short} winner", it.substringAfter(": ")) }
        }
        return out
    }
}

// ---------- compact saving ----------
// A page lists every game and a few stars; saved as delimited strings they take about a third of the room.

private fun ybClean(s: String) = s.replace('|', '/').replace('~', '-')

object YearbookGamePacked : KSerializer<YearbookGame> {
    override val descriptor = PrimitiveSerialDescriptor("YearbookGame", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: YearbookGame) = with(value) {
        encoder.encodeString(
            listOf("$week", oppId, ybClean(opponent), if (home) "1" else "", if (neutral) "1" else "", "$us", "$them",
                ybClean(label), if (oppRank > 0) "$oppRank" else "", oppRecord, ybClean(rivalry)).joinToString("|").trimEnd('|'),
        )
    }
    override fun deserialize(decoder: Decoder): YearbookGame {
        val f = decoder.decodeString().split('|')
        fun at(i: Int) = f.getOrElse(i) { "" }
        return YearbookGame(at(0).toInt(), at(1), at(2), at(3) == "1", at(4) == "1", at(5).toInt(), at(6).toInt(),
            at(7), at(8).toIntOrNull() ?: 0, at(9), at(10))
    }
}

object YearbookStarPacked : KSerializer<YearbookStar> {
    override val descriptor = PrimitiveSerialDescriptor("YearbookStar", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: YearbookStar) = with(value) {
        encoder.encodeString((listOf(ybClean(name), pos, year, ybClean(line)) + honors.map { ybClean(it) }).joinToString("|"))
    }
    override fun deserialize(decoder: Decoder): YearbookStar {
        val f = decoder.decodeString().split('|')
        fun at(i: Int) = f.getOrElse(i) { "" }
        return YearbookStar(at(0), at(1), at(2), at(3), f.drop(4))
    }
}
