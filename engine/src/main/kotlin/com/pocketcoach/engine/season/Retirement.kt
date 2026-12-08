package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.Role
import com.pocketcoach.engine.model.TeamInfo
import com.pocketcoach.engine.sim.Clip
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One season in the yearbook. */
@Serializable
class YbSeason(
    val season: Int,
    val teamId: String,
    val role: Role,
    val wins: Int,
    val losses: Int,
    val finish: String,
    val rank: Int = 0,
    val confChampion: Boolean = false,
    val grade: Int = -1,
    val reputation: Int = -1,
    /** Your coaching awards that season ("AP Coach of the Year", "SEC Coach of the Year"). */
    val awards: List<String> = emptyList(),
    val farewell: Boolean = false,
) {
    val record get() = "$wins-$losses"
    val nationalChampion get() = finish == "National champion"
    val playoff get() = nationalChampion || finish.startsWith("Playoff")
}

/** One job: the same school and role in a row. */
@Serializable
class YbStop(
    val teamId: String,
    val role: Role,
    val first: Int,
    val last: Int,
    val wins: Int,
    val losses: Int,
    val nationalTitles: Int,
    val confTitles: Int,
    val playoffs: Int,
) {
    val years get() = if (first == last) "$first" else "$first-${last % 100}"
    val record get() = "$wins-$losses"
}

/** A line in a yearbook list: a headline and the detail under it. */
@Serializable
class YbLine(val title: String, val detail: String = "", val teamId: String = "", val season: Int = 0)

/** A player you coached who was honored, drafted or both. */
@Serializable
class YbPlayer(
    val name: String,
    val pos: String,
    val teamId: String,
    val years: String,
    /** "Heisman Trophy 2031 · 2x All-American". */
    val honors: String,
    /** "2033: round 1, pick 4 · 6 Pro Bowls" or "". */
    val nfl: String = "",
    val hallOfFame: Boolean = false,
    /** Sort weight: the best careers first. */
    val score: Int = 0,
)

/** Head-to-head as a coach against one school. */
@Serializable
class YbVs(val teamId: String, val wins: Int, val losses: Int)

/** The career by the numbers. */
@Serializable
class YbTotals(
    val seasons: Int,
    val wins: Int,
    val losses: Int,
    val hcSeasons: Int,
    val hcWins: Int,
    val hcLosses: Int,
    val nationalTitles: Int,
    val confTitles: Int,
    val playoffs: Int,
    val postseasons: Int,
    val tenWinSeasons: Int,
    val top10Finishes: Int,
    val schools: Int,
    val longestWinStreak: Int,
    val reputationPeak: Int,
    val reputationFinal: Int,
    val earningsK: Int,
    val draftPicks: Int,
    val firstRounders: Int,
    val allAmericans: Int,
    val trophies: Int,
) {
    val games get() = wins + losses
    val pct get() = if (games == 0) 0.0 else wins.toDouble() / games
    val record get() = "$wins-$losses"
    val hcRecord get() = "$hcWins-$hcLosses"
}

/**
 * A retired coach's yearbook: the whole career in one small, self-contained object (no data pack needed to read it),
 * kept in the Retired section and exported as a web page ([Retirement.html]).
 */
@Serializable
class Yearbook(
    val id: String,
    val firstSeason: Int,
    val lastSeason: Int,
    val mode: CareerMode,
    val difficulty: Difficulty,
    val finalTeamId: String,
    val finalRole: Role,
    /** You coached a farewell season before retiring (false = retired on the spot). */
    val farewell: Boolean,
    /** Every school the yearbook mentions, so it reads the same after data updates. */
    val teams: List<TeamInfo>,
    val seasons: List<YbSeason>,
    val stops: List<YbStop>,
    val totals: YbTotals,
    /** Your own honors: coaching awards, Rings of Honor, the Hall of Fame verdict. */
    val accolades: List<YbLine>,
    val trophies: List<YbLine>,
    val rivals: List<YbVs>,
    val players: List<YbPlayer>,
    val records: List<YbLine>,
    val hallOfFame: String,
    /** The send-off story, a few short paragraphs. */
    val story: List<String>,
    val farewellTour: List<String> = emptyList(),
    val highlights: List<Clip> = emptyList(),
    /** Phone time (ms) the coach retired, for sorting the Retired list. */
    val retiredAt: Long = 0,
) {
    fun info(id: String): TeamInfo = teams.firstOrNull { it.id == id } ?: Career.FCS_TEAM
    val years get() = if (firstSeason == lastSeason) "$firstSeason" else "$firstSeason-$lastSeason"
    /** Shown in the Retired list. */
    val title get() = "${info(finalTeamId).school} · ${finalRole.longLabel}"
    val summary get() = buildList {
        add(years)
        add(totals.record)
        if (totals.nationalTitles > 0) add(plural(totals.nationalTitles, "national title"))
        else if (totals.confTitles > 0) add(plural(totals.confTitles, "conference title"))
    }.joinToString(" · ")
}

