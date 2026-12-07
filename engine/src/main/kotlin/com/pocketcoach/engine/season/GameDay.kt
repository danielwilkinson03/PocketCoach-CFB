package com.pocketcoach.engine.season

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.VenueInfo
import com.pocketcoach.engine.sim.CrowdSetup
import com.pocketcoach.engine.sim.GameConditions
import com.pocketcoach.engine.sim.KickoffSlot
import com.pocketcoach.engine.sim.StadiumPulse
import com.pocketcoach.engine.sim.Weather

/**
 * Game-day setting for a scheduled game: the real stadium (roof, turf, altitude, size), the real kickoff time,
 * weather drawn from that stadium's real local climate, and how loud the home crowd will be.
 * Everything is worked out from the save and the data pack, so it is the same every time it is asked
 * (the week hub forecast matches the game, and a saved game rebuilds exactly).
 */
object GameDay {
    /** The stadium a game is played in, if the data pack knows it. */
    fun venueFor(c: Career, g: ScheduledGame): VenueInfo? {
        val home = c.info(g.homeId)
        return DataPackLoader.venue(g.venue, g.city)
            ?: if (!g.neutral) DataPackLoader.venue(home.stadium, home.city) else null
    }

    /** Real kickoff from the data pack's schedule for the same matchup (home/away may be flipped in later seasons). */
    private fun kickoffFor(c: Career, g: ScheduledGame): String {
        val games = DataPackLoader.schedule()?.games ?: return ""
        val pair = setOf(g.homeId, g.awayId)
        return (games.firstOrNull { it.week == g.week && setOf(it.home, it.away) == pair }
            ?: games.firstOrNull { setOf(it.home, it.away) == pair })?.kickoff.orEmpty()
    }

    private fun seedFor(c: Career, g: ScheduledGame): Long =
        c.worldSeed * 31 + c.season * 1009L + g.week * 17L + g.homeId.hashCode() * 7L + g.awayId.hashCode()

    fun conditions(c: Career, g: ScheduledGame): GameConditions {
        val venue = venueFor(c, g)
        val awayHome = DataPackLoader.venue(c.info(g.awayId).stadium, c.info(g.awayId).city)
        val date = g.date.ifBlank { "${c.season}-${"%02d".format(monthForWeek(g.week, c.regularWeeks))}-15" }
        return Weather.forGame(
            venue = venue,
            homeState = c.info(g.homeId).state,
            date = date,
            kickoffUtc = kickoffFor(c, g),
            seed = seedFor(c, g),
            awayState = c.info(g.awayId).state,
            awayElevationFt = awayHome?.elevationFt ?: 0,
            primeTime = Atmosphere.forGame(c, g).primeTime,
        )
    }

    /** Rough month when an older save has no real date: September openers to January playoff games. */
    private fun monthForWeek(week: Int, regularWeeks: Int): Int = when {
        week <= 4 -> 9
        week <= 8 -> 10
        week <= regularWeeks -> 11
        week <= regularWeeks + 2 -> 12
        else -> 1
    }

    /** The user's stadium upgrades make their own home crowd louder. */
    fun defaultBonus(c: Career, g: ScheduledGame): Double =
        if (g.homeId == c.userTeamId && !g.neutral) Facilities.stadiumCrowdBonus(c) else 0.0

    /**
     * How loud the home crowd will be: brand, stadium, matchup, then how full the stands are ([Tickets]). [extraBonus] (0..0.15) is added on top for the user's own upgraded stadium,
     * and big-game events (the pregame show on campus, a color-out, homecoming) add their own noise.
     */
    fun crowd(c: Career, g: ScheduledGame, wx: GameConditions, extraBonus: Double = defaultBonus(c, g), gate: Boolean = true): CrowdSetup {
        val raw = crowdBeforeGate(c, g, wx, extraBonus)
        return if (gate) Tickets.applyToCrowd(raw, Tickets.forecast(c, g, wx)) else raw
    }

    /** The crowd from brand, stadium size and matchup alone (games started before ticket sales existed). */
    private fun crowdBeforeGate(c: Career, g: ScheduledGame, wx: GameConditions, extraBonus: Double): CrowdSetup {
        val home = c.info(g.homeId)
        val venue = venueFor(c, g)
        val homeTs = c.ts(g.homeId)
        val awayTs = c.ts(g.awayId)
        val gap = (homeTs?.rating ?: home.overall) - (awayTs?.rating ?: c.info(g.awayId).overall)
        val base = StadiumPulse.setupFor(
            homeBrand = home.brand.takeIf { it > 0 } ?: home.prestige,
            capacity = venue?.capacity ?: 0,
            night = wx.kickoff == KickoffSlot.NIGHT,
            rivalry = g.rivalry,
            homeRank = homeTs?.rank ?: 0,
            awayRank = awayTs?.rank ?: 0,
            indoor = wx.indoor,
            cupcake = g.awayId == "fcs" || gap >= 15,
            lateSeason = g.week >= 9,
        )
        val (bigPts, bigWhy) = Atmosphere.crowdBoost(Atmosphere.forGame(c, g), home.school)
        if (extraBonus <= 0.0 && bigPts == 0 && bigWhy.isEmpty()) return base
        val total = base.base + bigPts + (extraBonus * 100).toInt()
        val why = bigWhy + base.reasons + (if (extraBonus > 0.0) listOf("Upgraded stadium") else emptyList())
        return base.copy(base = total.coerceAtMost(95), reasons = why)
    }
}
