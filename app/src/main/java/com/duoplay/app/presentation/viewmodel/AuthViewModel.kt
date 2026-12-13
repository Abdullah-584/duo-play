package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.core.util.AuthValidation
import com.duoplay.app.domain.model.AuthSessionState
import com.duoplay.app.domain.model.EmailConfirmationRequired
import com.duoplay.app.domain.repository.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class AuthMode { SIGN_IN, SIGN_UP }

data class AuthUiState(
    val mode: AuthMode = AuthMode.SIGN_IN,
    val email: String = "",
    val password: String = "",
    val displayName: String = "",
    val emailError: String? = null,
    val passwordError: String? = null,
    val displayNameError: String? = null,
    val submitting: Boolean = false,
    /** Repository error message, shown verbatim; never a generic fallback when the repo gave one. */
    val error: String? = null,
    /** Set when sign-up succeeded but the email still needs confirming. Holds the address to resend to. */
    val confirmationEmail: String? = null,
    val resending: Boolean = false,
    val confirmationResent: Boolean = false,
)

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val authRepository: AuthRepository,
) : ViewModel() {

    /**
     * The session, shared with the app-level routing. The screen
     * navigates away when this becomes [AuthSessionState.SignedIn];
     * it stays on the auth screen while SignedOut, and the
     * confirmation state below handles the sign-up case where no
     * session exists yet.
     */
    val sessionState: StateFlow<AuthSessionState> = authRepository.sessionState
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AuthSessionState.Loading)

    private val _state = MutableStateFlow(AuthUiState())
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    fun setMode(mode: AuthMode) {
        _state.update {
            it.copy(
                mode = mode,
                emailError = null,
                passwordError = null,
                displayNameError = null,
                error = null,
                confirmationEmail = null,
                confirmationResent = false,
            )
        }
    }

    fun setEmail(email: String) {
        _state.update { it.copy(email = email, emailError = null, error = null) }
    }

    fun setPassword(password: String) {
        _state.update { it.copy(password = password, passwordError = null, error = null) }
    }

    fun setDisplayName(displayName: String) {
        _state.update { it.copy(displayName = displayName, displayNameError = null, error = null) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    /** Back from the "check your email" state to the form (e.g. to fix a typo in the address). */
    fun dismissConfirmation() {
        _state.update { it.copy(confirmationEmail = null, confirmationResent = false, error = null) }
    }

    fun submit() {
        val current = _state.value
        val emailError = AuthValidation.emailError(current.email)
        val passwordError = AuthValidation.passwordError(current.password)
        val displayNameError =
            if (current.mode == AuthMode.SIGN_UP) AuthValidation.displayNameError(current.displayName) else null
        if (emailError != null || passwordError != null || displayNameError != null) {
            _state.update {
                it.copy(emailError = emailError, passwordError = passwordError, displayNameError = displayNameError)
            }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(submitting = true, error = null) }
            // Repositories report failures as Result, but a throw
            // outside that contract (e.g. a local storage failure
            // offline) must still clear the spinner and show an
            // error, never crash or spin forever.
            val result = try {
                if (current.mode == AuthMode.SIGN_UP) {
                    authRepository.signUpWithEmail(current.email.trim(), current.password, current.displayName.trim())
                } else {
                    authRepository.signInWithEmail(current.email.trim(), current.password)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            result.onSuccess {
                // Session flips to SignedIn; the screen navigates on that.
                _state.update { it.copy(submitting = false) }
            }.onFailure { error ->
                if (error is EmailConfirmationRequired) {
                    _state.update {
                        it.copy(submitting = false, confirmationEmail = error.email, confirmationResent = false)
                    }
                } else {
                    _state.update { it.copy(submitting = false, error = error.message ?: "Sign-in failed. Please try again.") }
                }
            }
        }
    }

    fun resendConfirmation() {
        val email = _state.value.confirmationEmail ?: return
        viewModelScope.launch {
            _state.update { it.copy(resending = true, error = null) }
            val result = try {
                authRepository.resendConfirmation(email)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            result.onSuccess {
                _state.update { it.copy(resending = false, confirmationResent = true) }
            }.onFailure { error ->
                _state.update { it.copy(resending = false, error = error.message ?: "Could not resend the email. Please try again.") }
            }
        }
    }
}
