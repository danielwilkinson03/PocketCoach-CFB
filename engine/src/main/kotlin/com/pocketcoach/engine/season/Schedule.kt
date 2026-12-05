package com.pocketcoach.engine.season

import kotlin.random.Random

/** Builds a 12-week regular season: non-conference games early, then conference play. */
object Schedule {
    fun generate(c: Career, rng: Random): List<ScheduledGame> {
        val ids = c.teams.map { it.id }
        val conf = ids.associateWith { c.info(it).conference }
        val played = ids.associateWith { mutableSetOf<String>() }
        val homeCount = ids.associateWith { 0 }.toMutableMap()
        val confGames = ids.associateWith { 0 }.toMutableMap()
        val games = mutableListOf<ScheduledGame>()
        for (week in 1..REGULAR_WEEKS) {
            val unmatched = ids.shuffled(rng).toMutableList()
            val confWeek = week >= 4
            while (unmatched.isNotEmpty()) {
                val t = unmatched.removeAt(0)
                val sameConf = { o: String -> conf[o] == conf[t] && conf[t] != "Independent" }
                val fresh = unmatched.filter { it !in played[t]!! }
                val preferred = if (confWeek && confGames[t]!! < 9) fresh.filter(sameConf) else fresh.filterNot(sameConf)
                val opp = preferred.randomOrNull(rng) ?: fresh.filterNot(sameConf).randomOrNull(rng) ?: fresh.randomOrNull(rng)
                if (opp == null) {
                    // Nobody left: a generic FCS visitor.
                    games += ScheduledGame(week, t, "fcs", conference = false)
                    homeCount[t] = homeCount[t]!! + 1
                    continue
                }
                unmatched.remove(opp)
                played[t]!!.add(opp); played[opp]!!.add(t)
                val isConf = sameConf(opp)
                if (isConf) { confGames[t] = confGames[t]!! + 1; confGames[opp] = confGames[opp]!! + 1 }
                val tHome = homeCount[t]!! <= homeCount[opp]!!
                val home = if (tHome) t else opp
                val away = if (tHome) opp else t
                homeCount[home] = homeCount[home]!! + 1
                games += ScheduledGame(week, home, away, conference = isConf)
            }
        }
        return games
    }
}