/**
 * Retirement: announce a farewell season (one last year at your school), or retire between seasons on the spot.
 * Either way the save is over: [retire] writes the career yearbook into [Career.retired], and the app moves the save
 * out of the five slots into the Retired section. There is no second career.
 *
 * Farewell season rules (real-world inspired, Claude's tuning):
 * - Announce any time in the regular season (that season is your last), or at the season review or during the
 *   offseason (next season is your last). Not while fired: then you take a job or retire now.
 * - The locker room rallies ("win one for Coach"): team chemistry +6 at the announcement.
 * - Recruits shy away from a coach on his way out: interest you build counts 30% less as head coach, 15% less as a
 *   coordinator (the head coach stays, so it hurts less).
 * - Job security no longer matters: you can't be fired, schools stop calling, and no extension is offered.
 * - Road crowds and opposing schools salute you on the farewell tour; your last home game gets a send-off.
 */
object Retirement {
    const val ANNOUNCE_CHEMISTRY = 6
    const val HC_RECRUIT_FACTOR = 0.7
    const val COORD_RECRUIT_FACTOR = 0.85

    fun isRetired(c: Career) = c.retired != null

    /** Your farewell season is this one (being played, or just finished and under review). */
    fun inFarewellSeason(c: Career) = c.farewellSeason != 0 && c.farewellSeason == c.season && c.phase != SeasonPhase.OFFSEASON

    /** The farewell season just ended: the review leads to retirement instead of the coaching carousel. */
    fun finalReview(c: Career) = c.farewellSeason != 0 && c.farewellSeason == c.season && c.phase == SeasonPhase.REVIEW

    /** Which season would be your last if you announced now (0 = you can't announce now). */
    fun announceTarget(c: Career): Int = when {
        c.retired != null || c.farewellSeason != 0 || c.fired -> 0
        c.phase == SeasonPhase.REGULAR -> c.season
        c.phase == SeasonPhase.REVIEW || c.phase == SeasonPhase.OFFSEASON -> c.season + 1
        else -> 0
    }

    /** Why you can't announce a farewell season right now, in plain words (null = you can). */
    fun announceProblem(c: Career): String? = when {
        c.retired != null -> "You've retired."
        c.farewellSeason != 0 -> "You've already announced ${c.farewellSeason} as your last season."
        c.fired -> "You've been fired: take a new job first, or retire now."
        c.phase == SeasonPhase.CONF_CHAMP || c.phase == SeasonPhase.POSTSEASON -> "Wait for the season review to announce next season as your last."
        else -> null
    }

    fun announceFarewell(c: Career): Boolean {
        if (announceProblem(c) != null) return false
        val target = announceTarget(c)
        if (target == 0) return false
        c.farewellSeason = target
        c.chemistry = (c.chemistry + ANNOUNCE_CHEMISTRY).coerceAtMost(100)
        val school = c.userTeam.school
        val line = if (target == c.season && c.phase == SeasonPhase.REGULAR)
            "You announce that this season, your ${ordinalSeason(c)} as a coach, will be your last. The ${c.userTeam.nickname} vow to send you out a winner."
        else "You announce that the $target season will be your last. $school will give you one more year on the sideline."
        c.news.add(0, line)
        c.farewellNotes += "$line"
        // Staying one more year: offers and an extension don't matter now.
        if (c.phase == SeasonPhase.REVIEW) {
            c.offers.clear()
            c.contracts.extension = null
            c.contracts.extensionNote = ""
        }
        News.trimFeed(c)
        return true
    }

    private fun ordinalSeason(c: Career) = Honors.ordinal(c.history.size + 1)

