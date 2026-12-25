package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.example.data.local.AiModelTier
import com.example.data.local.ChatMessageEntity
import com.example.data.local.LanguageMode
import com.example.data.local.MemoryCategory
import com.example.data.local.MemoryEntity
import com.example.data.local.RecurrenceType
import com.example.data.local.SecureKeyStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Calendar
import java.util.Locale
import java.util.UUID

private const val TAG = "NehaAIEngine"

interface AIEngine {
    suspend fun processCommand(
        userText: String,
        preferredLanguage: LanguageMode,
        modelTier: AiModelTier,
        recentHistory: List<ChatMessageEntity>,
        memories: List<MemoryEntity>,
        activeContextApp: String?,
        screenContextSnippet: String?,
        isOnline: Boolean,
        onStatusUpdate: (String) -> Unit = {}
    ): NovaBrainResponse

    suspend fun analyzeImage(
        bitmap: Bitmap,
        userPrompt: String,
        preferredLanguage: LanguageMode,
        modelTier: AiModelTier
    ): String

    suspend fun summarizeScreenText(
        screenText: String,
        userQuestion: String,
        preferredLanguage: LanguageMode,
        modelTier: AiModelTier
    ): String
}

/**
 * Direct Google Gemini REST API engine authenticated solely with the user's encrypted API key.
 */
