package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SettingsApplications
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.device.PermissionSnapshot
import com.example.ui.components.NovaSurfaceCard
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.NeuralIndigo
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.PrecisionEmerald
import com.example.ui.theme.PrecisionEmeraldContainer
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalAmberContainer
import kotlinx.coroutines.delay

@Composable
fun SplashScreen(
    readyToProceed: Boolean = true,
    onFinished: () -> Unit
) {
    LaunchedEffect(readyToProceed) {
        if (readyToProceed) {
            delay(1000L)
            onFinished()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(ObsidianBackground, Color(0xFF0E1626), ObsidianBackground)
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(32.dp)
        ) {
            Surface(
                modifier = Modifier.size(104.dp),
                shape = CircleShape,
                color = ObsidianSurface,
                border = BorderStroke(1.5.dp, ElectricCyan.copy(alpha = 0.6f))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_nova_icon_clean),
                    contentDescription = "Nova AI emblem",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Text(
                text = "NOVA AI",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Hindi • English • Hinglish Personal Android Agent",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

private data class OnboardingPage(
    val icon: ImageVector,
    val badge: String,
    val title: String,
    val description: String,
    val example: String
)

@Composable
fun OnboardingScreen(
    onComplete: () -> Unit
) {
    val pages = listOf(
        OnboardingPage(
            icon = Icons.Default.Mic,
            badge = "TWO-WAY VOICE ENGINE",
            title = "Speak naturally in Hindi, English, or Hinglish",
            description = "Talk hands-free with automatic language detection, natural voice output, instant interruption, and continuous follow-up context.",
            example = "\"NOVA, YouTube kholo\" → \"Ab search karo music\""
        ),
        OnboardingPage(
            icon = Icons.Default.SettingsApplications,
            badge = "VERIFIED ANDROID CONTROL",
            title = "Real actions with honest verification",
            description = "Open installed apps, jump straight to Wi-Fi, Bluetooth, Display, or Sound settings, set reminders and alarms, and inspect live device telemetry.",
            example = "\"Kal subah 7 baje alarm laga dena\""
        ),
        OnboardingPage(
            icon = Icons.Default.Security,
            badge = "PRIVACY & SAFETY FIRST",
            title = "You stay in control of every permission",
            description = "Your personal memory, notes, and reminders stay private on your device. NOVA always asks before sensitive actions and never bypasses OTP or lock screens.",
            example = "Optional Accessibility screen reader + Zero-permission Screenshot AI"
        )
    )

    var pageIndex by rememberSaveable { mutableIntStateOf(0) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 560.dp)
                .padding(24.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "NOVA AI",
                    style = MaterialTheme.typography.titleLarge,
                    color = ElectricCyan
                )
                TextButton(
                    onClick = onComplete,
                    modifier = Modifier.testTag("onboarding_skip_button")
                ) {
                    Text("Skip")
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_nova_hero_banner_1796811436330),
                    contentDescription = "Nova AI acoustic banner",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(MaterialTheme.shapes.large)
                )

                AnimatedContent(targetState = pageIndex, label = "onboardingSlide") { idx ->
                    val page = pages[idx]
                    NovaSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = page.icon,
                                    contentDescription = null,
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = page.badge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ElectricCyan
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = page.title,
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = page.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Surface(
                            color = ObsidianBackground,
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, NeuralIndigo.copy(alpha = 0.4f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = NeuralIndigo,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = page.example,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    pages.indices.forEach { i ->
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .height(6.dp)
                                .width(if (i == pageIndex) 26.dp else 8.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (i == pageIndex) ElectricCyan
                                    else MaterialTheme.colorScheme.outline
                                )
                        )
                    }
                }

                Button(
                    onClick = {
                        if (pageIndex < pages.lastIndex) {
                            pageIndex++
                        } else {
                            onComplete()
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("onboarding_next_button")
                ) {
                    Text(if (pageIndex < pages.lastIndex) "Continue" else "Set Up Permissions")
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun PermissionSetupScreen(
    permissions: PermissionSnapshot,
    onRefreshPermissions: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onContinue: () -> Unit
) {
    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { onRefreshPermissions() }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { onRefreshPermissions() }

    LaunchedEffect(Unit) {
        onRefreshPermissions()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Permission Transparency",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Grant only the permissions you want. NOVA never records in the background without your action and never reads passwords.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            PermissionItemCard(
                icon = Icons.Default.Mic,
                title = "Microphone (Voice Conversation)",
                description = "Required for Hindi, English, and Hinglish voice commands and continuous two-way voice chat.",
                granted = permissions.microphoneGranted,
                buttonLabel = if (permissions.microphoneGranted) "Granted" else "Grant Mic",
                testTag = "grant_mic_button",
                onAction = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
            )

            PermissionItemCard(
                icon = Icons.Default.Notifications,
                title = "Notifications (Reminders)",
                description = "Allows NOVA to alert you when your scheduled reminders trigger on Android 13–15.",
                granted = permissions.notificationsGranted,
                buttonLabel = if (permissions.notificationsGranted) "Granted" else "Allow Alerts",
                testTag = "grant_notif_button",
                onAction = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        onRefreshPermissions()
                    }
                }
            )

            PermissionItemCard(
                icon = Icons.Default.Alarm,
                title = "Exact Alarms (Optional)",
                description = "Ensures reminders fire at the exact minute on Android 15. Without it, NOVA falls back to battery-friendly delivery.",
                granted = permissions.exactAlarmGranted,
                buttonLabel = if (permissions.exactAlarmGranted) "Enabled" else "Open Settings",
                testTag = "grant_alarm_button",
                onAction = onOpenExactAlarmSettings
            )

            PermissionItemCard(
                icon = Icons.Default.AccessibilityNew,
                title = "Accessibility Screen Reader (Optional)",
                description = "Strictly opt-in. Lets NOVA read visible non-password text from your current screen when you ask for a summary. You can also use zero-permission Screenshot AI instead.",
                granted = permissions.accessibilityEnabled,
                buttonLabel = if (permissions.accessibilityEnabled) "Active" else "Configure",
                testTag = "grant_accessibility_button",
                onAction = onOpenAccessibilitySettings
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onRefreshPermissions,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("refresh_permissions_button")
                ) {
                    Text("Refresh Status")
                }
                Button(
                    onClick = onContinue,
                    modifier = Modifier
                        .weight(1.4f)
                        .height(50.dp)
                        .testTag("permissions_continue_button")
                ) {
                    Text("Enter NOVA AI")
                }
            }
        }
    }
}

@Composable
private fun PermissionItemCard(
    icon: ImageVector,
    title: String,
    description: String,
    granted: Boolean,
    buttonLabel: String,
    testTag: String,
    onAction: () -> Unit
) {
    NovaSurfaceCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (granted) PrecisionEmerald else ElectricCyan,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Surface(
                color = if (granted) PrecisionEmeraldContainer else SignalAmberContainer,
                shape = RoundedCornerShape(999.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (granted) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = PrecisionEmerald,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    Text(
                        text = if (granted) "Ready" else "Off",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (granted) PrecisionEmerald else SignalAmber
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(12.dp))
        if (!granted) {
            OutlinedButton(
                onClick = onAction,
                modifier = Modifier.testTag(testTag)
            ) {
                Text(buttonLabel)
            }
        }
    }
}
