package com.prismtv.tv.keyboard

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

/**
 * Voice typing for the side keyboard's microphone (the launcher's Dictation): with the microphone allowed it listens
 * right in Prism TV (Android's speech recogniser, which on Android TV hears through the remote's microphone). Android
 * asks once for the microphone; without it, or if the recogniser cannot listen here, Android's own voice screen opens
 * and its words are typed. What is said is typed into the field and goes nowhere else; nothing is logged.
 *
 * Made with the activity (before it starts), as Android asks of its result callbacks.
 */
class Dictation(private val activity: ComponentActivity) {
    private var recognizer: SpeechRecognizer? = null
    private var heard: ((Heard) -> Unit)? = null
    private var usedScreen = false

    private val askMic = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) listen() else voiceScreen()
    }

    private val screen = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val text = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        heard?.invoke(if (text.isNullOrBlank()) Heard.Failed(MISSED) else Heard.Said(text))
    }

    private fun micAllowed(): Boolean =
        ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Starts listening (true) or stops and keeps what was heard so far (false). */
    fun dictate(on: Boolean, h: (Heard) -> Unit) {
        if (!on) {
            recognizer?.stopListening() ?: h(Heard.Stopped)
            return
        }
        heard = h
        usedScreen = false
        when {
            micAllowed() -> listen()
            // asked before and refused: Android's voice screen, which has its own way to the remote
            activity.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) -> voiceScreen()
            else -> runCatching { askMic.launch(Manifest.permission.RECORD_AUDIO) }.onFailure { voiceScreen() }
        }
    }

    private fun listen() {
        if (!SpeechRecognizer.isRecognitionAvailable(activity)) return voiceScreen()
        release()
        val r = runCatching { SpeechRecognizer.createSpeechRecognizer(activity) }.getOrNull() ?: return voiceScreen()
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { heard?.invoke(Heard.Listening) }
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    ?.takeIf { it.isNotBlank() }?.let { heard?.invoke(Heard.Partly(it)) }
            }

            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                release()
                heard?.invoke(if (text.isNullOrBlank()) Heard.Failed(MISSED) else Heard.Said(text))
            }

            override fun onError(error: Int) {
                release()
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> heard?.invoke(Heard.Failed(MISSED))
                    // the recogniser could not open the microphone or is not usable here: Android's own voice screen
                    // knows how to reach the remote
                    else -> if (!usedScreen) voiceScreen() else heard?.invoke(Heard.Failed(NOT_NOW))
                }
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, activity.packageName)
        heard?.invoke(Heard.Listening)
        runCatching { r.startListening(intent) }.onFailure {
            release()
            voiceScreen()
        }
    }

    private fun voiceScreen() {
        usedScreen = true
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Search for films, shows and people")
        try {
            screen.launch(intent)
        } catch (_: ActivityNotFoundException) {
            heard?.invoke(Heard.Failed("Voice typing isn’t available on this box."))
        } catch (_: RuntimeException) {
            heard?.invoke(Heard.Failed(NOT_NOW))
        }
    }

    /** The activity ends, or Search closes: the recogniser is let go. */
    fun release() {
        recognizer?.let { runCatching { it.destroy() } }
        recognizer = null
    }

    private companion object {
        const val MISSED = "Didn’t catch that. Press the microphone to try again."
        const val NOT_NOW = "Voice typing isn’t available right now."
    }
}
