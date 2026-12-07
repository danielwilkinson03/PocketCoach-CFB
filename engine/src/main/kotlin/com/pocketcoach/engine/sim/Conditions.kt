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
) {
    val wet get() = sky == Sky.RAIN || sky == Sky.DOWNPOUR || sky == Sky.SNOW
    val windy get() = windMph >= 15
    val cold get() = tempF <= 35
    val hot get() = tempF >= 88
    val highAltitude get() = elevationFt >= 4500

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
        return out
    }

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
        return GameConditions(
            sky = sky, tempF = temp, windMph = wind, windNorth = rng.nextBoolean(), indoor = false,
            turf = venue?.turf ?: false, elevationFt = venue?.elevationFt ?: 0, kickoff = slot, kickoffLocal = local,
            awayFromWarmClimate = warmAway, awayFromLowAltitude = lowAway,
        )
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
