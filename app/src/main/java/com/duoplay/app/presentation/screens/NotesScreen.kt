package com.duoplay.app.presentation.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.semantics.Role
import com.duoplay.app.R
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.domain.model.ChecklistItem
import com.duoplay.app.domain.model.Note
import com.duoplay.app.presentation.components.ChipRow
import com.duoplay.app.presentation.components.IconChip
import com.duoplay.app.presentation.components.LoadErrorBanner
import com.duoplay.app.presentation.components.NotificationPermissionDialogs
import com.duoplay.app.presentation.components.PrimaryButton
import com.duoplay.app.presentation.components.RefHeader
import com.duoplay.app.presentation.components.SegmentedControl
import com.duoplay.app.presentation.components.rememberNotificationPermissionState
import com.duoplay.app.presentation.viewmodel.NotesViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Shared notes — the Together landing (redesign v1.18, spec §4.10).
 *
 * Header + Together switcher + filter chips stay fixed; the list below
 * shows the pinned note(s) as gold card(s) and the rest under RECENT.
 * All create / edit / pin / checklist / reminder / delete wiring is the
 * existing [NotesViewModel] wiring, unchanged.
 *
 * [onNavigate] carries the switcher taps ("chat" / "treats" route
 * strings); DuoPlayNav must wire it to navController.navigate.
 * [partnerName] is the partner's display name when the caller knows it;
 * it falls back to the generic "Partner" label — no ViewModel this
 * screen may use exposes the partner's name.
 *
 * [onBack] is kept for call-site compatibility (the nav host passes it);
 * this screen is a tab landing and renders no back button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesScreen(
    viewModel: NotesViewModel,
    onBack: () -> Unit,
    onPair: () -> Unit,
    onNavigate: (String) -> Unit = {},
    partnerName: String? = null,
) {
    val colors = DuoPlayThemeTokens.colors
    val state by viewModel.state.collectAsState()
    var editing by remember { mutableStateOf<Note?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    // Phase 5: saving a note with a reminder asks for the system
    // POST_NOTIFICATIONS permission (Android 13+, targetSdk 36) so
    // the reminder can actually display. The save proceeds
    // regardless — the permission only gates the notification.
    val context = LocalContext.current
    val notificationPermission = rememberNotificationPermissionState()

    val partnerDisplay = partnerName?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.together_partner)
    val allLabel = stringResource(R.string.together_filter_all)
    val checklistsLabel = stringResource(R.string.together_filter_checklists)
    val remindersLabel = stringResource(R.string.together_filter_reminders)
    val notesLabel = stringResource(R.string.notes)
    val chatLabel = stringResource(R.string.chat)
    val treatsLabel = stringResource(R.string.treats_treats)
    var filter by rememberSaveable { mutableStateOf(allLabel) }

    // Refresh on return (Phase 4 item 10): a note saved on the partner's
    // phone, or edited here and left, must be visible without a manual pull.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
    }

    val visibleNotes = remember(state.notes, query, filter, allLabel, checklistsLabel, remindersLabel) {
        state.notes.filter { note ->
            val matchesQuery = query.isBlank() ||
                note.title.contains(query, ignoreCase = true) ||
                note.body.contains(query, ignoreCase = true) ||
                note.checklistItems.any { it.text.contains(query, ignoreCase = true) }
            val matchesFilter = when (filter) {
                checklistsLabel -> note.isChecklist
                remindersLabel -> note.reminderEpochMs != null
                else -> true
            }
            matchesQuery && matchesFilter
        }.sortedWith(
            compareByDescending<Note> { it.isPinned }.thenByDescending { it.updatedAtEpochMs },
        )
    }
    val pinnedNotes = remember(visibleNotes) { visibleNotes.filter { it.isPinned } }
    val recentNotes = remember(visibleNotes) { visibleNotes.filter { !it.isPinned } }

    Scaffold(
        containerColor = colors.background,
        floatingActionButton = {
            if (!state.needsPairing) {
                ExtendedFloatingActionButton(
                    text = { Text(stringResource(R.string.new_note)) },
                    icon = {
                        Icon(
                            Icons.Filled.Add,
                            contentDescription = stringResource(R.string.cd_add_note),
                        )
                    },
                    onClick = { creating = true },
                    containerColor = colors.buttonFill,
                    contentColor = colors.buttonFillText,
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            RefHeader(
                eyebrow = stringResource(R.string.together_eyebrow),
                title = stringResource(R.string.together_shared_notes_title),
                trailing = {
                    NotesCircleButton(
                        icon = Icons.Filled.Search,
                        contentDescription = stringResource(R.string.together_search_notes),
                        onClick = {
                            searchOpen = !searchOpen
                            if (!searchOpen) query = ""
                        },
                    )
                },
            )
            Spacer(modifier = Modifier.height(16.dp))
            // Together switcher — lives only on this landing screen;
            // Chat and Treats use the back button instead (spec §3).
            SegmentedControl(
                options = listOf(notesLabel, chatLabel, treatsLabel),
                selected = notesLabel,
                onSelected = { selected ->
                    when (selected) {
                        chatLabel -> onNavigate("chat")
                        treatsLabel -> onNavigate("treats")
                    }
                },
            )
            Spacer(modifier = Modifier.height(12.dp))
            if (searchOpen) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.together_search_notes)) },
                    leadingIcon = {
                        Icon(
                            Icons.Filled.Search,
                            contentDescription = null,
                        )
                    },
                    trailingIcon = {
                        IconButton(onClick = { query = ""; searchOpen = false }) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(R.string.cancel),
                            )
                        }
                    },
                    singleLine = true,
                    shape = DuoPlayShapes.chip,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.surface,
                        unfocusedContainerColor = colors.surface,
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedTextColor = colors.ink,
                        unfocusedTextColor = colors.ink,
                        cursorColor = colors.ink,
                        focusedPlaceholderColor = colors.bodyText,
                        unfocusedPlaceholderColor = colors.bodyText,
                        focusedLeadingIconColor = colors.bodyText,
                        unfocusedLeadingIconColor = colors.bodyText,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(12.dp))
            }
            ChipRow(
                options = listOf(allLabel, checklistsLabel, remindersLabel),
                selected = filter,
                onSelected = { filter = it },
            )
            Spacer(modifier = Modifier.height(16.dp))
            // Online without a pair, notes have nowhere to sync
            // to: prompt to pair instead of an editor whose notes
            // would go nowhere.
            if (state.needsPairing) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        stringResource(R.string.notes_pair_with_your_partner_for_notes),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.ink,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.notes_notes_are_shared_with_your_pair_you_re_s),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    PrimaryButton(
                        text = stringResource(R.string.pair_now),
                        onClick = onPair,
                    )
                }
            } else if (state.loading && state.notes.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = colors.playerOne)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (state.loadError) {
                        item {
                            LoadErrorBanner(onRetry = { viewModel.refresh() })
                        }
                    }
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
                    if (visibleNotes.isEmpty()) {
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    stringResource(R.string.no_notes_yet),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = colors.ink,
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    if (query.isNotBlank() || filter != allLabel) {
                                        stringResource(R.string.together_no_matching_notes)
                                    } else {
                                        stringResource(R.string.notes_shared_notes_for_the_two_of_you_tap_to_w)
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.bodyText,
                                )
                            }
                        }
                    } else {
                        if (pinnedNotes.isNotEmpty()) {
                            item {
                                NotesSectionLabel(
                                    icon = Icons.Filled.PushPin,
                                    text = stringResource(R.string.together_section_pinned),
                                )
                            }
                            pinnedNotes.forEach { note ->
                                item(key = "pinned-${note.id}") {
                                    PinnedNoteCard(
                                        note = note,
                                        onEdit = { editing = note },
                                        onToggleChecklistItem = { index ->
                                            viewModel.toggleChecklistItem(note, index)
                                        },
                                        onTogglePin = { viewModel.togglePin(note.id) },
                                        onDelete = { viewModel.deleteNote(note.id) },
                                    )
                                }
                            }
                            item { Spacer(modifier = Modifier.height(8.dp)) }
                        }
                        if (recentNotes.isNotEmpty()) {
                            item {
                                NotesSectionLabel(
                                    icon = null,
                                    text = stringResource(R.string.together_section_recent),
                                )
                            }
                            recentNotes.forEach { note ->
                                item(key = "recent-${note.id}") {
                                    NoteCard(
                                        note = note,
                                        partnerDisplay = partnerDisplay,
                                        onToggleChecklistItem = { index ->
                                            viewModel.toggleChecklistItem(note, index)
                                        },
                                        onEdit = { editing = note },
                                        onTogglePin = { viewModel.togglePin(note.id) },
                                        onDelete = { viewModel.deleteNote(note.id) },
                                    )
                                }
                            }
                        }
                    }
                    // Room for the FAB and the floating bottom nav.
                    item { Spacer(modifier = Modifier.height(96.dp)) }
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

