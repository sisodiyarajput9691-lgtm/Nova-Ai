package com.example.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.components.SensitiveActionConfirmationDialog
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.outlined.Language
import com.example.browser.AgentBrowserController
import com.example.ui.screens.AgentBrowserScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.MemoryScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.PermissionSetupScreen
import com.example.ui.screens.RemindersNotesScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.TasksAutomationScreen
import com.example.ui.screens.VoiceConversationScreen
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface
import com.example.viewmodel.NovaViewModel

object NovaRoutes {
    const val SPLASH = "splash"
    const val ONBOARDING = "onboarding"
    const val PERMISSIONS = "permissions"
    const val DASHBOARD = "dashboard"
    const val CHAT = "chat"
    const val VOICE = "voice"
    const val TASKS = "tasks"
    const val BROWSER = "browser"
    const val REMINDERS = "reminders"
    const val MEMORY = "memory"
    const val SETTINGS = "settings"
}

private data class NavDestinationItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

@Composable
fun NovaApp(viewModel: NovaViewModel) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val preferencesLoaded by viewModel.preferencesLoaded.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val messages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val memories by viewModel.memories.collectAsStateWithLifecycle()
    val reminders by viewModel.reminders.collectAsStateWithLifecycle()
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val taskLogs by viewModel.taskLogs.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val nehaRuntimeState by viewModel.nehaRuntimeState.collectAsStateWithLifecycle()
    val callState by viewModel.callState.collectAsStateWithLifecycle()
    val availableVoices by viewModel.availableVoices.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val geminiStatus by viewModel.geminiStatus.collectAsStateWithLifecycle()
    val apiKeyPreview by viewModel.apiKeyPreview.collectAsStateWithLifecycle()
    val availableGeminiModels by viewModel.availableGeminiModels.collectAsStateWithLifecycle()
    val connectorPreviews by viewModel.connectorPreviews.collectAsStateWithLifecycle()
    val connectorStatusMap by viewModel.connectorStatusMap.collectAsStateWithLifecycle()
    val openBrowserRequestSeq by AgentBrowserController.openBrowserRequestSeq.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val activePlan by viewModel.activeTaskPlan.collectAsStateWithLifecycle()
    val pendingSensitive by viewModel.pendingSensitiveAction.collectAsStateWithLifecycle()
    val pendingSuggestedMemory by viewModel.pendingSuggestedMemory.collectAsStateWithLifecycle()
    val aiBusyStatus by viewModel.aiBusyStatus.collectAsStateWithLifecycle()
    val aiErrorBanner by viewModel.aiErrorBanner.collectAsStateWithLifecycle()
    val screenSnapshot by viewModel.screenSnapshot.collectAsStateWithLifecycle()
    val screenAnalysisResult by viewModel.screenAnalysisResult.collectAsStateWithLifecycle()
    val activeContextApp by viewModel.activeContextApp.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()
    val openVoiceRequestSeq by viewModel.openVoiceRequestSeq.collectAsStateWithLifecycle()

    LaunchedEffect(toastMessage) {
        if (!toastMessage.isNullOrBlank()) {
            snackbarHostState.showSnackbar(toastMessage!!)
            viewModel.consumeToast()
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    LaunchedEffect(openVoiceRequestSeq, preferencesLoaded, currentRoute) {
        if (
            openVoiceRequestSeq > 0 &&
            preferencesLoaded &&
            currentRoute != null &&
            currentRoute != NovaRoutes.SPLASH &&
            currentRoute != NovaRoutes.ONBOARDING &&
            currentRoute != NovaRoutes.PERMISSIONS
        ) {
            viewModel.consumeOpenVoiceRequest()
            navController.navigate(NovaRoutes.VOICE) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    LaunchedEffect(openBrowserRequestSeq, preferencesLoaded, currentRoute) {
        if (
            openBrowserRequestSeq > 0 &&
            preferencesLoaded &&
            currentRoute != null &&
            currentRoute != NovaRoutes.SPLASH &&
            currentRoute != NovaRoutes.ONBOARDING &&
            currentRoute != NovaRoutes.PERMISSIONS
        ) {
            AgentBrowserController.consumeOpenRequest()
            navController.navigate(NovaRoutes.BROWSER) {
                launchSingleTop = true
            }
        }
    }

    val primaryNavItems = listOf(
        NavDestinationItem(NovaRoutes.DASHBOARD, "Home", Icons.Default.Dashboard, Icons.Outlined.Dashboard),
        NavDestinationItem(NovaRoutes.CHAT, "Chat", Icons.AutoMirrored.Filled.Chat, Icons.AutoMirrored.Outlined.Chat),
        NavDestinationItem(NovaRoutes.VOICE, "Voice", Icons.Default.Mic, Icons.Outlined.Mic),
        NavDestinationItem(NovaRoutes.TASKS, "Tasks", Icons.Default.Build, Icons.Outlined.Build),
        NavDestinationItem(NovaRoutes.REMINDERS, "Remind", Icons.Default.Notifications, Icons.Outlined.Notifications)
    )

    val railExtraItems = listOf(
        NavDestinationItem(NovaRoutes.BROWSER, "Browser", Icons.Default.Language, Icons.Outlined.Language),
        NavDestinationItem(NovaRoutes.MEMORY, "Memory", Icons.Default.Psychology, Icons.Outlined.Psychology),
        NavDestinationItem(NovaRoutes.SETTINGS, "Settings", Icons.Default.Settings, Icons.Outlined.Settings)
    )

    val showChrome = currentRoute != null &&
        currentRoute != NovaRoutes.SPLASH &&
        currentRoute != NovaRoutes.ONBOARDING &&
        currentRoute != NovaRoutes.PERMISSIONS

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground)
    ) {
        val useNavRail = maxWidth >= 600.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (showChrome && useNavRail) {
                NavigationRail(containerColor = ObsidianSurface) {
                    (primaryNavItems + railExtraItems).forEach { item ->
                        val selected = currentRoute == item.route
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateTopLevel(item.route) },
                            icon = {
                                Icon(
                                    imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                    contentDescription = item.label
                                )
                            },
                            label = { Text(item.label) }
                        )
                    }
                }
            }

            Scaffold(
                modifier = Modifier.weight(1f),
                containerColor = ObsidianBackground,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (showChrome && !useNavRail) {
                        NavigationBar(containerColor = ObsidianSurface) {
                            primaryNavItems.forEach { item ->
                                val selected = currentRoute == item.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTopLevel(item.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = item.label
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = item.label,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    },
                                    modifier = Modifier.testTag("nav_${item.route}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                NavHost(
                    navController = navController,
                    startDestination = NovaRoutes.SPLASH,
                    modifier = Modifier.padding(innerPadding)
                ) {
                    composable(NovaRoutes.SPLASH) {
                        SplashScreen(
                            readyToProceed = preferencesLoaded,
                            onFinished = {
                                val next = when {
                                    !preferences.onboardingCompleted -> NovaRoutes.ONBOARDING
                                    !preferences.permissionsReviewed -> NovaRoutes.PERMISSIONS
                                    else -> NovaRoutes.DASHBOARD
                                }
                                navController.navigate(next) {
                                    popUpTo(NovaRoutes.SPLASH) { inclusive = true }
                                }
                            }
                        )
                    }

                    composable(NovaRoutes.ONBOARDING) {
                        OnboardingScreen(
                            onComplete = {
                                viewModel.completeOnboarding()
                                navController.navigate(NovaRoutes.PERMISSIONS) {
                                    popUpTo(NovaRoutes.ONBOARDING) { inclusive = true }
                                }
                            }
                        )
                    }

                    composable(NovaRoutes.PERMISSIONS) {
                        PermissionSetupScreen(
                            permissions = permissions,
                            onRefreshPermissions = viewModel::refreshDeviceAndPermissions,
                            onOpenExactAlarmSettings = { viewModel.permissionManager.openExactAlarmSettings() },
                            onOpenAccessibilitySettings = { viewModel.permissionManager.openAccessibilitySettings() },
                            onOpenNotificationListenerSettings = { viewModel.permissionManager.openNotificationListenerSettings() },
                            onOpenDndSettings = { viewModel.permissionManager.openDndSettings() },
                            onOpenBatterySettings = { viewModel.permissionManager.openBatterySettings() },
                            onOpenAppInfo = { viewModel.permissionManager.openAppSettings() },
                            defaultDialerIntentProvider = { viewModel.permissionManager.createDefaultDialerRequestIntent() },
                            onContinue = {
                                viewModel.completePermissionsReview()
                                navController.navigate(NovaRoutes.DASHBOARD) {
                                    popUpTo(NovaRoutes.PERMISSIONS) { inclusive = true }
                                }
                            }
                        )
                    }

                    composable(NovaRoutes.DASHBOARD) {
                        DashboardScreen(
                            telemetry = telemetry,
                            voiceState = voiceState,
                            nehaState = nehaRuntimeState,
                            microphoneGranted = permissions.microphoneGranted,
                            activeTaskPlan = activePlan,
                            upcomingReminders = reminders,
                            memoryCount = memories.size,
                            onOpenVoice = { navigateTopLevel(NovaRoutes.VOICE) },
                            onStartStandby = viewModel::startNehaStandby,
                            onStopStandby = viewModel::stopNehaAssistant,
                            onStartOrEndLive = viewModel::startOrEndGeminiLive,
                            onRefreshPermissions = viewModel::refreshDeviceAndPermissions,
                            onOpenChat = { navigateTopLevel(NovaRoutes.CHAT) },
                            onOpenTasks = { navigateTopLevel(NovaRoutes.TASKS) },
                            onOpenReminders = { navigateTopLevel(NovaRoutes.REMINDERS) },
                            onOpenMemory = { navController.navigate(NovaRoutes.MEMORY) },
                            onOpenBrowser = { navController.navigate(NovaRoutes.BROWSER) },
                            onOpenSettings = { navController.navigate(NovaRoutes.SETTINGS) },
                            onQuickCommand = { cmd -> viewModel.submitCommand(cmd, speakReply = false) }
                        )
                    }

                    composable(NovaRoutes.CHAT) {
                        ChatScreen(
                            messages = messages,
                            isOnline = telemetry.isOnline,
                            activeContextApp = activeContextApp,
                            aiBusyStatus = aiBusyStatus,
                            errorBanner = aiErrorBanner,
                            suggestedMemory = pendingSuggestedMemory,
                            onSendMessage = { text -> viewModel.submitCommand(text, speakReply = false) },
                            onAttachScreenshot = { uri, q -> viewModel.analyzeScreenshot(uri, q) },
                            onOpenVoiceMode = { navigateTopLevel(NovaRoutes.VOICE) },
                            onOpenBrowser = { navController.navigate(NovaRoutes.BROWSER) },
                            onApproveSuggestedMemory = viewModel::approveSuggestedMemory,
                            onDismissSuggestedMemory = viewModel::dismissSuggestedMemory,
                            onDismissError = viewModel::clearErrorBanner,
                            onClearChat = viewModel::clearChatHistory
                        )
                    }

                    composable(NovaRoutes.VOICE) {
                        VoiceConversationScreen(
                            voiceState = voiceState,
                            nehaState = nehaRuntimeState,
                            callState = callState,
                            telemetry = telemetry,
                            preferences = preferences,
                            permissions = permissions,
                            activeContextApp = activeContextApp,
                            onStartListening = viewModel::startVoiceConversation,
                            onStopListening = viewModel::stopVoiceListening,
                            onInterruptSpeaking = viewModel::interruptVoiceSpeaking,
                            onStopAll = viewModel::stopAllVoice,
                            onStartStandby = viewModel::startNehaStandby,
                            onPauseOrResumeStandby = viewModel::pauseOrResumeNehaStandby,
                            onStartOrEndLive = viewModel::startOrEndGeminiLive,
                            onStopNehaService = viewModel::stopNehaAssistant,
                            onEmergencyStop = viewModel::emergencyStopNeha,
                            onConfirmPending = viewModel::confirmNehaPendingAction,
                            onCancelPending = viewModel::cancelNehaPendingAction,
                            onToggleAiCall = viewModel::toggleAiCallConversation,
                            onToggleMute = viewModel::toggleMute,
                            onToggleContinuous = viewModel::toggleContinuousConversation,
                            onSelectLanguage = viewModel::setLanguageMode,
                            onRefreshPermissions = viewModel::refreshDeviceAndPermissions,
                            onSwitchToTextChat = { navigateTopLevel(NovaRoutes.CHAT) },
                            onOpenPermissions = { navController.navigate(NovaRoutes.PERMISSIONS) },
                        )
                    }

                    composable(NovaRoutes.TASKS) {
                        TasksAutomationScreen(
                            activePlan = activePlan,
                            taskLogs = taskLogs,
                            installedApps = installedApps,
                            permissions = permissions,
                            screenSnapshot = screenSnapshot,
                            screenAnalysisResult = screenAnalysisResult,
                            aiBusyStatus = aiBusyStatus,
                            onStopTask = viewModel::stopActiveTask,
                            onRetryTask = viewModel::retryActiveTask,
                            onLaunchApp = viewModel::launchInstalledApp,
                            onOpenSettingsTarget = viewModel::openDeviceSettings,
                            onOpenAccessibilitySettings = { viewModel.permissionManager.openAccessibilitySettings() },
                            onSummarizeLiveScreen = viewModel::summarizeAuthorizedLiveScreen,
                            onAnalyzeScreenshotUri = viewModel::analyzeScreenshot,
                            onClearScreenCapture = viewModel::clearScreenCapture,
                            onRefreshApps = viewModel::loadInstalledApps
                        )
                    }

                    composable(NovaRoutes.BROWSER) {
                        AgentBrowserScreen(
                            onOpenVoice = { navigateTopLevel(NovaRoutes.VOICE) },
                            onNavigateBack = { navController.popBackStack() },
                        )
                    }

                    composable(NovaRoutes.REMINDERS) {
                        RemindersNotesScreen(
                            reminders = reminders,
                            notes = notes,
                            onCreateReminder = viewModel::createReminder,
                            onUpdateReminder = viewModel::updateReminder,
                            onToggleReminder = viewModel::toggleReminderCompleted,
                            onDeleteReminder = viewModel::deleteReminder,
                            onTriggerSystemAlarm = viewModel::triggerSystemAlarm,
                            onSaveNote = viewModel::saveNote,
                            onDeleteNote = viewModel::deleteNote
                        )
                    }

                    composable(NovaRoutes.MEMORY) {
                        MemoryScreen(
                            memories = memories,
                            memoryConsentEnabled = preferences.memoryConsentEnabled,
                            onToggleConsent = viewModel::setMemoryConsent,
                            onAddMemory = viewModel::addMemory,
                            onUpdateMemory = viewModel::updateMemory,
                            onDeleteMemory = viewModel::deleteMemory,
                            onClearAllMemories = viewModel::clearAllMemories,
                            onNavigateBack = { navController.popBackStack() }
                        )
                    }

                    composable(NovaRoutes.SETTINGS) {
                        SettingsScreen(
                            preferences = preferences,
                            nehaState = nehaRuntimeState,
                            telemetry = telemetry,
                            permissions = permissions,
                            geminiStatus = geminiStatus,
                            apiKeyPreview = apiKeyPreview,
                            availableGeminiModels = availableGeminiModels,
                            connectorPreviews = connectorPreviews,
                            connectorStatusMap = connectorStatusMap,
                            onSaveConnectorSecret = viewModel::saveConnectorSecret,
                            onClearConnectorSecret = viewModel::clearConnectorSecret,
                            onTestConnector = viewModel::testConnector,
                            availableVoices = availableVoices,
                            onSaveApiKey = viewModel::saveAndTestGeminiApiKey,
                            onClearApiKey = viewModel::clearGeminiApiKey,
                            onTestGeminiConnection = viewModel::testGeminiConnection,
                            onFetchGeminiModels = viewModel::fetchAvailableGeminiModels,
                            onCustomRestModelChange = viewModel::setCustomRestModel,
                            onSelectLanguage = viewModel::setLanguageMode,
                            onSelectAiModel = viewModel::setAiModelTier,
                            onSelectLiveModel = viewModel::setLiveModelName,
                            onSelectLiveVoice = viewModel::setLiveVoiceName,
                            onWakeSensitivityChange = viewModel::setWakeSensitivity,
                            onAutoSleepChange = viewModel::setAutoSleepSeconds,
                            onToggleSpeakGreeting = viewModel::setSpeakWakeGreeting,
                            onToggleOpenAppOnWake = viewModel::setOpenAppOnBackgroundWake,
                            onToggleAutoAnswerAiCall = viewModel::setAutoAnswerAiCallEnabled,
                            onAutoAnswerDelayChange = viewModel::setAutoAnswerDelaySeconds,
                            onAutoAnswerScopeChange = viewModel::setAutoAnswerCallerScope,
                            onAiCallOwnerNameChange = viewModel::setAiCallOwnerName,
                            onAiCallPersonaNoteChange = viewModel::setAiCallPersonaNote,
                            onAiCallAudioUsageChange = viewModel::setAiCallAudioUsage,
                            onAiCallVoiceGainChange = viewModel::setAiCallVoiceGain,
                            onOpenOverlaySettings = { viewModel.permissionManager.openOverlaySettings() },
                            onSpeechRateChange = viewModel::setSpeechRate,
                            onSelectVoice = viewModel::setPreferredVoice,
                            onToggleContinuous = viewModel::toggleContinuousConversation,
                            onToggleMute = viewModel::toggleMute,
                            onOpenPermissionsScreen = { navController.navigate(NovaRoutes.PERMISSIONS) },
                            onOpenBatterySettings = { viewModel.permissionManager.openBatterySettings() },
                            onOpenAppSettings = { viewModel.permissionManager.openAppSettings() },
                            onClearChat = viewModel::clearChatHistory,
                            onNavigateBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }

    pendingSensitive?.let { req ->
        SensitiveActionConfirmationDialog(
            request = req,
            onConfirm = viewModel::confirmSensitiveAction,
            onCancel = viewModel::cancelSensitiveAction
        )
    }

    if (currentRoute != NovaRoutes.VOICE) {
        nehaRuntimeState.pendingConfirmation?.let { pending ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = viewModel::cancelNehaPendingAction,
                title = { Text(pending.title) },
                text = { Text(pending.description) },
                confirmButton = {
                    androidx.compose.material3.Button(onClick = viewModel::confirmNehaPendingAction) {
                        Text("Confirm")
                    }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = viewModel::cancelNehaPendingAction) {
                        Text("Cancel")
                    }
                },
            )
        }
    }
}
