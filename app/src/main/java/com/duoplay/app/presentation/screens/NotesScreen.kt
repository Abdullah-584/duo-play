package com.duoplay.app.presentation.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.res.stringResource
import com.duoplay.app.R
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
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.duoplay.app.domain.model.ChecklistItem
import com.duoplay.app.domain.model.Note
import com.duoplay.app.presentation.components.NotificationPermissionDialogs
import com.duoplay.app.presentation.components.rememberNotificationPermissionState
import com.duoplay.app.presentation.viewmodel.NotesViewModel
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesScreen(viewModel: NotesViewModel, onBack: () -> Unit, onPair: () -> Unit) {
    val state by viewModel.state.collectAsState()
    var editing by remember { mutableStateOf<Note?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }
    // Phase 5: saving a note with a reminder asks for the system
    // POST_NOTIFICATIONS permission (Android 13+, targetSdk 36) so
    // the reminder can actually display. The save proceeds
    // regardless — the permission only gates the notification.
    val context = LocalContext.current
    val notificationPermission = rememberNotificationPermissionState()

    // Refresh on return (Phase 4 item 10): a note saved on the partner's
    // phone, or edited here and left, must be visible without a manual pull.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.notes)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
        floatingActionButton = {
            if (!state.needsPairing) {
                FloatingActionButton(onClick = { creating = true }) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.cd_add_note))
                }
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
                // A failed save/delete/pin used to be invisible: the
                // ViewModel kept the error (and the failed note) in
                // state, but this screen never read it (Phase 4 item 1).
                // The banner offers a retry for a failed save and a
                // dismiss for anything else.
                if (state.error != null) {
                    NoteErrorBanner(
                        error = state.error!!,
                        showRetry = state.failedNote != null,
                        onRetry = { viewModel.retryFailedSave() },
                        onDismiss = { viewModel.clearError() },
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }
                // Online without a pair, notes have nowhere to sync
                // to: prompt to pair instead of an editor whose notes
                // would go nowhere.
                if (state.needsPairing) {
                    Text(stringResource(R.string.notes_pair_with_your_partner_for_notes), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.notes_notes_are_shared_with_your_pair_you_re_s),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(onClick = onPair) {
                        Text(stringResource(R.string.pair_now))
                    }
                } else {
                    Text(stringResource(R.string.no_notes_yet), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.notes_shared_notes_for_the_two_of_you_tap_to_w),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.error != null) {
                    item {
                        NoteErrorBanner(
                            error = state.error!!,
                            showRetry = state.failedNote != null,
                            onRetry = { viewModel.retryFailedSave() },
                            onDismiss = { viewModel.clearError() },
                        )
                    }
                }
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
                                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.cd_delete_note))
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
                                Text(stringResource(R.string.edit))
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
                // Phase 5: ask for the notification permission now, so
                // the reminder just saved can display when it fires.
                if (reminderMs != null) notificationPermission.request(context)
                viewModel.saveNote(editing, title, body, isChecklist, items, reminderMs)
                creating = false
                editing = null
            },
        )
    }

    NotificationPermissionDialogs(notificationPermission)
}

@Composable
private fun NoteErrorBanner(
    error: String,
    showRetry: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(text = error, style = MaterialTheme.typography.bodyMedium)
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (showRetry) {
                    Button(onClick = onRetry) { Text(stringResource(R.string.notes_retry_save)) }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.chat_dismiss)) }
            }
        }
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
    var newItem by rememberSaveable { mutableStateOf("") }
    var reminderDate by rememberSaveable { mutableStateOf("") }
    var useReminder by remember { mutableStateOf(note?.reminderEpochMs != null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (note == null) "New note" else "Edit note") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.note_title)) },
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
                            label = { Text(stringResource(R.string.checklist_item)) },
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
                        ) { Text(stringResource(R.string.add)) }
                    }
                } else {
                    OutlinedTextField(
                        value = body,
                        onValueChange = { body = it },
                        label = { Text(stringResource(R.string.note_body)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.checklist), modifier = Modifier.weight(1f))
                    Switch(checked = isChecklist, onCheckedChange = { isChecklist = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.reminder_8pm), modifier = Modifier.weight(1f))
                    Switch(checked = useReminder, onCheckedChange = { useReminder = it })
                }
                if (useReminder) {
                    OutlinedTextField(
                        value = reminderDate,
                        onValueChange = { reminderDate = it },
                        label = { Text(stringResource(R.string.reminder_date)) },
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
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
