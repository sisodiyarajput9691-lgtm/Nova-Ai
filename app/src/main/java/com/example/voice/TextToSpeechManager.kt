package com.example.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.ai.DetectedLanguage
import com.example.ai.LanguageDetector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

private const val TAG = "TextToSpeechMgr"

data class TtsVoiceOption(
    val name: String,
    val localeLabel: String,
    val isNetworkRequired: Boolean
)

class TextToSpeechManager(context: Context) {

    private var tts: TextToSpeech? = null
    private var isInitialized = false
    private var onUtteranceDoneCallback: (() -> Unit)? = null

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _availableVoices = MutableStateFlow<List<TtsVoiceOption>>(emptyList())
    val availableVoices: StateFlow<List<TtsVoiceOption>> = _availableVoices.asStateFlow()

    private val _engineReady = MutableStateFlow(false)
    val engineReady: StateFlow<Boolean> = _engineReady.asStateFlow()

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                isInitialized = true
                _engineReady.value = true
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _isSpeaking.value = true
                    }

                    override fun onDone(utteranceId: String?) {
                        _isSpeaking.value = false
                        onUtteranceDoneCallback?.invoke()
                        onUtteranceDoneCallback = null
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _isSpeaking.value = false
                        onUtteranceDoneCallback = null
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        _isSpeaking.value = false
                        onUtteranceDoneCallback = null
                        Log.w(TAG, "TTS utterance error code=$errorCode")
                    }
                })
                refreshVoices()
            } else {
                Log.e(TAG, "TextToSpeech initialization failed with status=$status")
                _engineReady.value = false
            }
        }
    }

    fun refreshVoices() {
        if (!isInitialized) return
        val voices = runCatching {
            tts?.voices
                ?.filter { v ->
                    val lang = v.locale.language
                    lang == "hi" || lang == "en"
                }
                ?.sortedBy { it.locale.displayName }
                ?.take(20)
                ?.map { v ->
                    TtsVoiceOption(
                        name = v.name,
                        localeLabel = "${v.locale.displayLanguage} (${v.locale.country.ifBlank { v.locale.language }})",
                        isNetworkRequired = v.isNetworkConnectionRequired
                    )
                }
                ?: emptyList()
        }.getOrDefault(emptyList())
        _availableVoices.value = voices
    }

    fun speak(
        text: String,
        detectedLanguage: DetectedLanguage,
        speechRate: Float = 1.0f,
        preferredVoiceName: String = "",
        muted: Boolean = false,
        onComplete: () -> Unit = {}
    ) {
        if (muted || text.isBlank() || !isInitialized) {
            _isSpeaking.value = false
            onComplete()
            return
        }

        val engine = tts ?: run {
            onComplete()
            return
        }

        val cleanText = text
            .replace(Regex("[*_`#]+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

        val targetLocale = LanguageDetector.ttsLocaleFor(cleanText, detectedLanguage)
        val langResult = engine.setLanguage(targetLocale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale.forLanguageTag("en-IN"))
        }

        if (preferredVoiceName.isNotBlank()) {
            val matchingVoice = runCatching {
                engine.voices?.firstOrNull { it.name == preferredVoiceName }
            }.getOrNull()
            if (matchingVoice != null) {
                engine.voice = matchingVoice
            }
        } else {
            // Prefer natural local/higher-quality voice matching target locale when available
            val bestVoice = runCatching {
                engine.voices
                    ?.filter { it.locale.language == targetLocale.language && !it.isNetworkConnectionRequired }
                    ?.maxByOrNull { it.quality }
            }.getOrNull()
            if (bestVoice != null) {
                engine.voice = bestVoice
            }
        }

        engine.setSpeechRate(speechRate.coerceIn(0.6f, 1.8f))
        engine.setPitch(1.0f)

        onUtteranceDoneCallback = onComplete
        val utteranceId = UUID.randomUUID().toString()
        _isSpeaking.value = true
        val res = engine.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (res == TextToSpeech.ERROR) {
            _isSpeaking.value = false
            onUtteranceDoneCallback = null
            onComplete()
        }
    }

    fun stop() {
        onUtteranceDoneCallback = null
        runCatching { tts?.stop() }
        _isSpeaking.value = false
    }

    fun shutdown() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
        isInitialized = false
        _engineReady.value = false
    }
}
