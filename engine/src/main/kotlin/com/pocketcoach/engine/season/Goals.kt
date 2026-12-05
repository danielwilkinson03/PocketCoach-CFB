package com.pocketcoach.engine.season

import com.pocketcoach.engine.model.Role

/** The boss's season goals, sized to the program. */
object Goals {
    fun forSeason(c: Career): List<Goal> {
        val p = c.userSeason.prestige
        val wins = (3 + p / 11).coerceIn(4, 11)
        val list = mutableListOf(Goal("Win $wins games", GoalKind.WINS, wins))
        when (c.role) {
            Role.OC -> {
                val ppg = (20 + p / 6)
                list += Goal("Score $ppg+ points per game", GoalKind.POINTS_FOR_PER_GAME, ppg)
            }
            Role.DC -> {
                val ppg = (34 - p / 7)
                list += Goal("Allow $ppg or fewer points per game", GoalKind.POINTS_AGAINST_PER_GAME, ppg)
            }
            Role.HC -> {
                if (p >= 78) list += Goal("Make the playoff", GoalKind.MAKE_PLAYOFF, 1)
                else list += Goal("Reach a bowl (6+ wins)", GoalKind.BOWL_ELIGIBLE, 6)
                list += Goal("Win ${(p / 16).coerceIn(3, 6)} conference games", GoalKind.CONF_WINS, (p / 16).coerceIn(3, 6))
            }
        }
        return list
    }

    fun evaluate(c: Career) {
        val t = c.userSeason
        val games = (t.wins + t.losses).coerceAtLeast(1)
        for (g in c.goals) {
            g.met = when (g.kind) {
                GoalKind.WINS -> t.wins >= g.target
                GoalKind.POINTS_FOR_PER_GAME -> t.pointsFor.toDouble() / games >= g.target
                GoalKind.POINTS_AGAINST_PER_GAME -> t.pointsAgainst.toDouble() / games <= g.target
                GoalKind.BOWL_ELIGIBLE -> t.wins >= 6
                GoalKind.MAKE_PLAYOFF -> c.userTeamId in c.playoffSeeds
                GoalKind.CONF_WINS -> t.confWins >= g.target
            }
        }
    }

    /** Progress line for the week hub. */
    fun progress(c: Career, g: Goal): String {
        val t = c.userSeason
        val games = (t.wins + t.losses).coerceAtLeast(1)
        return when (g.kind) {
            GoalKind.WINS -> "${t.wins} of ${g.target} wins"
            GoalKind.POINTS_FOR_PER_GAME -> "%.1f per game".format(t.pointsFor.toDouble() / games)
            GoalKind.POINTS_AGAINST_PER_GAME -> "%.1f per game".format(t.pointsAgainst.toDouble() / games)
            GoalKind.BOWL_ELIGIBLE -> "${t.wins} of 6 wins"
            GoalKind.MAKE_PLAYOFF -> if (t.rank in 1..12) "Ranked No. ${t.rank}" else "Outside the top 12"
            GoalKind.CONF_WINS -> "${t.confWins} of ${g.target} conference wins"
        }
    }
}
