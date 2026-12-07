package com.pocketcoach.engine.sim

import com.pocketcoach.engine.model.MonthClimate
import com.pocketcoach.engine.model.VenueInfo
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

@Serializable
enum class Sky(val label: String, val icon: String) {
    CLEAR("Clear", "☀"),
    CLOUDY("Cloudy", "☁"),
    RAIN("Rain", "🌧"),
    DOWNPOUR("Downpour", "⛈"),
    SNOW("Snow", "❄"),
    INDOORS("Indoors", "🏟"),
}

@Serializable
enum class KickoffSlot(val label: String) { NOON("Noon kickoff"), AFTERNOON("Afternoon kickoff"), NIGHT("Night game") }

/**
 * Game-day weather and setting. Everything here changes how plays go:
 * rain and snow make the ball slippery and the footing bad, wind knocks down deep balls and pushes kicks,
 * cold shortens kicks, heat and altitude wear players down, and night games make crowds louder.
 */
@Serializable
data class GameConditions(
    val sky: Sky = Sky.CLEAR,
    val tempF: Int = 68,
    val windMph: Int = 4,
    /** True when the wind blows toward the north end zone (the end the away team attacks in the 1st and 3rd quarters). */
    val windNorth: Boolean = true,
    val indoor: Boolean = false,
    val turf: Boolean = false,
    val elevationFt: Int = 0,
    val kickoff: KickoffSlot = KickoffSlot.AFTERNOON,
    /** Local kickoff time for display ("7:30 PM"), blank when unknown. */
    val kickoffLocal: String = "",
    /** Visiting team comes from a warm climate (cold games bother them more). */
    val awayFromWarmClimate: Boolean = false,
    /** Visiting team plays at low altitude (thin air tires them faster). */
    val awayFromLowAltitude: Boolean = true,
    /**
     * How the weather changes as the game goes on (rain moving in or clearing, wind picking up or shifting,
     * the temperature falling after dark), oldest first. Drawn before kickoff, so a saved game rebuilds exactly.
     */
    val shifts: List<WeatherShift> = emptyList(),
    /** Forecast chance (percent) that rain or snow starts during the game, for the pre-game card. */
    val precipChance: Int = 0,
    /** Forecast chance (percent) that rain or snow falling at kickoff stops before the end. */
    val clearChance: Int = 0,
) {
    val wet get() = sky == Sky.RAIN || sky == Sky.DOWNPOUR || sky == Sky.SNOW
    val windy get() = windMph >= 15
    val cold get() = tempF <= 35
    val hot get() = tempF >= 88
    val highAltitude get() = elevationFt >= 4500

    /** The weather [gameSeconds] into regulation (0..3600): kickoff weather with every shift so far applied. */
    fun at(gameSeconds: Int): GameConditions {
        val last = shifts.lastOrNull { it.atSecond <= gameSeconds } ?: return this
        return copy(sky = last.sky, tempF = last.tempF, windMph = last.windMph, windNorth = last.windNorth)
    }

    /** True when the weather is forecast to (or will) change during the game. */
    val changing get() = shifts.any { it.note.isNotEmpty() }

    /** Short line for score bars and cards: "☔ Rain · 44° · Wind 16 mph". */
    fun summary(): String {
        if (indoor) return "${Sky.INDOORS.icon} Indoors · ${tempF}°"
        val parts = mutableListOf("${sky.icon} ${sky.label}", "${tempF}°")
        if (windMph >= 6) parts += "Wind $windMph mph"
        return parts.joinToString(" · ")
    }

    /** Plain-English notes on what the conditions will do. */
    fun impacts(): List<String> {
        val out = mutableListOf<String>()
        if (indoor) {
            out += "Under a roof: no weather, and the noise has nowhere to go."
            return out
        }
        when (sky) {
            Sky.RAIN -> out += "Rain: slippery ball. More fumbles and drops, shorter passes are safer."
            Sky.DOWNPOUR -> out += "Downpour: the ball is a bar of soap. Expect fumbles, drops and sloppy footing. Run it."
            Sky.SNOW -> out += "Snow: bad footing and a cold, slick ball. Big plays dry up and kicks die."
            else -> {}
        }
        if (windMph >= 12) out += "Wind $windMph mph: deep balls wobble and kicks drift. It helps whoever has it at their back (teams switch ends each quarter)."
        if (tempF <= 25) out += "Bitter cold: kickers lose range and the ball is hard to hold."
        else if (cold) out += "Cold: kicks travel shorter."
        if (hot) out += "Heat: players tire faster. Rotate and rest your starters."
        if (highAltitude) out += "Altitude ${"%,d".format(elevationFt)} ft: kicks fly farther and visitors tire faster."
        if (turf && wet) out += "Artificial turf drains well: footing is better than on wet grass."
        if (kickoff == KickoffSlot.NIGHT) out += "Night game: the crowd is louder under the lights."
        forecast()?.let { out += it }
        return out
    }

    /** The forecast for later in the game (odds only, never what will actually happen). */
    fun forecast(): String? {
        if (indoor) return null
        val snowy = tempF <= 36
        return when {
            wet && clearChance >= 10 -> "Forecast: about ${roundTen(clearChance)}% chance the ${if (sky == Sky.SNOW) "snow" else "rain"} stops before the final whistle."
            !wet && precipChance >= 10 -> "Forecast: about ${roundTen(precipChance)}% chance of ${if (snowy) "snow" else "rain"} moving in during the game. Watch the sky and adjust."
            else -> null
        }
    }

    private fun roundTen(p: Int) = ((p + 5) / 10 * 10).coerceIn(10, 90)

    // ---------- effects on the play ----------

    /** Fumble chance multiplier for the team with the ball. */
    fun fumbleMult(offenseIsAway: Boolean): Double {
        if (indoor) return 1.0
        var m = when (sky) { Sky.RAIN -> 1.5; Sky.DOWNPOUR -> 1.8; Sky.SNOW -> 1.6; else -> 1.0 }
        if (tempF <= 25) m *= 1.15
        if (offenseIsAway && awayFromWarmClimate && cold) m *= 1.15
        return m
    }

    /** Taken off the completion chance (wet ball, numb hands). */
    fun catchPenalty(offenseIsAway: Boolean): Double {
        if (indoor) return 0.0
        var p = when (sky) { Sky.RAIN -> 0.035; Sky.DOWNPOUR -> 0.07; Sky.SNOW -> 0.045; else -> 0.0 }
        if (tempF <= 20) p += 0.015
        if (offenseIsAway && awayFromWarmClimate && cold) p += 0.01
        return p
    }

    /** Points off the quarterback's accuracy for a throw of [depth] yards. */
    fun accuracyPenalty(depth: Int): Double {
        if (indoor) return 0.0
        val deep = depth >= 15
        val wind = if (deep) max(0, windMph - 8) * 0.7 else max(0, windMph - 12) * 0.25
        val wet = when (sky) { Sky.RAIN -> if (deep) 3.0 else 1.5; Sky.DOWNPOUR -> if (deep) 6.0 else 3.0; Sky.SNOW -> if (deep) 4.0 else 2.0; else -> 0.0 }
        return wind + wet
    }

    /** Footing: scales breakaway runs and yards after the catch. */
    val footing: Double
        get() = if (indoor) 1.0 else when (sky) {
            Sky.RAIN -> if (turf) 0.98 else 0.95
            Sky.DOWNPOUR -> if (turf) 0.95 else 0.88
            Sky.SNOW -> if (turf) 0.92 else 0.86
            else -> 1.0
        }

    /** +1 when the offense has the wind at its back, -1 into it, 0 in overtime (one end) or indoors. */
    fun tailwind(offense: TeamSide, quarter: Int, overtime: Int): Int {
        if (indoor || windMph < 4 || overtime > 0) return 0
        val awayGoingNorth = quarter == 1 || quarter == 3
        val goingNorth = if (offense == TeamSide.AWAY) awayGoingNorth else !awayGoingNorth
        return if (goingNorth == windNorth) 1 else -1
    }

    /** Extra (or lost) field goal range in yards. */
    fun kickRange(tail: Int): Double {
        var r = tail * windMph * 0.35
        if (!indoor) {
            r -= max(0, 50 - tempF) / 8.0
            r -= when (sky) { Sky.RAIN -> 1.5; Sky.DOWNPOUR -> 3.0; Sky.SNOW -> 3.5; else -> 0.0 }
        }
        r += elevationFt / 1500.0
        return r
    }

    /** Extra spread on kicks (lower accuracy) from wind and rain. */
    val kickSpread: Double
        get() = if (indoor) 0.0 else windMph * 0.06 + (if (wet) 0.6 else 0.0)

    /** Extra punt distance in yards. */
    fun puntYards(tail: Int): Double {
        var y = tail * windMph * 0.45 + elevationFt / 1200.0
        if (!indoor) {
            y -= max(0, 45 - tempF) / 10.0
            if (wet) y -= 2.0
        }
        return y
    }

    /** How much faster players tire (1.0 = normal). Heat for everyone; thin air for visitors. */
    fun fatigueMult(defenseIsAway: Boolean): Double {
        var m = 1.0
        if (!indoor && tempF >= 85) m += (tempF - 80) / 40.0
        if (highAltitude && defenseIsAway && awayFromLowAltitude) m += 0.15
        return m
    }

    companion object {
        val INDOOR = GameConditions(sky = Sky.INDOORS, tempF = 72, windMph = 0, indoor = true)
    }
}

