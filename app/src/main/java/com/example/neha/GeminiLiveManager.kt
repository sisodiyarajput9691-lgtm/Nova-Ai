package com.example.neha

import android.content.Context
import com.example.ai.FirebaseInitDiagnostics
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AudioTranscriptionConfig
import com.google.firebase.ai.type.FunctionCallPart
import com.google.firebase.ai.type.FunctionDeclaration
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.ai.type.InlineData
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.LiveServerContent
import com.google.firebase.ai.type.LiveServerGoAway
import com.google.firebase.ai.type.LiveServerMessage
import com.google.firebase.ai.type.LiveServerSetupComplete
import com.google.firebase.ai.type.LiveServerToolCall
import com.google.firebase.ai.type.LiveServerToolCallCancellation
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.LiveSessionResumptionUpdate
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.SessionResumptionConfig
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.liveGenerationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * Real-time bidirectional Gemini Live client powered by the existing Firebase AI Logic SDK
 * (`firebase-ai:18.1.0` + App Check — ZERO hardcoded API keys!).
 */
@OptIn(PublicPreviewAPI::class)
class GeminiLiveManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onSetupReady: () -> Unit,
    private val onAudioOutput: (ByteArray) -> Unit,
    private val onInputTranscript: (String) -> Unit,
    private val onOutputTranscript: (String) -> Unit,
    private val onInterrupted: () -> Unit,
    private val onTurnComplete: () -> Unit,
    private val onExecuteTool: suspend (FunctionCallPart) -> JsonObject,
    private val onError: (String) -> Unit,
    private val onDisconnected: (reason: String) -> Unit,
) {

    @Volatile
    private var liveSession: LiveSession? = null

    @Volatile
    private var sessionReady = false

    @Volatile
    private var resumptionHandle: String? = null

    @Volatile
    private var closedByClient = false

    private var receiveJob: Job? = null
    private val cancelledIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    fun isReady(): Boolean = sessionReady && liveSession != null

    suspend fun connect(
        modelName: String,
        voiceName: String,
        systemPrompt: String,
        resume: Boolean = false,
    ): Boolean {
        val status = FirebaseInitDiagnostics.inspect(context)
        if (!status.isInitialized) {
            onError("Firebase AI Logic not initialized (${status.detail}).")
            return false
        }

        closedByClient = false
        sessionReady = false
        cancelledIds.clear()

        return try {
            val resolvedModel = modelName.ifBlank { DEFAULT_LIVE_MODEL }
            val resolvedVoice = voiceName.ifBlank { DEFAULT_LIVE_VOICE }
            NehaAssistantState.log("GeminiLive", "Connecting via Firebase AI Logic ($resolvedModel, voice=$resolvedVoice)")

            val model = Firebase.ai.liveModel(
                modelName = resolvedModel,
                generationConfig = liveGenerationConfig {
                    responseModality = ResponseModality.AUDIO
                    speechConfig = SpeechConfig(voice = Voice(resolvedVoice))
                    inputAudioTranscription = AudioTranscriptionConfig()
                    outputAudioTranscription = AudioTranscriptionConfig()
                },
                tools = listOf(Tool.functionDeclarations(buildToolDeclarations())),
                systemInstruction = content { text(systemPrompt) },
            )

            val currentHandle = resumptionHandle
            val resumption = if (resume && !currentHandle.isNullOrBlank()) {
                SessionResumptionConfig(currentHandle)
            } else {
                null
            }
            val session = model.connect(resumption)
            liveSession = session
            sessionReady = true
            startReceiving(session, resolvedModel, resolvedVoice, systemPrompt)
            onSetupReady()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            sessionReady = false
            val msg = e.localizedMessage ?: "Failed to connect to Gemini Live."
            NehaAssistantState.log("GeminiLive", "Connect error: $msg")
            onError(msg)
            false
        }
    }

    private fun startReceiving(
        session: LiveSession,
        modelName: String,
        voiceName: String,
        systemPrompt: String,
    ) {
        receiveJob?.cancel()
        receiveJob = scope.launch(Dispatchers.IO) {
            try {
                session.receive().collect { message ->
                    handleServerMessage(session, message, modelName, voiceName, systemPrompt)
                }
                if (!closedByClient) {
                    onDisconnected("Server closed live session")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!closedByClient) {
                    val msg = e.localizedMessage ?: "Gemini Live stream interrupted"
                    NehaAssistantState.log("GeminiLive", "Receive error: $msg")
                    onError(msg)
                    onDisconnected(msg)
                }
            } finally {
                sessionReady = false
            }
        }
    }

    private suspend fun handleServerMessage(
        session: LiveSession,
        message: LiveServerMessage,
        modelName: String,
        voiceName: String,
        systemPrompt: String,
    ) {
        when (message) {
            is LiveServerSetupComplete -> {
                sessionReady = true
                NehaAssistantState.log("GeminiLive", "Setup complete")
            }

            is LiveServerContent -> {
                if (message.interrupted) {
                    onInterrupted()
                }
                message.content?.parts?.forEach { part ->
                    if (part is InlineDataPart) {
                        onAudioOutput(part.inlineData)
                    }
                }
                message.inputTranscription?.text?.takeIf { it.isNotEmpty() }?.let { onInputTranscript(it) }
                message.outputTranscription?.text?.takeIf { it.isNotEmpty() }?.let { onOutputTranscript(it) }
                if (message.turnComplete) {
                    onTurnComplete()
                }
            }

            is LiveServerToolCall -> {
                for (call in message.functionCalls) {
                    val callId = call.id
                    if (callId != null && cancelledIds.remove(callId)) continue
                    scope.launch(Dispatchers.IO) {
                        val responseJson = onExecuteTool(call)
                        if (callId == null || !cancelledIds.remove(callId)) {
                            runCatching {
                                session.sendFunctionResponse(
                                    listOf(
                                        FunctionResponsePart(
                                            name = call.name,
                                            response = responseJson,
                                            id = callId,
                                        )
                                    )
                                )
                            }.onFailure {
                                NehaAssistantState.log("GeminiLive", "sendFunctionResponse error: ${it.message}")
                            }
                        }
                    }
                }
            }

            is LiveServerToolCallCancellation -> {
                cancelledIds.addAll(message.functionIds)
            }

            is LiveSessionResumptionUpdate -> {
                if (message.resumable == true && !message.newHandle.isNullOrBlank()) {
                    resumptionHandle = message.newHandle
                }
            }

            is LiveServerGoAway -> {
                NehaAssistantState.log("GeminiLive", "GoAway received (${message.timeLeft}); attempting session resume")
                val handle = resumptionHandle
                if (!closedByClient && !handle.isNullOrBlank()) {
                    runCatching {
                        session.resumeSession(SessionResumptionConfig(handle))
                    }.onFailure {
                        connect(modelName, voiceName, systemPrompt, resume = true)
                    }
                }
            }

            else -> Unit
        }
    }

    suspend fun sendAudioChunk(pcm16k: ByteArray) {
        val session = liveSession ?: return
        if (!sessionReady) return
        runCatching {
            session.sendAudioRealtime(InlineData(pcm16k, "audio/pcm;rate=16000"))
        }
    }

    suspend fun sendTextPrompt(text: String, turnComplete: Boolean = true) {
        val session = liveSession ?: return
        if (!sessionReady) return
        runCatching {
            session.send(text, turnComplete)
        }
    }

    suspend fun disconnect() {
        closedByClient = true
        sessionReady = false
        receiveJob?.cancel()
        receiveJob = null
        val session = liveSession
        liveSession = null
        resumptionHandle = null
        if (session != null) {
            runCatching { session.stopReceiving() }
            runCatching { session.close() }
        }
    }

    companion object {
        const val DEFAULT_LIVE_MODEL = "gemini-3.8-live"
        const val ALT_LIVE_MODEL = "gemini-4-live"
        const val DEFAULT_LIVE_VOICE = "Aoede"

        val LIVE_MODELS = listOf(
            DEFAULT_LIVE_MODEL to "gemini-3.8-live (Low-Latency Recommended)",
            ALT_LIVE_MODEL to "gemini-4-live (Developer Preview)",
        )

        val LIVE_VOICES = listOf("Aoede", "Kore", "Leda", "Zephyr", "Puck", "Charon")

        private fun buildToolDeclarations(): List<FunctionDeclaration> = listOf(
            FunctionDeclaration(
                name = "open_app",
                description = "Opens an installed Android app by name (e.g. Instagram, YouTube, WhatsApp, Camera, Chrome) or package name.",
                parameters = mapOf("app_name" to Schema.string("App name or package name")),
            ),
            FunctionDeclaration(
                name = "open_settings",
                description = "Opens an Android settings screen (Main, Wi-Fi, Bluetooth, Display, Sound, Battery, Notifications, Accessibility).",
                parameters = mapOf("section" to Schema.string("Settings section name")),
            ),
            FunctionDeclaration(
                name = "set_volume",
                description = "Sets volume percentage (0-100) for a stream (media, ring, alarm, call, notification) and verifies actual level.",
                parameters = mapOf(
                    "stream" to Schema.string("media, ring, alarm, call, or notification"),
                    "percent" to Schema.integer("Target percentage 0 to 100"),
                ),
            ),
            FunctionDeclaration(
                name = "adjust_volume",
                description = "Increases or decreases volume for a stream (media, ring, alarm, call, notification).",
                parameters = mapOf(
                    "stream" to Schema.string("media, ring, alarm, call, or notification"),
                    "direction" to Schema.string("up or down"),
                ),
            ),
            FunctionDeclaration(
                name = "set_ringer_mode",
                description = "Sets phone ringer mode to silent, vibrate, or normal (reports DND permission requirement if blocked).",
                parameters = mapOf("mode" to Schema.string("silent, vibrate, or normal")),
            ),
            FunctionDeclaration(
                name = "toggle_flashlight",
                description = "Turns the rear camera flashlight ON or OFF.",
                parameters = mapOf("enabled" to Schema.boolean("True for ON, false for OFF")),
            ),
            FunctionDeclaration(
                name = "call_contact",
                description = "Looks up a contact name or phone number and requests placing a call. Returns multiple options if ambiguous or pauses for confirmation.",
                parameters = mapOf("recipient" to Schema.string("Contact name or phone number")),
            ),
            FunctionDeclaration(
                name = "answer_call",
                description = "Answers an incoming ringing call via Telecom InCallService (Default Dialer role).",
                parameters = emptyMap(),
            ),
            FunctionDeclaration(
                name = "reject_call",
                description = "Rejects an incoming ringing call via Telecom InCallService.",
                parameters = emptyMap(),
            ),
            FunctionDeclaration(
                name = "end_call",
                description = "Disconnects the active phone call.",
                parameters = emptyMap(),
            ),
            FunctionDeclaration(
                name = "set_call_speaker",
                description = "Turns call speakerphone ON or OFF.",
                parameters = mapOf("enabled" to Schema.boolean("True for speaker ON, false for earpiece")),
            ),
            FunctionDeclaration(
                name = "set_call_mute",
                description = "Mutes or unmutes the microphone during an active phone call.",
                parameters = mapOf("muted" to Schema.boolean("True to mute, false to unmute")),
            ),
            FunctionDeclaration(
                name = "toggle_call_hold",
                description = "Holds or resumes the active call if supported.",
                parameters = emptyMap(),
            ),
            FunctionDeclaration(
                name = "get_device_info",
                description = "Reads real battery %, charging status, storage, network status, active audio volumes, and foreground app.",
                parameters = emptyMap(),
            ),
            FunctionDeclaration(
                name = "read_screen",
                description = "Reads visible non-password text and interactive buttons on the active screen via AccessibilityService.",
                parameters = emptyMap(),
            ),
            FunctionDeclaration(
                name = "tap_element",
                description = "Taps an accessible UI button/label on screen semantically (gesture fallback). Sensitive buttons (Send/Delete/Pay) pause for confirmation.",
                parameters = mapOf("text" to Schema.string("Visible text or content description of element")),
            ),
            FunctionDeclaration(
                name = "long_press_element",
                description = "Long-presses an accessible UI element on screen.",
                parameters = mapOf("text" to Schema.string("Visible text or content description of element")),
            ),
            FunctionDeclaration(
                name = "scroll_screen",
                description = "Scrolls the current screen up, down, left, or right.",
                parameters = mapOf("direction" to Schema.string("up, down, left, or right")),
            ),
            FunctionDeclaration(
                name = "type_text",
                description = "Enters text into the focused or hinted input box (does NOT send).",
                parameters = mapOf(
                    "text" to Schema.string("Text to type"),
                    "target_hint" to Schema.string("Optional label/hint of input box"),
                ),
                optionalParameters = listOf("target_hint"),
            ),
            FunctionDeclaration(
                name = "navigate_global",
                description = "Navigates Android globally: back, home, recents, notifications, or quick_settings.",
                parameters = mapOf("action" to Schema.string("back, home, recents, notifications, or quick_settings")),
            ),
            FunctionDeclaration(
                name = "read_notifications",
                description = "Reads recent authorized notifications when Notification Reader access is enabled.",
                parameters = emptyMap(),
            ),
            FunctionDeclaration(
                name = "open_notification",
                description = "Opens a recent notification matching an app name, sender, or keyword.",
                parameters = mapOf("query" to Schema.string("App name, sender, or text keyword")),
            ),
            FunctionDeclaration(
                name = "draft_message",
                description = "Opens a share/SMS/WhatsApp draft for review without auto-sending (always sensitive confirmation gated).",
                parameters = mapOf(
                    "recipient" to Schema.string("Recipient name or number"),
                    "message" to Schema.string("Message text"),
                ),
            ),
            FunctionDeclaration(
                name = "create_reminder",
                description = "Saves a local AlarmManager reminder in the user's NEHA Reminders database.",
                parameters = mapOf(
                    "title" to Schema.string("Reminder title"),
                    "hour" to Schema.integer("Hour 0-23 (optional)"),
                    "minute" to Schema.integer("Minute 0-59 (optional)"),
                ),
                optionalParameters = listOf("hour", "minute"),
            ),
            FunctionDeclaration(
                name = "set_alarm",
                description = "Opens the system Clock app to set an alarm.",
                parameters = mapOf(
                    "hour" to Schema.integer("Hour 0-23"),
                    "minute" to Schema.integer("Minute 0-59"),
                    "label" to Schema.string("Optional alarm label"),
                ),
                optionalParameters = listOf("label"),
            ),
            FunctionDeclaration(
                name = "confirm_pending_action",
                description = "Executes the pending sensitive action ONLY after the user explicitly says yes/haan/go ahead or taps Confirm.",
                parameters = emptyMap(),
            ),
            FunctionDeclaration(
                name = "cancel_pending_action",
                description = "Cancels any pending sensitive action awaiting confirmation.",
                parameters = emptyMap(),
            ),
            FunctionDeclaration(
                name = "end_conversation",
                description = "Ends the live Gemini session and returns NEHA to offline 'Hey Neha' / 'Neha' standby.",
                parameters = emptyMap(),
            ),
        )
    }
}
