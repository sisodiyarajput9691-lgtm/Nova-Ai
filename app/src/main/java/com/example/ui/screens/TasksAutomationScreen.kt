package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.Launch
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenshotMonitor
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.StepExecutionState
import com.example.ai.TaskPlan
import com.example.automation.ScreenSnapshot
import com.example.data.local.ActionVerificationStatus
import com.example.data.local.TaskLogEntity
import com.example.device.InstalledAppInfo
import com.example.device.PermissionSnapshot
import com.example.ui.components.NovaEmptyState
import com.example.ui.components.NovaSurfaceCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.VerificationStatusPill
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.AlertCoralContainer
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.NeuralIndigo
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.PrecisionEmerald
import com.example.ui.theme.SignalAmber

@Composable
fun TasksAutomationScreen(
    activePlan: TaskPlan?,
    taskLogs: List<TaskLogEntity>,
    installedApps: List<InstalledAppInfo>,
    permissions: PermissionSnapshot,
    screenSnapshot: ScreenSnapshot?,
    screenAnalysisResult: String?,
    aiBusyStatus: String?,
    onStopTask: () -> Unit,
    onRetryTask: () -> Unit,
    onLaunchApp: (InstalledAppInfo) -> Unit,
    onOpenSettingsTarget: (String) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onSummarizeLiveScreen: (String) -> Unit,
    onAnalyzeScreenshotUri: (Uri, String) -> Unit,
    onClearScreenCapture: () -> Unit,
    onRefreshApps: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var appSearchQuery by rememberSaveable { mutableStateOf("") }
    var screenQuestion by rememberSaveable { mutableStateOf("Is screen par kya likha hai? Summarize karo.") }

    val screenshotPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onAnalyzeScreenshotUri(uri, screenQuestion)
        }
    }

    val filteredApps = installedApps.filter { app ->
        appSearchQuery.isBlank() ||
            app.label.contains(appSearchQuery, ignoreCase = true) ||
            app.packageName.contains(appSearchQuery, ignoreCase = true)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Text(
            text = "Tasks & Device Automation",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = "Official Android Intents, Deep Links, Optional Accessibility & Vision",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("Planner & Logs", "Apps & Controls", "Screen AI").forEachIndexed { idx, label ->
                FilterChip(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("tasks_tab_$idx")
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        when (selectedTab) {
            0 -> LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                item {
                    SectionHeader(title = "Active Multi-Step Plan")
                    Spacer(modifier = Modifier.height(8.dp))
                    if (activePlan == null) {
                        NovaEmptyState(
                            icon = Icons.Default.Settings,
                            title = "No active multi-step task",
                            subtitle = "Give Alexa a command like \"Open Chrome, search gold price, and summarize\" to see step-by-step verification here."
                        )
                    } else {
                        NovaSurfaceCard(
                            borderColor = ElectricCyan.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = activePlan.userCommand,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            activePlan.steps.forEachIndexed { index, step ->
                                val stepColor = when (step.state) {
                                    StepExecutionState.COMPLETED -> PrecisionEmerald
                                    StepExecutionState.ATTEMPTED -> ElectricCyan
                                    StepExecutionState.RUNNING -> NeuralIndigo
                                    StepExecutionState.REQUIRES_CONFIRMATION, StepExecutionState.AWAITING_PERMISSION -> SignalAmber
                                    StepExecutionState.FAILED, StepExecutionState.CANCELLED -> AlertCoral
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                    Text(
                                        text = "${index + 1}. ${step.action.title} • ${step.state.name}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = stepColor
                                    )
                                    if (step.detail.isNotBlank()) {
                                        Text(
                                            text = step.detail,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = onStopTask,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AlertCoralContainer,
                                        contentColor = AlertCoral
                                    ),
                                    modifier = Modifier.testTag("stop_task_button")
                                ) {
                                    Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Stop / Cancel")
                                }
                                OutlinedButton(
                                    onClick = onRetryTask,
                                    modifier = Modifier.testTag("retry_task_button")
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Retry")
                                }
                            }
                        }
                    }
                }

                item {
                    SectionHeader(title = "Verified Execution History")
                }

                if (taskLogs.isEmpty()) {
                    item {
                        NovaEmptyState(
                            icon = Icons.Default.Apps,
                            title = "No executed actions yet",
                            subtitle = "Every app launch, settings jump, reminder, and screen scan is logged honestly here."
                        )
                    }
                } else {
                    items(taskLogs, key = { it.id }) { log ->
                        val status = runCatching {
                            ActionVerificationStatus.valueOf(log.status)
                        }.getOrDefault(ActionVerificationStatus.ATTEMPTED)
                        NovaSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = log.command,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                VerificationStatusPill(status = status)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = log.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            1 -> LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                item {
                    SectionHeader(title = "Android Settings Shortcuts")
                    Spacer(modifier = Modifier.height(8.dp))
                    val settingsGrid = listOf(
                        Triple("Wi-Fi", Icons.Default.Wifi, "Wi-Fi"),
                        Triple("Bluetooth", Icons.Default.Bluetooth, "Bluetooth"),
                        Triple("Display", Icons.Default.Brightness6, "Display"),
                        Triple("Sound", Icons.Default.VolumeUp, "Sound"),
                        Triple("Battery", Icons.Default.Settings, "Battery"),
                        Triple("Notifications", Icons.Default.NotificationsActive, "Notifications")
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        settingsGrid.chunked(3).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowItems.forEach { (label, icon, target) ->
                                    NovaSurfaceCard(
                                        onClick = { onOpenSettingsTarget(target) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(icon, contentDescription = label, tint = ElectricCyan, modifier = Modifier.size(20.dp))
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    SectionHeader(
                        title = "Launchable Installed Apps (${filteredApps.size})",
                        actionLabel = "Refresh",
                        onActionClick = onRefreshApps
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = appSearchQuery,
                        onValueChange = { appSearchQuery = it },
                        placeholder = { Text("Search installed apps...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ElectricCyan,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedContainerColor = ObsidianSurfaceContainer,
                            unfocusedContainerColor = ObsidianSurfaceContainer
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("app_search_input")
                    )
                }

                items(filteredApps.take(50), key = { it.packageName }) { app ->
                    Surface(
                        color = ObsidianSurfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onLaunchApp(app) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = app.packageName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.Launch,
                                contentDescription = "Launch ${app.label}",
                                tint = ElectricCyan,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            else -> LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                item {
                    NovaSurfaceCard(
                        borderColor = NeuralIndigo.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.ImageSearch, contentDescription = null, tint = ElectricCyan)
                            Text(
                                text = "Zero-Permission Screenshot AI (OCR + Summary)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Select any screenshot using the Android Photo Picker (no storage permission needed). Gemini Vision extracts text and summarizes it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = screenQuestion,
                            onValueChange = { screenQuestion = it },
                            label = { Text("Question about screen / screenshot") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = {
                                screenshotPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pick_screenshot_analyze_button")
                        ) {
                            Icon(Icons.Default.ScreenshotMonitor, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Pick Screenshot & Analyze")
                        }
                    }
                }

                item {
                    NovaSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Default.AccessibilityNew,
                                contentDescription = null,
                                tint = if (permissions.accessibilityEnabled) PrecisionEmerald else SignalAmber
                            )
                            Text(
                                text = if (permissions.accessibilityEnabled) {
                                    "Accessibility Screen Reader: ACTIVE"
                                } else {
                                    "Accessibility Screen Reader: OFF (Optional)"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = if (permissions.accessibilityEnabled) PrecisionEmerald else SignalAmber
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "When enabled by you in Android Settings, Alexa safely reads visible non-password text, clicks semantic buttons, scrolls, types text, and navigates.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!permissions.accessibilityEnabled) {
                                OutlinedButton(
                                    onClick = onOpenAccessibilitySettings,
                                    modifier = Modifier.testTag("enable_accessibility_button")
                                ) {
                                    Text("Enable in Settings")
                                }
                            } else {
                                Button(
                                    onClick = { onSummarizeLiveScreen(screenQuestion) },
                                    modifier = Modifier.testTag("summarize_live_screen_button")
                                ) {
                                    Text("Summarize Last Screen")
                                }
                                OutlinedButton(onClick = onClearScreenCapture) {
                                    Text("Clear")
                                }
                            }
                        }

                        if (screenSnapshot != null) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "Captured app: ${screenSnapshot.packageName} (${screenSnapshot.elementCount} elements)",
                                style = MaterialTheme.typography.labelSmall,
                                color = ElectricCyan
                            )
                            Text(
                                text = screenSnapshot.extractedText.take(300),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (!aiBusyStatus.isNullOrBlank()) {
                    item {
                        Text(
                            text = aiBusyStatus,
                            style = MaterialTheme.typography.labelLarge,
                            color = ElectricCyan
                        )
                    }
                }

                if (!screenAnalysisResult.isNullOrBlank()) {
                    item {
                        NovaSurfaceCard(
                            borderColor = PrecisionEmerald.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "SCREEN UNDERSTANDING RESULT",
                                style = MaterialTheme.typography.labelSmall,
                                color = PrecisionEmerald
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = screenAnalysisResult,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}