/**
 * One change in the weather during a game. [atSecond] counts game-clock seconds from kickoff (0..3600).
 * [note] is the line shown to the coach ("Rain starting to fall."); blank for small changes nobody would notice
 * (a degree or two, a puff of wind), which still count.
 */
@Serializable
data class WeatherShift(
    val atSecond: Int,
    val sky: Sky,
    val tempF: Int,
    val windMph: Int,
    val windNorth: Boolean,
    val note: String = "",
)

/** Builds game-day weather from a stadium's real local climate and the kickoff time. */
object Weather {
    private val warmStates = setOf("FL", "LA", "MS", "AL", "GA", "SC", "TX", "AZ", "HI", "CA")

    /** Rough local climate when a stadium's own record is missing (older saves, unknown sites). */
    private fun fallbackClimate(state: String, month: Int): MonthClimate {
        val zone = when (state) {
            "FL", "LA", "MS", "AL", "GA", "SC", "TX", "HI" -> 0
            "AZ", "NV", "NM", "CA" -> 1
            "WA", "OR" -> 2
            "CO", "UT", "WY", "ID", "MT" -> 3
            "OH", "MI", "IN", "IL", "WI", "MN", "IA", "NE", "KS", "MO", "ND", "SD" -> 4
            "NY", "PA", "MA", "CT", "NJ", "MD", "DE", "RI", "NH", "VT", "ME" -> 5
            else -> 6
        }
        val highs = arrayOf(
            intArrayOf(90, 88, 80, 71, 64, 63), intArrayOf(95, 92, 81, 67, 58, 58), intArrayOf(78, 72, 61, 51, 46, 46),
            intArrayOf(84, 76, 63, 49, 40, 40), intArrayOf(82, 76, 64, 50, 38, 33), intArrayOf(81, 75, 64, 53, 42, 37),
            intArrayOf(87, 82, 72, 61, 51, 48),
        )
        val idx = when (month) { 8 -> 0; 9 -> 1; 10 -> 2; 11 -> 3; 12 -> 4; else -> 5 }
        val high = highs[zone][idx]
        val rain = when (zone) { 1 -> 0.05; 2 -> if (month in 8..9) 0.12 else 0.4; else -> 0.22 }
        return MonthClimate(high, high - 20, rain, rain * 0.25, if (high < 42) 0.15 else 0.0, if (zone == 4 || zone == 3) 14 else 11)
    }

