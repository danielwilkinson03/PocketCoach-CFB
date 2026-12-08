package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.PackRivalry
import com.pocketcoach.engine.model.Role
import kotlinx.serialization.Serializable
import kotlin.math.abs

/**
 * Rivalry trophies, all-time series records, win streaks and program history.
 *
 * Real history (series records through the 2025 season, who holds each trophy, national and conference
 * titles, bowl records, win streaks going into 2026) comes from the data pack (rivalries.json and
 * programs.json). The career keeps its own copy in [LegacyState] and adds every game it plays.
 * Player and team record books live in the awards thread's Honors; this file is only about rivalries,
 * trophies, streaks and program totals.
 */
@Serializable
class Meeting(
    val season: Int,
    val winnerId: String,
    val winnerScore: Int,
    val loserScore: Int,
    /** Home team, or "" for a neutral site. */
    val homeId: String = "",
)

@Serializable
class SeriesState(
    val a: String,
    val b: String,
    val name: String,
    val trophy: String = "",
    /** Trophy shared with other schools (Commander-in-Chief's Trophy); this pair's games count toward it. */
    val group: String = "",
    val firstYear: Int = 0,
    /** True when the record goes back to the first meeting (real data); false = counted only from the first season of this save. */
    val allTime: Boolean = true,
    var winsA: Int = 0,
    var winsB: Int = 0,
    var ties: Int = 0,
    var streakTeam: String = "",
    var streak: Int = 0,
    var longestTeam: String = "",
    var longest: Int = 0,
    var longestYears: String = "",
    var holder: String = "",
    var lastYear: Int = 0,
    var lastScore: String = "",
    var bigWinTeam: String = "",
    var bigWinMargin: Int = 0,
    var bigWinText: String = "",
    /** Meetings played in this save, newest last. */
    val meetings: MutableList<Meeting> = mutableListOf(),
) {
    fun involves(id: String) = a == id || b == id
    fun other(id: String) = if (a == id) b else a
    fun winsFor(id: String) = if (a == id) winsA else if (b == id) winsB else 0
    val meetingsTotal get() = winsA + winsB + ties
}

@Serializable
class ProgramState(
    val id: String,
    var wins: Int = 0,
    var losses: Int = 0,
    var ties: Int = 0,
    val nationalTitles: MutableList<Int> = mutableListOf(),
    val confTitles: MutableList<Int> = mutableListOf(),
    var bowlWins: Int = 0,
    var bowlLosses: Int = 0,
    var bowlTies: Int = 0,
    var cfpWins: Int = 0,
    var cfpLosses: Int = 0,
    val cfpYears: MutableList<Int> = mutableListOf(),
    var firstSeason: Int = 0,
    /** False when the data pack had no real history for this school: totals count from the first season of the save. */
    var allTime: Boolean = true,
    /** Current streak: positive = wins in a row, negative = losses in a row. */
    var streak: Int = 0,
    var homeStreak: Int = 0,
    var longestWinStreak: Int = 0,
    var longestWinYears: String = "",
    var streakStart: Int = 0,
) {
    val record get() = if (ties > 0) "$wins-$losses-$ties" else "$wins-$losses"
    val bowlRecord get() = if (bowlTies > 0) "$bowlWins-$bowlLosses-$bowlTies" else "$bowlWins-$bowlLosses"
}

@Serializable
class TrophyWin(
    val season: Int,
    val trophy: String,
    val teamId: String,
    val opponentId: String,
    val role: Role,
    val score: String,
    /** True when you took it back from the other school (false = kept it). */
    val won: Boolean,
)

@Serializable
class GroupTrophy(val id: String, val name: String, val teams: List<String>, var holder: String = "", val history: MutableList<Int> = mutableListOf())

/** Your own record as a coach against one school. */
@Serializable
class CoachVs(val teamId: String, var wins: Int = 0, var losses: Int = 0)

