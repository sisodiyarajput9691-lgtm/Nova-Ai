package com.example.neha

import org.json.JSONArray
import org.json.JSONObject

data class LiveFunctionCall(
    val id: String,
    val name: String,
    val args: Map<String, Any?>,
)

sealed interface LiveServerEvent {
    data object SetupComplete : LiveServerEvent
    data class AudioChunk(val base64Pcm24k: String) : LiveServerEvent
    data class InputTranscript(val text: String) : LiveServerEvent
    data class OutputTranscript(val text: String) : LiveServerEvent
    data object Interrupted : LiveServerEvent
    data object TurnComplete : LiveServerEvent
    data class ToolCalls(val calls: List<LiveFunctionCall>) : LiveServerEvent
    data class ToolCallCancellation(val ids: List<String>) : LiveServerEvent
    data class ResumptionUpdate(val newHandle: String, val resumable: Boolean) : LiveServerEvent
    data class GoAway(val timeLeft: String?) : LiveServerEvent
    data class InteractionStatus(val status: String) : LiveServerEvent
    data class Error(val message: String) : LiveServerEvent
}

/**
 * Pure-Kotlin JSON codec for Google's direct Gemini Live WebSocket endpoint (v1beta BidiGenerateContent).
 */
object GeminiProtocol {

    const val WS_BASE_URL =
        "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

    fun buildWsUrl(apiKey: String): String = "$WS_BASE_URL?key=${apiKey.trim()}"

    fun buildSetupMessage(
        modelName: String,
        voiceName: String,
        systemPrompt: String,
        resumptionHandle: String? = null,
    ): String {
        val cleanModel = modelName.trim().ifBlank { GeminiLiveManager.DEFAULT_LIVE_MODEL }
        val modelId = if (cleanModel.startsWith("models/")) cleanModel else "models/$cleanModel"

        val genCfg = JSONObject().apply {
            put("responseModalities", JSONArray().put("AUDIO"))
            put(
                "speechConfig",
                JSONObject().put(
                    "voiceConfig",
                    JSONObject().put(
                        "prebuiltVoiceConfig",
                        JSONObject().put("voiceName", voiceName.ifBlank { GeminiLiveManager.DEFAULT_LIVE_VOICE })
                    )
                )
            )
            // gemini-3.8-live does NOT accept thinkingConfig; only extended-thinking model does.
            if (cleanModel.contains("extended-thinking")) {
                put("thinkingConfig", JSONObject().put("thinkingLevel", "low"))
            }
        }

        val resumption = JSONObject().apply {
            if (!resumptionHandle.isNullOrBlank()) put("handle", resumptionHandle)
        }

        val setup = JSONObject().apply {
            put("model", modelId)
            put("generationConfig", genCfg)
            put("inputAudioTranscription", JSONObject())
            put("outputAudioTranscription", JSONObject())
            put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
            )
            put("sessionResumption", resumption)
            put("contextWindowCompression", JSONObject().put("slidingWindow", JSONObject()))
            put("tools", JSONArray().put(JSONObject().put("functionDeclarations", buildToolDeclarations())))
        }

