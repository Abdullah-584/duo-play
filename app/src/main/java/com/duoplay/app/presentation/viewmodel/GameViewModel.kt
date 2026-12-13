package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.core.util.DailyChallengeEngine
import com.duoplay.app.core.util.DateUtils
import com.duoplay.app.core.util.resolvePlayerNames
import com.duoplay.app.domain.engine.ApplyMoveResult
import com.duoplay.app.domain.engine.EconomyServerRules
import com.duoplay.app.domain.engine.HeartsEngine
import com.duoplay.app.domain.engine.MoveOutbox
import com.duoplay.app.domain.engine.MoveRejectReason
import com.duoplay.app.domain.engine.OnlineMatchRecorder
import com.duoplay.app.domain.engine.OnlineMatchSync
import com.duoplay.app.domain.engine.OnlineMatchSyncState
import com.duoplay.app.domain.engine.OnlinePlayerSlots
import com.duoplay.app.domain.engine.ServerClock
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameSession
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.LiveMove
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.domain.model.REASON_STREAK_30
import com.duoplay.app.domain.model.REASON_STREAK_7
import com.duoplay.app.data.local.PreferencesStore
import com.duoplay.app.domain.repository.AuthRepository
import com.duoplay.app.domain.repository.DailyRepository
import com.duoplay.app.domain.repository.HeartsRepository
import com.duoplay.app.domain.repository.LiveMatchRepository
import com.duoplay.app.domain.repository.MatchRepository
import com.duoplay.app.domain.repository.PairingRepository
import com.duoplay.app.domain.repository.StreakRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import kotlin.random.Random
import javax.inject.Inject

/**
 * Connection state of the live online match (Phase 2 realtime
 * reliability). OFFLINE: no online match is active. CONNECTING:
 * startOnlineMatch was called but the match id / initial moves /
 * channel subscribe are not all done — input blocked. READY: match id
 * known, initial moves applied, channel subscribed (or the poll
 * backfill is succeeding) — input allowed when it is my turn.
 * RECONNECTING: was READY, then the channel dropped or the
 * poll/backfill/send started failing — input blocked for new moves,
 * the outbox still holds already-made moves; returns to READY on
 * re-subscribe + backfill or a successful poll. ERROR: creating the
 * match failed, there is no pair, or the subscribe timed out — input
 * blocked, retry affordance.
 */
enum class OnlineConnectionState { OFFLINE, CONNECTING, READY, RECONNECTING, ERROR }

/**
 * A resumed in-progress match awaiting the player's choice (Phase 2
 * item 4): [moveCount] moves were already played. The scaffold shows
 * "Resume game in progress? (N moves played)" with Resume
 * ([GameViewModel.acceptResume]) and Start new
 * ([GameViewModel.startNewFromResume]).
 */
data class ResumeOffer(val moveCount: Int)

/**
 * Generic game view model. Holds the [GameSession] built from the navigation
 * arguments and exposes match recording plus streak updates. Screens own the
 * per-game engine state; this view model owns persistence of the result.
 *
 * Online play: [startOnlineMatch] gets the server match id (the same
 * on both phones) and subscribes to the partner's moves; [sendOnlineMove]
 * publishes a move. Incoming moves
 * are ordered through [OnlineMatchSync] and exposed in [onlineMoves]
 * (every applied move, in sequence order) and [incomingMove] (the latest
 * applied partner move). Screens apply [onlineMoves] to their engine;
 * re-applying a move already on the board is a no-op in every engine,
 * so the screen can fold the whole list on each change, which also
 * handles rejoining a match the partner already started.
 */
