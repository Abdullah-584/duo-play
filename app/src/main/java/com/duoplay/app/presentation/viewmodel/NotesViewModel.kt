package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.domain.model.ChecklistItem
import com.duoplay.app.domain.model.Note
import com.duoplay.app.domain.repository.AuthRepository
import com.duoplay.app.domain.repository.NotesRepository
import com.duoplay.app.domain.repository.PairingRepository
import com.duoplay.app.notifications.ReminderScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class NotesUiState(
    val loading: Boolean = true,
    val notes: List<Note> = emptyList(),
    val pairId: String? = null,
    val error: String? = null,
    /**
     * The note whose last save failed, kept so it can be retried
     * (see [NotesViewModel.retryFailedSave]). The editor dialog
     * closes on Save, so without this the user's text would be lost
     * when the save fails.
     */
    val failedNote: Note? = null,
    /** True when Supabase is configured (online notes need a pair). */
    val onlineConfigured: Boolean = false,
    /**
     * True when online and there is no pair yet: notes cannot be saved
     * to Supabase without a real pair id, so the screen shows a
     * pairing prompt instead of the editor. Offline this is always
     * false — local notes work with the "local" bucket.
     */
    val needsPairing: Boolean = false,
)

@HiltViewModel
class NotesViewModel @Inject constructor(
    private val notesRepository: NotesRepository,
    private val pairingRepository: PairingRepository,
    private val authRepository: AuthRepository,
    private val reminderScheduler: ReminderScheduler,
) : ViewModel() {

    private val _state = MutableStateFlow(NotesUiState())
    val state: StateFlow<NotesUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            // A fresh read supersedes any earlier save failure: clear
            // both together so the error and the kept failed note
            // never disagree.
            _state.update { it.copy(loading = true, error = null, failedNote = null) }
            val pair = pairingRepository.myPair()
            val pairId = pair?.id ?: "local"
            val onlineConfigured = authRepository.isConfigured()
            val notes = notesRepository.notes(pairId)
            _state.update {
                it.copy(
                    loading = false,
                    notes = notes,
                    pairId = pairId,
                    onlineConfigured = onlineConfigured,
                    // An archived pair counts as unpaired for NEW
                    // notes: the editor is hidden, but the pair id
                    // above still loads this pair's note history.
                    needsPairing = onlineConfigured &&
                        (pair == null || pair.archivedAtEpochMs != null),
                )
            }
        }
    }

    /**
     * Saves a note. A failed save is never dropped silently
     * (Phase 4): the error is shown in [NotesUiState.error], the
     * note is kept in [NotesUiState.failedNote] for
     * [retryFailedSave], and the list is NOT re-read — refreshing
     * after a failed save would silently wipe the unsaved change
     * from the list. On success the failed note (if any) is cleared
     * and the list is re-read as before.
     */
    fun saveNote(
        existing: Note?,
        title: String,
        body: String,
        isChecklist: Boolean,
        checklistItems: List<ChecklistItem>,
        reminderEpochMs: Long?,
    ) {
        // No pair online: there is no real pair id to save under, so
        // do not attempt the call (the Supabase guard would reject
        // it). Offline the "local" bucket is used instead.
        if (_state.value.needsPairing) return
        viewModelScope.launch {
            val pairId = _state.value.pairId ?: "local"
            val authorId = authRepository.currentProfile()?.id.orEmpty()
            val now = System.currentTimeMillis()
            val note = Note(
                id = existing?.id ?: UUID.randomUUID().toString(),
                pairId = pairId,
                authorId = authorId,
                title = title,
                body = body,
                isPinned = existing?.isPinned ?: false,
                isChecklist = isChecklist,
                checklistItems = checklistItems,
                reminderEpochMs = reminderEpochMs,
                createdAtEpochMs = existing?.createdAtEpochMs ?: now,
                updatedAtEpochMs = now,
            )
            val result = notesRepository.saveNote(note)
            result.onSuccess {
                _state.update { it.copy(failedNote = null, error = null) }
                // Phase 5: the reminder lives or dies with the saved
                // note — a new/changed reminder is (re)scheduled, a
                // removed one is cancelled. Runs after the save
                // succeeded, so a failed save never schedules a
                // reminder for a note that was not stored.
                reminderScheduler.syncNoteReminder(note)
                refresh()
            }.onFailure { error ->
                _state.update {
                    it.copy(
                        error = error.message?.takeIf { msg -> msg.isNotBlank() }
                            ?: "Couldn't save your note. Check your connection and try again.",
                        failedNote = note,
                    )
                }
            }
        }
    }

    /**
     * Re-saves the note kept by a failed [saveNote]. A second failure
     * keeps the note and updates the error, so the user can keep
     * retrying; a success clears it and re-reads the list.
     */
    fun retryFailedSave() {
        val failed = _state.value.failedNote ?: return
        saveNote(
            existing = failed,
            title = failed.title,
            body = failed.body,
            isChecklist = failed.isChecklist,
            checklistItems = failed.checklistItems,
            reminderEpochMs = failed.reminderEpochMs,
        )
    }

    /** Drops a kept failed note without retrying it. */
    fun discardFailedSave() {
        _state.update { it.copy(failedNote = null, error = null) }
    }

    /** Clears a save / delete / pin error (and any kept failed note). */
    fun clearError() {
        _state.update { it.copy(error = null, failedNote = null) }
    }

    /**
     * Deletes a note. A failed delete shows the error and leaves the
     * list untouched — re-reading after a failed delete would hide
     * nothing (the note is still stored), but the error must be
     * visible so the user knows to retry by tapping delete again.
     */
    fun deleteNote(id: String) {
        viewModelScope.launch {
            val result = notesRepository.deleteNote(id)
            result.onSuccess {
                _state.update { it.copy(error = null) }
                // Phase 5: a deleted note's reminder must never fire.
                reminderScheduler.cancelNoteReminder(id)
                refresh()
            }.onFailure { error ->
                _state.update {
                    it.copy(
                        error = error.message?.takeIf { msg -> msg.isNotBlank() }
                            ?: "Couldn't delete the note. Check your connection and try again.",
                    )
                }
            }
        }
    }

    /** Pins / unpins a note; a failure shows the error and keeps the current pin state. */
    fun togglePin(id: String) {
        viewModelScope.launch {
            val result = notesRepository.togglePin(id)
            result.onSuccess {
                _state.update { it.copy(error = null) }
                refresh()
            }.onFailure { error ->
                _state.update {
                    it.copy(
                        error = error.message?.takeIf { msg -> msg.isNotBlank() }
                            ?: "Couldn't change the pin. Check your connection and try again.",
                    )
                }
            }
        }
    }

    /**
     * Toggles one checklist item. A failed save shows the error and
     * leaves the item unchecked/checked as it was — re-reading after
     * a failed save would silently undo the tap, so the list is only
     * re-read on success.
     */
    fun toggleChecklistItem(note: Note, index: Int) {
        viewModelScope.launch {
            val updated = note.checklistItems.toMutableList()
            if (index in updated.indices) {
                val item = updated[index]
                updated[index] = item.copy(done = !item.done)
            }
            val updatedNote = note.copy(
                checklistItems = updated,
                updatedAtEpochMs = System.currentTimeMillis(),
            )
            val result = notesRepository.saveNote(updatedNote)
            result.onSuccess {
                _state.update { it.copy(error = null) }
                // The reminder is unchanged by a checklist tap, but
                // re-syncing is idempotent (REPLACE) and keeps the
                // schedule correct if the note changed underneath.
                reminderScheduler.syncNoteReminder(updatedNote)
                refresh()
            }.onFailure { error ->
                _state.update {
                    it.copy(
                        error = error.message?.takeIf { msg -> msg.isNotBlank() }
                            ?: "Couldn't save the checklist change. Check your connection and try again.",
                    )
                }
            }
        }
    }
}
