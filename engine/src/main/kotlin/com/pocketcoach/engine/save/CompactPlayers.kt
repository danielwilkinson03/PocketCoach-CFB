package com.pocketcoach.engine.save

import com.pocketcoach.engine.model.ClassYear
import com.pocketcoach.engine.model.DevTrait
import com.pocketcoach.engine.model.Player
import com.pocketcoach.engine.model.Position
import com.pocketcoach.engine.model.Ratings
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Saves a list of players as one short line each (then gzipped) instead of a full JSON object each, so the save can carry every
 * computer team's roster (about 11,000 players) without growing past a megabyte or so. Game-day state (energy,
 * injuries, morale, start streaks) is not kept: computer players start every season fresh.
 *
 * Line format: first|last|position|year|flags (1 = old redshirt mark, 2 = fifth-year senior)|state|potential|devTrait initial|height|weight|jersey|29 ratings, one character each.
 * Players get fresh ids when a roster is built, so none are kept.
 */
object CompactPlayers : KSerializer<List<Player>> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("CompactPlayers", PrimitiveKind.STRING)

    /** The lines, gzipped and base64-encoded into one string (about a third the size of the plain lines). */
    override fun serialize(encoder: Encoder, value: List<Player>) {
        if (value.isEmpty()) { encoder.encodeString(""); return }
        encoder.encodeString(pack(value.joinToString("\n", transform = ::encode)))
    }

    /**
     * The app saves the whole career after every tap and snap, but most computer rosters have not changed since the
     * last save. Building the plain lines is cheap; gzipping them is not, so the packed form of each recent roster text
     * is kept here (in memory only, never saved), keyed by the exact text. A roster that changed in any way gives a
     * different text and is packed afresh, so a save can never carry stale players, and the bytes written are exactly
     * what packing the text gives. Least recently used entries are dropped past [CACHE_MAX] (about 136 programs, each
     * with a roster and a signing class, plus room for the ones that changed since).
     */
    private const val CACHE_MAX = 400
    private val packed = object : LinkedHashMap<String, String>(512, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > CACHE_MAX
    }

    /** Off only in tests that compare against packing every roster afresh. */
    @Volatile internal var cacheEnabled: Boolean = true
    /** Rosters served from the cache since the last [clearCache] (for tests). */
    @Volatile internal var cacheHits: Int = 0
        private set

    internal fun clearCache() { synchronized(packed) { packed.clear(); cacheHits = 0 } }

    internal fun cacheSize(): Int = synchronized(packed) { packed.size }

    /** The roster text gzipped and base64-encoded, from the cache when this exact text was packed recently. */
    internal fun pack(text: String): String {
        val useCache = cacheEnabled
        if (useCache) synchronized(packed) { packed[text]?.let { cacheHits++; return it } }
        val bytes = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(bytes).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        val out = java.util.Base64.getEncoder().encodeToString(bytes.toByteArray())
        if (useCache) synchronized(packed) { packed[text] = out }
        return out
    }

    override fun deserialize(decoder: Decoder): List<Player> {
        val text = decoder.decodeString()
        if (text.isEmpty()) return emptyList()
        val raw = runCatching {
            java.util.zip.GZIPInputStream(java.io.ByteArrayInputStream(java.util.Base64.getDecoder().decode(text))).use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrDefault("")
        return raw.split('\n').filter { it.isNotEmpty() }.mapNotNull(::decode)
    }

    /** One character per rating (ratings run 15..99 in the game; anything outside is clamped). No quote, backslash or bar. */
    private val ALPHABET: String = (33..126).map { it.toChar() }.filter { it != '"' && it != '\\' && it != '|' }.joinToString("")
    private const val LOW = 15

    private fun ch(v: Int) = ALPHABET[(v.coerceIn(LOW, LOW + ALPHABET.length - 1)) - LOW]
    private fun num(c: Char) = ALPHABET.indexOf(c) + LOW

    fun encode(p: Player): String {
        val r = p.ratings
        val ratings = listOf(
            r.speed, r.acceleration, r.strength, r.agility, r.stamina, r.injury, r.awareness,
            r.throwPower, r.shortAccuracy, r.deepAccuracy, r.decisions,
            r.carrying, r.vision, r.elusiveness, r.catching, r.routeRunning, r.release, r.blocking,
            r.runBlock, r.passBlock, r.blockShedding, r.tackling, r.passRush, r.runStop,
            r.manCoverage, r.zoneCoverage, r.ballSkills, r.kickPower, r.kickAccuracy,
        ).map(::ch).joinToString("")
        return listOf(
            clean(p.firstName), clean(p.lastName), p.position.name, p.year.name, (if (p.redshirted) 1 else 0) + (if (p.fifthYear) 2 else 0),
            clean(p.homeState), p.potential, p.devTrait.name.first(), p.height, p.weight, p.jersey, ratings,
        ).joinToString("|")
    }

    fun decode(line: String): Player? = runCatching {
        val f = line.split('|', limit = 12)
        val v = f[11].map(::num)
        val r = Ratings(
            speed = v[0], acceleration = v[1], strength = v[2], agility = v[3], stamina = v[4], injury = v[5], awareness = v[6],
            throwPower = v[7], shortAccuracy = v[8], deepAccuracy = v[9], decisions = v[10],
            carrying = v[11], vision = v[12], elusiveness = v[13], catching = v[14], routeRunning = v[15], release = v[16], blocking = v[17],
            runBlock = v[18], passBlock = v[19], blockShedding = v[20], tackling = v[21], passRush = v[22], runStop = v[23],
            manCoverage = v[24], zoneCoverage = v[25], ballSkills = v[26], kickPower = v[27], kickAccuracy = v[28],
        )
        Player(
            id = 0, firstName = f[0], lastName = f[1], position = Position.valueOf(f[2]),
            year = ClassYear.valueOf(f[3]), redshirted = (f[4].toIntOrNull() ?: 0) and 1 != 0, fifthYear = (f[4].toIntOrNull() ?: 0) and 2 != 0, homeState = f[5], ratings = r, potential = f[6].toInt(),
            devTrait = DevTrait.entries.firstOrNull { it.name.first() == f[7].firstOrNull() } ?: DevTrait.NORMAL,
            height = f[8].toInt(), weight = f[9].toInt(), jersey = f[10].toInt(),
        )
    }.getOrNull()

    private fun clean(s: String) = s.replace('|', '/')
}