    /** Retiring on the spot is allowed between seasons: at the season review or during the offseason. */
    fun retireProblem(c: Career): String? = when {
        c.retired != null -> "You've already retired."
        c.liveGame != null -> "Finish the game in progress first."
        c.phase != SeasonPhase.REVIEW && c.phase != SeasonPhase.OFFSEASON ->
            "You can retire at the season review or during the offseason. To leave after this season, announce a farewell season."
        else -> null
    }

    /** Lame-duck recruiting: how much of the interest you build still counts. */
    fun recruitingFactor(c: Career): Double = when {
        c.farewellSeason == 0 -> 1.0
        c.role == Role.HC -> HC_RECRUIT_FACTOR
        else -> COORD_RECRUIT_FACTOR
    }

    /** After each of your games in the farewell season: road salutes and the last home game. */
    fun afterGame(c: Career, g: ScheduledGame) {
        if (!inFarewellSeason(c) || !g.involves(c.userTeamId) || !g.played) return
        val opp = g.opponentOf(c.userTeamId)
        val oppName = if (g.fcsName.isNotEmpty()) g.fcsName else c.info(opp).school
        val won = g.winnerId() == c.userTeamId
        val home = g.homeId == c.userTeamId && !g.neutral
        val score = "${maxOf(g.homeScore!!, g.awayScore!!)}-${minOf(g.homeScore!!, g.awayScore!!)}"
        val lastHome = home && c.schedule.none { it.homeId == c.userTeamId && !it.neutral && !it.played && it.week > g.week }
        val note = when {
            lastHome -> "Your last home game: the crowd stood for the whole fourth quarter" + (if (won) ", and your players carried you off the field after a $score win over $oppName." else ". A $score loss to $oppName, but nobody left early.")
            g.rivalry.isNotEmpty() -> "Your last ${g.rivalry}" + (if (won) ": a $score win to remember." else ": $oppName won it $score.")
            !home && !g.neutral -> "$oppName saluted you before kickoff on the farewell tour" + (if (won) ", then you won $score." else "; they won $score.")
            else -> ""
        }
        if (note.isEmpty()) return
        c.farewellNotes += "Week ${g.week}: $note"
        c.news.add(0, "Farewell tour: $note")
        News.trimFeed(c)
    }

    /** At the farewell season's review: no firing, no offers, no extension. */
    fun closeFarewellSeason(c: Career) {
        if (!finalReview(c)) return
        c.fired = false
        c.offers.clear()
        c.contracts.extension = null
        c.contracts.extensionNote = ""
        c.contracts.notRenewed = false
        val us = c.userSeason
        val line = "Your final season ends ${us.record}" + (c.history.lastOrNull()?.finish?.let { if (it != "No postseason") " ($it)" else "" } ?: "") + "."
        c.farewellNotes += line
    }

    /**
     * Retire: build the yearbook and mark the career as over. The app then moves the save into the Retired section.
     * Returns the yearbook, or null when retiring isn't allowed right now ([retireProblem]).
     */
    fun retire(c: Career, now: Long = 0): Yearbook? {
        if (retireProblem(c) != null) return null
        val yb = yearbook(c, now)
        c.retired = yb
        c.news.add(0, "You retire after ${plural(yb.totals.seasons, "season")} as a coach.")
        return yb
    }

    // ---------- building the yearbook ----------

