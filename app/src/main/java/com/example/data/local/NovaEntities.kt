package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class LanguageMode(val label: String) {
    AUTO("Auto (Hindi / English / Hinglish)"),
    HINDI("Hindi (हिंदी)"),
    ENGLISH("English"),
    HINGLISH("Hinglish")
}

enum class AiModelTier(val modelId: String, val label: String) {
    FLAGSHIP("gemini-4-hydrogen", "Gemini 4 Hydrogen (Balanced)"),
    FAST("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite (Ultra Fast)")
}

enum class MemoryCategory(val label: String) {
    PREFERENCE("Preferences"),
    LANGUAGE("Language & Voice"),
    FREQUENT_APP("Frequent Apps"),
    INSTRUCTION("Saved Instructions"),
    PERSONAL("Personal Info"),
    CONTEXT("Conversation Context")
}

enum class RecurrenceType(val label: String) {
    ONCE("One-time"),
    DAILY("Daily"),
    WEEKLY("Weekly")
}

enum class ActionVerificationStatus(val label: String) {
    COMPLETED("Verified Completed"),
    ATTEMPTED("Attempted"),
    AWAITING_PERMISSION("Awaiting Permission"),
    REQUIRES_CONFIRMATION("Needs Confirmation"),
    UNSUPPORTED("Unsupported"),
    FAILED("Failed")
}

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val role: String, // "user" or "assistant" or "system"
    val content: String,
    val detectedLanguage: String = "AUTO",
    val actionSummary: String? = null,
    val verificationStatus: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "memories")
data class MemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String,
    val title: String,
    val content: String,
    val userApproved: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "reminders")
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val notes: String = "",
    val triggerAtMillis: Long,
    val recurrence: String = RecurrenceType.ONCE.name,
    val isEnabled: Boolean = true,
    val isCompleted: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val body: String,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "task_logs")
data class TaskLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val command: String,
    val stepsSummary: String,
    val status: String,
    val detail: String,
    val timestamp: Long = System.currentTimeMillis()
)
