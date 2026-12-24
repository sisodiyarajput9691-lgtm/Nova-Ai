package com.example.ui.screens

import android.Manifest
import android.content.Intent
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
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.DoNotDisturb
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SettingsApplications
import androidx.compose.material.icons.filled.Wifi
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
            delay(900L)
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
                    contentDescription = "NEHA AI emblem",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Text(
                text = "NEHA AI",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Hands-Free Hindi • English • Hinglish Personal Agent",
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
            badge = "DUAL OFFLINE WAKE WORD",
            title = "Wake NEHA with \"Hey Neha\" or \"Neha\"",
            description = "One unified offline Sherpa-ONNX listener runs locally in a persistent microphone foreground service and launches Gemini Live only after waking.",
            example = "\"Neha, Instagram kholo\" • \"Hey Neha, volume 50 percent kar do\""
        ),
        OnboardingPage(
            icon = Icons.Default.SettingsApplications,
            badge = "TELECOM, VOLUME & ACCESSIBILITY",
            title = "Complete supported Android 15 control",
            description = "Default Dialer call answering/rejecting/speaker/mute, verified AudioManager volume streams, Accessibility screen actions, notifications, alarms, and memory.",
            example = "\"Neha, meri call uthao\" • \"Neha, mummy ko call lagao\""
        ),
        OnboardingPage(
            icon = Icons.Default.Security,
            badge = "HONEST PRIVACY & SAFETY",
            title = "You stay in control of every permission",
            description = "No hidden recording, no continuous cloud streaming in standby, and confirmation before calling, sending messages, deleting data, or sensitive taps.",
            example = "Pause Listening • Stop Assistant • Emergency Stop anytime"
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
                    text = "NEHA AI",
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
                    contentDescription = "NEHA AI acoustic banner",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(165.dp)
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
                                Icon(page.icon, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(16.dp))
                                Text(page.badge, style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(page.title, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(page.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(modifier = Modifier.height(12.dp))
                        Surface(
                            color = ObsidianBackground,
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, NeuralIndigo.copy(alpha = 0.4f))
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = NeuralIndigo, modifier = Modifier.size(16.dp))
                                Text(page.example, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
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
                                .background(if (i == pageIndex) ElectricCyan else MaterialTheme.colorScheme.outline)
                        )
                    }
                }

                Button(
                    onClick = {
                        if (pageIndex < pages.lastIndex) pageIndex++ else onComplete()
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp).testTag("onboarding_next_button")
                ) {
                    Text(if (pageIndex < pages.lastIndex) "Continue" else "Open Permissions Dashboard")
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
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
    onOpenNotificationListenerSettings: () -> Unit = {},
    onOpenDndSettings: () -> Unit = {},
    onOpenBatterySettings: () -> Unit = {},
    onOpenAppInfo: () -> Unit = {},
    defaultDialerIntentProvider: () -> Intent? = { null },
    onContinue: () -> Unit
) {
    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { onRefreshPermissions() }

    val contactsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { onRefreshPermissions() }

    val phoneLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { onRefreshPermissions() }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { onRefreshPermissions() }

    val dialerRoleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { onRefreshPermissions() }

    LaunchedEffect(Unit) { onRefreshPermissions() }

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
                .widthIn(max = 620.dp)
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "NEHA Permissions Dashboard",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Every status below is read live from Android 15. Nothing is faked. Return here after granting access to verify.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            PermissionItemCard(
                icon = Icons.Default.Mic,
                title = "Microphone",
                description = "Required for offline \"Hey Neha\" / \"Neha\" wake-word detection and Gemini Live voice conversation.",
                granted = permissions.microphoneGranted,
                buttonLabel = "Grant Mic",
                testTag = "grant_mic_button",
                onAction = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
            )

            PermissionItemCard(
                icon = Icons.Default.Contacts,
                title = "Contacts",
                description = "Lets NEHA find saved contact numbers when you say \"mummy ko call lagao\" and detect ambiguous matches.",
                granted = permissions.contactsGranted,
                buttonLabel = "Grant Contacts",
                testTag = "grant_contacts_button",
                onAction = { contactsLauncher.launch(Manifest.permission.READ_CONTACTS) }
            )

            PermissionItemCard(
                icon = Icons.Default.Call,
                title = "Phone Permissions",
                description = "Call Phone, Phone State, and Answer Phone Calls for native calling and call-state mic coordination.",
                granted = permissions.phonePermissionsGranted,
                buttonLabel = "Grant Phone",
                testTag = "grant_phone_button",
                onAction = {
                    val req = buildList {
                        add(Manifest.permission.CALL_PHONE)
                        add(Manifest.permission.READ_PHONE_STATE)
                        add(Manifest.permission.READ_CALL_LOG)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            add(Manifest.permission.ANSWER_PHONE_CALLS)
                        }
                    }
                    phoneLauncher.launch(req.toTypedArray())
                }
            )

            PermissionItemCard(
                icon = Icons.Default.PhoneInTalk,
                title = "Default Dialer Role (InCallService)",
                description = "Required by Android 15 for full Telecom incoming call answering, rejecting, holding, speaker, and mute control.",
                granted = permissions.defaultDialerHeld,
                buttonLabel = "Set Default Phone",
                testTag = "grant_dialer_role_button",
                onAction = {
                    val intent = defaultDialerIntentProvider()
                    if (intent != null) dialerRoleLauncher.launch(intent) else onOpenAppInfo()
                }
            )

            PermissionItemCard(
                icon = Icons.Default.Notifications,
                title = "Notifications",
                description = "Shows the persistent listening indicator, reminders, and missed-call alerts on Android 13–15.",
                granted = permissions.notificationsGranted,
                buttonLabel = "Allow Alerts",
                testTag = "grant_notif_button",
                onAction = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else onRefreshPermissions()
                }
            )

            PermissionItemCard(
                icon = Icons.Default.AccessibilityNew,
                title = "Accessibility Service (Phone Control)",
                description = "Strictly opt-in. Enables reading non-password screen text, semantic button taps, scrolling, typing, and Back/Home. Android 13–15 sideloaded APKs require App Info → ⋮ → Allow restricted settings first.",
                granted = permissions.accessibilityEnabled,
                buttonLabel = "Open Accessibility",
                testTag = "grant_accessibility_button",
                onAction = onOpenAccessibilitySettings,
                secondaryLabel = "App Info",
                onSecondaryAction = onOpenAppInfo,
            )

            PermissionItemCard(
                icon = Icons.Default.NotificationsActive,
                title = "Notification Listener",
                description = "Lets NEHA read authorized notifications when you ask \"aaj ke notifications padho\".",
                granted = permissions.notificationListenerEnabled,
                buttonLabel = "Enable Access",
                testTag = "grant_notif_listener_button",
                onAction = onOpenNotificationListenerSettings
            )

            PermissionItemCard(
                icon = Icons.Default.DoNotDisturb,
                title = "Do Not Disturb Policy (Silent Mode)",
                description = "Allows NEHA to switch the phone to Silent mode or adjust ringtone to 0% on Android 15.",
                granted = permissions.dndAccessGranted,
                buttonLabel = "Allow DND",
                testTag = "grant_dnd_button",
                onAction = onOpenDndSettings
            )

            PermissionItemCard(
                icon = Icons.Default.BatteryChargingFull,
                title = "Battery Optimization Exemption",
                description = "Reduces the chance of Vivo T2x / Funtouch OS stopping NEHA's offline wake-word service when the screen turns off.",
                granted = permissions.ignoringBatteryOptimizations,
                buttonLabel = "Set Unrestricted",
                testTag = "grant_battery_button",
                onAction = onOpenBatterySettings
            )

            PermissionItemCard(
                icon = Icons.Default.Alarm,
                title = "Exact Alarms (Optional)",
                description = "Ensures local reminders fire at the exact minute on Android 15.",
                granted = permissions.exactAlarmGranted,
                buttonLabel = "Open Settings",
                testTag = "grant_alarm_button",
                onAction = onOpenExactAlarmSettings
            )

            // Live read-only system status rows
            NovaSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                Text("LIVE SYSTEM STATUS", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                Spacer(modifier = Modifier.height(8.dp))
                LiveStatusRow(Icons.Default.GraphicEq, "Foreground Mic Service", permissions.foregroundServiceRunning, "Running", "Stopped")
                LiveStatusRow(Icons.Default.Wifi, "Internet Connection", permissions.internetConnected, "Online", "Offline")
                LiveStatusRow(Icons.Default.Cloud, "Gemini / Firebase AI Logic", permissions.geminiFirebaseReady, "Initialized", "Not Ready")
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = onRefreshPermissions,
                    modifier = Modifier.weight(1f).height(50.dp).testTag("refresh_permissions_button")
                ) { Text("Verify Status") }
                Button(
                    onClick = onContinue,
                    modifier = Modifier.weight(1.4f).height(50.dp).testTag("permissions_continue_button")
                ) { Text("Enter NEHA AI") }
            }
        }
    }
}

@Composable
private fun LiveStatusRow(
    icon: ImageVector,
    label: String,
    active: Boolean,
    okText: String,
    offText: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, contentDescription = null, tint = if (active) PrecisionEmerald else SignalAmber, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
        }
        Text(
            text = if (active) okText else offText,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) PrecisionEmerald else SignalAmber,
            fontWeight = FontWeight.SemiBold,
        )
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
    onAction: () -> Unit,
    secondaryLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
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
                Icon(icon, contentDescription = null, tint = if (granted) PrecisionEmerald else ElectricCyan, modifier = Modifier.size(22.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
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
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = PrecisionEmerald, modifier = Modifier.size(13.dp))
                    }
                    Text(
                        text = if (granted) "Enabled" else "Off",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (granted) PrecisionEmerald else SignalAmber
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!granted) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onAction, modifier = Modifier.testTag(testTag)) { Text(buttonLabel) }
                if (secondaryLabel != null && onSecondaryAction != null) {
                    TextButton(onClick = onSecondaryAction) { Text(secondaryLabel) }
                }
            }
        }
    }
}
