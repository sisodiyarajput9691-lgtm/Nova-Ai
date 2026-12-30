package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.local.ConnectorKeyPreviews
import com.example.data.local.VaultSecretKey
import com.example.ai.GeminiConnectionStatus
import com.example.data.local.AiModelTier
import com.example.data.local.LanguageMode
import com.example.data.local.NovaPreferences
import com.example.device.DeviceTelemetry
import com.example.device.PermissionSnapshot
import com.example.neha.GeminiLiveManager
import com.example.neha.NehaRuntimeState
import com.example.ui.components.NovaSurfaceCard
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.AlertCoralContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.NeuralIndigo
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.PrecisionEmerald
import com.example.ui.theme.PrecisionEmeraldContainer
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalAmberContainer
import com.example.voice.TtsVoiceOption
import java.util.Locale

@Composable
fun SettingsScreen(
    preferences: NovaPreferences,
    nehaState: NehaRuntimeState = NehaRuntimeState(),
    telemetry: DeviceTelemetry,
    permissions: PermissionSnapshot,
    geminiStatus: GeminiConnectionStatus,
    apiKeyPreview: String,
    availableGeminiModels: List<String>,
    connectorPreviews: ConnectorKeyPreviews = ConnectorKeyPreviews(),
    connectorStatusMap: Map<String, String> = emptyMap(),
    onSaveConnectorSecret: (VaultSecretKey, String) -> Unit = { _, _ -> },
    onClearConnectorSecret: (VaultSecretKey) -> Unit = {},
    onTestConnector: (String) -> Unit = {},
    availableVoices: List<TtsVoiceOption>,
    onSaveApiKey: (String) -> Unit,
    onClearApiKey: () -> Unit,
    onTestGeminiConnection: () -> Unit,
    onFetchGeminiModels: () -> Unit,
    onCustomRestModelChange: (String) -> Unit,
    onSelectLanguage: (LanguageMode) -> Unit,
    onSelectAiModel: (AiModelTier) -> Unit,
    onSelectLiveModel: (String) -> Unit = {},
    onSelectLiveVoice: (String) -> Unit = {},
    onWakeSensitivityChange: (Float, Float, Float) -> Unit = { _, _, _ -> },
    onAutoSleepChange: (Int) -> Unit = {},
    onToggleSpeakGreeting: (Boolean) -> Unit = {},
    onToggleOpenAppOnWake: (Boolean) -> Unit = {},
    onToggleAutoAnswerAiCall: (Boolean) -> Unit = {},
    onAutoAnswerDelayChange: (Int) -> Unit = {},
    onAutoAnswerScopeChange: (String) -> Unit = {},
    onAiCallOwnerNameChange: (String) -> Unit = {},
    onAiCallPersonaNoteChange: (String) -> Unit = {},
    onAiCallAudioUsageChange: (String) -> Unit = {},
    onAiCallVoiceGainChange: (Float) -> Unit = {},
    onOpenOverlaySettings: () -> Unit = {},
    onSpeechRateChange: (Float) -> Unit,
    onSelectVoice: (String) -> Unit,
    onToggleContinuous: () -> Unit,
    onToggleMute: () -> Unit,
    onOpenPermissionsScreen: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onClearChat: () -> Unit,
    onNavigateBack: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var apiKeyInput by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var customModelDraft by remember(preferences.customRestModel) {
        mutableStateOf(preferences.customRestModel)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBackground),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onNavigateBack, modifier = Modifier.testTag("settings_back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onBackground)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Alexa Settings & Diagnostics", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
                    Text("Direct Gemini API, Connectors, wake word, Telecom & Vivo setup", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // Direct Google Gemini API Key (Encrypted in Android Keystore)
        item {
            NovaSurfaceCard(borderColor = ElectricCyan.copy(alpha = 0.55f), modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Key, contentDescription = null, tint = ElectricCyan)
                    Text("Direct Google Gemini API Key", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Connects directly to Google's official Gemini REST & Live APIs. Your key is stored encrypted with Android Keystore (AES-256-GCM) and never committed or logged.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(10.dp))

                // Connection status pill
                val activeRestModel = preferences.customRestModel.ifBlank { preferences.aiModelTier.modelId }
                val (statusBg, statusFg, statusText) = when (geminiStatus) {
                    GeminiConnectionStatus.NotConfigured -> Triple(SignalAmberContainer, SignalAmber, "No API key saved — add your Google AI Studio key below.")
                    is GeminiConnectionStatus.Testing -> Triple(MaterialTheme.colorScheme.primaryContainer, ElectricCyan, geminiStatus.detail)
                    is GeminiConnectionStatus.Connected -> {
                        if (geminiStatus.fallbackFromModel != null) {
                            Triple(SignalAmberContainer, SignalAmber, geminiStatus.detail)
                        } else {
                            Triple(PrecisionEmeraldContainer, PrecisionEmerald, geminiStatus.detail)
                        }
                    }
                    is GeminiConnectionStatus.KeyValidBusy -> Triple(SignalAmberContainer, SignalAmber, geminiStatus.message)
                    is GeminiConnectionStatus.Failed -> Triple(AlertCoralContainer, AlertCoral, geminiStatus.message)
                }
                Surface(
                    color = statusBg,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, statusFg.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        when (geminiStatus) {
                            is GeminiConnectionStatus.Testing -> CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = statusFg
                            )
                            is GeminiConnectionStatus.Connected -> Icon(Icons.Default.CheckCircle, contentDescription = null, tint = statusFg, modifier = Modifier.size(18.dp))
                            is GeminiConnectionStatus.KeyValidBusy -> Icon(Icons.Default.Info, contentDescription = null, tint = statusFg, modifier = Modifier.size(18.dp))
                            is GeminiConnectionStatus.Failed -> Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = statusFg, modifier = Modifier.size(18.dp))
                            GeminiConnectionStatus.NotConfigured -> Icon(Icons.Default.Info, contentDescription = null, tint = statusFg, modifier = Modifier.size(18.dp))
                        }
                        Text(statusText, style = MaterialTheme.typography.bodySmall, color = statusFg, modifier = Modifier.weight(1f))
                    }
                }

                if (geminiStatus is GeminiConnectionStatus.Connected && geminiStatus.fallbackFromModel != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = {
                            customModelDraft = geminiStatus.verifiedModel
                            onCustomRestModelChange(geminiStatus.verifiedModel)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Use verified model: ${geminiStatus.verifiedModel}")
                    }
                }

                if (availableGeminiModels.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Available models (${availableGeminiModels.size}) — tap to select:", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(availableGeminiModels.take(20)) { modelName ->
                            FilterChip(
                                selected = activeRestModel == modelName,
                                onClick = {
                                    customModelDraft = modelName
                                    onCustomRestModelChange(modelName)
                                },
                                label = { Text(modelName, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                }

                if (apiKeyPreview.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Saved key (encrypted): $apiKeyPreview",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                        color = PrecisionEmerald
                    )
                    Text(
                        text = "Active model to test: $activeRestModel (auto-fallback enabled)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = { apiKeyInput = it },
                    label = { Text(if (apiKeyPreview.isBlank()) "Enter Gemini API key" else "Replace Gemini API key") },
                    placeholder = { Text("Paste key from Google AI Studio") },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                imageVector = if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (showKey) "Hide key" else "Show key"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("gemini_api_key_input")
                )

                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            onSaveApiKey(apiKeyInput)
                            if (apiKeyInput.isNotBlank()) apiKeyInput = ""
                        },
                        enabled = apiKeyInput.isNotBlank() && geminiStatus !is GeminiConnectionStatus.Testing,
                        modifier = Modifier.weight(1f).testTag("gemini_save_test_button")
                    ) {
                        Text("Save & Test")
                    }
                    OutlinedButton(
                        onClick = onTestGeminiConnection,
                        enabled = apiKeyPreview.isNotBlank() && geminiStatus !is GeminiConnectionStatus.Testing,
                        modifier = Modifier.weight(1f).testTag("gemini_test_button")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Test")
                    }
                }

                if (apiKeyPreview.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = onFetchGeminiModels,
                            enabled = geminiStatus !is GeminiConnectionStatus.Testing,
                            modifier = Modifier.testTag("gemini_fetch_models_button")
                        ) {
                            Text("Fetch Available Models")
                        }
                        TextButton(
                            onClick = onClearApiKey,
                            modifier = Modifier.testTag("gemini_clear_key_button")
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, tint = AlertCoral, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Remove Key", color = AlertCoral)
                        }
                    }
                }
            }
        }

        // Connected Services Vault (Supabase, ChatGPT, Claude, GitHub, Universal Webhook)
        item {
            ConnectedServicesCard(
                previews = connectorPreviews,
                statusMap = connectorStatusMap,
                onSaveSecret = onSaveConnectorSecret,
                onClearSecret = onClearConnectorSecret,
                onTestConnector = onTestConnector,
            )
        }

        // Offline Dual Wake-Word Tuning
        item {
            NovaSurfaceCard(borderColor = PrecisionEmerald.copy(alpha = 0.45f), modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.GraphicEq, contentDescription = null, tint = PrecisionEmerald)
                    Text("Offline Wake Word (\"Hey Alexa\" & \"Alexa\")", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "One Sherpa-ONNX Zipformer engine detects both phrases locally (zero cloud audio in standby). Lower threshold = easier to wake; higher = fewer false triggers.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                var heyNehaSlider by remember(preferences.heyNehaThreshold) { androidx.compose.runtime.mutableFloatStateOf(preferences.heyNehaThreshold) }
                var nehaSlider by remember(preferences.nehaThreshold) { androidx.compose.runtime.mutableFloatStateOf(preferences.nehaThreshold) }
                var boostSlider by remember(preferences.wakeBoostScore) { androidx.compose.runtime.mutableFloatStateOf(preferences.wakeBoostScore) }
                Text(String.format(Locale.US, "\"Hey Alexa\" threshold: %.2f", heyNehaSlider), style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = heyNehaSlider,
                    onValueChange = { heyNehaSlider = it },
                    onValueChangeFinished = { onWakeSensitivityChange(heyNehaSlider, nehaSlider, boostSlider) },
                    valueRange = 0.10f..0.55f,
                )
                Text(String.format(Locale.US, "\"Alexa\" threshold (stricter): %.2f", nehaSlider), style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = nehaSlider,
                    onValueChange = { nehaSlider = it },
                    onValueChangeFinished = { onWakeSensitivityChange(heyNehaSlider, nehaSlider, boostSlider) },
                    valueRange = 0.15f..0.65f,
                )
                Text(String.format(Locale.US, "Keyword boost score: %.2f", boostSlider), style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = boostSlider,
                    onValueChange = { boostSlider = it },
                    onValueChangeFinished = { onWakeSensitivityChange(heyNehaSlider, nehaSlider, boostSlider) },
                    valueRange = 1.0f..2.8f,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Greet briefly after wake phrase", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = preferences.speakWakeGreeting, onCheckedChange = onToggleSpeakGreeting)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Open Alexa screen on outside wake", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (permissions.overlayGranted) "Overlay / pop-up allowed" else "Allow overlay/pop-up in Vivo App Info for best results",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (permissions.overlayGranted) PrecisionEmerald else SignalAmber,
                        )
                    }
                    Switch(checked = preferences.openAppOnBackgroundWake, onCheckedChange = onToggleOpenAppOnWake)
                }
                if (!permissions.overlayGranted) {
                    Spacer(modifier = Modifier.height(4.dp))
                    OutlinedButton(onClick = onOpenOverlaySettings, modifier = Modifier.fillMaxWidth()) {
                        Text("Allow Display Over Other Apps (Background Wake)")
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text("Auto-sleep to offline standby", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(20 to "20s", 45 to "45s", 90 to "90s", 0 to "Never")) { (sec, lbl) ->
                        FilterChip(
                            selected = preferences.autoSleepSeconds == sec,
                            onClick = { onAutoSleepChange(sec) },
                            label = { Text(lbl) },
                        )
                    }
                }
            }
        }

        // Opt-in Auto AI Call Receptionist (Unanswered Incoming Calls)
        item {
            var ownerNameDraft by remember(preferences.aiCallOwnerName) { mutableStateOf(preferences.aiCallOwnerName) }
            var personaNoteDraft by remember(preferences.aiCallPersonaNote) { mutableStateOf(preferences.aiCallPersonaNote) }
            var delaySlider by remember(preferences.autoAnswerDelaySeconds) {
                androidx.compose.runtime.mutableFloatStateOf(preferences.autoAnswerDelaySeconds.toFloat())
            }

            NovaSurfaceCard(
                borderColor = if (preferences.autoAnswerAiCallEnabled) NeuralIndigo.copy(alpha = 0.7f) else SignalAmber.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Auto AI Call Receptionist (Beta)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Picks up unanswered incoming calls after a delay, speaks naturally on speakerphone, and saves a summary to Chat & Notes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = preferences.autoAnswerAiCallEnabled,
                        onCheckedChange = onToggleAutoAnswerAiCall,
                        modifier = Modifier.testTag("auto_answer_ai_call_switch"),
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "Note: Android 15 non-root blocks direct cellular line audio injection, so Alexa talks via speakerphone (best in a quiet room). Keep Alexa Standby ON with saved Gemini API key + Phone permissions (or Default Dialer).",
                    style = MaterialTheme.typography.bodySmall,
                    color = SignalAmber,
                )

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    "Answer after ringing for: ${delaySlider.toInt()}s (before call cuts off)",
                    style = MaterialTheme.typography.labelLarge,
                )
                Slider(
                    value = delaySlider,
                    onValueChange = { delaySlider = it },
                    onValueChangeFinished = { onAutoAnswerDelayChange(delaySlider.toInt()) },
                    valueRange = 5f..35f,
                    steps = 29,
                )

                Spacer(modifier = Modifier.height(4.dp))
                Text("Which incoming calls?", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = preferences.autoAnswerCallerScope != "unknown_only",
                        onClick = { onAutoAnswerScopeChange("all") },
                        label = { Text("All Calls") },
                    )
                    FilterChip(
                        selected = preferences.autoAnswerCallerScope == "unknown_only",
                        onClick = { onAutoAnswerScopeChange("unknown_only") },
                        label = { Text("Unknown Numbers Only") },
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = ownerNameDraft,
                    onValueChange = { ownerNameDraft = it },
                    label = { Text("Your name (Alexa introduces herself as your AI)") },
                    placeholder = { Text("e.g. Rahul") },
                    singleLine = true,
                    trailingIcon = {
                        TextButton(onClick = { onAiCallOwnerNameChange(ownerNameDraft.trim()) }) {
                            Text("Save")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = personaNoteDraft,
                    onValueChange = { personaNoteDraft = it },
                    label = { Text("Optional instruction for callers") },
                    placeholder = { Text("e.g. Driving right now, ask them to leave a message") },
                    maxLines = 2,
                    trailingIcon = {
                        TextButton(onClick = { onAiCallPersonaNoteChange(personaNoteDraft.trim()) }) {
                            Text("Save")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(10.dp))
                var voiceGainSlider by remember(preferences.aiCallVoiceGain) {
                    androidx.compose.runtime.mutableFloatStateOf(preferences.aiCallVoiceGain)
                }
                Text("AI Call Speaker Stream (try ALARM vs MEDIA on Vivo)", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(
                        listOf(
                            "alarm" to "ALARM (Loudest)",
                            "media" to "MEDIA",
                            "assistant" to "ASSISTANT",
                            "voice" to "VOICE_CALL",
                        )
                    ) { (id, lbl) ->
                        FilterChip(
                            selected = preferences.aiCallAudioUsage == id,
                            onClick = { onAiCallAudioUsageChange(id) },
                            label = { Text(lbl) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(String.format(Locale.US, "AI Call Voice Boost (soft-clipped): %.2fx", voiceGainSlider), style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = voiceGainSlider,
                    onValueChange = { voiceGainSlider = it },
                    onValueChangeFinished = { onAiCallVoiceGainChange(voiceGainSlider) },
                    valueRange = 1.0f..2.2f,
                )
            }
        }

        // Gemini Models (Direct REST + Live WebSocket)
        item {
            NovaSurfaceCard(borderColor = NeuralIndigo.copy(alpha = 0.45f), modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Tune, contentDescription = null, tint = NeuralIndigo)
                    Text("Gemini Models & Voice", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Choose models for direct Gemini Live voice sessions and direct REST chat/vision/planning.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text("Gemini Live Voice Model", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                GeminiLiveManager.LIVE_MODELS.forEach { (id, label) ->
                    FilterChip(
                        selected = preferences.liveModelName == id,
                        onClick = { onSelectLiveModel(id) },
                        label = { Text(label) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text("Gemini Live Voice", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(GeminiLiveManager.LIVE_VOICES) { voice ->
                        FilterChip(
                            selected = preferences.liveVoiceName == voice,
                            onClick = { onSelectLiveVoice(voice) },
                            label = { Text(voice) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text("Chat / Vision / Brain Model Tier", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                AiModelTier.entries.forEach { tier ->
                    FilterChip(
                        selected = preferences.customRestModel.isBlank() && preferences.aiModelTier == tier,
                        onClick = {
                            customModelDraft = ""
                            onCustomRestModelChange("")
                            onSelectAiModel(tier)
                        },
                        label = { Text(tier.label) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = customModelDraft,
                    onValueChange = { customModelDraft = it },
                    label = { Text("Custom REST model override (optional)") },
                    placeholder = { Text(preferences.aiModelTier.modelId) },
                    singleLine = true,
                    trailingIcon = {
                        TextButton(onClick = { onCustomRestModelChange(customModelDraft.trim()) }) {
                            Text("Apply")
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("gemini_custom_model_input")
                )
                if (availableGeminiModels.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Models returned by Google API (${availableGeminiModels.size})", style = MaterialTheme.typography.labelSmall, color = PrecisionEmerald)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(availableGeminiModels.take(20)) { modelName ->
                            FilterChip(
                                selected = preferences.customRestModel == modelName,
                                onClick = {
                                    customModelDraft = modelName
                                    onCustomRestModelChange(modelName)
                                },
                                label = { Text(modelName, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                }
            }
        }

        // Language & Local TTS Configuration (preserved)
        item {
            NovaSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.RecordVoiceOver, contentDescription = null, tint = ElectricCyan)
                    Text("Language & Local Voice (STT/TTS)", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(LanguageMode.entries) { mode ->
                        FilterChip(
                            selected = preferences.languageMode == mode,
                            onClick = { onSelectLanguage(mode) },
                            label = { Text(mode.name) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(String.format(Locale.US, "TTS Speaking Speed: %.2fx", preferences.speechRate), style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = preferences.speechRate,
                    onValueChange = onSpeechRateChange,
                    valueRange = 0.65f..1.6f,
                    modifier = Modifier.testTag("tts_speed_slider")
                )
                if (availableVoices.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = preferences.preferredVoiceName.isBlank(),
                                onClick = { onSelectVoice("") },
                                label = { Text("Auto Best Voice") }
                            )
                        }
                        items(availableVoices.take(8)) { voice ->
                            FilterChip(
                                selected = preferences.preferredVoiceName == voice.name,
                                onClick = { onSelectVoice(voice.name) },
                                label = { Text(voice.localeLabel) }
                            )
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Continuous Voice Loop", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = preferences.continuousConversation, onCheckedChange = { onToggleContinuous() })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Mute Spoken Replies", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = preferences.voiceOutputMuted, onCheckedChange = { onToggleMute() })
                }
            }
        }

        // Vivo T2x 5G Android 15 Battery & Honest Limitations
        item {
            NovaSurfaceCard(borderColor = SignalAmber.copy(alpha = 0.45f), modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.BatteryAlert, contentDescription = null, tint = SignalAmber)
                    Text("Vivo T2x 5G (Android 15) Setup & Limits", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "• Battery settings: Set Alexa to Unrestricted / Allow high background power usage, enable Autostart if shown, and lock Alexa in Recents.\n" +
                        "• Background app launch (Vivo): In App Info → Permissions → Display pop-up windows while running in the background, set Allow so voice commands can open apps from the home screen.\n" +
                        "• Screen-off listening: Works only while Android/Vivo keeps the microphone Foreground Service alive. Not possible when powered off; after reboot, tap Alexa's notification to resume.\n" +
                        "• Android 13–15 restricted settings: For sideloaded Accessibility Service, open App Info → ⋮ → Allow restricted settings first.\n" +
                        "• AI Call Conversation: Experimental speakerphone route; Android blocks third-party apps from direct internal cellular downlink audio capture.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onOpenBatterySettings, modifier = Modifier.testTag("settings_battery_button")) { Text("Battery Settings") }
                    OutlinedButton(onClick = onOpenPermissionsScreen, modifier = Modifier.testTag("settings_permissions_button")) { Text("Permissions Hub") }
                }
            }
        }

        // Diagnostics & Logs
        item {
            NovaSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = PrecisionEmerald)
                    Text("Device, Telecom & Wake Diagnostics", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(8.dp))
                DiagnosticRow("Device", "${telemetry.manufacturer} ${telemetry.deviceModel}")
                DiagnosticRow("OS Version", "${telemetry.androidVersion} (API ${telemetry.sdkInt})")
                DiagnosticRow("Battery", if (telemetry.batteryPercent >= 0) "${telemetry.batteryPercent}% (${if (telemetry.isCharging) "Charging" else "Battery"})" else "Unknown")
                DiagnosticRow("Network", telemetry.networkStatus)
                DiagnosticRow("App Version", telemetry.appVersion)
                val apiSummary = when (geminiStatus) {
                    GeminiConnectionStatus.NotConfigured -> "No API Key Saved"
                    is GeminiConnectionStatus.Testing -> "Testing…"
                    is GeminiConnectionStatus.Connected -> "Ready (${geminiStatus.verifiedModel})"
                    is GeminiConnectionStatus.KeyValidBusy -> "Key Valid (Servers Busy / 503)"
                    is GeminiConnectionStatus.Failed -> "Error (${geminiStatus.kind.name})"
                }
                DiagnosticRow("Direct Gemini API", apiSummary)
                DiagnosticRow("Default Dialer Role", if (permissions.defaultDialerHeld) "Held (InCallService)" else "Not Default (Fallback listener)")
                DiagnosticRow("Auto AI Call", if (preferences.autoAnswerAiCallEnabled) "ON (${preferences.autoAnswerDelaySeconds}s, ${preferences.autoAnswerCallerScope})" else "Off")
                DiagnosticRow("Overlay / Pop-up", if (permissions.overlayGranted) "Allowed" else "Blocked / Default")
                val a11yStatus = when {
                    permissions.accessibilityEnabled -> "Connected"
                    permissions.accessibilityQuarantined -> "Enabled (Not Bound / Stopped)"
                    else -> "Off"
                }
                DiagnosticRow("Accessibility", a11yStatus)
                DiagnosticRow("Notification Access", if (permissions.notificationListenerEnabled) "Enabled" else "Off")
                DiagnosticRow("Foreground Service", if (permissions.foregroundServiceRunning) "Running" else "Stopped")
                DiagnosticRow("Wake triggers", "${nehaState.wakeCount} (last: ${nehaState.lastWakePhrase ?: "none"})")
                if (nehaState.logs.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("RECENT LOGS", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                    Text(
                        text = nehaState.logs.takeLast(12).joinToString("\n") { "[${it.timestamp}] ${it.tag}: ${it.message}" },
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val ctx = LocalContext.current
                val crashLog = remember(nehaState.logs.size) {
                    com.example.neha.NehaCrashLogger.readPersistedCrashLog(ctx, maxChars = 1400)
                }
                if (crashLog.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("CRASH / EXIT LOG", style = MaterialTheme.typography.labelSmall, color = SignalAmber)
                    Text(
                        text = crashLog,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Privacy controls
        item {
            NovaSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Security, contentDescription = null, tint = ElectricCyan)
                    Text("Privacy & Data Controls", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onClearChat) { Text("Clear Chat History") }
                    OutlinedButton(onClick = onOpenAppSettings) { Text("Android App Info") }
                }
            }
        }
    }
}

@Composable
private fun ConnectedServicesCard(
    previews: ConnectorKeyPreviews,
    statusMap: Map<String, String>,
    onSaveSecret: (VaultSecretKey, String) -> Unit,
    onClearSecret: (VaultSecretKey) -> Unit,
    onTestConnector: (String) -> Unit,
) {
    NovaSurfaceCard(borderColor = NeuralIndigo.copy(alpha = 0.55f), modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Security, contentDescription = null, tint = NeuralIndigo)
            Text("Connected Services (Optional — All Encrypted)", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            "Add keys anytime for instant direct access (no browser needed). Leave blank and Alexa automatically uses the built-in Agent Browser instead.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(10.dp))
        ConnectorInputRow("Supabase Project URL", "https://xyz.supabase.co", previews.supabaseUrl, false) {
            onSaveSecret(VaultSecretKey.SUPABASE_URL, it)
        }
        ConnectorInputRow("Supabase API Key (Anon/Service)", "eyJ...", previews.supabaseKey, true) {
            onSaveSecret(VaultSecretKey.SUPABASE_KEY, it)
        }
        ConnectorInputRow("Supabase Access Token (SQL)", "sbp_...", previews.supabasePat, true) {
            onSaveSecret(VaultSecretKey.SUPABASE_PAT, it)
        }
        ConnectorActionBar("supabase", statusMap["supabase"], onTestConnector) {
            onClearSecret(VaultSecretKey.SUPABASE_URL)
            onClearSecret(VaultSecretKey.SUPABASE_KEY)
            onClearSecret(VaultSecretKey.SUPABASE_PAT)
        }

        Spacer(modifier = Modifier.height(10.dp))
        ConnectorInputRow("OpenAI API Key (ChatGPT)", "sk-...", previews.openAiKey, true) {
            onSaveSecret(VaultSecretKey.OPENAI_API_KEY, it)
        }
        ConnectorActionBar("openai", statusMap["openai"], onTestConnector) { onClearSecret(VaultSecretKey.OPENAI_API_KEY) }

        Spacer(modifier = Modifier.height(10.dp))
        ConnectorInputRow("Anthropic API Key (Claude)", "sk-ant-...", previews.anthropicKey, true) {
            onSaveSecret(VaultSecretKey.ANTHROPIC_API_KEY, it)
        }
        ConnectorActionBar("claude", statusMap["claude"], onTestConnector) { onClearSecret(VaultSecretKey.ANTHROPIC_API_KEY) }

        Spacer(modifier = Modifier.height(10.dp))
        ConnectorInputRow("GitHub Personal Access Token", "ghp_... or github_pat_...", previews.githubToken, true) {
            onSaveSecret(VaultSecretKey.GITHUB_TOKEN, it)
        }
        ConnectorActionBar("github", statusMap["github"], onTestConnector) { onClearSecret(VaultSecretKey.GITHUB_TOKEN) }

        Spacer(modifier = Modifier.height(10.dp))
        ConnectorInputRow("Custom Webhook (n8n/Zapier/Apps Script)", "https://...", previews.webhookUrl, false) {
            onSaveSecret(VaultSecretKey.CUSTOM_WEBHOOK_URL, it)
        }
        ConnectorActionBar("webhook", statusMap["webhook"], onTestConnector) { onClearSecret(VaultSecretKey.CUSTOM_WEBHOOK_URL) }
    }
}

@Composable
private fun ConnectorInputRow(
    label: String,
    placeholder: String,
    savedPreview: String,
    isSecret: Boolean,
    onSave: (String) -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        if (savedPreview.isNotBlank()) {
            Text(
                text = "Saved: $savedPreview",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = PrecisionEmerald,
            )
        }
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            label = { Text(label, style = MaterialTheme.typography.labelMedium) },
            placeholder = { Text(placeholder) },
            singleLine = true,
            visualTransformation = if (isSecret) PasswordVisualTransformation() else VisualTransformation.None,
            trailingIcon = {
                TextButton(
                    onClick = {
                        if (draft.isNotBlank()) {
                            onSave(draft.trim())
                            draft = ""
                        }
                    },
                    enabled = draft.isNotBlank(),
                ) { Text("Save") }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ConnectorActionBar(
    serviceId: String,
    status: String?,
    onTest: (String) -> Unit,
    onClear: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onTest(serviceId) }) {
                Text("Test ${serviceId.replaceFirstChar { it.uppercase() }}", style = MaterialTheme.typography.labelSmall)
            }
            TextButton(onClick = onClear) {
                Text("Clear", color = AlertCoral, style = MaterialTheme.typography.labelSmall)
            }
        }
        if (!status.isNullOrBlank()) {
            Text(
                text = status,
                style = MaterialTheme.typography.bodySmall,
                color = if (status.startsWith("✓")) PrecisionEmerald else SignalAmber,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
    }
}
