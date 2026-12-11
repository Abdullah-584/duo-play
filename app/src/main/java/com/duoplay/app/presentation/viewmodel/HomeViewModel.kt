package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.data.local.PreferencesStore
import com.duoplay.app.domain.model.DailyChallenge
import com.duoplay.app.domain.model.DailyTask
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.Pair
import com.duoplay.app.domain.model.Profile
import com.duoplay.app.domain.model.StreakInfo
import com.duoplay.app.domain.repository.AuthRepository
import com.duoplay.app.domain.repository.DailyRepository
import com.duoplay.app.domain.repository.MatchRepository
import com.duoplay.app.domain.repository.PairingRepository
import com.duoplay.app.domain.repository.StreakRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

data class HomeUiState(
    val loading: Boolean = true,
    val profile: Profile? = null,
    val displayName: String = "",
    val pair: Pair? = null,
    val streak: StreakInfo? = null,
    val challenge: DailyChallenge? = null,
    val tasks: List<DailyTask> = emptyList(),
    val recentMatches: List<MatchRecord> = emptyList(),
    val error: String? = null,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val pairingRepository: PairingRepository,
    private val matchRepository: MatchRepository,
    private val streakRepository: StreakRepository,
    private val dailyRepository: DailyRepository,
    private val preferencesStore: PreferencesStore,
) : ViewModel() {

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val today = LocalDate.now().toString()
                val profile = authRepository.currentProfile()
                val pair = pairingRepository.myPair()
                val streak = pair?.let { streakRepository.streak(it.id) }
                val challenge = dailyRepository.todayChallenge(today)
                val tasks = dailyRepository.todayTasks(today)
                val recent = pair?.let { matchRepository.recentMatches(it.id, 5) } ?: emptyList()
                val nameOverride = preferencesStore.displayNameOverride.firstOrNull()
                val displayName = if (!nameOverride.isNullOrBlank()) nameOverride else profile?.displayName.orEmpty()
                _state.update {
                    it.copy(
                        loading = false,
                        profile = profile,
                        displayName = displayName,
                        pair = pair,
                        streak = streak,
                        challenge = challenge,
                        tasks = tasks,
                        recentMatches = recent,
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.message) }
            }
        }
    }

    fun greeting(hour: Int): String = when (hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..20 -> "Good evening"
        else -> "Good night"
    }
}
