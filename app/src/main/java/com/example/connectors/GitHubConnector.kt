package com.example.connectors

import android.util.Base64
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
 * Direct GitHub REST API connector + universal custom webhook connector (n8n/Zapier/Apps Script/custom server).
 */
object GitHubConnector {

    private const val API = "https://api.github.com"
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    suspend fun testConnection(keyStore: SecureKeyStore): ConnectorResult = withContext(Dispatchers.IO) {
        val token = keyStore.getSecret(VaultSecretKey.GITHUB_TOKEN)
        if (token.isBlank()) return@withContext ConnectorResult(false, "GitHub Personal Access Token not set.")
        val req = baseReq("$API/user", token).get().build()
        runJson(req) { body ->
            val login = JSONObject(body).optString("login")
            ConnectorResult(true, "GitHub connected as @$login.", login)
        }
    }

    suspend fun listRepos(keyStore: SecureKeyStore, limit: Int = 20): ConnectorResult = withContext(Dispatchers.IO) {
        val token = keyStore.getSecret(VaultSecretKey.GITHUB_TOKEN)
        if (token.isBlank()) return@withContext ConnectorResult(false, "GitHub token not configured in Settings.")
        val req = baseReq("$API/user/repos?sort=updated&per_page=${limit.coerceIn(1, 50)}", token).get().build()
        runJson(req) { body ->
            val arr = JSONArray(body)
            val list = (0 until arr.length()).mapNotNull {
                val r = arr.optJSONObject(it) ?: return@mapNotNull null
                val name = r.optString("full_name")
                val priv = if (r.optBoolean("private")) "private" else "public"
                "$name ($priv)"
            }
            ConnectorResult(true, "Found ${list.size} repo(s).", list.joinToString("\n"))
        }
    }

    suspend fun createRepo(
        keyStore: SecureKeyStore,
        name: String,
        description: String = "",
        isPrivate: Boolean = false,
    ): ConnectorResult = withContext(Dispatchers.IO) {
        val token = keyStore.getSecret(VaultSecretKey.GITHUB_TOKEN)
        if (token.isBlank()) return@withContext ConnectorResult(false, "GitHub token not configured in Settings.")
        val payload = JSONObject()
            .put("name", name.trim())
            .put("description", description.trim())
            .put("private", isPrivate)
            .put("auto_init", true)
        val req = baseReq("$API/user/repos", token)
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        runJson(req) { body ->
            val obj = JSONObject(body)
            val full = obj.optString("full_name")
            val html = obj.optString("html_url")
            ConnectorResult(true, "Created GitHub repo $full.", html)
        }
    }

