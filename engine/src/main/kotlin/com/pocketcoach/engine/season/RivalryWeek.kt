package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.DataPackLoader
import kotlinx.serialization.Serializable
import kotlin.random.Random

/** How you run the week before a rivalry game. Picked on the week card; locked at kickoff. */
@Serializable
enum class HateWeekApproach(val label: String, val blurb: String) {
    EMBRACE(
        "Embrace the hate",
        "Rivalry film all week, the series history on the wall. Your team plays with extra fire. Win: a bigger lift. Lose: the fans take it harder.",
    ),
    BUSINESS(
        "Business as usual",
        "Treat it like any other week. No edge on Saturday, but a loss stings less with fans and boosters.",
    ),
    LEGENDS(
        "Bring back the legends",
        "Former players who won this game talk to the team. Chemistry up now, and recruits on your board notice.",
    ),
}

/** Your hate-week pick for one game (save version 17+). */
@Serializable
class RivalryWeekState(
    /** season * 100 + week of the game the pick is for (-1 = none). */
    var gameKey: Int = -1,
    var approach: HateWeekApproach? = null,
)

/** The next rivalry game on your schedule and how far away it is. */
class RivalryCountdown(
    val game: ScheduledGame,
    val opponentId: String,
    /** Weeks from now (0 = this week). */
    val weeks: Int,
    /** Days to kickoff, counting from the Sunday that starts this week. */
    val days: Int,
) {
    val thisWeek get() = weeks == 0
}

/** Everything the rivalry-week screen shows. */
class RivalryBuildup(
    val countdown: RivalryCountdown,
    val name: String,
    val trophy: String,
    /** "You hold the Iron Bowl trophy" style line, or null. */
    val holderLine: String?,
    /** All-time series line, from your side. */
    val seriesLine: String?,
    val facts: List<Pair<String, String>>,
    /** Past meetings, newest first. */
    val meetings: List<Meeting>,
    /** Hate-week storylines: the talk around both programs this week. */
    val storylines: List<String>,
)

/**
 * Rivalry week buildup: a countdown to your next rivalry game all season, then in the week of the game the
 * series history (with the last real meetings from the data pack), hate-week storylines in the news, the
 * preview show and the press conference, and your hate-week approach, which has real effects.
 */
object RivalryWeek {
    /** Rivalry weeks only count regular-season rivalry games (a title-game or bowl rematch is not "the game"). */
    fun next(c: Career): RivalryCountdown? {
        if (c.phase == SeasonPhase.REVIEW || c.phase == SeasonPhase.OFFSEASON) return null
        val g = c.schedule.filter { it.involves(c.userTeamId) && !it.played && it.week >= c.week && it.label.isEmpty() && it.rivalry.isNotBlank() }
            .minByOrNull { it.week } ?: return null
        val weeks = g.week - c.week
        return RivalryCountdown(g, g.opponentOf(c.userTeamId), weeks, daysUntil(c, g, weeks))
    }

    /** This week's game, if it is a rivalry game. */
    fun thisWeek(c: Career): RivalryCountdown? = next(c)?.takeIf { it.thisWeek }

    private fun daysUntil(c: Career, g: ScheduledGame, weeks: Int): Int {
        val fallback = weeks * 7 + 6
        val target = runCatching { java.time.LocalDate.parse(g.date.take(10)) }.getOrNull() ?: return fallback
        // The Saturday of the current week, from any game played this week that has a date.
        val nowSat = c.schedule.firstOrNull { it.week == c.week && it.date.isNotBlank() }
            ?.let { runCatching { java.time.LocalDate.parse(it.date.take(10)) }.getOrNull() } ?: return fallback
        val sunday = nowSat.minusDays(((nowSat.dayOfWeek.value % 7)).toLong())
        val d = java.time.temporal.ChronoUnit.DAYS.between(sunday, target).toInt()
        return if (d in 0..400) d else fallback
    }

    /** "6 days to the Iron Bowl", "This Saturday", for the countdown. */
    fun countdownText(cd: RivalryCountdown): String = when {
        cd.days <= 0 -> "Game day"
        cd.days == 1 -> "1 day"
        else -> "${cd.days} days"
    }

    // ---------- past meetings ----------

    /** First season of this save (older seasons are in the history list). */
    private fun firstSeason(c: Career): Int = minOf(c.season, c.history.minOfOrNull { it.season } ?: c.season)

    /** Past meetings of two schools, newest first: the real ones before this save (when it started right after them), then the save's own. */
    fun pastMeetings(c: Career, a: String, b: String): List<Meeting> {
        val s = Rivalries.series(c, a, b)
        val own = s?.meetings.orEmpty()
        val pack = DataPackLoader.rivalries()
        val real = pack != null && firstSeason(c) == pack.lastSeason + 1
        val pr = if (real) pack!!.rivalries.firstOrNull { it.teams.toSet() == setOf(a, b) } else null
        val packed = pr?.recent.orEmpty().filter { m -> m.season < firstSeason(c) && m.scoreA != m.scoreB }.map { m ->
            val (ta, tb) = pr!!.teams
            val aWon = m.scoreA > m.scoreB
            Meeting(m.season, if (aWon) ta else tb, maxOf(m.scoreA, m.scoreB), minOf(m.scoreA, m.scoreB), m.home)
        }
        return (packed + own).sortedBy { it.season }.reversed()
    }