@HiltViewModel
class GameViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val matchRepository: MatchRepository,
    private val streakRepository: StreakRepository,
    private val pairingRepository: PairingRepository,
    private val authRepository: AuthRepository,
    private val heartsRepository: HeartsRepository,
    private val liveMatchRepository: LiveMatchRepository,
    private val dailyRepository: DailyRepository,
    private val preferencesStore: PreferencesStore,
) : ViewModel() {

    /**
     * The Haptics setting, exposed so every game screen can get a
     * settings-gated helper via `rememberGatedHaptics(hapticsEnabled)`
     * (Phase 5). Off means no haptics anywhere, in any game.
     */
    val hapticsEnabled: StateFlow<Boolean> = preferencesStore.hapticsEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val session: GameSession = run {
        val gameId = savedStateHandle.get<String>("gameId").orEmpty()
        val modeArg = savedStateHandle.get<String>("mode").orEmpty()
        val game = GameType.fromId(gameId) ?: GameType.TIC_TAC_TOE
        val mode = runCatching { GameMode.valueOf(modeArg) }.getOrDefault(GameMode.LOCAL)
        val difficultyArg = savedStateHandle.get<String>("difficulty").orEmpty()
        val difficulty = runCatching {
            com.duoplay.app.domain.model.BotDifficulty.valueOf(difficultyArg)
        }.getOrDefault(com.duoplay.app.domain.model.BotDifficulty.MEDIUM)
        val bestOf = savedStateHandle.get<Int>("bestOf") ?: 3
        GameSession(gameType = game, mode = mode, difficulty = difficulty, bestOf = bestOf)
    }

    companion object {
        /**
         * SavedStateHandle key: whether this game was already recorded.
         * The [session] arguments above are the only state the
         * SavedStateHandle used to hold, so a restored finished board
         * (see the item-9 board snapshots in the screens) re-fired
         * recordMatch and inserted a second match row for LOCAL/BOT
         * games. Restoring this flag keeps one game to one record
         * across rotation and process death.
         */
        private const val KEY_RECORDED = "duoplay_recorded"
        /**
         * SavedStateHandle key: a rematch was requested from the
         * full-screen result (Phase 6). The result screen sets this on
         * the game entry's SavedStateHandle — the same handle this
         * view model owns — and pops back to the game; the game screen
         * consumes it once (see [consumeRematchRequest]) and restarts.
         */
        private const val KEY_REMATCH_REQUESTED = "duoplay_rematch_requested"
        /**
         * SavedStateHandle key: the most recent online match id. The
         * ACTIVE online match id is deliberately NOT restored: after
         * process death [startOnlineMatch] rejoins the still-active
         * server match through get_or_create_active_match, and
         * restoring the old id as "previous" would end (abandon) that
         * match before rejoining. Only the last id is kept, so a game
         * that ends after leaving online mode still updates its start
         * row.
         */
        private const val KEY_LAST_ONLINE_MATCH_ID = "duoplay_last_online_match_id"
        /**
         * SavedStateHandle key: the match-record id for the game
         * being recorded. Generated once per finished game and kept
         * across retryRecordMatch (Phase 3, programme v2): a fresh
         * UUID per attempt meant a retry after a write that had
         * actually landed inserted a second match row and paid its
         * hearts/XP again. Cleared by resetRecorded for the rematch.
         */
        private const val KEY_PENDING_RECORD_ID = "duoplay_pending_record_id"
    }

    private val _onlineConfigured = MutableStateFlow(false)
    val onlineConfigured: StateFlow<Boolean> = _onlineConfigured.asStateFlow()

    private val _recorded = MutableStateFlow(false)
    val recorded: StateFlow<Boolean> = _recorded.asStateFlow()

    /**
     * Error from the last match-result write, if it failed (Phase 4
     * item 1). The game screens show it with a retry action; see
     * [retryRecordMatch]. Null when the last write succeeded or no
     * game has been recorded yet.
     */
    private val _recordError = MutableStateFlow<String?>(null)
    val recordError: StateFlow<String?> = _recordError.asStateFlow()

    /**
     * XP the last recorded match banked for this device's user (v1.19,
     * Fix 2): the real value award_match_xp returned, shown by the
     * Win screen as "+N XP gained". Null until the award lands (the
     * rpc runs after the result write) or when the award failed — the
     * Win screen then shows no XP card rather than an invented
     * number. Reset with [resetRecorded] so a rematch never shows
     * the previous game's XP.
     */
    private val _lastMatchXpGained = MutableStateFlow<Int?>(null)
    val lastMatchXpGained: StateFlow<Int?> = _lastMatchXpGained.asStateFlow()

    /** Args of the last [recordMatch] call, kept so a failed write can be retried. */
    private var lastRecordArgs: Triple<PlayerId?, Int, Int>? = null

    // Live online match state. Only meaningful while an online match is
    // active (between startOnlineMatch and stopOnlineMatch).
    private val _onlineConnection = MutableStateFlow(OnlineConnectionState.OFFLINE)
    val onlineConnection: StateFlow<OnlineConnectionState> = _onlineConnection.asStateFlow()

    private val _onlineMoves = MutableStateFlow<List<LiveMove>>(emptyList())
    val onlineMoves: StateFlow<List<LiveMove>> = _onlineMoves.asStateFlow()

    private val _incomingMove = MutableStateFlow<LiveMove?>(null)
    val incomingMove: StateFlow<LiveMove?> = _incomingMove.asStateFlow()

    private val _onlineSyncState = MutableStateFlow(OnlineMatchSyncState())
    val onlineSyncState: StateFlow<OnlineMatchSyncState> = _onlineSyncState.asStateFlow()

    /** This device's player slot in the active online match (ONE by default). */
    private val _onlinePlayerSlot = MutableStateFlow(PlayerId.ONE)
    val onlinePlayerSlot: StateFlow<PlayerId> = _onlinePlayerSlot.asStateFlow()

    /**
     * The SERVER match id of the active online match (null when no
     * online match is active). This is the id
     * [LiveMatchRepository.createOnlineMatch] returned — the single
     * active match for this pair+game, the same on both phones — and
     * it is the id screens must use for seed derivation
     * ([OnlineSetup.seedForMatch]) and setup-sent gating. It is NOT
     * the client-generated id the screen's onlineRecord() carried:
     * that id is only a template (pair + game) and is ignored once the
     * server answers. On a rematch the old id is replaced here only
     * after the old match has been ended (see [startOnlineMatch]).
     */
    private val _onlineMatchIdFlow = MutableStateFlow<String?>(null)
    val onlineMatchId: StateFlow<String?> = _onlineMatchIdFlow.asStateFlow()

    /**
     * True when this device is to move in the active online match.
     * Defaults false and stopOnlineMatch resets it to false: before
     * the match is READY it is never this device's turn, whatever the
     * parity would say (the old default-true let taps through while
     * the match was still loading and the boards diverged).
     */
    private val _onlineIsMyTurn = MutableStateFlow(false)
    val onlineIsMyTurn: StateFlow<Boolean> = _onlineIsMyTurn.asStateFlow()

    /**
     * True when the active online match uses the flexible turn mode
     * (set with [setOnlineTurnMode] before [startOnlineMatch]). In
     * flexible mode the screen owns the turn from its engine state and
     * publishes it with [setOnlineTurn]; parity never drives
     * [onlineIsMyTurn]. False is the strict mode Tic Tac Toe uses.
     */
    private val _onlineFlexibleTurn = MutableStateFlow(false)
    val onlineFlexibleTurn: StateFlow<Boolean> = _onlineFlexibleTurn.asStateFlow()

    /** Backing flag for [onlineFlexibleTurn]; read on the caller's thread. */
    private var onlineFlexibleTurnMode: Boolean = false

    /**
     * Moves drawn locally but not yet accepted by the server: the
     * outbox queue plus any moves made before the match id existed.
     * The scaffold shows a "Not sent yet…" indicator while this is
     * above zero. Moves are never silently dropped — see
     * [sendOnlineMove].
     */
    private val _pendingMoveCount = MutableStateFlow(0)
    val pendingMoveCount: StateFlow<Int> = _pendingMoveCount.asStateFlow()

    /** Set when a resumed match with moves is rejoined; see [ResumeOffer]. */
    private val _resumeOffer = MutableStateFlow<ResumeOffer?>(null)
    val resumeOffer: StateFlow<ResumeOffer?> = _resumeOffer.asStateFlow()

    /**
     * True while the partner is present in this match's presence
     * channel (in the game screen, not just in the app). False until
     * presence data arrives and whenever no online match is active.
     * On one shared phone (local repository) it is true.
     */
    private val _partnerInGame = MutableStateFlow(false)
    val partnerInGame: StateFlow<Boolean> = _partnerInGame.asStateFlow()

    /** Display names for the two slots, resolved from the profile + pair (see resolvePlayerNames). */
    private val _playerOneName = MutableStateFlow("Player One")
    val playerOneName: StateFlow<String> = _playerOneName.asStateFlow()

    private val _playerTwoName = MutableStateFlow("Player Two")
    val playerTwoName: StateFlow<String> = _playerTwoName.asStateFlow()

    /** The active online match id (same value as [onlineMatchId], kept
     * as a plain var for the synchronous reads in [sendOnlineMove] and
     * [recordMatch]). Named differently from the [StateFlow] on
     * purpose: two members cannot share a name. */
    private var activeOnlineMatchId: String? = null
    /** Id of the most recent online match, kept after it stops so a game
     * that ends after leaving online mode still updates its start row
     * instead of inserting a second row. Replaced on every new match. */
    private var lastOnlineMatchId: String? = null
    // Online-match ids. Empty until startOnlineMatch fills them in with
    // the real pair / profile ids; never the old "player_one" /
    // "player_two" stand-ins, which the Supabase guards reject.
    private var onlinePairId: String = ""
    private var myOnlinePlayerId: String = ""
    private var startingOnlinePlayerId: String = ""
    /** The player who does not start (slot TWO while slot ONE starts).
     * The odd-sequence player in strict games — derived from the
     * STARTING player, never from "my partner" (see
     * [OnlinePlayerSlots.expectedPlayerForSequence] and
     * [expectedPlayerFor]): on the joiner's phone "my partner" is
     * player ONE, which used to make the joiner's own moves reject as
     * wrong-player. */
    private var nonStartingOnlinePlayerId: String = ""
    private var onlinePlayerOneId: String = ""
    private var onlinePlayerTwoId: String = ""
    private var onlineCollectJob: Job? = null
    private var onlinePollJob: Job? = null
    private var onlinePresenceJob: Job? = null
    private var outboxRetryJob: Job? = null

    /**
     * The in-flight recordMatch write (Phase 2 item 5).
     * [startOnlineMatch] joins it before creating a rematch match, so
     * the finish of the old game always lands before the new match is
     * created (the old slot-one-only write could be dropped when slot
     * two rematched first).
     */
    private var pendingFinish: Job? = null

    /** Unsent moves for the active match, FIFO with backoff. Survives
     * stopOnlineMatch so rejoining the same match still delivers a
     * move drawn before leaving; pruned to the new match on start. */
    private val moveOutbox = MoveOutbox()

    /** Wakes the outbox retry loop out of its backoff sleep on a
     * flush trigger (READY / foreground / network return). */
    private val outboxWake = Channel<Unit>(Channel.CONFLATED)

    /** One move drawn before the match id existed. */
    private data class PendingPreMatchMove(
        val moveJson: String,
        val sequence: Int,
        val playerSlot: PlayerId?,
    )

    /** Moves drawn while CONNECTING (no match id yet), flushed on READY. */
    private val pendingPreMatchMoves = mutableListOf<PendingPreMatchMove>()

    /** Template of the last startOnlineMatch call, for startNewFromResume. */
    private var lastOnlineRecord: MatchRecord? = null

    /** Bumped on every start/stop so callbacks and jobs from a
     * superseded match can never touch the current match's state. */
    private var onlineGeneration: Int = 0

    /** Consecutive poll/backfill failures; RECONNECTING after 2. */
    private var consecutivePollFailures: Int = 0

    /** Scaffold lifecycle: polling pauses while backgrounded. */
    private var isForeground: Boolean = true

    /** Server-corrected clock for online timers; see [serverNowMs]. */
    private val serverClock = ServerClock()
    init {
        // Rotation / process-death restore (Phase 4 item 9): a game
        // recorded before the process died stays recorded, so a
        // restored finished board cannot record the same game twice.
        _recorded.value = savedStateHandle.get<Boolean>(KEY_RECORDED) ?: false
        lastOnlineMatchId = savedStateHandle.get<String>(KEY_LAST_ONLINE_MATCH_ID)
        viewModelScope.launch {
            _onlineConfigured.value = authRepository.isConfigured()
            val names = resolvePlayerNames(
                authRepository.currentProfile(),
                pairingRepository.myPair(),
            )
            _playerOneName.value = names.playerOne
            _playerTwoName.value = names.playerTwo
        }
    }

    /** Call on rematch so the next finished game is recorded too. */
    fun resetRecorded() {
        _recorded.value = false
        savedStateHandle[KEY_RECORDED] = false
        savedStateHandle.remove<String>(KEY_PENDING_RECORD_ID)
        _recordError.value = null
        _lastMatchXpGained.value = null
    }

    /**
     * Called by the full-screen result screen when the user picks
     * Rematch there: the game screen consumes the flag on return and
     * restarts (the old EndGameDialog's Rematch did this inline).
     * The flag is a StateFlow (not just a SavedStateHandle read) so
     * the game screens can decide at composition time — whether the
     * finished board they just restored is a rematch return, in which
     * case the result navigation and the series-score increment must
     * both be skipped — instead of racing two effects against each
     * other. It survives process death through the SavedStateHandle.
     */
    private val _rematchRequested = MutableStateFlow(
        savedStateHandle.get<Boolean>(KEY_REMATCH_REQUESTED) ?: false,
    )
    val rematchRequested: StateFlow<Boolean> = _rematchRequested.asStateFlow()

    fun requestRematch() {
        savedStateHandle[KEY_REMATCH_REQUESTED] = true
        _rematchRequested.value = true
    }

    /** Clears the rematch flag after the game screen has restarted. */
    fun clearRematchRequest() {
        savedStateHandle[KEY_REMATCH_REQUESTED] = false
        _rematchRequested.value = false
    }

    /** Clears a match-result write error (e.g. after the user dismisses it). */
    fun clearRecordError() {
        _recordError.value = null
    }

    /**
     * Retries the last match-result write after it failed (see
     * [recordError]). Safe to call: a failed write never reached the
     * hearts, streak or daily steps (they run after the write), and
     * the daily/streak steps are idempotent per day, so re-running the
     * whole record cannot double-award. Does nothing when there is no
     * failed write to retry.
     */
    fun retryRecordMatch() {
        val args = lastRecordArgs ?: return
        _recordError.value = null
        _recorded.value = false
        savedStateHandle[KEY_RECORDED] = false
        recordMatch(args.first, args.second, args.third)
    }

    /**
     * Selects the online turn mode for the next match. Call before
     * [startOnlineMatch], which preserves the mode across its internal
     * stop; [stopOnlineMatch] resets it to strict.
     * `flexible = false` (the default) is strict mode: turns alternate
     * by sequence parity and [onlineIsMyTurn] is driven by parity.
     * `flexible = true` is flexible mode, for games where one player
     * can move twice in a row (Dots and Boxes extra turns, Memory Match
     * keeping the turn on a match, Battleship hits, Checkers multi-jumps,
     * Reversi passes): [sendOnlineMove] accepts the mover's player slot
     * with no parity rejection, incoming moves apply through the
     * unordered sync variant, and [onlineIsMyTurn] is published by the
     * screen with [setOnlineTurn] instead of parity.
     */
    fun setOnlineTurnMode(flexible: Boolean) {
        onlineFlexibleTurnMode = flexible
        _onlineFlexibleTurn.value = flexible
    }

    /**
     * Publishes whose turn it is in flexible mode (see
     * [setOnlineTurnMode]). The screen calls this after folding
     * [onlineMoves] through its engine, with true when the engine's
     * current player is this device's player slot. Ignored in strict
     * mode, where parity owns the turn. In flexible mode this is the
     * only writer of [onlineIsMyTurn] apart from the stop reset.
     */
    fun setOnlineTurn(isMyTurn: Boolean) {
        if (onlineFlexibleTurnMode) {
            _onlineIsMyTurn.value = isMyTurn
        }
    }

    /**
     * Starts an online match: asks the server for the match — the
     * single active match for this pair+game, the same id on both
     * phones — then subscribes to the partner's moves. [record] is
     * only a template (pair id, game type, mode); its client-generated
     * id is ignored. The connection state is CONNECTING from this call
     * until the repository reports the initial moves applied and the
     * channel subscribed, then READY. When the server rejoins an
     * in-progress match with moves, [resumeOffer] is set so the
     * player can resume or start new. The finished result is written
     * into this same row by [recordMatch] when the game ends.
     *
     * Any previous online match is stopped first (unsubscribe only —
     * leaving no longer abandons the match for the partner), and a
     * still-running [recordMatch] finish is AWAITED before the new
     * match is created, so a rematch can never race the old game's
     * result write.
     *
     * Refuses to start when Supabase is configured but there is no
     * pair or no profile: an online match needs real ids, and starting
     * one with placeholder ids would send them to Supabase (the
     * Supabase guards reject them). The connection state becomes
     * ERROR and the screen shows the pairing prompt instead. Offline,
     * online mode on one shared phone works without a pair (the local
     * repository), so no refusal applies there.
     */
    fun startOnlineMatch(record: MatchRecord) {
        startOnlineMatchInternal(record, startNew = false)
    }

    /** Resume half of the resume offer: keep the rejoined match. */
    fun acceptResume() {
        _resumeOffer.value = null
    }

    /**
     * Start-new half of the resume offer: abandons the resumed match
     * server-side (start_new_match) and restarts with a fresh match,
     * resetting sync/moves. The screen must also reset its board —
     * [onlineMatchId] changes, which is its signal.
     */
    fun startNewFromResume() {
        _resumeOffer.value = null
        val record = lastOnlineRecord ?: return
        startOnlineMatchInternal(record, startNew = true)
    }

    private fun startOnlineMatchInternal(record: MatchRecord, startNew: Boolean) {
        // stopOnlineMatch resets the turn mode, so preserve the mode the
        // screen selected with setOnlineTurnMode before this call.
        val flexible = onlineFlexibleTurnMode
        lastOnlineRecord = record
        // Moves drawn during CONNECTING (no match id yet) belong to
        // this attempt: keep them across the internal stop so a
        // retry-start cannot silently drop a drawn move. They flush
        // on READY; a plain stopOnlineMatch (leaving) clears them.
        val pendingBeforeStop = pendingPreMatchMoves.toList()
        stopOnlineMatch()
        pendingPreMatchMoves.addAll(pendingBeforeStop)
        refreshPendingMoveCount()
        onlineFlexibleTurnMode = flexible
        _onlineFlexibleTurn.value = flexible
        val generation = ++onlineGeneration
        _onlineConnection.value = OnlineConnectionState.CONNECTING
        _onlineIsMyTurn.value = false
        viewModelScope.launch {
            // A rematch must not create the new match before the old
            // game's finish lands (Phase 2 item 5).
            pendingFinish?.join()
            if (generation != onlineGeneration) return@launch
            val pair = pairingRepository.myPair()
            // An archived pair counts as unpaired for new games (see
            // PairingRepository.unpair): no new online match may start
            // under it. Its history is still readable by pair id, but
            // that is the history screens' job, not this one.
            val activePair = pair?.takeIf { it.archivedAtEpochMs == null }
            val profile = authRepository.currentProfile()
            if (generation != onlineGeneration) return@launch
            if (authRepository.isConfigured() && (activePair == null || profile == null)) {
                _onlineConnection.value = OnlineConnectionState.ERROR
                return@launch
            }
            onlinePairId = activePair?.id ?: "local"
            myOnlinePlayerId = profile?.id ?: "ONE"
            onlinePlayerOneId = activePair?.playerOneId?.takeIf { it.isNotEmpty() } ?: profile?.id ?: "ONE"
            onlinePlayerTwoId = activePair?.playerTwoId?.takeIf { it.isNotEmpty() } ?: "TWO"
            startingOnlinePlayerId = onlinePlayerOneId
            nonStartingOnlinePlayerId = OnlinePlayerSlots.otherPlayerId(
                startingOnlinePlayerId, onlinePlayerOneId, onlinePlayerTwoId,
            )
            _onlinePlayerSlot.value = OnlinePlayerSlots.slotForPlayer(
                myOnlinePlayerId, onlinePlayerOneId, onlinePlayerTwoId,
            )
            val effectiveRecord = record.copy(pairId = onlinePairId, mode = GameMode.ONLINE)
            // The server owns the match id now. This is the id moves,
            // the seed and the result all use — never record.id.
            val info = if (startNew) {
                liveMatchRepository.startNewOnlineMatch(effectiveRecord).getOrNull()
            } else {
                liveMatchRepository.createOnlineMatch(effectiveRecord).getOrNull()
            }
            if (generation != onlineGeneration) return@launch
            if (info == null) {
                _onlineConnection.value = OnlineConnectionState.ERROR
                return@launch
            }
            val serverMatchId = info.matchId
            activeOnlineMatchId = serverMatchId
            lastOnlineMatchId = serverMatchId
            savedStateHandle[KEY_LAST_ONLINE_MATCH_ID] = serverMatchId
            _onlineMatchIdFlow.value = serverMatchId
            _onlineSyncState.value = OnlineMatchSyncState()
            _onlineMoves.value = emptyList()
            _incomingMove.value = null
            _resumeOffer.value = if (info.resumed && info.moveCount > 0) {
                ResumeOffer(info.moveCount)
            } else {
                null
            }
            // A move queued for a different (finished/abandoned) match
            // can never land there and would block this match's moves
            // as outbox head; moves queued for THIS match (drawn
            // before leaving, then rejoined) are kept and flushed.
            moveOutbox.retainOnlyMatch(serverMatchId)
            refreshPendingMoveCount()
            consecutivePollFailures = 0
            refreshOnlineTurn()
            fetchServerClock()
            onlineCollectJob = viewModelScope.launch {
                var everReady = false
                try {
                    liveMatchRepository.observeMoves(
                        serverMatchId,
                        onSubscribed = {
                            if (generation == onlineGeneration) {
                                everReady = true
                                _onlineConnection.value = OnlineConnectionState.READY
                                flushPendingPreMatchMoves()
                                flushOutbox(force = true)
                            }
                        },
                        onDisconnected = {
                            if (generation == onlineGeneration &&
                                _onlineConnection.value == OnlineConnectionState.READY
                            ) {
                                _onlineConnection.value = OnlineConnectionState.RECONNECTING
                            }
                        },
                    ).collect { move ->
                        if (generation == onlineGeneration) applyRemoteMove(move)
                    }
                    // The live feed ended without an error while the
                    // match is still active. Before READY that is a
                    // failed start (ERROR); after READY the poll keeps
                    // repairing, so it is RECONNECTING, not a dead end.
                    if (generation == onlineGeneration) {
                        _onlineConnection.value = if (everReady) {
                            OnlineConnectionState.RECONNECTING
                        } else {
                            OnlineConnectionState.ERROR
                        }
                    }
                } catch (e: CancellationException) {
                    // The match was stopped (stopOnlineMatch cancels
                    // this job): not an error, rethrow so the job ends
                    // cancelled and the state set by stopOnlineMatch
                    // (OFFLINE) stands.
                    throw e
                } catch (e: Exception) {
                    // Subscribe failure / timeout / initial-read failure
                    // from the repository. Same everReady split as
                    // above; the generation guard keeps a superseded
                    // job from overwriting the new match's state.
                    if (generation == onlineGeneration) {
                        _onlineConnection.value = if (everReady) {
                            OnlineConnectionState.RECONNECTING
                        } else {
                            OnlineConnectionState.ERROR
                        }
                    }
                }
            }
            val partnerId = OnlinePlayerSlots.otherPlayerId(
                myOnlinePlayerId, onlinePlayerOneId, onlinePlayerTwoId,
            )
            onlinePresenceJob = viewModelScope.launch {
                try {
                    liveMatchRepository.observeMatchPresence(serverMatchId, partnerId)
                        .collect { present ->
                            if (generation == onlineGeneration) {
                                _partnerInGame.value = present
                            }
                        }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Presence is advisory ("Partner is here"); a failed
                    // presence channel must not break the match.
                    if (generation == onlineGeneration) _partnerInGame.value = false
                }
            }
            onlinePollJob = viewModelScope.launch { pollLoop(generation, serverMatchId) }
        }
    }

    /**
     * Poll/backfill loop (Phase 2 item 7): every 4s ± 1s jitter while
     * the match is active, but only when a partner move is actually
     * expected — strict mode while it is not my turn, flexible mode
     * always while READY/RECONNECTING — or while a sequence gap is
     * buffered. A missed realtime event while the socket stays up is
     * repaired here instead of never. Two consecutive failures flip
     * READY to RECONNECTING; a success flips back. Pauses while
     * backgrounded (see [setForeground]).
     */
    private suspend fun pollLoop(generation: Int, matchId: String) {
        while (generation == onlineGeneration) {
            delay(3_000L + Random.nextLong(2_000L))
            if (generation != onlineGeneration) return
            if (!isForeground) continue
            val connection = _onlineConnection.value
            if (connection != OnlineConnectionState.READY &&
                connection != OnlineConnectionState.RECONNECTING
            ) {
                continue
            }
            val gapBuffered = _onlineSyncState.value.bufferedMoves.isNotEmpty()
            val waitingForPartner = onlineFlexibleTurnMode || !_onlineIsMyTurn.value
            if (!gapBuffered && !waitingForPartner) continue
            backfill(generation, matchId)
        }
    }

    /**
     * One range backfill: moves after the last applied sequence,
     * fed through [applyRemoteMove] (dedupe/order live there).
     * Shared by the poll loop, foreground return and network return.
     */
    private suspend fun backfill(generation: Int, matchId: String) {
        val afterSequence = _onlineSyncState.value.expectedSequence - 1
        val result = liveMatchRepository.movesSince(matchId, afterSequence)
        if (generation != onlineGeneration) return
        result.onSuccess { moves ->
            consecutivePollFailures = 0
            for (move in moves) applyRemoteMove(move)
            if (_onlineConnection.value == OnlineConnectionState.RECONNECTING) {
                _onlineConnection.value = OnlineConnectionState.READY
            }
        }.onFailure {
            consecutivePollFailures += 1
            if (consecutivePollFailures >= 2 &&
                _onlineConnection.value == OnlineConnectionState.READY
            ) {
                _onlineConnection.value = OnlineConnectionState.RECONNECTING
            }
        }
    }

    /**
     * Scaffold lifecycle hook (Phase 2 item 7): returning to the
     * foreground backfills immediately and flushes the outbox instead
     * of waiting for the next poll tick or backoff expiry.
     */
    fun setForeground(foreground: Boolean) {
        isForeground = foreground
        if (foreground) {
            val matchId = activeOnlineMatchId ?: return
            val generation = onlineGeneration
            viewModelScope.launch { backfill(generation, matchId) }
            flushOutbox(force = true)
        }
    }

    /**
     * Connectivity hook (Phase 2 item 7): the scaffold's
     * ConnectivityManager callback calls this when a network returns;
     * backfill + outbox flush run immediately.
     */
    fun onNetworkAvailable() {
        val matchId = activeOnlineMatchId ?: return
        val generation = onlineGeneration
        viewModelScope.launch { backfill(generation, matchId) }
        flushOutbox(force = true)
    }

    /** Fetches server time once per match start for [serverNowMs]. */
    private fun fetchServerClock() {
        viewModelScope.launch {
            val sentAtMs = System.currentTimeMillis()
            liveMatchRepository.serverTimeMs().onSuccess { serverMs ->
                serverClock.update(serverMs, sentAtMs, System.currentTimeMillis())
            }
        }
    }

    /**
     * Server-corrected epoch ms for online timers (Phase 2 item 9):
     * the device clock plus the offset measured at match start.
     * Before the fetch lands (or offline, where the local repository
     * answers with the device clock) this is the device clock.
     */
    fun serverNowMs(): Long = serverClock.nowMs(System.currentTimeMillis())

    private fun refreshPendingMoveCount() {
        _pendingMoveCount.value = moveOutbox.pendingCount + pendingPreMatchMoves.size
    }

    /** Flush trigger: make the head due now (when [force]) and ensure
     * the retry loop is running; wakes it if it is sleeping. */
    private fun flushOutbox(force: Boolean = false) {
        if (force) moveOutbox.makeHeadDueNow()
        outboxWake.trySend(Unit)
        if (outboxRetryJob?.isActive == true) return
        if (moveOutbox.isEmpty) return
        outboxRetryJob = viewModelScope.launch { outboxLoop() }
    }

    /**
     * Outbox retry loop (Phase 2 item 2): sends the head move, and
     * only the head, until the queue drains. A failure records the
     * backoff (1s/2s/5s cap), flips READY to RECONNECTING, and sleeps
     * until the head is due or a flush trigger wakes it. A success —
     * including the server's 'duplicate' answer, which the repository
     * already maps to success — removes the head and flips
     * RECONNECTING back to READY. The loop ends when the queue is
     * empty; the next enqueue starts it again.
     */
    private suspend fun outboxLoop() {
        while (!moveOutbox.isEmpty) {
            val head = moveOutbox.peek() ?: continue
            val waitMs = (moveOutbox.nextRetryAtMs() ?: 0L) - System.currentTimeMillis()
            if (waitMs > 0) {
                withTimeoutOrNull(waitMs) { outboxWake.receive() }
                continue
            }
            val result = liveMatchRepository.sendMove(head)
            if (result.isSuccess) {
                moveOutbox.markSent(head.id)
                refreshPendingMoveCount()
                if (activeOnlineMatchId != null &&
                    _onlineConnection.value == OnlineConnectionState.RECONNECTING
                ) {
                    _onlineConnection.value = OnlineConnectionState.READY
                }
            } else {
                moveOutbox.recordFailure(head.id, System.currentTimeMillis())
                if (_onlineConnection.value == OnlineConnectionState.READY) {
                    _onlineConnection.value = OnlineConnectionState.RECONNECTING
                }
            }
        }
        refreshPendingMoveCount()
    }

    /** Sends moves drawn before the match id existed, in tap order.
     * Runs on READY, when the sync state already holds the initial
     * moves, so sequence collisions resolve through the normal
     * stale-retry in [sendOnlineMove]. */
    private fun flushPendingPreMatchMoves() {
        if (pendingPreMatchMoves.isEmpty()) return
        val pending = pendingPreMatchMoves.toList()
        pendingPreMatchMoves.clear()
        refreshPendingMoveCount()
        for (move in pending) {
            sendOnlineMove(move.moveJson, move.sequence, move.playerSlot)
        }
    }

    /**
     * Stops the active online match: unsubscribes only. Leaving a
     * game no longer abandons the match for both players (Phase 2
     * item 4) — abandonment happens via the server's 6-hour rule,
     * start_new_match, or a rematch after finish. Safe to call when
     * no online match is active. The server id is cleared here;
     * [lastOnlineMatchId] is kept so a game that ends after leaving
     * online mode still finishes its start row instead of inserting a
     * second row. Unsent outbox moves are kept for a possible rejoin
     * of the same match (pruned on the next start if it differs).
     */
    fun stopOnlineMatch() {
        onlineGeneration += 1
        onlineCollectJob?.cancel()
        onlineCollectJob = null
        onlinePollJob?.cancel()
        onlinePollJob = null
        onlinePresenceJob?.cancel()
        onlinePresenceJob = null
        outboxRetryJob?.cancel()
        outboxRetryJob = null
        activeOnlineMatchId = null
        _onlineMatchIdFlow.value = null
        onlineFlexibleTurnMode = false
        _onlineFlexibleTurn.value = false
        _onlineConnection.value = OnlineConnectionState.OFFLINE
        _onlineSyncState.value = OnlineMatchSyncState()
        _onlineMoves.value = emptyList()
        _incomingMove.value = null
        _onlineIsMyTurn.value = false
        _partnerInGame.value = false
        _resumeOffer.value = null
        pendingPreMatchMoves.clear()
        refreshPendingMoveCount()
    }

    /** The sequence number the next move must carry. */
    fun nextOnlineSequence(): Int =
        OnlineMatchSync.nextSequence(_onlineSyncState.value)

    /**
     * Feeds one locally-made move into the sync state, using the
     * expected player for its sequence (strict mode) or the mover
     * itself (flexible mode). Shared by [sendOnlineMove] and its
     * one-time stale-sequence retry.
     */
    private fun applyLocalMove(move: LiveMove, playerId: String): ApplyMoveResult =
        if (onlineFlexibleTurnMode) {
            OnlineMatchSync.applyIncoming(
                _onlineSyncState.value,
                move,
                playerId,
                enforceTurn = false,
            )
        } else {
            OnlineMatchSync.applyIncoming(
                _onlineSyncState.value,
                move,
                expectedPlayerFor(move.sequence),
            )
        }

    /**
     * Publishes one move in the active online match. The move is applied
     * to the local sync state first (so the turn flips immediately) and
     * then queued in the outbox, which sends it FIFO with backoff
     * retry — a failed send is never a lost move. When no match id
     * exists yet (still CONNECTING, or create failed) the move is held
     * in a pending list and flushed on READY instead of being
     * silently dropped while the screen has already drawn it. When
     * a gap is open the move is buffered locally and still sent, so it
     * applies on both sides once the missing move arrives. A move that
     * is not this player's turn is rejected and never sent.
     * [playerSlot] is the player who made the move — the engine's
     * current player at tap time. It defaults to this device's slot;
     * pass the engine's turn explicitly when both players share one
     * device (local online mode with no Supabase keys), where the
     * device has no single player identity.
     *
     * In flexible mode (see [setOnlineTurnMode]) the mover's own slot
     * is the expected player and no parity rejection applies, so the
     * same player may move twice in a row; the screen publishes the
     * resulting turn with [setOnlineTurn] after folding the move.
     */
    fun sendOnlineMove(moveJson: String, sequence: Int, playerSlot: PlayerId? = null) {
        val matchId = activeOnlineMatchId
        if (matchId == null) {
            pendingPreMatchMoves.add(PendingPreMatchMove(moveJson, sequence, playerSlot))
            refreshPendingMoveCount()
            return
        }
        val slot = playerSlot ?: _onlinePlayerSlot.value
        val playerId = if (slot == PlayerId.ONE) onlinePlayerOneId else onlinePlayerTwoId
        var move = LiveMove(
            id = UUID.randomUUID().toString(),
            matchId = matchId,
            pairId = onlinePairId,
            playerId = playerId,
            moveJson = moveJson,
            sequence = sequence,
            createdAtEpochMs = System.currentTimeMillis(),
        )
        var result = applyLocalMove(move, playerId)
        if (result is ApplyMoveResult.Rejected && result.reason == MoveRejectReason.STALE) {
            // Collision: a partner move landed between the tap and this
            // send, so this sequence is already taken and the move would
            // otherwise be lost (the screen already applied it locally).
            // Retry once with the fresh sequence and the same move id:
            // in strict mode the retry still fails as WRONG_PLAYER when
            // it is not this player's turn, so it can never move out of
            // turn; in flexible mode the mover is always expected.
            move = move.copy(sequence = OnlineMatchSync.nextSequence(_onlineSyncState.value))
            result = applyLocalMove(move, playerId)
        }
        when (result) {
            is ApplyMoveResult.Accepted -> {
                _onlineSyncState.value = result.state
                _onlineMoves.value = _onlineMoves.value + result.applied
                val partnerApplied = result.applied.filter { it.playerId != playerId }
                if (partnerApplied.isNotEmpty()) {
                    _incomingMove.value = partnerApplied.last()
                }
                refreshOnlineTurn()
            }
            is ApplyMoveResult.Buffered -> {
                // A gap before this move is still missing (the partner's
                // move has not arrived yet). The move is held locally and
                // is still sent, so the partner has it when the gap fills
                // and the buffered move applies on both sides.
                _onlineSyncState.value = result.state
            }
            is ApplyMoveResult.Rejected -> return
        }
        // Accepted or buffered: the move is drawn, so it must reach
        // the partner. The outbox sends FIFO with backoff and treats
        // the server's duplicate answer as success.
        moveOutbox.enqueue(move)
        refreshPendingMoveCount()
        flushOutbox()
    }

    /**
     * Feeds one move from the repository into the sync state. Own
     * moves go through the sync too: the echo of a move applied at
     * send time is rejected as a duplicate by id, while on a rejoin
     * the stored own moves are accepted in order so the board rebuilds
     * exactly (skipping them used to leave the partner's next move
     * buffered behind a gap that never filled). Accepted moves are
     * appended to [onlineMoves]; the latest partner move becomes
     * [incomingMove]; out-of-order moves are buffered by the sync
     * state and surface when the gap fills.
     */
    private fun applyRemoteMove(move: LiveMove) {
        val result = if (onlineFlexibleTurnMode) {
            OnlineMatchSync.applyIncoming(
                _onlineSyncState.value,
                move,
                move.playerId,
                enforceTurn = false,
            )
        } else {
            OnlineMatchSync.applyIncoming(
                _onlineSyncState.value,
                move,
                expectedPlayerFor(move.sequence),
            )
        }
        when (result) {
            is ApplyMoveResult.Accepted -> {
                _onlineSyncState.value = result.state
                _onlineMoves.value = _onlineMoves.value + result.applied
                val partnerApplied = result.applied.filter { it.playerId != myOnlinePlayerId }
                if (partnerApplied.isNotEmpty()) {
                    _incomingMove.value = partnerApplied.last()
                }
                refreshOnlineTurn()
            }
            is ApplyMoveResult.Buffered -> {
                _onlineSyncState.value = result.state
            }
            is ApplyMoveResult.Rejected -> {
                // Simultaneous-collision twin (flexible mode only): both
                // devices picked the same sequence at the same moment, so
                // this partner move arrived stale even though it was never
                // seen. Accept it into the move list so replay-from-fresh
                // screens fold it; the sync state is untouched, so
                // ordering and dedupe guarantees still hold. A genuinely
                // duplicate move (id already seen) is not accepted.
                if (onlineFlexibleTurnMode && result.reason == MoveRejectReason.STALE &&
                    OnlineMatchSync.isUnseenStaleMove(_onlineSyncState.value, move) &&
                    _onlineMoves.value.none { it.id == move.id }
                ) {
                    _onlineMoves.value = _onlineMoves.value + move
                    _incomingMove.value = move
                }
            }
        }
    }

    /**
     * The player whose turn it is for [sequence]. Turns alternate from
     * the starting player (player one), so even sequences belong to the
     * starting player and odd sequences to the other player. The other
     * player is the non-starting player — NOT "my partner": on the
     * joiner's phone the partner is player one, and using it here made
     * the joiner's own moves reject as wrong-player (see
     * [OnlinePlayerSlots]). This must match the engine's turn order, or
     * moves are rejected as wrong-player.
     */
    private fun expectedPlayerFor(sequence: Int): String =
        OnlinePlayerSlots.expectedPlayerForSequence(
            sequence, startingOnlinePlayerId, nonStartingOnlinePlayerId,
        )

    private fun refreshOnlineTurn() {
        if (onlineFlexibleTurnMode) return
        _onlineIsMyTurn.value = OnlineMatchSync.isMyTurn(
            _onlineSyncState.value,
            myOnlinePlayerId,
            startingOnlinePlayerId,
        )
    }

    /**
     * Records a finished match, awards hearts to the players and marks
     * today as played for the streak. Safe to call once per game; repeated
     * calls are ignored. Hearts failures never break match recording: every
     * hearts call is wrapped in runCatching.
     *
     * Finish flow (Phase 2 item 5): in ONLINE mode BOTH phones call
     * finishOnlineMatch (finish_match). The server is idempotent —
     * the first finisher writes the result, the second gets the
     * stored row back with alreadyFinished=true — so the old
     * slot-ONE-only result writer (which lost the result when slot
     * two rematched first) is gone. Side effects: hearts + XP award
     * calls and the streak record are server-idempotent, so both
     * phones may call them; daily challenge/task progress advances
     * only on the phone that saw alreadyFinished=false (first
     * finisher), the documented limit of the daily counters. The
     * stored row returned by finish_match is authoritative for the
     * hearts/XP amounts, so a phone whose local scores differed
     * (rejoin, per-device timers) still awards from the real result.
     *
     * In ONLINE mode the result finishes the row [startOnlineMatch]
     * created for this match, so one online game is one matches row;
     * a rematch starts a fresh online match id and records into that
     * new row. [startOnlineMatch] joins this write (pendingFinish)
     * before creating the rematch match. When no online match was
     * started, the result is inserted as before, so no result is
     * lost. LOCAL and BOT games always insert a fresh row.
     *
     * Player ids are always real: the pair's ids when paired, the
     * profile id for player one, and the documented "ONE" / "TWO"
     * slot labels (see [MatchRecord]) when a local game has no pair
     * yet — the old "player_one" / "player_two" stand-ins are gone,
     * and they also broke stats: [winnerSlot] does not recognise
     * them, so unpaired local wins used to count as draws.
     *
     * When Supabase is configured but there is no pair, nothing is
     * recorded or awarded: there is no pair to attribute the game to
     * server-side, and sending the "local" bucket id would fail the
     * Supabase guards. Offline the same game records under "local"
     * as before.
     */
    fun recordMatch(winner: PlayerId?, scoreOne: Int, scoreTwo: Int) {
        if (_recorded.value) return
        _recorded.value = true
        savedStateHandle[KEY_RECORDED] = true
        lastRecordArgs = Triple(winner, scoreOne, scoreTwo)
        // Captured now, not inside the launch: a rematch's
        // stopOnlineMatch clears the active id, and this finish must
        // still land in the match that just ended.
        val capturedOnlineMatchId = activeOnlineMatchId ?: lastOnlineMatchId
        pendingFinish = viewModelScope.launch {
            val pair = pairingRepository.myPair()
            // An archived pair counts as unpaired for new games: online
            // there is no pair to attribute the game to, and offline
            // the game records under the "local" bucket instead, as an
            // unpaired local game would.
            val activePair = pair?.takeIf { it.archivedAtEpochMs == null }
            if (authRepository.isConfigured() && activePair == null) return@launch
            val profile = authRepository.currentProfile()
            val pairId = activePair?.id ?: "local"
            val playerOneId = activePair?.playerOneId?.takeIf { it.isNotEmpty() } ?: profile?.id ?: "ONE"
            val playerTwoId = activePair?.playerTwoId?.takeIf { it.isNotEmpty() } ?: "TWO"
            val winnerId = when (winner) {
                PlayerId.ONE -> playerOneId
                PlayerId.TWO -> playerTwoId
                null -> null
            }
            val recordId = savedStateHandle.get<String>(KEY_PENDING_RECORD_ID)
                ?: UUID.randomUUID().toString().also {
                    savedStateHandle[KEY_PENDING_RECORD_ID] = it
                }
            val record = MatchRecord(
                id = recordId,
                pairId = pairId,
                gameType = session.gameType,
                winnerId = winnerId,
                scoreOne = scoreOne,
                scoreTwo = scoreTwo,
                playedAtEpochMs = System.currentTimeMillis(),
                mode = session.mode,
            )
            // The match write is the one step every later step depends
            // on (the server hearts award needs the match row). A
            // failure stops the launch with a visible error (Phase 4
            // item 1) instead of silently losing the game, and
            // retryRecordMatch() re-runs the whole record — safe
            // because finish_match and every award below are
            // idempotent.
            var advanceDailyProgress = true
            val stored: MatchRecord
            if (session.mode == GameMode.ONLINE && capturedOnlineMatchId != null) {
                val finish = liveMatchRepository.finishOnlineMatch(
                    capturedOnlineMatchId, winnerId, scoreOne, scoreTwo,
                ).getOrNull()
                if (finish == null) {
                    _recordError.value =
                        "Couldn't save this game's result. Check your connection and try again."
                    return@launch
                }
                if (finish.status == "abandoned") {
                    // Abandoned with no moves: finish_match recorded
                    // nothing, so there is no result to award from.
                    return@launch
                }
                advanceDailyProgress = !finish.alreadyFinished
                stored = record.copy(
                    id = capturedOnlineMatchId,
                    winnerId = finish.winnerId,
                    scoreOne = finish.scoreOne,
                    scoreTwo = finish.scoreTwo,
                )
            } else {
                val plan = OnlineMatchRecorder.planResult(
                    record,
                    session.mode,
                    capturedOnlineMatchId,
                )
                stored = plan.record
                val writeFailure = runCatching {
                    val result = if (plan.updateExisting) {
                        matchRepository.updateMatchResult(stored)
                    } else {
                        matchRepository.recordMatch(stored)
                    }
                    result.getOrThrow()
                }.exceptionOrNull()
                if (writeFailure != null) {
                    _recordError.value =
                        "Couldn't save this game's result. Check your connection and try again."
                    return@launch
                }
            }
            // Daily challenge + tasks (Phase 4 item 6): until now no
            // finished game ever moved daily progress, so the Home
            // challenge/tasks sat at 0 forever. In online play only
            // the first finisher advances progress
            // (advanceDailyProgress — see the finish flow above);
            // hearts/XP/streak below are server-idempotent and both
            // phones call them. A progress failure never breaks the
            // recorded match.
            if (advanceDailyProgress) runCatching {
                val today = DateUtils.todayString()
                val challenge = dailyRepository.todayChallenge(today)
                val tasks = dailyRepository.todayTasks(today)
                val update = DailyChallengeEngine.applyGameFinished(
                    challenge,
                    tasks,
                    DailyChallengeEngine.DailyGameEvent(
                        gameType = session.gameType,
                        winner = winner,
                        scoreOne = scoreOne,
                        scoreTwo = scoreTwo,
                    ),
                )
                if (update.challenge.progress != challenge.progress) {
                    dailyRepository.updateProgress(update.challenge.id, update.challenge.progress)
                }
                update.tasks.zip(tasks).forEach { (newTask, oldTask) ->
                    if (newTask.progress != oldTask.progress) {
                        dailyRepository.updateProgress(newTask.id, newTask.progress)
                    }
                }
            }
            runCatching {
                // In BOT mode only the human player (player one) earns hearts.
                val playerIds = if (session.mode == GameMode.BOT) {
                    listOf(playerOneId)
                } else {
                    listOf(playerOneId, playerTwoId)
                }
                for (playerId in playerIds) {
                    val hearts = HeartsEngine.heartsForMatch(stored, playerId, activePair)
                    if (hearts > 0) {
                        heartsRepository.award(
                            playerId,
                            pairId,
                            hearts,
                            HeartsEngine.reasonForMatch(stored, playerId, activePair),
                            stored.id,
                        )
                    }
                }
            }
            // Per-match XP (v1.19, Fix 2): one call banks XP for BOTH
            // members server-side (win 40 / draw 20 / loss 10 / bot
            // win 20) and returns the caller's gain, which the Win
            // screen shows. Both phones may call it (Phase 2 item 5):
            // the server pays a match at most once, so the second
            // call banks 0 and cannot double-pay. An XP failure never
            // breaks the recorded match — the Win screen simply shows
            // no XP card.
            runCatching {
                val myId = profile?.id ?: playerOneId
                val myXp = EconomyServerRules.matchXpAmount(stored, myId, activePair)
                if (myXp > 0) {
                    heartsRepository.awardMatchXp(myId, pairId, stored.id, myXp)
                        .onSuccess {
                            // 0 means the partner's finish already
                            // banked this match's XP; showing "+0 XP"
                            // would be wrong, so only a real gain sets
                            // the card.
                            if (it.xpGained > 0) _lastMatchXpGained.value = it.xpGained
                        }
                }
            }
            if (activePair != null) {
                // A streak/daily day is a UTC calendar date (Phase 4
                // date rule): DateUtils.todayString() is the UTC date,
                // never the device-local date. The call can throw on a
                // network failure, and it used to sit outside any
                // runCatching inside viewModelScope.launch, so a failed
                // streak write could kill the coroutine (Phase 4 item
                // 1). A failure now just skips the milestone bonus for
                // this game; the streak itself is retried by the next
                // finished game (recordPlayedToday is idempotent per day).
                val streakInfo = runCatching {
                    streakRepository.recordPlayedToday(activePair.id, DateUtils.todayString())
                }.getOrNull()
                if (streakInfo != null) {
                    runCatching {
                        val bonus = HeartsEngine.milestoneBonus(streakInfo.currentDays)
                        if (bonus > 0) {
                            val profileId = authRepository.currentProfile()?.id ?: return@runCatching
                            val reason = if (streakInfo.currentDays >= 30) REASON_STREAK_30 else REASON_STREAK_7
                            heartsRepository.award(profileId, activePair.id, bonus, reason)
                        }
                    }
                }
            }
        }
    }
}
