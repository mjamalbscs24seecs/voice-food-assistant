package com.hci.voicefood.speech

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Wraps Android's SpeechRecognizer. Audio is handled by the system recognizer;
 * the app never records or stores audio itself. Must be used from the main thread.
 */
class SpeechController(private val context: Context) {

    /** Smoothed microphone level from 0 to 1, drives the waveform. */
    var level by mutableFloatStateOf(0f)
        private set

    /** Words recognized so far while the user is still speaking. */
    var partial by mutableStateOf("")
        private set

    private var recognizer: SpeechRecognizer? = null

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun start(
        languageTag: String,
        onReady: () -> Unit,
        onResult: (String) -> Unit,
        onError: (code: Int, message: String) -> Unit,
    ) {
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { recognizer = it }
        partial = ""
        level = 0f
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = onReady()
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {
                // rmsdB is roughly -2 (silence) to 10 (loud speech).
                val target = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                level = level * 0.6f + target * 0.4f
            }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                level = 0f
            }
            override fun onError(error: Int) {
                level = 0f
                onError(error, messageFor(error))
            }
            override fun onResults(results: Bundle?) {
                level = 0f
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (text.isBlank()) onError(SpeechRecognizer.ERROR_NO_MATCH, messageFor(SpeechRecognizer.ERROR_NO_MATCH))
                else onResult(text)
            }
            override fun onPartialResults(partialResults: Bundle?) {
                partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }
        r.startListening(intent)
    }

    /** Stop listening and process what was heard so far. */
    fun stop() {
        recognizer?.stopListening()
    }

    /** Stop listening and discard. */
    fun cancel() {
        recognizer?.cancel()
        level = 0f
    }

    fun destroy() {
        recognizer?.destroy()
        recognizer = null
    }

    companion object {
        fun messageFor(code: Int): String = when (code) {
            SpeechRecognizer.ERROR_NO_MATCH -> "Sorry, I didn't catch that. Please try again."
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I didn't hear anything. Tap the microphone and speak."
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                "Speech recognition needs an internet connection."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is needed for voice ordering."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "The recognizer is busy. Please try again."
            SpeechRecognizer.ERROR_AUDIO -> "There was a problem with the microphone."
            else -> "Voice input stopped. Please try again."
        }
    }
}
