package com.example.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class GeminiErrorKind {
    MISSING_KEY,
    INVALID_KEY,
    QUOTA_EXCEEDED,
    MODEL_NOT_FOUND,
    NETWORK_ERROR,
    SERVER_ERROR,
    UNKNOWN,
}

class GeminiApiException(
    val kind: GeminiErrorKind,
    val httpCode: Int = 0,
    val modelName: String = "",
    override val message: String,
    val isTimeout: Boolean = false,
) : RuntimeException(message) {
    val isTransient: Boolean
        get() = kind == GeminiErrorKind.QUOTA_EXCEEDED || kind == GeminiErrorKind.SERVER_ERROR || isTimeout
}

sealed interface GeminiConnectionStatus {
    data object NotConfigured : GeminiConnectionStatus
    data class Testing(val detail: String = "Contacting Google Gemini API…") : GeminiConnectionStatus
    data class Connected(
        val verifiedModel: String,
        val availableModels: List<String>,
        val detail: String,
        val fallbackFromModel: String? = null,
    ) : GeminiConnectionStatus
    data class KeyValidBusy(
        val attemptedModels: List<String>,
        val availableModels: List<String>,
        val message: String,
    ) : GeminiConnectionStatus
    data class Failed(
        val kind: GeminiErrorKind,
        val message: String,
        val availableModels: List<String> = emptyList(),
    ) : GeminiConnectionStatus
}

/**
 * Direct Google Gemini REST API client (generativelanguage.googleapis.com/v1beta).
 * Authenticates solely with the user's Gemini API key via the x-goog-api-key header.
 */
object GeminiRestClient {

    private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    /** Current recommended text/chat fallback order (non-deprecated models). */
    val RECOMMENDED_TEXT_MODELS = listOf(
        "gemini-3.8-flash",
        "gemini-3.5-flash-lite",
        "gemini-3.1-flash-lite",
        "gemini-3.1-pro-preview",
        "gemma-4-31b-it",
        "gemma-4-26b-a4b-it",
    )

