package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.novaDataStore: DataStore<Preferences> by preferencesDataStore(name = "nova_secure_prefs")

data class NovaPreferences(
    val onboardingCompleted: Boolean = false,
    val permissionsReviewed: Boolean = false,
    val languageMode: LanguageMode = LanguageMode.AUTO,
    val aiModelTier: AiModelTier = AiModelTier.FLAGSHIP,
    val speechRate: Float = 1.0f,
    val preferredVoiceName: String = "",
    val continuousConversation: Boolean = true,
    val voiceOutputMuted: Boolean = false,
    val memoryConsentEnabled: Boolean = true
)

class SecureStorageManager(private val context: Context) {

    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val PERMISSIONS_REVIEWED = booleanPreferencesKey("permissions_reviewed")
        val LANGUAGE_MODE = stringPreferencesKey("language_mode")
        val AI_MODEL_TIER = stringPreferencesKey("ai_model_tier")
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
        val PREFERRED_VOICE = stringPreferencesKey("preferred_voice")
        val CONTINUOUS_CONVERSATION = booleanPreferencesKey("continuous_conversation")
        val VOICE_MUTED = booleanPreferencesKey("voice_muted")
        val MEMORY_CONSENT = booleanPreferencesKey("memory_consent")
    }

    val preferencesFlow: Flow<NovaPreferences> = context.novaDataStore.data.map { prefs ->
        NovaPreferences(
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            permissionsReviewed = prefs[Keys.PERMISSIONS_REVIEWED] ?: false,
            languageMode = runCatching {
                LanguageMode.valueOf(prefs[Keys.LANGUAGE_MODE] ?: LanguageMode.AUTO.name)
            }.getOrDefault(LanguageMode.AUTO),
            aiModelTier = runCatching {
                AiModelTier.valueOf(prefs[Keys.AI_MODEL_TIER] ?: AiModelTier.FLAGSHIP.name)
            }.getOrDefault(AiModelTier.FLAGSHIP),
            speechRate = (prefs[Keys.SPEECH_RATE] ?: 1.0f).coerceIn(0.6f, 1.8f),
            preferredVoiceName = prefs[Keys.PREFERRED_VOICE] ?: "",
            continuousConversation = prefs[Keys.CONTINUOUS_CONVERSATION] ?: true,
            voiceOutputMuted = prefs[Keys.VOICE_MUTED] ?: false,
            memoryConsentEnabled = prefs[Keys.MEMORY_CONSENT] ?: true
        )
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.novaDataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun setPermissionsReviewed(reviewed: Boolean) {
        context.novaDataStore.edit { it[Keys.PERMISSIONS_REVIEWED] = reviewed }
    }

    suspend fun setLanguageMode(mode: LanguageMode) {
        context.novaDataStore.edit { it[Keys.LANGUAGE_MODE] = mode.name }
    }

    suspend fun setAiModelTier(tier: AiModelTier) {
        context.novaDataStore.edit { it[Keys.AI_MODEL_TIER] = tier.name }
    }

    suspend fun setSpeechRate(rate: Float) {
        context.novaDataStore.edit { it[Keys.SPEECH_RATE] = rate.coerceIn(0.6f, 1.8f) }
    }

    suspend fun setPreferredVoiceName(name: String) {
        context.novaDataStore.edit { it[Keys.PREFERRED_VOICE] = name }
    }

    suspend fun setContinuousConversation(enabled: Boolean) {
        context.novaDataStore.edit { it[Keys.CONTINUOUS_CONVERSATION] = enabled }
    }

    suspend fun setVoiceOutputMuted(muted: Boolean) {
        context.novaDataStore.edit { it[Keys.VOICE_MUTED] = muted }
    }

    suspend fun setMemoryConsentEnabled(enabled: Boolean) {
        context.novaDataStore.edit { it[Keys.MEMORY_CONSENT] = enabled }
    }
}
