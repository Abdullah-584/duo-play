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
import com.duoplay.app.domain.model.ActiveMatchInvite
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.Pair
import com.duoplay.app.domain.model.Profile
import com.duoplay.app.domain.model.StreakInfo
import com.duoplay.app.domain.repository.AuthRepository
import com.duoplay.app.domain.repository.ChatRepository
import com.duoplay.app.domain.repository.DailyRepository
import com.duoplay.app.domain.repository.LiveMatchRepository
import com.duoplay.app.domain.repository.MatchRepository
import com.duoplay.app.domain.repository.PairingRepository
import com.duoplay.app.domain.repository.StreakRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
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
    /**
     * Phase 2 Home invite: the partner has an active online match
     * started recently (see
     * [LiveMatchRepository.observeActiveMatchInvite]). Null when
     * unpaired, when no such match exists, or after the user
     * dismisses that match's banner for this session.
     */
    val activeMatchInvite: ActiveMatchInvite? = null,
    val error: String? = null,
    /**
     * True when Home data could not be loaded (Phase 3 item 5):
     * screens show "Couldn't load — Retry" instead of zero/empty
     * values presented as real. Kept separate from [error] because
     * a failure's message can be null. Retry is [HomeViewModel.refresh].
     */
    val loadError: Boolean = false,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val pairingRepository: PairingRepository,
    private val matchRepository: MatchRepository,
    private val streakRepository: StreakRepository,
    private val dailyRepository: DailyRepository,
    private val chatRepository: ChatRepository,
    private val liveMatchRepository: LiveMatchRepository,
    private val preferencesStore: PreferencesStore,
) : ViewModel() {

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    /** The in-flight load; a new [refresh] supersedes the old one. */
    private var loadJob: Job? = null

    /** The live presence subscription; restarted by [refresh]. */
    private var presenceJob: Job? = null

    /** The live active-match invite subscription; restarted by [refresh]. */
    private var inviteJob: Job? = null

    /**
     * Match ids whose invite banner was dismissed this session
     * (Phase 2): session-only, never persisted — a fresh app start
     * may show the banner again if the match is still active.
     */
    private val dismissedInviteMatchIds = mutableSetOf<String>()

    init {
        refresh()
    }

    fun refresh() {
        presenceJob?.cancel()
        inviteJob?.cancel()
        // Supersede an in-flight load: without this, two refreshes
        // race and the slower (staler) one can overwrite the newer
        // result — e.g. resurrecting the previous pair after unpair.
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null, loadError = false) }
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
                // Result reads (Phase 2 item 12, owner D): failures
                // throw into the catch below, which sets the error
                // state Home already renders.
                val streak = activePair?.let { streakRepository.streak(it.id).getOrThrow() }
                val challenge = dailyRepository.todayChallenge(today)
                val tasks = dailyRepository.todayTasks(today)
                val recent = pair?.let { matchRepository.recentMatches(it.id, 5).getOrThrow() }
                    ?: emptyList()
                // Head-to-head and per-game stats for the Phase 6 lid
                // score bar and featured-game pick. History loads by
                // pair id even for an archived pair (see recent above);
                // unpaired play reads the "local" bucket, as before.
                // Online with no pair there is no history to read
                // (the "local" placeholder would fail the Result
                // read); offline the local bucket reads as before.
                val statsPairId = pair?.id
                    ?: if (authRepository.isConfigured()) null else "local"
                val headToHead = statsPairId?.let {
                    matchRepository.headToHead(it).getOrThrow()
                } ?: HeadToHeadStats()
                val perGame = statsPairId?.let {
                    matchRepository.perGameStats(it).getOrThrow()
                } ?: emptyMap()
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
                    val messages = chatRepository
                        .messagesPage(activePair.id, beforeEpochMs = null, limit = 50)
                        .getOrThrow()
                    ChatUnread.hasUnread(messages, profile.id, lastRead)
                } else {
                    false
                }
                val nameOverride = preferencesStore.displayNameOverride.firstOrNull()
                val displayName = if (!nameOverride.isNullOrBlank()) nameOverride else profile?.displayName.orEmpty()
                _state.update {
                    it.copy(
                        loading = false,
                        // No readable profile on Home is never
                        // legitimate (sign-in/onboarding create one
                        // before Home): the profile read failed or
                        // the session is gone, so flag a load error
                        // instead of showing a blank name as fact.
                        // A null PAIR stays ambiguous (genuinely
                        // unpaired vs failed read) and is not
                        // flagged — see SupabasePairingRepository.
                        loadError = profile == null,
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
                startInvite(activePair?.id)
            } catch (e: CancellationException) {
                // Superseded by a newer refresh or the ViewModel was
                // cleared: not a load failure.
                throw e
            } catch (e: Exception) {
                // A failed refresh leaves no fresh presence behind
                // either: the pill must not keep showing the previous
                // pair's online state. Values already on screen are
                // kept; loadError drives the Retry banner.
                _state.update {
                    it.copy(
                        loading = false,
                        error = e.message,
                        loadError = true,
                        partnerOnline = false,
                        activeMatchInvite = null,
                    )
                }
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
            try {
                pairingRepository.observePartnerOnline(pairId).collect { online ->
                    _state.update { it.copy(partnerOnline = online) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(partnerOnline = false) }
            }
        }
        presenceJob?.cancel()
        presenceJob = job
    }

    /**
     * (Re)starts the live active-match invite subscription for
     * [pairId] (Phase 2 item 8). Only a live pair can have an
     * invite; unpaired/archived clears it. A subscription failure
     * never fails the screen — the banner just stays hidden, like
     * the presence pill. Dismissed match ids are filtered here so
     * a dismissed banner cannot reappear on the next emission.
     */
    private fun startInvite(pairId: String?) {
        val job = viewModelScope.launch {
            if (pairId == null) {
                _state.update { it.copy(activeMatchInvite = null) }
                return@launch
            }
            try {
                liveMatchRepository.observeActiveMatchInvite(pairId).collect { invite ->
                    _state.update {
                        it.copy(
                            activeMatchInvite = invite?.takeIf { candidate ->
                                candidate.matchId !in dismissedInviteMatchIds
                            },
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(activeMatchInvite = null) }
            }
        }
        inviteJob?.cancel()
        inviteJob = job
    }

    /**
     * Dismisses the current invite banner for this session only
     * (Phase 2): the same match will not banner again until the
     * app restarts; a different match still will.
     */
    fun dismissActiveMatchInvite() {
        _state.value.activeMatchInvite?.let { invite ->
            dismissedInviteMatchIds += invite.matchId
        }
        _state.update { it.copy(activeMatchInvite = null) }
    }

    fun greeting(hour: Int): String = when (hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..20 -> "Good evening"
        else -> "Good night"
    }
}
