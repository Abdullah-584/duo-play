package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.domain.model.ChatMessage
import com.duoplay.app.domain.repository.AuthRepository
import com.duoplay.app.domain.repository.ChatRepository
import com.duoplay.app.domain.repository.PairingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class ChatUiState(
    val loading: Boolean = true,
    val messages: List<ChatMessage> = emptyList(),
    val pairId: String? = null,
    val myId: String = "player_one",
    val error: String? = null,
)

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val chatRepository: ChatRepository,
    private val pairingRepository: PairingRepository,
    private val authRepository: AuthRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val pair = pairingRepository.myPair()
            val pairId = pair?.id ?: "local"
            val profile = authRepository.currentProfile()
            val messages = chatRepository.messages(pairId)
            _state.update {
                it.copy(
                    loading = false,
                    messages = messages,
                    pairId = pairId,
                    myId = profile?.id ?: "player_one",
                )
            }
        }
    }

    fun sendMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val pairId = _state.value.pairId ?: "local"
            val message = ChatMessage(
                id = UUID.randomUUID().toString(),
                pairId = pairId,
                senderId = _state.value.myId,
                text = trimmed,
                reaction = null,
                sentAtEpochMs = System.currentTimeMillis(),
            )
            chatRepository.sendMessage(message)
            refresh()
        }
    }

    /** Quick reactions are sent as short text messages from the fixed set. */
    fun sendQuickReaction(label: String) {
        sendMessage(label)
    }
}