    private val EXCLUDED_SUBSTRINGS = listOf(
        "embedding",
        "tts",
        "imagen",
        "-image",
        "omni",
        "veo",
        "transcribe",
        "live",
        "native-audio",
        "audio-dialog",
        "robotics",
        "computer-use",
        "deep-research",
        "aqa",
        "bisect",
    )

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private val probeClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .readTimeout(18, TimeUnit.SECONDS)
            .build()
    }

    suspend fun listGenerateContentModels(apiKey: String): List<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            throw GeminiApiException(
                GeminiErrorKind.MISSING_KEY,
                message = "Enter your Gemini API key in Settings first."
            )
        }
        val req = Request.Builder()
            .url("$BASE_URL/models?pageSize=100")
            .header("x-goog-api-key", cleanKey)
            .get()
            .build()

        try {
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw classifyHttpError(resp.code, body)
                }
                parseModelNames(body)
            }
        } catch (e: GeminiApiException) {
            throw e
        } catch (e: IOException) {
            throw GeminiApiException(
                GeminiErrorKind.NETWORK_ERROR,
                message = "Network error contacting Gemini API: ${e.message ?: "check your internet connection"}."
            )
        }
    }

    /**
     * Verifies API key validity via GET /v1beta/models, then probes preferredModel with a quick
     * retry on transient 503/429 spikes and automatic fallback across other available text models.
     */
    suspend fun testConnection(
        apiKey: String,
        preferredModel: String,
        onProgress: (String) -> Unit = {},
    ): GeminiConnectionStatus = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) return@withContext GeminiConnectionStatus.NotConfigured

        onProgress("Verifying API key & loading models from Google…")
        val models = try {
            listGenerateContentModels(cleanKey)
        } catch (e: GeminiApiException) {
            return@withContext GeminiConnectionStatus.Failed(e.kind, e.message)
        }

        val cleanPreferred = preferredModel.trim().removePrefix("models/").ifBlank { RECOMMENDED_TEXT_MODELS.first() }
        val candidates = buildCandidateOrder(cleanPreferred, models, maxCandidates = 6)

        val transientErrors = mutableListOf<String>()
        var lastError: GeminiApiException? = null
        val attempted = mutableListOf<String>()

        for ((idx, candidate) in candidates.withIndex()) {
            attempted.add(candidate)
            val retries = if (idx == 0) 1 else 0
            for (attempt in 0..retries) {
                onProgress(
                    if (attempt == 0) "Testing '$candidate' (${models.size} models listed)…"
                    else "Google busy on '$candidate', retrying…"
                )
                try {
                    val reply = generateText(
                        apiKey = cleanKey,
                        model = candidate,
                        userText = "OK",
                        maxOutputTokens = 16,
                        clientOverride = probeClient,
                    )
                    val isFallback = candidate != cleanPreferred
                    val detail = if (!isFallback) {
                        "Connected • Verified '$candidate' (${models.size} models available${if (reply.isNotBlank()) ", test replied" else ""})"
                    } else {
                        "Key valid & connected! '$cleanPreferred' was busy/unavailable, so '$candidate' was verified instead (${models.size} models available)."
                    }
                    return@withContext GeminiConnectionStatus.Connected(
                        verifiedModel = candidate,
                        availableModels = models,
                        detail = detail,
                        fallbackFromModel = if (isFallback) cleanPreferred else null,
                    )
                } catch (e: GeminiApiException) {
                    lastError = e
                    if (e.kind == GeminiErrorKind.INVALID_KEY || (e.kind == GeminiErrorKind.NETWORK_ERROR && !e.isTimeout)) {
                        return@withContext GeminiConnectionStatus.Failed(
                            kind = e.kind,
                            message = e.message,
                            availableModels = models,
                        )
                    }
                    if (e.isTransient && !e.isTimeout && attempt < retries) {
                        delay(1200L)
                        continue
                    }
                    val codeLabel = when {
                        e.isTimeout -> "timeout"
                        e.httpCode > 0 -> "HTTP ${e.httpCode}"
                        else -> e.kind.name
                    }
                    transientErrors.add("$candidate ($codeLabel)")
                    break
                }
            }
        }

        // If Google listed models cleanly, the key itself IS valid — only generation was blocked by congestion/quota.
        if (models.isNotEmpty() && lastError != null && (lastError.isTransient || lastError.kind == GeminiErrorKind.MODEL_NOT_FOUND)) {
            return@withContext GeminiConnectionStatus.KeyValidBusy(
                attemptedModels = attempted,
                availableModels = models,
                message = "API key IS VALID (${models.size} models listed by Google), but generation returned high demand / quota limits on: ${transientErrors.joinToString(", ")}. Try again shortly or pick another model chip below.",
            )
        }

        GeminiConnectionStatus.Failed(
            kind = lastError?.kind ?: GeminiErrorKind.UNKNOWN,
            message = lastError?.message ?: "Could not verify any Gemini model.",
            availableModels = models,
        )
    }

    suspend fun generateText(
        apiKey: String,
        model: String,
        userText: String,
        systemInstruction: String? = null,
        imageBase64Jpeg: String? = null,
        responseSchema: JSONObject? = null,
        maxOutputTokens: Int = 2048,
        clientOverride: OkHttpClient? = null,
    ): String = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            throw GeminiApiException(
                GeminiErrorKind.MISSING_KEY,
                message = "No Gemini API key configured. Open Settings to add your key."
            )
        }
        val cleanModel = model.trim().removePrefix("models/")
        if (cleanModel.isEmpty()) {
            throw GeminiApiException(
                GeminiErrorKind.MODEL_NOT_FOUND,
                message = "No Gemini model configured."
            )
        }

        val payload = buildGenerateContentBody(
            userText = userText,
            systemInstruction = systemInstruction,
            imageBase64Jpeg = imageBase64Jpeg,
            responseSchema = responseSchema,
            maxOutputTokens = maxOutputTokens,
        )

        val req = Request.Builder()
            .url("$BASE_URL/models/$cleanModel:generateContent")
            .header("x-goog-api-key", cleanKey)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        try {
            (clientOverride ?: httpClient).newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw classifyHttpError(resp.code, body, cleanModel)
                }
                extractGeneratedText(body)
            }
        } catch (e: GeminiApiException) {
            throw e
        } catch (e: IOException) {
            val timedOut = e is java.io.InterruptedIOException ||
                (e.message?.contains("timeout", ignoreCase = true) == true)
            throw GeminiApiException(
                GeminiErrorKind.NETWORK_ERROR,
                modelName = cleanModel,
                message = "Network error reaching Gemini API: ${e.message ?: "connection failed"}.",
                isTimeout = timedOut,
            )
        }
    }

    internal fun isTextModelCandidate(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        if (!lower.startsWith("gemini") && !lower.startsWith("gemma")) return false
        return EXCLUDED_SUBSTRINGS.none { lower.contains(it) }
    }

    internal fun buildCandidateOrder(
        preferredModel: String,
        discoveredModels: List<String>,
        maxCandidates: Int = 6,
    ): List<String> {
        val cleanPreferred = preferredModel.trim().removePrefix("models/")
        val pool = discoveredModels.ifEmpty { RECOMMENDED_TEXT_MODELS }
        val poolSet = pool.toSet()
        val ordered = LinkedHashSet<String>()

        if (cleanPreferred.isNotEmpty() && (discoveredModels.isEmpty() || cleanPreferred in poolSet)) {
            ordered.add(cleanPreferred)
        }
        // Prefer current recommended models that exist in the key's live model list
        for (rec in RECOMMENDED_TEXT_MODELS) {
            if (discoveredModels.isEmpty() || rec in poolSet) {
                ordered.add(rec)
            }
        }
        // Append any remaining non-deprecated models reported by Google
        for (m in pool) {
            if (isTextModelCandidate(m) && !m.startsWith("gemini-1.5") && !m.startsWith("gemini-2.0")) {
                ordered.add(m)
            }
        }
        // Last resort: any remaining discovered text model
        for (m in pool) {
            if (isTextModelCandidate(m)) ordered.add(m)
        }
        return ordered.take(maxCandidates)
    }

    internal fun buildGenerateContentBody(
        userText: String,
        systemInstruction: String?,
        imageBase64Jpeg: String?,
        responseSchema: JSONObject?,
        maxOutputTokens: Int,
    ): JSONObject {
        val parts = JSONArray()
        if (!imageBase64Jpeg.isNullOrBlank()) {
            parts.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject()
                        .put("mime_type", "image/jpeg")
                        .put("data", imageBase64Jpeg)
                )
            )
        }
        parts.put(JSONObject().put("text", userText))

        val genCfg = JSONObject().put("maxOutputTokens", maxOutputTokens)
        if (responseSchema != null) {
            genCfg.put("responseMimeType", "application/json")
            genCfg.put("responseSchema", responseSchema)
        }

        return JSONObject().apply {
            if (!systemInstruction.isNullOrBlank()) {
                put(
                    "system_instruction",
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
                )
            }
            put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            put("generationConfig", genCfg)
        }
    }

    internal fun parseModelNames(rawJson: String): List<String> {
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("models") ?: return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val methods = obj.optJSONArray("supportedGenerationMethods") ?: continue
            var supportsGenerate = false
            for (j in 0 until methods.length()) {
                if (methods.optString(j) == "generateContent") {
                    supportsGenerate = true
                    break
                }
            }
            if (!supportsGenerate) continue
            val name = obj.optString("name").removePrefix("models/")
            if (isTextModelCandidate(name)) {
                out.add(name)
            }
        }
        val rank = RECOMMENDED_TEXT_MODELS.withIndex().associate { (i, m) -> m to i }
        return out.distinct().sortedWith(
            compareBy<String> { rank[it] ?: Int.MAX_VALUE }
                .thenByDescending { it }
        )
    }

    internal fun extractGeneratedText(rawJson: String): String {
        val root = runCatching { JSONObject(rawJson) }.getOrElse {
            throw GeminiApiException(GeminiErrorKind.UNKNOWN, message = "Malformed Gemini response JSON.")
        }
        val candidates = root.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) {
            val blockReason = root.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
            if (blockReason.isNotBlank()) {
                throw GeminiApiException(GeminiErrorKind.UNKNOWN, message = "Gemini blocked this request ($blockReason).")
            }
            throw GeminiApiException(GeminiErrorKind.UNKNOWN, message = "Gemini returned an empty response.")
        }
        val parts = candidates.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            ?: return ""
        val answerSb = StringBuilder()
        val fallbackSb = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            val t = part.optString("text").orEmpty()
            if (t.isEmpty()) continue
            fallbackSb.append(t)
            if (!part.optBoolean("thought", false)) {
                answerSb.append(t)
            }
        }
        return (if (answerSb.isNotEmpty()) answerSb else fallbackSb).toString().trim()
    }

    /**
     * Sends a multi-turn REST generateContent call with optional function declarations
     * (used by AlexaAgentRunner for autonomous Observe → Plan → Act → Verify loops).
     */
    suspend fun generateRawWithFallback(
        apiKey: String,
        preferredModel: String,
        availableModels: List<String>,
        contents: JSONArray,
        systemInstruction: String? = null,
        tools: JSONArray? = null,
        maxOutputTokens: Int = 2048,
    ): Pair<JSONObject, String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            throw GeminiApiException(GeminiErrorKind.MISSING_KEY, message = "Enter your Gemini API key in Settings first.")
        }
        val candidates = buildCandidateOrder(preferredModel, availableModels, maxCandidates = 5)
        var lastError: GeminiApiException? = null
        for ((idx, model) in candidates.withIndex()) {
            val retries = if (idx == 0) 1 else 0
            for (attempt in 0..retries) {
                val payload = JSONObject().apply {
                    if (!systemInstruction.isNullOrBlank()) {
                        put(
                            "system_instruction",
                            JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
                        )
                    }
                    put("contents", contents)
                    if (tools != null && tools.length() > 0) put("tools", tools)
                    put("generationConfig", JSONObject().put("maxOutputTokens", maxOutputTokens))
                }
                val req = Request.Builder()
                    .url("$BASE_URL/models/$model:generateContent")
                    .header("x-goog-api-key", cleanKey)
                    .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                try {
                    httpClient.newCall(req).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            throw classifyHttpError(resp.code, body, model)
                        }
                        return@withContext JSONObject(body) to model
                    }
                } catch (e: GeminiApiException) {
                    lastError = e
                    if (e.kind == GeminiErrorKind.INVALID_KEY || e.kind == GeminiErrorKind.NETWORK_ERROR) throw e
                    if (e.isTransient && attempt < retries) {
                        delay(900L)
                        continue
                    }
                    if (e.isTransient || e.kind == GeminiErrorKind.MODEL_NOT_FOUND) break
                    throw e
                } catch (e: IOException) {
                    throw GeminiApiException(
                        GeminiErrorKind.NETWORK_ERROR,
                        modelName = model,
                        message = "Network error reaching Gemini API: ${e.message ?: "connection failed"}."
                    )
                }
            }
        }
        throw lastError ?: GeminiApiException(GeminiErrorKind.SERVER_ERROR, message = "All Gemini models are busy. Please retry.")
    }

    internal fun classifyHttpError(httpCode: Int, rawBody: String, modelName: String = ""): GeminiApiException {
        val apiMsg = runCatching {
            JSONObject(rawBody).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("")
        val lower = apiMsg.lowercase(Locale.ROOT)
        val detail = apiMsg.ifBlank { "HTTP $httpCode" }
        val modelTag = if (modelName.isNotBlank()) " on '$modelName'" else ""

        return when {
            httpCode == 401 || (httpCode in setOf(400, 403) &&
                (lower.contains("api key") || lower.contains("api_key") || lower.contains("permission") || lower.contains("unauthenticated"))) ->
                GeminiApiException(
                    GeminiErrorKind.INVALID_KEY,
                    httpCode,
                    modelName,
                    "Invalid or restricted Gemini API key ($detail). Check or replace your key in Settings."
                )

            httpCode == 429 || lower.contains("quota") || lower.contains("rate limit") || lower.contains("resource_exhausted") ->
                GeminiApiException(
                    GeminiErrorKind.QUOTA_EXCEEDED,
                    httpCode,
                    modelName,
                    "Gemini API quota/rate limit (HTTP $httpCode$modelTag): $detail"
                )

            httpCode == 404 || lower.contains("not found") || lower.contains("not supported for generatecontent") ->
                GeminiApiException(
                    GeminiErrorKind.MODEL_NOT_FOUND,
                    httpCode,
                    modelName,
                    "Model unavailable (HTTP $httpCode$modelTag): $detail"
                )

            httpCode in setOf(500, 502, 503, 504) || lower.contains("overloaded") || lower.contains("unavailable") || lower.contains("high demand") ->
                GeminiApiException(
                    GeminiErrorKind.SERVER_ERROR,
                    httpCode,
                    modelName,
                    "Google servers busy (HTTP $httpCode$modelTag): $detail"
                )

            else ->
                GeminiApiException(
                    GeminiErrorKind.UNKNOWN,
                    httpCode,
                    modelName,
                    "Gemini API error (HTTP $httpCode$modelTag): $detail"
                )
        }
    }
}
