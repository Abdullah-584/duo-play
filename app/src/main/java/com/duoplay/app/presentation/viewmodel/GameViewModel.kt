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
import com.duoplay.app.domain.engine.MoveRejectReason
import com.duoplay.app.domain.engine.OnlineMatchRecorder
import com.duoplay.app.domain.engine.OnlineMatchSync
import com.duoplay.app.domain.engine.OnlineMatchSyncState
import com.duoplay.app.domain.engine.OnlinePlayerSlots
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

/**
 * Connection state of the live online match. OFFLINE means no online
 * match is active; WAITING means the match was created and no partner
 * move has arrived yet; CONNECTED means at least one partner move has
 * been applied; ERROR means creating or sending a move failed (for
 * example Supabase is unreachable).
 */
enum class OnlineConnectionState { OFFLINE, WAITING, CONNECTED, ERROR }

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

    /** True when this device is to move in the active online match. */
    private val _onlineIsMyTurn = MutableStateFlow(true)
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
     * Starts an online match: asks the server for the match id — the
     * single active match for this pair+game, the same id on both
     * phones — then rebuilds the sync state from any moves already
     * stored for this match and subscribes to the partner's moves.
     * [record] is only a template (pair id, game type, mode); its
     * client-generated id is ignored. Any previous online match is
     * stopped first, and its end is AWAITED before the new match is
     * created: the server returns the existing active match for
     * (pair, game), so creating first would rejoin the old match
     * instead of starting a fresh rematch. The finished result is
     * written into this same row by [recordMatch] when the game ends.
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
        // stopOnlineMatch resets the turn mode, so preserve the mode the
        // screen selected with setOnlineTurnMode before this call.
        val flexible = onlineFlexibleTurnMode
        val previousId = activeOnlineMatchId
        stopOnlineMatch()
        onlineFlexibleTurnMode = flexible
        _onlineFlexibleTurn.value = flexible
        viewModelScope.launch {
            // End the previous match BEFORE creating the new one, and
            // await it (see the KDoc above). stopOnlineMatch already
            // fired the end fire-and-forget; end_match is a no-op on a
            // finished/abandoned match, so the double end is harmless.
            if (previousId != null) {
                liveMatchRepository.endOnlineMatch(previousId)
            }
            val pair = pairingRepository.myPair()
            // An archived pair counts as unpaired for new games (see
            // PairingRepository.unpair): no new online match may start
            // under it. Its history is still readable by pair id, but
            // that is the history screens' job, not this one.
            val activePair = pair?.takeIf { it.archivedAtEpochMs == null }
            val profile = authRepository.currentProfile()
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
            val serverMatchId = liveMatchRepository.createOnlineMatch(effectiveRecord).getOrNull()
            if (serverMatchId == null) {
                _onlineConnection.value = OnlineConnectionState.ERROR
                return@launch
            }
            activeOnlineMatchId = serverMatchId
            lastOnlineMatchId = serverMatchId
            savedStateHandle[KEY_LAST_ONLINE_MATCH_ID] = serverMatchId
            _onlineMatchIdFlow.value = serverMatchId
            _onlineSyncState.value = OnlineMatchSyncState()
            _onlineMoves.value = emptyList()
            _incomingMove.value = null
            _onlineConnection.value = OnlineConnectionState.WAITING
            refreshOnlineTurn()
            for (move in liveMatchRepository.movesFor(serverMatchId)) {
                applyRemoteMove(move)
            }
            onlineCollectJob = viewModelScope.launch {
                try {
                    liveMatchRepository.observeMoves(serverMatchId).collect { move ->
                        applyRemoteMove(move)
                    }
                    // The live feed ended without an error while the
                    // match is still active: the screen must not sit
                    // in WAITING forever, so surface it as ERROR. Only
                    // when this job is still the active one — a
                    // rematch replaces it, and a superseded job must
                    // not overwrite the new match's state.
                    if (coroutineContext[Job] == onlineCollectJob) {
                        _onlineConnection.value = OnlineConnectionState.ERROR
                    }
                } catch (e: CancellationException) {
                    // The match was stopped (stopOnlineMatch cancels
                    // this job): not an error, rethrow so the job ends
                    // cancelled and the state set by stopOnlineMatch
                    // (OFFLINE) stands.
                    throw e
                } catch (e: Exception) {
                    // Subscribe failure, channel error or a collect
                    // failure from the repository (see
                    // SupabaseLiveMatchRepository.observeMoves): the
                    // partner's moves will not arrive, so say so
                    // instead of silently showing WAITING. Same
                    // still-active-job guard as above.
                    if (coroutineContext[Job] == onlineCollectJob) {
                        _onlineConnection.value = OnlineConnectionState.ERROR
                    }
                }
            }
        }
    }

    /**
     * Stops the active online match and ends it in the repository
     * (best-effort: the server flips it to 'abandoned' unless it is
     * already finished). Safe to call when no online match is active.
     * The server id is cleared here; [lastOnlineMatchId] is kept so a
     * game that ends after leaving online mode still updates its start
     * row instead of inserting a second row.
     */
    fun stopOnlineMatch() {
        onlineCollectJob?.cancel()
        onlineCollectJob = null
        val matchId = activeOnlineMatchId
        activeOnlineMatchId = null
        _onlineMatchIdFlow.value = null
        onlineFlexibleTurnMode = false
        _onlineFlexibleTurn.value = false
        _onlineConnection.value = OnlineConnectionState.OFFLINE
        _onlineSyncState.value = OnlineMatchSyncState()
        _onlineMoves.value = emptyList()
        _incomingMove.value = null
        _onlineIsMyTurn.value = true
        if (matchId != null) {
            viewModelScope.launch {
                liveMatchRepository.endOnlineMatch(matchId)
            }
        }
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
     * then sent; a failed send sets the connection state to ERROR. When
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
        val matchId = activeOnlineMatchId ?: return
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
                    _onlineConnection.value = OnlineConnectionState.CONNECTED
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
        viewModelScope.launch {
            if (liveMatchRepository.sendMove(move).isFailure) {
                _onlineConnection.value = OnlineConnectionState.ERROR
            }
        }
    }

    /**
     * Feeds one move from the repository into the sync state. Own moves
     * are ignored here: they were already applied when sent, and the
     * copy that comes back through the subscription is a duplicate by
     * id. Accepted partner moves are appended to [onlineMoves] and the
     * latest becomes [incomingMove]; out-of-order moves are buffered by
     * the sync state and surface when the gap fills.
     */
    private fun applyRemoteMove(move: LiveMove) {
        if (move.playerId == myOnlinePlayerId) return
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
                _incomingMove.value = result.applied.last()
                _onlineConnection.value = OnlineConnectionState.CONNECTED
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
                    _onlineConnection.value = OnlineConnectionState.CONNECTED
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
     * Result-once rule (Phase 2 workstream 4): in ONLINE mode on two
     * devices only the slot-ONE phone records (see the guard below and
     * [OnlineMatchRecorder.isResultWriter]); the slot-TWO phone skips
     * its write so one online game writes exactly one result and
     * awards hearts exactly once. On one shared phone, and in LOCAL /
     * BOT mode, the single device always records.
     *
     * In ONLINE mode the result updates the row [startOnlineMatch]
     * created for this match (same id, winner and scores filled in), so
     * one online game is one matches row; a rematch starts a fresh
     * online match id and records into that new row. When no online
     * match was started, the result is inserted as before, so no result
     * is lost. LOCAL and BOT games always insert a fresh row.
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
        viewModelScope.launch {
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
            val record = MatchRecord(
                id = UUID.randomUUID().toString(),
                pairId = pairId,
                gameType = session.gameType,
                winnerId = winnerId,
                scoreOne = scoreOne,
                scoreTwo = scoreTwo,
                playedAtEpochMs = System.currentTimeMillis(),
                mode = session.mode,
            )
            val onlineMatchId = activeOnlineMatchId ?: lastOnlineMatchId
            // Result-once rule (Phase 2 workstream 4): on two devices
            // only the slot-ONE phone writes an online game's result
            // (and the hearts + streak that go with it) — see
            // OnlineMatchRecorder.isResultWriter. Both phones fold the
            // same move list, so they compute the same result, but not
            // always at the same moment (a rejoining phone starts from
            // 0-0 local scores; Draw and Guess timers run per device),
            // so a second write could overwrite the first with a
            // different result, and a second hearts award would credit
            // both players twice. The slot-TWO phone skips its write
            // here; the server guard in updateMatchResult (only an
            // 'active' row accepts a result) is the backstop if both
            // phones ever write. A rematch uses a fresh match id, so
            // the guard never blocks the next game's result.
            if (!OnlineMatchRecorder.isResultWriter(
                    _onlinePlayerSlot.value, session.mode,
                    authRepository.isConfigured(), onlineMatchId != null,
                )
            ) {
                return@launch
            }
            val plan = OnlineMatchRecorder.planResult(
                record,
                session.mode,
                onlineMatchId,
            )
            val stored = plan.record
            // The match write is the one step every later step depends
            // on (the server hearts award needs the match row), and it
            // used to be a bare call whose Result was ignored: a failed
            // write silently lost the game from history/stats while the
            // hearts step went ahead anyway. A failure now stops the
            // launch with a visible error (Phase 4 item 1) instead, and
            // retryRecordMatch() re-runs the whole record.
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
            // Daily challenge + tasks (Phase 4 item 6): until now no
            // finished game ever moved daily progress, so the Home
            // challenge/tasks sat at 0 forever. The update runs here,
            // after the result-writer check above, so in online play
            // only the recording phone advances progress — the same
            // once-only rule as the hearts and the streak below. A
            // progress failure never breaks the recorded match.
            runCatching {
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
            // screen shows. Same result-writer rule as the hearts
            // above: only the recording phone calls it (this block
            // runs after the isResultWriter guard), and the server
            // pays a match at most once, so a retry cannot double-pay.
            // An XP failure never breaks the recorded match — the Win
            // screen simply shows no XP card.
            runCatching {
                val myId = profile?.id ?: playerOneId
                val myXp = EconomyServerRules.matchXpAmount(stored, myId, activePair)
                if (myXp > 0) {
                    heartsRepository.awardMatchXp(myId, pairId, stored.id, myXp)
                        .onSuccess { _lastMatchXpGained.value = it.xpGained }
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
