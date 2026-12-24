package com.example.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ai.FirebaseStatus
import com.example.data.local.AiModelTier
import com.example.data.local.LanguageMode
import com.example.data.local.NovaPreferences
import com.example.device.DeviceTelemetry
import com.example.device.PermissionSnapshot
import com.example.neha.GeminiLiveManager
import com.example.neha.NehaRuntimeState
import com.example.ui.components.NovaSurfaceCard
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.NeuralIndigo
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.PrecisionEmerald
import com.example.ui.theme.SignalAmber
import com.example.voice.TtsVoiceOption
import java.util.Locale

@Composable
fun SettingsScreen(
    preferences: NovaPreferences,
    nehaState: NehaRuntimeState = NehaRuntimeState(),
    telemetry: DeviceTelemetry,
    permissions: PermissionSnapshot,
    firebaseStatus: FirebaseStatus,
    availableVoices: List<TtsVoiceOption>,
    onSelectLanguage: (LanguageMode) -> Unit,
    onSelectAiModel: (AiModelTier) -> Unit,
    onSelectLiveModel: (String) -> Unit = {},
    onSelectLiveVoice: (String) -> Unit = {},
    onWakeSensitivityChange: (Float, Float, Float) -> Unit = { _, _, _ -> },
    onAutoSleepChange: (Int) -> Unit = {},
    onToggleSpeakGreeting: (Boolean) -> Unit = {},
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
                    Text("NEHA Settings & Diagnostics", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
                    Text("Dual wake word, Gemini Live, Telecom, and Vivo T2x 5G guidance", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // Offline Dual Wake-Word Tuning
        item {
            NovaSurfaceCard(borderColor = PrecisionEmerald.copy(alpha = 0.45f), modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.GraphicEq, contentDescription = null, tint = PrecisionEmerald)
                    Text("Offline Wake Word (\"Hey Neha\" & \"Neha\")", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "One Sherpa-ONNX Zipformer engine detects both phrases locally (zero cloud audio in standby). Lower threshold = easier to wake; higher = fewer false triggers.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(String.format(Locale.US, "\"Hey Neha\" threshold: %.2f", preferences.heyNehaThreshold), style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = preferences.heyNehaThreshold,
                    onValueChange = { onWakeSensitivityChange(it, preferences.nehaThreshold, preferences.wakeBoostScore) },
                    valueRange = 0.12f..0.55f,
                )
                Text(String.format(Locale.US, "\"Neha\" threshold (stricter): %.2f", preferences.nehaThreshold), style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = preferences.nehaThreshold,
                    onValueChange = { onWakeSensitivityChange(preferences.heyNehaThreshold, it, preferences.wakeBoostScore) },
                    valueRange = 0.18f..0.65f,
                )
                Text(String.format(Locale.US, "Keyword boost score: %.2f", preferences.wakeBoostScore), style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = preferences.wakeBoostScore,
                    onValueChange = { onWakeSensitivityChange(preferences.heyNehaThreshold, preferences.nehaThreshold, it) },
                    valueRange = 1.0f..2.6f,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Greet briefly after wake phrase", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = preferences.speakWakeGreeting, onCheckedChange = onToggleSpeakGreeting)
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

        // Gemini Live Configuration (via existing Firebase AI Logic)
        item {
            NovaSurfaceCard(borderColor = NeuralIndigo.copy(alpha = 0.45f), modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Tune, contentDescription = null, tint = NeuralIndigo)
                    Text("Gemini Live & AI Logic", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Uses your existing Firebase AI Logic integration with App Check (zero hardcoded API keys).",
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
                Text("Chat / Vision / Brain Model", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                AiModelTier.entries.forEach { tier ->
                    FilterChip(
                        selected = preferences.aiModelTier == tier,
                        onClick = { onSelectAiModel(tier) },
                        label = { Text(tier.label) },
                        modifier = Modifier.fillMaxWidth(),
                    )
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
                    text = "• Battery settings: Set NEHA AI to Unrestricted / Allow high background power usage, enable Autostart if shown, and lock NEHA AI in Recents.\n" +
                        "• Screen-off listening: Works only while Android/Vivo keeps the microphone Foreground Service alive. Not possible when powered off; after reboot, tap NEHA's notification to resume.\n" +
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
                DiagnosticRow("Firebase AI Logic", if (firebaseStatus.isInitialized) firebaseStatus.detail else "Not Ready — ${firebaseStatus.detail}")
                DiagnosticRow("Default Dialer Role", if (permissions.defaultDialerHeld) "Held (InCallService)" else "Not Default")
                DiagnosticRow("Accessibility", if (permissions.accessibilityEnabled) "Enabled" else "Off")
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
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
    }
}