    // ---------- the buildup ----------

    fun buildup(c: Career, cd: RivalryCountdown): RivalryBuildup? {
        val us = c.userTeamId
        val them = cd.opponentId
        val s = Rivalries.series(c, us, them)
        val meetings = pastMeetings(c, us, them)
        val facts = mutableListOf<Pair<String, String>>()
        if (s != null) {
            if (s.firstYear > 0) facts += "First meeting" to "${s.firstYear}"
            if (s.meetingsTotal > 0) facts += (if (s.allTime) "Meetings" else "Meetings (this save)") to "${s.meetingsTotal}"
            if (s.streak >= 1 && s.streakTeam.isNotEmpty()) facts += "Current streak" to "${c.info(s.streakTeam).school}, ${s.streak}"
            if (s.longest >= 2 && s.longestTeam.isNotEmpty()) facts += "Longest streak" to "${c.info(s.longestTeam).school}, ${s.longest}" + (if (s.longestYears.isNotBlank()) " (${s.longestYears})" else "")
            if (s.bigWinText.isNotBlank()) facts += "Biggest win" to s.bigWinText
        }
        if (meetings.size >= 3) {
            val last10 = meetings.take(10)
            val w = last10.count { it.winnerId == us }
            facts += "Last ${last10.size} meetings" to "${c.userTeam.school} $w-${last10.size - w}"
        }
        Rivalries.coachVs(c, them)?.takeIf { it.wins + it.losses > 0 }?.let { facts += "Your record as a coach" to "${it.wins}-${it.losses}" }
        return RivalryBuildup(
            cd, cd.game.rivalry, s?.trophy.orEmpty(), Rivalries.trophyHolderLine(c, us, them), Rivalries.matchupLine(c, us, them),
            facts, meetings, storylines(c, cd, s, meetings),
        )
    }

    fun buildup(c: Career): RivalryBuildup? = next(c)?.let { buildup(c, it) }

    /** One result as text, from your side: "W 27-20 at Auburn". */
    fun meetingText(c: Career, m: Meeting, us: String, them: String): String {
        val opp = c.info(them).school
        val where = when (m.homeId) { "" -> "vs $opp (neutral)"; us -> "vs $opp"; else -> "at $opp" }
        return "${if (m.winnerId == us) "W" else "L"} ${m.winnerScore}-${m.loserScore} $where"
    }

    /** Hate-week talk: built from the real series, the standings and both rosters. Stable for the week. */
    fun storylines(c: Career, cd: RivalryCountdown, s: SeriesState?, meetings: List<Meeting>): List<String> {
        val us = c.userTeamId
        val them = cd.opponentId
        val me = c.userTeam.school
        val opp = c.info(them).school
        val rng = Random(c.worldSeed + c.season * 977L + cd.game.week * 13L)
        val out = mutableListOf<String>()
        // The streak.
        if (s != null && s.streak >= 2 && s.streakTeam.isNotEmpty()) {
            out += if (s.streakTeam == us) "$me has won ${s.streak} straight in the ${cd.game.rivalry}. $opp's players say they have had this date circled since last year."
            else "$opp has won ${s.streak} straight in the ${cd.game.rivalry}. $me fans are out of patience, and so are the boosters."
        }
        // Last year's game.
        meetings.firstOrNull()?.let { m ->
            val wonLast = m.winnerId == us
            val close = m.winnerScore - m.loserScore <= 7
            out += when {
                wonLast && close -> "Last time (${m.season}) $me won ${m.winnerScore}-${m.loserScore}. $opp has spent a year replaying the final minutes."
                wonLast -> "Last time (${m.season}) $me won ${m.winnerScore}-${m.loserScore}. That score has been on a whiteboard in $opp's weight room ever since."
                close -> "Last time (${m.season}) $opp won ${m.winnerScore}-${m.loserScore}. Your seniors still talk about the one play that got away."
                else -> "Last time (${m.season}) $opp won ${m.winnerScore}-${m.loserScore}. Your players have heard about it for a year."
            }
        }
        // The trophy.
        if (s != null && s.trophy.isNotEmpty()) {
            out += when (s.holder) {
                us -> "The ${s.trophy} sits in your building. Your players walked past it every day this week."
                them -> "The ${s.trophy} is in $opp's trophy case. Your staff put an empty pedestal in the team room."
                else -> "The ${s.trophy} is on the line Saturday."
            }
        }
        // What's at stake.
        val ut = c.ts(us)
        val tt = c.ts(them)
        if (ut != null && tt != null) {
            val ur = ut.rank in 1..25
            val tr = tt.rank in 1..25
            when {
                ur && tr -> out += "Both teams are ranked (No. ${ut.rank} and No. ${tt.rank}). A playoff spot could ride on this one."
                tr && !ur -> out += "No. ${tt.rank} $opp comes in as the favorite. Nothing would make your season like ruining theirs."
                ur && !tr -> out += "$opp is unranked at ${tt.record}, but in a rivalry week, the records go out the window."
            }
            if (cd.game.conference && ut.confWins + ut.confLosses >= 3 && ut.confLosses <= 1 && tt.confLosses <= 1) out += "Both teams are still in the conference race. The loser is probably out of it."
            if (ut.wins == 5 && c.regularWeeks - c.week <= 2) out += "A win makes $me bowl eligible."
        }
        // Your players who grew up in the rival's state.
        val state = c.info(them).state
        if (state.isNotBlank() && state != c.userTeam.state) {
            val n = c.roster.count { it.homeState == state }
            if (n >= 3) out += "$n of your players grew up in $state. More than one says $opp never offered him."
        }
        // The talk around campus.
        val flavor = listOf(
            "An anonymous $opp player told the student paper: \"We don't even think about them.\" Your locker room printed it out.",
            "Fans painted the campus rock overnight. By morning, someone from the other side had painted over it.",
            "Tickets for the game are going for three times face value. Both fan bases have been counting down since the schedule came out.",
            "Former players from both schools have been trading jabs online all week.",
            "Your players wore the scout team's ${opp} jerseys in practice and the hitting got a little extra.",
            "Local radio has taken nothing but rivalry calls since Sunday.",
        )
        out += flavor.shuffled(rng).take(if (out.size >= 4) 1 else 2)
        return out.take(5)
    }

