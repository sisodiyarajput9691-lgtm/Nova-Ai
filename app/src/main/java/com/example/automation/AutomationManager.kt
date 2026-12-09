package com.example.automation

import com.example.ai.ExecutionResult
import com.example.ai.NovaActionType
import com.example.ai.PlannedAction
import com.example.data.local.ActionVerificationStatus
import com.example.data.local.AiModelTier
import com.example.data.local.LanguageMode
import com.example.data.local.MemoryCategory
import com.example.data.local.TaskLogDao
import com.example.data.local.TaskLogEntity
import com.example.device.DeviceControlManager
import com.example.device.PermissionManager
import com.example.memory.MemoryManager
import com.example.reminders.ReminderManager
import kotlinx.coroutines.flow.first
import java.util.Locale

class AutomationManager(
    private val deviceControlManager: DeviceControlManager,
    private val permissionManager: PermissionManager,
    private val screenUnderstandingManager: ScreenUnderstandingManager,
    private val reminderManager: ReminderManager,
    private val memoryManager: MemoryManager,
    private val taskLogDao: TaskLogDao
) {

    suspend fun executeAction(
        action: PlannedAction,
        languageMode: LanguageMode,
        modelTier: AiModelTier,
        isOnline: Boolean,
        userConfirmedSensitive: Boolean
    ): ExecutionResult {
        if (action.isSensitive && !userConfirmedSensitive) {
            return ExecutionResult(
                status = ActionVerificationStatus.REQUIRES_CONFIRMATION,
                message = action.sensitivityReason.ifBlank {
                    "This sensitive operation requires your explicit confirmation before running."
                }
            )
        }

        val result = when (action.type) {
            NovaActionType.NONE -> ExecutionResult(
                status = ActionVerificationStatus.COMPLETED,
                message = "Conversational reply completed."
            )

            NovaActionType.OPEN_APP -> {
                deviceControlManager.launchAppByName(action.target)
            }

            NovaActionType.OPEN_SETTINGS -> {
                deviceControlManager.openSettingsPage(action.target.ifBlank { "Main" })
            }

            NovaActionType.YOUTUBE_SEARCH -> {
                deviceControlManager.openYouTubeSearch(action.query.ifBlank { action.target })
            }

            NovaActionType.WEB_SEARCH -> {
                deviceControlManager.openWebSearch(action.query.ifBlank { action.target })
            }

            NovaActionType.OPEN_URL -> {
                deviceControlManager.openUrl(action.target.ifBlank { action.query })
            }

            NovaActionType.CREATE_REMINDER -> {
                val title = action.target.ifBlank { action.title }
                val trigger = if (action.timeMillis > 0L) action.timeMillis else System.currentTimeMillis() + 3_600_000L
                reminderManager.createReminder(
                    title = title,
                    notes = action.query,
                    triggerAtMillis = trigger,
                    recurrence = action.recurrence
                )
            }

            NovaActionType.SET_ALARM -> {
                val h = if (action.hour in 0..23) action.hour else 7
                val m = if (action.minute in 0..59) action.minute else 0
                deviceControlManager.setSystemAlarm(h, m, action.target.ifBlank { "Nova AI Alarm" })
            }

            NovaActionType.SAVE_NOTE -> {
                val title = action.target.ifBlank { "Quick Note" }
                val body = action.query.ifBlank { action.target }
                reminderManager.saveNote(title, body)
                ExecutionResult(
                    status = ActionVerificationStatus.COMPLETED,
                    message = "Verified: Saved note \"$title\" locally."
                )
            }

            NovaActionType.DEVICE_INFO -> {
                val t = deviceControlManager.getDeviceTelemetry()
                val chargeLabel = if (t.isCharging) "Charging" else "Not charging"
                val summary = String.format(
                    Locale.US,
                    "%s %s • %s • Battery %d%% (%s) • Storage %.1f/%.1f GB free • %s",
                    t.manufacturer,
                    t.deviceModel,
                    t.androidVersion,
                    t.batteryPercent,
                    chargeLabel,
                    t.availableStorageGb,
                    t.totalStorageGb,
                    t.networkStatus
                )
                ExecutionResult(
                    status = ActionVerificationStatus.COMPLETED,
                    message = "Verified live telemetry read.",
                    extractedData = summary
                )
            }

            NovaActionType.READ_SCREEN -> {
                val perms = permissionManager.getSnapshot()
                if (!perms.accessibilityEnabled) {
                    ExecutionResult(
                        status = ActionVerificationStatus.AWAITING_PERMISSION,
                        message = "Nova Accessibility Service is currently OFF. Enable it in Settings for live screen reading, or attach a screenshot via Photo Picker.",
                        permissionAction = "ACCESSIBILITY"
                    )
                } else {
                    val res = screenUnderstandingManager.summarizeCurrentAuthorizedScreen(
                        userQuestion = action.query.ifBlank { action.title },
                        languageMode = languageMode,
                        modelTier = modelTier,
                        isOnline = isOnline
                    )
                    res.fold(
                        onSuccess = { summary ->
                            ExecutionResult(
                                status = ActionVerificationStatus.COMPLETED,
                                message = "Verified: Read authorized visible screen text.",
                                extractedData = summary
                            )
                        },
                        onFailure = { err ->
                            ExecutionResult(
                                status = ActionVerificationStatus.FAILED,
                                message = err.localizedMessage ?: "No external screen text available yet."
                            )
                        }
                    )
                }
            }

            NovaActionType.LIST_REMINDERS -> {
                val list = reminderManager.remindersFlow.first().filter { !it.isCompleted }
                val text = if (list.isEmpty()) {
                    "You have no active reminders right now."
                } else {
                    list.take(6).joinToString("\n") { r ->
                        "• ${r.title} — ${ReminderManager.formatTime(r.triggerAtMillis)}"
                    }
                }
                ExecutionResult(
                    status = ActionVerificationStatus.COMPLETED,
                    message = "Verified: Loaded ${list.size} active reminder(s).",
                    extractedData = text
                )
            }

            NovaActionType.SAVE_MEMORY -> {
                memoryManager.saveMemory(
                    category = MemoryCategory.PREFERENCE,
                    title = action.target.ifBlank { "Saved Preference" },
                    content = action.query.ifBlank { action.target }
                )
                ExecutionResult(
                    status = ActionVerificationStatus.COMPLETED,
                    message = "Verified: Saved to your personal memory."
                )
            }

            NovaActionType.SEND_MESSAGE -> {
                deviceControlManager.openDraftMessage(
                    recipient = action.target.ifBlank { "Contact" },
                    body = action.query
                )
            }

            NovaActionType.CLEAR_MEMORY -> {
                memoryManager.clearAllMemories()
                ExecutionResult(
                    status = ActionVerificationStatus.COMPLETED,
                    message = "Verified: Cleared all user-controlled personal memory."
                )
            }

            NovaActionType.DELETE_DATA -> {
                ExecutionResult(
                    status = ActionVerificationStatus.UNSUPPORTED,
                    message = "To protect your data, delete specific reminders, notes, or memories directly from their screens."
                )
            }

            NovaActionType.UNSUPPORTED_SYSTEM_CHANGE -> {
                ExecutionResult(
                    status = ActionVerificationStatus.UNSUPPORTED,
                    message = "Android security restricts third-party apps from changing protected system settings, payments, or bypassing lock screens."
                )
            }
        }

        taskLogDao.insert(
            TaskLogEntity(
                command = action.title,
                stepsSummary = action.type.name,
                status = result.status.name,
                detail = result.message
            )
        )

        return result
    }
}
