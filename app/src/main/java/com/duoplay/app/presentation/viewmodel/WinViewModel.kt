package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.domain.repository.PairingRepository
import com.duoplay.app.domain.repository.StreakRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Full-screen result (Phase 6, Workstream C): loads the current streak
 * for the reward card. Null when there is no active pair (local demo
 * play has no streak): the result screen then shows "No streak yet"
 * instead of a number. A failed read also leaves it null — the result
 * never blocks on the streak.
 */
@HiltViewModel
class WinViewModel @Inject constructor(
    private val pairingRepository: PairingRepository,
    private val streakRepository: StreakRepository,
) : ViewModel() {

    private val _streakDays = MutableStateFlow<Int?>(null)
    val streakDays: StateFlow<Int?> = _streakDays.asStateFlow()

    init {
        viewModelScope.launch {
            val pair = pairingRepository.myPair()?.takeIf { it.archivedAtEpochMs == null }
            _streakDays.value = pair?.let {
                runCatching { streakRepository.streak(it.id).currentDays }.getOrNull()
            }
        }
    }
}
