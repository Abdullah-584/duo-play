package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.core.util.DateUtils
import com.duoplay.app.data.local.PreferencesStore
import com.duoplay.app.domain.model.DailyChallenge
import com.duoplay.app.domain.model.DailyTask
import com.duoplay.app.domain.model.GameStats
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.HeadToHeadStats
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
import javax.inject.Inject

data class HomeUiState(
    val loading: Boolean = true,
    val profile: Profile? = null,
    val displayName: String = "",
    val pair: Pair? = null,
    /** The local partner's display name, when one was added by name. */
    val partnerDisplayName: String? = null,
    val streak: StreakInfo? = null,
    val challenge: DailyChallenge? = null,
    val tasks: List<DailyTask> = emptyList(),
    val recentMatches: List<MatchRecord> = emptyList(),
    /** Head-to-head wins/draws for the lid score bar (Phase 6). */
    val headToHead: HeadToHeadStats? = null,
    /** Per-game stats for the featured-game pick (Phase 6). */
    val perGame: Map<GameType, GameStats> = emptyMap(),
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
                // A streak/daily day is a UTC calendar date (Phase 4
                // date rule): DateUtils.todayString() is the UTC date,
                // never the device-local date.
                val today = DateUtils.todayString()
                val profile = authRepository.currentProfile()
                val pair = pairingRepository.myPair()
                // An archived pair counts as unpaired for new games, so
                // the streak (a live-pair concern) only loads for an
                // active pair. Recent matches are HISTORY, so they load
                // by pair id even for an archived pair.
                val activePair = pair?.takeIf { it.archivedAtEpochMs == null }
                val streak = activePair?.let { streakRepository.streak(it.id) }
                val challenge = dailyRepository.todayChallenge(today)
                val tasks = dailyRepository.todayTasks(today)
                val recent = pair?.let { matchRepository.recentMatches(it.id, 5) } ?: emptyList()
                // Head-to-head and per-game stats for the Phase 6 lid
                // score bar and featured-game pick. History loads by
                // pair id even for an archived pair (see recent above);
                // unpaired play reads the "local" bucket, as before.
                val statsPairId = pair?.id ?: "local"
                val headToHead = matchRepository.headToHead(statsPairId)
                val perGame = matchRepository.perGameStats(statsPairId)
                val nameOverride = preferencesStore.displayNameOverride.firstOrNull()
                val displayName = if (!nameOverride.isNullOrBlank()) nameOverride else profile?.displayName.orEmpty()
                _state.update {
                    it.copy(
                        loading = false,
                        profile = profile,
                        displayName = displayName,
                        pair = pair,
                        partnerDisplayName = pair?.playerTwoDisplayName?.takeIf { name -> name.isNotBlank() },
                        streak = streak,
                        challenge = challenge,
                        tasks = tasks,
                        recentMatches = recent,
                        headToHead = headToHead,
                        perGame = perGame,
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
