package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.ScreenshotMonitor
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ai.TaskPlan
import com.example.data.local.ReminderEntity
import com.example.device.DeviceTelemetry
import com.example.reminders.ReminderManager
import com.example.ui.components.ConnectionBadge
import com.example.ui.components.NovaSurfaceCard
import com.example.ui.components.ReactiveVoiceOrb
import com.example.ui.components.SectionHeader
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.NeuralIndigo
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.PrecisionEmerald
import com.example.voice.VoicePhase
import com.example.voice.VoiceUiState
import java.util.Locale

private data class QuickActionChip(
    val label: String,
    val icon: ImageVector,
    val command: String
)

@Composable
fun DashboardScreen(
    telemetry: DeviceTelemetry,
    voiceState: VoiceUiState,
    activeTaskPlan: TaskPlan?,
    upcomingReminders: List<ReminderEntity>,
    memoryCount: Int,
    onOpenVoice: () -> Unit,
    onOpenChat: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenReminders: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenSettings: () -> Unit,
    onQuickCommand: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var quickInput by rememberSaveable { mutableStateOf("") }

    val quickActions = listOf(
        QuickActionChip("YouTube", Icons.Default.PlayCircleOutline, "YouTube kholo"),
        QuickActionChip("Volume 50%", Icons.Default.Wifi, "Volume 50 percent kar do"),
        QuickActionChip("Bluetooth", Icons.Default.Bluetooth, "Open Bluetooth settings"),
        QuickActionChip("Screen Read", Icons.Default.ScreenshotMonitor, "Current screen par kya likha hai?"),
        QuickActionChip("Device Info", Icons.Default.Memory, "Battery aur storage status batao"),
        QuickActionChip("7 AM Alarm", Icons.Default.Alarm, "Kal subah 7 baje alarm laga dena")
    )

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBackground),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Top Header with NOVA branding & Connection Status
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "NEHA AI",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${telemetry.manufacturer} ${telemetry.deviceModel} • ${telemetry.androidVersion}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ConnectionBadge(
                        isOnline = telemetry.isOnline,
                        label = if (telemetry.networkStatus.contains("Wi-Fi")) "Wi-Fi" else "Net"
                    )
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("dashboard_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Open Settings",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Hero Voice Activation Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.extraLarge)
                    .background(ObsidianSurfaceContainer)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_nova_hero_banner_1796811436330),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = 0.28f,
                    modifier = Modifier.matchParentSize()
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    ObsidianSurfaceContainer.copy(alpha = 0.85f)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ReactiveVoiceOrb(
                        phase = voiceState.phase,
                        rmsLevel = voiceState.rmsLevel,
                        orbSize = 132.dp,
                        tag = "dashboard_voice_orb",
                        onClick = onOpenVoice
                    )
                    Text(
                        text = when (voiceState.phase) {
                            VoicePhase.LISTENING -> "Listening in Hindi / English / Hinglish..."
                            VoicePhase.PROCESSING -> "NEHA Brain planning..."
                            VoicePhase.SPEAKING -> "NEHA is speaking..."
                            else -> "Tap Orb for Voice & Wake Word"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Say \"Hey Neha\" or \"Neha\" • e.g. \"Neha, Instagram kholo\"",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Direct Text Command Input Bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = quickInput,
                    onValueChange = { quickInput = it },
                    placeholder = {
                        Text(
                            text = "Ask NEHA in Hindi, English, or Hinglish...",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ElectricCyan,
                        unfocusedBorderColor = ObsidianBorder,
                        focusedContainerColor = ObsidianSurfaceContainer,
                        unfocusedContainerColor = ObsidianSurfaceContainer
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("dashboard_command_input")
                )
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = ElectricCyan,
                    modifier = Modifier
                        .size(54.dp)
                        .testTag("dashboard_send_button")
                        .clickable {
                            if (quickInput.isNotBlank()) {
                                val cmd = quickInput
                                quickInput = ""
                                onQuickCommand(cmd)
                                onOpenChat()
                            }
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send command",
                            tint = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            }
        }

        // Quick Actions Horizontal Rail
        item {
            SectionHeader(title = "Quick Commands", actionLabel = "All Tools", onActionClick = onOpenTasks)
            Spacer(modifier = Modifier.height(10.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(quickActions) { chip ->
                    Surface(
                        color = ObsidianSurfaceContainer,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                onQuickCommand(chip.command)
                                onOpenChat()
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = chip.icon,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = chip.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        // Active Task Status Card (if any)
        if (activeTaskPlan != null) {
            item {
                NovaSurfaceCard(
                    borderColor = NeuralIndigo.copy(alpha = 0.5f),
                    onClick = onOpenTasks,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Latest Task Plan",
                            style = MaterialTheme.typography.labelLarge,
                            color = NeuralIndigo
                        )
                        Text(
                            text = "${activeTaskPlan.steps.size} step(s)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = activeTaskPlan.userCommand,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    activeTaskPlan.steps.take(2).forEach { step ->
                        Text(
                            text = "• ${step.action.title} [${step.state.name}]",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Shortcuts Row: Conversation & Personal Memory
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                NovaSurfaceCard(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("dashboard_chat_shortcut"),
                    onClick = onOpenChat
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Chat,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("AI Chat", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Context & Vision",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                NovaSurfaceCard(
                    modifier = Modifier
                        .weight(1f)
                        .testTag("dashboard_memory_shortcut"),
                    onClick = onOpenMemory
                ) {
                    Icon(
                        imageVector = Icons.Default.Psychology,
                        contentDescription = null,
                        tint = NeuralIndigo,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Memory", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "$memoryCount saved item(s)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Upcoming Reminders Overview
        item {
            SectionHeader(
                title = "Upcoming Reminders",
                actionLabel = "Manage",
                onActionClick = onOpenReminders
            )
            Spacer(modifier = Modifier.height(10.dp))
            val pending = upcomingReminders.filter { !it.isCompleted }.take(3)
            if (pending.isEmpty()) {
                NovaSurfaceCard(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onOpenReminders
                ) {
                    Text(
                        text = "No upcoming reminders yet",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Tap to add one or say: \"Kal subah 8 baje yaad dilana\"",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                NovaSurfaceCard(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onOpenReminders
                ) {
                    pending.forEachIndexed { idx, rem ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = rem.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = ReminderManager.formatTime(rem.triggerAtMillis),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ElectricCyan
                                )
                            }
                            Text(
                                text = rem.recurrence,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (idx < pending.lastIndex) {
                            Spacer(modifier = Modifier.height(10.dp))
                        }
                    }
                }
            }
        }

        // Live Device Telemetry Strip
        item {
            SectionHeader(title = "Live Device Telemetry")
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                NovaSurfaceCard(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (telemetry.isCharging) Icons.Default.BatteryChargingFull else Icons.Default.BatteryStd,
                            contentDescription = "Battery",
                            tint = PrecisionEmerald,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (telemetry.batteryPercent >= 0) "${telemetry.batteryPercent}%" else "N/A",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = if (telemetry.isCharging) "Charging" else "On Battery",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                NovaSurfaceCard(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Storage,
                            contentDescription = "Storage",
                            tint = ElectricCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = String.format(Locale.US, "%.1f GB", telemetry.availableStorageGb),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = String.format(Locale.US, "Free of %.0f GB", telemetry.totalStorageGb),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
