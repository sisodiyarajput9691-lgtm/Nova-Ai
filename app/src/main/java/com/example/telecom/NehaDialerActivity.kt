package com.example.telecom

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.neha.NehaAssistantState
import com.example.neha.NehaVoiceService
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.AlertCoralContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.NeuralIndigo
import com.example.ui.theme.NovaTheme
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.PrecisionEmerald
import com.example.ui.theme.SignalAmber

/**
 * Default Dialer & In-Call UI required for Android RoleManager.ROLE_DIALER.
 * Also hosts the explicit user toggle for Experimental AI Call Conversation.
 */
class NehaDialerActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        val initialNumber = intent?.data?.schemeSpecificPart.orEmpty()

        setContent {
            NovaTheme {
                val callState by CallController.callState.collectAsStateWithLifecycle()
                val nehaState by NehaAssistantState.state.collectAsStateWithLifecycle()
                NehaDialerScreen(
                    initialNumber = initialNumber,
                    callState = callState,
                    aiCallActive = nehaState.isAiCallModeActive,
                    onPlaceCall = { number -> CallController.placeCallNumber(this, number) },
                    onAnswer = { CallController.answerCall(this) },
                    onReject = { CallController.rejectOrEndCall(this, preferReject = true) },
                    onEnd = { CallController.rejectOrEndCall(this, preferReject = false) },
                    onToggleSpeaker = { CallController.setSpeaker(this, !callState.isSpeakerOn) },
                    onToggleMute = { CallController.setMuted(this, !callState.isMuted) },
                    onToggleHold = { CallController.toggleHold() },
                    onToggleAiCall = {
                        if (nehaState.isAiCallModeActive) {
                            NehaVoiceService.sendAction(this, NehaVoiceService.ACTION_STOP_AI_CALL)
                        } else {
                            NehaVoiceService.sendAction(this, NehaVoiceService.ACTION_START_AI_CALL)
                        }
                    },
                    onClose = { finish() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }
}

@Composable
private fun NehaDialerScreen(
    initialNumber: String,
    callState: NehaCallUiState,
    aiCallActive: Boolean,
    onPlaceCall: (String) -> Unit,
    onAnswer: () -> Unit,
    onReject: () -> Unit,
    onEnd: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleHold: () -> Unit,
    onToggleAiCall: () -> Unit,
    onClose: () -> Unit,
) {
    var dialNumber by remember(initialNumber) { mutableStateOf(initialNumber) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Alexa PHONE",
                style = MaterialTheme.typography.labelLarge,
                color = ElectricCyan,
            )
            Text(
                text = callState.phase.label,
                style = MaterialTheme.typography.titleMedium,
                color = when (callState.phase) {
                    NehaCallPhase.RINGING -> SignalAmber
                    NehaCallPhase.ACTIVE -> PrecisionEmerald
                    NehaCallPhase.DISCONNECTED -> AlertCoral
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }

        if (callState.phase == NehaCallPhase.IDLE || callState.phase == NehaCallPhase.DISCONNECTED) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                OutlinedTextField(
                    value = dialNumber,
                    onValueChange = { dialNumber = it },
                    label = { Text("Enter phone number") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = { if (dialNumber.isNotBlank()) onPlaceCall(dialNumber) },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = PrecisionEmerald),
                ) {
                    Icon(Icons.Default.Call, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Call", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) {
                    Text("Back to Alexa")
                }
            }
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    modifier = Modifier.size(92.dp),
                    shape = CircleShape,
                    color = ObsidianSurfaceContainer,
                    border = BorderStroke(2.dp, ElectricCyan.copy(alpha = 0.6f)),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = (callState.callerName.ifBlank { callState.callerNumber }).take(1).ifBlank { "?" }.uppercase(),
                            style = MaterialTheme.typography.displaySmall,
                            color = ElectricCyan,
                        )
                    }
                }
                Text(
                    text = callState.callerName.ifBlank { callState.callerNumber.ifBlank { "Unknown Caller" } },
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                )
                if (callState.callerName.isNotBlank() && callState.callerNumber.isNotBlank()) {
                    Text(
                        text = callState.callerNumber,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (callState.phase == NehaCallPhase.ACTIVE) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        color = if (aiCallActive) NeuralIndigo.copy(alpha = 0.2f) else ObsidianSurfaceContainer,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, if (aiCallActive) NeuralIndigo else ObsidianBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = if (aiCallActive) "EXPERIMENTAL: AI Call Mode ACTIVE" else "Experimental AI Call Conversation",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (aiCallActive) NeuralIndigo else SignalAmber,
                            )
                            Text(
                                text = "Keep Speakerphone ON & Mic Unmuted! Uses speakerphone + ${if (aiCallActive) "boosted voice" else "permitted mic audio"}. Android 15 non-root blocks direct cellular line injection, so Vivo echo cancellation may soften Alexa's voice to the caller.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (aiCallActive && (!callState.isSpeakerOn || callState.isMuted)) {
                                Surface(
                                    color = AlertCoralContainer,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, AlertCoral),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = when {
                                                !callState.isSpeakerOn && callState.isMuted ->
                                                    "WARNING: Speaker is OFF and Call is MUTED — caller cannot hear Neha!"
                                                !callState.isSpeakerOn ->
                                                    "WARNING: Speaker is OFF (earpiece) — caller cannot hear Neha!"
                                                else ->
                                                    "WARNING: Call Mic is MUTED — caller cannot hear Neha!"
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = AlertCoral,
                                        )
                                        Button(
                                            onClick = {
                                                if (callState.isMuted) onToggleMute()
                                                if (!callState.isSpeakerOn) onToggleSpeaker()
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = AlertCoral),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text("Fix: Turn Speaker ON & Unmute")
                                        }
                                    }
                                }
                            }
                            Button(
                                onClick = onToggleAiCall,
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (aiCallActive) AlertCoral else NeuralIndigo,
                                ),
                            ) {
                                Icon(Icons.Default.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (aiCallActive) "Stop AI Call Mode" else "Start AI Call Mode")
                            }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth()) {
                if (callState.phase != NehaCallPhase.RINGING) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        FilledTonalIconButton(onClick = onToggleMute, modifier = Modifier.size(58.dp)) {
                            Icon(
                                imageVector = if (callState.isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                                contentDescription = "Mute",
                                tint = if (callState.isMuted) AlertCoral else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        FilledTonalIconButton(onClick = onToggleSpeaker, modifier = Modifier.size(58.dp)) {
                            Icon(
                                imageVector = Icons.Default.VolumeUp,
                                contentDescription = "Speaker",
                                tint = if (callState.isSpeakerOn) ElectricCyan else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        FilledTonalIconButton(
                            onClick = onToggleHold,
                            enabled = callState.isHoldSupported,
                            modifier = Modifier.size(58.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Pause,
                                contentDescription = "Hold",
                                tint = if (callState.phase == NehaCallPhase.HOLDING) SignalAmber else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    if (callState.phase == NehaCallPhase.RINGING) {
                        Button(
                            onClick = onReject,
                            colors = ButtonDefaults.buttonColors(containerColor = AlertCoralContainer, contentColor = AlertCoral),
                            modifier = Modifier.weight(1f).height(56.dp),
                        ) {
                            Icon(Icons.Default.CallEnd, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Reject")
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Button(
                            onClick = onAnswer,
                            colors = ButtonDefaults.buttonColors(containerColor = PrecisionEmerald),
                            modifier = Modifier.weight(1f).height(56.dp),
                        ) {
                            Icon(Icons.Default.Call, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Answer")
                        }
                    } else {
                        Button(
                            onClick = onEnd,
                            colors = ButtonDefaults.buttonColors(containerColor = AlertCoral),
                            modifier = Modifier.fillMaxWidth().height(56.dp),
                        ) {
                            Icon(Icons.Default.CallEnd, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("End Call", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
