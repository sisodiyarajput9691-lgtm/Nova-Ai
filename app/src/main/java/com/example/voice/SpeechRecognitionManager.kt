package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.example.ai.LanguageDetector
import com.example.data.local.LanguageMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val TAG = "SpeechRecognitionMgr"

class SpeechRecognitionManager(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun startListening(
        languageMode: LanguageMode,
        onPartial: (String) -> Unit,
        onFinalResult: (String) -> Unit,
        onError: (String, Boolean) -> Unit
    ) {
        mainHandler.post {
            if (!isAvailable()) {
                _isListening.value = false
                onError("Speech recognition service is not installed or unavailable on this device. You can use text chat anytime.", false)
                return@post
            }

            try {
                destroyInternal()
                val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
                speechRecognizer = recognizer

                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        _isListening.value = true
                        _partialTranscript.value = ""
                    }

                    override fun onBeginningOfSpeech() {
                        _isListening.value = true
                    }

                    override fun onRmsChanged(rmsdB: Float) {
                        val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                        _rmsLevel.value = normalized
                    }

                    override fun onBufferReceived(buffer: ByteArray?) = Unit

                    override fun onEndOfSpeech() {
                        _isListening.value = false
                        _rmsLevel.value = 0f
                    }

                    override fun onError(error: Int) {
                        _isListening.value = false
                        _rmsLevel.value = 0f
                        val (message, recoverable) = mapSpeechError(error)
                        Log.w(TAG, "SpeechRecognizer error=$error ($message)")
                        onError(message, recoverable)
                    }

                    override fun onResults(results: Bundle?) {
                        _isListening.value = false
                        _rmsLevel.value = 0f
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val text = matches?.firstOrNull()?.trim().orEmpty()
                        if (text.isNotEmpty()) {
                            _partialTranscript.value = text
                            onFinalResult(text)
                        } else {
                            onError("I didn't catch that. Tap the orb or speak again.", true)
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val partial = matches?.firstOrNull()?.trim().orEmpty()
                        if (partial.isNotEmpty()) {
                            _partialTranscript.value = partial
                            onPartial(partial)
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })

                val localeTag = LanguageDetector.recognitionLocaleFor(languageMode)
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L)
                    // Support bilingual Hindi + English hints when supported by the system recognizer
                    putExtra("android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES", arrayOf("hi-IN", "en-IN"))
                }

                recognizer.startListening(intent)
                _isListening.value = true
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start speech recognizer", e)
                _isListening.value = false
                onError(e.localizedMessage ?: "Unable to start microphone listening.", false)
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            runCatching { speechRecognizer?.stopListening() }
            _isListening.value = false
            _rmsLevel.value = 0f
        }
    }

    fun cancel() {
        mainHandler.post {
            runCatching { speechRecognizer?.cancel() }
            _isListening.value = false
            _rmsLevel.value = 0f
        }
    }

    fun release() {
        mainHandler.post {
            destroyInternal()
        }
    }

    private fun destroyInternal() {
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
        _isListening.value = false
        _rmsLevel.value = 0f
    }

    private fun mapSpeechError(code: Int): Pair<String, Boolean> = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error. Check if another app is using the mic." to false
        SpeechRecognizer.ERROR_CLIENT -> "Voice session interrupted." to true
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required for voice input." to false
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            "Online speech service timed out. Check your connection or install offline Hindi/English speech packs in Android settings." to true
        SpeechRecognizer.ERROR_NO_MATCH -> "Couldn't hear speech clearly. Please speak again." to true
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy. Retrying..." to true
        SpeechRecognizer.ERROR_SERVER -> "Speech recognition server returned an error." to true
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected. Tap the orb whenever you're ready." to true
        else -> "Voice recognition encountered an error (code $code)." to true
    }
}
