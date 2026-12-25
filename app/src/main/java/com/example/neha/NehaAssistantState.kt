package com.example.neha

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class NehaServicePhase(val label: String) {
    STOPPED("Standby Stopped"),
    PAUSED("Listening Paused"),
    INITIALIZING_KWS("Loading Wake Word…"),
    OFFLINE_LISTENING("Offline Listening (\"Hey Neha\" / \"Neha\")"),
    CONNECTING_LIVE("Connecting to Gemini Live…"),
    GEMINI_CONNECTED("Gemini Live Listening"),
    SPEAKING("NEHA Speaking"),
    PROCESSING("Processing Command…"),
    AI_CALL_ACTIVE("AI Call Conversation Active"),
    ATTENTION_REQUIRED("Attention / Confirmation Needed"),
    MIC_UNAVAILABLE("Microphone Unavailable"),
}

data class PendingConfirmationBanner(
    val id: String,
    val title: String,
    val description: String,
    val riskType: String,
)

data class NehaDiagnosticEntry(
    val timestamp: String,
    val tag: String,
    val message: String,
)

data class NehaRuntimeState(
    val phase: NehaServicePhase = NehaServicePhase.STOPPED,
    val statusDetail: String = "Tap Start Listening to enable offline wake word",
    val isServiceRunning: Boolean = false,
    val isStandbyEnabled: Boolean = false,
    val isPaused: Boolean = false,
    val isGeminiLiveConnected: Boolean = false,
    val isMicActive: Boolean = false,
    val isMuted: Boolean = false,
    val isAiCallModeActive: Boolean = false,
    val audioLevel: Float = 0f,
    val lastWakePhrase: String? = null,
    val lastWakeTimestampMs: Long? = null,
    val wakeCount: Int = 0,
    val liveUserTranscript: String = "",
    val liveAssistantTranscript: String = "",
    val activeForegroundApp: String = "",
    val pendingConfirmation: PendingConfirmationBanner? = null,
    val lastError: String? = null,
    val logs: List<NehaDiagnosticEntry> = emptyList(),
)

object NehaAssistantState {

    private val _state = MutableStateFlow(NehaRuntimeState())
    val state: StateFlow<NehaRuntimeState> = _state.asStateFlow()

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun updatePhase(phase: NehaServicePhase, detail: String = phase.label) {
        val prev = _state.value.phase
        _state.update {
            it.copy(
                phase = phase,
                statusDetail = detail,
                lastError = if (phase == NehaServicePhase.MIC_UNAVAILABLE || phase == NehaServicePhase.ATTENTION_REQUIRED) {
                    detail
                } else {
                    null
                },
            )
        }
        if (prev != phase) {
            runCatching { Log.i("Neha/Phase", "${prev.name} -> ${phase.name}: $detail") }
        }
    }

    fun setServiceFlags(
        running: Boolean? = null,
        standbyEnabled: Boolean? = null,
        paused: Boolean? = null,
        liveConnected: Boolean? = null,
        micActive: Boolean? = null,
        muted: Boolean? = null,
        aiCallActive: Boolean? = null,
    ) {
        _state.update { current ->
            current.copy(
                isServiceRunning = running ?: current.isServiceRunning,
                isStandbyEnabled = standbyEnabled ?: current.isStandbyEnabled,
                isPaused = paused ?: current.isPaused,
                isGeminiLiveConnected = liveConnected ?: current.isGeminiLiveConnected,
                isMicActive = micActive ?: current.isMicActive,
                isMuted = muted ?: current.isMuted,
                isAiCallModeActive = aiCallActive ?: current.isAiCallModeActive,
            )
        }
    }

    fun setAudioLevel(level: Float) {
        _state.update { it.copy(audioLevel = level.coerceIn(0f, 1f)) }
    }

    fun recordWakePhrase(rawTag: String) {
        val friendly = when {
            rawTag.equals("HEY_NEHA", ignoreCase = true) -> "Hey Neha"
            rawTag.equals("NEHA", ignoreCase = true) -> "Neha"
            else -> rawTag.replace('_', ' ')
        }
        _state.update {
            it.copy(
                lastWakePhrase = friendly,
                lastWakeTimestampMs = System.currentTimeMillis(),
                wakeCount = it.wakeCount + 1,
            )
        }
        log("WakeWord", "Triggered by phrase: \"$friendly\" (tag=$rawTag)")
    }

    fun appendUserTranscript(text: String) {
        if (text.isBlank()) return
        _state.update { it.copy(liveUserTranscript = (it.liveUserTranscript + text).takeLast(1200)) }
    }

    fun appendAssistantTranscript(text: String) {
        if (text.isBlank()) return
        _state.update { it.copy(liveAssistantTranscript = (it.liveAssistantTranscript + text).takeLast(1500)) }
    }

    fun clearStreamingTranscripts() {
        _state.update { it.copy(liveUserTranscript = "", liveAssistantTranscript = "") }
    }

    fun clearUserStreamingOnly() {
        _state.update { it.copy(liveUserTranscript = "") }
    }

    fun setForegroundApp(packageOrLabel: String) {
        if (packageOrLabel.isBlank()) return
        _state.update { it.copy(activeForegroundApp = packageOrLabel) }
    }

    fun setPendingConfirmation(banner: PendingConfirmationBanner?) {
        _state.update {
            it.copy(
                pendingConfirmation = banner,
                phase = if (banner != null) NehaServicePhase.ATTENTION_REQUIRED else it.phase,
            )
        }
    }

    fun setError(message: String?) {
        _state.update { it.copy(lastError = message) }
    }

    fun log(tag: String, message: String) {
        val entry = NehaDiagnosticEntry(
            timestamp = timeFormat.format(Date()),
            tag = tag,
            message = message,
        )
        _state.update { it.copy(logs = (it.logs + entry).takeLast(180)) }
        runCatching { Log.i("Neha/$tag", message) }
    }
}
