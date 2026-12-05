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
 * Game-day crowd and band, synthesized on the phone (no audio files, nothing to license).
 * The crowd is the HOME crowd: it roars for the home team's big plays and groans or goes quiet for the visitors'.
 * Noise rises on third downs and late in close games. The band plays short original riffs after scores,
 * plus a drum cadence between plays.
 */
class Sound(@Suppress("UNUSED_PARAMETER") context: Context) {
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
    private abstract class Voice { abstract fun next(): Float? }

    fun gameStart(userHome: Boolean) {
        this.userHome = userHome
        baseLevel = 0.28f
        tension = 0f
        start()
        events += Roar(1.0f, 2.5f)
        events += Band(Riffs.entrance, bandVolume)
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
        if (GameEvent.CROWD_SURGE in ev) events += Roar(1.0f, 3.5f)
        when {
            GameEvent.FALSE_START in ev -> if (homeGood) events += Roar(0.7f, 2f) else events += Boo(0.4f)
            GameEvent.TOUCHDOWN in ev -> if (homeGood) { events += Roar(1.0f, 4f); events += Band(Riffs.touchdown, bandVolume) } else events += Groan(0.6f)
            GameEvent.TURNOVER in ev -> if (homeGood) events += Roar(1.0f, 3.5f) else events += Groan(0.8f)
            GameEvent.FIELD_GOAL in ev -> if (homeGood) { events += Roar(0.7f, 2f); events += Band(Riffs.fieldGoal, bandVolume) } else events += Groan(0.35f)
            GameEvent.SACK in ev || GameEvent.BIG_HIT in ev -> if (homeGood) events += Roar(0.85f, 2.2f) else events += Groan(0.4f)
            GameEvent.BIG_PLAY in ev -> if (homeGood) events += Roar(0.8f, 2.5f) else events += Groan(0.5f)
            GameEvent.FIRST_DOWN in ev -> if (homeGood) events += Roar(0.45f, 1.4f)
            GameEvent.PENALTY in ev -> if (!homeGood) events += Boo(0.6f)
            GameEvent.INCOMPLETE in ev -> if (homeGood) events += Roar(0.3f, 1f)
            GameEvent.HALFTIME in ev -> events += Band(Riffs.fightSong, bandVolume)
            GameEvent.GAME_OVER in ev -> if (homeGood) { events += Roar(1f, 5f); events += Band(Riffs.fightSong, bandVolume) }
        }
    }

    /** A drum cadence while the offense huddles (home games only, when it's calm). */
    fun betweenPlays() {
        if (!enabled || !running || tension > 0.5f) return
        if (Random.nextInt(5) == 0) events += Band(Riffs.cadence, bandVolume * 0.7f)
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
        while (running) {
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
                var s = lp2 * level * murmur * 1.6f * crowdVolume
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
                    val v = it.next().next()
                    if (v == null) it.remove() else s += v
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
