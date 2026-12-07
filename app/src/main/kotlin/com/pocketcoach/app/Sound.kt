package com.pocketcoach.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.pocketcoach.engine.sim.GameEvent
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Game-day crowd and band. Real recordings ([SoundBank]: bundled free recordings plus any the player added
 * on the phone) are mixed into one live stream with the synthesized crowd, which still follows the game:
 * the crowd is the HOME crowd, it roars for the home team's big plays and groans or boos the visitors',
 * and it gets louder on third downs, late in close games and with the stadium pulse. The home band plays
 * the school's real fight song after scores when a recording exists (the visiting band plays theirs, quieter);
 * otherwise short original riffs. Anything without a recording falls back to the synthesized sound.
 */
class Sound(context: Context) {
    var crowdVolume = 0.8f
    var bandVolume = 0.7f
    var enabled = true

    private val rate = 22050
    private var track: AudioTrack? = null
    @Volatile private var running = false
    private var thread: Thread? = null

    // Crowd state (read by the audio thread).
    @Volatile private var baseLevel = 0.25f
    @Volatile private var tension = 0f
    private val events = ConcurrentLinkedQueue<Voice>()

    /** A sound in progress: returns one sample, or null when finished. */
    private abstract class Voice {
        @Volatile var done = false
        abstract fun next(): Float?
    }

    val bank = SoundBank(context)
    /** Recordings for the current game; null until loaded (the synthesized sound covers the first second or two). */
    @Volatile private var clips: SoundBank.GameClips? = null
    @Volatile private var clipsFor: Pair<String?, String?>? = null
    /** The band voice playing now, so a new song replaces it instead of playing on top. */
    @Volatile private var bandVoice: Voice? = null
    private var lastChantAt = 0L

    /** [homeId]/[awayId] pick each band's fight song and any sounds the player added for those schools. */
    fun gameStart(userHome: Boolean, homeId: String? = null, awayId: String? = null) {
        this.userHome = userHome
        baseLevel = 0.28f
        tension = 0f
        start()
        events += Roar(1.0f, 2.5f)
        if (clipsFor != homeId to awayId) {
            clips = null
            clipsFor = homeId to awayId
            Thread({
                val c = bank.load(homeId, awayId, rate)
                if (clipsFor == homeId to awayId) {
                    clips = c
                    if (running && c.homeFight != null) playBand(Clip(c.homeFight, bandVolume, maxSeconds = 30f, band = true))
                    else events += Band(Riffs.entrance, bandVolume)
                }
            }, "pc-sound-load").apply { isDaemon = true; start() }
        } else {
            val c = clips
            if (c?.homeFight != null) playBand(Clip(c.homeFight, bandVolume, maxSeconds = 30f, band = true)) else events += Band(Riffs.entrance, bandVolume)
        }
    }

    /** Drop the decoded recordings (several MB) once no game needs them. */
    fun unload() { clips = null; clipsFor = null }

    private fun playBand(v: Voice) {
        (bandVoice as? Clip)?.fadeOut()
        bandVoice = v
        events += v
    }

    /** The home band's fight song, or the visitors' (smaller and farther away) when they score. */
    private fun fightSong(homeScored: Boolean, seconds: Float, riff: List<Note>) {
        val c = clips
        val song = if (homeScored) c?.homeFight else c?.awayFight
        when {
            song != null -> playBand(Clip(song, if (homeScored) bandVolume else bandVolume * 0.4f, maxSeconds = seconds, band = true))
            homeScored -> playBand(Band(riff, bandVolume))
        }
    }

    private fun cheer(strength: Float, seconds: Float) {
        val c = clips
        val pool = if (strength >= 0.8f) c?.roars?.ifEmpty { c.cheers } else c?.cheers?.ifEmpty { c.roars }
        if (pool.isNullOrEmpty()) events += Roar(strength, seconds)
        else events += Clip(pool.random(), strength * 0.9f, maxSeconds = seconds + 1.5f, crowd = true)
    }

    private fun groan(strength: Float) {
        val g = clips?.groans
        if (g.isNullOrEmpty()) events += Groan(strength) else events += Clip(g.random(), strength, crowd = true)
    }