@Serializable
class LegacyState(
    var initialized: Boolean = false,
    @Serializable(with = com.pocketcoach.engine.save.PackedSeries::class)
    val series: MutableList<SeriesState> = mutableListOf(),
    val programs: MutableMap<String, ProgramState> = mutableMapOf(),
    val groups: MutableList<GroupTrophy> = mutableListOf(),
    /** Trophies your teams won or kept while you coached there. */
    val trophyCase: MutableList<TrophyWin> = mutableListOf(),
    val coachVs: MutableList<CoachVs> = mutableListOf(),
    /** Your own career win streak as a coach (any role), and the longest. */
    var coachStreak: Int = 0,
    var coachLongest: Int = 0,
    /** Last season whose titles were added to program history. */
    var closedSeason: Int = 0,
    /** Game keys (season-week-home-away) already counted, so a game is never counted twice. */
    val counted: MutableSet<String> = mutableSetOf(),
    /** Rivalry headlines from around the country waiting for this week's summary. */
    val pending: MutableList<String> = mutableListOf(),
)

object Rivalries {
    private val packRivalries get() = DataPackLoader.rivalries()?.rivalries.orEmpty()

    /** The game's name for a matchup ("Iron Bowl"), or "" if it isn't a named rivalry. */
    fun nameFor(a: String, b: String): String = packRivalries.firstOrNull { it.teams.toSet() == setOf(a, b) }?.name ?: ""

    fun series(c: Career, a: String, b: String): SeriesState? = state(c).series.firstOrNull { it.involves(a) && it.involves(b) && a != b }

    fun program(c: Career, id: String): ProgramState? = state(c).programs[id]

    /** Every rivalry of one school, the busiest first. */
    fun seriesFor(c: Career, id: String): List<SeriesState> =
        state(c).series.filter { it.involves(id) }.sortedWith(compareBy({ if (it.trophy.isNotEmpty()) 0 else 1 }, { -it.meetingsTotal }))

    fun coachVs(c: Career, id: String): CoachVs? = state(c).coachVs.firstOrNull { it.teamId == id }

    /** The career's legacy state, built from the data pack the first time (older saves too). */
    fun state(c: Career): LegacyState {
        val st = c.legacy
        if (!st.initialized) init(c, st)
        return st
    }

    private fun init(c: Career, st: LegacyState) {
        st.initialized = true
        val pack = DataPackLoader.rivalries()
        val known = c.teams.map { it.id }.toSet()
        val baseSeason = pack?.lastSeason ?: (c.season - 1)
        // Real history only lines up with a save that starts right after it.
        val real = c.season == baseSeason + 1
        for (r in pack?.rivalries.orEmpty()) {
            if (r.teams.size != 2 || r.teams.any { it !in known }) continue
            st.series += fromPack(r, real)
        }
        for (g in pack?.groups.orEmpty()) {
            if (g.teams.any { it !in known }) continue
            st.groups += GroupTrophy(g.id, g.name, g.teams, holder = if (real) g.holder else "")
        }
        val programs = DataPackLoader.programs()?.programs.orEmpty().associateBy { it.id }
        for (t in c.teams) {
            val p = programs[t.id]
            st.programs[t.id] = if (p != null && real) ProgramState(
                t.id, p.wins, p.losses, p.ties, p.nationalTitles.toMutableList(), p.confTitles.toMutableList(),
                p.bowlWins, p.bowlLosses, p.bowlTies, p.cfpWins, p.cfpLosses, p.cfpYears.toMutableList(), p.firstSeason,
                allTime = true, streak = p.streak, homeStreak = p.homeStreak,
                longestWinStreak = maxOf(p.streak, 0), longestWinYears = if (p.streak > 0) "${p.streakStart}-" else "", streakStart = p.streakStart,
            ) else ProgramState(t.id, firstSeason = c.season, allTime = false)
        }
        // Games this save already played (a save from before this feature, mid-season) count right away.
        for (g in c.schedule.filter { it.played }.sortedBy { it.week }) recordGame(c, g)
    }

