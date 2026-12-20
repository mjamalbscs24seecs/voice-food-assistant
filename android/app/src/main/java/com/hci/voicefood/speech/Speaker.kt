package com.hci.voicefood.speech

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import kotlin.coroutines.resume

/** Spoken feedback using Android text-to-speech. */
class Speaker(context: Context) {
    private var ready = false
    private var pending: String? = null
    private var pendingDone: (() -> Unit)? = null
    var rate: Float = 1.0f

    private val main = Handler(Looper.getMainLooper())
    private var counter = 0
    private val callbacks = HashMap<String, () -> Unit>()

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
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) = finish(utteranceId)
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) = finish(utteranceId)
                override fun onStop(utteranceId: String?, interrupted: Boolean) = finish(utteranceId)
            })
            pending?.let { speak(it, pendingDone) }
            pending = null
            pendingDone = null
        }
    }

    private fun finish(id: String?) {
        val cb = synchronized(callbacks) { callbacks.remove(id ?: return) } ?: return
        main.post(cb)
    }

    var lastSpoken: String = ""
        private set

    /** Speaks [text]; [onDone] runs on the main thread when it finishes or is interrupted. */
    fun speak(text: String, onDone: (() -> Unit)? = null) {
        if (text.isBlank()) { onDone?.let { main.post(it) }; return }
        lastSpoken = text
        if (!ready) {
            pending = text
            pendingDone = onDone
            return
        }
        tts.setSpeechRate(rate)
        val id = "reply-${++counter}"
        if (onDone != null) synchronized(callbacks) { callbacks[id] = onDone }
        val r = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
        if (r != TextToSpeech.SUCCESS) finish(id)
    }

    /** Suspends until the sentence has been spoken. */
    suspend fun speakAndWait(text: String) = kotlinx.coroutines.suspendCancellableCoroutine<Unit> { cont ->
        speak(text) { if (cont.isActive) cont.resume(Unit) }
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