    /**
     * Weather for one game. Same inputs always give the same weather, so a saved game rebuilds exactly.
     * [kickoffUtc] is the real kickoff ("2026-09-05T19:00Z") when known; [date] is yyyy-mm-dd.
     */
    fun forGame(
        venue: VenueInfo?,
        homeState: String,
        date: String,
        kickoffUtc: String,
        seed: Long,
        awayState: String,
        awayElevationFt: Int,
        /** TV moved this game to prime time (the pregame show's pick): a night kickoff whatever the schedule said. */
        primeTime: Boolean = false,
    ): GameConditions {
        val rng = Random(seed xor 0x77EA7E5L)
        val month = date.takeIf { it.length >= 7 }?.substring(5, 7)?.toIntOrNull() ?: 10
        val (slot, local) = kickoffSlot(kickoffUtc, venue?.timezone.orEmpty(), rng)
            .let { if (primeTime && it.first != KickoffSlot.NIGHT) KickoffSlot.NIGHT to "7:30 PM" else it }
        val warmAway = awayState in warmStates
        val lowAway = awayElevationFt < 3000
        if (venue?.indoor == true) {
            return GameConditions.INDOOR.copy(kickoff = slot, kickoffLocal = local, turf = venue.turf, elevationFt = venue.elevationFt,
                awayFromWarmClimate = warmAway, awayFromLowAltitude = lowAway)
        }
        val cl = venue?.climate?.get(month.toString()) ?: venue?.climate?.get(nearestMonth(month).toString())
            ?: fallbackClimate(venue?.state?.ifBlank { homeState } ?: homeState, month)
        // Temperature at kickoff: near the daily high in the afternoon, cooler at noon and at night.
        val base = when (slot) {
            KickoffSlot.NOON -> cl.high - (cl.high - cl.low) * 0.2
            KickoffSlot.AFTERNOON -> cl.high - (cl.high - cl.low) * 0.05
            KickoffSlot.NIGHT -> cl.high - (cl.high - cl.low) * 0.45
        }
        val temp = (base + gauss(rng) * 7).roundToInt().coerceIn(-15, 110)
        val wind = (cl.wind * 0.6 + gauss(rng) * 4.5 + (if (rng.nextDouble() < 0.08) 8 else 0)).roundToInt().coerceIn(0, 35)
        val r = rng.nextDouble()
        val sky = when {
            r < cl.snow || (r < cl.rain && temp <= 33) -> if (temp <= 36) Sky.SNOW else Sky.RAIN
            r < cl.heavy -> Sky.DOWNPOUR
            r < cl.rain -> Sky.RAIN
            r < cl.rain + 0.25 -> Sky.CLOUDY
            else -> Sky.CLEAR
        }
        val start = GameConditions(
            sky = sky, tempF = temp, windMph = wind, windNorth = rng.nextBoolean(), indoor = false,
            turf = venue?.turf ?: false, elevationFt = venue?.elevationFt ?: 0, kickoff = slot, kickoffLocal = local,
            awayFromWarmClimate = warmAway, awayFromLowAltitude = lowAway,
        )
        // Its own dice, so adding in-game changes left every kickoff forecast as it was.
        return evolve(start, cl, Random(seed xor 0x5C1E5L))
    }