    private fun fromPack(r: PackRivalry, real: Boolean): SeriesState {
        val (a, b) = r.teams
        return if (real && r.known) SeriesState(
            a, b, r.name, r.trophy, r.group, r.firstYear, allTime = true,
            winsA = r.winsA, winsB = r.winsB, ties = r.ties, streakTeam = r.streakTeam, streak = r.streak,
            longestTeam = r.longestTeam, longest = r.longest, longestYears = r.longestYears,
            holder = if (r.trophy.isNotEmpty() || r.group.isNotEmpty()) r.lastWinner else "",
            lastYear = r.lastYear, lastScore = r.lastScore, bigWinTeam = r.bigWinTeam, bigWinMargin = r.bigWinMargin, bigWinText = r.bigWinText,
        ) else if (real) SeriesState(
            // No real series record, but who won last (and holds the trophy) is still known.
            a, b, r.name, r.trophy, r.group, r.firstYear, allTime = false,
            streakTeam = r.streakTeam, streak = r.streak, longestTeam = r.longestTeam, longest = r.longest, longestYears = r.longestYears,
            holder = if (r.trophy.isNotEmpty() || r.group.isNotEmpty()) r.lastWinner else "",
            lastYear = r.lastYear, lastScore = r.lastScore, bigWinTeam = r.bigWinTeam, bigWinMargin = r.bigWinMargin, bigWinText = r.bigWinText,
        ) else SeriesState(a, b, r.name, r.trophy, r.group, allTime = false)
    }

