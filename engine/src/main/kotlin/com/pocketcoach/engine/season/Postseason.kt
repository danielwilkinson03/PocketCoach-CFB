package com.pocketcoach.engine.season

import kotlin.random.Random

/**
 * Conference title games at their real sites (the top two in each league's standings, ties broken by
 * [TieBreakers]), the 12-team College Football Playoff (2026 rules: the four Power 4 champions, the
 * highest-ranked team from the other six leagues, Notre Dame if it is in the top 12, and at-large teams,
 * seeded straight by ranking, first round on campus, quarterfinals and semifinals in the New Year's Six
 * bowls) and the real bowl lineup.
 */
object Postseason {
    private val pack get() = com.pocketcoach.engine.data.DataPackLoader

    /** A playoff game (any round, the title game included). */
    fun isPlayoffGame(g: ScheduledGame) = g.label.startsWith("Playoff") || g.label == "National Championship"

    /** A conference championship game (played the week after the regular season). */
    fun isConfTitleGame(c: Career, g: ScheduledGame) =
        g.week == c.confChampWeek && g.label.endsWith("Championship") && g.label != "National Championship"

    /**
     * A bowl game: a labelled game in the postseason weeks that is not a playoff game. Labelled September
     * kickoff games (Aflac Kickoff...), conference title games and a late unlabelled Army-Navy game are not bowls.
     */
    fun isBowlGame(c: Career, g: ScheduledGame) =
        g.week >= c.firstPostseasonWeek && g.label.isNotEmpty() && !isPlayoffGame(g) && !isConfTitleGame(c, g)

    /** A postseason game: a conference title game, a bowl or a playoff game. */
    fun isPostseasonGame(c: Career, g: ScheduledGame) = isConfTitleGame(c, g) || isBowlGame(c, g) || isPlayoffGame(g)

    /** A bowl or playoff game: the games bowl week (practices, opt-outs, the trip) is about. */
    fun isBowlOrPlayoffGame(c: Career, g: ScheduledGame) = isBowlGame(c, g) || isPlayoffGame(g)

    fun scheduleConferenceChampionships(c: Career) {
        val sites = pack.schedule()?.championships?.associateBy { it.conference } ?: emptyMap()
        for (conf in c.conferences.filter { hasTitleGame(c, it) }) {
            val busy = c.schedule.filter { it.week == c.confChampWeek }.flatMap { listOf(it.homeId, it.awayId) }.toSet()
            val standings = TieBreakers.standings(c, conf)
            val table = standings.table.filter { it.id !in busy }
            if (table.size < 2) continue
            val (a, b) = table[0] to table[1]
            // In your league, say when a tiebreaker decided who plays (and who hosts).
            if (conf == c.userTeam.conference) {
                val third = table.getOrNull(2)
                val why = listOfNotNull(
                    third?.let { standings.decidedBy(b.id, it.id) }?.let { "${c.info(b.id).school} beat out ${c.info(third.id).school} for the last spot on the $conf tiebreaker (${it.label})." },
                    standings.decidedBy(a.id, b.id)?.let { "${c.info(a.id).school} is the No. 1 seed over ${c.info(b.id).school} on the tiebreaker (${it.label})." },
                )
                why.forEach { c.news.add(0, it) }
            }
            val site = sites[conf]
            val neutral = site?.neutral ?: true
            c.schedule += ScheduledGame(
                c.confChampWeek, a.id, b.id, conference = false, label = "$conf Championship", neutral = neutral,
                venue = if (neutral) site?.venue ?: "" else c.info(a.id).stadium, city = if (neutral) site?.city ?: "" else c.info(a.id).city,
            )
        }
        if (c.userGameThisWeek() == null) c.news.add(0, "${c.userTeam.school} did not reach the conference title game.")
    }

    /** Playoff size this season: the setting, or the real format for the year (12 through 2026, 24 from 2027). */
    fun playoffSize(c: Career): Int = when (c.settings.playoffSize) {
        4, 12, 24 -> c.settings.playoffSize
        else -> if (c.season >= 2027) 24 else 12
    }

