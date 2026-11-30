package com.udai.agent

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * In-app voice input (v2): listens inside the app itself instead of opening
 * Google's external speech popup like v1 did.
 */
class SpeechController(
    ctx: Context,
    private val onPartial: (String) -> Unit,
    private val onFinal: (String) -> Unit,
    private val onError: (String) -> Unit,
    private val onListeningChange: (Boolean) -> Unit
) {
    private var recognizer: SpeechRecognizer? = null
    private var listening = false

    private val appCtx: Context = ctx.applicationContext

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(appCtx)

    fun start(lang: String) {
        if (listening) { stop(); return }
        if (!isAvailable()) {
            onError("Is phone par voice recognition uplabdh nahi hai — text likh do.")
            return
        }
        destroyInternal()
        val sr = SpeechRecognizer.createSpeechRecognizer(appCtx)
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                listening = true
                onListeningChange(true)
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                listening = false
                onListeningChange(false)
            }
            override fun onError(error: Int) {
                listening = false
                onListeningChange(false)
                onError(
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH -> "Sun nahi paya — phir se bolo."
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Kuch suna nahi — phir se bolo."
                        SpeechRecognizer.ERROR_AUDIO -> "Mic mein dikkat hai."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            "Voice ke liye internet chahiye."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                            "Mic ki permission chahiye."
                        else -> "Voice input fail ho gaya — text likh do."
                    }
                )
            }
            override fun onResults(results: Bundle?) {
                listening = false
                onListeningChange(false)
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                if (!text.isNullOrBlank()) onFinal(text) else onError("Sun nahi paya — phir se bolo.")
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                if (!text.isNullOrBlank()) onPartial(text)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (lang == "en") "en-IN" else "hi-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            // Pause fix (v3.0): beech mein ruk kar bolne par recognizer turant
            // band ho jata tha. Ab ~3 second ki khamoshi tak sunta rahega.
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 800L)
        }
        try {
            sr.startListening(intent)
        } catch (e: Exception) {
            onError("Voice input shuru nahi ho paya — text likh do.")
        }
    }

    fun stop() {
        try { recognizer?.stopListening() } catch (e: Exception) { }
        listening = false
        onListeningChange(false)
    }

    private fun destroyInternal() {
        try { recognizer?.destroy() } catch (e: Exception) { }
        recognizer = null
    }

    fun destroy() {
        destroyInternal()
        listening = false
    }
}
