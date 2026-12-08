package com.pocketcoach.app

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Reads the stadium PA or the radio call out loud with the phone's own text-to-speech voice (free, and it
 * works offline with the voices Android already has). Started only when a voice is switched on.
 */
class Announcer(private val context: Context) {
    private var tts: TextToSpeech? = null
    private var ready = false
    /** Only the newest line waits for the voice to start (one slot, so nothing piles up). */
    private var queued: Pair<String, Boolean>? = null
    /** Voice start-ups that failed; after a few the phone has no usable voice and lines are dropped. */
    private var failures = 0
    private var failedEarly = false

    /** Say [text]. [pa] = the booming stadium voice (slow, low); otherwise the quicker radio voice. A new line cuts off the old one. */
    fun say(text: String, pa: Boolean) {
        val spoken = forSpeech(text)
        if (spoken.isBlank()) return
        if (tts == null) {
            if (failures >= MAX_FAILURES) return
            failedEarly = false
            tts = TextToSpeech(context.applicationContext) { status -> onInit(status) }
            // With no engine at all Android answers inside the constructor, before tts is set.
            if (failedEarly) { tts?.shutdown(); tts = null; return }
        }
        if (!ready) { queued = spoken to pa; return }
        speakNow(spoken, pa)
    }

    private fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        if (ready) {
            tts?.language = Locale.US
            queued?.let { (t, p) -> speakNow(t, p) }
        } else {
            // No engine answered: let a later line try again, a few times at most.
            failures++
            if (tts == null) failedEarly = true else { tts?.shutdown(); tts = null }
        }
        queued = null
    }

    private fun speakNow(text: String, pa: Boolean) {
        val t = tts ?: return
        t.setPitch(if (pa) 0.82f else 1.05f)
        t.setSpeechRate(if (pa) 0.86f else 1.12f)
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "booth")
    }

    /** Stop talking now (game paused, app in the background, game closed); a line still waiting is dropped too. */
    fun stop() { queued = null; tts?.stop() }

    fun shutdown() {
        tts?.shutdown()
        tts = null
        ready = false
    }

    companion object {
        private const val MAX_FAILURES = 3

        /** The written call has stage directions such as (Crowd: "PENN STATE!"): read only the words the crowd yells. */
        fun forSpeech(text: String): String =
            text.replace(Regex("\\(Crowd: \"([^\"]*)\"\\)"), "$1").replace("…", "...").trim()
    }
}
