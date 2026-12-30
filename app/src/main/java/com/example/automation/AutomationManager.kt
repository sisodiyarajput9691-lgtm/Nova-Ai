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
    private val context: android.content.Context,
    private val deviceControlManager: DeviceControlManager,
    private val volumeControlManager: com.example.device.VolumeControlManager,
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
                deviceControlManager.setSystemAlarm(h, m, action.target.ifBlank { "Alexa Alarm" })
            }

            NovaActionType.CALL_CONTACT -> {
                val matches = com.example.telecom.ContactsHelper.searchContacts(context, action.target)
                when {
                    matches.isEmpty() -> ExecutionResult(
                        status = ActionVerificationStatus.FAILED,
                        message = "Could not find contact/number matching \"${action.target}\". Check Contacts permission."
                    )
                    matches.size > 1 -> ExecutionResult(
                        status = ActionVerificationStatus.ATTEMPTED,
                        message = "Multiple matches found for \"${action.target}\": ${matches.joinToString { "${it.displayName} (${it.phoneNumber})" }}. Please specify which one."
                    )
                    else -> com.example.telecom.CallController.placeCallNumber(context, matches.first().phoneNumber, matches.first().displayName)
                }
            }

            NovaActionType.ANSWER_CALL -> com.example.telecom.CallController.answerCall(context)
            NovaActionType.REJECT_CALL -> com.example.telecom.CallController.rejectOrEndCall(context, preferReject = true)
            NovaActionType.END_CALL -> com.example.telecom.CallController.rejectOrEndCall(context, preferReject = false)
            NovaActionType.CALL_SPEAKER -> com.example.telecom.CallController.setSpeaker(context, !action.query.equals("off", ignoreCase = true))
            NovaActionType.CALL_MUTE -> com.example.telecom.CallController.setMuted(context, !action.query.equals("off", ignoreCase = true))
            NovaActionType.CALL_HOLD -> com.example.telecom.CallController.toggleHold()

            NovaActionType.SET_VOLUME -> {
                val stream = volumeControlManager.parseStream(action.target)
                volumeControlManager.setVolumePercent(stream, action.hour.coerceIn(0, 100))
            }

            NovaActionType.VOLUME_UP -> volumeControlManager.adjustVolume(volumeControlManager.parseStream(action.target), increase = true)
            NovaActionType.VOLUME_DOWN -> volumeControlManager.adjustVolume(volumeControlManager.parseStream(action.target), increase = false)
            NovaActionType.SET_RINGER_MODE -> volumeControlManager.setRingerMode(action.target)
            NovaActionType.TOGGLE_FLASHLIGHT -> volumeControlManager.setFlashlight(!action.query.equals("off", ignoreCase = true))

            NovaActionType.READ_NOTIFICATIONS -> {
                val text = com.example.notifications.NehaNotificationListenerService.formatSummary()
                ExecutionResult(
                    status = ActionVerificationStatus.COMPLETED,
                    message = "Loaded accessible notifications.",
                    extractedData = text
                )
            }

            NovaActionType.SCROLL_SCREEN -> {
                val a11y = NovaAccessibilityService.instance
                    ?: return ExecutionResult(ActionVerificationStatus.AWAITING_PERMISSION, "Enable Alexa Phone Control Accessibility first.", permissionAction = "ACCESSIBILITY")
                val ok = a11y.scroll(action.target.ifBlank { "down" })
                ExecutionResult(if (ok) ActionVerificationStatus.COMPLETED else ActionVerificationStatus.FAILED, if (ok) "Scrolled ${action.target}." else "Scroll failed.")
            }

            NovaActionType.TAP_ELEMENT -> {
                val a11y = NovaAccessibilityService.instance
                    ?: return ExecutionResult(ActionVerificationStatus.AWAITING_PERMISSION, "Enable Alexa Phone Control Accessibility first.", permissionAction = "ACCESSIBILITY")
                val ok = a11y.clickElementByText(action.target)
                ExecutionResult(if (ok) ActionVerificationStatus.COMPLETED else ActionVerificationStatus.FAILED, if (ok) "Tapped ${action.target}." else "Element not found.")
            }

            NovaActionType.TYPE_TEXT -> {
                val a11y = NovaAccessibilityService.instance
                    ?: return ExecutionResult(ActionVerificationStatus.AWAITING_PERMISSION, "Enable Alexa Phone Control Accessibility first.", permissionAction = "ACCESSIBILITY")
                val ok = a11y.typeText(action.query, action.target.ifBlank { null })
                ExecutionResult(if (ok) ActionVerificationStatus.COMPLETED else ActionVerificationStatus.FAILED, if (ok) "Entered text." else "No editable field found.")
            }

            NovaActionType.NAV_BACK -> {
                val a11y = NovaAccessibilityService.instance
                    ?: return ExecutionResult(ActionVerificationStatus.AWAITING_PERMISSION, "Enable Alexa Phone Control Accessibility first.", permissionAction = "ACCESSIBILITY")
                val ok = a11y.performGlobal("back")
                ExecutionResult(if (ok) ActionVerificationStatus.COMPLETED else ActionVerificationStatus.FAILED, if (ok) "Navigated back." else "Back failed.")
            }

            NovaActionType.NAV_HOME -> {
                val a11y = NovaAccessibilityService.instance
                    ?: return ExecutionResult(ActionVerificationStatus.AWAITING_PERMISSION, "Enable Alexa Phone Control Accessibility first.", permissionAction = "ACCESSIBILITY")
                val ok = a11y.performGlobal("home")
                ExecutionResult(if (ok) ActionVerificationStatus.COMPLETED else ActionVerificationStatus.FAILED, if (ok) "Navigated home." else "Home failed.")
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
                        message = "Alexa Phone Control Accessibility Service is currently OFF. Enable it in Settings for live screen reading, or attach a screenshot via Photo Picker.",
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
