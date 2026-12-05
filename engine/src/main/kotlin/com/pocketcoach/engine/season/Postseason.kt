package com.pocketcoach.engine.season

import kotlin.random.Random

/**
 * Conference title games at their real sites, the 12-team College Football Playoff (five highest-ranked
 * conference champions plus seven at-large teams, seeded straight by ranking, first round on campus,
 * quarterfinals and semifinals in the New Year's Six bowls) and the real bowl lineup.
 */
object Postseason {
    private val pack get() = com.pocketcoach.engine.data.DataPackLoader

    fun scheduleConferenceChampionships(c: Career) {
        val sites = pack.schedule()?.championships?.associateBy { it.conference } ?: emptyMap()
        for (conf in c.conferences) {
            val busy = c.schedule.filter { it.week == c.confChampWeek }.flatMap { listOf(it.homeId, it.awayId) }.toSet()
            val table = SeasonEngine.standings(c, conf).filter { it.id !in busy }
            if (table.size < 2) continue
            val (a, b) = table[0] to table[1]
            val site = sites[conf]
            val neutral = site?.neutral ?: true
            c.schedule += ScheduledGame(
                c.confChampWeek, a.id, b.id, conference = false, label = "$conf Championship", neutral = neutral,
                venue = if (neutral) site?.venue ?: "" else c.info(a.id).stadium, city = if (neutral) site?.city ?: "" else c.info(a.id).city,
            )
        }
        if (c.userGameThisWeek() == null) c.news.add(0, "${c.userTeam.school} did not reach the conference title game.")
    }

    fun markChampions(c: Career) {
        for (g in c.schedule.filter { it.week == c.confChampWeek && it.played }) {
            c.ts(g.winnerId()!!)?.confChampion = true
        }
        // Conferences without a title game: best record wins it.
        for (conf in c.teamInfo.map { it.conference }.distinct()) {
            if (conf in c.conferences || conf == "Independent") continue
            SeasonEngine.standings(c, conf).firstOrNull()?.confChampion = true
        }
    }

    fun selectPlayoffAndBowls(c: Career) {
        markChampions(c)
        SeasonEngine.updateRankings(c)
        val ranked = c.teams.sortedWith(compareBy { if (it.rank == 0) 999 else it.rank }).let { list ->
            // Unranked teams: by record.
            list.filter { it.rank > 0 } + list.filter { it.rank == 0 }.sortedByDescending { it.wins - it.losses }
        }
        val size = c.settings.playoffSize
        val champs = ranked.filter { it.confChampion }.take(5)
        val atLarge = ranked.filter { it !in champs }.take(size - champs.size)
        val field = (champs + atLarge).sortedWith(compareBy { ranked.indexOf(it) })
        c.playoffSeeds = field.map { it.id }.toMutableList()
        // Round 1 (12-team): 5v12, 6v11, 7v10, 8v9 on the higher seed's campus.
        val w = c.firstPostseasonWeek
        for ((hi, lo) in listOf(5 to 12, 6 to 11, 7 to 10, 8 to 9)) {
            val home = c.info(field[hi - 1].id)
            c.schedule += ScheduledGame(w, field[hi - 1].id, field[lo - 1].id, false, "Playoff first round", venue = home.stadium, city = home.city)
        }
        // Bowls: the real lineup, best bowls first. 6-win teams are eligible; 5-win teams fill empty slots.
        val bowls = bowlLineup()
        val eligible = ranked.filter { it.id !in c.playoffSeeds && it.wins >= 6 }.toMutableList()
        val fillers = ranked.filter { it.id !in c.playoffSeeds && it.wins == 5 }
        while (eligible.size < bowls.size * 2) {
            val next = fillers.firstOrNull { it !in eligible } ?: break
            eligible += next
        }
        var n = 0
        while (eligible.size >= 2) {
            val a = eligible.removeAt(0)
            // Avoid a conference rematch when there's another option close by.
            val pickIdx = eligible.take(4).indexOfFirst { c.info(it.id).conference != c.info(a.id).conference }.let { if (it < 0) 0 else it }
            val b = eligible.removeAt(pickIdx)
            val bowl = bowls.getOrNull(n)
            val label = bowl?.name ?: "${BOWL_NAMES[n % BOWL_NAMES.size]} Bowl"
            c.schedule += ScheduledGame(w, a.id, b.id, false, label, neutral = true, venue = bowl?.venue ?: "", city = bowl?.city ?: "", date = bowl?.date ?: "")
            n++
            if (bowl == null && n > 60) break
        }
        val seed = c.playoffSeeds.indexOf(c.userTeamId)
        c.news.add(
            0,
            when {
                seed in 0..3 -> "${c.userTeam.school} is the No. ${seed + 1} seed and has a first-round bye!"
                seed >= 0 -> "${c.userTeam.school} made the playoff as the No. ${seed + 1} seed."
                c.userGameThisWeek() != null -> "${c.userTeam.school} is going bowling: ${c.userGameThisWeek()!!.label}."
                else -> "${c.userTeam.school} missed the postseason."
            },
        )
    }

