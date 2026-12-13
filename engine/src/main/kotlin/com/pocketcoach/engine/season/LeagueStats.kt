package com.pocketcoach.engine.season

/** A column of the league team stats table. [perGame] columns are shown and sorted as a per-game average. */
enum class TeamColumn(val label: String, val short: String, val perGame: Boolean, val higherIsBetter: Boolean) {
    WIN_PCT("Record", "W-L", false, true),
    POINTS("Points per game", "Pts/g", true, true),
    POINTS_ALLOWED("Points allowed per game", "Opp pts/g", true, false),
    YARDS("Yards per game", "Yds/g", true, true),
    YARDS_ALLOWED("Yards allowed per game", "Opp yds/g", true, false),
    PASS_YARDS("Passing yards per game", "Pass/g", true, true),
    RUSH_YARDS("Rushing yards per game", "Rush/g", true, true),
    SACKS("Sacks", "Sacks", false, true),
    TURNOVERS("Interception margin", "INT +/-", false, true),
}

/** One FBS team's season in the league stats table. */
class TeamStatLine(val teamId: String, val conference: String, val ts: TeamSeason, val totals: TeamTotals?) {
    val games get() = ts.wins + ts.losses

    /** The raw number a column sorts by. */
    fun value(col: TeamColumn): Double {
        val g = games.coerceAtLeast(1).toDouble()
        val t = totals
        return when (col) {
            TeamColumn.WIN_PCT -> if (games == 0) 0.0 else ts.wins / g + ts.wins * 1e-4
            TeamColumn.POINTS -> ts.pointsFor / g
            TeamColumn.POINTS_ALLOWED -> ts.pointsAgainst / g
            TeamColumn.YARDS -> (t?.yards ?: 0) / (t?.games ?: 1).coerceAtLeast(1).toDouble()
            TeamColumn.YARDS_ALLOWED -> (t?.oppYards ?: 0) / (t?.games ?: 1).coerceAtLeast(1).toDouble()
            TeamColumn.PASS_YARDS -> (t?.passYds ?: 0) / (t?.games ?: 1).coerceAtLeast(1).toDouble()
            TeamColumn.RUSH_YARDS -> (t?.rushYds ?: 0) / (t?.games ?: 1).coerceAtLeast(1).toDouble()
            TeamColumn.SACKS -> (t?.sacks ?: 0).toDouble()
            TeamColumn.TURNOVERS -> ((t?.takeaways ?: 0) - (t?.intsThrown ?: 0)).toDouble()
        }
    }

    /** How a column reads in the table: "9-3", "34.5", "+6". */
    fun shown(col: TeamColumn): String = when (col) {
        TeamColumn.WIN_PCT -> ts.record
        TeamColumn.SACKS -> "${totals?.sacks ?: 0}"
        TeamColumn.TURNOVERS -> value(col).toInt().let { if (it > 0) "+$it" else "$it" }
        else -> "%.1f".format(value(col))
    }
}

/**
 * League-wide stats for the Stats tab of Awards & history: player leaders and the team table for all of FBS or one
 * conference. Read-only: built from [NationalStats.table], never changes the career.
 */
object LeagueStats {
    /** Conferences with FBS teams, the user's first, then A to Z. Independents are listed last. */
    fun conferences(c: Career): List<String> {
        val all = c.teams.map { c.info(it.id).conference }.filter { it.isNotBlank() }.distinct()
        val mine = c.userTeam.conference
        val rest = all.filter { it != mine }.sortedWith(compareBy({ it == "Independent" }, { it }))
        return listOfNotNull(mine.takeIf { it in all }) + rest
    }

    private fun inScope(c: Career, teamId: String, conference: String?) = conference == null || c.info(teamId).conference == conference

    /** The top [n] players in a category, nationally ([conference] null) or in one conference. */
    fun playerLeaders(c: Career, stat: Stat, conference: String?, n: Int = 25, table: SeasonTable = NationalStats.table(c)): List<StatRow> =
        table.rows.values.filter { it[stat] > 0 && c.ts(it.teamId) != null && inScope(c, it.teamId, conference) }
            .sortedWith(compareByDescending<StatRow> { it[stat] }.thenBy { it.games }.thenBy { it.name })
            .take(n)

    /** Every team in scope, best first by [col]. */
    fun teams(c: Career, col: TeamColumn, conference: String?, table: SeasonTable = NationalStats.table(c)): List<TeamStatLine> {
        val lines = c.teams.filter { inScope(c, it.id, conference) }
            .map { TeamStatLine(it.id, c.info(it.id).conference, it, table.teamTotals[it.id]) }
        val byValue = if (col.higherIsBetter) compareByDescending<TeamStatLine> { it.value(col) } else compareBy { it.value(col) }
        return lines.sortedWith(byValue.thenBy { c.info(it.teamId).school })
    }
}
