package com.example.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class VaultSecretKey(val prefPrefix: String, val label: String) {
    SUPABASE_URL("vault_supabase_url", "Supabase Project URL"),
    SUPABASE_KEY("vault_supabase_key", "Supabase API Key"),
    SUPABASE_PAT("vault_supabase_pat", "Supabase Access Token"),
    OPENAI_API_KEY("vault_openai_key", "OpenAI API Key"),
    ANTHROPIC_API_KEY("vault_anthropic_key", "Anthropic Claude Key"),
    GITHUB_TOKEN("vault_github_token", "GitHub Token"),
    CUSTOM_WEBHOOK_URL("vault_webhook_url", "Custom Webhook URL"),
}

data class ConnectorKeyPreviews(
    val geminiKey: String = "",
    val supabaseUrl: String = "",
    val supabaseKey: String = "",
    val supabasePat: String = "",
    val openAiKey: String = "",
    val anthropicKey: String = "",
    val githubToken: String = "",
    val webhookUrl: String = "",
)

/**
 * Stores user-entered API keys & connector tokens encrypted locally using Android Keystore (AES-256-GCM).
 * Preserves the original Gemini key slots so upgrades from v3/v4 keep existing keys intact.
 * Keys are never hardcoded, committed, backed up, or written to logs.
 */
class SecureKeyStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveApiKey(apiKey: String) = saveSlot(KEY_IV, KEY_CIPHERTEXT, apiKey)
    fun getApiKey(): String = getSlot(KEY_IV, KEY_CIPHERTEXT)
    fun hasApiKey(): Boolean = getApiKey().isNotBlank()
    fun clearApiKey() = clearSlot(KEY_IV, KEY_CIPHERTEXT)

    fun saveSecret(slot: VaultSecretKey, value: String) {
        saveSlot("${slot.prefPrefix}_iv", "${slot.prefPrefix}_ct", value)
    }

    fun getSecret(slot: VaultSecretKey): String =
        getSlot("${slot.prefPrefix}_iv", "${slot.prefPrefix}_ct")

    fun hasSecret(slot: VaultSecretKey): Boolean = getSecret(slot).isNotBlank()

    fun clearSecret(slot: VaultSecretKey) {
        clearSlot("${slot.prefPrefix}_iv", "${slot.prefPrefix}_ct")
    }

    fun getAllPreviews(): ConnectorKeyPreviews = ConnectorKeyPreviews(
        geminiKey = maskKey(getApiKey()),
        supabaseUrl = getSecret(VaultSecretKey.SUPABASE_URL),
        supabaseKey = maskKey(getSecret(VaultSecretKey.SUPABASE_KEY)),
        supabasePat = maskKey(getSecret(VaultSecretKey.SUPABASE_PAT)),
        openAiKey = maskKey(getSecret(VaultSecretKey.OPENAI_API_KEY)),
        anthropicKey = maskKey(getSecret(VaultSecretKey.ANTHROPIC_API_KEY)),
        githubToken = maskKey(getSecret(VaultSecretKey.GITHUB_TOKEN)),
        webhookUrl = maskUrl(getSecret(VaultSecretKey.CUSTOM_WEBHOOK_URL)),
    )

    private fun saveSlot(ivKey: String, ctKey: String, rawValue: String) {
        val clean = rawValue.trim()
        if (clean.isEmpty()) {
            clearSlot(ivKey, ctKey)
            return
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(clean.toByteArray(Charsets.UTF_8))

        prefs.edit()
            .putString(ivKey, Base64.encodeToString(iv, Base64.NO_WRAP))
            .putString(ctKey, Base64.encodeToString(ciphertext, Base64.NO_WRAP))
            .apply()
    }

    private fun getSlot(ivKey: String, ctKey: String): String {
        val ivB64 = prefs.getString(ivKey, null) ?: return ""
        val ctB64 = prefs.getString(ctKey, null) ?: return ""
        return try {
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            val ct = Base64.decode(ctB64, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    private fun clearSlot(ivKey: String, ctKey: String) {
        prefs.edit().remove(ivKey).remove(ctKey).apply()
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null)
        if (existing is SecretKey) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "neha_direct_gemini_key_v1" // preserved for upgrade compatibility
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFS_NAME = "neha_encrypted_api_store" // preserved for upgrade compatibility
        private const val KEY_IV = "gemini_api_key_iv"
        private const val KEY_CIPHERTEXT = "gemini_api_key_ct"

        fun maskKey(raw: String): String {
            val clean = raw.trim()
            if (clean.isEmpty()) return ""
            if (clean.length <= 8) return "••••••••"
            return "${clean.take(4)}••••••${clean.takeLast(4)}"
        }

        fun maskUrl(raw: String): String {
            val clean = raw.trim()
            if (clean.isEmpty()) return ""
            val host = clean.substringAfter("://", clean).substringBefore("/")
            return if (clean.length > host.length + 12) "https://$host/•••" else clean
        }
    }
}
