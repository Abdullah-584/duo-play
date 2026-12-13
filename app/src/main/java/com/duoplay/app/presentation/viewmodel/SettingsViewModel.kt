package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.core.util.PendingDeepLink
import com.duoplay.app.data.local.AppDatabase
import com.duoplay.app.data.local.PreferencesStore
import com.duoplay.app.data.local.clearAllLocalData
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
    private val appDatabase: AppDatabase,
    private val pendingDeepLink: PendingDeepLink,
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
                    // Phase 3 item 4: deletion leaves NO local data.
                    // Online the repository only removed the server
                    // account + session, so the Room cache, every
                    // preference, all reminder work (note reminders
                    // carry note text) and any pending invite link
                    // are wiped here. Offline the repository already
                    // wiped Room + preferences; repeating it is
                    // harmless. Each step is contained so one failure
                    // cannot strand the user on a deleted account.
                    runCatching { appDatabase.clearAllLocalData() }
                    runCatching { preferencesStore.clearAll() }
                    runCatching { reminderScheduler.cancelAllReminders() }
                    pendingDeepLink.clear()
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

    /**
     * Sign-out with full local cleanup (Phase 3 item 4): after the
     * session ends, every user/pair-scoped preference, the Room
     * cache, note reminders (their text carries note title/body)
     * and any pending invite link are cleared, so nothing from
     * this user shows for the next account on the same phone.
     * Device preferences (theme mode, notifications, haptics, 8pm
     * reminder + its generic daily work, onboarding-done) survive
     * — see LocalDataCleanup. Cleanup runs BEFORE [onDone]
     * navigation and each step is contained: the user asked to
     * sign out, so a cleanup failure must not keep them signed in
     * on screen. Offline, LocalAuthRepository.signOut already did
     * the preference/Room part; repeating it is harmless.
     */
    fun signOut(onDone: () -> Unit) {
        viewModelScope.launch {
            runCatching { authRepository.signOut() }
            runCatching { preferencesStore.clearForSignOut() }
            runCatching { appDatabase.clearAllLocalData() }
            runCatching { reminderScheduler.cancelNoteReminders() }
            pendingDeepLink.clear()
            onDone()
        }
    }
}
