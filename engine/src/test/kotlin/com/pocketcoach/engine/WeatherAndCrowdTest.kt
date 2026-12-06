package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.MonthClimate
import com.pocketcoach.engine.model.VenueInfo
import com.pocketcoach.engine.sim.CrowdSetup
import com.pocketcoach.engine.sim.GameConditions
import com.pocketcoach.engine.sim.GameEvent
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.KickoffSlot
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.PulseLevel
import com.pocketcoach.engine.sim.Sky
import com.pocketcoach.engine.sim.StadiumPulse
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import com.pocketcoach.engine.sim.Weather
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WeatherAndCrowdTest {
    private val pack = DataPackLoader.load()

    private fun game(seed: Long, wx: GameConditions, crowd: CrowdSetup = CrowdSetup(), neutral: Boolean = false): GameSim {
        val home = TeamFactory.aiTeam(pack.teams.first { it.id == "ohio-state" }, 1L, 2026, idBase = 100_000)
        val away = TeamFactory.aiTeam(pack.teams.first { it.id == "michigan" }, 1L, 2026, idBase = 200_000)
        val g = GameSim(GameSetup(home, away, TeamSide.HOME, false, false, false, PlayMode.QUICK_SIM, seed, neutralSite = neutral, conditions = wx, crowd = crowd))
        g.simToEnd()
        return g
    }

    private data class Totals(var fumbles: Int = 0, var passYds: Int = 0, var bigPlays: Int = 0, var points: Int = 0, var crowdFlagsAway: Int = 0)

    private fun totals(n: Int, wx: GameConditions, crowd: CrowdSetup = CrowdSetup(), neutral: Boolean = false): Totals {
        val t = Totals()
        repeat(n) { i ->
            val g = game(5000L + i, wx, crowd, neutral)
            t.fumbles += g.log.count { "fumble" in it.lowercase() }
            t.passYds += g.homeStats.passYds + g.awayStats.passYds
            t.points += g.homeScore + g.awayScore
            t.crowdFlagsAway += g.log.count { "crowd" in it.lowercase() && ("false start" in it.lowercase() || "delay" in it.lowercase()) }
        }
        return t
    }

    @Test
    fun downpourMeansMoreFumblesAndLessPassing() {
        val clear = totals(150, GameConditions(sky = Sky.CLEAR, tempF = 70, windMph = 3))
        val storm = totals(150, GameConditions(sky = Sky.DOWNPOUR, tempF = 55, windMph = 18))
        println("Clear: ${clear.fumbles} fumbles, ${clear.passYds / 300} pass yds/team, ${clear.points / 300.0} pts/team. Downpour: ${storm.fumbles} fumbles, ${storm.passYds / 300} pass yds/team, ${storm.points / 300.0} pts/team")
        assertTrue(storm.fumbles > clear.fumbles * 1.3, "more fumbles in a downpour")
        assertTrue(storm.passYds < clear.passYds * 0.93, "less passing in a downpour")
        assertTrue(storm.points < clear.points, "lower scoring in a downpour")
        assertTrue(storm.points / 300.0 > 10.0, "still a football game")
    }

    @Test
    fun loudRoadCrowdCausesFalseStarts() {
        val calm = totals(120, GameConditions(), CrowdSetup(base = 15))
        val loud = totals(120, GameConditions(), CrowdSetup(base = 88))
        println("Crowd-noise flags: calm ${calm.crowdFlagsAway}, deafening ${loud.crowdFlagsAway}")
        assertTrue(loud.crowdFlagsAway > calm.crowdFlagsAway + 30, "deafening crowds draw more road flags")
        // Per-game rate stays realistic (a few per game at most, on average).
        assertTrue(loud.crowdFlagsAway / 120.0 < 4.0, "not a flag-fest: ${loud.crowdFlagsAway / 120.0} per game")
    }

    /** You on the road calling offense: the silent count cuts false starts. */
    @Test
    fun silentCountCutsFalseStarts() {
        fun flags(silent: Boolean): Int {
            var n = 0
            repeat(40) { i ->
                val home = TeamFactory.aiTeam(pack.teams.first { it.id == "lsu" }, 1L, 2026, idBase = 100_000)
                val away = TeamFactory.aiTeam(pack.teams.first { it.id == "alabama" }, 1L, 2026, idBase = 200_000)
                val g = GameSim(GameSetup(home, away, TeamSide.AWAY, true, false, false, PlayMode.FULL, 900L + i, crowd = CrowdSetup(base = 88)))
                g.setSilentCount(silent)
                var guard = 0
                while (!g.isOver && guard++ < 3000) {
                    val o = when (g.pending()) {
                        is com.pocketcoach.engine.sim.Pending.OffenseCall -> g.submitOffense("inside_zone", false, com.pocketcoach.engine.sim.Tempo.NORMAL, 10)
                        is com.pocketcoach.engine.sim.Pending.FourthDown -> g.decideFourth(com.pocketcoach.engine.sim.FourthDownChoice.PUNT)
                        is com.pocketcoach.engine.sim.Pending.Pat -> g.decidePat(com.pocketcoach.engine.sim.PatChoice.KICK)
                        else -> g.simNext(false)
                    }
                    if (o != null && GameEvent.FALSE_START in o.events && o.offenseBefore == TeamSide.AWAY) n++
                }
            }
            return n
        }
        val loud = flags(false)
        val silent = flags(true)
        println("Road pre-snap flags in a deafening stadium: normal count $loud, silent count $silent")
        assertTrue(silent < loud * 0.75, "silent count helps")
    }

    @Test
    fun windPushesFieldGoals() {
        val wx = GameConditions(sky = Sky.CLEAR, tempF = 60, windMph = 20, windNorth = true)
        val tailQ1 = wx.tailwind(TeamSide.AWAY, 1, 0)
        val tailQ2 = wx.tailwind(TeamSide.AWAY, 2, 0)
        assertEquals(1, tailQ1)
        assertEquals(-1, tailQ2, "teams switch ends after the first quarter")
        val with = GameSim.fgChance(50, 80, 80, wx.kickRange(1), wx.kickSpread)
        val into = GameSim.fgChance(50, 80, 80, wx.kickRange(-1), wx.kickSpread)
        val calm = GameSim.fgChance(50, 80, 80)
        println("50-yarder: wind at back ${"%.2f".format(with)}, calm ${"%.2f".format(calm)}, into wind ${"%.2f".format(into)}")
        assertTrue(with > calm && calm > into)
        val altitude = GameConditions(elevationFt = 7200)
        assertTrue(GameSim.fgChance(55, 80, 80, altitude.kickRange(0)) > GameSim.fgChance(55, 80, 80))
    }

    @Test
    fun weatherFollowsLocalClimateAndIsRepeatable() {
        val cold = VenueInfo("Test Field", state = "WI", timezone = "America/Chicago",
            climate = mapOf("11" to MonthClimate(high = 30, low = 15, rain = 0.4, heavy = 0.05, snow = 0.4, wind = 18)))
        val a = Weather.forGame(cold, "WI", "2026-11-21", "2026-11-22T01:00Z", 42L, "FL", 0)
        val b = Weather.forGame(cold, "WI", "2026-11-21", "2026-11-22T01:00Z", 42L, "FL", 0)
        assertEquals(a, b, "same game, same weather")
        assertEquals(KickoffSlot.NIGHT, a.kickoff)
        assertEquals("7:00 PM", a.kickoffLocal)
        assertTrue(a.awayFromWarmClimate)
        var snow = 0; var rainWarm = 0
        repeat(300) { i ->
            val w = Weather.forGame(cold, "WI", "2026-11-21", "", i.toLong(), "OH", 0)
            if (w.sky == Sky.SNOW) snow++
            assertTrue(w.sky != Sky.SNOW || w.tempF <= 36, "snow only when it's cold")
            val hot = Weather.forGame(VenueInfo("Hot", state = "FL", climate = mapOf("9" to MonthClimate(91, 74, 0.3, 0.1, 0.0, 9))), "FL", "2026-09-12", "", i.toLong(), "GA", 0)
            assertTrue(hot.sky != Sky.SNOW)
            if (hot.wet) rainWarm++
        }
        println("Cold November venue: snow in $snow of 300. Florida September: wet in $rainWarm of 300")
        assertTrue(snow > 30)
        val dome = Weather.forGame(cold.copy(indoor = true), "WI", "2026-11-21", "", 1L, "OH", 0)
        assertTrue(dome.indoor && dome.sky == Sky.INDOORS && dome.windMph == 0)
    }

    @Test
    fun crowdRisesForHomeBigPlaysAndFallsInBlowouts() {
        val p = StadiumPulse(CrowdSetup(base = 50), neutral = false)
        val start = p.value
        p.react(setOf(GameEvent.TOUCHDOWN), TeamSide.HOME, 1, false, 2, 7, 0)
        assertTrue(p.value > start + 8, "home touchdown lifts the crowd")
        val loud = p.value
        p.react(setOf(GameEvent.TOUCHDOWN), TeamSide.AWAY, 1, false, 2, 7, 7)
        assertTrue(p.value < loud - 6, "road touchdown quiets it")
        val blowout = StadiumPulse(CrowdSetup(base = 70), neutral = false)
        repeat(30) { blowout.react(emptySet(), TeamSide.AWAY, 1, false, 4, 3, 31) }
        assertTrue(blowout.level <= PulseLevel.LOUD, "fans leave a blowout: ${blowout.level}")
        assertTrue(StadiumPulse(CrowdSetup(base = 90), neutral = true).noiseAgainst(TeamSide.AWAY, 3) < 0.2, "neutral sites stay fair")
    }

    @Test
    fun realStadiumsAreInTheDataPack() {
        val venues = DataPackLoader.venues()
        if (venues.isEmpty()) return // older pack without stadium data
        assertTrue(venues.any { it.indoor }, "some domes")
        assertTrue(venues.count { it.climate.isNotEmpty() } > venues.size / 2, "most stadiums have climate")
        val big = venues.maxBy { it.capacity }
        println("Biggest crowd: ${big.name} ${big.capacity}")
        assertTrue(big.capacity > 90_000)
    }

    /** Painted fields come from the data pack (not app code): the two famous colored fields, and every color parses. */
    @Test
    fun paintedFieldColorsLiveInTheDataPack() {
        fun turfOf(teamId: String): String? {
            val t = pack.teams.first { it.id == teamId }
            return DataPackLoader.venue(t.stadium, t.city)?.turfColor
        }
        assertEquals("#1F4FB8", turfOf("boise-state"))
        assertEquals("#138A8A", turfOf("coastal-carolina"))
        assertEquals(null, turfOf("ohio-state"))
        val colored = DataPackLoader.venues().mapNotNull { it.turfColor }
        assertEquals(2, colored.size, "only the famous painted fields")
        colored.forEach { assertTrue(Regex("#[0-9A-Fa-f]{6}").matches(it), "turf color $it parses as #RRGGBB") }
    }

    /** A whole real season: kickoff times and weather look like real college football. */
    @Test
    fun realSeasonConditionsLookRight() {
        if (DataPackLoader.venues().isEmpty()) return
        val c = com.pocketcoach.engine.season.SeasonEngine.newCareer(pack, com.pocketcoach.engine.season.CareerMode.PICK_ANY, "wisconsin",
            com.pocketcoach.engine.model.Role.HC, com.pocketcoach.engine.season.Difficulty.NORMAL, 42)
        val all = c.schedule.map { it to com.pocketcoach.engine.season.GameDay.conditions(c, it) }
        val night = all.count { it.second.kickoff == KickoffSlot.NIGHT }
        val known = all.count { it.second.kickoffLocal.isNotBlank() }
        val indoor = all.count { it.second.indoor }
        val wet = all.count { it.second.wet }
        val snow = all.count { it.second.sky == Sky.SNOW }
        println("${all.size} games: $known real kickoff times, $night night games, $indoor indoors, $wet wet, $snow snow")
        c.gamesFor("wisconsin").forEach { g ->
            val wx = com.pocketcoach.engine.season.GameDay.conditions(c, g)
            val crowd = com.pocketcoach.engine.season.GameDay.crowd(c, g, wx)
            println("  wk${g.week} ${g.awayId} at ${g.homeId}: ${wx.kickoffLocal} ${wx.kickoff} ${wx.summary()} | crowd ${crowd.base} ${crowd.reasons}")
        }
        assertTrue(known > all.size / 2, "most games have real kickoff times")
        assertTrue(night in all.size / 6..all.size * 2 / 3, "night games $night")
        assertTrue(indoor in 5..all.size / 8, "some dome games $indoor")
        assertTrue(snow < all.size / 20, "snow is rare in a regular season: $snow")
    }
}