    /** From 2027 the Power 4 drop their title games; champions are decided by conference record. */
    fun hasTitleGame(c: Career, conf: String): Boolean = !(playoffSize(c) == 24 && conf in POWER4)

    /** The power conferences (SEC, Big Ten, Big 12, ACC), marked "power" in conference_rules.json. */
    val POWER4: Set<String> by lazy { TieBreakers.powerConferences() }

    fun markChampions(c: Career) {
        for (g in c.schedule.filter { it.week == c.confChampWeek && it.played && it.label.endsWith("Championship") }) {
            c.ts(g.winnerId()!!)?.confChampion = true
        }
        // Conferences without a title game: best record wins it.
        for (conf in c.teamInfo.map { it.conference }.distinct()) {
            if ((conf in c.conferences && hasTitleGame(c, conf)) || conf == "Independent") continue
            SeasonEngine.standings(c, conf).firstOrNull()?.confChampion = true
        }
    }

    /** Which top seed's side of the bracket a seed is on. */
    private fun path(seed: Int, size: Int): Int = when (size) {
        24 -> if (seed <= 8) seed else if (seed <= 16) 17 - seed else seed - 16
        12 -> if (seed <= 4) seed else if (seed <= 8) 9 - seed else seed - 8
        else -> seed
    }

    private fun bracketOrder(size: Int) = if (size == 24) listOf(1, 8, 4, 5, 2, 7, 3, 6) else listOf(1, 4, 2, 3)

    private fun roundNames(size: Int) = when (size) {
        24 -> listOf("Playoff first round", "Playoff second round", "Playoff quarterfinal", "Playoff semifinal", "National Championship")
        12 -> listOf("Playoff first round", "Playoff quarterfinal", "Playoff semifinal", "National Championship")
        else -> listOf("Playoff semifinal", "National Championship")
    }

    /** Teams with a first-round bye (they enter in round two). */
    fun byeCount(size: Int) = byes(size)

    private fun byes(size: Int) = when (size) { 24 -> 8; 12 -> 4; else -> 0 }

