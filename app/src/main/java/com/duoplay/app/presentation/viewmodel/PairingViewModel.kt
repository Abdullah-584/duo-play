package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.domain.model.Pair
import com.duoplay.app.domain.repository.PairingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PairingUiState(
    val loading: Boolean = true,
    val pair: Pair? = null,
    val inviteCode: String? = null,
    val error: String? = null,
    val joining: Boolean = false,
    val creating: Boolean = false,
)

@HiltViewModel
class PairingViewModel @Inject constructor(
    private val pairingRepository: PairingRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(PairingUiState())
    val state: StateFlow<PairingUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val pair = pairingRepository.myPair()
            _state.update { it.copy(loading = false, pair = pair) }
        }
    }

    fun createInviteCode() {
        viewModelScope.launch {
            _state.update { it.copy(creating = true, error = null) }
            val result = pairingRepository.createInviteCode()
            result.onSuccess { code ->
                _state.update { it.copy(creating = false, inviteCode = code) }
            }.onFailure { error ->
                _state.update { it.copy(creating = false, error = error.message) }
            }
        }
    }

    fun joinWithCode(rawCode: String) {
        val code = rawCode.trim().uppercase()
        if (code.length != 6) {
            _state.update { it.copy(error = "Enter the 6 character invite code.") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(joining = true, error = null) }
            val result = pairingRepository.joinWithCode(code)
            result.onSuccess { pair ->
                _state.update { it.copy(joining = false, pair = pair) }
            }.onFailure { error ->
                _state.update { it.copy(joining = false, error = error.message) }
            }
        }
    }

    fun unpair() {
        viewModelScope.launch {
            val result = pairingRepository.unpair()
            result.onSuccess {
                _state.update { it.copy(pair = null, inviteCode = null) }
            }.onFailure { error ->
                _state.update { it.copy(error = error.message) }
            }
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }
}