    private fun boo(strength: Float) {
        val b = clips?.boos
        if (b.isNullOrEmpty()) events += Boo(strength) else events += Clip(b.random(), strength, crowd = true)
    }

    /** A chant from the home stands: the player's own chants for this school first, then generic ones. */
    private fun chant(strength: Float) {
        val c = clips ?: return
        val now = System.currentTimeMillis()
        if (now - lastChantAt < 25_000) return
        val pool = c.homeChants.ifEmpty { c.genericChants }
        if (pool.isEmpty()) return
        lastChantAt = now
        events += Clip(pool.random(), strength, crowd = true)
    }

    private var userHome = true

    // Stadium pulse and weather (read by the audio thread).
    @Volatile private var pulse = 0.4f
    @Volatile private var hushed = false
    @Volatile private var rain = 0f
    @Volatile private var wind = 0f

    /** Live stadium pulse 0..1. The home crowd hushes while its own offense is at the line. */
    fun crowdPulse(level: Float, homeOffense: Boolean) {
        pulse = level.coerceIn(0f, 1f)
        hushed = homeOffense
        // The home crowd chants when its defense needs a stop.
        if (enabled && running && !homeOffense && tension >= 0.45f && Random.nextInt(3) == 0) chant(0.55f + pulse * 0.4f)
    }

    /** Weather bed: [rainLevel] 0..1 (drizzle to downpour), [windMph]. Indoors pass 0, 0. */
    fun weather(rainLevel: Float, windMph: Int) {
        rain = rainLevel.coerceIn(0f, 1f)
        wind = (windMph / 30f).coerceIn(0f, 1f)
    }

    /** Crowd level for the situation: 0 = calm, 1 = third down in a one-score fourth quarter. */
    fun situation(tension: Float) { this.tension = tension.coerceIn(0f, 1f) }

    /** React to a finished play. [userGood] = good for the user's team; the crowd cheers for the home side. */
    fun react(ev: Set<GameEvent>, userGood: Boolean) {
        if (!enabled || !running) return
        val homeGood = if (userHome) userGood else !userGood
        if (GameEvent.CROWD_SURGE in ev) cheer(1.0f, 3.5f)
        when {
            GameEvent.FALSE_START in ev -> if (homeGood) cheer(0.7f, 2f) else boo(0.4f)
            GameEvent.TOUCHDOWN in ev -> if (homeGood) { cheer(1.0f, 4f); fightSong(true, 25f, Riffs.touchdown) } else { groan(0.6f); fightSong(false, 18f, Riffs.touchdown) }
            GameEvent.TURNOVER in ev -> if (homeGood) cheer(1.0f, 3.5f) else groan(0.8f)
            GameEvent.FIELD_GOAL in ev -> if (homeGood) { cheer(0.7f, 2f); if (clips?.homeFight != null) fightSong(true, 10f, Riffs.fieldGoal) else playBand(Band(Riffs.fieldGoal, bandVolume)) } else groan(0.35f)
            GameEvent.SACK in ev || GameEvent.BIG_HIT in ev -> if (homeGood) cheer(0.85f, 2.2f) else groan(0.4f)
            GameEvent.BIG_PLAY in ev -> if (homeGood) cheer(0.8f, 2.5f) else groan(0.5f)
            GameEvent.FIRST_DOWN in ev -> if (homeGood) cheer(0.45f, 1.4f)
            GameEvent.PENALTY in ev -> if (!homeGood) boo(0.6f)
            GameEvent.INCOMPLETE in ev -> if (homeGood) cheer(0.3f, 1f)
            GameEvent.HALFTIME in ev -> fightSong(true, 60f, Riffs.fightSong)
            GameEvent.GAME_OVER in ev -> if (homeGood) { cheer(1f, 5f); fightSong(true, 60f, Riffs.fightSong) } else fightSong(false, 40f, Riffs.fightSong)
        }
    }

