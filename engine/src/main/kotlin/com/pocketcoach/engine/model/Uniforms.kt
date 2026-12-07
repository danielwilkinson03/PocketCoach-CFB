package com.pocketcoach.engine.model

import com.pocketcoach.engine.data.DataPackLoader
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.random.Random

/**
 * One real uniform combination a school wears (from datapack/uniforms.json): colors only, as 0xRRGGBB.
 * [index] 0 is the usual home set, 1 the usual road set, 2+ are alternates.
 */
@Serializable
data class Uniform(
    val teamId: String,
    val index: Int,
    val name: String,
    val helmet: Int,
    /** Center helmet stripe (or wings), or null for a plain shell. */
    val stripe: Int? = null,
    val jersey: Int,
    val numbers: Int,
    val pants: Int,
    val note: String = "",
) {
    /** A white or light jersey (the visitor's usual look). */
    val light: Boolean get() = TeamTheme.luminance(jersey) > 0.45
    val alternate: Boolean get() = index >= 2
    /** Stable id kept in saves: "<team>:<index>". */
    val id: String get() = "$teamId:$index"
}

/** Who wears what in one game. */
data class UniformMatchup(val home: Uniform, val away: Uniform)

/**
 * The real uniform sets of every school and the rules for choosing them before a game. Real college rule (NCAA
 * Rule 1-4-3): the visitors wear white unless the home team agrees otherwise, so the home team picks first and the
 * visitors must wear jerseys that clearly contrast with the home team's.
 */
object Uniforms {
    private val json = Json { ignoreUnknownKeys = true }

    private val pack: Map<String, List<Uniform>> by lazy { parse(DataPackLoader.text("uniforms.json")) }

    internal fun parse(text: String?): Map<String, List<Uniform>> {
        if (text == null) return emptyMap()
        val root = json.parseToJsonElement(text).jsonObject
        val shared = colors(root["colors"] as? JsonObject)
        val teams = root["teams"]?.jsonObject ?: return emptyMap()
        return teams.mapValues { (id, el) ->
            val t = el.jsonObject
            val pal = shared + colors(t["colors"] as? JsonObject)
            fun c(word: String): Int = (if (word.startsWith("#")) TeamTheme.parse(word) else pal[word])
                ?: error("uniforms.json: unknown color '$word' for $id")
            (t["sets"] as JsonArray).mapIndexed { i, s ->
                val a = s.jsonArray.map { it.jsonPrimitive.content }
                val helmet = a[1].split("/")
                Uniform(
                    teamId = id, index = i, name = a[0], helmet = c(helmet[0]), stripe = helmet.getOrNull(1)?.let(::c),
                    jersey = c(a[2]), numbers = c(a[3]), pants = c(a[4]), note = a.getOrElse(5) { "" },
                )
            }
        }
    }

    private fun colors(o: JsonObject?): Map<String, Int> =
        o?.mapValues { (_, v) -> TeamTheme.parse(v.jsonPrimitive.content) ?: 0 } ?: emptyMap()

    /** Every set a school wears; schools missing from the pack (FCS opponents) get a plain home and road set from their colors. */
    fun forTeam(info: TeamInfo): List<Uniform> = pack[info.id] ?: generated(info)

    fun hasRealSets(teamId: String): Boolean = teamId in pack

    fun byId(info: TeamInfo, id: String?): Uniform? = id?.let { want -> forTeam(info).firstOrNull { it.id == want } }

    private fun generated(info: TeamInfo): List<Uniform> {
        val p = TeamTheme.parse(info.primaryColor) ?: 0x5A6274
        val s = TeamTheme.parse(info.secondaryColor) ?: 0xFFFFFF
        val onP = if (TeamTheme.contrast(p, 0xFFFFFF) >= 2.5) 0xFFFFFF else s
        return listOf(
            Uniform(info.id, 0, "Home", p, null, p, onP, 0xFFFFFF),
            Uniform(info.id, 1, "Road", p, null, 0xFFFFFF, p, p),
        )
    }

    /** Jerseys too alike for officials and fans to tell apart (both dark, or both light). */
    fun clash(a: Uniform, b: Uniform): Boolean {
        if (a.light != b.light) return false
        return TeamTheme.contrast(a.jersey, b.jersey) < 2.2
    }

    /** The visitor's sets that are allowed against the home team's choice. */
    fun legalAgainst(info: TeamInfo, other: Uniform): List<Uniform> = forTeam(info).filter { !clash(it, other) }

