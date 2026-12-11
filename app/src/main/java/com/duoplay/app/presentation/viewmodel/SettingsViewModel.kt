package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.data.local.PreferencesStore
import com.duoplay.app.domain.repository.AuthRepository
import com.duoplay.app.notifications.ReminderScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesStore: PreferencesStore,
    private val authRepository: AuthRepository,
    private val reminderScheduler: ReminderScheduler,
) : ViewModel() {

    val themeMode: StateFlow<String> = preferencesStore.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "system")

    val equippedThemeId: StateFlow<String> = preferencesStore.equippedThemeIdFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "midnight_navy")

    val notificationsEnabled: StateFlow<Boolean> = preferencesStore.notificationsEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val hapticsEnabled: StateFlow<Boolean> = preferencesStore.hapticsEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val reminder8pm: StateFlow<Boolean> = preferencesStore.reminder8pm
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val onboardingDone: StateFlow<Boolean> = preferencesStore.onboardingDone
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _onlineConfigured = MutableStateFlow(false)
    val onlineConfigured: StateFlow<Boolean> = _onlineConfigured

    /** Error from the last failed account deletion, if any. */
    private val _deleteAccountError = MutableStateFlow<String?>(null)
    val deleteAccountError: StateFlow<String?> = _deleteAccountError

    /** True while an account deletion is in flight. */
    private val _isDeletingAccount = MutableStateFlow(false)
    val isDeletingAccount: StateFlow<Boolean> = _isDeletingAccount

    init {
        viewModelScope.launch {
            _onlineConfigured.value = authRepository.isConfigured()
        }
    }

    /**
     * Phase 7: permanently deletes the account, then wipes local
     * storage and calls [onDeleted] (navigation back to auth, with
     * the back stack cleared). Online the server function removes
     * the caller's rows and the auth user; offline the local profile
     * and Room cache are wiped. [onDeleted] runs only on success;
     * on failure [_deleteAccountError] is set and the user stays
     * signed in.
     */
    fun deleteAccount(onDeleted: () -> Unit) {
        viewModelScope.launch {
            _isDeletingAccount.value = true
            _deleteAccountError.value = null
            val result = authRepository.deleteAccount()
            _isDeletingAccount.value = false
            result
                .onSuccess {
                    preferencesStore.clearAll()
                    onDeleted()
                }
                .onFailure { error ->
                    _deleteAccountError.value = error.message ?: "Account deletion failed."
                }
        }
    }

    fun clearDeleteAccountError() {
        _deleteAccountError.value = null
    }

    fun setThemeMode(mode: String) {
        viewModelScope.launch { preferencesStore.setThemeMode(mode) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesStore.setNotificationsEnabled(enabled)
            // Phase 5: reminders cannot display while notifications
            // are off, so turning them off cancels all scheduled
            // reminder work; turning them back on re-schedules the
            // daily reminder when it is enabled (note reminders are
            // re-scheduled on their next save).
            if (enabled) {
                if (preferencesStore.reminder8pm.first()) {
                    reminderScheduler.scheduleDailyReminder()
                }
            } else {
                reminderScheduler.cancelAllReminders()
            }
        }
    }

    fun setHapticsEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setHapticsEnabled(enabled) }
    }

    fun setReminder8pm(enabled: Boolean) {
        viewModelScope.launch {
            preferencesStore.setReminder8pm(enabled)
            // Phase 5: the 8pm toggle owns the periodic daily work.
            if (enabled) reminderScheduler.scheduleDailyReminder()
            else reminderScheduler.cancelDailyReminder()
        }
    }

    fun setOnboardingDone(done: Boolean) {
        viewModelScope.launch { preferencesStore.setOnboardingDone(done) }
    }

    fun setDisplayName(name: String) {
        viewModelScope.launch { preferencesStore.setDisplayNameOverride(name) }
    }

    fun signOut(onDone: () -> Unit) {
        viewModelScope.launch {
            authRepository.signOut()
            onDone()
        }
    }
}