    /** A drum cadence while the offense huddles (home games only, when it's calm). */
    fun betweenPlays() {
        if (!enabled || !running || tension > 0.5f) return
        if (Random.nextInt(5) != 0 || bandVoice?.done == false) return
        val cad = clips?.cadences
        if (cad.isNullOrEmpty()) playBand(Band(Riffs.cadence, bandVolume * 0.7f))
        else playBand(Clip(cad.random(), bandVolume * 0.6f, maxSeconds = 9f, randomStart = true, band = true))
    }

    /** Bring the crowd back after the app returns to the foreground. */
    fun resumeBed() = start()

    fun stop() {
        running = false
        thread?.join(200)
        thread = null
        runCatching { track?.stop(); track?.release() }
        track = null
        events.clear()
        bandVoice = null
    }

    private fun start() {
        if (!enabled || running) return
        val minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val t = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(max(minBuf, rate / 5 * 2))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull() ?: return
        track = t
        running = true
        t.play()
        thread = Thread({ loop(t) }, "pc-crowd").apply { isDaemon = true; start() }
    }

    private fun loop(t: AudioTrack) {
        val buf = ShortArray(rate / 20)
        val active = mutableListOf<Voice>()
        var lp1 = 0f; var lp2 = 0f
        var level = 0f
        var murmurPhase = 0.0
        var r1 = 0f; var r2 = 0f; var w1 = 0f; var w2 = 0f
        var gustPhase = 0.0
        var rumblePhase = 0.0
        val rng = Random(7)
        var bedPos = 0
        var bedIdx = 0
        while (running) {
            val beds = clips?.beds.orEmpty()
            while (true) { active += events.poll() ?: break }
            for (i in buf.indices) {
                // Crowd bed: brown-ish noise with a slow murmur swell; louder with tension.
                // The stadium pulse sets how loud the bed is; a home offense at the line gets a hush.
                val pulseLift = pulse * 0.4f * (if (hushed) 0.35f else 1f)
                val target = ((baseLevel + tension * 0.45f) * (if (hushed) 0.7f else 1f) + pulseLift).coerceAtMost(1.0f)
                level += (target - level) * 0.00005f
                val white = rng.nextFloat() * 2f - 1f
                lp1 += (white - lp1) * 0.08f
                lp2 += (lp1 - lp2) * 0.25f
                murmurPhase += 2 * PI * 0.23 / rate
                val murmur = 0.8f + 0.2f * sin(murmurPhase).toFloat()
                var s: Float
                if (beds.isNotEmpty()) {
                    // Real crowd recording, looped with a one-second crossfade, its loudness following the game.
                    val bed = beds[bedIdx % beds.size]
                    if (bedPos >= bed.size) bedPos = 0
                    val fade = rate
                    var v = bed[bedPos] / 32768f
                    val tail = bed.size - fade
                    if (bedPos >= tail && tail > 0) {
                        val k = (bedPos - tail).toFloat() / fade
                        val next = beds[(bedIdx + 1) % beds.size]
                        v = v * (1f - k) + (next[(bedPos - tail).coerceAtMost(next.size - 1)] / 32768f) * k
                    }
                    bedPos++
                    if (bedPos >= bed.size) { bedIdx++; bedPos = fade.coerceAtMost(beds[bedIdx % beds.size].size - 1) }
                    // A little synthesized swell on top keeps big moments rising above the recording.
                    s = v * (0.35f + level * 1.1f) * crowdVolume + lp2 * level * level * murmur * 0.7f * crowdVolume
                } else {
                    s = lp2 * level * murmur * 1.6f * crowdVolume
                }
                // A deep rumble when the stands are shaking.
                if (pulse > 0.75f && !hushed) {
                    rumblePhase += 2 * PI * 42 / rate
                    s += sin(rumblePhase).toFloat() * (pulse - 0.75f) * 0.25f * crowdVolume
                }
                // Rain: bright hiss. Wind: low whoosh that gusts.
                if (rain > 0f) {
                    val wr = rng.nextFloat() * 2f - 1f
                    r1 += (wr - r1) * 0.6f
                    r2 = wr - r1
                    s += r2 * rain * 0.12f
                }
                if (wind > 0.25f) {
                    gustPhase += 2 * PI * 0.11 / rate
                    val gust = 0.5f + 0.5f * sin(gustPhase).toFloat()
                    val ww = rng.nextFloat() * 2f - 1f
                    w1 += (ww - w1) * 0.02f
                    w2 += (w1 - w2) * 0.05f
                    s += w2 * (wind - 0.25f) * gust * 2.2f
                }
                val it = active.iterator()
                while (it.hasNext()) {
                    val voice = it.next()
                    val v = voice.next()
                    if (v == null) { voice.done = true; it.remove() } else s += v
                }
                buf[i] = (s.coerceIn(-1f, 1f) * 30000).toInt().toShort()
            }
            if (t.write(buf, 0, buf.size) < 0) break
        }
    }