    suspend fun readFile(
        keyStore: SecureKeyStore,
        owner: String,
        repo: String,
        path: String,
    ): ConnectorResult = withContext(Dispatchers.IO) {
        val token = keyStore.getSecret(VaultSecretKey.GITHUB_TOKEN)
        if (token.isBlank()) return@withContext ConnectorResult(false, "GitHub token not configured in Settings.")
        val cleanPath = path.trim().trimStart('/')
        val req = baseReq("$API/repos/${owner.trim()}/${repo.trim()}/contents/$cleanPath", token).get().build()
        runJson(req) { body ->
            val obj = JSONObject(body)
            val b64 = obj.optString("content").replace("\n", "")
            val decoded = runCatching { String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8) }.getOrDefault("")
            ConnectorResult(true, "Read $cleanPath (${decoded.length} chars).", decoded.take(4000))
        }
    }

    suspend fun upsertFile(
        keyStore: SecureKeyStore,
        owner: String,
        repo: String,
        path: String,
        content: String,
        commitMessage: String,
        branch: String = "",
    ): ConnectorResult = withContext(Dispatchers.IO) {
        val token = keyStore.getSecret(VaultSecretKey.GITHUB_TOKEN)
        if (token.isBlank()) return@withContext ConnectorResult(false, "GitHub token not configured in Settings.")
        val cleanOwner = owner.trim()
        val cleanRepo = repo.trim()
        val cleanPath = path.trim().trimStart('/')
        val url = "$API/repos/$cleanOwner/$cleanRepo/contents/$cleanPath"

        // Lookup existing SHA so updates work seamlessly alongside creates.
        val existingSha = runCatching {
            http.newCall(baseReq(url + if (branch.isNotBlank()) "?ref=$branch" else "", token).get().build())
                .execute().use { r ->
                    if (r.isSuccessful) JSONObject(r.body?.string().orEmpty()).optString("sha") else ""
                }
        }.getOrDefault("")

        val payload = JSONObject()
            .put("message", commitMessage.ifBlank { "Update $cleanPath via Alexa" })
            .put("content", Base64.encodeToString(content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
            .apply {
                if (existingSha.isNotBlank()) put("sha", existingSha)
                if (branch.isNotBlank()) put("branch", branch)
            }
        val req = baseReq(url, token).put(payload.toString().toRequestBody(JSON_MEDIA)).build()
        runJson(req) { body ->
            val html = runCatching { JSONObject(body).optJSONObject("content")?.optString("html_url").orEmpty() }.getOrDefault("")
            ConnectorResult(true, "${if (existingSha.isNotBlank()) "Updated" else "Created"} $cleanOwner/$cleanRepo/$cleanPath.", html)
        }
    }

    suspend fun createIssue(
        keyStore: SecureKeyStore,
        owner: String,
        repo: String,
        title: String,
        bodyText: String,
    ): ConnectorResult = withContext(Dispatchers.IO) {
        val token = keyStore.getSecret(VaultSecretKey.GITHUB_TOKEN)
        if (token.isBlank()) return@withContext ConnectorResult(false, "GitHub token not configured in Settings.")
        val payload = JSONObject().put("title", title.trim()).put("body", bodyText.trim())
        val req = baseReq("$API/repos/${owner.trim()}/${repo.trim()}/issues", token)
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        runJson(req) { body ->
            val obj = JSONObject(body)
            ConnectorResult(true, "Opened issue #${obj.optInt("number")}: ${obj.optString("title")}", obj.optString("html_url"))
        }
    }

    private fun baseReq(url: String, token: String): Request.Builder = Request.Builder()
        .url(url)
        .header("Authorization", "Bearer $token")
        .header("Accept", "application/vnd.github+json")
        .header("User-Agent", "Alexa-Android-Agent/5.0")

    private fun runJson(req: Request, onOk: (String) -> ConnectorResult): ConnectorResult {
        return try {
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val msg = runCatching { JSONObject(body).optString("message") }.getOrDefault("").ifBlank { body.take(200) }
                    ConnectorResult(false, "GitHub HTTP ${resp.code}: $msg")
                } else {
                    onOk(body)
                }
            }
        } catch (e: IOException) {
            ConnectorResult(false, "GitHub network error: ${e.message ?: "connection failed"}")
        }
    }
}

/**
 * Universal webhook bridge — lets Alexa trigger user-configured n8n, Zapier, Make,
 * Google Apps Script, Discord, or custom server automations for literally any external service.
 */
object UniversalHttpConnector {

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    suspend fun callWebhook(
        keyStore: SecureKeyStore,
        eventName: String,
        payloadJson: String,
        overrideUrl: String = "",
    ): ConnectorResult = withContext(Dispatchers.IO) {
        val target = overrideUrl.trim().ifBlank { keyStore.getSecret(VaultSecretKey.CUSTOM_WEBHOOK_URL) }
        if (target.isBlank()) {
            return@withContext ConnectorResult(
                false,
                "No Custom Webhook URL saved. Add one in Settings → Connected Services (works with n8n, Zapier, Make, Apps Script, etc.)."
            )
        }
        if (!target.startsWith("https://")) {
            return@withContext ConnectorResult(false, "Only https:// webhook URLs are allowed.")
        }
        val bodyObj = JSONObject().apply {
            put("source", "alexa-android")
            put("event", eventName.ifBlank { "voice_command" })
            put("timestamp", System.currentTimeMillis())
            val parsed = runCatching { JSONObject(payloadJson) }.getOrNull()
            put("data", parsed ?: JSONObject().put("text", payloadJson))
        }
        val req = Request.Builder()
            .url(target)
            .post(bodyObj.toString().toRequestBody(JSON_MEDIA))
            .build()
        try {
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty().take(2500)
                if (resp.isSuccessful) {
                    ConnectorResult(true, "Webhook replied HTTP ${resp.code}.", body.ifBlank { "OK" })
                } else {
                    ConnectorResult(false, "Webhook HTTP ${resp.code}: ${body.take(200)}")
                }
            }
        } catch (e: IOException) {
            ConnectorResult(false, "Webhook network error: ${e.message ?: "connection failed"}")
        }
    }
}
