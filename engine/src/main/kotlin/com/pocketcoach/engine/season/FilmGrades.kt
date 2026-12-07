package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.RosterGen
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.sim.FilmGrader
import com.pocketcoach.engine.sim.GameSim
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/** Your players' film grades from one game (player id to 0-100 grade, and to snaps played). */
@Serializable
class FilmGame(
    val week: Int,
    val opponentId: String,
    /** "W 31-17 vs Oregon". */
    val label: String,
    val grades: Map<Int, Int> = emptyMap(),
    val snaps: Map<Int, Int> = emptyMap(),
)

/** Film grades for your team this season (save version 15+). Last season's stay readable until the first game of the next. */
@Serializable
class FilmRoom(
    var season: Int = 0,
    val games: MutableList<FilmGame> = mutableListOf(),
)

/** One player's grades over the season, for the film room and the depth chart. */
data class FilmSummary(
    val playerId: Int,
    /** Snap-weighted season grade. */
    val season: Int,
    val last: Int?,
    val games: Int,
    val snaps: Int,
    /** Last two games against the rest of the season: positive is trending up. Null with fewer than three games. */
    val trend: Int?,
)

/**
 * Weekly 0-100 film grades for every player on your team, graded snap by snap from the game film
 * ([FilmGrader]): the season grade, the latest game and the trend, and what they say about the depth chart.
 */
object FilmGrades {
    /** Grades a backup must beat a starter by, over at least [MIN_GAMES] games, before the staff flag it. */
    const val GAP = 8
    const val MIN_GAMES = 2

    /** Save the user's team's grades from a finished game. */
    fun record(c: Career, sim: GameSim, game: ScheduledGame) {
        val room = c.film
        if (room.season != c.season) {
            room.games.clear()
            room.season = c.season
        }
        room.games.removeAll { it.week == game.week }
        val ours = c.roster.map { it.id }.toSet()
        val lines = sim.filmGrades().filterKeys { it in ours }
        if (lines.isEmpty()) return
        val oppId = game.opponentOf(c.userTeamId)
        val us = if (game.homeId == c.userTeamId) sim.homeScore else sim.awayScore
        val them = if (game.homeId == c.userTeamId) sim.awayScore else sim.homeScore
        val where = if (game.neutral) "vs" else if (game.homeId == c.userTeamId) "vs" else "at"
        val opp = if (oppId == Career.FCS_TEAM.id && game.fcsName.isNotEmpty()) game.fcsName else c.info(oppId).school
        room.games += FilmGame(
            game.week, oppId, "${if (us > them) "W" else "L"} $us-$them $where $opp",
            lines.mapValues { it.value.grade }, lines.mapValues { it.value.snaps },
        )
        room.games.sortBy { it.week }
    }

    /** This season's graded games, oldest first (empty before the first game of a season). */
    fun games(c: Career): List<FilmGame> = if (c.film.season == c.season) c.film.games else emptyList()

    /** The latest graded game, if any (last season's through the offseason). */
    fun lastGame(c: Career): FilmGame? = c.film.games.lastOrNull()

    /** A player's grades game by game (only games he played enough snaps in). */
    fun history(c: Career, playerId: Int): List<Pair<FilmGame, Int>> =
        c.film.games.mapNotNull { g -> g.grades[playerId]?.let { g to it } }

    fun summary(c: Career, playerId: Int): FilmSummary? {
        val h = history(c, playerId)
        if (h.isEmpty()) return null
        val snaps = h.map { (g, _) -> g.snaps[playerId] ?: 1 }
        val total = snaps.sum()
        val season = (h.indices.sumOf { h[it].second * snaps[it] }.toDouble() / total).roundToInt()
        val trend = if (h.size >= 3) {
            val recent = h.takeLast(2).map { it.second }.average()
            val before = h.dropLast(2).map { it.second }.average()
            (recent - before).roundToInt()
        } else null
        val lastGame = lastGame(c)
        return FilmSummary(playerId, season, lastGame?.grades?.get(playerId), h.size, total, trend)
    }

    /**
     * What the film says about the depth chart: a backup who has clearly outplayed a starter at his position
     * (by [GAP] or more, both graded in [MIN_GAMES]+ games), and starters in a slump. Positions you don't control
     * are left out.
     */
    fun depthNotes(c: Career): List<String> {
        val notes = mutableListOf<String>()
        for (pos in Position.entries) {
            if (!WeekPlanner.controlsPosition(c.role, pos)) continue
            val list = WeekPlanner.ordered(c, pos)
            val n = RosterGen.startersAt(pos)
            val starters = list.take(n).filter { !it.injured }
            val backups = list.drop(n).filter { !it.injured }
            val weakest = starters.mapNotNull { p -> summary(c, p.id)?.takeIf { it.games >= MIN_GAMES }?.let { p to it } }.minByOrNull { it.second.season }
            val best = backups.mapNotNull { p -> summary(c, p.id)?.takeIf { it.games >= MIN_GAMES }?.let { p to it } }.maxByOrNull { it.second.season }
            if (weakest != null && best != null && best.second.season - weakest.second.season >= GAP) {
                notes += "${pos.label}: backup ${short(best.first)} (${best.second.season}) is outgrading starter ${short(weakest.first)} (${weakest.second.season})."
            }
            for (p in starters) {
                val s = summary(c, p.id) ?: continue
                if (s.trend != null && s.trend <= -12 && (s.last ?: 100) < 55) {
                    notes += "${pos.label}: ${short(p)} is in a slump (${s.last} last game, down ${-s.trend} from earlier)."
                }
            }
        }
        return notes
    }

    /** Best and worst graded players of the latest game, for the film room's headline. */
    fun standouts(c: Career, top: Int = 3): Pair<List<Pair<Player, Int>>, List<Pair<Player, Int>>> {
        val g = lastGame(c) ?: return emptyList<Pair<Player, Int>>() to emptyList()
        val graded = g.grades.mapNotNull { (id, gr) -> c.roster.firstOrNull { it.id == id }?.let { it to gr } }
            .filter { (p, _) -> (g.snaps[p.id] ?: 0) >= 15 || p.position == Position.K || p.position == Position.P }
        return graded.sortedByDescending { it.second }.take(top) to graded.sortedBy { it.second }.take(top)
    }

    fun label(grade: Int) = FilmGrader.label(grade)

    private fun short(p: Player): String {
        val parts = p.name.split(" ")
        return if (parts.size < 2) p.name else parts.first().take(1) + ". " + parts.drop(1).joinToString(" ")
    }
}
