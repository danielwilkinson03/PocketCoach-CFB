package com.pocketcoach.engine

import com.pocketcoach.engine.data.DataPackLoader
import com.pocketcoach.engine.model.MonthClimate
import com.pocketcoach.engine.sim.GameAction
import com.pocketcoach.engine.sim.GameConditions
import com.pocketcoach.engine.sim.GameEvent
import com.pocketcoach.engine.sim.GameSetup
import com.pocketcoach.engine.sim.GameSim
import com.pocketcoach.engine.sim.KickoffSlot
import com.pocketcoach.engine.sim.PlayKind
import com.pocketcoach.engine.sim.PlayMode
import com.pocketcoach.engine.sim.Sky
import com.pocketcoach.engine.sim.TeamFactory
import com.pocketcoach.engine.sim.TeamSide
import com.pocketcoach.engine.sim.Weather
import com.pocketcoach.engine.sim.WeatherShift
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Weather that changes during a game: realistic odds, same every time for a saved game, and it reaches the plays. */
class WeatherChangeTest {
    private val wetOctober = MonthClimate(high = 62, low = 46, rain = 0.30, heavy = 0.08, snow = 0.0, wind = 12)
    private val desert = MonthClimate(high = 88, low = 62, rain = 0.03, heavy = 0.005, snow = 0.0, wind = 9)
    private val lateNovemberNorth = MonthClimate(high = 40, low = 26, rain = 0.22, heavy = 0.03, snow = 0.12, wind = 15)

    private fun roll(start: GameConditions, cl: MonthClimate, seed: Long) = Weather.evolve(start, cl, Random(seed))

    private fun share(n: Int, f: (Int) -> Boolean) = (0 until n).count(f).toDouble() / n

    @Test
    fun rainMovesInAboutAsOftenAsTheClimateSays() {
        val dry = GameConditions(sky = Sky.CLEAR, tempF = 60, windMph = 8)
        val cloudy = dry.copy(sky = Sky.CLOUDY)
        val wet = share(4000) { i -> roll(if (i % 2 == 0) dry else cloudy, wetOctober, i.toLong()).shifts.any { it.sky == Sky.RAIN || it.sky == Sky.DOWNPOUR } }
        val arid = share(4000) { i -> roll(dry, desert, i.toLong()).shifts.any { it.sky == Sky.RAIN || it.sky == Sky.DOWNPOUR } }
        println("rain moves in: wet month ${"%.3f".format(wet)} (odds ${Weather.startOdds(wetOctober)}), desert ${"%.3f".format(arid)}")
        assertTrue(wet in 0.07..0.2, "rain moved in during $wet of games in a wet month")
        assertTrue(arid < 0.03, "rain moved in during $arid of desert games")
    }

    @Test
    fun showersOftenPassAndDownpoursEase() {
        val rain = GameConditions(sky = Sky.RAIN, tempF = 55, windMph = 10)
        val stops = share(3000) { i -> roll(rain, wetOctober, i.toLong()).at(3600).sky.let { it == Sky.CLOUDY || it == Sky.CLEAR } }
        val storm = GameConditions(sky = Sky.DOWNPOUR, tempF = 55, windMph = 14)
        val eases = share(3000) { i -> roll(storm, wetOctober, i.toLong()).at(3600).sky != Sky.DOWNPOUR }
        println("rain stopped by the end: ${"%.3f".format(stops)}, downpour eased: ${"%.3f".format(eases)}")
        assertTrue(stops in 0.25..0.6, "rain stopped in $stops of games")
        assertTrue(eases > 0.8, "downpour eased in $eases of games")
    }

