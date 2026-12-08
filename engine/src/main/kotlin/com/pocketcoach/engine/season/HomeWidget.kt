package com.pocketcoach.engine.season

import com.pocketcoach.engine.exhibition.ExhibitionSave
import com.pocketcoach.engine.exhibition.Historic
import com.pocketcoach.engine.model.TeamTheme
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What the Android home screen widget can show. The player picks which lines appear (Settings for that widget);
 * [DEFAULTS] is the starting set. Career lines come from one save slot, the Historic Moment lines from the
 * standalone-games file. Text only, so the widget needs no game logic of its own.
 */
enum class WidgetStat(val label: String, val blurb: String, val career: Boolean = true, val short: String = label) {
    RECORD("Season record", "This season's record and poll ranking"),
    NEXT_GAME("Next game", "Who you play next, where and when"),
    LAST_GAME("Last result", "The score of your last game"),
    CONFERENCE("Conference", "Conference record and place in the standings"),
    CAREER("Career record", "Your wins and losses over every season"),
    TROPHIES("Trophy case", "National titles, conference titles and rivalry trophies won"),
    HOT_SEAT("Job security", "How safe your job is right now"),
    STAR("Top player", "Your best healthy player"),
    RECRUITING("Recruiting class", "How many recruits have committed to you", short = "Recruits"),
    DAILY("Daily Moment", "Today's Historic Moment and whether you've played it", career = false),
    STREAK("Daily streak", "Days in a row you've won the Daily Moment, and your best", career = false),
    MOMENTS("Moments won", "How many Historic Moments you've won", career = false),
    SCENARIOS("Scenarios beaten", "How many late-game scenario challenges you've beaten", career = false, short = "Scenarios"),
    ;

    companion object {
        val DEFAULTS = listOf(RECORD, NEXT_GAME, DAILY, STREAK)
        /** Lines that fit on the widget at its usual size. */
        const val MAX_LINES = 5

        /** Saved choice ("RECORD,NEXT_GAME") back to stats; unknown names (from a newer app) are skipped. */
        fun parse(text: String?): List<WidgetStat> =
            text?.split(',')?.mapNotNull { n -> entries.firstOrNull { it.name == n.trim() } }?.distinct()?.take(MAX_LINES)
                ?: DEFAULTS
    }
}

@Serializable
data class WidgetLine(val label: String, val value: String, val hint: String = "")

/** A career save as the widget sees it: written next to each slot, so the widget never loads the whole career. */
@Serializable
data class WidgetCareer(
    val school: String,
    val nickname: String,
    val role: String,
    val season: Int,
    /** Header colors in the school's look (see [TeamTheme]). */
    val bar: Int,
    val accent: Int,
    val lines: Map<String, WidgetLine>,
)

object HomeWidget {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(w: WidgetCareer): String = json.encodeToString(WidgetCareer.serializer(), w)
    fun decode(text: String): WidgetCareer? = runCatching { json.decodeFromString(WidgetCareer.serializer(), text) }.getOrNull()

    fun hotSeatLabel(h: Int) = when { h >= 70 -> "Hot seat"; h >= 45 -> "Warm"; else -> "Safe" }

