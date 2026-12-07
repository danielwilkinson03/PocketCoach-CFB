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
    private var queued: Pair<String, Boolean>? = null

    /** Say [text]. [pa] = the booming stadium voice (slow, low); otherwise the quicker radio voice. A new line cuts off the old one. */
    fun say(text: String, pa: Boolean) {
        val spoken = forSpeech(text)
        if (spoken.isBlank()) return
        if (tts == null) {
            tts = TextToSpeech(context.applicationContext) { status ->
                ready = status == TextToSpeech.SUCCESS
                if (ready) {
                    tts?.language = Locale.US
                    queued?.let { (t, p) -> speakNow(t, p) }
                }
                queued = null
            }
        }
        if (!ready) { queued = spoken to pa; return }
        speakNow(spoken, pa)
    }

    private fun speakNow(text: String, pa: Boolean) {
        val t = tts ?: return
        t.setPitch(if (pa) 0.82f else 1.05f)
        t.setSpeechRate(if (pa) 0.86f else 1.12f)
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "booth")
    }

    fun stop() { tts?.stop() }

    fun shutdown() {
        tts?.shutdown()
        tts = null
        ready = false
    }

    companion object {
        /** The written call has stage directions such as (Crowd: "PENN STATE!"): read only the words the crowd yells. */
        fun forSpeech(text: String): String =
            text.replace(Regex("\\(Crowd: \"([^\"]*)\"\\)"), "$1").replace("…", "...").trim()
    }
}