    fun yearbook(c: Career, now: Long = 0): Yearbook {
        val hist = c.history.sortedBy { it.season }
        val honors = c.honors
        // Your own coaching awards, by season.
        val awardsBySeason = honors.seasons.associate { sh ->
            sh.season to (sh.awards.filter { it.winner.you }.map { it.award.label } +
                sh.conferences.filter { it.coach?.you == true }.map { "${it.conference} Coach of the Year" })
        }
        val seasons = hist.map { h ->
            YbSeason(h.season, h.teamId, h.role, h.wins, h.losses, h.finish, h.rank,
                h.confChampion || h.finish == "Conference champion", h.grade, h.reputationAfter,
                awardsBySeason[h.season].orEmpty(), farewell = c.farewellSeason == h.season)
        }
        val stops = mutableListOf<YbStop>()
        for (s in seasons) {
            val last = stops.lastOrNull()
            if (last != null && last.teamId == s.teamId && last.role == s.role && last.last == s.season - 1) {
                stops[stops.lastIndex] = YbStop(last.teamId, last.role, last.first, s.season, last.wins + s.wins, last.losses + s.losses,
                    last.nationalTitles + (if (s.nationalChampion) 1 else 0), last.confTitles + (if (s.confChampion) 1 else 0), last.playoffs + (if (s.playoff) 1 else 0))
            } else stops += YbStop(s.teamId, s.role, s.season, s.season, s.wins, s.losses,
                if (s.nationalChampion) 1 else 0, if (s.confChampion) 1 else 0, if (s.playoff) 1 else 0)
        }
        fun coachedThere(teamId: String, first: Int, last: Int) = hist.any { it.teamId == teamId && it.season in first..last }

        // Players you coached who earned honors, and the ones who went pro.
        val pros = c.pros.players.filter { it.coached && !it.legacy }
        val players = mutableListOf<YbPlayer>()
        val proUsed = mutableSetOf<Int>()
        for (l in honors.legacies) {
            if (!coachedThere(l.teamId, l.firstSeason, l.lastSeason)) continue
            if (l.heismans == 0 && l.allAmerica == 0 && l.nationalAwards == 0 && !l.hallOfFame && !l.ringOfHonor) continue
            val pro = pros.firstOrNull { it.school == l.teamId && it.name == l.name && it.id !in proUsed }
            pro?.let { proUsed += it.id }
            val h = buildList {
                if (l.heismans > 0) add(if (l.heismans > 1) "${l.heismans}x ${Award.HEISMAN.label}" else Award.HEISMAN.label)
                if (l.allAmericaFirst > 0) add("${l.allAmericaFirst}x first-team All-American")
                else if (l.allAmerica > 0) add("${l.allAmerica}x All-American")
                val other = l.nationalAwards - l.heismans
                if (other > 0) add(plural(other, "national award"))
                if (l.ringOfHonor) add("Ring of Honor")
                if (l.hallOfFame) add("College Football Hall of Fame")
            }.joinToString(" · ")
            players += YbPlayer(l.name, l.pos.label, l.teamId, l.years, h, pro?.let { proLine(it) } ?: "", l.hallOfFame,
                l.heismans * 60 + l.allAmericaFirst * 25 + l.allAmerica * 8 + l.nationalAwards * 15 + (if (l.hallOfFame) 40 else 0) + (pro?.let { proScore(it) } ?: 0))
        }
        for (p in pros) {
            if (p.id in proUsed) continue
            players += YbPlayer(p.name, p.position.label, p.school, "Draft ${p.draftYear}", "", proLine(p), false, proScore(p))
        }
        players.sortByDescending { it.score }

        // Records your players and teams set while you coached there.
        val records = honors.records.filter { r ->
            val year = Regex("""(\d{4})""").find(r.years)?.value?.toIntOrNull() ?: return@filter false
            val end = r.years.substringAfter('-', "").let { tail -> if (tail.length == 2) year / 100 * 100 + tail.toInt() else year }
            coachedThere(r.holderTeam, year, maxOf(year, end))
        }.map { r ->
            val book = if (r.book == RecordMark.FBS) "FBS record" else "${c.info(r.book).school} record"
            val what = r.stat?.label ?: r.teamStat?.label ?: ""
            YbLine("$book: ${r.scope.label.lowercase()} $what", "%,d by ${r.holder} (${r.years})".format(r.value) + if (r.detail.isNotEmpty()) ", ${r.detail}" else "", r.holderTeam)
        }.sortedBy { if (it.title.startsWith("FBS")) 0 else 1 }

        // Trophies and rivals.
        val trophies = c.legacy.trophyCase.groupBy { it.trophy to it.teamId }.map { (k, wins) ->
            YbLine(if (wins.size > 1) "${k.first} (${wins.size}x)" else k.first, wins.joinToString(", ") { "${it.season} (${it.score})" }, k.second, wins.minOf { it.season })
        }.sortedByDescending { it.title.substringAfter("(", "1x").takeWhile { ch -> ch.isDigit() }.toIntOrNull() ?: 1 }
        val rivals = c.legacy.coachVs.filter { it.wins + it.losses > 0 }.sortedByDescending { it.wins + it.losses }.take(12).map { YbVs(it.teamId, it.wins, it.losses) }

        // Your own honors.
        val accolades = mutableListOf<YbLine>()
        for (s in seasons) for (a in s.awards) accolades += YbLine(a, "${s.season} · ${c.info(s.teamId).school}, ${s.record}", s.teamId, s.season)
        for (r in honors.ring.filter { it.pos == "HC" && it.name.startsWith("You") }) accolades += YbLine("${c.info(r.teamId).school} Ring of Honor", "Inducted ${r.inducted}: ${r.reason}", r.teamId, r.inducted)
        for (s in seasons.filter { it.nationalChampion }) accolades += YbLine("National champion", "${s.season} · ${c.info(s.teamId).school}, ${s.record}", s.teamId, s.season)
        val resume = Honors.coachResume(c)
        val retiredAfter = hist.lastOrNull()?.season ?: c.season
        val hof = when {
            resume.meets && (resume.titles > 0 || resume.pct >= 0.7) ->
                "Hall of Fame: meets the real coaching bar (${resume.seasons} seasons and ${resume.games} games as head coach, a ${pctText(resume.pct)} winning percentage). Eligible three years after retiring; voters will call your name in the class of ${retiredAfter + 4}."
            resume.meets ->
                "Hall of Fame: meets the real coaching bar (${resume.seasons} seasons, ${resume.games} games as head coach, ${pctText(resume.pct)}). On the ballot from ${retiredAfter + 4}; a title would have sealed it."
            resume.seasons == 0 ->
                "Hall of Fame: the College Football Hall of Fame only inducts head coaches (10 seasons, 100 games, a .600 winning percentage). Coordinators go in through their players."
            else ->
                "Hall of Fame: falls short of the real bar of 10 seasons, 100 games and a .600 winning percentage as head coach (you: ${resume.seasons} seasons, ${resume.games} games, ${pctText(resume.pct)})."
        }
        accolades += YbLine(if (resume.meets) "College Football Hall of Fame" else "Hall of Fame ballot", hof.substringAfter(": "))

        val totals = YbTotals(
            seasons = seasons.size,
            wins = seasons.sumOf { it.wins }, losses = seasons.sumOf { it.losses },
            hcSeasons = seasons.count { it.role == Role.HC },
            hcWins = seasons.filter { it.role == Role.HC }.sumOf { it.wins }, hcLosses = seasons.filter { it.role == Role.HC }.sumOf { it.losses },
            nationalTitles = seasons.count { it.nationalChampion },
            confTitles = seasons.count { it.confChampion },
            playoffs = seasons.count { it.playoff },
            postseasons = seasons.count { it.finish != "No postseason" },
            tenWinSeasons = seasons.count { it.wins >= 10 },
            top10Finishes = seasons.count { it.rank in 1..10 },
            schools = seasons.map { it.teamId }.distinct().size,
            longestWinStreak = c.legacy.coachLongest,
            reputationPeak = maxOf(c.reputation, hist.maxOfOrNull { it.reputationAfter } ?: 0),
            reputationFinal = c.reputation,
            earningsK = c.contracts.earningsK,
            draftPicks = pros.count { it.round > 0 },
            firstRounders = pros.count { it.round == 1 },
            allAmericans = honors.legacies.count { it.allAmerica > 0 && coachedThere(it.teamId, it.firstSeason, it.lastSeason) },
            trophies = c.legacy.trophyCase.size,
        )

        val ids = buildSet {
            add(c.userTeamId)
            seasons.forEach { add(it.teamId) }
            rivals.forEach { add(it.teamId) }
            players.forEach { add(it.teamId) }
            trophies.forEach { add(it.teamId) }
            records.forEach { add(it.teamId) }
            c.legacy.trophyCase.forEach { add(it.opponentId) }
        }
        val first = hist.firstOrNull()?.season ?: c.season
        return Yearbook(
            id = "${c.worldSeed}-$retiredAfter",
            firstSeason = first, lastSeason = retiredAfter,
            mode = c.mode, difficulty = c.difficulty,
            finalTeamId = c.userTeamId, finalRole = c.role,
            farewell = c.farewellSeason != 0 && c.farewellSeason <= retiredAfter,
            teams = c.teamInfo.filter { it.id in ids },
            seasons = seasons, stops = stops, totals = totals,
            accolades = accolades, trophies = trophies, rivals = rivals,
            players = players.take(80), records = records.take(40),
            hallOfFame = hof,
            story = story(c, seasons, stops, totals),
            farewellTour = c.farewellNotes.toList(),
            highlights = c.savedHighlights.toList(),
            retiredAt = now,
        )
    }