    /** Checkpoints every 5 game minutes (about every 15 to 20 real minutes of a 3.5-hour broadcast). */
    const val STEP_SECONDS = 300
    private const val STEPS = 3600 / STEP_SECONDS - 1

    /** Chance (0..1) that rain or snow starts during a game that kicks off dry. */
    fun startOdds(cl: MonthClimate): Double = (cl.rain * 0.42 + cl.snow * 0.2).coerceIn(0.0, 0.45)

    /** Per-checkpoint chance that falling rain or snow stops (about 45% over a game). */
    private const val STOP_STEP = 0.05

    /**
     * Rolls how the weather changes during the game, from the stadium's climate for that month.
     * Rain moves in about as often as the local climate says (a wet month in Seattle much more than October in
     * Tucson), showers often pass, downpours ease, wind drifts and sometimes switches direction, and it cools
     * off as the sun goes down. Rain turns to snow once it is cold enough.
     */
    fun evolve(start: GameConditions, cl: MonthClimate, rng: Random): GameConditions {
        if (start.indoor) return start
        val pStart = startOdds(cl)
        // Rain only starts out of clouds: clear skies cloud over first, then cloudy skies may open up.
        val cloudStep = 1 - Math.pow(1 - min(0.9, pStart * 1.6), 1.0 / STEPS)
        val rainStep = 1 - Math.pow(1 - min(0.9, pStart * 1.25), 1.0 / STEPS)
        val heavyShare = if (cl.rain > 0) (cl.heavy / cl.rain).coerceIn(0.0, 0.6) else 0.0
        val range = (cl.high - cl.low).coerceAtLeast(8)
        // How far the temperature moves from kickoff to the final whistle.
        val drift = when (start.kickoff) {
            KickoffSlot.NOON -> range * 0.08
            KickoffSlot.AFTERNOON -> -range * 0.32
            KickoffSlot.NIGHT -> -range * 0.18
        }
        var sky = start.sky
        var temp = start.tempF.toDouble()
        var wind = start.windMph.toDouble()
        var north = start.windNorth
        var shownTemp = start.tempF
        var shownWind = start.windMph
        val out = mutableListOf<WeatherShift>()
        for (step in 1..STEPS) {
            val notes = mutableListOf<String>()
            val before = sky
            val r = rng.nextDouble()
            val snowy = temp <= 34
            when (sky) {
                Sky.CLEAR -> if (r < cloudStep) { sky = Sky.CLOUDY; notes += "Clouds rolling in." }
                Sky.CLOUDY -> when {
                    r < rainStep * 1.6 -> {
                        sky = if (snowy) Sky.SNOW else Sky.RAIN
                        notes += if (snowy) "Snow starting to fall. Footing gets slick and kicks die." else "Rain starting to fall. The ball gets slick: watch the fumbles and drops."
                        wind += 3 + rng.nextDouble() * 5
                        temp -= 3
                    }
                    r > 1 - 0.035 -> { sky = Sky.CLEAR; notes += "Sun breaking through." }
                }
                Sky.RAIN -> when {
                    r < STOP_STEP -> { sky = Sky.CLOUDY; notes += "The rain has stopped." }
                    r < STOP_STEP + 0.12 * heavyShare -> { sky = Sky.DOWNPOUR; notes += "The rain picks up into a downpour. Hang onto the ball." }
                    snowy && temp <= 32 -> { sky = Sky.SNOW; notes += "The rain is turning to snow." }
                }
                Sky.DOWNPOUR -> when {
                    r < 0.06 -> { sky = Sky.CLOUDY; notes += "The storm has passed. The rain has stopped." }
                    r < 0.3 -> { sky = Sky.RAIN; notes += "The downpour eases to a steady rain." }
                }
                Sky.SNOW -> when {
                    r < STOP_STEP -> { sky = Sky.CLOUDY; notes += "The snow has stopped." }
                    temp >= 37 -> { sky = Sky.RAIN; notes += "The snow is turning to rain." }
                }
                Sky.INDOORS -> {}
            }
            temp += drift / STEPS + gauss(rng) * 0.8
            wind += (start.windMph - wind) * 0.15 + gauss(rng) * 1.8
            wind = wind.coerceIn(0.0, 38.0)
            if (wind >= 7 && rng.nextDouble() < 0.02) {
                north = !north
                notes += "The wind has switched directions."
            }
            val t = temp.roundToInt()
            val w = wind.roundToInt()
            if (abs(w - shownWind) >= 6 || (w >= 15) != (shownWind >= 15)) {
                if (abs(w - shownWind) >= 3) {
                    notes += if (w > shownWind) "Wind picking up: $w mph." else "Wind dying down: $w mph."
                    shownWind = w
                }
            }
            if (abs(t - shownTemp) >= 8 || (t <= 35) != (shownTemp <= 35) || (t <= 25) != (shownTemp <= 25)) {
                if (abs(t - shownTemp) >= 3) {
                    notes += if (t < shownTemp) "Temperature dropping: $t°." + (if (t <= 35) " Kicks come up shorter in the cold." else "") else "Warming up: $t°."
                    shownTemp = t
                }
            }
            val last = out.lastOrNull()
            if (sky != before || last == null || last.tempF != t || last.windMph != w || last.windNorth != north) {
                out += WeatherShift(step * STEP_SECONDS, sky, t, w, north, notes.joinToString(" "))
            }
        }
        val precip = if (start.wet) 0 else (pStart * 100).roundToInt()
        val clear = if (start.wet) ((1 - Math.pow(1 - STOP_STEP, STEPS.toDouble())) * 100).roundToInt() else 0
        return start.copy(shifts = out, precipChance = precip, clearChance = clear)
    }