        return JSONObject().put("setup", setup).toString()
    }

    fun buildAudioInputMessage(base64Pcm16k: String): String = JSONObject().put(
        "realtimeInput",
        JSONObject().put(
            "audio",
            JSONObject()
                .put("mimeType", "audio/pcm;rate=16000")
                .put("data", base64Pcm16k)
        )
    ).toString()

    fun buildAudioStreamEndMessage(): String = JSONObject().put(
        "realtimeInput",
        JSONObject().put("audioStreamEnd", true)
    ).toString()

    fun buildClientTextMessage(text: String, turnComplete: Boolean = true): String = JSONObject().put(
        "clientContent",
        JSONObject()
            .put(
                "turns",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", text)))
                )
            )
            .put("turnComplete", turnComplete)
    ).toString()

    fun buildToolResponseMessage(callId: String, name: String, response: JSONObject): String =
        JSONObject().put(
            "toolResponse",
            JSONObject().put(
                "functionResponses",
                JSONArray().put(
                    JSONObject()
                        .put("id", callId)
                        .put("name", name)
                        .put("response", response)
                )
            )
        ).toString()

    fun parseServerMessage(raw: String): List<LiveServerEvent> {
        val events = mutableListOf<LiveServerEvent>()
        val root = runCatching { JSONObject(raw) }.getOrElse {
            return listOf(LiveServerEvent.Error("Malformed Gemini Live JSON: ${it.message}"))
        }

        if (root.has("error")) {
            val errObj = root.optJSONObject("error")
            val msg = errObj?.optString("message")?.ifBlank { null } ?: root.optString("error")
            events.add(LiveServerEvent.Error(msg.ifBlank { "Gemini Live error" }))
            return events
        }

        if (root.has("setupComplete")) events.add(LiveServerEvent.SetupComplete)

        root.optJSONObject("serverContent")?.let { sc ->
            if (sc.optBoolean("interrupted", false)) events.add(LiveServerEvent.Interrupted)

            sc.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { parts ->
                for (i in 0 until parts.length()) {
                    val data = parts.optJSONObject(i)?.optJSONObject("inlineData")?.optString("data")
                    if (!data.isNullOrEmpty()) events.add(LiveServerEvent.AudioChunk(data))
                }
            }

            sc.optJSONObject("inputTranscription")?.optString("text")?.takeIf { it.isNotEmpty() }?.let {
                events.add(LiveServerEvent.InputTranscript(it))
            }
            sc.optJSONObject("outputTranscription")?.optString("text")?.takeIf { it.isNotEmpty() }?.let {
                events.add(LiveServerEvent.OutputTranscript(it))
            }

            if (sc.optBoolean("turnComplete", false)) events.add(LiveServerEvent.TurnComplete)
        }

        root.optJSONObject("toolCall")?.optJSONArray("functionCalls")?.let { arr ->
            val calls = mutableListOf<LiveFunctionCall>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name")
                if (name.isBlank()) continue
                val argsMap = mutableMapOf<String, Any?>()
                obj.optJSONObject("args")?.let { a ->
                    val keys = a.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        argsMap[k] = a.opt(k)
                    }
                }
                calls.add(LiveFunctionCall(id = obj.optString("id"), name = name, args = argsMap))
            }
            if (calls.isNotEmpty()) events.add(LiveServerEvent.ToolCalls(calls))
        }

        root.optJSONObject("toolCallCancellation")?.optJSONArray("ids")?.let { arr ->
            val ids = (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
            if (ids.isNotEmpty()) events.add(LiveServerEvent.ToolCallCancellation(ids))
        }

        root.optJSONObject("sessionResumptionUpdate")?.let { sru ->
            val handle = sru.optString("newHandle")
            if (handle.isNotBlank()) {
                events.add(LiveServerEvent.ResumptionUpdate(handle, sru.optBoolean("resumable", false)))
            }
        }

        root.optJSONObject("goAway")?.let { ga ->
            events.add(LiveServerEvent.GoAway(ga.optString("timeLeft").ifBlank { null }))
        }

        val status = root.optString("interactionStatus")
            .ifBlank { root.optString("interaction_status") }
        if (status.isNotBlank()) {
            events.add(LiveServerEvent.InteractionStatus(status))
        }

        return events
    }

    private fun fn(
        name: String,
        description: String,
        props: JSONObject = JSONObject(),
        required: List<String> = emptyList(),
    ): JSONObject {
        val params = JSONObject().put("type", "OBJECT").put("properties", props)
        if (required.isNotEmpty()) params.put("required", JSONArray(required))
        return JSONObject()
            .put("name", name)
            .put("description", description)
            .put("behavior", "NON_BLOCKING")
            .put("parameters", params)
    }

    private fun strProp(desc: String) = JSONObject().put("type", "STRING").put("description", desc)
    private fun intProp(desc: String) = JSONObject().put("type", "INTEGER").put("description", desc)
    private fun boolProp(desc: String) = JSONObject().put("type", "BOOLEAN").put("description", desc)

    fun buildToolDeclarations(): JSONArray = JSONArray().apply {
        put(fn("open_app", "Opens an installed Android app by name (Instagram, YouTube, WhatsApp, Chrome, etc.).", JSONObject().put("app_name", strProp("App name or package name")), listOf("app_name")))
        put(fn("youtube_search", "Opens YouTube search results for a query.", JSONObject().put("query", strProp("Search query")), listOf("query")))
        put(fn("web_search", "Opens a Google web search in the browser for a query.", JSONObject().put("query", strProp("Search query")), listOf("query")))
        put(fn("open_url", "Opens a safe https:// website URL in the browser.", JSONObject().put("url", strProp("Full URL or domain")), listOf("url")))
        put(fn("open_settings", "Opens an Android settings screen (Main, Wi-Fi, Bluetooth, Display, Sound, Battery, Notifications, Accessibility).", JSONObject().put("section", strProp("Settings section")), listOf("section")))
        put(fn("set_volume", "Sets volume percentage (0-100) for a stream (media, ring, alarm, call, notification) and verifies actual level.", JSONObject().put("stream", strProp("media, ring, alarm, call, or notification")).put("percent", intProp("0 to 100")), listOf("stream", "percent")))
        put(fn("adjust_volume", "Increases or decreases volume for a stream.", JSONObject().put("stream", strProp("media, ring, alarm, call, or notification")).put("direction", strProp("up or down")), listOf("stream", "direction")))
        put(fn("set_ringer_mode", "Sets phone ringer mode to silent, vibrate, or normal.", JSONObject().put("mode", strProp("silent, vibrate, or normal")), listOf("mode")))
        put(fn("toggle_flashlight", "Turns the rear camera flashlight ON or OFF.", JSONObject().put("enabled", boolProp("True for ON, false for OFF")), listOf("enabled")))
        put(fn("call_contact", "Resolves a contact name or phone number and requests placing a call with confirmation.", JSONObject().put("recipient", strProp("Contact name or number")), listOf("recipient")))
        put(fn("answer_call", "Answers an incoming ringing call via Telecom InCallService."))
        put(fn("reject_call", "Rejects an incoming ringing call via Telecom InCallService."))
        put(fn("end_call", "Disconnects the active phone call."))
        put(fn("set_call_speaker", "Turns call speakerphone ON or OFF.", JSONObject().put("enabled", boolProp("True for speaker ON")), listOf("enabled")))
        put(fn("set_call_mute", "Mutes or unmutes the microphone during an active call.", JSONObject().put("muted", boolProp("True to mute")), listOf("muted")))
        put(fn("toggle_call_hold", "Holds or resumes the active call if supported."))
        put(fn("get_device_info", "Reads real battery %, charging status, storage, network, volumes, foreground app, and call state."))
        put(fn("read_screen", "Reads visible non-password text and interactive buttons via AccessibilityService."))
        put(fn("tap_element", "Taps an accessible UI element semantically (gesture fallback). Sensitive buttons pause for confirmation.", JSONObject().put("text", strProp("Visible label or content description")), listOf("text")))
        put(fn("long_press_element", "Long-presses an accessible UI element.", JSONObject().put("text", strProp("Visible label or description")), listOf("text")))
        put(fn("scroll_screen", "Scrolls screen up, down, left, or right.", JSONObject().put("direction", strProp("up, down, left, or right")), listOf("direction")))
        put(fn("type_text", "Enters text into focused or hinted input box (does not send).", JSONObject().put("text", strProp("Text to type")).put("target_hint", strProp("Optional field hint")), listOf("text")))
        put(fn("navigate_global", "Performs global Android navigation: back, home, recents, notifications, or quick_settings.", JSONObject().put("action", strProp("back, home, recents, notifications, or quick_settings")), listOf("action")))
        put(fn("read_notifications", "Reads recent authorized notifications when Notification Reader access is enabled."))
        put(fn("open_notification", "Opens a recent notification matching an app name, sender, or keyword.", JSONObject().put("query", strProp("Search query")), listOf("query")))
        put(fn("draft_message", "Prepares a message draft for review without auto-sending (always confirmation gated).", JSONObject().put("recipient", strProp("Recipient")).put("message", strProp("Message text")), listOf("recipient", "message")))
        put(fn("create_reminder", "Saves a local AlarmManager reminder.", JSONObject().put("title", strProp("Reminder title")).put("hour", intProp("Hour 0-23")).put("minute", intProp("Minute 0-59")).put("day_offset", intProp("0 for today, 1 for tomorrow")).put("recurrence", strProp("once, daily, or weekly")), listOf("title")))
        put(fn("list_reminders", "Lists upcoming active reminders saved on this device."))
        put(fn("save_note", "Saves a local note on this device.", JSONObject().put("title", strProp("Short note title")).put("body", strProp("Full note content")), listOf("body")))
        put(fn("save_memory", "Saves a user preference or personal memory locally (only when explicitly asked).", JSONObject().put("title", strProp("Short title")).put("content", strProp("Detail to remember")), listOf("title", "content")))
        put(fn("clear_memory", "Requests clearing all personal memories (always confirmation gated)."))
        put(fn("set_alarm", "Opens system Clock to set an alarm.", JSONObject().put("hour", intProp("Hour 0-23")).put("minute", intProp("Minute 0-59")).put("label", strProp("Optional label")), listOf("hour", "minute")))
        put(fn("confirm_pending_action", "Executes the pending sensitive action ONLY after user explicitly confirms."))
        put(fn("cancel_pending_action", "Cancels any pending sensitive action."))
        put(fn("end_conversation", "Ends live session and returns Neha to offline standby."))
    }
}