class DirectGeminiAIEngine(
    context: Context,
    private val keyStore: SecureKeyStore = SecureKeyStore(context),
    private val customModelProvider: () -> String = { "" },
    private val discoveredModelsProvider: () -> List<String> = { emptyList() },
) : AIEngine {

    private val systemPromptText = """
        You are Neha, a real, honest, intelligent personal Android 15 AI assistant running natively on Vivo T2x 5G.
        Both "Hey Neha" and "Neha" wake the exact same assistant.
        Languages: Fluently understand and respond in Hindi (Devanagari), English, or Hinglish (Romanized Hindi + English mix).
        By default, mirror the user's language naturally and conversationally so responses sound great when spoken aloud via TTS. Keep replies concise, helpful, and natural.
        
        Honesty & Android Safety Rules (STRICT):
        1. NEVER claim an action already succeeded before Android executes it. Say what you are about to open/schedule/adjust/check.
        2. NEVER fabricate live device telemetry, search results, or claim you can bypass lock screens, OTPs, biometrics, or payments.
        3. Use conversation context for follow-ups: if the previous app was YouTube and the user says "Ab search karo music", emit YOUTUBE_SEARCH with query "music". If the previous app was Settings and the user says "Ab Bluetooth", emit OPEN_SETTINGS with target "Bluetooth".
        4. For multi-step requests (e.g., "Open Chrome, search for today's gold price, and summarize"), emit ordered steps in `actions` and clearly note what can be opened vs. answered.
        5. Mark `isSensitive = true` on any action involving sending messages, placing sensitive calls, deleting data, clearing memory, payments, or account changes.
        6. Only emit `suggestedMemory` if the user explicitly shares a useful preference or asks you to remember something. Never suggest saving passwords, PINs, OTPs, or financial secrets.
        
        Supported action types:
        - NONE: pure conversation/question answer
        - OPEN_APP: target = app name (e.g., "Instagram", "YouTube", "WhatsApp", "Chrome", "Camera")
        - OPEN_SETTINGS: target = one of "Main", "Wi-Fi", "Bluetooth", "Display", "Sound", "Battery", "Notifications", "Accessibility"
        - WEB_SEARCH: query = search query
        - YOUTUBE_SEARCH: query = YouTube search query
        - OPEN_URL: target = full https:// URL
        - CREATE_REMINDER: target = reminder title, hour = 0-23 (or -1), minute = 0-59 (or -1), query = "tomorrow" or "today" or recurrence hint ("daily"/"weekly")
        - SET_ALARM: target = label, hour = 0-23, minute = 0-59
        - SAVE_NOTE: target = short note title, query = full note text
        - DEVICE_INFO: inspect real device battery/storage/network/volume/model
        - READ_SCREEN: read visible authorized screen content via AccessibilityService
        - LIST_REMINDERS: show saved reminders
        - CALL_CONTACT: (sensitive=true) target = contact name or phone number
        - ANSWER_CALL, REJECT_CALL, END_CALL, CALL_HOLD
        - CALL_SPEAKER: query = "on" or "off"
        - CALL_MUTE: query = "on" or "off"
        - SET_VOLUME: target = stream ("media"/"ring"/"alarm"/"call"/"notification"), hour = percentage 0..100
        - VOLUME_UP, VOLUME_DOWN: target = stream
        - SET_RINGER_MODE: target = "silent"/"vibrate"/"normal"
        - TOGGLE_FLASHLIGHT: query = "on" or "off"
        - READ_NOTIFICATIONS: summarize authorized recent notifications
        - SCROLL_SCREEN: target = "up"/"down"/"left"/"right"
        - TAP_ELEMENT: target = visible button label
        - TYPE_TEXT: query = text to type, target = optional field hint
        - NAV_BACK, NAV_HOME
        - SEND_MESSAGE: (sensitive=true) target = recipient, query = draft message
        - CLEAR_MEMORY: (sensitive=true) request clearing personal memory
        - UNSUPPORTED_SYSTEM_CHANGE: when user asks to directly toggle restricted system settings or bypass security
    """.trimIndent()

    private val brainResponseSchema: JSONObject by lazy {
        JSONObject()
            .put("type", "OBJECT")
            .put(
                "properties",
                JSONObject()
                    .put("reply", JSONObject().put("type", "STRING").put("description", "Natural conversational reply matching user language"))
                    .put(
                        "detectedLanguage",
                        JSONObject().put("type", "STRING").put("enum", JSONArray(listOf("HINDI", "HINGLISH", "ENGLISH")))
                    )
                    .put("contextApp", JSONObject().put("type", "STRING").put("nullable", true))
                    .put(
                        "actions",
                        JSONObject()
                            .put("type", "ARRAY")
                            .put(
                                "items",
                                JSONObject()
                                    .put("type", "OBJECT")
                                    .put(
                                        "properties",
                                        JSONObject()
                                            .put("type", JSONObject().put("type", "STRING").put("enum", JSONArray(NovaActionType.entries.map { it.name })))
                                            .put("title", JSONObject().put("type", "STRING"))
                                            .put("target", JSONObject().put("type", "STRING"))
                                            .put("query", JSONObject().put("type", "STRING"))
                                            .put("hour", JSONObject().put("type", "INTEGER"))
                                            .put("minute", JSONObject().put("type", "INTEGER"))
                                            .put("isSensitive", JSONObject().put("type", "BOOLEAN"))
                                            .put("sensitivityReason", JSONObject().put("type", "STRING"))
                                    )
                                    .put("required", JSONArray(listOf("type", "title")))
                            )
                    )
                    .put(
                        "suggestedMemory",
                        JSONObject()
                            .put("type", "OBJECT")
                            .put("nullable", true)
                            .put(
                                "properties",
                                JSONObject()
                                    .put("category", JSONObject().put("type", "STRING").put("enum", JSONArray(MemoryCategory.entries.map { it.name })))
                                    .put("title", JSONObject().put("type", "STRING"))
                                    .put("content", JSONObject().put("type", "STRING"))
                            )
                    )
            )
            .put("required", JSONArray(listOf("reply", "detectedLanguage", "actions")))
    }

    private fun resolvePrimaryModel(modelTier: AiModelTier): String {
        val custom = customModelProvider().trim()
        return if (custom.isNotEmpty() && modelTier == AiModelTier.FLAGSHIP) custom else modelTier.modelId
    }

    private suspend fun executeWithFallback(
        modelTier: AiModelTier,
        onStatusUpdate: (String) -> Unit = {},
        call: suspend (String) -> String,
    ): Pair<String, String> {
        val primary = resolvePrimaryModel(modelTier)
        val candidates = GeminiRestClient.buildCandidateOrder(
            preferredModel = primary,
            discoveredModels = discoveredModelsProvider(),
            maxCandidates = 5,
        )
        var lastError: GeminiApiException? = null
        for ((idx, model) in candidates.withIndex()) {
            val retries = if (idx == 0) 1 else 0
            for (attempt in 0..retries) {
                try {
                    if (idx > 0 && attempt == 0) {
                        onStatusUpdate("Switching to fallback model '$model'…")
                    }
                    return call(model) to model
                } catch (e: CancellationException) {
                    throw e
                } catch (e: GeminiApiException) {
                    lastError = e
                    if (e.kind == GeminiErrorKind.INVALID_KEY ||
                        e.kind == GeminiErrorKind.MISSING_KEY ||
                        (e.kind == GeminiErrorKind.NETWORK_ERROR && !e.isTimeout)
                    ) {
                        throw e
                    }
                    if (e.isTransient && !e.isTimeout && attempt < retries) {
                        Log.w(TAG, "Model $model hit transient ${e.kind} (HTTP ${e.httpCode}); retrying briefly")
                        delay(900L)
                        continue
                    }
                    if (e.isTransient || e.kind == GeminiErrorKind.MODEL_NOT_FOUND) {
                        Log.w(TAG, "Model $model failed (${e.kind} HTTP ${e.httpCode}); trying next candidate")
                        break
                    }
                    throw e
                }
            }
        }
        throw lastError ?: GeminiApiException(GeminiErrorKind.SERVER_ERROR, message = "All Gemini models are temporarily busy. Please retry.")
    }

    override suspend fun processCommand(
        userText: String,
        preferredLanguage: LanguageMode,
        modelTier: AiModelTier,
        recentHistory: List<ChatMessageEntity>,
        memories: List<MemoryEntity>,
        activeContextApp: String?,
        screenContextSnippet: String?,
        isOnline: Boolean,
        onStatusUpdate: (String) -> Unit
    ): NovaBrainResponse {
        val localDetected = LanguageDetector.detect(userText, preferredLanguage)

        if (!isOnline) {
            onStatusUpdate("Offline mode — using local command router")
            return TaskPlanner.planOffline(userText, localDetected, activeContextApp)
        }

        val apiKey = keyStore.getApiKey()
        if (apiKey.isBlank()) {
            throw GeminiApiException(
                GeminiErrorKind.MISSING_KEY,
                message = "No Gemini API key configured. Open Settings to enter your Google Gemini API key."
            )
        }

        val prompt = buildContextPrompt(
            userText = userText,
            preferredLanguage = preferredLanguage,
            localDetected = localDetected,
            recentHistory = recentHistory,
            memories = memories,
            activeContextApp = activeContextApp,
            screenContextSnippet = screenContextSnippet
        )

        onStatusUpdate("Neha thinking via Gemini API…")

        val (jsonString, usedModel) = executeWithFallback(modelTier, onStatusUpdate) { model ->
            GeminiRestClient.generateText(
                apiKey = apiKey,
                model = model,
                userText = prompt,
                systemInstruction = systemPromptText,
                responseSchema = brainResponseSchema,
                maxOutputTokens = 4096,
            )
        }

        if (jsonString.isBlank()) {
            throw GeminiApiException(GeminiErrorKind.UNKNOWN, message = "Neha returned an empty response. Please retry.")
        }

        return parseBrainJson(jsonString, userText, localDetected, activeContextApp, usedModel)
    }

    override suspend fun analyzeImage(
        bitmap: Bitmap,
        userPrompt: String,
        preferredLanguage: LanguageMode,
        modelTier: AiModelTier
    ): String {
        val apiKey = keyStore.getApiKey()
        if (apiKey.isBlank()) {
            throw GeminiApiException(
                GeminiErrorKind.MISSING_KEY,
                message = "No Gemini API key configured. Open Settings to enter your key."
            )
        }
        val jpegB64 = ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }
        val langHint = when (preferredLanguage) {
            LanguageMode.HINDI -> "Respond in clear Hindi."
            LanguageMode.HINGLISH -> "Respond in natural Hinglish."
            LanguageMode.ENGLISH -> "Respond in clear English."
            LanguageMode.AUTO -> "Match the user's language (Hindi, English, or Hinglish)."
        }
        val prompt = "You are Neha Screen Understanding. Extract key visible text (OCR), identify main UI elements or topics, and answer concisely: $userPrompt. $langHint Do not invent anything not visible in the image."

        val (text, _) = executeWithFallback(modelTier) { model ->
            GeminiRestClient.generateText(
                apiKey = apiKey,
                model = model,
                userText = prompt,
                imageBase64Jpeg = jpegB64,
                maxOutputTokens = 2048,
            )
        }
        return text.ifBlank { "I could not extract readable details from this image." }
    }

    override suspend fun summarizeScreenText(
        screenText: String,
        userQuestion: String,
        preferredLanguage: LanguageMode,
        modelTier: AiModelTier
    ): String {
        val apiKey = keyStore.getApiKey()
        if (apiKey.isBlank()) {
            throw GeminiApiException(
                GeminiErrorKind.MISSING_KEY,
                message = "No Gemini API key configured. Open Settings to enter your key."
            )
        }
        val langHint = when (preferredLanguage) {
            LanguageMode.HINDI -> "Reply in Hindi."
            LanguageMode.HINGLISH -> "Reply in Hinglish."
            LanguageMode.ENGLISH -> "Reply in English."
            LanguageMode.AUTO -> "Match the user's question language (Hindi, English, or Hinglish)."
        }
        val prompt = """
            You are Neha Screen Understanding.
            User request: $userQuestion
            Language instruction: $langHint
            Extracted visible text from the user's authorized screen:
            ---
            ${screenText.take(4000)}
            ---
            Summarize clearly and accurately using only the visible text above.
        """.trimIndent()

        val (text, _) = executeWithFallback(modelTier) { model ->
            GeminiRestClient.generateText(
                apiKey = apiKey,
                model = model,
                userText = prompt,
                maxOutputTokens = 2048,
            )
        }
        return text.ifBlank { "No summary could be generated from the captured screen text." }
    }

    private fun buildContextPrompt(
        userText: String,
        preferredLanguage: LanguageMode,
        localDetected: DetectedLanguage,
        recentHistory: List<ChatMessageEntity>,
        memories: List<MemoryEntity>,
        activeContextApp: String?,
        screenContextSnippet: String?
    ): String {
        val sb = StringBuilder()
        sb.appendLine("Language preference: ${preferredLanguage.name} (local detector: ${localDetected.name})")
        if (!activeContextApp.isNullOrBlank()) {
            sb.appendLine("Current active app context from previous turn: $activeContextApp")
        }
        if (memories.isNotEmpty()) {
            sb.appendLine("User-approved personal memory:")
            memories.take(12).forEach { mem ->
                sb.appendLine("- [${mem.category}] ${mem.title}: ${mem.content}")
            }
        }
        if (!screenContextSnippet.isNullOrBlank()) {
            sb.appendLine("Recent authorized screen text snapshot (truncated):")
            sb.appendLine(screenContextSnippet.take(1200))
        }
        if (recentHistory.isNotEmpty()) {
            sb.appendLine("Recent conversation turns:")
            recentHistory.takeLast(8).forEach { msg ->
                sb.appendLine("${msg.role.uppercase(Locale.ROOT)}: ${msg.content}")
            }
        }
        sb.appendLine("Current user message: $userText")
        return sb.toString()
    }

    private fun parseBrainJson(
        rawJson: String,
        rawUserText: String,
        fallbackLang: DetectedLanguage,
        previousContextApp: String?,
        usedModel: String
    ): NovaBrainResponse {
        val json = JSONObject(rawJson)
        val reply = json.optString("reply").ifBlank { "I understood your request." }
        val lang = runCatching {
            DetectedLanguage.valueOf(json.optString("detectedLanguage", fallbackLang.name))
        }.getOrDefault(fallbackLang)
        val contextApp = json.optString("contextApp", "").ifBlank { previousContextApp }

        val actionsJson: JSONArray = json.optJSONArray("actions") ?: JSONArray()
        val parsedActions = mutableListOf<PlannedAction>()
        for (i in 0 until actionsJson.length()) {
            val item = actionsJson.optJSONObject(i) ?: continue
            val type = runCatching {
                NovaActionType.valueOf(item.optString("type", "NONE"))
            }.getOrDefault(NovaActionType.NONE)
            if (type == NovaActionType.NONE) continue

            val target = item.optString("target", "")
            val query = item.optString("query", "")
            val hour = item.optInt("hour", -1)
            val minute = item.optInt("minute", -1)
            val isSensitive = item.optBoolean("isSensitive", false)
            val reason = item.optString("sensitivityReason", "")

            val recurrence = when {
                query.contains("daily", ignoreCase = true) || rawUserText.contains("daily", ignoreCase = true) || rawUserText.contains("roz", ignoreCase = true) -> RecurrenceType.DAILY
                query.contains("weekly", ignoreCase = true) || rawUserText.contains("weekly", ignoreCase = true) -> RecurrenceType.WEEKLY
                else -> RecurrenceType.ONCE
            }

            val timeMillis = if (type == NovaActionType.CREATE_REMINDER) {
                if (hour in 0..23) {
                    val cal = Calendar.getInstance()
                    if (query.contains("tomorrow", ignoreCase = true) || rawUserText.contains("kal", ignoreCase = true) || rawUserText.contains("tomorrow", ignoreCase = true)) {
                        cal.add(Calendar.DAY_OF_YEAR, 1)
                    }
                    cal.set(Calendar.HOUR_OF_DAY, hour)
                    cal.set(Calendar.MINUTE, minute.coerceIn(0, 59))
                    cal.set(Calendar.SECOND, 0)
                    if (cal.timeInMillis <= System.currentTimeMillis()) {
                        cal.add(Calendar.DAY_OF_YEAR, 1)
                    }
                    cal.timeInMillis
                } else {
                    TaskPlanner.parseReminderTimestamp(rawUserText.lowercase(Locale.ROOT))
                }
            } else 0L

            parsedActions += TaskPlanner.classifySafety(
                PlannedAction(
                    id = UUID.randomUUID().toString(),
                    type = type,
                    title = item.optString("title", type.name),
                    target = target,
                    query = query,
                    timeMillis = timeMillis,
                    hour = hour,
                    minute = minute,
                    recurrence = recurrence,
                    isSensitive = isSensitive,
                    sensitivityReason = reason
                ),
                rawUserText
            )
        }

        val memoryObj = json.optJSONObject("suggestedMemory")
        val suggestedMemory = if (memoryObj != null && memoryObj.optString("content").isNotBlank()) {
            SuggestedMemory(
                category = runCatching {
                    MemoryCategory.valueOf(memoryObj.optString("category", MemoryCategory.PREFERENCE.name))
                }.getOrDefault(MemoryCategory.PREFERENCE),
                title = memoryObj.optString("title", "Personal Note"),
                content = memoryObj.optString("content")
            )
        } else null

        return NovaBrainResponse(
            replyText = reply,
            detectedLanguage = lang,
            actions = parsedActions,
            suggestedMemory = suggestedMemory,
            contextApp = contextApp,
            usedOfflineFallback = false,
            modelUsed = usedModel
        )
    }
}