    // ---------- voices ----------

    /** Crowd roar: bright noise swelling in and fading out. */
    private inner class Roar(val strength: Float, val seconds: Float) : Voice() {
        private val total = (seconds * rate).toInt()
        private var n = 0
        private var a = 0f; private var b = 0f
        private val rng = Random(System.nanoTime())
        override fun next(): Float? {
            if (n >= total) return null
            val t = n.toFloat() / total
            val env = if (t < 0.12f) t / 0.12f else (1f - (t - 0.12f) / 0.88f).pow(1.6f)
            val w = rng.nextFloat() * 2f - 1f
            a += (w - a) * 0.35f
            b += (a - b) * 0.5f
            n++
            return b * env * strength * 0.75f * crowdVolume
        }
    }

    /** Groan: dull noise that falls in pitch, the "ohhh" of a stadium. */
    private inner class Groan(val strength: Float) : Voice() {
        private val total = (2.2f * rate).toInt()
        private var n = 0
        private var a = 0f
        private var ph = 0.0
        private val rng = Random(System.nanoTime())
        override fun next(): Float? {
            if (n >= total) return null
            val t = n.toFloat() / total
            val env = if (t < 0.1f) t / 0.1f else (1f - t)
            a += ((rng.nextFloat() * 2f - 1f) - a) * 0.05f
            ph += 2 * PI * (190 - 70 * t) / rate
            n++
            return (a * 1.4f + sin(ph).toFloat() * 0.06f) * env * strength * crowdVolume
        }
    }

    /** Boo: low vowel-like hum with noise. */
    private inner class Boo(val strength: Float) : Voice() {
        private val total = (1.8f * rate).toInt()
        private var n = 0
        private var ph = 0.0
        private var a = 0f
        private val rng = Random(System.nanoTime())
        override fun next(): Float? {
            if (n >= total) return null
            val t = n.toFloat() / total
            val env = min(1f, t * 6f) * (1f - t)
            ph += 2 * PI * (140 + 8 * sin(n / 900.0)) / rate
            a += ((rng.nextFloat() * 2f - 1f) - a) * 0.1f
            n++
            return (sin(ph).toFloat() * 0.12f + sin(ph * 2).toFloat() * 0.05f + a * 0.5f) * env * strength * crowdVolume
        }
    }

    /**
     * A recording. [crowd] clips follow the crowd volume, [band] clips the band volume (already in [vol]).
     * Plays up to [maxSeconds] and fades out over the last two seconds, or when replaced ([fadeOut]).
     */
    private inner class Clip(
        val data: ShortArray,
        val vol: Float,
        maxSeconds: Float = 0f,
        randomStart: Boolean = false,
        val crowd: Boolean = false,
        @Suppress("unused") val band: Boolean = false,
    ) : Voice() {
        private var pos = if (randomStart && maxSeconds > 0f && data.size > maxSeconds * rate * 1.5f)
            Random.nextInt((data.size - maxSeconds * rate).toInt()) else 0
        private val end = if (maxSeconds > 0f) min(data.size, pos + (maxSeconds * rate).toInt()) else data.size
        private val fadeLen = (if (maxSeconds > 0f && end < data.size) 2f else 0.05f) * rate
        @Volatile private var fadeFrom = -1
        private val attack = if (pos > 0) (0.3f * rate).toInt() else 1
        private val start = pos

        fun fadeOut() { if (fadeFrom < 0) fadeFrom = pos }

        override fun next(): Float? {
            if (pos >= end) return null
            var g = 1f
            val fromEnd = end - pos
            if (fromEnd < fadeLen) g = fromEnd / fadeLen
            if (pos - start < attack) g *= (pos - start).toFloat() / attack
            val ff = fadeFrom
            if (ff >= 0) {
                val k = 1f - (pos - ff) / (1.2f * rate)
                if (k <= 0f) return null
                g *= k
            }
            val v = data[pos++] / 32768f
            return v * g * vol * (if (crowd) crowdVolume else 1f)
        }
    }