    /** What the game means for the computer's choice of an alternate. */
    data class Occasion(val night: Boolean = false, val rivalry: Boolean = false, val bigGame: Boolean = false, val postseason: Boolean = false, val blackout: Boolean = false)

    /**
     * The home team's choice. Most weeks it is the usual home set; schools with real alternates break one out now and
     * then, more often for night games, rivalries and big games. Seeded, so the same game always gets the same look.
     */
    fun homePick(info: TeamInfo, seed: Long, occasion: Occasion = Occasion()): Uniform {
        val sets = forTeam(info)
        val rng = Random(seed xor info.id.hashCode().toLong())
        val alts = sets.filter { it.alternate }
        // Schools with many alternates (Oregon, Oklahoma State) wear them far more than traditional ones.
        var chance = 0.06 * alts.size
        if (occasion.night) chance += 0.10
        if (occasion.rivalry || occasion.bigGame) chance += 0.12
        if (occasion.postseason) chance += 0.08
        val dark = alts.filter { !it.light && TeamTheme.luminance(it.jersey) < 0.03 }
        // The fans' Blackout: the team usually dresses for it too.
        if (occasion.blackout && dark.isNotEmpty() && rng.nextDouble() < 0.75) return dark.random(rng)
        if (alts.isNotEmpty() && rng.nextDouble() < chance.coerceAtMost(0.6)) {
            // A blackout looks best under the lights.
            return if (occasion.night && dark.isNotEmpty() && rng.nextBoolean()) dark.random(rng) else alts.random(rng)
        }
        return sets[0]
    }

    /** The visitor's choice: the usual road set, or the closest legal set when it would clash (at LSU, visitors wear color). */
    fun awayPick(info: TeamInfo, home: Uniform): Uniform {
        val sets = forTeam(info)
        val road = sets.getOrElse(1) { sets[0] }
        if (!clash(road, home)) return road
        return sets.firstOrNull { !clash(it, home) && !it.alternate } ?: sets.firstOrNull { !clash(it, home) } ?: road
    }

    /** Both teams' looks when the computer chooses for both. */
    fun matchup(home: TeamInfo, away: TeamInfo, seed: Long, occasion: Occasion = Occasion()): UniformMatchup {
        val h = homePick(home, seed, occasion)
        return UniformMatchup(h, awayPick(away, h))
    }

    /**
     * Looks for a game where the user picked set [userSet] (-1 = usual) for the side [userHome]. The home team always
     * chooses first; a visitor's pick that clashes falls back to a legal set.
     */
    fun forGame(home: TeamInfo, away: TeamInfo, userHome: Boolean, userSet: Int, seed: Long, occasion: Occasion = Occasion()): UniformMatchup {
        return if (userHome) {
            val h = forTeam(home).getOrNull(userSet) ?: forTeam(home)[0]
            UniformMatchup(h, awayPick(away, h))
        } else {
            val h = homePick(home, seed, occasion)
            UniformMatchup(h, replyToHome(away, h, forTeam(away).getOrNull(userSet)))
        }
    }

    /** The visiting school's best reply to whatever the home team wears. */
    fun replyToHome(away: TeamInfo, home: Uniform, wanted: Uniform?): Uniform =
        wanted?.takeIf { !clash(it, home) } ?: awayPick(away, home)

    /** "crimson helmet, white jersey, white pants" in plain words. */
    fun describe(u: Uniform): String = buildString {
        append(colorName(u.helmet)).append(" helmet, ")
        append(colorName(u.jersey)).append(" jersey, ")
        append(colorName(u.pants)).append(" pants")
    }

    /** A plain word for a color, for text descriptions. */
    fun colorName(c: Int): String {
        val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
        val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
        return when {
            mx > 225 && mn > 215 -> "white"
            mx < 45 -> "black"
            mx - mn < 28 -> if (mx > 150) "silver" else "gray"
            r >= g && r >= b && g > 140 && b < 120 && r > 180 -> if (g > 190) "yellow" else "gold"
            r > 160 && g in 70..140 && b < 80 -> "orange"
            r >= g && r >= b -> if (b > 90 && r < 140) "maroon" else if (r < 130) "maroon" else "red"
            g >= r && g >= b -> "green"
            r > 90 && b > 90 && g < 80 -> "purple"
            b > 150 && g > 150 -> "light blue"
            b >= r && b >= g -> if (mx < 110) "navy" else "blue"
            else -> "colored"
        }
    }
}