    private fun nearestMonth(m: Int) = when (m) { in 2..7 -> 9; else -> m }

    private fun gauss(rng: Random): Double {
        val u1 = rng.nextDouble().coerceAtLeast(1e-9)
        val u2 = rng.nextDouble()
        return kotlin.math.sqrt(-2.0 * kotlin.math.ln(u1)) * kotlin.math.cos(2 * Math.PI * u2)
    }

    /** Local kickoff from the real UTC time; a likely slot when the time is unknown. */
    fun kickoffSlot(kickoffUtc: String, timezone: String, rng: Random): Pair<KickoffSlot, String> {
        val parsed = runCatching {
            val instant = java.time.Instant.parse(kickoffUtc.let { if (it.length == 17) it.dropLast(1) + ":00Z" else it })
            val zone = runCatching { java.time.ZoneId.of(timezone) }.getOrDefault(java.time.ZoneId.of("America/New_York"))
            instant.atZone(zone).toLocalTime()
        }.getOrNull()
        if (parsed == null || (parsed.hour == 0 && parsed.minute == 0) || (parsed.hour in 1..8)) {
            // Unknown or "time TBA": pick a realistic slot.
            val r = rng.nextDouble()
            return when {
                r < 0.27 -> KickoffSlot.NOON to ""
                r < 0.62 -> KickoffSlot.AFTERNOON to ""
                else -> KickoffSlot.NIGHT to ""
            }
        }
        val h = parsed.hour
        val slot = when {
            h < 14 -> KickoffSlot.NOON
            h < 17 || (h == 17 && parsed.minute < 30) -> KickoffSlot.AFTERNOON
            else -> KickoffSlot.NIGHT
        }
        val h12 = if (h % 12 == 0) 12 else h % 12
        val label = "%d:%02d %s".format(h12, parsed.minute, if (h < 12) "AM" else "PM")
        return slot to label
    }
}
