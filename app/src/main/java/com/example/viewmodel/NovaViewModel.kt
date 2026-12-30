package com.example.viewmodel

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.agent.AlexaAgentRunner
import com.example.agent.AlexaToolExecutor
import com.example.connectors.ExternalAiConnector
import com.example.connectors.GitHubConnector
import com.example.connectors.SupabaseConnector
import com.example.connectors.UniversalHttpConnector
import com.example.data.local.ConnectorKeyPreviews
import com.example.data.local.VaultSecretKey
import com.example.neha.NehaSafetyGate
import com.example.ai.AIEngine
import com.example.ai.DirectGeminiAIEngine
import com.example.ai.GeminiApiException
import com.example.ai.GeminiConnectionStatus
import com.example.ai.GeminiErrorKind
import com.example.ai.GeminiRestClient
import com.example.ai.LanguageDetector
import com.example.data.local.SecureKeyStore
import com.example.ai.SensitiveActionRequest
import com.example.ai.StepExecutionState
import com.example.ai.SuggestedMemory
import com.example.ai.TaskPlan
import com.example.ai.TaskPlanner
import com.example.automation.AutomationManager
import com.example.automation.ScreenSnapshot
import com.example.automation.ScreenUnderstandingManager
import com.example.data.local.ActionVerificationStatus
import com.example.data.local.AiModelTier
import com.example.data.local.ChatMessageEntity
import com.example.data.local.LanguageMode
import com.example.data.local.MemoryCategory
import com.example.data.local.MemoryEntity
import com.example.data.local.NoteEntity
import com.example.data.local.NovaDatabase
import com.example.data.local.NovaPreferences
import com.example.data.local.RecurrenceType
import com.example.data.local.ReminderEntity
import com.example.data.local.SecureStorageManager
import com.example.data.local.TaskLogEntity
import com.example.device.DeviceControlManager
import com.example.device.DeviceTelemetry
import com.example.device.InstalledAppInfo
import com.example.device.PermissionManager
import com.example.device.PermissionSnapshot
import com.example.device.VolumeControlManager
import com.example.memory.MemoryManager
import com.example.neha.NehaAssistantState
import com.example.neha.NehaRuntimeState
import com.example.neha.NehaVoiceService
import com.example.telecom.CallController
import com.example.telecom.NehaCallUiState
import com.example.reminders.ReminderManager
import com.example.voice.SpeechRecognitionManager
import com.example.voice.TextToSpeechManager
import com.example.voice.TtsVoiceOption
import com.example.voice.VoiceConversationManager
import com.example.voice.VoiceUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "NovaViewModel"

class NovaViewModel(application: Application) : AndroidViewModel(application) {

    private val database = NovaDatabase.getInstance(application)
    private val chatDao = database.chatMessageDao()
    private val taskLogDao = database.taskLogDao()

    val storageManager = SecureStorageManager(application)
    val secureKeyStore = SecureKeyStore(application)
    val permissionManager = PermissionManager(application)
    val deviceControlManager = DeviceControlManager(application)
    val volumeControlManager = VolumeControlManager(application)
    val memoryManager = MemoryManager(database.memoryDao())
    val reminderManager = ReminderManager(application, database.reminderDao(), database.noteDao())

    private val aiEngine: AIEngine = DirectGeminiAIEngine(
        context = application,
        keyStore = secureKeyStore,
        customModelProvider = { preferences.value.customRestModel },
        discoveredModelsProvider = { _availableGeminiModels.value },
    )
    val screenUnderstandingManager = ScreenUnderstandingManager(application, aiEngine)
    val automationManager = AutomationManager(
        context = application,
        deviceControlManager = deviceControlManager,
        volumeControlManager = volumeControlManager,
        permissionManager = permissionManager,
        screenUnderstandingManager = screenUnderstandingManager,
        reminderManager = reminderManager,
        memoryManager = memoryManager,
        taskLogDao = taskLogDao
    )

    private val speechRecognitionManager = SpeechRecognitionManager(application)
    private val textToSpeechManager = TextToSpeechManager(application)
    val voiceConversationManager = VoiceConversationManager(
        speechRecognitionManager = speechRecognitionManager,
        textToSpeechManager = textToSpeechManager,
        scope = viewModelScope
    )

    private val _preferencesLoaded = MutableStateFlow(false)
    val preferencesLoaded: StateFlow<Boolean> = _preferencesLoaded.asStateFlow()

