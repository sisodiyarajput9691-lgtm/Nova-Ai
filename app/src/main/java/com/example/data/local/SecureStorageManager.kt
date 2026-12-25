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
    val heyNehaThreshold: Float = 0.15f,
    val nehaThreshold: Float = 0.22f,
    val wakeBoostScore: Float = 2.50f,
    val autoSleepSeconds: Int = 45,
    val speakWakeGreeting: Boolean = true,
    val openAppOnBackgroundWake: Boolean = true,
    // Opt-in Unanswered Auto AI Call Receptionist (OFF by default)
    val autoAnswerAiCallEnabled: Boolean = false,
    val autoAnswerDelaySeconds: Int = 20,
    val autoAnswerCallerScope: String = "all",
    val aiCallOwnerName: String = "",
    val aiCallPersonaNote: String = "",
    val aiCallAudioUsage: String = "alarm",
    val aiCallVoiceGain: Float = 1.6f,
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
        val OPEN_APP_ON_BG_WAKE = booleanPreferencesKey("neha_open_app_bg_wake")
        val AUTO_ANSWER_AI_CALL = booleanPreferencesKey("neha_auto_answer_ai_call")
        val AUTO_ANSWER_DELAY_SEC = intPreferencesKey("neha_auto_answer_delay_sec")
        val AUTO_ANSWER_CALLER_SCOPE = stringPreferencesKey("neha_auto_answer_scope")
        val AI_CALL_OWNER_NAME = stringPreferencesKey("neha_ai_call_owner_name")
        val AI_CALL_PERSONA_NOTE = stringPreferencesKey("neha_ai_call_persona_note")
        val AI_CALL_AUDIO_USAGE = stringPreferencesKey("neha_ai_call_audio_usage")
        val AI_CALL_VOICE_GAIN = floatPreferencesKey("neha_ai_call_voice_gain")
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
            heyNehaThreshold = (prefs[Keys.HEY_NEHA_THRESHOLD] ?: 0.15f).coerceIn(0.10f, 0.60f),
            nehaThreshold = (prefs[Keys.NEHA_THRESHOLD] ?: 0.22f).coerceIn(0.15f, 0.70f),
            wakeBoostScore = (prefs[Keys.WAKE_BOOST_SCORE] ?: 2.50f).coerceIn(1.0f, 2.8f),
            autoSleepSeconds = prefs[Keys.AUTO_SLEEP_SECONDS] ?: 45,
            speakWakeGreeting = prefs[Keys.SPEAK_WAKE_GREETING] ?: true,
            openAppOnBackgroundWake = prefs[Keys.OPEN_APP_ON_BG_WAKE] ?: true,
            autoAnswerAiCallEnabled = prefs[Keys.AUTO_ANSWER_AI_CALL] ?: false,
            autoAnswerDelaySeconds = (prefs[Keys.AUTO_ANSWER_DELAY_SEC] ?: 20).coerceIn(5, 35),
            autoAnswerCallerScope = prefs[Keys.AUTO_ANSWER_CALLER_SCOPE] ?: "all",
            aiCallOwnerName = prefs[Keys.AI_CALL_OWNER_NAME] ?: "",
            aiCallPersonaNote = prefs[Keys.AI_CALL_PERSONA_NOTE] ?: "",
            aiCallAudioUsage = prefs[Keys.AI_CALL_AUDIO_USAGE] ?: "alarm",
            aiCallVoiceGain = (prefs[Keys.AI_CALL_VOICE_GAIN] ?: 1.6f).coerceIn(1.0f, 2.2f),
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

    suspend fun setOpenAppOnBackgroundWake(enabled: Boolean) {
        context.novaDataStore.edit { it[Keys.OPEN_APP_ON_BG_WAKE] = enabled }
    }

    suspend fun setAutoAnswerAiCallEnabled(enabled: Boolean) {
        context.novaDataStore.edit { it[Keys.AUTO_ANSWER_AI_CALL] = enabled }
    }

    suspend fun setAutoAnswerDelaySeconds(seconds: Int) {
        context.novaDataStore.edit { it[Keys.AUTO_ANSWER_DELAY_SEC] = seconds.coerceIn(5, 35) }
    }

    suspend fun setAutoAnswerCallerScope(scope: String) {
        context.novaDataStore.edit { it[Keys.AUTO_ANSWER_CALLER_SCOPE] = scope }
    }

    suspend fun setAiCallOwnerName(name: String) {
        context.novaDataStore.edit { it[Keys.AI_CALL_OWNER_NAME] = name.trim().take(48) }
    }

    suspend fun setAiCallPersonaNote(note: String) {
        context.novaDataStore.edit { it[Keys.AI_CALL_PERSONA_NOTE] = note.trim().take(300) }
    }

    suspend fun setAiCallAudioUsage(usage: String) {
        context.novaDataStore.edit { it[Keys.AI_CALL_AUDIO_USAGE] = usage }
    }

    suspend fun setAiCallVoiceGain(gain: Float) {
        context.novaDataStore.edit { it[Keys.AI_CALL_VOICE_GAIN] = gain.coerceIn(1.0f, 2.2f) }
    }
}
