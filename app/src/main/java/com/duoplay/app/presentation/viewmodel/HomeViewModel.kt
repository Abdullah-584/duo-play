package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.core.util.ChatUnread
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
import com.duoplay.app.domain.repository.ChatRepository
import com.duoplay.app.domain.repository.DailyRepository
import com.duoplay.app.domain.repository.MatchRepository
import com.duoplay.app.domain.repository.PairingRepository
import com.duoplay.app.domain.repository.StreakRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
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
    /**
     * True while the partner's user id is in the pair's Realtime
     * presence channel (v1.19 Fix 1). False by default — online is
     * only ever claimed on real presence data, never assumed.
     */
    val partnerOnline: Boolean = false,
    /**
     * True when a partner message was sent after the last time Chat
     * was open (v1.19 Fix 1, [ChatUnread]). Drives the bell dot.
     * False when unpaired: an archived pair has no live partner to
     * hear from.
     */
    val hasUnreadChat: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val pairingRepository: PairingRepository,
    private val matchRepository: MatchRepository,
    private val streakRepository: StreakRepository,
    private val dailyRepository: DailyRepository,
    private val chatRepository: ChatRepository,
    private val preferencesStore: PreferencesStore,
) : ViewModel() {

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    /** The live presence subscription; restarted by [refresh]. */
    private var presenceJob: Job? = null

    init {
        refresh()
    }

    fun refresh() {
        presenceJob?.cancel()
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
                // Unread chat (v1.19 Fix 1): partner messages sent
                // after the watermark Chat last stored. Only for a
                // live pair — and only the 50 most recent messages
                // are needed, because any unread partner message is
                // newer than the watermark, so if none of the newest
                // 50 is one, no older message can be either.
                // Offline every message is sent as the user themself,
                // so hasUnread is false there by construction.
                val hasUnreadChat = if (activePair != null && profile != null) {
                    val lastRead = preferencesStore.getChatLastRead(activePair.id)
                    val messages = chatRepository.messages(activePair.id, 50)
                    ChatUnread.hasUnread(messages, profile.id, lastRead)
                } else {
                    false
                }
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
                        hasUnreadChat = hasUnreadChat,
                    )
                }
                startPresence(activePair?.id)
            } catch (e: Exception) {
                // A failed refresh leaves no fresh presence behind
                // either: the pill must not keep showing the previous
                // pair's online state.
                _state.update { it.copy(loading = false, error = e.message, partnerOnline = false) }
            }
        }
    }

    /**
     * (Re)starts the live partner-presence subscription for [pairId]
     * (v1.19 Fix 1). A presence failure never fails the screen: the
     * channel may refuse to join while the rest of Home works fine,
     * so the pill just reads offline. The old job is cancelled when
     * the new one takes over, so at most one presence channel is
     * open per HomeViewModel.
     */
    private fun startPresence(pairId: String?) {
        val job = viewModelScope.launch {
            if (pairId == null) {
                _state.update { it.copy(partnerOnline = false) }
                return@launch
            }
            runCatching {
                pairingRepository.observePartnerOnline(pairId).collect { online ->
                    _state.update { it.copy(partnerOnline = online) }
                }
            }.onFailure {
                _state.update { it.copy(partnerOnline = false) }
            }
        }
        presenceJob?.cancel()
        presenceJob = job
    }

    fun greeting(hour: Int): String = when (hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..20 -> "Good evening"
        else -> "Good night"
    }
}