    private fun proLine(p: com.pocketcoach.engine.season.ProPlayer): String = buildList {
        add(p.draftText)
        if (p.proBowls > 0) add(plural(p.proBowls, "Pro Bowl"))
        if (p.allPro > 0) add("${p.allPro}x All-Pro")
        if (p.mvps > 0) add(if (p.mvps > 1) "${p.mvps}x MVP" else "MVP")
        if (p.rings > 0) add(plural(p.rings, "Super Bowl ring"))
        if (p.hallOfFame > 0) add("Pro Football Hall of Fame ${p.hallOfFame}")
    }.joinToString(" · ")

    private fun proScore(p: com.pocketcoach.engine.season.ProPlayer): Int =
        (if (p.round in 1..7) (8 - p.round) * 4 else 0) + p.proBowls * 6 + p.allPro * 10 + p.mvps * 30 + p.rings * 8 + (if (p.hallOfFame > 0) 50 else 0)

    fun pctText(p: Double) = ".%03d".format((p * 1000).toInt().coerceIn(0, 1000)).let { if (p >= 1.0) "1.000" else it }

    private fun story(c: Career, seasons: List<YbSeason>, stops: List<YbStop>, t: YbTotals): List<String> {
        if (seasons.isEmpty()) return listOf("You retired before coaching a full season.")
        val firstStop = stops.first()
        val lastStop = stops.last()
        val out = mutableListOf<String>()
        out += "It started in ${firstStop.first} as ${article(firstStop.role.longLabel)} ${firstStop.role.longLabel.lowercase()} at ${c.info(firstStop.teamId).school}." +
            if (stops.size > 1) " ${plural(t.seasons, "season")} and ${plural(t.schools, "school")} later, it ended at ${c.info(lastStop.teamId).school}." else " It ended there ${plural(t.seasons, "season")} later."
        val best = seasons.maxWith(compareBy<YbSeason>({ it.nationalChampion }, { it.playoff }, { it.wins }))
        out += "Your teams went ${t.record} (${pctText(t.pct)})" +
            (if (t.nationalTitles > 0) " and won ${plural(t.nationalTitles, "national title")}" else if (t.confTitles > 0) " and won ${plural(t.confTitles, "conference title")}" else "") +
            ". The best of them: ${best.season} ${c.info(best.teamId).school}, ${best.record}, ${best.finish.lowercase()}."
        if (t.draftPicks > 0 || t.allAmericans > 0) out += "You sent ${plural(t.draftPicks, "player")} to the NFL Draft" +
            (if (t.firstRounders > 0) " (${t.firstRounders} in the first round)" else "") + " and coached ${plural(t.allAmericans, "All-American")}."
        val last = seasons.last()
        out += if (last.farewell) "You announced ${last.season} as your last season and went out ${last.record}. The ${c.info(last.teamId).nickname} gave you a send-off you won't forget."
        else "You walked away after the ${last.season} season, ${last.record}, on your own terms."
        return out
    }

