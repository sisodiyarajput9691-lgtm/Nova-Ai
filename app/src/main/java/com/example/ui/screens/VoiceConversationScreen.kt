package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.local.LanguageMode
import com.example.data.local.NovaPreferences
import com.example.device.PermissionSnapshot
import com.example.ui.components.NovaSurfaceCard
import com.example.ui.components.ReactiveVoiceOrb
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.AlertCoralContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.NeuralIndigo
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.PrecisionEmerald
import com.example.voice.VoicePhase
import com.example.voice.VoiceUiState

@Composable
fun VoiceConversationScreen(
    voiceState: VoiceUiState,
    preferences: NovaPreferences,
    permissions: PermissionSnapshot,
    activeContextApp: String?,
    onStartListening: () -> Unit,
    onStopListening: () -> Unit,
    onInterruptSpeaking: () -> Unit,
    onStopAll: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleContinuous: () -> Unit,
    onSelectLanguage: (LanguageMode) -> Unit,
    onRefreshPermissions: () -> Unit,
    onSwitchToTextChat: () -> Unit,
    modifier: Modifier = Modifier
) {
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onRefreshPermissions()
        if (granted) onStartListening()
    }

    val statusText = when (voiceState.phase) {
        VoicePhase.IDLE -> "Ready • Tap the orb to speak"
        VoicePhase.LISTENING -> "Listening... speak naturally"
        VoicePhase.PROCESSING -> "Understanding & planning..."
        VoicePhase.SPEAKING -> "NOVA is speaking (tap orb to interrupt)"
        VoicePhase.ERROR -> "Voice attention needed"
    }

    val statusColor = when (voiceState.phase) {
        VoicePhase.LISTENING -> ElectricCyan
        VoicePhase.PROCESSING -> NeuralIndigo
        VoicePhase.SPEAKING -> PrecisionEmerald
        VoicePhase.ERROR -> AlertCoral
        VoicePhase.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(ObsidianBackground, Color(0xFF0E1627), ObsidianBackground)
                )
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Top Header + Language Pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Two-Way Voice",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = if (!activeContextApp.isNullOrBlank()) {
                        "Context active: $activeContextApp"
                    } else {
                        "Detected: ${voiceState.detectedLanguage.displayLabel}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = ElectricCyan
                )
            }
            OutlinedButton(
                onClick = onSwitchToTextChat,
                modifier = Modifier.testTag("voice_text_fallback_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Chat,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Text")
            }
        }

        // Language Mode Selector Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                LanguageMode.AUTO to "Auto",
                LanguageMode.HINGLISH to "Hinglish",
                LanguageMode.HINDI to "हिंदी",
                LanguageMode.ENGLISH to "English"
            ).forEach { (mode, label) ->
                FilterChip(
                    selected = preferences.languageMode == mode,
                    onClick = { onSelectLanguage(mode) },
                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Central Reactive Voice Orb
        ReactiveVoiceOrb(
            phase = voiceState.phase,
            rmsLevel = voiceState.rmsLevel,
            orbSize = 200.dp,
            tag = "voice_screen_orb",
            onClick = {
                when (voiceState.phase) {
                    VoicePhase.LISTENING -> onStopListening()
                    VoicePhase.SPEAKING -> {
                        // Barge-in interruption: stop speaking & immediately listen again
                        if (permissions.microphoneGranted) onStartListening() else onInterruptSpeaking()
                    }
                    VoicePhase.PROCESSING -> onStopAll()
                    VoicePhase.IDLE, VoicePhase.ERROR -> {
                        if (permissions.microphoneGranted) {
                            onStartListening()
                        } else {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                }
            }
        )

        // Status Pill
        Surface(
            color = ObsidianSurfaceContainer,
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.GraphicEq,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelLarge,
                    color = statusColor
                )
            }
        }

        // Error Recovery Banner
        if (!voiceState.errorMessage.isNullOrBlank()) {
            Surface(
                color = AlertCoralContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = voiceState.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = AlertCoral,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // Recognized Speech & AI Response Cards
        NovaSurfaceCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "RECOGNIZED SPEECH",
                style = MaterialTheme.typography.labelSmall,
                color = ElectricCyan
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = voiceState.liveTranscript.ifBlank {
                    "Say: \"NOVA, YouTube kholo\" or \"Kal subah 7 baje alarm laga dena\""
                },
                style = MaterialTheme.typography.bodyLarge,
                color = if (voiceState.liveTranscript.isBlank()) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
        }

        NovaSurfaceCard(
            borderColor = NeuralIndigo.copy(alpha = 0.45f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "NOVA RESPONSE",
                style = MaterialTheme.typography.labelSmall,
                color = NeuralIndigo
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = voiceState.lastAiReply.ifBlank {
                    "NOVA's spoken response will appear here with automatic Hindi, English, and Hinglish pronunciation."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (voiceState.lastAiReply.isBlank()) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
        }

        // Voice Control Deck
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onToggleContinuous,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("voice_continuous_toggle")
            ) {
                Icon(
                    imageVector = Icons.Default.Loop,
                    contentDescription = null,
                    tint = if (preferences.continuousConversation) PrecisionEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (preferences.continuousConversation) "Loop On" else "Loop Off",
                    style = MaterialTheme.typography.labelMedium
                )
            }

            OutlinedButton(
                onClick = onToggleMute,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("voice_mute_toggle")
            ) {
                Icon(
                    imageVector = if (preferences.voiceOutputMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = null,
                    tint = if (preferences.voiceOutputMuted) AlertCoral else ElectricCyan,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (preferences.voiceOutputMuted) "Muted" else "Audio On",
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onStopAll,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AlertCoralContainer,
                    contentColor = AlertCoral
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .testTag("voice_stop_all_button")
            ) {
                Icon(
                    imageVector = Icons.Default.StopCircle,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Stop Voice", fontWeight = FontWeight.SemiBold)
            }

            if (voiceState.phase == VoicePhase.SPEAKING) {
                Button(
                    onClick = onInterruptSpeaking,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("voice_interrupt_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.MicOff,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Interrupt")
                }
            }
        }
    }
}
