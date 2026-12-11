package com.duoplay.app.presentation.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.duoplay.app.domain.model.ChecklistItem
import com.duoplay.app.domain.model.Note
import com.duoplay.app.presentation.viewmodel.NotesViewModel
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesScreen(viewModel: NotesViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsState()
    var editing by remember { mutableStateOf<Note?>(null) }
    var creating by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Notes") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { creating = true }) {
                Icon(Icons.Filled.Add, contentDescription = "Add note")
            }
        },
    ) { padding ->
        if (state.notes.isEmpty() && !state.loading) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(text = "No notes yet", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "Shared notes for the two of you. Tap + to write the first one.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.notes.sortedWith(compareByDescending<Note> { it.isPinned }.thenByDescending { it.updatedAtEpochMs })) { note ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = note.title.ifBlank { "Untitled note" },
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = { viewModel.togglePin(note.id) }) {
                                    Icon(
                                        Icons.Filled.PushPin,
                                        contentDescription = if (note.isPinned) "Unpin" else "Pin",
                                        tint = if (note.isPinned) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = { viewModel.deleteNote(note.id) }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Delete note")
                                }
                            }
                            if (note.isChecklist) {
                                note.checklistItems.forEachIndexed { index, item ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(
                                            checked = item.done,
                                            onCheckedChange = { viewModel.toggleChecklistItem(note, index) },
                                        )
                                        Text(text = item.text, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            } else if (note.body.isNotBlank()) {
                                Text(text = note.body, style = MaterialTheme.typography.bodyMedium)
                            }
                            note.reminderEpochMs?.let { reminder ->
                                Spacer(modifier = Modifier.height(4.dp))
                                val date = LocalDateTime.ofInstant(
                                    java.time.Instant.ofEpochMilli(reminder),
                                    ZoneId.systemDefault(),
                                )
                                Text(
                                    text = "Reminder: ${date.toLocalDate()} ${date.toLocalTime().withSecond(0).withNano(0)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            TextButton(onClick = { editing = note }) {
                                Text("Edit")
                            }
                        }
                    }
                }
            }
        }
    }

    if (creating || editing != null) {
        NoteEditorDialog(
            note = editing,
            onDismiss = { creating = false; editing = null },
            onSave = { title, body, isChecklist, items, reminderDate ->
                val reminderMs = reminderDate?.let { dateText ->
                    runCatching {
                        LocalDate.parse(dateText).atTime(20, 0)
                            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    }.getOrNull()
                }
                viewModel.saveNote(editing, title, body, isChecklist, items, reminderMs)
                creating = false
                editing = null
            },
        )
    }
}

@Composable
private fun NoteEditorDialog(
    note: Note?,
    onDismiss: () -> Unit,
    onSave: (String, String, Boolean, List<ChecklistItem>, String?) -> Unit,
) {
    var title by remember { mutableStateOf(note?.title.orEmpty()) }
    var body by remember { mutableStateOf(note?.body.orEmpty()) }
    var isChecklist by remember { mutableStateOf(note?.isChecklist ?: false) }
    var items by remember { mutableStateOf(note?.checklistItems ?: emptyList()) }
    var newItem by remember { mutableStateOf("") }
    var reminderDate by remember { mutableStateOf("") }
    var useReminder by remember { mutableStateOf(note?.reminderEpochMs != null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (note == null) "New note" else "Edit note") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (isChecklist) {
                    items.forEachIndexed { index, item ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = item.done,
                                onCheckedChange = {
                                    items = items.toMutableList().also { list ->
                                        list[index] = item.copy(done = !item.done)
                                    }
                                },
                            )
                            Text(text = item.text)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newItem,
                            onValueChange = { newItem = it },
                            label = { Text("Checklist item") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                if (newItem.isNotBlank()) {
                                    items = items + ChecklistItem(newItem.trim(), false)
                                    newItem = ""
                                }
                            },
                        ) { Text("Add") }
                    }
                } else {
                    OutlinedTextField(
                        value = body,
                        onValueChange = { body = it },
                        label = { Text("Note") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Checklist", modifier = Modifier.weight(1f))
                    Switch(checked = isChecklist, onCheckedChange = { isChecklist = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Reminder at 8pm", modifier = Modifier.weight(1f))
                    Switch(checked = useReminder, onCheckedChange = { useReminder = it })
                }
                if (useReminder) {
                    OutlinedTextField(
                        value = reminderDate,
                        onValueChange = { reminderDate = it },
                        label = { Text("Reminder date (yyyy-MM-dd)") },
                        placeholder = { Text(LocalDate.now().plusDays(1).toString()) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        title,
                        body,
                        isChecklist,
                        items,
                        if (useReminder) reminderDate.ifBlank { LocalDate.now().plusDays(1).toString() } else null,
                    )
                },
                enabled = title.isNotBlank() || body.isNotBlank() || items.isNotEmpty(),
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