    private fun article(word: String) = if (word.first().lowercaseChar() in "aeiou") "an" else "a"

    // ---------- the yearbook as a web page ----------

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    fun encode(y: Yearbook): String = json.encodeToString(Yearbook.serializer(), y)
    fun decode(s: String): Yearbook = json.decodeFromString(Yearbook.serializer(), s)

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** A self-contained web page of the yearbook (opens in any browser, prints well). */
    fun html(y: Yearbook): String {
        val team = y.info(y.finalTeamId)
        val color = Regex("^#[0-9A-Fa-f]{6}$").find(team.primaryColor)?.value ?: "#1F2A44"
        val sb = StringBuilder()
        fun h2(t: String) = sb.append("<h2>").append(esc(t)).append("</h2>\n")
        fun row(vararg cells: String) { sb.append("<tr>"); cells.forEach { sb.append("<td>").append(esc(it)).append("</td>") }; sb.append("</tr>\n") }
        sb.append("<!DOCTYPE html>\n<html lang=\"en\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
        sb.append("<title>").append(esc("Coach's yearbook ${y.years}")).append("</title>\n<style>\n")
        sb.append("body{font-family:Georgia,serif;margin:0;background:#F5F1E8;color:#1B1B1B}header{background:$color;color:#fff;padding:28px 20px}")
        sb.append("header h1{margin:0;font-size:30px}header p{margin:6px 0 0;opacity:.9}main{max-width:820px;margin:0 auto;padding:12px 20px 40px}")
        sb.append("h2{border-bottom:3px solid $color;padding-bottom:4px;margin-top:28px;font-size:20px}table{border-collapse:collapse;width:100%;font-size:14px}")
        sb.append("td{padding:5px 6px;border-bottom:1px solid #DDD5C4;vertical-align:top}.big{display:flex;flex-wrap:wrap;gap:10px}")
        sb.append(".big div{background:#fff;border:1px solid #DDD5C4;padding:10px 14px;min-width:110px}.big b{display:block;font-size:22px}p{line-height:1.5}")
        sb.append("</style></head><body>\n<header><h1>Coach's yearbook</h1><p>")
        sb.append(esc("${y.years} · ${y.title} · ${y.totals.record}")).append("</p></header>\n<main>\n")
        y.story.forEach { sb.append("<p>").append(esc(it)).append("</p>\n") }
        h2("By the numbers")
        sb.append("<div class=\"big\">")
        listOf(
            "Record" to y.totals.record, "Win pct" to pctText(y.totals.pct), "Seasons" to "${y.totals.seasons}",
            "National titles" to "${y.totals.nationalTitles}", "Conference titles" to "${y.totals.confTitles}", "Playoffs" to "${y.totals.playoffs}",
            "Head coach" to if (y.totals.hcSeasons > 0) y.totals.hcRecord else "-", "Draft picks" to "${y.totals.draftPicks}",
            "All-Americans" to "${y.totals.allAmericans}", "Trophies" to "${y.totals.trophies}",
        ).forEach { (k, v) -> sb.append("<div><b>").append(esc(v)).append("</b>").append(esc(k)).append("</div>") }
        sb.append("</div>\n")
        h2("Season by season")
        sb.append("<table>")
        y.seasons.forEach { s -> row("${s.season}", y.info(s.teamId).school, s.role.label, s.record, if (s.rank in 1..25) "No. ${s.rank}" else "", s.finish + (if (s.awards.isNotEmpty()) " · " + s.awards.joinToString(", ") else "")) }
        sb.append("</table>\n")
        h2("Coaching stops")
        sb.append("<table>")
        y.stops.forEach { s -> row(s.years, y.info(s.teamId).school, s.role.longLabel, s.record, listOfNotNull(
            if (s.nationalTitles > 0) plural(s.nationalTitles, "national title") else null,
            if (s.confTitles > 0) plural(s.confTitles, "conference title") else null).joinToString(", ")) }
        sb.append("</table>\n")
        if (y.accolades.isNotEmpty()) { h2("Accolades"); sb.append("<table>"); y.accolades.forEach { row(it.title, it.detail) }; sb.append("</table>\n") }
        if (y.players.isNotEmpty()) {
            h2("Players you coached"); sb.append("<table>")
            y.players.forEach { p -> row(p.name, "${p.pos} · ${y.info(p.teamId).abbr}", p.years, listOf(p.honors, p.nfl).filter { it.isNotEmpty() }.joinToString(" · ")) }
            sb.append("</table>\n")
        }
        if (y.trophies.isNotEmpty()) { h2("Trophy case"); sb.append("<table>"); y.trophies.forEach { row(it.title, y.info(it.teamId).school, it.detail) }; sb.append("</table>\n") }
        if (y.rivals.isNotEmpty()) { h2("Head to head"); sb.append("<table>"); y.rivals.forEach { row("vs ${y.info(it.teamId).school}", "${it.wins}-${it.losses}") }; sb.append("</table>\n") }
        if (y.records.isNotEmpty()) { h2("Records set"); sb.append("<table>"); y.records.forEach { row(it.title, it.detail) }; sb.append("</table>\n") }
        if (y.farewellTour.isNotEmpty()) { h2("The farewell tour"); y.farewellTour.forEach { sb.append("<p>").append(esc(it)).append("</p>\n") } }
        sb.append("<p style=\"margin-top:30px;font-size:12px;color:#777\">PocketCoach CFB · ${esc(y.mode.label)} · ${esc(y.difficulty.label)}</p>\n")
        sb.append("</main></body></html>\n")
        return sb.toString()
    }
}
