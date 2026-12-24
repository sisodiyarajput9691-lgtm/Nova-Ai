package com.example.ui.screens

import android.Manifest
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.WarningAmber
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.local.LanguageMode
import com.example.data.local.NovaPreferences
import com.example.device.DeviceTelemetry
import com.example.device.PermissionSnapshot
import com.example.neha.NehaRuntimeState
import com.example.neha.NehaServicePhase
import com.example.telecom.NehaCallPhase
import com.example.telecom.NehaCallUiState
import com.example.telecom.NehaDialerActivity
import com.example.ui.components.NovaSurfaceCard
import com.example.ui.components.ReactiveVoiceOrb
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.AlertCoralContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.NeuralIndigo
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.PrecisionEmerald
import com.example.ui.theme.SignalAmber
import com.example.voice.VoicePhase
import com.example.voice.VoiceUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceConversationScreen(
    voiceState: VoiceUiState,
    nehaState: NehaRuntimeState,
    callState: NehaCallUiState,
    telemetry: DeviceTelemetry,
    preferences: NovaPreferences,
    permissions: PermissionSnapshot,
    activeContextApp: String?,
    onStartListening: () -> Unit,
    onStopListening: () -> Unit,
    onInterruptSpeaking: () -> Unit,
    onStopAll: () -> Unit,
    onStartStandby: () -> Unit,
    onPauseOrResumeStandby: () -> Unit,
    onStartOrEndLive: () -> Unit,
    onStopNehaService: () -> Unit,
    onEmergencyStop: () -> Unit,
    onConfirmPending: () -> Unit,
    onCancelPending: () -> Unit,
    onToggleAiCall: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleContinuous: () -> Unit,
    onSelectLanguage: (LanguageMode) -> Unit,
    onRefreshPermissions: () -> Unit,
    onSwitchToTextChat: () -> Unit,
    onOpenPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onRefreshPermissions()
        if (granted) onStartStandby()
    }

    // Semantic status colors per master spec:
    // Green = Offline listening | Blue = Gemini connected | Purple = Speaking | Orange = Attention | Red = Stopped/Mic unavailable
    val (statusLabel, statusColor) = when {
        nehaState.phase == NehaServicePhase.OFFLINE_LISTENING -> nehaState.phase.label to PrecisionEmerald
        nehaState.phase == NehaServicePhase.GEMINI_CONNECTED || nehaState.phase == NehaServicePhase.CONNECTING_LIVE ->
            nehaState.phase.label to ElectricCyan
        nehaState.phase == NehaServicePhase.SPEAKING || voiceState.phase == VoicePhase.SPEAKING ->
            "NEHA Speaking" to Color(0xFFA855F7)
        nehaState.phase == NehaServicePhase.AI_CALL_ACTIVE ->
            "AI Call Conversation Active" to Color(0xFFA855F7)
        nehaState.phase == NehaServicePhase.ATTENTION_REQUIRED || nehaState.phase == NehaServicePhase.PAUSED ||
            nehaState.phase == NehaServicePhase.PROCESSING ->
            nehaState.phase.label to SignalAmber
        nehaState.phase == NehaServicePhase.MIC_UNAVAILABLE || voiceState.phase == VoicePhase.ERROR ->
            nehaState.phase.label to AlertCoral
        voiceState.phase == VoicePhase.LISTENING -> "Foreground Speech Listening" to ElectricCyan
        voiceState.phase == VoicePhase.PROCESSING -> "Processing Command…" to SignalAmber
        else -> "Standby Off — Tap Start Listening" to AlertCoral
    }

    val effectiveOrbPhase = when {
        nehaState.phase == NehaServicePhase.SPEAKING || voiceState.phase == VoicePhase.SPEAKING -> VoicePhase.SPEAKING
        nehaState.phase == NehaServicePhase.PROCESSING || voiceState.phase == VoicePhase.PROCESSING -> VoicePhase.PROCESSING
        nehaState.phase == NehaServicePhase.GEMINI_CONNECTED || nehaState.phase == NehaServicePhase.OFFLINE_LISTENING ||
            nehaState.phase == NehaServicePhase.AI_CALL_ACTIVE || voiceState.phase == VoicePhase.LISTENING -> VoicePhase.LISTENING
        nehaState.phase == NehaServicePhase.MIC_UNAVAILABLE || voiceState.phase == VoicePhase.ERROR -> VoicePhase.ERROR
        else -> VoicePhase.IDLE
    }

    val effectiveRms = if (nehaState.isMicActive || nehaState.isGeminiLiveConnected) nehaState.audioLevel else voiceState.rmsLevel

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(ObsidianBackground, Color(0xFF0E1627), ObsidianBackground)
                )
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "NEHA Voice HUD",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = if (!nehaState.lastWakePhrase.isNullOrBlank()) {
                        "Last wake: \"${nehaState.lastWakePhrase}\" (#${nehaState.wakeCount})"
                    } else {
                        "Wake phrases: \"Hey Neha\" & \"Neha\""
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = PrecisionEmerald,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = {
                        context.startActivity(Intent(context, NehaDialerActivity::class.java))
                    },
                ) {
                    Icon(Icons.Default.Phone, contentDescription = "NEHA Phone", modifier = Modifier.size(16.dp))
                }
                OutlinedButton(
                    onClick = onSwitchToTextChat,
                    modifier = Modifier.testTag("voice_text_fallback_button"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Text")
                }
            }
        }

        // Live telemetry & status strip
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            StatusChip(Icons.Default.BatteryStd, "${telemetry.batteryPercent}%", if (telemetry.batteryPercent <= 15) AlertCoral else PrecisionEmerald)
            StatusChip(
                if (nehaState.isMicActive) Icons.Default.Mic else Icons.Default.MicOff,
                if (nehaState.isMicActive) "Mic Active" else "Mic Idle",
                if (nehaState.isMicActive) PrecisionEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            StatusChip(
                Icons.Default.Shield,
                if (permissions.accessibilityEnabled) "Control ON" else "Control OFF",
                if (permissions.accessibilityEnabled) ElectricCyan else SignalAmber,
                onClick = onOpenPermissions,
            )
            StatusChip(
                Icons.Default.Call,
                callState.phase.label,
                if (callState.phase == NehaCallPhase.IDLE) MaterialTheme.colorScheme.onSurfaceVariant else SignalAmber,
            )
            val appDisplay = nehaState.activeForegroundApp.ifBlank { activeContextApp.orEmpty() }
            if (appDisplay.isNotBlank()) {
                StatusChip(Icons.Default.GraphicEq, appDisplay.substringAfterLast('.'), NeuralIndigo)
            }
        }

        // Confirmation banner for risky voice actions
        AnimatedVisibility(visible = nehaState.pendingConfirmation != null) {
            nehaState.pendingConfirmation?.let { pending ->
                NovaSurfaceCard(
                    borderColor = AlertCoral,
                    containerColor = Color(0xFF28121B),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Security, contentDescription = null, tint = AlertCoral)
                        Text(pending.title, style = MaterialTheme.typography.titleSmall, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(pending.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = onCancelPending, modifier = Modifier.weight(1f)) {
                            Text("Cancel")
                        }
                        Button(
                            onClick = onConfirmPending,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = AlertCoral),
                        ) {
                            Text("Confirm", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Experimental AI Call Conversation card when a call is active
        AnimatedVisibility(visible = callState.phase == NehaCallPhase.ACTIVE) {
            NovaSurfaceCard(
                borderColor = if (nehaState.isAiCallModeActive) Color(0xFFA855F7) else SignalAmber,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.RecordVoiceOver, contentDescription = null, tint = Color(0xFFA855F7))
                    Text(
                        text = if (nehaState.isAiCallModeActive) "EXPERIMENTAL: AI Call Mode Active" else "Active Phone Call Detected",
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Uses speakerphone + permitted mic audio with echo cancellation (Android does not allow unrestricted cellular downlink capture).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = onToggleAiCall,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (nehaState.isAiCallModeActive) AlertCoral else Color(0xFFA855F7),
                    ),
                ) {
                    Text(if (nehaState.isAiCallModeActive) "Stop AI Call Conversation" else "Start AI Call Conversation")
                }
            }
        }

        // Central 3D-style Reactive Orb
        ReactiveVoiceOrb(
            phase = effectiveOrbPhase,
            rmsLevel = effectiveRms,
            orbSize = 188.dp,
            tag = "voice_screen_orb",
            onClick = {
                if (!permissions.microphoneGranted) {
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                } else {
                    onStartOrEndLive()
                }
            },
        )

        // Color-coded status pill
        Surface(
            color = ObsidianSurfaceContainer,
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.2.dp, statusColor.copy(alpha = 0.6f)),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Default.GraphicEq, contentDescription = null, tint = statusColor, modifier = Modifier.size(16.dp))
                Text(text = statusLabel, style = MaterialTheme.typography.labelLarge, color = statusColor)
            }
        }

        // Primary Unified Controls: Start Standby / Pause / Gemini Live Talk Now
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    if (!permissions.microphoneGranted) {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    } else if (!nehaState.isStandbyEnabled) {
                        onStartStandby()
                    } else {
                        onPauseOrResumeStandby()
                    }
                },
                modifier = Modifier.weight(1f).height(48.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = when {
                        !nehaState.isStandbyEnabled -> PrecisionEmerald
                        nehaState.isPaused -> SignalAmber
                        else -> ObsidianSurfaceContainer
                    },
                    contentColor = if (!nehaState.isStandbyEnabled || nehaState.isPaused) Color.Black else PrecisionEmerald,
                ),
            ) {
                Icon(
                    imageVector = when {
                        !nehaState.isStandbyEnabled || nehaState.isPaused -> Icons.Default.PlayArrow
                        else -> Icons.Default.Pause
                    },
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = when {
                        !nehaState.isStandbyEnabled -> "Start Standby"
                        nehaState.isPaused -> "Resume"
                        else -> "Pause"
                    },
                    fontWeight = FontWeight.Bold,
                )
            }

            Button(
                onClick = {
                    if (!permissions.microphoneGranted) {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    } else {
                        onStartOrEndLive()
                    }
                },
                modifier = Modifier.weight(1f).height(48.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (nehaState.isGeminiLiveConnected) Color(0xFFA855F7) else ElectricCyan,
                    contentColor = Color.Black,
                ),
            ) {
                Icon(
                    imageVector = if (nehaState.isGeminiLiveConnected) Icons.Default.Stop else Icons.Default.Mic,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (nehaState.isGeminiLiveConnected) "End Live" else "Gemini Live",
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // Stop Assistant & Emergency Stop buttons
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    onStopNehaService()
                    onStopAll()
                },
                modifier = Modifier.weight(1f).height(44.dp).testTag("voice_stop_all_button"),
            ) {
                Icon(Icons.Default.StopCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Stop Assistant", style = MaterialTheme.typography.labelMedium)
            }
            Button(
                onClick = onEmergencyStop,
                colors = ButtonDefaults.buttonColors(containerColor = AlertCoralContainer, contentColor = AlertCoral),
                modifier = Modifier.weight(1f).height(44.dp),
            ) {
                Icon(Icons.Default.WarningAmber, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Emergency Stop", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
            }
        }

        // Error banner
        val err = nehaState.lastError ?: voiceState.errorMessage
        if (!err.isNullOrBlank()) {
            Surface(color = AlertCoralContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = AlertCoral,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }

        // Live transcripts
        NovaSurfaceCard(modifier = Modifier.fillMaxWidth()) {
            Text("RECOGNIZED SPEECH", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = nehaState.liveUserTranscript.ifBlank {
                    voiceState.liveTranscript.ifBlank {
                        "Try: \"Hey Neha, volume 50 percent kar do\" or \"Neha, mummy ko call lagao\""
                    }
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        NovaSurfaceCard(borderColor = NeuralIndigo.copy(alpha = 0.45f), modifier = Modifier.fillMaxWidth()) {
            Text("NEHA RESPONSE", style = MaterialTheme.typography.labelSmall, color = Color(0xFFA855F7))
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = nehaState.liveAssistantTranscript.ifBlank {
                    voiceState.lastAiReply.ifBlank {
                        "NEHA speaks Hindi, English, and Hinglish naturally via Gemini Live (Firebase AI Logic) with instant interruption."
                    }
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        // Language mode selector (preserved from existing app)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                LanguageMode.AUTO to "Auto",
                LanguageMode.HINGLISH to "Hinglish",
                LanguageMode.HINDI to "हिंदी",
                LanguageMode.ENGLISH to "English",
            ).forEach { (mode, label) ->
                FilterChip(
                    selected = preferences.languageMode == mode,
                    onClick = { onSelectLanguage(mode) },
                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Legacy in-app turn-based SpeechRecognizer / Loop / Mute controls (preserved!)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    if (voiceState.phase == VoicePhase.LISTENING) onStopListening()
                    else if (voiceState.phase == VoicePhase.SPEAKING) onInterruptSpeaking()
                    else if (permissions.microphoneGranted) onStartListening()
                    else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                },
                modifier = Modifier.weight(1f).height(44.dp),
            ) {
                Text(
                    text = if (voiceState.phase == VoicePhase.LISTENING) "Stop STT" else "Quick STT",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            OutlinedButton(
                onClick = onToggleContinuous,
                modifier = Modifier.weight(1f).height(44.dp).testTag("voice_continuous_toggle"),
            ) {
                Icon(Icons.Default.Loop, contentDescription = null, tint = if (preferences.continuousConversation) PrecisionEmerald else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(if (preferences.continuousConversation) "Loop On" else "Loop Off", style = MaterialTheme.typography.labelSmall)
            }
            OutlinedButton(
                onClick = onToggleMute,
                modifier = Modifier.weight(1f).height(44.dp).testTag("voice_mute_toggle"),
            ) {
                Icon(
                    if (preferences.voiceOutputMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = null,
                    tint = if (preferences.voiceOutputMuted) AlertCoral else ElectricCyan,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(if (preferences.voiceOutputMuted) "Muted" else "Audio", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun StatusChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: (() -> Unit)? = null,
) {
    Surface(
        color = ObsidianSurfaceContainer,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.4f)),
        onClick = onClick ?: {},
        enabled = onClick != null,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
        }
    }
}
