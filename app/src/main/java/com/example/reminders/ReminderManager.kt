package com.example.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.ai.ExecutionResult
import com.example.data.local.ActionVerificationStatus
import com.example.data.local.NoteDao
import com.example.data.local.NoteEntity
import com.example.data.local.RecurrenceType
import com.example.data.local.ReminderDao
import com.example.data.local.ReminderEntity
import kotlinx.coroutines.flow.Flow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ReminderManager(
    private val context: Context,
    private val reminderDao: ReminderDao,
    private val noteDao: NoteDao
) {
    val remindersFlow: Flow<List<ReminderEntity>> = reminderDao.observeAll()
    val notesFlow: Flow<List<NoteEntity>> = noteDao.observeAll()

    suspend fun createReminder(
        title: String,
        notes: String = "",
        triggerAtMillis: Long,
        recurrence: RecurrenceType = RecurrenceType.ONCE
    ): ExecutionResult {
        val safeTime = if (triggerAtMillis > System.currentTimeMillis()) {
            triggerAtMillis
        } else {
            System.currentTimeMillis() + 60_000L
        }
        val entity = ReminderEntity(
            title = title.trim(),
            notes = notes.trim(),
            triggerAtMillis = safeTime,
            recurrence = recurrence.name,
            isEnabled = true,
            isCompleted = false
        )
        val id = reminderDao.insert(entity)
        val saved = entity.copy(id = id)
        val scheduledExact = scheduleSystemReminder(saved)
        val formattedTime = formatTime(safeTime)
        val isRecurring = recurrence != RecurrenceType.ONCE
        return if (scheduledExact && !isRecurring) {
            ExecutionResult(
                status = ActionVerificationStatus.COMPLETED,
                message = "Verified: Reminder \"${saved.title}\" saved & scheduled for $formattedTime (${recurrence.label})."
            )
        } else if (isRecurring) {
            ExecutionResult(
                status = ActionVerificationStatus.COMPLETED,
                message = "Saved recurring reminder \"${saved.title}\" for $formattedTime (${recurrence.label}, approximate Android window)."
            )
        } else {
            ExecutionResult(
                status = ActionVerificationStatus.COMPLETED,
                message = "Saved reminder \"${saved.title}\" for $formattedTime (inexact delivery; enable Exact Alarms in Permissions for minute-accurate triggers)."
            )
        }
    }

    suspend fun rescheduleActiveReminders(): Int {
        val now = System.currentTimeMillis()
        var count = 0
        val all = runCatching {
            reminderDao.getAllOnce()
        }.getOrDefault(emptyList())
        for (reminder in all) {
            if (!reminder.isEnabled || reminder.isCompleted) continue
            if (reminder.triggerAtMillis <= now && reminder.recurrence == RecurrenceType.ONCE.name) continue
            scheduleSystemReminder(reminder)
            count++
        }
        return count
    }

    suspend fun updateReminder(reminder: ReminderEntity) {
        reminderDao.update(reminder)
        if (reminder.isEnabled && !reminder.isCompleted) {
            scheduleSystemReminder(reminder)
        } else {
            cancelSystemReminder(reminder.id)
        }
    }

    suspend fun toggleCompleted(reminder: ReminderEntity) {
        val updated = reminder.copy(
            isCompleted = !reminder.isCompleted,
            isEnabled = reminder.isCompleted
        )
        updateReminder(updated)
    }

    suspend fun deleteReminder(id: Long) {
        cancelSystemReminder(id)
        reminderDao.deleteById(id)
    }

    suspend fun saveNote(title: String, body: String): Long {
        return noteDao.insert(
            NoteEntity(
                title = title.trim().ifBlank { "Quick Note" },
                body = body.trim(),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun updateNote(note: NoteEntity) {
        noteDao.update(note.copy(updatedAt = System.currentTimeMillis()))
    }

    suspend fun deleteNote(id: Long) {
        noteDao.deleteById(id)
    }

    private fun scheduleSystemReminder(reminder: ReminderEntity): Boolean {
        ReminderReceiver.ensureChannel(context)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        val pendingIntent = buildPendingIntent(reminder)

        return runCatching {
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
            if (reminder.recurrence == RecurrenceType.ONCE.name) {
                if (canExact) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        reminder.triggerAtMillis,
                        pendingIntent
                    )
                    true
                } else {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        reminder.triggerAtMillis,
                        pendingIntent
                    )
                    false
                }
            } else {
                val interval = if (reminder.recurrence == RecurrenceType.DAILY.name) {
                    AlarmManager.INTERVAL_DAY
                } else {
                    AlarmManager.INTERVAL_DAY * 7L
                }
                alarmManager.setInexactRepeating(
                    AlarmManager.RTC_WAKEUP,
                    reminder.triggerAtMillis,
                    interval,
                    pendingIntent
                )
                canExact
            }
        }.getOrDefault(false)
    }

    private fun cancelSystemReminder(id: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, ReminderReceiver::class.java)
        val pending = PendingIntent.getBroadcast(
            context,
            id.toInt(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pending != null) {
            alarmManager.cancel(pending)
        }
    }

    private fun buildPendingIntent(reminder: ReminderEntity): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra(ReminderReceiver.EXTRA_REMINDER_ID, reminder.id)
            putExtra(ReminderReceiver.EXTRA_REMINDER_TITLE, reminder.title)
            putExtra(ReminderReceiver.EXTRA_REMINDER_NOTES, reminder.notes)
        }
        return PendingIntent.getBroadcast(
            context,
            reminder.id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        fun formatTime(millis: Long): String {
            val sdf = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())
            return sdf.format(Date(millis))
        }
    }
}