    val preferences: StateFlow<NovaPreferences> = storageManager.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, NovaPreferences())

    val chatMessages: StateFlow<List<ChatMessageEntity>> = chatDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val memories: StateFlow<List<MemoryEntity>> = memoryManager.memoriesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val reminders: StateFlow<List<ReminderEntity>> = reminderManager.remindersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notes: StateFlow<List<NoteEntity>> = reminderManager.notesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val taskLogs: StateFlow<List<TaskLogEntity>> = taskLogDao.observeRecent()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val voiceState: StateFlow<VoiceUiState> = voiceConversationManager.state
    val nehaRuntimeState: StateFlow<NehaRuntimeState> = NehaAssistantState.state
    val callState: StateFlow<NehaCallUiState> = CallController.callState
    val availableVoices: StateFlow<List<TtsVoiceOption>> = voiceConversationManager.availableVoices
    val screenSnapshot: StateFlow<ScreenSnapshot?> = screenUnderstandingManager.latestAccessibilitySnapshot
    val isAccessibilityConnected: StateFlow<Boolean> = screenUnderstandingManager.isAccessibilityConnected

    private val _permissions = MutableStateFlow(permissionManager.getSnapshot())
    val permissions: StateFlow<PermissionSnapshot> = _permissions.asStateFlow()

    private val _geminiStatus = MutableStateFlow<GeminiConnectionStatus>(
        if (secureKeyStore.hasApiKey()) {
            GeminiConnectionStatus.Connected(
                verifiedModel = preferences.value.customRestModel.ifBlank { AiModelTier.FLAGSHIP.modelId },
                availableModels = emptyList(),
                detail = "API key saved (${SecureKeyStore.maskKey(secureKeyStore.getApiKey())}) — tap Test Connection to verify",
            )
        } else {
            GeminiConnectionStatus.NotConfigured
        }
    )
    val geminiStatus: StateFlow<GeminiConnectionStatus> = _geminiStatus.asStateFlow()

    private val _availableGeminiModels = MutableStateFlow<List<String>>(emptyList())
    val availableGeminiModels: StateFlow<List<String>> = _availableGeminiModels.asStateFlow()

    private val _apiKeyPreview = MutableStateFlow(SecureKeyStore.maskKey(secureKeyStore.getApiKey()))
    val apiKeyPreview: StateFlow<String> = _apiKeyPreview.asStateFlow()

    private val _connectorPreviews = MutableStateFlow(secureKeyStore.getAllPreviews())
    val connectorPreviews: StateFlow<ConnectorKeyPreviews> = _connectorPreviews.asStateFlow()

    private val _connectorStatusMap = MutableStateFlow<Map<String, String>>(emptyMap())
    val connectorStatusMap: StateFlow<Map<String, String>> = _connectorStatusMap.asStateFlow()

    private val chatSafetyGate = NehaSafetyGate()
    private val alexaToolExecutor by lazy {
        AlexaToolExecutor(
            context = application,
            safetyGate = chatSafetyGate,
            database = database,
            keyStore = secureKeyStore,
            deviceControl = deviceControlManager,
            volumeControl = volumeControlManager,
            reminderManager = reminderManager,
            preferredModelProvider = { preferences.value.customRestModel.ifBlank { preferences.value.aiModelTier.modelId } },
            availableModelsProvider = { _availableGeminiModels.value },
        )
    }

    private val _telemetry = MutableStateFlow(deviceControlManager.getDeviceTelemetry())
    val telemetry: StateFlow<DeviceTelemetry> = _telemetry.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    private val _activeTaskPlan = MutableStateFlow<TaskPlan?>(null)
    val activeTaskPlan: StateFlow<TaskPlan?> = _activeTaskPlan.asStateFlow()

    private val _pendingSensitiveAction = MutableStateFlow<SensitiveActionRequest?>(null)
    val pendingSensitiveAction: StateFlow<SensitiveActionRequest?> = _pendingSensitiveAction.asStateFlow()

    private val _pendingSuggestedMemory = MutableStateFlow<SuggestedMemory?>(null)
    val pendingSuggestedMemory: StateFlow<SuggestedMemory?> = _pendingSuggestedMemory.asStateFlow()

    private val _aiBusyStatus = MutableStateFlow<String?>(null)
    val aiBusyStatus: StateFlow<String?> = _aiBusyStatus.asStateFlow()

    private val _aiErrorBanner = MutableStateFlow<String?>(null)
    val aiErrorBanner: StateFlow<String?> = _aiErrorBanner.asStateFlow()

    private val _screenAnalysisResult = MutableStateFlow<String?>(null)
    val screenAnalysisResult: StateFlow<String?> = _screenAnalysisResult.asStateFlow()

    private val _activeContextApp = MutableStateFlow<String?>(null)
    val activeContextApp: StateFlow<String?> = _activeContextApp.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _openVoiceRequestSeq = MutableStateFlow(0)
    val openVoiceRequestSeq: StateFlow<Int> = _openVoiceRequestSeq.asStateFlow()

    fun requestOpenVoiceScreen() {
        _openVoiceRequestSeq.value = _openVoiceRequestSeq.value + 1
    }

    fun consumeOpenVoiceRequest() {
        _openVoiceRequestSeq.value = 0
    }

    private var activeCommandJob: Job? = null

    init {
        viewModelScope.launch {
            storageManager.preferencesFlow.collect { prefs ->
                _preferencesLoaded.value = true
                voiceConversationManager.updatePreferences(
                    languageMode = prefs.languageMode,
                    speechRate = prefs.speechRate,
                    preferredVoiceName = prefs.preferredVoiceName,
                    muted = prefs.voiceOutputMuted,
                    continuousEnabled = prefs.continuousConversation
                )
            }
        }
        refreshDeviceAndPermissions()
        loadInstalledApps()
    }

    fun refreshDeviceAndPermissions() {
        _permissions.value = permissionManager.getSnapshot()
        _telemetry.value = deviceControlManager.getDeviceTelemetry()
        _apiKeyPreview.value = SecureKeyStore.maskKey(secureKeyStore.getApiKey())
    }

    fun saveAndTestGeminiApiKey(newKey: String) {
        val clean = newKey.trim()
        if (clean.isEmpty()) {
            _toastMessage.value = "Enter a valid Gemini API key."
            return
        }
        secureKeyStore.saveApiKey(clean)
        _apiKeyPreview.value = SecureKeyStore.maskKey(clean)
        refreshDeviceAndPermissions()
        testGeminiConnection()
    }

    fun clearGeminiApiKey() {
        secureKeyStore.clearApiKey()
        _apiKeyPreview.value = ""
        _availableGeminiModels.value = emptyList()
        _geminiStatus.value = GeminiConnectionStatus.NotConfigured
        refreshDeviceAndPermissions()
        _toastMessage.value = "Gemini API key removed from device."
    }

    fun testGeminiConnection() {
        val key = secureKeyStore.getApiKey()
        if (key.isBlank()) {
            _geminiStatus.value = GeminiConnectionStatus.NotConfigured
            _toastMessage.value = "Save a Gemini API key first."
            return
        }
        val targetModel = preferences.value.customRestModel.ifBlank { preferences.value.aiModelTier.modelId }
        _geminiStatus.value = GeminiConnectionStatus.Testing("Contacting Google Gemini API…")
        viewModelScope.launch {
            val result = GeminiRestClient.testConnection(
                apiKey = key,
                preferredModel = targetModel,
                onProgress = { msg -> _geminiStatus.value = GeminiConnectionStatus.Testing(msg) },
            )
            _geminiStatus.value = result
            when (result) {
                is GeminiConnectionStatus.Connected -> {
                    _availableGeminiModels.value = result.availableModels
                    _toastMessage.value = if (result.fallbackFromModel != null) {
                        "Key valid! Verified '${result.verifiedModel}' ('${result.fallbackFromModel}' was busy)."
                    } else {
                        "Gemini API connected (${result.verifiedModel})!"
                    }
                }
                is GeminiConnectionStatus.KeyValidBusy -> {
                    _availableGeminiModels.value = result.availableModels
                    _toastMessage.value = "Key is valid, but Google models are busy (HTTP 503)."
                }
                is GeminiConnectionStatus.Failed -> {
                    if (result.availableModels.isNotEmpty()) {
                        _availableGeminiModels.value = result.availableModels
                    }
                    _toastMessage.value = result.message
                }
                else -> Unit
            }
            refreshDeviceAndPermissions()
        }
    }

    fun fetchAvailableGeminiModels() {
        val key = secureKeyStore.getApiKey()
        if (key.isBlank()) {
            _toastMessage.value = "Save a Gemini API key first."
            return
        }
        _geminiStatus.value = GeminiConnectionStatus.Testing("Loading models from Google API…")
        viewModelScope.launch {
            try {
                val models = GeminiRestClient.listGenerateContentModels(key)
                _availableGeminiModels.value = models
                val current = preferences.value.customRestModel.ifBlank { preferences.value.aiModelTier.modelId }
                _geminiStatus.value = GeminiConnectionStatus.Connected(
                    verifiedModel = current,
                    availableModels = models,
                    detail = "Key valid! Loaded ${models.size} text models from Google API. Tap Test to verify generation.",
                )
            } catch (e: GeminiApiException) {
                _geminiStatus.value = GeminiConnectionStatus.Failed(e.kind, e.message)
                _toastMessage.value = e.message
            }
        }
    }

    fun setCustomRestModel(modelName: String) {
        viewModelScope.launch { storageManager.setCustomRestModel(modelName) }
    }

    fun saveConnectorSecret(slot: VaultSecretKey, value: String) {
        secureKeyStore.saveSecret(slot, value)
        _connectorPreviews.value = secureKeyStore.getAllPreviews()
        _toastMessage.value = "Saved ${slot.label} (encrypted)."
    }

    fun clearConnectorSecret(slot: VaultSecretKey) {
        secureKeyStore.clearSecret(slot)
        _connectorPreviews.value = secureKeyStore.getAllPreviews()
        _toastMessage.value = "Cleared ${slot.label}."
    }

    fun testConnector(service: String) {
        _connectorStatusMap.value = _connectorStatusMap.value + (service to "Testing…")
        viewModelScope.launch {
            val res = when (service) {
                "supabase" -> SupabaseConnector.testConnection(secureKeyStore)
                "openai" -> ExternalAiConnector.testOpenAI(secureKeyStore)
                "claude" -> ExternalAiConnector.testClaude(secureKeyStore)
                "github" -> GitHubConnector.testConnection(secureKeyStore)
                "webhook" -> UniversalHttpConnector.callWebhook(secureKeyStore, "ping", "{\"test\":true}")
                else -> return@launch
            }
            val prefix = if (res.ok) "✓ " else "✗ "
            _connectorStatusMap.value = _connectorStatusMap.value + (service to "$prefix${res.summary}")
            _toastMessage.value = res.summary
        }
    }

    fun loadInstalledApps() {
        viewModelScope.launch {
            val apps = withContext(Dispatchers.IO) {
                deviceControlManager.getLaunchableApps()
            }
            _installedApps.value = apps
        }
    }

    fun consumeToast() {
        _toastMessage.value = null
    }

    fun clearErrorBanner() {
        _aiErrorBanner.value = null
    }

    fun startVoiceConversation() {
        refreshDeviceAndPermissions()
        if (!_permissions.value.microphoneGranted) {
            voiceConversationManager.reportError("Microphone permission is not granted. Enable Microphone to talk with NEHA.")
            return
        }
        // Pause persistent standby mic first so Android's SpeechRecognizer never conflicts on MIC.
        if (NehaAssistantState.state.value.isStandbyEnabled && !NehaAssistantState.state.value.isPaused) {
            NehaVoiceService.sendAction(getApplication(), NehaVoiceService.ACTION_PAUSE)
        }
        voiceConversationManager.startListening { recognizedText ->
            submitCommand(recognizedText, speakReply = true)
        }
    }

    fun stopVoiceListening() = voiceConversationManager.stopListening()
    fun interruptVoiceSpeaking() = voiceConversationManager.interruptSpeaking()
    fun stopAllVoice() = voiceConversationManager.stopAll()

    fun toggleMute() {
        viewModelScope.launch {
            storageManager.setVoiceOutputMuted(!preferences.value.voiceOutputMuted)
        }
    }

    fun toggleContinuousConversation() {
        viewModelScope.launch {
            storageManager.setContinuousConversation(!preferences.value.continuousConversation)
        }
    }

    fun submitCommand(rawText: String, speakReply: Boolean = false) {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return

        activeCommandJob?.cancel()
        _aiErrorBanner.value = null

        activeCommandJob = viewModelScope.launch {
            val prefs = preferences.value
            val detectedLang = LanguageDetector.detect(trimmed, prefs.languageMode)
            refreshDeviceAndPermissions()
            val online = _telemetry.value.isOnline

            if (speakReply) {
                voiceConversationManager.markProcessing(trimmed)
            }
            _aiBusyStatus.value = if (online) "Alexa reasoning..." else "Offline router analyzing..."

            chatDao.insert(
                ChatMessageEntity(
                    role = "user",
                    content = trimmed,
                    detectedLanguage = detectedLang.displayLabel
                )
            )

            // v5.0 Autonomous Multi-Step Agent Loop for Chrome / Supabase / ChatGPT / Claude / GitHub / Browser tasks
            if (online && secureKeyStore.hasApiKey() && AlexaAgentRunner.shouldUseAutonomousLoop(trimmed)) {
                try {
                    val activeModel = prefs.customRestModel.ifBlank { prefs.aiModelTier.modelId }
                    val systemPrompt = """
                        You are Alexa, a warm, natural, ultra-capable personal Android 15 AI agent.
                        Speak naturally in the user's language (Hindi, Hinglish, or English) — short, friendly, human tone.
                        Use your tools step-by-step (Observe -> Act -> Verify -> Retry) until the user's task is actually done:
                        - For Supabase, ChatGPT, Claude, GitHub, or webhooks: use direct connector tools FIRST if configured, else immediately use Agentic Browser (browser_open with desktop_mode=true for Supabase, browser_read, browser_click, browser_type with submit=true, browser_eval_js, browser_vision).
                        - For external Chrome or any Android app: open_app -> read_screen -> capture_screen_vision + tap_xy -> type_text (auto paste + submit=true) -> wait_ms -> verify.
                        - Never lazily refuse doable tasks. Ask 1-line confirmation ONLY before deletes, destructive SQL, calls, personal messages, or payments.
                        - Never claim success unless the tool returned ok. Report FLAG_SECURE/CAPTCHA/missing logins honestly.
                    """.trimIndent()
                    val runResult = AlexaAgentRunner.run(
                        apiKey = secureKeyStore.getApiKey(),
                        preferredModel = activeModel,
                        availableModels = _availableGeminiModels.value,
                        systemInstruction = systemPrompt,
                        userPrompt = trimmed,
                        executor = alexaToolExecutor,
                        onProgress = { msg -> _aiBusyStatus.value = msg },
                    )
                    chatDao.insert(
                        ChatMessageEntity(
                            role = "assistant",
                            content = runResult.finalReply,
                            detectedLanguage = detectedLang.displayLabel,
                            actionSummary = if (runResult.stepsExecuted.isNotEmpty()) {
                                "Agent (${runResult.stepsExecuted.size} steps): ${runResult.stepsExecuted.distinct().take(4).joinToString(" → ")}"
                            } else runResult.modelUsed,
                            verificationStatus = ActionVerificationStatus.COMPLETED.name,
                        )
                    )
                    if (speakReply) {
                        voiceConversationManager.speakResponse(
                            replyText = runResult.finalReply,
                            detectedLanguage = detectedLang,
                            autoContinueAfterSpeaking = !chatSafetyGate.hasPending(),
                        )
                    }
                    _aiBusyStatus.value = null
                    return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Agent loop fell back to standard brain: ${e.message}")
                }
            }

            try {
                val history = chatDao.getRecent(14).reversed()
                val approvedMemories = memoryManager.getApprovedForPrompt(prefs.memoryConsentEnabled)
                val screenSnippet = screenSnapshot.value?.extractedText

                val brainResponse = aiEngine.processCommand(
                    userText = trimmed,
                    preferredLanguage = prefs.languageMode,
                    modelTier = prefs.aiModelTier,
                    recentHistory = history,
                    memories = approvedMemories,
                    activeContextApp = _activeContextApp.value,
                    screenContextSnippet = screenSnippet,
                    isOnline = online,
                    onStatusUpdate = { status -> _aiBusyStatus.value = status }
                )

                if (!brainResponse.contextApp.isNullOrBlank()) {
                    _activeContextApp.value = brainResponse.contextApp
                }
                if (brainResponse.suggestedMemory != null && prefs.memoryConsentEnabled) {
                    _pendingSuggestedMemory.value = brainResponse.suggestedMemory
                }

                val plan = TaskPlanner.buildPlan(
                    command = trimmed,
                    language = brainResponse.detectedLanguage,
                    actions = brainResponse.actions,
                    activeContextApp = brainResponse.contextApp ?: _activeContextApp.value
                )

                if (plan.steps.isNotEmpty()) {
                    _activeTaskPlan.value = plan
                    val executionSummary = executeTaskPlanSteps(
                        initialPlan = plan,
                        languageMode = prefs.languageMode,
                        modelTier = prefs.aiModelTier,
                        isOnline = online
                    )
                    val combinedReply = buildString {
                        append(brainResponse.replyText)
                        if (executionSummary.extractedDetails.isNotBlank()) {
                            append("\n\n")
                            append(executionSummary.extractedDetails)
                        }
                    }
                    chatDao.insert(
                        ChatMessageEntity(
                            role = "assistant",
                            content = combinedReply,
                            detectedLanguage = brainResponse.detectedLanguage.displayLabel,
                            actionSummary = executionSummary.summaryLine,
                            verificationStatus = executionSummary.primaryStatus.name
                        )
                    )
                    if (speakReply) {
                        voiceConversationManager.speakResponse(
                            replyText = combinedReply,
                            detectedLanguage = brainResponse.detectedLanguage,
                            autoContinueAfterSpeaking = _pendingSensitiveAction.value == null
                        )
                    }
                } else {
                    chatDao.insert(
                        ChatMessageEntity(
                            role = "assistant",
                            content = brainResponse.replyText,
                            detectedLanguage = brainResponse.detectedLanguage.displayLabel,
                            actionSummary = if (brainResponse.usedOfflineFallback) "Offline Mode" else brainResponse.modelUsed,
                            verificationStatus = ActionVerificationStatus.COMPLETED.name
                        )
                    )
                    if (speakReply) {
                        voiceConversationManager.speakResponse(
                            replyText = brainResponse.replyText,
                            detectedLanguage = brainResponse.detectedLanguage
                        )
                    }
                }
            } catch (e: GeminiApiException) {
                Log.e(TAG, "Gemini API error (${e.kind}): ${e.message}")
                val msg = e.message
                _aiErrorBanner.value = msg
                // Always try the local deterministic router for supported device actions even if
                // Gemini REST hit quota/503/timeout/model errors so core phone commands still work!
                val fb = TaskPlanner.planOffline(trimmed, detectedLang, _activeContextApp.value)
                val fallbackPlan = if (fb.actions.isNotEmpty() && fb.actions.any { it.type != com.example.ai.NovaActionType.UNSUPPORTED_SYSTEM_CHANGE }) {
                    if (!fb.contextApp.isNullOrBlank()) _activeContextApp.value = fb.contextApp
                    TaskPlanner.buildPlan(trimmed, fb.detectedLanguage, fb.actions, fb.contextApp ?: _activeContextApp.value)
                } else null
                val replyText = if (fallbackPlan != null && fallbackPlan.steps.isNotEmpty()) {
                    _activeTaskPlan.value = fallbackPlan
                    val summary = executeTaskPlanSteps(fallbackPlan, prefs.languageMode, prefs.aiModelTier, isOnline = false)
                    buildString {
                        append(fb.replyText)
                        append("\n(Ran locally — Gemini API note: ")
                        append(msg)
                        append(")")
                        if (summary.extractedDetails.isNotBlank()) {
                            append("\n\n")
                            append(summary.extractedDetails)
                        }
                    }
                } else {
                    msg
                }
                chatDao.insert(
                    ChatMessageEntity(
                        role = "assistant",
                        content = replyText,
                        detectedLanguage = detectedLang.displayLabel,
                        verificationStatus = if (fallbackPlan != null && fallbackPlan.steps.isNotEmpty()) {
                            ActionVerificationStatus.ATTEMPTED.name
                        } else {
                            ActionVerificationStatus.FAILED.name
                        },
                        actionSummary = "Gemini API: ${e.kind.name}"
                    )
                )
                if (speakReply) {
                    if (fallbackPlan != null && fallbackPlan.steps.isNotEmpty()) {
                        voiceConversationManager.speakResponse(replyText, detectedLang, autoContinueAfterSpeaking = false)
                    } else {
                        voiceConversationManager.reportError(msg)
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Neha inference timed out", e)
                val msg = "Neha timed out waiting for Gemini API. Check your connection and try again."
                _aiErrorBanner.value = msg
                chatDao.insert(
                    ChatMessageEntity(
                        role = "assistant",
                        content = msg,
                        verificationStatus = ActionVerificationStatus.FAILED.name,
                        actionSummary = "Timeout"
                    )
                )
                if (speakReply) voiceConversationManager.reportError(msg)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Neha command failed", e)
                val msg = e.localizedMessage ?: "Neha encountered an unexpected error."
                _aiErrorBanner.value = msg
                chatDao.insert(
                    ChatMessageEntity(
                        role = "assistant",
                        content = "I could not reach Gemini AI right now: $msg",
                        verificationStatus = ActionVerificationStatus.FAILED.name,
                        actionSummary = "AI Error"
                    )
                )
                if (speakReply) voiceConversationManager.reportError(msg)
            } finally {
                _aiBusyStatus.value = null
            }
        }
    }

    private data class PlanRunSummary(
        val summaryLine: String,
        val primaryStatus: ActionVerificationStatus,
        val extractedDetails: String
    )

    private suspend fun executeTaskPlanSteps(
        initialPlan: TaskPlan,
        languageMode: LanguageMode,
        modelTier: AiModelTier,
        isOnline: Boolean,
        startIndex: Int = 0,
        confirmedIndex: Int = -1
    ): PlanRunSummary {
        var currentPlan = initialPlan
        val details = mutableListOf<String>()
        val extracted = mutableListOf<String>()
        var primaryStatus = ActionVerificationStatus.COMPLETED

        for (index in startIndex until currentPlan.steps.size) {
            if (_activeTaskPlan.value?.isCancelled == true) {
                break
            }
            val step = currentPlan.steps[index]
            val userConfirmed = (index == confirmedIndex)

            if (step.action.isSensitive && !userConfirmed) {
                val updatedSteps = currentPlan.steps.toMutableList()
                updatedSteps[index] = step.copy(
                    state = StepExecutionState.REQUIRES_CONFIRMATION,
                    detail = step.action.sensitivityReason
                )
                currentPlan = currentPlan.copy(steps = updatedSteps)
                _activeTaskPlan.value = currentPlan
                _pendingSensitiveAction.value = SensitiveActionRequest(
                    planId = currentPlan.id,
                    stepIndex = index,
                    action = step.action,
                    summary = "${step.action.title}: ${step.action.sensitivityReason}"
                )
                primaryStatus = ActionVerificationStatus.REQUIRES_CONFIRMATION
                details += "${step.action.title}: Awaiting your confirmation"
                break
            }

            // Mark Running
            val runningSteps = currentPlan.steps.toMutableList()
            runningSteps[index] = step.copy(state = StepExecutionState.RUNNING, detail = "Executing...")
            currentPlan = currentPlan.copy(steps = runningSteps)
            _activeTaskPlan.value = currentPlan

            val result = automationManager.executeAction(
                action = step.action,
                languageMode = languageMode,
                modelTier = modelTier,
                isOnline = isOnline,
                userConfirmedSensitive = userConfirmed
            )

            val mappedState = when (result.status) {
                ActionVerificationStatus.COMPLETED -> StepExecutionState.COMPLETED
                ActionVerificationStatus.ATTEMPTED -> StepExecutionState.ATTEMPTED
                ActionVerificationStatus.AWAITING_PERMISSION -> StepExecutionState.AWAITING_PERMISSION
                ActionVerificationStatus.REQUIRES_CONFIRMATION -> StepExecutionState.REQUIRES_CONFIRMATION
                ActionVerificationStatus.UNSUPPORTED -> StepExecutionState.UNSUPPORTED
                ActionVerificationStatus.FAILED -> StepExecutionState.FAILED
            }

            val completedSteps = currentPlan.steps.toMutableList()
            completedSteps[index] = step.copy(state = mappedState, detail = result.message)
            currentPlan = currentPlan.copy(steps = completedSteps)
            _activeTaskPlan.value = currentPlan

            primaryStatus = result.status
            details += "${step.action.title}: ${result.message}"
            if (!result.extractedData.isNullOrBlank()) {
                extracted += result.extractedData
            }

            // Safety recovery: halt remaining steps if a step failed or awaits permission
            if (result.status == ActionVerificationStatus.FAILED ||
                result.status == ActionVerificationStatus.AWAITING_PERMISSION
            ) {
                break
            }
        }

        return PlanRunSummary(
            summaryLine = details.joinToString(" | "),
            primaryStatus = primaryStatus,
            extractedDetails = extracted.joinToString("\n\n")
        )
    }

    fun confirmSensitiveAction() {
        val pending = _pendingSensitiveAction.value ?: return
        val plan = _activeTaskPlan.value ?: return
        _pendingSensitiveAction.value = null

        viewModelScope.launch {
            val prefs = preferences.value
            val summary = executeTaskPlanSteps(
                initialPlan = plan,
                languageMode = prefs.languageMode,
                modelTier = prefs.aiModelTier,
                isOnline = _telemetry.value.isOnline,
                startIndex = pending.stepIndex,
                confirmedIndex = pending.stepIndex
            )
            chatDao.insert(
                ChatMessageEntity(
                    role = "assistant",
                    content = "Confirmed action result: ${summary.summaryLine}",
                    actionSummary = summary.summaryLine,
                    verificationStatus = summary.primaryStatus.name
                )
            )
        }
    }

    fun cancelSensitiveAction() {
        val pending = _pendingSensitiveAction.value ?: return
        val plan = _activeTaskPlan.value
        _pendingSensitiveAction.value = null
        if (plan != null && pending.stepIndex in plan.steps.indices) {
            val updated = plan.steps.toMutableList()
            updated[pending.stepIndex] = updated[pending.stepIndex].copy(
                state = StepExecutionState.CANCELLED,
                detail = "Cancelled by user."
            )
            _activeTaskPlan.value = plan.copy(steps = updated, isCancelled = true)
        }
        viewModelScope.launch {
            chatDao.insert(
                ChatMessageEntity(
                    role = "assistant",
                    content = "Cancelled \"${pending.action.title}\" as requested. No sensitive action was performed.",
                    verificationStatus = ActionVerificationStatus.COMPLETED.name,
                    actionSummary = "Safely Cancelled"
                )
            )
        }
    }

    fun stopActiveTask() {
        activeCommandJob?.cancel()
        _aiBusyStatus.value = null
        _pendingSensitiveAction.value = null
        val plan = _activeTaskPlan.value ?: return
        val cancelledSteps = plan.steps.map { step ->
            if (step.state == StepExecutionState.PENDING || step.state == StepExecutionState.RUNNING) {
                step.copy(state = StepExecutionState.CANCELLED, detail = "Stopped by user.")
            } else step
        }
        _activeTaskPlan.value = plan.copy(steps = cancelledSteps, isCancelled = true)
        _toastMessage.value = "Active task stopped."
    }

    fun retryActiveTask() {
        val plan = _activeTaskPlan.value ?: return
        submitCommand(plan.userCommand, speakReply = false)
    }

    fun approveSuggestedMemory() {
        val suggestion = _pendingSuggestedMemory.value ?: return
        _pendingSuggestedMemory.value = null
        viewModelScope.launch {
            memoryManager.saveMemory(suggestion.category, suggestion.title, suggestion.content)
            _toastMessage.value = "Saved to Personal Memory."
        }
    }

    fun dismissSuggestedMemory() {
        _pendingSuggestedMemory.value = null
    }

    fun analyzeScreenshot(uri: Uri, question: String) {
        viewModelScope.launch {
            refreshDeviceAndPermissions()
            if (!_telemetry.value.isOnline) {
                _screenAnalysisResult.value = "Internet connection is required for Gemini Vision screenshot OCR & summarization."
                return@launch
            }
            _aiBusyStatus.value = "Analyzing screenshot with Gemini Vision..."
            val prefs = preferences.value
            val result = screenUnderstandingManager.analyzeScreenshotUri(
                uri = uri,
                userQuestion = question,
                languageMode = prefs.languageMode,
                modelTier = prefs.aiModelTier
            )
            _aiBusyStatus.value = null
            result.fold(
                onSuccess = { text ->
                    _screenAnalysisResult.value = text
                    chatDao.insert(
                        ChatMessageEntity(
                            role = "assistant",
                            content = text,
                            actionSummary = "Screenshot Vision OCR",
                            verificationStatus = ActionVerificationStatus.COMPLETED.name
                        )
                    )
                },
                onFailure = { err ->
                    val msg = err.localizedMessage ?: "Screenshot analysis failed."
                    _screenAnalysisResult.value = "Error: $msg"
                    _aiErrorBanner.value = msg
                }
            )
        }
    }

    fun summarizeAuthorizedLiveScreen(question: String = "Summarize what is shown on the current screen.") {
        viewModelScope.launch {
            refreshDeviceAndPermissions()
            _aiBusyStatus.value = "Reading authorized screen text..."
            val prefs = preferences.value
            val result = screenUnderstandingManager.summarizeCurrentAuthorizedScreen(
                userQuestion = question,
                languageMode = prefs.languageMode,
                modelTier = prefs.aiModelTier,
                isOnline = _telemetry.value.isOnline
            )
            _aiBusyStatus.value = null
            result.fold(
                onSuccess = { summary -> _screenAnalysisResult.value = summary },
                onFailure = { err -> _screenAnalysisResult.value = err.localizedMessage ?: "No screen snapshot available." }
            )
        }
    }

    fun clearScreenCapture() {
        screenUnderstandingManager.clearCapturedScreen()
        _screenAnalysisResult.value = null
    }

    fun launchInstalledApp(app: InstalledAppInfo) {
        val result = deviceControlManager.launchAppByPackage(app.packageName, app.label)
        _activeContextApp.value = app.label
        _toastMessage.value = result.message
    }

    fun openDeviceSettings(target: String) {
        val result = deviceControlManager.openSettingsPage(target)
        _activeContextApp.value = "Settings"
        _toastMessage.value = result.message
    }

    fun createReminder(title: String, notes: String, triggerMillis: Long, recurrence: RecurrenceType) {
        viewModelScope.launch {
            val res = reminderManager.createReminder(title, notes, triggerMillis, recurrence)
            _toastMessage.value = res.message
        }
    }

    fun updateReminder(reminder: ReminderEntity) {
        viewModelScope.launch {
            reminderManager.updateReminder(reminder)
            _toastMessage.value = "Reminder updated."
        }
    }

    fun toggleReminderCompleted(reminder: ReminderEntity) {
        viewModelScope.launch { reminderManager.toggleCompleted(reminder) }
    }

    fun deleteReminder(id: Long) {
        viewModelScope.launch {
            reminderManager.deleteReminder(id)
            _toastMessage.value = "Reminder deleted."
        }
    }

    fun triggerSystemAlarm(hour: Int, minute: Int, label: String) {
        val res = deviceControlManager.setSystemAlarm(hour, minute, label)
        _toastMessage.value = res.message
    }

    fun saveNote(title: String, body: String) {
        viewModelScope.launch {
            reminderManager.saveNote(title, body)
            _toastMessage.value = "Note saved locally."
        }
    }

    fun deleteNote(id: Long) {
        viewModelScope.launch {
            reminderManager.deleteNote(id)
            _toastMessage.value = "Note deleted."
        }
    }

    fun addMemory(category: MemoryCategory, title: String, content: String) {
        viewModelScope.launch {
            memoryManager.saveMemory(category, title, content)
            _toastMessage.value = "Memory saved."
        }
    }

    fun updateMemory(memory: MemoryEntity) {
        viewModelScope.launch {
            memoryManager.updateMemory(memory)
            _toastMessage.value = "Memory updated."
        }
    }

    fun deleteMemory(id: Long) {
        viewModelScope.launch {
            memoryManager.deleteMemory(id)
            _toastMessage.value = "Memory removed."
        }
    }

    fun clearAllMemories() {
        viewModelScope.launch {
            memoryManager.clearAllMemories()
            _toastMessage.value = "All personal memory cleared."
        }
    }

    fun clearChatHistory() {
        viewModelScope.launch {
            chatDao.clearAll()
            _activeContextApp.value = null
            _toastMessage.value = "Conversation history cleared."
        }
    }

    fun setLanguageMode(mode: LanguageMode) {
        viewModelScope.launch { storageManager.setLanguageMode(mode) }
    }

    fun setAiModelTier(tier: AiModelTier) {
        viewModelScope.launch { storageManager.setAiModelTier(tier) }
    }

    fun setSpeechRate(rate: Float) {
        viewModelScope.launch { storageManager.setSpeechRate(rate) }
    }

    fun setPreferredVoice(name: String) {
        viewModelScope.launch { storageManager.setPreferredVoiceName(name) }
    }

    fun setMemoryConsent(enabled: Boolean) {
        viewModelScope.launch { storageManager.setMemoryConsentEnabled(enabled) }
    }

    fun completeOnboarding() {
        viewModelScope.launch { storageManager.setOnboardingCompleted(true) }
    }

    fun completePermissionsReview() {
        viewModelScope.launch { storageManager.setPermissionsReviewed(true) }
    }

    // Unified NEHA Foreground Service & Dual Wake-Word Controls
    fun startNehaStandby() {
        refreshDeviceAndPermissions()
        if (!_permissions.value.microphoneGranted) {
            _toastMessage.value = "Grant Microphone permission first."
            return
        }
        NehaVoiceService.sendAction(getApplication(), NehaVoiceService.ACTION_START_STANDBY)
    }

    fun pauseOrResumeNehaStandby() {
        val paused = NehaAssistantState.state.value.isPaused
        val action = if (paused) NehaVoiceService.ACTION_RESUME else NehaVoiceService.ACTION_PAUSE
        NehaVoiceService.sendAction(getApplication(), action)
    }

    fun startOrEndGeminiLive() {
        refreshDeviceAndPermissions()
        if (!_permissions.value.microphoneGranted) {
            _toastMessage.value = "Grant Microphone permission first."
            return
        }
        NehaVoiceService.sendAction(getApplication(), NehaVoiceService.ACTION_TALK_NOW)
    }

    fun stopNehaAssistant() {
        NehaVoiceService.sendAction(getApplication(), NehaVoiceService.ACTION_STOP_ALL)
    }

    fun emergencyStopNeha() {
        stopAllVoice()
        stopActiveTask()
        NehaVoiceService.sendAction(getApplication(), NehaVoiceService.ACTION_EMERGENCY_STOP)
        _toastMessage.value = "Emergency stop: mic, voice & AI sessions stopped."
    }

    fun confirmNehaPendingAction() {
        if (chatSafetyGate.hasPending()) {
            viewModelScope.launch {
                when (val outcome = chatSafetyGate.confirmFromUserTap()) {
                    is com.example.neha.NehaConfirmOutcome.Executed -> {
                        chatDao.insert(
                            ChatMessageEntity(
                                role = "assistant",
                                content = "Done: ${outcome.title}\n${outcome.result}",
                                actionSummary = "Confirmed Action",
                                verificationStatus = ActionVerificationStatus.COMPLETED.name,
                            )
                        )
                        _toastMessage.value = "Done: ${outcome.title}"
                    }
                    is com.example.neha.NehaConfirmOutcome.Failed -> {
                        _toastMessage.value = outcome.error
                    }
                    else -> Unit
                }
            }
        } else {
            NehaVoiceService.sendAction(getApplication(), NehaVoiceService.ACTION_CONFIRM_PENDING)
        }
    }

    fun cancelNehaPendingAction() {
        if (chatSafetyGate.hasPending()) {
            val title = chatSafetyGate.cancel()
            _toastMessage.value = "Cancelled ${title ?: "action"}."
        } else {
            NehaVoiceService.sendAction(getApplication(), NehaVoiceService.ACTION_CANCEL_PENDING)
        }
    }

    fun toggleAiCallConversation() {
        val active = NehaAssistantState.state.value.isAiCallModeActive
        val action = if (active) NehaVoiceService.ACTION_STOP_AI_CALL else NehaVoiceService.ACTION_START_AI_CALL
        NehaVoiceService.sendAction(getApplication(), action)
    }

    fun setLiveModelName(modelName: String) {
        viewModelScope.launch { storageManager.setLiveModelName(modelName) }
    }

    fun setLiveVoiceName(voiceName: String) {
        viewModelScope.launch { storageManager.setLiveVoiceName(voiceName) }
    }

    private var kwsReloadJob: Job? = null

    fun setWakeSensitivity(heyNehaThreshold: Float, nehaThreshold: Float, boost: Float) {
        kwsReloadJob?.cancel()
        kwsReloadJob = viewModelScope.launch {
            storageManager.setWakeSensitivity(heyNehaThreshold, nehaThreshold, boost)
            delay(350L)
            if (NehaAssistantState.state.value.isStandbyEnabled && !NehaAssistantState.state.value.isGeminiLiveConnected) {
                NehaVoiceService.sendAction(getApplication(), NehaVoiceService.ACTION_RELOAD_KWS)
            }
        }
    }

    fun setAutoSleepSeconds(seconds: Int) {
        viewModelScope.launch { storageManager.setAutoSleepSeconds(seconds) }
    }

    fun setSpeakWakeGreeting(enabled: Boolean) {
        viewModelScope.launch { storageManager.setSpeakWakeGreeting(enabled) }
    }

    fun setOpenAppOnBackgroundWake(enabled: Boolean) {
        viewModelScope.launch { storageManager.setOpenAppOnBackgroundWake(enabled) }
    }

    fun setAutoAnswerAiCallEnabled(enabled: Boolean) {
        viewModelScope.launch { storageManager.setAutoAnswerAiCallEnabled(enabled) }
    }

    fun setAutoAnswerDelaySeconds(seconds: Int) {
        viewModelScope.launch { storageManager.setAutoAnswerDelaySeconds(seconds) }
    }

    fun setAutoAnswerCallerScope(scope: String) {
        viewModelScope.launch { storageManager.setAutoAnswerCallerScope(scope) }
    }

    fun setAiCallOwnerName(name: String) {
        viewModelScope.launch { storageManager.setAiCallOwnerName(name) }
    }

    fun setAiCallPersonaNote(note: String) {
        viewModelScope.launch { storageManager.setAiCallPersonaNote(note) }
    }

    fun setAiCallAudioUsage(usage: String) {
        viewModelScope.launch { storageManager.setAiCallAudioUsage(usage) }
    }

    fun setAiCallVoiceGain(gain: Float) {
        viewModelScope.launch { storageManager.setAiCallVoiceGain(gain) }
    }

    override fun onCleared() {
        voiceConversationManager.release()
        super.onCleared()
    }
}
