package com.example.ai

import com.example.data.local.ActionVerificationStatus
import com.example.data.local.MemoryCategory
import com.example.data.local.RecurrenceType

enum class NovaActionType {
    NONE,
    OPEN_APP,
    OPEN_SETTINGS,
    WEB_SEARCH,
    YOUTUBE_SEARCH,
    OPEN_URL,
    CREATE_REMINDER,
    SET_ALARM,
    SAVE_NOTE,
    DEVICE_INFO,
    READ_SCREEN,
    SAVE_MEMORY,
    LIST_REMINDERS,
    SEND_MESSAGE,
    DELETE_DATA,
    CLEAR_MEMORY,
    CALL_CONTACT,
    ANSWER_CALL,
    REJECT_CALL,
    END_CALL,
    CALL_SPEAKER,
    CALL_MUTE,
    CALL_HOLD,
    SET_VOLUME,
    VOLUME_UP,
    VOLUME_DOWN,
    SET_RINGER_MODE,
    TOGGLE_FLASHLIGHT,
    READ_NOTIFICATIONS,
    SCROLL_SCREEN,
    TAP_ELEMENT,
    TYPE_TEXT,
    NAV_BACK,
    NAV_HOME,
    UNSUPPORTED_SYSTEM_CHANGE
}

data class PlannedAction(
    val id: String,
    val type: NovaActionType,
    val title: String,
    val target: String = "",
    val query: String = "",
    val timeMillis: Long = 0L,
    val hour: Int = -1,
    val minute: Int = -1,
    val recurrence: RecurrenceType = RecurrenceType.ONCE,
    val isSensitive: Boolean = false,
    val sensitivityReason: String = ""
)

enum class StepExecutionState {
    PENDING,
    RUNNING,
    COMPLETED,
    ATTEMPTED,
    AWAITING_PERMISSION,
    REQUIRES_CONFIRMATION,
    UNSUPPORTED,
    FAILED,
    CANCELLED
}

data class TaskStep(
    val action: PlannedAction,
    val state: StepExecutionState = StepExecutionState.PENDING,
    val detail: String = ""
)

data class TaskPlan(
    val id: String,
    val userCommand: String,
    val detectedLanguage: DetectedLanguage,
    val steps: List<TaskStep>,
    val activeContextApp: String? = null,
    val isCancelled: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

data class SuggestedMemory(
    val category: MemoryCategory,
    val title: String,
    val content: String
)

data class NovaBrainResponse(
    val replyText: String,
    val detectedLanguage: DetectedLanguage,
    val actions: List<PlannedAction> = emptyList(),
    val suggestedMemory: SuggestedMemory? = null,
    val contextApp: String? = null,
    val usedOfflineFallback: Boolean = false,
    val modelUsed: String = ""
)

data class ExecutionResult(
    val status: ActionVerificationStatus,
    val message: String,
    val extractedData: String? = null,
    val permissionAction: String? = null
)

data class SensitiveActionRequest(
    val planId: String,
    val stepIndex: Int,
    val action: PlannedAction,
    val summary: String
)
