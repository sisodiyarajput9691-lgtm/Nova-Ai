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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ai.FirebaseStatus
import com.example.data.local.AiModelTier
import com.example.data.local.LanguageMode
import com.example.data.local.NovaPreferences
import com.example.device.DeviceTelemetry
import com.example.device.PermissionSnapshot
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
    telemetry: DeviceTelemetry,
    permissions: PermissionSnapshot,
    firebaseStatus: FirebaseStatus,
    availableVoices: List<TtsVoiceOption>,
    onSelectLanguage: (LanguageMode) -> Unit,
    onSelectAiModel: (AiModelTier) -> Unit,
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onNavigateBack,
                    modifier = Modifier.testTag("settings_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "NOVA Settings & Diagnostics",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Modular AI backend, natural voice tuning, and Android 15 / Vivo T2x guidance",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Language & Voice Configuration
        item {
            NovaSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.RecordVoiceOver, contentDescription = null, tint = ElectricCyan)
                    Text("Language & Natural Voice", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text("Conversation Language", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(LanguageMode.entries) { mode ->
                        FilterChip(
                            selected = preferences.languageMode == mode,
                            onClick = { onSelectLanguage(mode) },
                            label = { Text(mode.name) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = String.format(Locale.US, "Speaking Speed: %.2fx", preferences.speechRate),
                    style = MaterialTheme.typography.labelLarge
                )
                Slider(
                    value = preferences.speechRate,
                    onValueChange = onSpeechRateChange,
                    valueRange = 0.65f..1.6f,
                    modifier = Modifier.testTag("tts_speed_slider")
                )

                if (availableVoices.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Installed Hindi / English Voices", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                    Spacer(modifier = Modifier.height(6.dp))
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

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Continuous Voice Loop", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = preferences.continuousConversation,
                        onCheckedChange = { onToggleContinuous() }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Mute Spoken Replies", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = preferences.voiceOutputMuted,
                        onCheckedChange = { onToggleMute() }
                    )
                }
            }
        }

        // Modular AI Backend Configuration
        item {
            NovaSurfaceCard(
                borderColor = NeuralIndigo.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Tune, contentDescription = null, tint = NeuralIndigo)
                    Text("Modular AI Brain Configuration", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Powered securely via Firebase AI Logic with App Check attestation (no exposed API key in app code). Automatic failover protects against timeouts.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                AiModelTier.entries.forEach { tier ->
                    FilterChip(
                        selected = preferences.aiModelTier == tier,
                        onClick = { onSelectAiModel(tier) },
                        label = { Text(tier.label) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Honest Wake Word & Vivo T2x / Android 15 Battery Guidance
        item {
            NovaSurfaceCard(
                borderColor = SignalAmber.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.BatteryAlert, contentDescription = null, tint = SignalAmber)
                    Text("Wake Word & Vivo T2x (Android 15) Notice", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "• \"Hey NOVA\" Always-On Wake Word: Android 15 restricts third-party apps from hardware DSP always-on microphone listening while the screen is off. NOVA honestly uses in-app Voice Orb activation and foreground Continuous Conversation instead of draining battery with fake background mic loops.\n• Vivo Funtouch OS / Android 15 Tip: If reminders are delayed in Doze mode, allow unrestricted background battery for Nova AI below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onOpenBatterySettings,
                        modifier = Modifier.testTag("settings_battery_button")
                    ) {
                        Text("Battery Settings")
                    }
                    OutlinedButton(
                        onClick = onOpenPermissionsScreen,
                        modifier = Modifier.testTag("settings_permissions_button")
                    ) {
                        Text("Permissions Hub")
                    }
                }
            }
        }

        // Device Diagnostics
        item {
            NovaSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = PrecisionEmerald)
                    Text("Device & Permission Diagnostics", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(8.dp))
                DiagnosticRow("Device", "${telemetry.manufacturer} ${telemetry.deviceModel}")
                DiagnosticRow("OS Version", "${telemetry.androidVersion} (API ${telemetry.sdkInt})")
                DiagnosticRow("Battery", if (telemetry.batteryPercent >= 0) "${telemetry.batteryPercent}% (${if (telemetry.isCharging) "Charging" else "Battery"})" else "Unknown")
                DiagnosticRow("Storage", String.format(Locale.US, "%.1f GB free / %.1f GB", telemetry.availableStorageGb, telemetry.totalStorageGb))
                DiagnosticRow("Network", telemetry.networkStatus)
                DiagnosticRow("App Version", telemetry.appVersion)
                DiagnosticRow(
                    "Firebase AI Logic",
                    if (firebaseStatus.isInitialized) firebaseStatus.detail else "Not Initialized — ${firebaseStatus.detail}"
                )
                DiagnosticRow("Mic Permission", if (permissions.microphoneGranted) "Granted" else "Not Granted")
                DiagnosticRow("Notifications", if (permissions.notificationsGranted) "Granted" else "Not Granted")
                DiagnosticRow("Accessibility", if (permissions.accessibilityEnabled) "Enabled by User" else "Off (Optional)")
            }
        }

        // Security & Privacy Controls
        item {
            NovaSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Security, contentDescription = null, tint = ElectricCyan)
                    Text("Privacy & Data Controls", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onClearChat) {
                        Text("Clear Chat History")
                    }
                    OutlinedButton(onClick = onOpenAppSettings) {
                        Text("Android App Info")
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