/** 48 dp circle icon button, as used for the header trailing actions. */
@Composable
private fun NotesCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val colors = DuoPlayThemeTokens.colors
    Box(
        modifier = Modifier
            .size(48.dp)
            .border(1.dp, colors.line, CircleShape)
            .clickable(
                onClickLabel = contentDescription,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = colors.ink)
    }
}

/** Letterspaced muted section label, optionally with a leading icon. */
@Composable
private fun NotesSectionLabel(icon: ImageVector?, text: String) {
    val colors = DuoPlayThemeTokens.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = colors.reward,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = text.uppercase(),
            style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 2.sp),
            color = colors.sectionLabel,
        )
    }
}

/**
 * The pinned note as a gold card: dark pill with the note title,
 * coral heart, the body as a big bold dark quote (or the checklist
 * rows for a pinned checklist), "Edited …" and a dark Edit pill.
 * The author name is not shown: no ViewModel this screen may use
 * exposes the note author's display name, so only the real edit time
 * is rendered.
 */
@Composable
private fun PinnedNoteCard(
    note: Note,
    onEdit: () -> Unit,
    onToggleChecklistItem: (Int) -> Unit,
    onTogglePin: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = DuoPlayThemeTokens.colors
    var menuOpen by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = DuoPlayShapes.sheet,
        colors = CardDefaults.cardColors(containerColor = colors.reward),
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.background(
                        colors.rewardText.copy(alpha = 0.15f),
                        DuoPlayShapes.chip,
                    ).padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = note.title.ifBlank { stringResource(R.string.together_pinned_note) },
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.rewardText,
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Icon(
                    Icons.Filled.Favorite,
                    contentDescription = null,
                    tint = colors.playerOne,
                    modifier = Modifier.size(20.dp),
                )
                Box {
                    IconButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.together_cd_more_options),
                            tint = colors.rewardText,
                        )
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.together_unpin_note)) },
                            onClick = { menuOpen = false; onTogglePin() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.delete)) },
                            onClick = { menuOpen = false; onDelete() },
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            if (note.isChecklist) {
                note.checklistItems.forEachIndexed { index, item ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onToggleChecklistItem(index) },
                    ) {
                        Checkbox(
                            checked = item.done,
                            onCheckedChange = { onToggleChecklistItem(index) },
                            colors = CheckboxDefaults.colors(
                                checkedColor = colors.playerOne,
                                uncheckedColor = colors.rewardText,
                                checkmarkColor = colors.ink,
                            ),
                        )
                        Text(
                            text = item.text,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                textDecoration = if (item.done) TextDecoration.LineThrough else null,
                            ),
                            color = colors.rewardText,
                        )
                    }
                }
            } else {
                Text(
                    text = "\"${note.body.ifBlank { note.title }}\"",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = colors.rewardText,
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(
                        R.string.together_edited_time,
                        relativeTimeLabel(note.updatedAtEpochMs),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.rewardText,
                )
                Button(
                    onClick = onEdit,
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = DuoPlayShapes.chip,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.background,
                        contentColor = colors.ink,
                    ),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        horizontal = 16.dp,
                        vertical = 8.dp,
                    ),
                ) {
                    Icon(
                        Icons.Filled.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.edit))
                }
            }
        }
    }
}