    /** After each postseason week, set up the next playoff round. */
    fun advancePlayoff(c: Career) {
        val week = c.week // already advanced
        val lastWeek = week - 1
        val lastRound = c.schedule.filter { it.week == lastWeek && it.label.startsWith("Playoff") || it.week == lastWeek && it.label == "National Championship" }
        if (lastRound.any { it.label == "National Championship" }) {
            c.champion = lastRound.first { it.label == "National Championship" }.winnerId()
            c.phase = SeasonPhase.REVIEW
            c.news.add(0, "${c.info(c.champion!!).school} wins the national championship!")
            return
        }
        val seeds = c.playoffSeeds
        fun seedOf(id: String) = seeds.indexOf(id) + 1
        val winners = lastRound.mapNotNull { it.winnerId() }.sortedBy { seedOf(it) }
        when (lastRound.firstOrNull()?.label) {
            "Playoff first round" -> {
                // Quarterfinals: 1 vs 8/9 winner, 2 vs 7/10, 3 vs 6/11, 4 vs 5/12.
                val pairs = listOf(1 to setOf(8, 9), 2 to setOf(7, 10), 3 to setOf(6, 11), 4 to setOf(5, 12))
                val sites = cfpSites("cfp_qf")
                for ((i, tp) in pairs.withIndex()) {
                    val (top, pair) = tp
                    val opp = winners.firstOrNull { seedOf(it) in pair } ?: continue
                    val site = sites.getOrNull(i)
                    c.schedule += ScheduledGame(week, seeds[top - 1], opp, false, "Playoff quarterfinal", neutral = true,
                        venue = site?.name ?: "", city = site?.city ?: "")
                }
            }
            "Playoff quarterfinal" -> {
                val qf = lastRound.sortedBy { minOf(seedOf(it.homeId), seedOf(it.awayId)) }
                val w1 = qf.getOrNull(0)?.winnerId(); val w4 = qf.getOrNull(3)?.winnerId()
                val w2 = qf.getOrNull(1)?.winnerId(); val w3 = qf.getOrNull(2)?.winnerId()
                val sites = cfpSites("cfp_sf")
                if (w1 != null && w4 != null) c.schedule += ScheduledGame(week, w1, w4, false, "Playoff semifinal", neutral = true, venue = sites.getOrNull(0)?.name ?: "", city = sites.getOrNull(0)?.city ?: "")
                if (w2 != null && w3 != null) c.schedule += ScheduledGame(week, w2, w3, false, "Playoff semifinal", neutral = true, venue = sites.getOrNull(1)?.name ?: "", city = sites.getOrNull(1)?.city ?: "")
            }
            "Playoff semifinal" -> {
                val site = cfpSites("cfp_final").firstOrNull()
                if (winners.size == 2) c.schedule += ScheduledGame(week, winners[0], winners[1], false, "National Championship", neutral = true,
                    venue = site?.venue ?: "", city = site?.city ?: "")
            }
            else -> {
                c.phase = SeasonPhase.REVIEW
            }
        }
    }

    /** User is out (or never in): play out remaining postseason weeks instantly. */
    fun simRestOfPostseason(c: Career) {
        var guard = 0
        while (c.phase == SeasonPhase.POSTSEASON && c.userGameThisWeek() == null && guard++ < 10) {
            val rng = Random(c.worldSeed + c.week * 7L + c.season)
            for (g in c.schedule.filter { it.week == c.week && !it.played }) {
                SeasonEngine.simOther(c, g, rng)
                SeasonEngine.applyResult(c, g)
            }
            c.week++
            advancePlayoff(c)
        }
        SeasonEngine.updateRankings(c)
    }

    /** Real non-playoff bowls, most prestigious first. */
    fun bowlLineup(): List<com.pocketcoach.engine.model.PackBowl> {
        val all = pack.bowls()?.bowls?.filter { it.kind == "bowl" } ?: return emptyList()
        val order = listOf("Citrus", "ReliaQuest", "Alamo", "Gator", "Holiday", "Music City", "Pop-Tarts", "Texas", "Sun", "Las Vegas",
            "Liberty", "Duke's Mayo", "Pinstripe", "Military", "Armed Forces", "Birmingham", "Fenway", "First Responder", "Arizona",
            "Independence", "Cactus", "Hawai", "Holiday", "Gasparilla", "New Mexico", "Idaho", "Poinsettia", "Boca Raton", "New Orleans",
            "Cure", "Myrtle Beach", "Frisco", "68 Ventures", "Puerto Rico", "San Juan", "Salute")
        fun rank(b: com.pocketcoach.engine.model.PackBowl) = order.indexOfFirst { b.name.contains(it) }.let { if (it < 0) 99 else it }
        return all.sortedWith(compareBy({ rank(it) }, { it.date }))
    }

    private fun cfpSites(kind: String) = pack.bowls()?.bowls?.filter { it.kind == kind }.orEmpty()

    private val BOWL_NAMES = listOf(
        "Sunshine", "Harbor", "Prairie", "Lone Star", "Bayou", "Mountain", "Desert", "Peach Grove", "Lakeshore", "Gateway",
        "Pinnacle", "Frontier", "Magnolia", "Liberty Hill", "Golden Coast", "Heartland", "Riverbend", "Cotton Fields", "Evergreen", "Big Sky",
        "Coastal", "Capital City", "Red Rock", "Bluegrass", "Sun Valley", "Canyon", "Harvest", "Ironworks", "Seaside", "Timberline",
        "Northern Lights", "Crossroads", "Boardwalk", "Sandhills", "Monument", "Copper", "Thunder Road", "Palmetto", "Silver State", "High Plains",
    )
}