    /** Every career line, worked out now (cheap: no simulation). */
    fun career(c: Career): WidgetCareer {
        val theme = TeamTheme.of(c.userTeam)
        val id = c.userTeamId
        val us = c.userSeason
        val lines = mutableMapOf<String, WidgetLine>()
        fun put(s: WidgetStat, value: String, hint: String = "") { lines[s.name] = WidgetLine(s.short, value, hint) }

        val rank = us.rank.takeIf { it in 1..25 }?.let { " · No. $it" } ?: ""
        put(WidgetStat.RECORD, "${us.record}$rank")

        val next = when {
            c.fired -> null
            c.liveGame != null -> c.schedule.firstOrNull { it.week == c.liveGame!!.week && it.involves(id) && !it.played }
            else -> c.schedule.filter { it.involves(id) && !it.played && it.week >= c.week }.minByOrNull { it.week }
        }
        when {
            next != null -> {
                val opp = c.info(next.opponentOf(id))
                val oppRank = c.ts(opp.id)?.rank?.takeIf { it in 1..25 }?.let { "No. $it " } ?: ""
                val where = if (next.neutral || next.homeId == id) "vs" else "at"
                val live = if (c.liveGame != null) "In progress · " else ""
                val hint = listOfNotNull(next.rivalry.ifBlank { null } ?: next.label.ifBlank { null }, prettyDate(next.date)).joinToString(" · ")
                put(WidgetStat.NEXT_GAME, "$live$where $oppRank${opp.school}", hint)
            }
            c.offseasonStep != OffseasonStep.NONE -> put(WidgetStat.NEXT_GAME, "Offseason", c.offseasonStep.label)
            c.phase == SeasonPhase.POSTSEASON || c.phase == SeasonPhase.CONF_CHAMP -> put(WidgetStat.NEXT_GAME, "Season over", "")
            c.phase == SeasonPhase.REVIEW -> put(WidgetStat.NEXT_GAME, "Season complete", "Season review")
            else -> put(WidgetStat.NEXT_GAME, "Open week", "")
        }

        val last = c.schedule.filter { it.involves(id) && it.played }.maxByOrNull { it.week }
        if (last != null) {
            val mine = if (last.homeId == id) last.homeScore!! else last.awayScore!!
            val theirs = if (last.homeId == id) last.awayScore!! else last.homeScore!!
            val where = if (last.neutral || last.homeId == id) "vs" else "at"
            put(WidgetStat.LAST_GAME, "${if (mine > theirs) "W" else "L"} $mine-$theirs $where ${c.info(last.opponentOf(id)).school}")
        } else put(WidgetStat.LAST_GAME, "No games yet")

        val conf = c.userTeam.conference
        val place = runCatching { SeasonEngine.standings(c, conf).indexOfFirst { it.id == id } }.getOrDefault(-1)
        put(WidgetStat.CONFERENCE, "${us.confWins}-${us.confLosses}" + if (place >= 0) " · ${ordinal(place + 1)}" else "", conf)

        val finished = c.history
        val seasonDone = finished.any { it.season == c.season }
        val w = finished.sumOf { it.wins } + if (seasonDone) 0 else us.wins
        val l = finished.sumOf { it.losses } + if (seasonDone) 0 else us.losses
        val seasons = finished.map { it.season }.toSet().size + if (seasonDone) 0 else 1
        put(WidgetStat.CAREER, "$w-$l", "$seasons season${if (seasons == 1) "" else "s"}")

        val natl = finished.count { it.finish == "National champion" }
        // A season's finish line names only its best result, so league titles come from the program's title list.
        val confTitles = finished.count { r ->
            r.finish == "Conference champion" || c.legacy.programs[r.teamId]?.confTitles?.contains(r.season) == true
        } + if (!seasonDone && us.confChampion) 1 else 0
        val rivalry = c.legacy.trophyCase.size
        put(
            WidgetStat.TROPHIES,
            listOf(natl to "natl", confTitles to "conf", rivalry to "rivalry").filter { it.first > 0 }.joinToString(" · ") { "${it.first} ${it.second}" }
                .ifBlank { "Empty so far" },
        )

        put(WidgetStat.HOT_SEAT, hotSeatLabel(c.hotSeat), if (c.fired) "Fired" else "")

        val star = c.roster.filter { !it.injured }.maxByOrNull { it.overall }
        if (star != null) put(WidgetStat.STAR, "${star.position.name} ${star.shortName}", "${star.overall} OVR")
        else put(WidgetStat.STAR, "–")

        val st = c.recruiting
        if (st != null) {
            val mine = st.prospects.filter { it.committedTo == id && !it.transfer }
            val stars = if (mine.isEmpty()) "" else "%.1f★ avg".format(mine.map { it.stars }.average())
            put(WidgetStat.RECRUITING, "${mine.size} commit${if (mine.size == 1) "" else "s"}", stars)
        } else put(WidgetStat.RECRUITING, "Opens soon")

        return WidgetCareer(c.userTeam.school, c.userTeam.nickname, c.role.label, c.season, theme.bar, theme.accent, lines)
    }

    /** Historic Moment lines for [epochDay] (days since 1970, the phone's local date). */
    fun standalone(save: ExhibitionSave, epochDay: Long, moments: List<com.pocketcoach.engine.exhibition.HistoricGame> = Historic.games): Map<String, WidgetLine> {
        val lines = mutableMapOf<String, WidgetLine>()
        fun put(s: WidgetStat, value: String, hint: String = "") { lines[s.name] = WidgetLine(s.short, value, hint) }
        val today = if (moments.isEmpty()) null else moments[Math.floorMod(epochDay * 7 + 3, moments.size.toLong()).toInt()]
        val status = when {
            save.dailyLastDay == epochDay && save.dailyLastWon -> "Won today"
            save.dailyLastDay == epochDay -> "Lost today"
            else -> "Not played yet"
        }
        put(WidgetStat.DAILY, today?.title ?: "None today", status)
        // A streak only stands while it can still grow: won yesterday or today.
        val alive = save.dailyLastWon && save.dailyLastDay >= epochDay - 1
        val streak = if (alive) save.dailyStreak else 0
        put(WidgetStat.STREAK, "$streak day${if (streak == 1) "" else "s"}", "Best ${save.dailyBestStreak}")
        val won = save.historicWins.count { it.value > 0 }
        put(WidgetStat.MOMENTS, "$won of ${moments.size}")
        val beat = save.scenarioWins.count { it.value > 0 }
        put(WidgetStat.SCENARIOS, "$beat of ${com.pocketcoach.engine.exhibition.Exhibition.scenarios.size}")
        return lines
    }

    private fun ordinal(n: Int) = "$n" + if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }

    private fun prettyDate(iso: String): String? = runCatching {
        val d = java.time.LocalDate.parse(iso.take(10))
        "${d.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.US)} ${d.month.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.US)} ${d.dayOfMonth}"
    }.getOrNull()
}
