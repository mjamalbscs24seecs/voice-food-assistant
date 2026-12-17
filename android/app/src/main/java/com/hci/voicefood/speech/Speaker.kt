package com.hci.voicefood.speech

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Spoken feedback using Android text-to-speech. */
class Speaker(context: Context) {
    private var ready = false
    private var pending: String? = null
    var rate: Float = 1.0f

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        if (status == TextToSpeech.SUCCESS) {
            ready = true
            // Prefer an English (Pakistan/India) voice so names like "biryani" sound natural.
            val preferred = listOf(Locale("en", "PK"), Locale("en", "IN"), Locale.UK, Locale.US)
            for (loc in preferred) {
                val r = tts.isLanguageAvailable(loc)
                if (r >= TextToSpeech.LANG_AVAILABLE) {
                    tts.language = loc
                    break
                }
            }
            pending?.let { speak(it) }
            pending = null
        }
    }

    var lastSpoken: String = ""
        private set

    fun speak(text: String) {
        if (text.isBlank()) return
        lastSpoken = text
        if (!ready) {
            pending = text
            return
        }
        tts.setSpeechRate(rate)
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "reply")
    }

    fun repeatLast() = speak(lastSpoken)

    fun stop() {
        if (ready) tts.stop()
    }

    fun shutdown() {
        tts.stop()
        tts.shutdown()
    }
}
