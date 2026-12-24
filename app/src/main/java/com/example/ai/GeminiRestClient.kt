package com.example.ai

import kotlinx.coroutines.Dispatchers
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
    override val message: String,
) : RuntimeException(message) {
    val isTransient: Boolean
        get() = kind == GeminiErrorKind.QUOTA_EXCEEDED || kind == GeminiErrorKind.SERVER_ERROR
}

sealed interface GeminiConnectionStatus {
    data object NotConfigured : GeminiConnectionStatus
    data object Testing : GeminiConnectionStatus
    data class Connected(
        val verifiedModel: String,
        val availableModels: List<String>,
        val detail: String,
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

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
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

    suspend fun testConnection(apiKey: String, preferredModel: String): GeminiConnectionStatus =
        withContext(Dispatchers.IO) {
            val cleanKey = apiKey.trim()
            if (cleanKey.isEmpty()) return@withContext GeminiConnectionStatus.NotConfigured

            val models = try {
                listGenerateContentModels(cleanKey)
            } catch (e: GeminiApiException) {
                return@withContext GeminiConnectionStatus.Failed(e.kind, e.message)
            }

            val cleanModel = preferredModel.trim().removePrefix("models/")
            if (cleanModel.isNotEmpty() && models.isNotEmpty() && models.none { it == cleanModel }) {
                return@withContext GeminiConnectionStatus.Failed(
                    kind = GeminiErrorKind.MODEL_NOT_FOUND,
                    message = "Key is valid, but model '$cleanModel' is not listed for your key. Pick one from the loaded models below.",
                    availableModels = models,
                )
            }

            val probeModel = cleanModel.ifBlank { models.firstOrNull() ?: "gemini-3.8-flash" }
            return@withContext try {
                val reply = generateText(
                    apiKey = cleanKey,
                    model = probeModel,
                    userText = "Reply with OK.",
                    maxOutputTokens = 16,
                )
                GeminiConnectionStatus.Connected(
                    verifiedModel = probeModel,
                    availableModels = models,
                    detail = "Connected • Verified '$probeModel' (${models.size} models available${if (reply.isNotBlank()) ", test replied" else ""})",
                )
            } catch (e: GeminiApiException) {
                GeminiConnectionStatus.Failed(
                    kind = e.kind,
                    message = e.message,
                    availableModels = models,
                )
            }
        }

    suspend fun generateText(
        apiKey: String,
        model: String,
        userText: String,
        systemInstruction: String? = null,
        imageBase64Jpeg: String? = null,
        responseSchema: JSONObject? = null,
        maxOutputTokens: Int = 2048,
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
            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw classifyHttpError(resp.code, body)
                }
                extractGeneratedText(body)
            }
        } catch (e: GeminiApiException) {
            throw e
        } catch (e: IOException) {
            throw GeminiApiException(
                GeminiErrorKind.NETWORK_ERROR,
                message = "Network error reaching Gemini API: ${e.message ?: "connection failed"}."
            )
        }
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
            if (name.startsWith("gemini") && !name.contains("embedding") && !name.contains("tts")) {
                out.add(name)
            }
        }
        return out.distinct().sortedDescending()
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
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val t = parts.optJSONObject(i)?.optString("text").orEmpty()
            if (t.isNotEmpty()) sb.append(t)
        }
        return sb.toString().trim()
    }

    internal fun classifyHttpError(httpCode: Int, rawBody: String): GeminiApiException {
        val apiMsg = runCatching {
            JSONObject(rawBody).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("")
        val lower = apiMsg.lowercase(Locale.ROOT)
        val detail = apiMsg.ifBlank { "HTTP $httpCode" }

        return when {
            httpCode == 401 || (httpCode in setOf(400, 403) &&
                (lower.contains("api key") || lower.contains("api_key") || lower.contains("permission") || lower.contains("unauthenticated"))) ->
                GeminiApiException(
                    GeminiErrorKind.INVALID_KEY,
                    httpCode,
                    "Invalid or restricted Gemini API key ($detail). Check or replace your key in Settings."
                )

            httpCode == 429 || lower.contains("quota") || lower.contains("rate limit") || lower.contains("resource_exhausted") ->
                GeminiApiException(
                    GeminiErrorKind.QUOTA_EXCEEDED,
                    httpCode,
                    "Gemini API quota or rate limit exceeded ($detail). Wait briefly or switch model."
                )

            httpCode == 404 || lower.contains("not found") || lower.contains("not supported for generatecontent") ->
                GeminiApiException(
                    GeminiErrorKind.MODEL_NOT_FOUND,
                    httpCode,
                    "Gemini model unavailable ($detail). Fetch available models in Settings and pick a supported one."
                )

            httpCode in setOf(500, 502, 503, 504) || lower.contains("overloaded") || lower.contains("unavailable") ->
                GeminiApiException(
                    GeminiErrorKind.SERVER_ERROR,
                    httpCode,
                    "Gemini servers are temporarily busy ($detail). Please retry."
                )

            else ->
                GeminiApiException(
                    GeminiErrorKind.UNKNOWN,
                    httpCode,
                    "Gemini API error ($httpCode): $detail"
                )
        }
    }
}
