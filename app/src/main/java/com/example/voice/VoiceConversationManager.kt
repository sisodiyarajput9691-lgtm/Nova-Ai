package com.example.voice

import com.example.ai.DetectedLanguage
import com.example.data.local.LanguageMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class VoicePhase {
    IDLE,
    LISTENING,
    PROCESSING,
    SPEAKING,
    ERROR
}

data class VoiceUiState(
    val phase: VoicePhase = VoicePhase.IDLE,
    val liveTranscript: String = "",
    val lastAiReply: String = "",
    val detectedLanguage: DetectedLanguage = DetectedLanguage.ENGLISH,
    val rmsLevel: Float = 0f,
    val errorMessage: String? = null,
    val isContinuousActive: Boolean = false
)

class VoiceConversationManager(
    private val speechRecognitionManager: SpeechRecognitionManager,
    private val textToSpeechManager: TextToSpeechManager,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(VoiceUiState())
    val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    val availableVoices: StateFlow<List<TtsVoiceOption>> = textToSpeechManager.availableVoices
    val ttsReady: StateFlow<Boolean> = textToSpeechManager.engineReady

    private var continueListeningJob: Job? = null
    private var currentLanguageMode: LanguageMode = LanguageMode.AUTO
    private var currentSpeechRate: Float = 1.0f
    private var currentPreferredVoice: String = ""
    private var currentMuted: Boolean = false
    private var currentContinuousEnabled: Boolean = true
    private var onUserUtteranceReady: ((String) -> Unit)? = null

    init {
        scope.launch {
            speechRecognitionManager.rmsLevel.collect { rms ->
                _state.value = _state.value.copy(rmsLevel = rms)
            }
        }
    }

    fun updatePreferences(
        languageMode: LanguageMode,
        speechRate: Float,
        preferredVoiceName: String,
        muted: Boolean,
        continuousEnabled: Boolean
    ) {
        currentLanguageMode = languageMode
        currentSpeechRate = speechRate
        currentPreferredVoice = preferredVoiceName
        currentMuted = muted
        currentContinuousEnabled = continuousEnabled
        if (muted && _state.value.phase == VoicePhase.SPEAKING) {
            textToSpeechManager.stop()
            _state.value = _state.value.copy(phase = VoicePhase.IDLE)
        }
    }

    fun startListening(onUtterance: (String) -> Unit) {
        onUserUtteranceReady = onUtterance
        continueListeningJob?.cancel()
        // Interrupt ongoing TTS immediately for natural barge-in
        textToSpeechManager.stop()

        _state.value = _state.value.copy(
            phase = VoicePhase.LISTENING,
            liveTranscript = "",
            errorMessage = null,
            isContinuousActive = currentContinuousEnabled
        )

        speechRecognitionManager.startListening(
            languageMode = currentLanguageMode,
            onPartial = { partial ->
                _state.value = _state.value.copy(
                    phase = VoicePhase.LISTENING,
                    liveTranscript = partial,
                    errorMessage = null
                )
            },
            onFinalResult = { finalText ->
                _state.value = _state.value.copy(
                    phase = VoicePhase.PROCESSING,
                    liveTranscript = finalText,
                    errorMessage = null
                )
                onUtterance(finalText)
            },
            onError = { message, _ ->
                _state.value = _state.value.copy(
                    phase = VoicePhase.ERROR,
                    errorMessage = message,
                    isContinuousActive = false
                )
            }
        )
    }

    fun markProcessing(userText: String) {
        continueListeningJob?.cancel()
        _state.value = _state.value.copy(
            phase = VoicePhase.PROCESSING,
            liveTranscript = userText,
            errorMessage = null
        )
    }

    fun speakResponse(
        replyText: String,
        detectedLanguage: DetectedLanguage,
        autoContinueAfterSpeaking: Boolean = true
    ) {
        continueListeningJob?.cancel()
        _state.value = _state.value.copy(
            phase = if (currentMuted) VoicePhase.IDLE else VoicePhase.SPEAKING,
            lastAiReply = replyText,
            detectedLanguage = detectedLanguage,
            errorMessage = null
        )

        textToSpeechManager.speak(
            text = replyText,
            detectedLanguage = detectedLanguage,
            speechRate = currentSpeechRate,
            preferredVoiceName = currentPreferredVoice,
            muted = currentMuted
        ) {
            if (_state.value.phase == VoicePhase.SPEAKING) {
                _state.value = _state.value.copy(phase = VoicePhase.IDLE)
            }
            val callback = onUserUtteranceReady
            if (autoContinueAfterSpeaking && currentContinuousEnabled && _state.value.isContinuousActive && callback != null) {
                continueListeningJob = scope.launch {
                    delay(450L)
                    if (_state.value.isContinuousActive && _state.value.phase == VoicePhase.IDLE) {
                        startListening(callback)
                    }
                }
            }
        }
    }

    fun stopListening() {
        continueListeningJob?.cancel()
        speechRecognitionManager.stopListening()
        _state.value = _state.value.copy(
            phase = VoicePhase.IDLE,
            isContinuousActive = false
        )
    }

    fun interruptSpeaking() {
        continueListeningJob?.cancel()
        textToSpeechManager.stop()
        _state.value = _state.value.copy(
            phase = VoicePhase.IDLE,
            isContinuousActive = false
        )
    }

    fun stopAll() {
        continueListeningJob?.cancel()
        speechRecognitionManager.cancel()
        textToSpeechManager.stop()
        _state.value = _state.value.copy(
            phase = VoicePhase.IDLE,
            isContinuousActive = false,
            rmsLevel = 0f
        )
    }

    fun reportError(message: String) {
        continueListeningJob?.cancel()
        _state.value = _state.value.copy(
            phase = VoicePhase.ERROR,
            errorMessage = message,
            isContinuousActive = false
        )
    }

    fun isSpeechRecognitionAvailable(): Boolean = speechRecognitionManager.isAvailable()

    fun release() {
        continueListeningJob?.cancel()
        speechRecognitionManager.release()
        textToSpeechManager.shutdown()
    }
}
