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
import java.net.URI
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

data class ConnectorResult(
    val ok: Boolean,
    val summary: String,
    val data: String = "",
)

/**
 * Direct Supabase connector (PostgREST Data API + optional Management SQL API).
 * Reads credentials from SecureKeyStore (AES-256-GCM). Never logs keys or tokens.
 */
object SupabaseConnector {

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private const val MGMT_BASE = "https://api.supabase.com/v1"

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    fun isConfigured(keyStore: SecureKeyStore): Boolean {
        val url = keyStore.getSecret(VaultSecretKey.SUPABASE_URL)
        val key = keyStore.getSecret(VaultSecretKey.SUPABASE_KEY)
        val pat = keyStore.getSecret(VaultSecretKey.SUPABASE_PAT)
        return url.isNotBlank() && (key.isNotBlank() || pat.isNotBlank())
    }

    fun extractProjectRef(projectUrl: String): String {
        val clean = projectUrl.trim()
        val host = runCatching { URI(if (clean.contains("://")) clean else "https://$clean").host.orEmpty() }
            .getOrDefault("")
        return if (host.endsWith(".supabase.co", ignoreCase = true)) {
            host.substringBefore(".supabase.co")
        } else {
            ""
        }
    }

    /** Flags destructive SQL so Alexa asks a quick 1-line confirmation instead of running blindly. */
    fun isDestructiveSql(sql: String): Boolean {
        val norm = sql
            .replace(Regex("--[^\\n]*"), " ")
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), " ")
            .lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
            .trim()
        if (norm.contains("drop table") || norm.contains("drop schema") || norm.contains("drop database")) return true
        if (norm.contains("truncate ")) return true
        if (Regex("\\balter\\s+table\\b.*\\bdrop\\b").containsMatchIn(norm)) return true
        if (Regex("\\bdelete\\s+from\\b").containsMatchIn(norm) && !norm.contains(" where ")) return true
        if (Regex("\\bupdate\\b.*\\bset\\b").containsMatchIn(norm) && !norm.contains(" where ")) return true
        return false
    }

    suspend fun testConnection(keyStore: SecureKeyStore): ConnectorResult {
        val url = normalizeBaseUrl(keyStore.getSecret(VaultSecretKey.SUPABASE_URL))
        val key = keyStore.getSecret(VaultSecretKey.SUPABASE_KEY)
        val pat = keyStore.getSecret(VaultSecretKey.SUPABASE_PAT)
        if (url.isBlank()) {
            return ConnectorResult(false, "Supabase Project URL missing. Add it in Settings → Connected Services.")
        }
        if (key.isBlank() && pat.isBlank()) {
            return ConnectorResult(false, "Add a Supabase API key (Anon/Service) or Personal Access Token (sbp_...).")
        }
        val listRes = listTables(keyStore)
        return if (listRes.ok) {
            val mode = if (pat.isNotBlank() && key.isNotBlank()) "Data API + SQL"
            else if (pat.isNotBlank()) "SQL Management API"
            else "PostgREST Data API"
            ConnectorResult(true, "Supabase connected ($mode). ${listRes.summary}", listRes.data)
        } else {
            listRes
        }
    }

    suspend fun listTables(keyStore: SecureKeyStore): ConnectorResult = withContext(Dispatchers.IO) {
        val url = normalizeBaseUrl(keyStore.getSecret(VaultSecretKey.SUPABASE_URL))
        val key = keyStore.getSecret(VaultSecretKey.SUPABASE_KEY)
        val pat = keyStore.getSecret(VaultSecretKey.SUPABASE_PAT)
        if (url.isBlank()) return@withContext ConnectorResult(false, "Supabase URL not configured.")

        if (pat.isNotBlank()) {
            val sqlRes = executeSql(
                keyStore,
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' ORDER BY table_name;"
            )
            if (sqlRes.ok) {
                val arr = runCatching { JSONArray(sqlRes.data) }.getOrNull()
                val names = (0 until (arr?.length() ?: 0)).mapNotNull {
                    arr?.optJSONObject(it)?.optString("table_name")?.takeIf(String::isNotBlank)
                }
                return@withContext ConnectorResult(
                    true,
                    "Found ${names.size} public table(s): ${names.joinToString(", ").ifBlank { "(none)" }}",
                    names.joinToString(", "),
                )
            }
            if (key.isBlank()) return@withContext sqlRes
        }

        if (key.isBlank()) return@withContext ConnectorResult(false, "Supabase API Key not configured.")
        val req = Request.Builder()
            .url("$url/rest/v1/")
            .header("apikey", key)
            .header("Authorization", "Bearer $key")
            .header("Accept", "application/openapi+json")
            .get()
            .build()
        execute(req) { body ->
            val paths = runCatching { JSONObject(body).optJSONObject("paths") }.getOrNull()
            val tables = mutableListOf<String>()
            paths?.keys()?.forEach { p ->
                val clean = p.removePrefix("/")
                if (clean.isNotBlank() && !clean.startsWith("rpc/")) tables.add(clean)
            }
            val sorted = tables.sorted()
            ConnectorResult(
                true,
                "Found ${sorted.size} table(s): ${sorted.joinToString(", ").ifBlank { "(none visible to this key)" }}",
                sorted.joinToString(", "),
            )
        }
    }

    suspend fun selectRows(
        keyStore: SecureKeyStore,
        table: String,
        columns: String = "*",
        filterQuery: String = "",
        limit: Int = 25,
    ): ConnectorResult = withContext(Dispatchers.IO) {
        val (url, key) = requireRestCreds(keyStore) ?: return@withContext missingRestResult()
        val safeTable = table.trim().removePrefix("/")
        if (safeTable.isBlank()) return@withContext ConnectorResult(false, "Table name is required.")
        val safeLimit = limit.coerceIn(1, 200)
        val encodedSelect = URLEncoder.encode(columns.ifBlank { "*" }, "UTF-8")
        val extra = filterQuery.trim().trimStart('&', '?')
        val fullUrl = buildString {
            append("$url/rest/v1/$safeTable?select=$encodedSelect&limit=$safeLimit")
            if (extra.isNotBlank()) append("&$extra")
        }
        val req = Request.Builder()
            .url(fullUrl)
            .header("apikey", key)
            .header("Authorization", "Bearer $key")
            .get()
            .build()
        execute(req) { body ->
            val count = runCatching { JSONArray(body).length() }.getOrDefault(0)
            ConnectorResult(true, "Read $count row(s) from '$safeTable'.", body.take(4000))
        }
    }

    suspend fun insertRow(
        keyStore: SecureKeyStore,
        table: String,
        jsonRow: String,
    ): ConnectorResult = withContext(Dispatchers.IO) {
        val (url, key) = requireRestCreds(keyStore) ?: return@withContext missingRestResult()
        val safeTable = table.trim().removePrefix("/")
        if (safeTable.isBlank()) return@withContext ConnectorResult(false, "Table name is required.")
        val normalizedBody = runCatching {
            val t = jsonRow.trim()
            if (t.startsWith("[")) JSONArray(t).toString() else JSONObject(t).toString()
        }.getOrElse {
            return@withContext ConnectorResult(false, "Invalid JSON row data: ${it.message}")
        }
        val req = Request.Builder()
            .url("$url/rest/v1/$safeTable")
            .header("apikey", key)
            .header("Authorization", "Bearer $key")
            .header("Prefer", "return=representation")
            .post(normalizedBody.toRequestBody(JSON_MEDIA))
            .build()
        execute(req) { body ->
            ConnectorResult(true, "Inserted row into '$safeTable'.", body.take(3000))
        }
    }

    suspend fun updateRows(
        keyStore: SecureKeyStore,
        table: String,
        filterQuery: String,
        patchJson: String,
    ): ConnectorResult = withContext(Dispatchers.IO) {
        val (url, key) = requireRestCreds(keyStore) ?: return@withContext missingRestResult()
        val safeTable = table.trim().removePrefix("/")
        val cleanFilter = filterQuery.trim().trimStart('?', '&')
        if (safeTable.isBlank() || cleanFilter.isBlank()) {
            return@withContext ConnectorResult(false, "Both table name and filter (e.g. id=eq.5) are required for safe update.")
        }
        val bodyStr = runCatching { JSONObject(patchJson).toString() }.getOrElse {
            return@withContext ConnectorResult(false, "Invalid JSON patch: ${it.message}")
        }
        val req = Request.Builder()
            .url("$url/rest/v1/$safeTable?$cleanFilter")
            .header("apikey", key)
            .header("Authorization", "Bearer $key")
            .header("Prefer", "return=representation")
            .patch(bodyStr.toRequestBody(JSON_MEDIA))
            .build()
        execute(req) { body ->
            val count = runCatching { JSONArray(body).length() }.getOrDefault(0)
            ConnectorResult(true, "Updated $count row(s) in '$safeTable'.", body.take(3000))
        }
    }

    suspend fun deleteRows(
        keyStore: SecureKeyStore,
        table: String,
        filterQuery: String,
    ): ConnectorResult = withContext(Dispatchers.IO) {
        val (url, key) = requireRestCreds(keyStore) ?: return@withContext missingRestResult()
        val safeTable = table.trim().removePrefix("/")
        val cleanFilter = filterQuery.trim().trimStart('?', '&')
        if (safeTable.isBlank() || cleanFilter.isBlank()) {
            return@withContext ConnectorResult(false, "Both table name and filter (e.g. id=eq.5) are required to delete rows.")
        }
        val req = Request.Builder()
            .url("$url/rest/v1/$safeTable?$cleanFilter")
            .header("apikey", key)
            .header("Authorization", "Bearer $key")
            .header("Prefer", "return=representation")
            .delete()
            .build()
        execute(req) { body ->
            val count = runCatching { JSONArray(body).length() }.getOrDefault(0)
            ConnectorResult(true, "Deleted $count row(s) from '$safeTable'.", body.take(3000))
        }
    }

    suspend fun executeSql(
        keyStore: SecureKeyStore,
        sqlQuery: String,
    ): ConnectorResult = withContext(Dispatchers.IO) {
        val url = normalizeBaseUrl(keyStore.getSecret(VaultSecretKey.SUPABASE_URL))
        val pat = keyStore.getSecret(VaultSecretKey.SUPABASE_PAT)
        val ref = extractProjectRef(url)
        if (pat.isBlank() || ref.isBlank()) {
            return@withContext ConnectorResult(
                false,
                "SQL mode requires a Supabase Project URL (*.supabase.co) and Personal Access Token (sbp_...) in Settings → Connected Services."
            )
        }
        val payload = JSONObject().put("query", sqlQuery).toString()
        val req = Request.Builder()
            .url("$MGMT_BASE/projects/$ref/database/query")
            .header("Authorization", "Bearer $pat")
            .post(payload.toRequestBody(JSON_MEDIA))
            .build()
        execute(req) { body ->
            ConnectorResult(true, "SQL executed on project '$ref'.", body.take(4000))
        }
    }

    private fun normalizeBaseUrl(raw: String): String {
        val clean = raw.trim().trimEnd('/')
        if (clean.isEmpty()) return ""
        return if (clean.startsWith("http://") || clean.startsWith("https://")) clean else "https://$clean"
    }

    private fun requireRestCreds(keyStore: SecureKeyStore): Pair<String, String>? {
        val url = normalizeBaseUrl(keyStore.getSecret(VaultSecretKey.SUPABASE_URL))
        val key = keyStore.getSecret(VaultSecretKey.SUPABASE_KEY)
        return if (url.isNotBlank() && key.isNotBlank()) url to key else null
    }

    private fun missingRestResult() = ConnectorResult(
        false,
        "Supabase URL and API Key (Anon/Service) are not configured. Add them in Settings → Connected Services, or use the Agent Browser to edit Supabase directly."
    )

    private fun execute(req: Request, onSuccess: (String) -> ConnectorResult): ConnectorResult {
        return try {
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val msg = runCatching {
                        val obj = JSONObject(body)
                        obj.optString("message").ifBlank { obj.optString("error") }
                    }.getOrDefault("").ifBlank { body.take(220) }
                    ConnectorResult(false, "Supabase HTTP ${resp.code}: ${msg.ifBlank { resp.message }}")
                } else {
                    onSuccess(body)
                }
            }
        } catch (e: IOException) {
            ConnectorResult(false, "Supabase network error: ${e.message ?: "connection failed"}")
        }
    }
}
