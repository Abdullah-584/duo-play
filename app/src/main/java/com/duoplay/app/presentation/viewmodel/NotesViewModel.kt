package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.domain.model.ChecklistItem
import com.duoplay.app.domain.model.Note
import com.duoplay.app.domain.repository.AuthRepository
import com.duoplay.app.domain.repository.NotesRepository
import com.duoplay.app.domain.repository.PairingRepository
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
)

@HiltViewModel
class NotesViewModel @Inject constructor(
    private val notesRepository: NotesRepository,
    private val pairingRepository: PairingRepository,
    private val authRepository: AuthRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(NotesUiState())
    val state: StateFlow<NotesUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val pair = pairingRepository.myPair()
            val pairId = pair?.id ?: "local"
            val notes = notesRepository.notes(pairId)
            _state.update { it.copy(loading = false, notes = notes, pairId = pairId) }
        }
    }

    fun saveNote(
        existing: Note?,
        title: String,
        body: String,
        isChecklist: Boolean,
        checklistItems: List<ChecklistItem>,
        reminderEpochMs: Long?,
    ) {
        viewModelScope.launch {
            val pairId = _state.value.pairId ?: "local"
            val authorId = authRepository.currentProfile()?.id ?: "player_one"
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
            notesRepository.saveNote(note)
            refresh()
        }
    }

    fun deleteNote(id: String) {
        viewModelScope.launch {
            notesRepository.deleteNote(id)
            refresh()
        }
    }

    fun togglePin(id: String) {
        viewModelScope.launch {
            notesRepository.togglePin(id)
            refresh()
        }
    }

    fun toggleChecklistItem(note: Note, index: Int) {
        viewModelScope.launch {
            val updated = note.checklistItems.toMutableList()
            if (index in updated.indices) {
                val item = updated[index]
                updated[index] = item.copy(done = !item.done)
            }
            notesRepository.saveNote(
                note.copy(checklistItems = updated, updatedAtEpochMs = System.currentTimeMillis()),
            )
            refresh()
        }
    }
}