/**
 * A recent note card. Checklists show the icon chip, "Checklist ·
 * x of y done", a progress bar in the card accent and tappable
 * checklist rows (coral checked boxes + strikethrough, empty boxes
 * for open items). Reminders show the gold bell, the note title,
 * "Note · Shared with {partner}" and a gold pill with the REAL
 * reminder time from the note — never a hardcoded time. Plain notes
 * show their body. Edit / pin / delete live in the "⋮" menu.
 */
@Composable
private fun NoteCard(
    note: Note,
    partnerDisplay: String,
    onToggleChecklistItem: (Int) -> Unit,
    onEdit: () -> Unit,
    onTogglePin: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = DuoPlayThemeTokens.colors
    var menuOpen by remember { mutableStateOf(false) }
    val isReminder = !note.isChecklist && note.reminderEpochMs != null
    val accent = when {
        note.isChecklist -> colors.playerOne
        isReminder -> colors.reward
        else -> colors.playerTwo
    }
    val icon = when {
        note.isChecklist -> Icons.Filled.Checklist
        isReminder -> Icons.Filled.Notifications
        else -> Icons.Filled.Description
    }
    val tint = when {
        note.isChecklist -> colors.coralTint
        isReminder -> colors.goldTint
        else -> colors.tealTint
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = DuoPlayShapes.card,
        colors = CardDefaults.cardColors(containerColor = colors.paper),
        border = BorderStroke(1.dp, colors.line),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconChip(icon, tint)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = note.title.ifBlank { stringResource(R.string.together_untitled_note) },
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (note.isChecklist) {
                        val done = note.checklistItems.count { it.done }
                        Text(
                            text = stringResource(
                                R.string.together_checklist_done,
                                done,
                                note.checklistItems.size,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                    } else if (isReminder) {
                        Text(
                            text = stringResource(
                                R.string.together_note_shared_with,
                                partnerDisplay,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                    } else if (note.body.isNotBlank()) {
                        Text(
                            text = stringResource(
                                R.string.together_edited_time,
                                relativeTimeLabel(note.updatedAtEpochMs),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                    }
                }
                if (isReminder) {
                    note.reminderEpochMs?.let { reminder ->
                        Box(
                            modifier = Modifier.background(colors.reward, DuoPlayShapes.chip)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = reminderLabel(reminder),
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.rewardText,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                }
                Box {
                    IconButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.together_cd_more_options),
                            tint = colors.bodyText,
                        )
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.edit)) },
                            onClick = { menuOpen = false; onEdit() },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (note.isPinned) {
                                        stringResource(R.string.together_unpin_note)
                                    } else {
                                        stringResource(R.string.together_pin_note)
                                    },
                                )
                            },
                            onClick = { menuOpen = false; onTogglePin() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.delete)) },
                            onClick = { menuOpen = false; onDelete() },
                        )
                    }
                }
            }
            if (note.isChecklist) {
                val done = note.checklistItems.count { it.done }
                val total = note.checklistItems.size
                Spacer(modifier = Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { if (total > 0) done.toFloat() / total else 0f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp),
                    color = accent,
                    trackColor = colors.line,
                )
                Spacer(modifier = Modifier.height(8.dp))
                note.checklistItems.forEachIndexed { index, item ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onToggleChecklistItem(index) },
                    ) {
                        Checkbox(
                            checked = item.done,
                            onCheckedChange = { onToggleChecklistItem(index) },
                            colors = CheckboxDefaults.colors(
                                checkedColor = colors.playerOne,
                                uncheckedColor = colors.bodyText,
                                checkmarkColor = colors.ink,
                            ),
                        )
                        Text(
                            text = item.text,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                textDecoration = if (item.done) TextDecoration.LineThrough else null,
                            ),
                            color = if (item.done) colors.bodyText else colors.ink,
                        )
                    }
                }
            } else if (note.body.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = note.body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.ink,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** "2h ago" style label from a real epoch-ms timestamp. */
@Composable
private fun relativeTimeLabel(epochMs: Long): String {
    val diffMinutes = ((System.currentTimeMillis() - epochMs).coerceAtLeast(0L) / 60_000L)
    return when {
        diffMinutes < 1 -> stringResource(R.string.together_time_just_now)
        diffMinutes < 60 -> stringResource(R.string.together_time_minutes_ago, diffMinutes.toInt())
        diffMinutes < 24 * 60 -> stringResource(
            R.string.together_time_hours_ago,
            (diffMinutes / 60).toInt(),
        )
        else -> stringResource(
            R.string.together_time_days_ago,
            (diffMinutes / (24 * 60)).toInt(),
        )
    }
}

/**
 * Real reminder time from the note's reminder epoch-ms: "Tomorrow
 * 8 PM" when it is tomorrow, "Today 8 PM" when it is today, otherwise
 * the weekday + date + time. The time drops ":00" ("8 PM", not
 * "8:00 PM").
 */
@Composable
private fun reminderLabel(epochMs: Long): String {
    val dateTime = LocalDateTime.ofInstant(
        Instant.ofEpochMilli(epochMs),
        ZoneId.systemDefault(),
    )
    val timePattern = if (dateTime.minute == 0) "h a" else "h:mm a"
    val time = dateTime.format(DateTimeFormatter.ofPattern(timePattern, Locale.getDefault()))
    val today = LocalDate.now()
    return when (dateTime.toLocalDate()) {
        today -> stringResource(R.string.together_reminder_today, time)
        today.plusDays(1) -> stringResource(R.string.together_reminder_tomorrow, time)
        else -> dateTime.format(
            DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()),
        ) + " " + time
    }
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
        title = { Text(if (note == null) stringResource(R.string.new_note) else stringResource(R.string.edit_note)) },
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