    fun selectPlayoffAndBowls(c: Career) {
        markChampions(c)
        SeasonEngine.updateRankings(c)
        // The committee's final ranking on Selection Sunday sets the field, the seeds and the bowl order.
        val ranked = Committee.selectionSunday(c)
        val size = playoffSize(c)
        val field = Committee.pickField(c, ranked, size, final = true).map { it.first }
        c.playoffSeeds = field.map { it.id }.toMutableList()
        scheduleRound(c, c.firstPostseasonWeek, field.map { it.id }.drop(byes(size)), size, roundNames(size).first())

        // Bowls: the real lineup, best bowls first. 6-win teams are eligible; 5-win teams fill empty slots.
        val w = c.firstPostseasonWeek
        // Teams still playing a regular-season game this week (Army-Navy) bowl the week after.
        val busy = c.schedule.filter { it.week == w && !it.played }.flatMap { listOf(it.homeId, it.awayId) }.toSet()
        val packSeason = pack.schedule()?.season ?: pack.load().season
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
            val date = bowl?.date?.let { if (c.season == packSeason) it else Schedule.shiftDate(it, c.season - packSeason) } ?: ""
            val week = if (a.id in busy || b.id in busy) w + 1 else w
            c.schedule += ScheduledGame(week, a.id, b.id, false, label, neutral = true, venue = bowl?.venue ?: "", city = bowl?.city ?: "", date = date)
            n++
            if (n > 80) break
        }
        moveLateGames(c)
        val seed = c.playoffSeeds.indexOf(c.userTeamId)
        val bowl = c.schedule.firstOrNull { it.week >= w && it.involves(c.userTeamId) && it.label.isNotEmpty() && !it.label.startsWith("Playoff") && it.label != "National Championship" }
        c.news.add(
            0,
            when {
                seed in 0 until byes(size) -> "${c.userTeam.school} is the No. ${seed + 1} seed and has a first-round bye!"
                seed >= 0 -> "${c.userTeam.school} made the ${size}-team playoff as the No. ${seed + 1} seed."
                bowl != null -> "${c.userTeam.school} is going bowling: ${bowl.label}."
                else -> "${c.userTeam.school} missed the postseason."
            },
        )
    }

    /**
     * A regular-season game played after the title games (Army-Navy) never shares a week with a team's playoff
     * game: if one of them is still in the playoff that week, the game moves back a week until both are free.
     */
    fun moveLateGames(c: Career) {
        var guard = 0
        while (guard++ < 10) {
            val g = c.schedule.firstOrNull { late ->
                !late.played && late.week > c.regularWeeks && late.label.isEmpty() &&
                    c.schedule.any { it !== late && it.week == late.week && (it.involves(late.homeId) || it.involves(late.awayId)) }
            } ?: return
            c.schedule[c.schedule.indexOf(g)] = ScheduledGame(g.week + 1, g.homeId, g.awayId, g.conference, g.label, g.neutral,
                venue = g.venue, city = g.city, date = g.date, fcsName = g.fcsName, rivalry = g.rivalry)
        }
    }

    /** The season is over: anything left on the calendar (a moved Army-Navy game) is played now. */
    private fun playLeftovers(c: Career) {
        val rng = Random(c.worldSeed + c.season * 17L + 5)
        for (g in c.schedule.filter { !it.played }) {
            SeasonEngine.simOther(c, g, rng)
            SeasonEngine.applyResult(c, g)
            if (g.involves(c.userTeamId)) c.news.add(0, "${g.rivalry.ifBlank { "Final" }}: ${c.info(g.homeId).school} ${g.homeScore}, ${c.info(g.awayId).school} ${g.awayScore}.")
        }
    }

    /** Pair teams by bracket position and schedule one playoff round. */
    private fun scheduleRound(c: Career, week: Int, teams: List<String>, size: Int, label: String) {
        val seeds = c.playoffSeeds
        fun seedOf(id: String) = seeds.indexOf(id) + 1
        val order = bracketOrder(size)
        val sorted = teams.sortedWith(compareBy({ order.indexOf(path(seedOf(it), size)) }, { seedOf(it) }))
        val campus = label == "Playoff first round" || label == "Playoff second round"
        val sites = when (label) {
            "Playoff quarterfinal" -> cfpSites("cfp_qf")
            "Playoff semifinal" -> cfpSites("cfp_sf")
            "National Championship" -> cfpSites("cfp_final")
            else -> emptyList()
        }
        sorted.chunked(2).forEachIndexed { i, pair ->
            if (pair.size < 2) return@forEachIndexed
            val (a, b) = pair.sortedBy { seedOf(it) }
            val site = sites.getOrNull(i % maxOf(1, sites.size))
            val home = c.info(a)
            c.schedule += ScheduledGame(
                week, a, b, false, label, neutral = !campus,
                venue = if (campus) home.stadium else (if (label == "National Championship") site?.venue else site?.name) ?: "",
                city = if (campus) home.city else site?.city ?: "",
            )
        }
    }

    /** After each postseason week, set up the next playoff round. */
    fun advancePlayoff(c: Career) {
        val week = c.week // already advanced
        val lastWeek = week - 1
        val size = playoffSize(c).let { if (c.playoffSeeds.size in listOf(4, 12, 24)) c.playoffSeeds.size else it }
        val names = roundNames(size)
        val lastRound = c.schedule.filter { it.week == lastWeek && it.label in names }
        if (lastRound.any { it.label == "National Championship" }) {
            c.champion = lastRound.first { it.label == "National Championship" }.winnerId()
            playLeftovers(c)
            c.phase = SeasonPhase.REVIEW
            c.news.add(0, "${c.info(c.champion!!).school} wins the national championship!")
            return
        }
        val label = lastRound.firstOrNull()?.label
        if (label == null) {
            playLeftovers(c)
            c.phase = SeasonPhase.REVIEW
            return
        }
        val idx = names.indexOf(label)
        val winners = lastRound.mapNotNull { it.winnerId() }
        // Bye teams join in round two.
        val entering = if (idx == 0 && byes(size) > 0) c.playoffSeeds.take(byes(size)) else emptyList()
        scheduleRound(c, week, winners + entering, size, names[idx + 1])
        moveLateGames(c)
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
            News.weekResults(c)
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
