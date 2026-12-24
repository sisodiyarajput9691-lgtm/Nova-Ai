package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.neha.GeminiLiveManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// Preference store name kept as "nova_secure_prefs" to preserve existing user settings on upgrade.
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
    val memoryConsentEnabled: Boolean = true,
    // NEHA Live + Dual Wake Word settings
    val liveModelName: String = GeminiLiveManager.DEFAULT_LIVE_MODEL,
    val liveVoiceName: String = GeminiLiveManager.DEFAULT_LIVE_VOICE,
    val customRestModel: String = "",
    val heyNehaThreshold: Float = 0.20f,
    val nehaThreshold: Float = 0.26f,
    val wakeBoostScore: Float = 2.10f,
    val autoSleepSeconds: Int = 45,
    val speakWakeGreeting: Boolean = true,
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

        val LIVE_MODEL_NAME = stringPreferencesKey("neha_live_model")
        val LIVE_VOICE_NAME = stringPreferencesKey("neha_live_voice")
        val CUSTOM_REST_MODEL = stringPreferencesKey("neha_custom_rest_model")
        val HEY_NEHA_THRESHOLD = floatPreferencesKey("neha_hey_threshold")
        val NEHA_THRESHOLD = floatPreferencesKey("neha_single_threshold")
        val WAKE_BOOST_SCORE = floatPreferencesKey("neha_wake_boost")
        val AUTO_SLEEP_SECONDS = intPreferencesKey("neha_auto_sleep_sec")
        val SPEAK_WAKE_GREETING = booleanPreferencesKey("neha_speak_greeting")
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
            memoryConsentEnabled = prefs[Keys.MEMORY_CONSENT] ?: true,
            liveModelName = prefs[Keys.LIVE_MODEL_NAME] ?: GeminiLiveManager.DEFAULT_LIVE_MODEL,
            liveVoiceName = prefs[Keys.LIVE_VOICE_NAME] ?: GeminiLiveManager.DEFAULT_LIVE_VOICE,
            customRestModel = prefs[Keys.CUSTOM_REST_MODEL] ?: "",
            heyNehaThreshold = (prefs[Keys.HEY_NEHA_THRESHOLD] ?: 0.20f).coerceIn(0.10f, 0.60f),
            nehaThreshold = (prefs[Keys.NEHA_THRESHOLD] ?: 0.26f).coerceIn(0.15f, 0.70f),
            wakeBoostScore = (prefs[Keys.WAKE_BOOST_SCORE] ?: 2.10f).coerceIn(1.0f, 2.8f),
            autoSleepSeconds = prefs[Keys.AUTO_SLEEP_SECONDS] ?: 45,
            speakWakeGreeting = prefs[Keys.SPEAK_WAKE_GREETING] ?: true,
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

    suspend fun setLiveModelName(modelName: String) {
        context.novaDataStore.edit { it[Keys.LIVE_MODEL_NAME] = modelName }
    }

    suspend fun setLiveVoiceName(voiceName: String) {
        context.novaDataStore.edit { it[Keys.LIVE_VOICE_NAME] = voiceName }
    }

    suspend fun setCustomRestModel(modelName: String) {
        context.novaDataStore.edit { it[Keys.CUSTOM_REST_MODEL] = modelName.trim() }
    }

    suspend fun setWakeSensitivity(heyNehaThreshold: Float, nehaThreshold: Float, boost: Float) {
        context.novaDataStore.edit {
            it[Keys.HEY_NEHA_THRESHOLD] = heyNehaThreshold.coerceIn(0.10f, 0.60f)
            it[Keys.NEHA_THRESHOLD] = nehaThreshold.coerceIn(0.15f, 0.70f)
            it[Keys.WAKE_BOOST_SCORE] = boost.coerceIn(1.0f, 2.8f)
        }
    }

    suspend fun setAutoSleepSeconds(seconds: Int) {
        context.novaDataStore.edit { it[Keys.AUTO_SLEEP_SECONDS] = seconds }
    }

    suspend fun setSpeakWakeGreeting(enabled: Boolean) {
        context.novaDataStore.edit { it[Keys.SPEAK_WAKE_GREETING] = enabled }
    }
}
