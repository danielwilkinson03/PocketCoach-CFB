package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.DataPackLoader
import kotlin.random.Random

/** Rivalry games that carry a name or trophy (shown on the schedule and played up in the game). */
object Rivalries {
    private val named: Map<Set<String>, String> = mapOf(
        setOf("ohio-state", "michigan") to "The Game",
        setOf("alabama", "auburn") to "Iron Bowl",
        setOf("georgia", "florida") to "World's Largest Outdoor Cocktail Party",
        setOf("texas", "oklahoma") to "Red River Rivalry",
        setOf("army", "navy") to "Army-Navy Game",
        setOf("usc", "notre-dame") to "Jeweled Shillelagh",
        setOf("florida", "florida-state") to "Sunshine Showdown",
        setOf("clemson", "south-carolina") to "Palmetto Bowl",
        setOf("georgia", "georgia-tech") to "Clean, Old-Fashioned Hate",
        setOf("oregon", "oregon-state") to "Civil War",
        setOf("washington", "washington-state") to "Apple Cup",
        setOf("lsu", "texas-a-m") to "Battle for the Rifle",
        setOf("ole-miss", "mississippi-state") to "Egg Bowl",
        setOf("tennessee", "alabama") to "Third Saturday in October",
        setOf("minnesota", "wisconsin") to "Paul Bunyan's Axe",
        setOf("iowa", "iowa-state") to "Cy-Hawk Trophy",
        setOf("michigan", "michigan-state") to "Paul Bunyan Trophy",
        setOf("indiana", "purdue") to "Old Oaken Bucket",
        setOf("kansas", "kansas-state") to "Sunflower Showdown",
        setOf("texas", "texas-a-m") to "Lone Star Showdown",
        setOf("byu", "utah") to "Holy War",
        setOf("arizona", "arizona-state") to "Territorial Cup",
        setOf("ucla", "usc") to "Victory Bell",
        setOf("stanford", "california") to "The Big Game",
        setOf("pittsburgh", "west-virginia") to "Backyard Brawl",
        setOf("north-carolina", "nc-state") to "Battle of the Tobacco Road",
        setOf("virginia", "virginia-tech") to "Commonwealth Clash",
        setOf("louisville", "kentucky") to "Governor's Cup",
        setOf("miami", "florida-state") to "Miami vs. Florida State",
        setOf("oklahoma", "oklahoma-state") to "Bedlam",
        setOf("auburn", "georgia") to "Deep South's Oldest Rivalry",
        setOf("penn-state", "ohio-state") to "Penn State vs. Ohio State",
        setOf("missouri", "kansas") to "Border War",
        setOf("nebraska", "iowa") to "Heroes Game",
        setOf("boise-state", "fresno-state") to "Milk Can",
        setOf("air-force", "army") to "Commander-in-Chief's Trophy",
        setOf("air-force", "navy") to "Commander-in-Chief's Trophy",
    )

    fun nameFor(a: String, b: String): String = named[setOf(a, b)] ?: ""
}

/**
 * Season schedules. The first season is the real 2026 schedule from the data pack (real opponents,
 * dates, neutral sites and bye weeks). Later seasons keep each team's real opponents and calendar but
 * swap home and away every year, the way home-and-home series work. Teams missing from the pack get
 * generated games.
 */
object Schedule {
    fun forSeason(c: Career, rng: Random): List<ScheduledGame> {
        val pack = DataPackLoader.schedule()
        if (pack == null) {
            c.regularWeeks = REGULAR_WEEKS_GENERATED
            return generate(c, rng)
        }
        c.regularWeeks = pack.regularWeeks
        val known = c.teams.map { it.id }.toSet()
        val flip = (c.season - pack.season) % 2 != 0
        val games = mutableListOf<ScheduledGame>()
        for (g in pack.games) {
            val home = if (g.home == "fcs" || g.home in known) g.home else "fcs"
            val away = if (g.away == "fcs" || g.away in known) g.away else "fcs"
            if (home == "fcs" && away == "fcs") continue
            // FCS games always stay at the FBS school; neutral-site games stay neutral.
            val swap = flip && !g.neutral && home != "fcs" && away != "fcs"
            val h = if (swap) away else home
            val a = if (swap) home else away
            // Army-Navy is played the week after the regular season, alongside the title games.
            val week = if (g.label == "Army-Navy Game") pack.regularWeeks + 1 else g.week
            val venue = if (swap) "" else g.venue
            val city = if (swap) "" else g.city
            val date = if (c.season == pack.season) g.date else shiftDate(g.date, c.season - pack.season)
            games += ScheduledGame(
                week, h, a, g.conference, label = if (g.label == "Army-Navy Game") "" else g.label, neutral = g.neutral,
                venue = venue, city = city, date = date, fcsName = g.fcsName, rivalry = Rivalries.nameFor(h, a),
            )
        }
        return games
    }

    /** Same week of the calendar in a later year (football Saturdays drift about a day per year). */
    private fun shiftDate(date: String, years: Int): String {
        if (date.length < 10) return ""
        return try {
            val d = java.time.LocalDate.parse(date.substring(0, 10))
            val moved = d.plusYears(years.toLong())
            // Keep the same weekday.
            val shift = (d.dayOfWeek.value - moved.dayOfWeek.value + 7) % 7
            moved.plusDays(if (shift > 3) (shift - 7).toLong() else shift.toLong()).toString()
        } catch (e: Exception) {
            ""
        }
    }

    const val REGULAR_WEEKS_GENERATED = 12

    /** Generated schedule (used when the data pack has no real schedule). */
    fun generate(c: Career, rng: Random): List<ScheduledGame> {
        val ids = c.teams.map { it.id }
        val conf = ids.associateWith { c.info(it).conference }
        val played = ids.associateWith { mutableSetOf<String>() }
        val homeCount = ids.associateWith { 0 }.toMutableMap()
        val confGames = ids.associateWith { 0 }.toMutableMap()
        val games = mutableListOf<ScheduledGame>()
        for (week in 1..c.regularWeeks) {
            val unmatched = ids.shuffled(rng).toMutableList()
            val confWeek = week >= 4
            while (unmatched.isNotEmpty()) {
                val t = unmatched.removeAt(0)
                val sameConf = { o: String -> conf[o] == conf[t] && conf[t] != "Independent" }
                val fresh = unmatched.filter { it !in played[t]!! }
                val preferred = if (confWeek && confGames[t]!! < 9) fresh.filter(sameConf) else fresh.filterNot(sameConf)
                val opp = preferred.randomOrNull(rng) ?: fresh.filterNot(sameConf).randomOrNull(rng) ?: fresh.randomOrNull(rng)
                if (opp == null) {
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
                games += ScheduledGame(week, home, away, conference = isConf, rivalry = Rivalries.nameFor(home, away))
            }
        }
        return games
    }
}
