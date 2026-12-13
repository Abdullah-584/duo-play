package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.core.util.AuthValidation
import com.duoplay.app.domain.repository.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ResetPasswordUiState(
    val email: String = "",
    val emailError: String? = null,
    val sending: Boolean = false,
    /** Repository error message, shown verbatim; never a generic fallback when the repo gave one. */
    val error: String? = null,
    /** True once the reset email was requested. */
    val sent: Boolean = false,
)

@HiltViewModel
class ResetPasswordViewModel @Inject constructor(
    private val authRepository: AuthRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(ResetPasswordUiState())
    val state: StateFlow<ResetPasswordUiState> = _state.asStateFlow()

    fun setEmail(email: String) {
        _state.update { it.copy(email = email, emailError = null, error = null) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    fun submit() {
        val current = _state.value
        val emailError = AuthValidation.emailError(current.email)
        if (emailError != null) {
            _state.update { it.copy(emailError = emailError) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(sending = true, error = null) }
            // Same containment as AuthViewModel: a throw outside the
            // Result contract clears the spinner and shows an error.
            val result = try {
                authRepository.resetPassword(current.email.trim())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            result.onSuccess {
                _state.update { it.copy(sending = false, sent = true) }
            }.onFailure { error ->
                _state.update { it.copy(sending = false, error = error.message ?: "Could not send the reset email. Please try again.") }
            }
        }
    }
}
