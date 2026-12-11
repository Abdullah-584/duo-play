package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.data.local.PreferencesStore
import com.duoplay.app.domain.repository.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesStore: PreferencesStore,
    private val authRepository: AuthRepository,
) : ViewModel() {

    val themeMode: StateFlow<String> = preferencesStore.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "system")

    val equippedThemeId: StateFlow<String> = preferencesStore.equippedThemeIdFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "midnight_navy")

    val notificationsEnabled: StateFlow<Boolean> = preferencesStore.notificationsEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val soundEnabled: StateFlow<Boolean> = preferencesStore.soundEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val hapticsEnabled: StateFlow<Boolean> = preferencesStore.hapticsEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val reminder8pm: StateFlow<Boolean> = preferencesStore.reminder8pm
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val onboardingDone: StateFlow<Boolean> = preferencesStore.onboardingDone
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _onlineConfigured = MutableStateFlow(false)
    val onlineConfigured: StateFlow<Boolean> = _onlineConfigured

    init {
        viewModelScope.launch {
            _onlineConfigured.value = authRepository.isConfigured()
        }
    }

    fun setThemeMode(mode: String) {
        viewModelScope.launch { preferencesStore.setThemeMode(mode) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setNotificationsEnabled(enabled) }
    }

    fun setSoundEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setSoundEnabled(enabled) }
    }

    fun setHapticsEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setHapticsEnabled(enabled) }
    }

    fun setReminder8pm(enabled: Boolean) {
        viewModelScope.launch { preferencesStore.setReminder8pm(enabled) }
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
