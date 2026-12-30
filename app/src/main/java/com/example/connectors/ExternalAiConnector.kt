package com.example.connectors

import com.example.data.local.SecureKeyStore
import com.example.data.local.VaultSecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Optional direct connectors for OpenAI (ChatGPT) and Anthropic (Claude).
 * Credentials live encrypted in SecureKeyStore (AES-256-GCM).
 * If a key is not set, Alexa transparently uses the In-App Agent Browser or external app instead.
 */
object ExternalAiConnector {

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    const val DEFAULT_OPENAI_MODEL = "gpt-4.1-mini"
    const val DEFAULT_CLAUDE_MODEL = "claude-sonnet-4-20250514"

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    suspend fun testOpenAI(keyStore: SecureKeyStore): ConnectorResult =
        askOpenAI(keyStore, "Reply with just: OK", model = DEFAULT_OPENAI_MODEL, maxTokens = 16)

    suspend fun askOpenAI(
        keyStore: SecureKeyStore,
        prompt: String,
        model: String = DEFAULT_OPENAI_MODEL,
        maxTokens: Int = 1024,
    ): ConnectorResult = withContext(Dispatchers.IO) {
        val key = keyStore.getSecret(VaultSecretKey.OPENAI_API_KEY)
        if (key.isBlank()) {
            return@withContext ConnectorResult(
                false,
                "OpenAI API key not set. Add it in Settings → Connected Services, or ask me to open ChatGPT in the Agent Browser."
            )
        }
        val payload = JSONObject()
            .put("model", model.ifBlank { DEFAULT_OPENAI_MODEL })
            .put("max_tokens", maxTokens)
            .put(
                "messages",
                JSONArray().put(JSONObject().put("role", "user").put("content", prompt))
            )
        val req = Request.Builder()
            .url("https://api.openai.com/v1/chat/completions")
            .header("Authorization", "Bearer $key")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        try {
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }
                        .getOrNull().orEmpty().ifBlank { body.take(200) }
                    return@withContext ConnectorResult(false, "OpenAI HTTP ${resp.code}: $err")
                }
                val text = runCatching {
                    JSONObject(body)
                        .optJSONArray("choices")
                        ?.optJSONObject(0)
                        ?.optJSONObject("message")
                        ?.optString("content")
                        .orEmpty()
                        .trim()
                }.getOrDefault("")
                ConnectorResult(true, "ChatGPT replied (${model.ifBlank { DEFAULT_OPENAI_MODEL }}).", text.ifBlank { "Empty response." })
            }
        } catch (e: IOException) {
            ConnectorResult(false, "OpenAI network error: ${e.message ?: "connection failed"}")
        }
    }

    suspend fun testClaude(keyStore: SecureKeyStore): ConnectorResult =
        askClaude(keyStore, "Reply with just: OK", model = DEFAULT_CLAUDE_MODEL, maxTokens = 16)

    suspend fun askClaude(
        keyStore: SecureKeyStore,
        prompt: String,
        model: String = DEFAULT_CLAUDE_MODEL,
        maxTokens: Int = 1024,
    ): ConnectorResult = withContext(Dispatchers.IO) {
        val key = keyStore.getSecret(VaultSecretKey.ANTHROPIC_API_KEY)
        if (key.isBlank()) {
            return@withContext ConnectorResult(
                false,
                "Anthropic Claude API key not set. Add it in Settings → Connected Services, or ask me to open Claude in the Agent Browser."
            )
        }
        val payload = JSONObject()
            .put("model", model.ifBlank { DEFAULT_CLAUDE_MODEL })
            .put("max_tokens", maxTokens)
            .put(
                "messages",
                JSONArray().put(JSONObject().put("role", "user").put("content", prompt))
            )
        val req = Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .header("x-api-key", key)
            .header("anthropic-version", "2023-06-01")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        try {
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }
                        .getOrNull().orEmpty().ifBlank { body.take(200) }
                    return@withContext ConnectorResult(false, "Claude HTTP ${resp.code}: $err")
                }
                val text = runCatching {
                    val arr = JSONObject(body).optJSONArray("content") ?: JSONArray()
                    buildString {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            if (obj.optString("type") == "text") append(obj.optString("text"))
                        }
                    }.trim()
                }.getOrDefault("")
                ConnectorResult(true, "Claude replied (${model.ifBlank { DEFAULT_CLAUDE_MODEL }}).", text.ifBlank { "Empty response." })
            }
        } catch (e: IOException) {
            ConnectorResult(false, "Claude network error: ${e.message ?: "connection failed"}")
        }
    }
}
