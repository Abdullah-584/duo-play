package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.domain.repository.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class OnboardingUiState(
    val displayName: String = "",
    val loaded: Boolean = false,
    val saving: Boolean = false,
    val error: String? = null,
)

/**
 * Onboarding profile step (Phase 2, offline mode): onboarding collects
 * the display name and creates/persists the local profile through
 * [AuthRepository.ensureProfile], so Home and the rest of the app have
 * a real profile id and name from the start.
 *
 * The name field is prefilled with the profile created at sign-in /
 * sign-up (offline sign-in derives it from the email address, so this
 * is where the user corrects it to their real name). Finishing with
 * an empty field keeps the existing profile name, or "Player" when no
 * profile exists yet — onboarding never blocks on the name.
 */
@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val authRepository: AuthRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(OnboardingUiState())
    val state: StateFlow<OnboardingUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            // A failed profile read must not crash or leave the
            // screen unloaded forever: start with an empty name.
            val profile = runCatching { authRepository.currentProfile() }.getOrNull()
            _state.update {
                it.copy(displayName = profile?.displayName.orEmpty(), loaded = true)
            }
        }
    }

    fun setDisplayName(displayName: String) {
        _state.update { it.copy(displayName = displayName, error = null) }
    }

    /**
     * Persists the profile (creating it when none exists) and calls
     * [onDone] on success. The effective name is the typed name, the
     * existing profile's name when the field is empty, or "Player"
     * when there is no profile at all.
     */
    fun finish(onDone: () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(saving = true, error = null) }
            val typed = _state.value.displayName.trim()
            val effective = when {
                typed.isNotEmpty() -> typed
                else -> runCatching { authRepository.currentProfile() }
                    .getOrNull()?.displayName?.takeIf { it.isNotBlank() } ?: "Player"
            }
            // Contain throws outside the Result contract so the
            // saving spinner always clears with an error shown.
            val result = try {
                authRepository.ensureProfile(effective)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            result.onSuccess {
                _state.update { it.copy(saving = false, displayName = effective) }
                onDone()
            }.onFailure { error ->
                _state.update {
                    it.copy(saving = false, error = error.message ?: "Could not save your profile.")
                }
            }
        }
    }
}