    /** Add one finished game to series records, trophies, streaks and program totals. Returns headlines. */
    fun recordGame(c: Career, g: ScheduledGame): List<String> {
        val st = c.legacy
        if (!st.initialized) { init(c, st); return emptyList() }
        if (!g.played) return emptyList()
        val key = "${c.season}-${g.week}-${g.homeId}-${g.awayId}"
        if (!st.counted.add(key)) return emptyList()
        val winner = g.winnerId() ?: return emptyList()
        val loser = g.opponentOf(winner)
        val ws = maxOf(g.homeScore!!, g.awayScore!!)
        val ls = minOf(g.homeScore!!, g.awayScore!!)
        val out = mutableListOf<String>()

        // Program totals and streaks.
        val postseason = g.week >= c.firstPostseasonWeek
        val cfp = g.label.startsWith("Playoff") || g.label == "National Championship"
        val loserRun = st.programs[loser]?.streak ?: 0
        for (id in listOf(winner, loser)) {
            val p = st.programs[id] ?: continue
            val won = id == winner
            if (won) p.wins++ else p.losses++
            if (postseason && g.label.isNotEmpty()) {
                if (cfp) { if (won) p.cfpWins++ else p.cfpLosses++ }
                // Playoff games in the big bowls count as bowl games too, like the real record books.
                if (!cfp || g.neutral) { if (won) p.bowlWins++ else p.bowlLosses++ }
            }
            if (won) {
                if (p.streak <= 0) { p.streak = 0; p.streakStart = c.season }
                p.streak++
                if (p.streak > p.longestWinStreak) {
                    p.longestWinStreak = p.streak
                    p.longestWinYears = if (p.streakStart == c.season) "${c.season}" else "${p.streakStart}-${c.season}"
                }
            } else {
                p.streak = if (p.streak >= 0) -1 else p.streak - 1
            }
            if (!g.neutral && g.homeId == id) p.homeStreak = if (won) maxOf(p.homeStreak, 0) + 1 else 0
        }
        val wp = st.programs[winner]
        if (wp != null && wp.streak >= 10 && wp.streak % 5 == 0) out += "${c.info(winner).school} has won ${wp.streak} straight."
        if (loserRun >= 8) out += "${c.info(winner).school} ends ${c.info(loser).school}'s $loserRun-game winning streak."

        // Series and trophies.
        val s = st.series.firstOrNull { it.involves(winner) && it.involves(loser) }
        if (s != null) {
            val oldHolder = s.holder
            val snapped = if (s.streakTeam == loser) s.streak else 0
            if (winner == s.a) s.winsA++ else s.winsB++
            if (s.streakTeam == winner) s.streak++ else { s.streakTeam = winner; s.streak = 1 }
            s.meetings += Meeting(c.season, winner, ws, ls, if (g.neutral) "" else g.homeId)
            if (s.meetings.size > 40) s.meetings.removeAt(0)
            if (s.streak > s.longest) {
                // Teams can meet twice in a season (a title-game or bowl rematch), so the streak's first year comes from
                // the meetings, not from counting back one season per win.
                val start = if (s.meetings.size >= s.streak) s.meetings[s.meetings.size - s.streak].season
                    else c.season - s.streak + 1
                s.longest = s.streak; s.longestTeam = winner
                s.longestYears = if (start == c.season) "${c.season}" else "$start-${c.season}"
            }
            s.lastYear = c.season
            s.lastScore = "${c.info(winner).school} $ws, ${c.info(loser).school} $ls"
            if (ws - ls > s.bigWinMargin) { s.bigWinMargin = ws - ls; s.bigWinTeam = winner; s.bigWinText = "${c.info(winner).school}, $ws-$ls (${c.season})" }
            // A trophy goes only with the rivalry game itself: a rematch in a title game, bowl or playoff counts in the
            // series record but leaves the trophy where it is.
            val trophyGame = s.trophy.isNotEmpty() && g.label.isEmpty()
            if (trophyGame) s.holder = winner
            val user = c.userTeamId
            if (trophyGame) {
                val changed = oldHolder.isNotEmpty() && oldHolder != winner
                if (winner == user) {
                    st.trophyCase += TrophyWin(c.season, s.trophy, user, loser, c.role, "$ws-$ls", won = changed || oldHolder.isEmpty())
                    out += if (changed) "You took back the ${s.trophy} from ${c.info(loser).school}!" else "The ${s.trophy} stays home: ${c.info(user).school} beat ${c.info(loser).school}."
                } else if (loser == user) {
                    out += if (oldHolder == user) "${c.info(winner).school} took the ${s.trophy} from you." else "${c.info(winner).school} keeps the ${s.trophy}."
                } else if (changed && isNotable(c, winner, loser)) {
                    out += "${c.info(winner).school} reclaims the ${s.trophy} from ${c.info(loser).school}."
                }
            }
            if (snapped >= 5) out += "${c.info(winner).school} snaps a $snapped-game losing streak to ${c.info(loser).school} in the ${s.name}."
            else if (s.streak >= 5 && (winner == c.userTeamId || loser == c.userTeamId || isNotable(c, winner, loser))) {
                out += "${c.info(winner).school} has now won ${s.streak} straight in the ${s.name}."
            }
            if (s.group.isNotEmpty()) settleGroup(c, s.group)?.let { out += it }
        }

        // Your own coaching record.
        val user = c.userTeamId
        if (g.involves(user)) {
            val opp = g.opponentOf(user)
            val cv = st.coachVs.firstOrNull { it.teamId == opp } ?: CoachVs(opp).also { st.coachVs += it }
            if (winner == user) {
                cv.wins++
                st.coachStreak = maxOf(st.coachStreak, 0) + 1
                st.coachLongest = maxOf(st.coachLongest, st.coachStreak)
            } else {
                cv.losses++
                st.coachStreak = minOf(st.coachStreak, 0) - 1
            }
        }
        return out
    }

    private fun isNotable(c: Career, a: String, b: String) = (c.ts(a)?.rank ?: 0) in 1..25 || (c.ts(b)?.rank ?: 0) in 1..25 ||
        c.info(a).conference == c.userTeam.conference || c.info(b).conference == c.userTeam.conference