    @Test
    fun coldRainTurnsToSnowAndItCoolsAfterDark() {
        val cold = GameConditions(sky = Sky.CLOUDY, tempF = 36, windMph = 12, kickoff = KickoffSlot.AFTERNOON)
        val snowed = share(3000) { i -> roll(cold, lateNovemberNorth, i.toLong()).shifts.any { it.sky == Sky.SNOW } }
        val warm = GameConditions(sky = Sky.CLEAR, tempF = 70, windMph = 6, kickoff = KickoffSlot.AFTERNOON)
        val avgDrop = (0 until 500).map { i -> 70 - roll(warm, wetOctober, i.toLong()).at(3600).tempF }.average()
        println("snow moved in: ${"%.3f".format(snowed)}, afternoon cooled ${"%.1f".format(avgDrop)} degrees")
        assertTrue(snowed > 0.04, "snow in $snowed of cold games")
        assertTrue(avgDrop in 2.0..9.0, "afternoon game cooled $avgDrop degrees")
    }

    @Test
    fun windDriftsAndSometimesSwitches() {
        val breezy = GameConditions(sky = Sky.CLEAR, tempF = 60, windMph = 14)
        val switched = share(3000) { i -> roll(breezy, wetOctober, i.toLong()).shifts.any { "switched" in it.note } }
        println("wind switched: ${"%.3f".format(switched)}")
        assertTrue(switched in 0.05..0.35, "wind switched in $switched of games")
        assertEquals(GameConditions.INDOOR, roll(GameConditions.INDOOR, wetOctober, 1L), "no weather under a roof")
    }

    @Test
    fun sameGameSameWeather() {
        val a = Weather.forGame(null, "OR", "2026-10-17", "", 42L, "CA", 0)
        val b = Weather.forGame(null, "OR", "2026-10-17", "", 42L, "CA", 0)
        assertEquals(a, b)
    }

    private val pack = DataPackLoader.load()

    private fun setup(wx: GameConditions, seed: Long = 9L): GameSetup {
        val home = TeamFactory.aiTeam(pack.teams.first { it.id == "ohio-state" }, 1L, 2026, idBase = 100_000)
        val away = TeamFactory.aiTeam(pack.teams.first { it.id == "michigan" }, 1L, 2026, idBase = 200_000)
        return GameSetup(home, away, TeamSide.HOME, false, false, false, PlayMode.QUICK_SIM, seed, conditions = wx)
    }

    @Test
    fun theGameFeelsTheChange() {
        val start = GameConditions(sky = Sky.CLEAR, tempF = 58, windMph = 5)
        val wx = start.copy(shifts = listOf(
            WeatherShift(1500, Sky.RAIN, 55, 12, true, "Rain starting to fall."),
            WeatherShift(2700, Sky.DOWNPOUR, 52, 16, true, "The rain picks up into a downpour."),
        ))
        val g = GameSim(setup(wx))
        assertEquals(Sky.CLEAR, g.conditions.sky)
        var sawRain = false
        while (!g.isOver) {
            g.simNext(false)
            if (g.quarter == 2 && g.conditions.sky == Sky.RAIN) sawRain = true
        }
        assertTrue(sawRain, "rain arrived in the 2nd quarter")
        assertEquals(Sky.DOWNPOUR, g.conditions.sky)
        val notes = g.plays.filter { GameEvent.WEATHER in it.events }
        assertEquals(2, notes.size)
        assertTrue(notes.all { it.kind == PlayKind.PERIOD && it.text.startsWith("Weather:") })
        assertTrue(g.log.any { "Rain starting to fall" in it })
    }

    @Test
    fun aSavedGameRebuildsWithTheSameWeather() {
        val wx = Weather.evolve(GameConditions(sky = Sky.CLOUDY, tempF = 50, windMph = 12), wetOctober.copy(rain = 0.9), Random(3))
        assertTrue(wx.changing)
        val g = GameSim(setup(wx, seed = 77L))
        repeat(90) { if (!g.isOver) g.simNext(false) }
        val again = GameSim.Replay.replay(setup(wx, seed = 77L), g.actions.toList())
        assertEquals(g.conditions, again.conditions)
        assertEquals(g.log, again.log)
        assertEquals(null, again.takeWeatherNews(), "old weather news isn't shown again after loading")
        assertNotEquals(wx.at(0), wx.at(3600))
    }
}