    /** One note or drum hit of a riff. midi = 0 means rest; negative = drum (-1 kick, -2 snare). */
    data class Note(val midi: Int, val beats: Float)

    /** Brass-band riff synthesizer: sawtooth stack with a soft attack, plus drums. */
    private inner class Band(val notes: List<Note>, val vol: Float, val bpm: Float = 132f) : Voice() {
        private val beat = 60f / bpm * rate
        private var idx = 0
        private var n = 0
        private var len = (notes.firstOrNull()?.beats ?: 0f) * beat
        private var ph = 0.0
        private val rng = Random(3)
        override fun next(): Float? {
            if (idx >= notes.size) return null
            val note = notes[idx]
            val t = n / len
            var s = 0f
            when {
                note.midi > 0 -> {
                    val f = 440.0 * 2.0.pow((note.midi - 69) / 12.0)
                    ph += f / rate
                    val p = (ph % 1.0).toFloat()
                    val saw = 2f * p - 1f
                    val saw2 = 2f * ((ph * 1.005) % 1.0).toFloat() - 1f
                    val env = min(1f, n / (rate * 0.03f)) * (if (t > 0.85f) (1f - t) / 0.15f else 1f)
                    s = (saw * 0.6f + saw2 * 0.4f) * env * 0.16f
                }
                note.midi == -1 -> { // kick
                    val tt = n.toFloat() / rate
                    s = sin(2 * PI * (60 + 90 * exp(-tt * 30)) * tt).toFloat() * exp(-tt * 12).toFloat() * 0.5f
                }
                note.midi == -2 -> { // snare
                    val tt = n.toFloat() / rate
                    s = (rng.nextFloat() * 2f - 1f) * exp(-tt * 25).toFloat() * 0.3f
                }
            }
            n++
            if (n >= len) { idx++; n = 0; ph = 0.0; len = (notes.getOrNull(idx)?.beats ?: 0f) * beat }
            return s * vol
        }
    }

    /** Original riffs (not any school's real fight song). */
    object Riffs {
        private fun seq(vararg p: Pair<Int, Float>) = p.map { Note(it.first, it.second) }
        val touchdown = seq(67 to 0.5f, 72 to 0.5f, 76 to 0.5f, 79 to 1f, 76 to 0.5f, 79 to 1.5f, 0 to 0.5f, 72 to 0.5f, 74 to 0.5f, 76 to 0.5f, 77 to 0.5f, 79 to 2f)
        val fieldGoal = seq(72 to 0.5f, 76 to 0.5f, 79 to 0.5f, 84 to 1.5f)
        val entrance = seq(-1 to 0.5f, -1 to 0.5f, -2 to 0.5f, -1 to 0.5f, 60 to 1f, 64 to 1f, 67 to 1f, 72 to 2f)
        val fightSong = seq(
            67 to 0.75f, 69 to 0.25f, 71 to 0.5f, 72 to 0.5f, 74 to 0.5f, 72 to 0.5f, 71 to 1f,
            69 to 0.75f, 71 to 0.25f, 72 to 0.5f, 74 to 0.5f, 76 to 1f, 74 to 1f,
            72 to 0.5f, 74 to 0.5f, 76 to 0.5f, 77 to 0.5f, 79 to 1f, 76 to 0.5f, 72 to 0.5f, 74 to 1f, 72 to 2f,
        )
        val cadence = seq(-1 to 0.5f, -2 to 0.25f, -2 to 0.25f, -1 to 0.5f, -2 to 0.5f, -1 to 0.25f, -1 to 0.25f, -2 to 0.5f, -1 to 0.5f, -2 to 0.5f)
    }
}
