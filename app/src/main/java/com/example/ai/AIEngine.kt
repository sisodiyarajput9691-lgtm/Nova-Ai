package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.data.local.AiModelTier
import com.example.data.local.ChatMessageEntity
import com.example.data.local.LanguageMode
import com.example.data.local.MemoryCategory
import com.example.data.local.MemoryEntity
import com.example.data.local.RecurrenceType
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

private const val TAG = "NovaAIEngine"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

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

class FirebaseNotConfiguredException(message: String) : IllegalStateException(message)

class FirebaseAIEngine(private val context: Context) : AIEngine {

    private fun ensureFirebaseReady() {
        val status = FirebaseInitDiagnostics.inspect(context)
        if (!status.isInitialized) {
            throw FirebaseNotConfiguredException(
                "Firebase AI Logic is not initialized in this APK (${status.detail}). " +
                    "Ensure app/google-services.json for ${context.packageName} is included when building the APK."
            )
        }
    }

    private val systemPromptText = """
        You are NEHA AI, a real, honest, intelligent personal Android 15 AI assistant running natively on Vivo T2x 5G.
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

    private val brainResponseSchema = Schema.obj(
        properties = mapOf(
            "reply" to Schema.string(description = "Natural conversational reply in Hindi, English, or Hinglish matching user language"),
            "detectedLanguage" to Schema.enumeration(
                values = listOf("HINDI", "HINGLISH", "ENGLISH"),
                description = "Detected language of the user request"
            ),
            "contextApp" to Schema.string(
                description = "Current app context for follow-ups such as YouTube, Settings, Chrome, WhatsApp, or empty string",
                nullable = true
            ),
            "actions" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "type" to Schema.enumeration(
                            values = NovaActionType.entries.map { it.name },
                            description = "Action tool type"
                        ),
                        "title" to Schema.string(description = "Short human-readable step title"),
                        "target" to Schema.string(description = "Target app, setting name, reminder title, URL, or empty"),
                        "query" to Schema.string(description = "Search query, note body, or extra parameter"),
                        "hour" to Schema.integer(description = "24-hour clock hour 0..23 or -1 if unspecified"),
                        "minute" to Schema.integer(description = "Minute 0..59 or -1 if unspecified"),
                        "isSensitive" to Schema.boolean(description = "True if action sends messages, deletes data, involves payments, or changes security settings"),
                        "sensitivityReason" to Schema.string(description = "Reason confirmation is needed, or empty")
                    ),
                    optionalProperties = listOf("target", "query", "hour", "minute", "isSensitive", "sensitivityReason")
                ),
                description = "Ordered list of Android actions to execute (empty array if conversation only)"
            ),
            "suggestedMemory" to Schema.obj(
                properties = mapOf(
                    "category" to Schema.enumeration(
                        values = MemoryCategory.entries.map { it.name },
                        description = "Category of memory"
                    ),
                    "title" to Schema.string(description = "Short memory title"),
                    "content" to Schema.string(description = "Memory detail to remember with user consent")
                ),
                description = "Optional non-sensitive user preference to remember",
                nullable = true
            )
        ),
        optionalProperties = listOf("contextApp", "suggestedMemory")
    )

    private fun structuredConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = brainResponseSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun textConfig(level: ThinkingLevel) = generationConfig {
        maxOutputTokens = 2048
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryStructuredModel by lazy {
        Firebase.ai.generativeModel(
            modelName = AiModelTier.FLAGSHIP.modelId,
            generationConfig = structuredConfig(ThinkingLevel.LOW),
            systemInstruction = content { text(systemPromptText) }
        )
    }

    private val fallbackStructuredModel by lazy {
        Firebase.ai.generativeModel(
            modelName = AiModelTier.FAST.modelId,
            generationConfig = structuredConfig(ThinkingLevel.MINIMAL),
            systemInstruction = content { text(systemPromptText) }
        )
    }

    private val primaryMultimodalModel by lazy {
        Firebase.ai.generativeModel(
            modelName = AiModelTier.FLAGSHIP.modelId,
            generationConfig = textConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackMultimodalModel by lazy {
        Firebase.ai.generativeModel(
            modelName = AiModelTier.FAST.modelId,
            generationConfig = textConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase(Locale.ROOT)
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        useFastDirectly: Boolean,
        block: suspend (GenerativeModel, String) -> T
    ): T {
        if (useFastDirectly) {
            return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback, AiModelTier.FAST.modelId) }
        }
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary, AiModelTier.FLAGSHIP.modelId) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back to flash-lite", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient failure; falling back to flash-lite", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback, AiModelTier.FAST.modelId) }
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

        ensureFirebaseReady()

        val prompt = buildContextPrompt(
            userText = userText,
            preferredLanguage = preferredLanguage,
            localDetected = localDetected,
            recentHistory = recentHistory,
            memories = memories,
            activeContextApp = activeContextApp,
            screenContextSnippet = screenContextSnippet
        )

        onStatusUpdate("NEHA Brain analyzing intent...")

        val (jsonString, usedModel) = runWithFallback(
            primary = primaryStructuredModel,
            fallback = fallbackStructuredModel,
            useFastDirectly = modelTier == AiModelTier.FAST
        ) { model, modelName ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString() to modelName
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("NEHA AI returned an empty response. Please retry.")
        }

        return parseBrainJson(jsonString, userText, localDetected, activeContextApp, usedModel)
    }

    override suspend fun analyzeImage(
        bitmap: Bitmap,
        userPrompt: String,
        preferredLanguage: LanguageMode,
        modelTier: AiModelTier
    ): String {
        ensureFirebaseReady()
        val langHint = when (preferredLanguage) {
            LanguageMode.HINDI -> "Respond in clear Hindi."
            LanguageMode.HINGLISH -> "Respond in natural Hinglish."
            LanguageMode.ENGLISH -> "Respond in clear English."
            LanguageMode.AUTO -> "Match the user's language (Hindi, English, or Hinglish)."
        }
        val promptContent = content {
            image(bitmap)
            text(
                "You are NEHA AI Screen Understanding. Extract key visible text (OCR), identify main UI elements or topics, and answer concisely: $userPrompt. $langHint Do not invent anything not visible in the image."
            )
        }
        val (text, _) = runWithFallback(
            primary = primaryMultimodalModel,
            fallback = fallbackMultimodalModel,
            useFastDirectly = modelTier == AiModelTier.FAST
        ) { model, modelName ->
            val buffer = StringBuilder()
            model.generateContentStream(promptContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) buffer.append(delta)
            }
            buffer.toString() to modelName
        }
        return text.ifBlank { "I could not extract readable details from this image." }
    }

    override suspend fun summarizeScreenText(
        screenText: String,
        userQuestion: String,
        preferredLanguage: LanguageMode,
        modelTier: AiModelTier
    ): String {
        ensureFirebaseReady()
        val langHint = when (preferredLanguage) {
            LanguageMode.HINDI -> "Reply in Hindi."
            LanguageMode.HINGLISH -> "Reply in Hinglish."
            LanguageMode.ENGLISH -> "Reply in English."
            LanguageMode.AUTO -> "Match the user's question language (Hindi, English, or Hinglish)."
        }
        val prompt = """
            You are NEHA AI Screen Understanding.
            User request: $userQuestion
            Language instruction: $langHint
            Extracted visible text from the user's authorized screen:
            ---
            ${screenText.take(4000)}
            ---
            Summarize clearly and accurately using only the visible text above.
        """.trimIndent()

        val (text, _) = runWithFallback(
            primary = primaryMultimodalModel,
            fallback = fallbackMultimodalModel,
            useFastDirectly = modelTier == AiModelTier.FAST
        ) { model, modelName ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) buffer.append(delta)
            }
            buffer.toString() to modelName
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
                    val cal = java.util.Calendar.getInstance()
                    if (query.contains("tomorrow", ignoreCase = true) || rawUserText.contains("kal", ignoreCase = true) || rawUserText.contains("tomorrow", ignoreCase = true)) {
                        cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
                    }
                    cal.set(java.util.Calendar.HOUR_OF_DAY, hour)
                    cal.set(java.util.Calendar.MINUTE, minute.coerceIn(0, 59))
                    cal.set(java.util.Calendar.SECOND, 0)
                    if (cal.timeInMillis <= System.currentTimeMillis()) {
                        cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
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