    // ---------- your hate-week approach ----------

    private fun key(c: Career) = c.season * 100 + c.week

    /** Your pick for this week's rivalry game, if you made one. */
    fun approach(c: Career): HateWeekApproach? = c.rivalryWeek.takeIf { it.gameKey == key(c) }?.approach

    /** Picking is open in rivalry week until kickoff. */
    fun canChoose(c: Career): Boolean = thisWeek(c) != null && c.liveGame?.let { it.season == c.season && it.week == c.week } != true

    fun choose(c: Career, a: HateWeekApproach): Boolean {
        if (!canChoose(c) || approach(c) != null) return false
        c.rivalryWeek.gameKey = key(c)
        c.rivalryWeek.approach = a
        when (a) {
            HateWeekApproach.LEGENDS -> {
                c.chemistry = (c.chemistry + 4).coerceIn(0, 100)
                Media.boostRecruits(c, 10, 0)
            }
            HateWeekApproach.EMBRACE, HateWeekApproach.BUSINESS -> Unit
        }
        val g = thisWeek(c)?.game
        News.yourTeam(c, "Hate week: ${a.label.lowercase()}", "${c.userTeam.school}'s ${c.role.longLabel.lowercase()} on the ${g?.rivalry ?: "rivalry"}: ${quote(a)}")
        return true
    }

    private fun quote(a: HateWeekApproach) = when (a) {
        HateWeekApproach.EMBRACE -> "\"This is the one they remember. We're not hiding from that.\""
        HateWeekApproach.BUSINESS -> "\"It's the next game on the schedule. We'll prepare like every other week.\""
        HateWeekApproach.LEGENDS -> "\"Some of the men who won this game came back to talk to our team. That's what this rivalry means.\""
    }

    /** Extra fire for your team on Saturday (added to the team's game-day chemistry). */
    fun gameFire(c: Career): Int = if (approach(c) == HateWeekApproach.EMBRACE) 1 else 0

    /** Change to the usual rivalry-result hot seat and chemistry swing (applied after the game). */
    fun resultSwing(c: Career, won: Boolean): Pair<Int, Int> = when (approach(c)) {
        HateWeekApproach.EMBRACE -> if (won) -2 to 2 else 3 to -2
        HateWeekApproach.BUSINESS -> if (won) 0 to 0 else -2 to 1
        else -> 0 to 0
    }

    // ---------- news ----------

    /** Start of a week: the hate-week story for your rivalry game, and a countdown story two weeks out. */
    fun weekStart(c: Career) {
        val cd = next(c) ?: return
        if (cd.weeks > 1) return
        val key = "rivalryweek:${c.season}:${cd.game.week}:${cd.weeks}"
        if (!c.desk.written.add(key)) return
        val b = buildup(c, cd) ?: return
        val opp = c.info(cd.opponentId).school
        if (cd.thisWeek) {
            val body = buildString {
                append("${countdownText(cd)} to the ${b.name}. ")
                b.seriesLine?.let { append("$it. ") }
                b.holderLine?.let { append("$it. ") }
                b.meetings.take(3).takeIf { it.isNotEmpty() }?.let { ms ->
                    append("Recent meetings: ")
                    append(ms.joinToString("; ") { "${it.season}: ${c.info(it.winnerId).school} ${it.winnerScore}-${it.loserScore}" })
                    append(". ")
                }
                append(b.storylines.joinToString(" "))
            }
            News.hateWeek(c, cd.game, "It's hate week: ${b.name} against $opp", body)
        } else {
            News.hateWeek(c, cd.game, "Next week: the ${b.name}", "The ${b.name} against $opp is ${countdownText(cd)} away. ${b.seriesLine?.let { "$it." } ?: ""}".trim())
        }
    }
}
