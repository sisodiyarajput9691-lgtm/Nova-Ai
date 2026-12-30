package com.example.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.NoteAlt
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.example.data.local.NoteEntity
import com.example.data.local.RecurrenceType
import com.example.data.local.ReminderEntity
import com.example.reminders.ReminderManager
import com.example.ui.components.NovaEmptyState
import com.example.ui.components.NovaSurfaceCard
import com.example.ui.theme.AlertCoral
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurfaceContainer
import com.example.ui.theme.PrecisionEmerald
import java.util.Calendar

@Composable
fun RemindersNotesScreen(
    reminders: List<ReminderEntity>,
    notes: List<NoteEntity>,
    onCreateReminder: (String, String, Long, RecurrenceType) -> Unit,
    onUpdateReminder: (ReminderEntity) -> Unit,
    onToggleReminder: (ReminderEntity) -> Unit,
    onDeleteReminder: (Long) -> Unit,
    onTriggerSystemAlarm: (Int, Int, String) -> Unit,
    onSaveNote: (String, String) -> Unit,
    onDeleteNote: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var editingReminder by remember { mutableStateOf<ReminderEntity?>(null) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = ObsidianBackground,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateDialog = true },
                containerColor = ElectricCyan,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("add_reminder_or_note_fab")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Reminder or Note")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Reminders & Daily Notes",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Works 100% offline with local AlarmManager alerts",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = { onTriggerSystemAlarm(7, 0, "Alexa Morning Alarm") },
                    modifier = Modifier.testTag("quick_alarm_intent_button")
                ) {
                    Icon(Icons.Default.Alarm, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Alarm")
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    label = { Text("Reminders (${reminders.size})") },
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    label = { Text("Daily Notes (${notes.size})") },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (selectedTab == 0) {
                if (reminders.isEmpty()) {
                    NovaEmptyState(
                        icon = Icons.Default.NotificationsActive,
                        title = "No reminders scheduled",
                        subtitle = "Tap + or say \"Neha, kal subah 8 baje yaad dilana ki kaam par jana hai\""
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 84.dp)
                    ) {
                        items(reminders, key = { it.id }) { reminder ->
                            NovaSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(onClick = { onToggleReminder(reminder) }) {
                                        Icon(
                                            imageVector = if (reminder.isCompleted) {
                                                Icons.Default.CheckCircle
                                            } else {
                                                Icons.Default.RadioButtonUnchecked
                                            },
                                            contentDescription = "Toggle completion",
                                            tint = if (reminder.isCompleted) PrecisionEmerald else ElectricCyan
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = reminder.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            textDecoration = if (reminder.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "${ReminderManager.formatTime(reminder.triggerAtMillis)} • ${reminder.recurrence}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = ElectricCyan
                                        )
                                        if (reminder.notes.isNotBlank()) {
                                            Text(
                                                text = reminder.notes,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    IconButton(onClick = { editingReminder = reminder }) {
                                        Icon(
                                            imageVector = Icons.Default.Edit,
                                            contentDescription = "Edit reminder",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = { onDeleteReminder(reminder.id) }) {
                                        Icon(
                                            imageVector = Icons.Default.DeleteOutline,
                                            contentDescription = "Delete reminder",
                                            tint = AlertCoral
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                if (notes.isEmpty()) {
                    NovaEmptyState(
                        icon = Icons.Default.NoteAlt,
                        title = "No daily notes saved",
                        subtitle = "Tap + to jot down personal notes or tell Alexa \"Note likho...\""
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 84.dp)
                    ) {
                        items(notes, key = { it.id }) { note ->
                            NovaSurfaceCard(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = note.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = ElectricCyan,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = { onDeleteNote(note.id) }) {
                                        Icon(
                                            imageVector = Icons.Default.DeleteOutline,
                                            contentDescription = "Delete note",
                                            tint = AlertCoral
                                        )
                                    }
                                }
                                Text(
                                    text = note.body,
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

    if (showCreateDialog && selectedTab == 0) {
        ReminderEditorDialog(
            initial = null,
            onDismiss = { showCreateDialog = false },
            onSave = { title, notesText, triggerMillis, recurrence ->
                onCreateReminder(title, notesText, triggerMillis, recurrence)
                showCreateDialog = false
            }
        )
    }

    editingReminder?.let { existing ->
        ReminderEditorDialog(
            initial = existing,
            onDismiss = { editingReminder = null },
            onSave = { title, notesText, triggerMillis, recurrence ->
                onUpdateReminder(
                    existing.copy(
                        title = title,
                        notes = notesText,
                        triggerAtMillis = triggerMillis,
                        recurrence = recurrence.name
                    )
                )
                editingReminder = null
            }
        )
    }

    if (showCreateDialog && selectedTab == 1) {
        var noteTitle by remember { mutableStateOf("") }
        var noteBody by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = ObsidianSurfaceContainer,
            title = { Text("New Daily Note") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = noteTitle,
                        onValueChange = { noteTitle = it },
                        label = { Text("Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = noteBody,
                        onValueChange = { noteBody = it },
                        label = { Text("Note Details") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (noteBody.isNotBlank() || noteTitle.isNotBlank()) {
                            onSaveNote(noteTitle.ifBlank { "Quick Note" }, noteBody.ifBlank { noteTitle })
                            showCreateDialog = false
                        }
                    },
                    modifier = Modifier.testTag("save_note_dialog_button")
                ) {
                    Text("Save Note")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showCreateDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ReminderEditorDialog(
    initial: ReminderEntity?,
    onDismiss: () -> Unit,
    onSave: (String, String, Long, RecurrenceType) -> Unit
) {
    var title by remember { mutableStateOf(initial?.title ?: "") }
    var notes by remember { mutableStateOf(initial?.notes ?: "") }
    var hoursFromNow by remember { mutableIntStateOf(1) }
    var recurrence by remember {
        mutableStateOf(
            runCatching { RecurrenceType.valueOf(initial?.recurrence ?: RecurrenceType.ONCE.name) }
                .getOrDefault(RecurrenceType.ONCE)
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurfaceContainer,
        title = { Text(if (initial == null) "Create Reminder" else "Edit Reminder") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("What should Alexa remind you?") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reminder_title_input")
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Optional details") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Schedule offset", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1 to "+1 hr", 3 to "+3 hr", 12 to "Tomorrow").forEach { (hrs, label) ->
                        FilterChip(
                            selected = hoursFromNow == hrs,
                            onClick = { hoursFromNow = hrs },
                            label = { Text(label) }
                        )
                    }
                }
                Text("Repeat", style = MaterialTheme.typography.labelSmall, color = ElectricCyan)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RecurrenceType.entries.forEach { rec ->
                        FilterChip(
                            selected = recurrence == rec,
                            onClick = { recurrence = rec },
                            label = { Text(rec.label) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isNotBlank()) {
                        val cal = Calendar.getInstance()
                        cal.add(Calendar.HOUR_OF_DAY, hoursFromNow)
                        onSave(title.trim(), notes.trim(), cal.timeInMillis, recurrence)
                    }
                },
                modifier = Modifier.testTag("save_reminder_dialog_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
