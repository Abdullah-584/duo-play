package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.domain.model.Pair
import com.duoplay.app.domain.repository.AuthRepository
import com.duoplay.app.domain.repository.PairingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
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
    val addingPartner: Boolean = false,
    /**
     * True when Supabase is configured: the pairing flow is the
     * invite code (create / join). False offline: the flow is "add
     * your partner by name" on this phone, and the invite-code calls
     * fail in the repository.
     */
    val onlineConfigured: Boolean = false,
)

@HiltViewModel
class PairingViewModel @Inject constructor(
    private val pairingRepository: PairingRepository,
    private val authRepository: AuthRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(PairingUiState())
    val state: StateFlow<PairingUiState> = _state.asStateFlow()

    /**
     * The live pair subscription (see [observePairChanges]). Cancelled
     * in [onCleared]; viewModelScope is cancelled there too, so the
     * Realtime channel collection ends with the ViewModel either way.
     */
    private var pairChangesJob: Job? = null

    init {
        refresh()
        observePairChanges()
    }

    /**
     * Subscribes to [PairingRepository.observeMyPair] so the inviter's
     * screen refreshes the moment the partner joins, with no manual
     * pull: the pair row's player_two_id flips from empty to the
     * partner's id, the repository emits the new pair, and the state
     * update fires PairingScreen's onPaired navigation. Only genuine
     * changes update the state (the first emission is the pair
     * [refresh] already loaded). Offline the repository emits once
     * and never again; the screen still updates from the
     * addLocalPartner result, as before.
     */
    private fun observePairChanges() {
        pairChangesJob = viewModelScope.launch {
            try {
                pairingRepository.observeMyPair().collect { pair ->
                    if (pair != _state.value.pair) {
                        _state.update { it.copy(pair = pair, loading = false) }
                    }
                }
                // The live feed ended without an error. Offline the
                // local repository emits once by design, so that is
                // expected and not an error. Online it means the
                // inviter would no longer learn the moment the partner
                // joins, so say so instead of silently going quiet.
                // (The screen re-reads the pair on resume as a
                // fallback.)
                if (authRepository.isConfigured()) {
                    _state.update {
                        it.copy(
                            loading = false,
                            error = "Live pairing updates stopped. Leaving and returning to this screen checks again.",
                        )
                    }
                } else {
                    _state.update { it.copy(loading = false) }
                }
            } catch (e: CancellationException) {
                // The subscription was cancelled (ViewModel cleared):
                // not an error.
                throw e
            } catch (e: Exception) {
                // Subscribe failure or a collect failure from the
                // repository (see SupabasePairingRepository): the
                // one-shot refresh still works, so report the error
                // instead of crashing.
                _state.update {
                    it.copy(
                        loading = false,
                        error = "Live pairing updates are unavailable right now.",
                    )
                }
            }
        }
    }

    override fun onCleared() {
        pairChangesJob?.cancel()
        super.onCleared()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val pair = pairingRepository.myPair()
            _state.update {
                it.copy(
                    loading = false,
                    pair = pair,
                    onlineConfigured = authRepository.isConfigured(),
                )
            }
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

    /**
     * Offline flow: adds the second player by name on this phone.
     * The repository validates the name and fails when a partner is
     * already stored (unpair first). No-op online: the screen only
     * offers this offline.
     */
    fun addLocalPartner(displayName: String) {
        if (displayName.isBlank()) {
            _state.update { it.copy(error = "Enter your partner's name.") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(addingPartner = true, error = null) }
            val result = pairingRepository.addLocalPartner(displayName.trim())
            result.onSuccess { pair ->
                _state.update { it.copy(addingPartner = false, pair = pair) }
            }.onFailure { error ->
                _state.update { it.copy(addingPartner = false, error = error.message) }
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