    /** A shared trophy is decided once all its games this season are played: most wins takes it, a split keeps it with the holder. */
    private fun settleGroup(c: Career, id: String): String? {
        val st = c.legacy
        val grp = st.groups.firstOrNull { it.id == id } ?: return null
        if (c.season in grp.history) return null
        val games = c.schedule.filter { g -> g.homeId in grp.teams && g.awayId in grp.teams && g.homeId != g.awayId && g.label.isEmpty() }
        val pairs = grp.teams.size * (grp.teams.size - 1) / 2
        if (games.size < pairs || games.any { !it.played }) return null
        grp.history += c.season
        val wins = grp.teams.associateWith { t -> games.count { it.winnerId() == t } }
        val best = wins.values.max()
        val leaders = wins.filterValues { it == best }.keys
        val old = grp.holder
        val newHolder = if (leaders.size == 1) leaders.first() else old
        grp.holder = newHolder
        if (newHolder.isEmpty()) return null
        if (newHolder == c.userTeamId) {
            st.trophyCase += TrophyWin(c.season, grp.name, newHolder, "", c.role, "${wins[newHolder]}-${grp.teams.size - 1 - (wins[newHolder] ?: 0)}", won = old != newHolder)
            return if (old != newHolder) "You won the ${grp.name}!" else "You keep the ${grp.name}."
        }
        return if (old != newHolder) "${c.info(newHolder).school} wins the ${grp.name}." else "${c.info(newHolder).school} keeps the ${grp.name}."
    }

    /** End of a season: national and conference titles and playoff trips go into program history. */
    fun closeSeason(c: Career) {
        val st = state(c)
        if (st.closedSeason >= c.season) return
        st.closedSeason = c.season
        // Only this season's games could still be offered twice; older keys just grow the save.
        st.counted.removeAll { !it.startsWith("${c.season}-") }
        for (t in c.teams) {
            val p = st.programs[t.id] ?: continue
            if (t.confChampion && c.season !in p.confTitles) p.confTitles += c.season
            if (t.id in c.playoffSeeds && c.season !in p.cfpYears) p.cfpYears += c.season
        }
        c.champion?.let { ch -> st.programs[ch]?.let { if (c.season !in it.nationalTitles) it.nationalTitles += c.season } }
    }

    /** One line for the opponent card and pregame: series record, streak and who holds the trophy. */
    fun matchupLine(c: Career, us: String, them: String): String? {
        val s = series(c, us, them)
        if (s != null) {
            val mine = s.winsFor(us)
            val theirs = s.winsFor(them)
            val tie = if (s.ties > 0) "-${s.ties}" else ""
            val lead = when {
                mine > theirs -> "${c.info(us).school} leads $mine-$theirs$tie"
                theirs > mine -> "${c.info(them).school} leads $theirs-$mine$tie"
                s.meetingsTotal == 0 && s.lastYear > 0 -> "Last met ${s.lastYear}"
                s.meetingsTotal == 0 -> "First meeting"
                else -> "Series tied $mine-$theirs$tie"
            }
            val since = if (!s.allTime && s.meetings.isNotEmpty()) " (since ${s.meetings.first().season})" else ""
            val streak = if (s.streak >= 2 && s.streakTeam.isNotEmpty()) ", ${c.info(s.streakTeam).school} has won ${s.streak} straight" else ""
            return "$lead$since$streak"
        }
        val cv = coachVs(c, them) ?: return null
        return "Your record vs ${c.info(them).school}: ${cv.wins}-${cv.losses}"
    }

    fun trophyHolderLine(c: Career, us: String, them: String): String? {
        val s = series(c, us, them) ?: return null
        if (s.trophy.isEmpty()) return null
        return when (s.holder) {
            us -> "You hold the ${s.trophy}"
            them -> "${c.info(them).school} holds the ${s.trophy}"
            else -> "Playing for the ${s.trophy}"
        }
    }

    fun streakText(streak: Int): String = when {
        streak > 0 -> "Won $streak"
        streak < 0 -> "Lost ${abs(streak)}"
        else -> "-"
    }
}
