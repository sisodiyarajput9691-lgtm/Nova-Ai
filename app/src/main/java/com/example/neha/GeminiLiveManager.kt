package com.example.neha

import android.content.Context
import android.util.Base64
import com.example.data.local.SecureKeyStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Direct Google Gemini Live WebSocket client (generativelanguage.googleapis.com).
 * Authenticates solely with the user's Keystore-encrypted Gemini API key.
 */
class GeminiLiveManager(
    context: Context,
    private val scope: CoroutineScope,
    private val onSetupReady: () -> Unit,
    private val onAudioOutput: (ByteArray) -> Unit,
    private val onInputTranscript: (String) -> Unit,
    private val onOutputTranscript: (String) -> Unit,
    private val onInterrupted: () -> Unit,
    private val onTurnComplete: () -> Unit,
    private val onInteractionStatus: (String) -> Unit = {},
    private val onExecuteTool: suspend (LiveFunctionCall) -> JSONObject,
    private val onError: (String) -> Unit,
    private val onDisconnected: (reason: String) -> Unit,
) {

    private val keyStore = SecureKeyStore(context)

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var webSocket: WebSocket? = null

    @Volatile
    private var sessionReady = false

    @Volatile
    private var resumptionHandle: String? = null

    @Volatile
    private var lastConfig: Triple<String, String, String>? = null

    private val closedByClient = AtomicBoolean(false)
    private var reconnectJob: Job? = null
    private val cancelledIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    fun isReady(): Boolean = sessionReady && webSocket != null

    fun connect(
        modelName: String,
        voiceName: String,
        systemPrompt: String,
        resume: Boolean = false,
    ): Boolean {
        val apiKey = keyStore.getApiKey()
        if (apiKey.isBlank()) {
            onError("No Gemini API key configured. Open Settings to add your Google Gemini API key.")
            return false
        }

        closedByClient.set(false)
        sessionReady = false
        reconnectJob?.cancel()
        cancelledIds.clear()

        val resolvedModel = modelName.ifBlank { DEFAULT_LIVE_MODEL }
        val resolvedVoice = voiceName.ifBlank { DEFAULT_LIVE_VOICE }
        lastConfig = Triple(resolvedModel, resolvedVoice, systemPrompt)

        val handleToUse = if (resume) resumptionHandle else null
        if (!resume) resumptionHandle = null

        NehaAssistantState.log("GeminiLive", "Connecting direct WebSocket ($resolvedModel, voice=$resolvedVoice)")
        val req = Request.Builder().url(GeminiProtocol.buildWsUrl(apiKey)).build()

        webSocket?.cancel()
        webSocket = httpClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val setup = GeminiProtocol.buildSetupMessage(
                    modelName = resolvedModel,
                    voiceName = resolvedVoice,
                    systemPrompt = systemPrompt,
                    resumptionHandle = handleToUse,
                )
                webSocket.send(setup)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleRaw(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleRaw(bytes.utf8())
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                sessionReady = false
                val msg = reason.ifBlank { "Closed ($code)" }
                NehaAssistantState.log("GeminiLive", "Closed ($code): $msg")
                val shouldRetry = !closedByClient.get() && !resumptionHandle.isNullOrBlank() && code != 1000
                if (shouldRetry) {
                    scheduleReconnect()
                } else if (!closedByClient.get()) {
                    onDisconnected(msg)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                sessionReady = false
                val code = response?.code ?: 0
                val rawErr = response?.message?.takeIf { it.isNotBlank() } ?: (t.message ?: "WebSocket connection failed")
                val friendly = when {
                    code == 401 || code == 403 || rawErr.contains("API key", ignoreCase = true) ->
                        "Invalid or restricted Gemini API key ($code). Check Settings."
                    code == 429 -> "Gemini Live quota or rate limit exceeded (429)."
                    else -> if (code > 0) "Gemini Live HTTP $code: $rawErr" else rawErr
                }
                NehaAssistantState.log("GeminiLive", "Failure: $friendly")
                onError(friendly)
                val shouldRetry = !closedByClient.get() && !resumptionHandle.isNullOrBlank() && code !in setOf(401, 403, 404)
                if (shouldRetry) {
                    scheduleReconnect()
                } else if (!closedByClient.get()) {
                    onDisconnected(friendly)
                }
            }
        })
        return true
    }

    private fun handleRaw(raw: String) {
        for (event in GeminiProtocol.parseServerMessage(raw)) {
            when (event) {
                is LiveServerEvent.SetupComplete -> {
                    sessionReady = true
                    NehaAssistantState.log("GeminiLive", "Setup complete")
                    onSetupReady()
                }

                is LiveServerEvent.AudioChunk -> {
                    runCatching { Base64.decode(event.base64Pcm24k, Base64.DEFAULT) }
                        .getOrNull()?.let(onAudioOutput)
                }

                is LiveServerEvent.InputTranscript -> onInputTranscript(event.text)
                is LiveServerEvent.OutputTranscript -> onOutputTranscript(event.text)
                is LiveServerEvent.Interrupted -> onInterrupted()
                is LiveServerEvent.TurnComplete -> onTurnComplete()

                is LiveServerEvent.ToolCalls -> {
                    for (call in event.calls) {
                        if (call.id.isNotBlank() && cancelledIds.remove(call.id)) continue
                        scope.launch(Dispatchers.IO) {
                            val result = onExecuteTool(call)
                            if (call.id.isBlank() || !cancelledIds.remove(call.id)) {
                                val sent = webSocket?.send(
                                    GeminiProtocol.buildToolResponseMessage(call.id, call.name, result)
                                ) ?: false
                                if (!sent) {
                                    NehaAssistantState.log("GeminiLive", "Failed to send tool response for ${call.name}")
                                }
                            }
                        }
                    }
                }

                is LiveServerEvent.ToolCallCancellation -> cancelledIds.addAll(event.ids)

                is LiveServerEvent.ResumptionUpdate -> {
                    if (event.resumable) resumptionHandle = event.newHandle
                }

                is LiveServerEvent.GoAway -> {
                    NehaAssistantState.log("GeminiLive", "GoAway (${event.timeLeft ?: "soon"}), resuming")
                    if (!closedByClient.get() && !resumptionHandle.isNullOrBlank()) {
                        scheduleReconnect(250L)
                    }
                }

                is LiveServerEvent.InteractionStatus -> onInteractionStatus(event.status)

                is LiveServerEvent.Error -> {
                    NehaAssistantState.log("GeminiLive", "Server error: ${event.message}")
                    onError(event.message)
                }
            }
        }
    }

    private fun scheduleReconnect(delayMs: Long = 1000L) {
        val cfg = lastConfig ?: return
        reconnectJob?.cancel()
        reconnectJob = scope.launch(Dispatchers.IO) {
            delay(delayMs)
            if (!closedByClient.get()) {
                connect(cfg.first, cfg.second, cfg.third, resume = true)
            }
        }
    }

    fun sendAudioChunk(pcm16k: ByteArray) {
        if (!sessionReady) return
        val b64 = Base64.encodeToString(pcm16k, Base64.NO_WRAP)
        webSocket?.send(GeminiProtocol.buildAudioInputMessage(b64))
    }

    fun sendAudioStreamEnd() {
        if (!sessionReady) return
        webSocket?.send(GeminiProtocol.buildAudioStreamEndMessage())
    }

    fun sendTextPrompt(text: String, turnComplete: Boolean = true) {
        if (!sessionReady) return
        webSocket?.send(GeminiProtocol.buildClientTextMessage(text, turnComplete))
    }

    fun disconnect() {
        closedByClient.set(true)
        sessionReady = false
        reconnectJob?.cancel()
        reconnectJob = null
        resumptionHandle = null
        webSocket?.close(1000, "Session ended")
        webSocket = null
    }

    companion object {
        const val DEFAULT_LIVE_MODEL = "gemini-3.8-live"
        const val ALT_LIVE_MODEL = "gemini-3.8-live-extended-thinking"
        const val DEFAULT_LIVE_VOICE = "Aoede"

        val LIVE_MODELS = listOf(
            DEFAULT_LIVE_MODEL to "gemini-3.8-live (Fast, Recommended)",
            ALT_LIVE_MODEL to "gemini-3.8-live-extended-thinking (Deeper Reasoning)",
        )

        val LIVE_VOICES = listOf("Aoede", "Kore", "Leda", "Zephyr", "Puck", "Charon")
    }
}
