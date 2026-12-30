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
        nonBlocking: Boolean = true,
    ): JSONObject {
        val params = JSONObject().put("type", "OBJECT").put("properties", props)
        if (required.isNotEmpty()) params.put("required", JSONArray(required))
        return JSONObject()
            .put("name", name)
            .put("description", description)
            .apply { if (nonBlocking) put("behavior", "NON_BLOCKING") }
            .put("parameters", params)
    }

    private fun strProp(desc: String) = JSONObject().put("type", "STRING").put("description", desc)
    private fun intProp(desc: String) = JSONObject().put("type", "INTEGER").put("description", desc)
    private fun boolProp(desc: String) = JSONObject().put("type", "BOOLEAN").put("description", desc)

    fun buildToolDeclarations(includeLiveOnly: Boolean = true): JSONArray = JSONArray().apply {
        val nb = includeLiveOnly
        // Apps, Web & Settings
        put(fn("open_app", "Opens an installed Android app by name (Instagram, YouTube, WhatsApp, Chrome, ChatGPT, Claude, etc.).", JSONObject().put("app_name", strProp("App name or package")), listOf("app_name"), nb))
        put(fn("youtube_search", "Opens YouTube search results.", JSONObject().put("query", strProp("Search query")), listOf("query"), nb))
        put(fn("web_search", "Opens a Google web search in Chrome.", JSONObject().put("query", strProp("Search query")), listOf("query"), nb))
        put(fn("open_url", "Opens a URL in the external browser.", JSONObject().put("url", strProp("Full URL or domain")), listOf("url"), nb))
        put(fn("open_settings", "Opens Android settings (Main, Wi-Fi, Bluetooth, Display, Sound, Battery, Notifications, Accessibility).", JSONObject().put("section", strProp("Settings section")), listOf("section"), nb))
        put(fn("set_volume", "Sets volume percentage (0-100) for media, ring, alarm, call, or notification.", JSONObject().put("stream", strProp("Stream name")).put("percent", intProp("0 to 100")), listOf("stream", "percent"), nb))
        put(fn("adjust_volume", "Increases or decreases volume.", JSONObject().put("stream", strProp("Stream name")).put("direction", strProp("up or down")), listOf("stream", "direction"), nb))
        put(fn("set_ringer_mode", "Sets ringer mode: silent, vibrate, or normal.", JSONObject().put("mode", strProp("silent, vibrate, or normal")), listOf("mode"), nb))
        put(fn("toggle_flashlight", "Turns flashlight ON or OFF.", JSONObject().put("enabled", boolProp("True for ON")), listOf("enabled"), nb))
        put(fn("get_device_info", "Reads real battery, storage, network, volumes, foreground app, and call state.", nonBlocking = nb))

        // Telecom Calls
        put(fn("call_contact", "Finds contact/number and asks quick confirmation before dialing.", JSONObject().put("recipient", strProp("Contact name or number")), listOf("recipient"), nb))
        put(fn("answer_call", "Answers an incoming ringing call.", nonBlocking = nb))
        put(fn("reject_call", "Rejects an incoming ringing call.", nonBlocking = nb))
        put(fn("end_call", "Disconnects active phone call.", nonBlocking = nb))
        put(fn("set_call_speaker", "Turns call speakerphone ON or OFF.", JSONObject().put("enabled", boolProp("True for speaker ON")), listOf("enabled"), nb))
        put(fn("set_call_mute", "Mutes or unmutes call mic.", JSONObject().put("muted", boolProp("True to mute")), listOf("muted"), nb))
        put(fn("toggle_call_hold", "Holds or resumes active call.", nonBlocking = nb))

        // Layer B: Accessibility + Vision + Gestures + Paste + Enter
        put(fn("read_screen", "Reads interactive UI nodes with coordinates @(x,y), hints, and states from the foreground app.", nonBlocking = nb))
        put(fn("capture_screen_vision", "Takes a screenshot (Android 11+) and uses Gemini Vision to understand Chrome/Supabase/unlabeled icons and find exact (target_x, target_y) pixels to tap.", JSONObject().put("goal", strProp("What to look for or read on screen")), listOf("goal"), nb))
        put(fn("tap_element", "Taps a visible UI element by label/text.", JSONObject().put("text", strProp("Visible label")), listOf("text"), nb))
        put(fn("tap_xy", "Taps exact screen pixel coordinates returned by read_screen or capture_screen_vision.", JSONObject().put("x", intProp("X px")).put("y", intProp("Y px")), listOf("x", "y"), nb))
        put(fn("long_press_element", "Long-presses a visible UI element.", JSONObject().put("text", strProp("Visible label")), listOf("text"), nb))
        put(fn("long_press_xy", "Long-presses exact pixel coordinates.", JSONObject().put("x", intProp("X px")).put("y", intProp("Y px")), listOf("x", "y"), nb))
        put(fn("swipe_xy", "Swipes between two pixel points.", JSONObject().put("x1", intProp("Start X")).put("y1", intProp("Start Y")).put("x2", intProp("End X")).put("y2", intProp("End Y")).put("duration_ms", intProp("Duration ms")), listOf("x1", "y1", "x2", "y2"), nb))
        put(fn("scroll_screen", "Scrolls screen up, down, left, or right.", JSONObject().put("direction", strProp("up, down, left, or right")), listOf("direction"), nb))
        put(fn("type_text", "Enters text with automatic Clipboard Paste fallback for Chrome/ChatGPT/Claude/Supabase editors. Set submit=true to press Enter/Send.", JSONObject().put("text", strProp("Text to enter")).put("target_hint", strProp("Optional field hint")).put("submit", boolProp("Press Enter/Submit after typing")), listOf("text"), nb))
        put(fn("press_enter", "Triggers IME Enter / Send / Go action on the focused field.", nonBlocking = nb))
        put(fn("copy_clipboard", "Copies text to Android clipboard.", JSONObject().put("text", strProp("Text to copy")), listOf("text"), nb))
        put(fn("read_clipboard", "Reads text from Android clipboard.", nonBlocking = nb))
        put(fn("wait_ms", "Waits briefly (200-10000ms) for pages, AI answers, or animations to finish before re-reading.", JSONObject().put("ms", intProp("Milliseconds to wait")), listOf("ms"), nb))
        put(fn("navigate_global", "Performs global navigation: back, home, recents, notifications, or quick_settings.", JSONObject().put("action", strProp("Action name")), listOf("action"), nb))

        // Layer A: In-App Agentic Browser (DOM + JS + Vision — best for ChatGPT, Claude, Supabase, GitHub!)
        put(fn("browser_open", "Opens a website inside Alexa's built-in Agentic Browser (persistent login cookies, DOM indexing, JS control). Shortcuts: 'supabase', 'chatgpt', 'claude', 'gemini', 'github'.", JSONObject().put("url", strProp("URL or shortcut")).put("desktop_mode", boolProp("Set true for desktop layout like Supabase Table Editor")), listOf("url"), nb))
        put(fn("browser_read", "Reads URL, title, visible text, and numbered interactive DOM elements [1]..[120] from Agentic Browser.", nonBlocking = nb))
        put(fn("browser_click", "Clicks a numbered DOM element returned by browser_read.", JSONObject().put("element_id", intProp("Element number from browser_read")), listOf("element_id"), nb))
        put(fn("browser_type", "Types/pastes into a numbered input/textarea/contenteditable element (ChatGPT, Claude, Supabase, forms). Set submit=true to send/submit.", JSONObject().put("element_id", intProp("Element number")).put("text", strProp("Text to type")).put("submit", boolProp("Press Enter/Send after typing")), listOf("element_id", "text"), nb))
        put(fn("browser_press_key", "Dispatches Enter, Tab, Escape, Backspace, ArrowDown, or ArrowUp in Agentic Browser.", JSONObject().put("key", strProp("Key name")), listOf("key"), nb))
        put(fn("browser_scroll", "Scrolls Agentic Browser up, down, top, or bottom.", JSONObject().put("direction", strProp("up, down, top, or bottom")), listOf("direction"), nb))
        put(fn("browser_back", "Goes back in Agentic Browser.", nonBlocking = nb))
        put(fn("browser_desktop_mode", "Switches Agentic Browser between Desktop and Mobile view and reloads.", JSONObject().put("enabled", boolProp("True for desktop view")), listOf("enabled"), nb))
        put(fn("browser_eval_js", "Runs safe JavaScript in Agentic Browser for advanced DOM edits, reading AI replies, or form tasks (passwords/cookies blocked).", JSONObject().put("script", strProp("JavaScript body returning value")), listOf("script"), nb))
        put(fn("browser_vision", "Captures a screenshot of the Agentic Browser and inspects it visually via Gemini Vision.", JSONObject().put("goal", strProp("What to inspect")), listOf("goal"), nb))

        // Layer C: Direct Connectors (Supabase, ChatGPT, Claude, GitHub, Webhooks)
        put(fn("supabase_list_tables", "Lists tables in the connected Supabase project.", nonBlocking = nb))
        put(fn("supabase_select", "Reads rows from a Supabase table via PostgREST.", JSONObject().put("table", strProp("Table name")).put("columns", strProp("Columns or *")).put("filter", strProp("Optional PostgREST filter e.g. id=eq.5")).put("limit", intProp("Max rows")), listOf("table"), nb))
        put(fn("supabase_insert", "Inserts row(s) JSON into a Supabase table.", JSONObject().put("table", strProp("Table name")).put("row_json", strProp("JSON object or array of objects")), listOf("table", "row_json"), nb))
        put(fn("supabase_update", "Updates matching row(s) in a Supabase table.", JSONObject().put("table", strProp("Table name")).put("filter", strProp("PostgREST filter e.g. id=eq.5")).put("patch_json", strProp("JSON object of columns to update")), listOf("table", "filter", "patch_json"), nb))
        put(fn("supabase_delete", "Deletes matching row(s) in a Supabase table (1-line confirmation).", JSONObject().put("table", strProp("Table name")).put("filter", strProp("PostgREST filter e.g. id=eq.5")), listOf("table", "filter"), nb))
        put(fn("supabase_sql", "Runs SQL against the connected Supabase database via Management API (requires PAT). Destructive SQL asks confirmation.", JSONObject().put("sql", strProp("PostgreSQL query")), listOf("sql"), nb))
        put(fn("ask_chatgpt", "Directly sends a prompt to OpenAI ChatGPT API (if configured in Settings).", JSONObject().put("prompt", strProp("Prompt text")).put("model", strProp("Optional model id")), listOf("prompt"), nb))
        put(fn("ask_claude", "Directly sends a prompt to Anthropic Claude API (if configured in Settings).", JSONObject().put("prompt", strProp("Prompt text")).put("model", strProp("Optional model id")), listOf("prompt"), nb))
        put(fn("github_list_repos", "Lists GitHub repositories for the connected account.", JSONObject().put("limit", intProp("Max repos")), nonBlocking = nb))
        put(fn("github_create_repo", "Creates a new GitHub repository.", JSONObject().put("name", strProp("Repo name")).put("description", strProp("Optional description")).put("private", boolProp("True for private")), listOf("name"), nb))
        put(fn("github_read_file", "Reads a file from a GitHub repository.", JSONObject().put("owner", strProp("Owner")).put("repo", strProp("Repo")).put("path", strProp("File path")), listOf("owner", "repo", "path"), nb))
        put(fn("github_upsert_file", "Creates or updates a file in a GitHub repository.", JSONObject().put("owner", strProp("Owner")).put("repo", strProp("Repo")).put("path", strProp("File path")).put("content", strProp("Full file text")).put("commit_message", strProp("Commit message")).put("branch", strProp("Optional branch")), listOf("owner", "repo", "path", "content"), nb))
        put(fn("github_create_issue", "Opens a GitHub issue.", JSONObject().put("owner", strProp("Owner")).put("repo", strProp("Repo")).put("title", strProp("Issue title")).put("body", strProp("Issue body")), listOf("owner", "repo", "title"), nb))
        put(fn("call_webhook", "Triggers the user's Custom Webhook (n8n, Zapier, Make, Apps Script, etc.).", JSONObject().put("event", strProp("Event name")).put("payload_json", strProp("JSON payload or text")).put("url", strProp("Optional https:// override URL")), listOf("event", "payload_json"), nb))

        // Notifications, Reminders, Notes, Memory, Confirmation
        put(fn("read_notifications", "Reads recent authorized notifications.", nonBlocking = nb))
        put(fn("open_notification", "Opens a recent notification matching query.", JSONObject().put("query", strProp("Search query")), listOf("query"), nb))
        put(fn("draft_message", "Prepares a message draft (asks quick confirmation).", JSONObject().put("recipient", strProp("Recipient")).put("message", strProp("Message text")), listOf("recipient", "message"), nb))
        put(fn("create_reminder", "Saves a local AlarmManager reminder.", JSONObject().put("title", strProp("Title")).put("hour", intProp("0-23")).put("minute", intProp("0-59")).put("day_offset", intProp("0=today, 1=tomorrow")).put("recurrence", strProp("once, daily, weekly")), listOf("title"), nb))
        put(fn("list_reminders", "Lists active reminders.", nonBlocking = nb))
        put(fn("save_note", "Saves a local note.", JSONObject().put("title", strProp("Title")).put("body", strProp("Body")), listOf("body"), nb))
        put(fn("save_memory", "Saves a personal preference or memory locally.", JSONObject().put("title", strProp("Title")).put("content", strProp("Content")), listOf("title", "content"), nb))
        put(fn("clear_memory", "Requests clearing all personal memories (confirmation gated).", nonBlocking = nb))
        put(fn("set_alarm", "Sets a system alarm.", JSONObject().put("hour", intProp("0-23")).put("minute", intProp("0-59")).put("label", strProp("Optional label")), listOf("hour", "minute"), nb))
        put(fn("confirm_pending_action", "Runs the pending sensitive action ONLY after user confirms.", nonBlocking = nb))
        put(fn("cancel_pending_action", "Cancels pending confirmation.", nonBlocking = nb))
        if (includeLiveOnly) {
            put(fn("end_conversation", "Ends live session and returns Alexa to offline standby.", nonBlocking = true))
        }
    }
}
