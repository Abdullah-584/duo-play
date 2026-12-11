package com.duoplay.app.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.duoplay.app.domain.engine.ApplyMoveResult
import com.duoplay.app.domain.engine.HeartsEngine
import com.duoplay.app.domain.engine.MoveRejectReason
import com.duoplay.app.domain.engine.OnlineMatchRecorder
import com.duoplay.app.domain.engine.OnlineMatchSync
import com.duoplay.app.domain.engine.OnlineMatchSyncState
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameSession
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.LiveMove
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.domain.model.REASON_STREAK_30
import com.duoplay.app.domain.model.REASON_STREAK_7
import com.duoplay.app.domain.repository.AuthRepository
import com.duoplay.app.domain.repository.HeartsRepository
import com.duoplay.app.domain.repository.LiveMatchRepository
import com.duoplay.app.domain.repository.MatchRepository
import com.duoplay.app.domain.repository.PairingRepository
import com.duoplay.app.domain.repository.StreakRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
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
 * Online play: [startOnlineMatch] creates the match row and subscribes to
 * the partner's moves; [sendOnlineMove] publishes a move. Incoming moves
 * are ordered through [OnlineMatchSync] and exposed in [onlineMoves]
 * (every applied move, in sequence order) and [incomingMove] (the latest
 * applied partner move). Screens apply [onlineMoves] to their engine;
 * re-applying a move already on the board is a no-op in every engine,
 * so the screen can fold the whole list on each change, which also
 * handles rejoining a match the partner already started.
 */
@HiltViewModel
class GameViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val matchRepository: MatchRepository,
    private val streakRepository: StreakRepository,
    private val pairingRepository: PairingRepository,
    private val authRepository: AuthRepository,
    private val heartsRepository: HeartsRepository,
    private val liveMatchRepository: LiveMatchRepository,
) : ViewModel() {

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

    private val _onlineConfigured = MutableStateFlow(false)
    val onlineConfigured: StateFlow<Boolean> = _onlineConfigured.asStateFlow()

    private val _recorded = MutableStateFlow(false)
    val recorded: StateFlow<Boolean> = _recorded.asStateFlow()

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

    private var onlineMatchId: String? = null
    /** Id of the most recent online match, kept after it stops so a game
     * that ends after leaving online mode still updates its start row
     * instead of inserting a second row. Replaced on every new match. */
    private var lastOnlineMatchId: String? = null
    private var onlinePairId: String = "local"
    private var myOnlinePlayerId: String = "player_one"
    private var partnerOnlinePlayerId: String = "player_two"
    private var startingOnlinePlayerId: String = "player_one"
    private var onlinePlayerOneId: String = "player_one"
    private var onlinePlayerTwoId: String = "player_two"
    private var onlineCollectJob: Job? = null

    init {
        viewModelScope.launch {
            _onlineConfigured.value = authRepository.isConfigured()
        }
    }

    /** Call on rematch so the next finished game is recorded too. */
    fun resetRecorded() {
        _recorded.value = false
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
     * Starts an online match: creates the matches row (so moves have a
     * foreign-key target), rebuilds the sync state from any moves already
     * stored for this match, then subscribes to the partner's moves.
     * [record] supplies the match id, game type and mode; the pair id is
     * replaced with the current pair when one exists. Any previous
     * online match is stopped first. The finished result is written
     * into this same row by [recordMatch] when the game ends.
     */
    fun startOnlineMatch(record: MatchRecord) {
        // stopOnlineMatch resets the turn mode, so preserve the mode the
        // screen selected with setOnlineTurnMode before this call.
        val flexible = onlineFlexibleTurnMode
        stopOnlineMatch()
        onlineFlexibleTurnMode = flexible
        _onlineFlexibleTurn.value = flexible
        viewModelScope.launch {
            val pair = pairingRepository.myPair()
            onlinePairId = pair?.id ?: record.pairId
            val profile = authRepository.currentProfile()
            myOnlinePlayerId = profile?.id ?: "player_one"
            onlinePlayerOneId = pair?.playerOneId ?: "player_one"
            onlinePlayerTwoId = pair?.playerTwoId?.takeIf { it.isNotEmpty() } ?: "player_two"
            partnerOnlinePlayerId =
                if (myOnlinePlayerId == onlinePlayerOneId) onlinePlayerTwoId else onlinePlayerOneId
            startingOnlinePlayerId = onlinePlayerOneId
            _onlinePlayerSlot.value =
                if (myOnlinePlayerId == onlinePlayerOneId) PlayerId.ONE else PlayerId.TWO
            val effectiveRecord = record.copy(pairId = onlinePairId, mode = GameMode.ONLINE)
            onlineMatchId = effectiveRecord.id
            lastOnlineMatchId = effectiveRecord.id
            _onlineSyncState.value = OnlineMatchSyncState()
            _onlineMoves.value = emptyList()
            _incomingMove.value = null
            _onlineConnection.value = OnlineConnectionState.WAITING
            refreshOnlineTurn()
            if (liveMatchRepository.createOnlineMatch(effectiveRecord).isFailure) {
                _onlineConnection.value = OnlineConnectionState.ERROR
                return@launch
            }
            for (move in liveMatchRepository.movesFor(effectiveRecord.id)) {
                applyRemoteMove(move)
            }
            onlineCollectJob = viewModelScope.launch {
                liveMatchRepository.observeMoves(effectiveRecord.id).collect { move ->
                    applyRemoteMove(move)
                }
            }
        }
    }

    /**
     * Stops the active online match and ends it in the repository
     * (best-effort). Safe to call when no online match is active.
     */
    fun stopOnlineMatch() {
        onlineCollectJob?.cancel()
        onlineCollectJob = null
        val matchId = onlineMatchId
        onlineMatchId = null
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
        val matchId = onlineMatchId ?: return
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
     * starting player and odd sequences to the other player. This must
     * match the engine's turn order, or moves are rejected as
     * wrong-player.
     */
    private fun expectedPlayerFor(sequence: Int): String =
        if (sequence % 2 == 0) startingOnlinePlayerId else partnerOnlinePlayerId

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
     * In ONLINE mode the result updates the row [startOnlineMatch]
     * created for this match (same id, winner and scores filled in), so
     * one online game is one matches row; a rematch starts a fresh
     * online match id and records into that new row. When no online
     * match was started, the result is inserted as before, so no result
     * is lost. LOCAL and BOT games always insert a fresh row.
     */
    fun recordMatch(winner: PlayerId?, scoreOne: Int, scoreTwo: Int) {
        if (_recorded.value) return
        _recorded.value = true
        viewModelScope.launch {
            val pair = pairingRepository.myPair()
            val pairId = pair?.id ?: "local"
            val winnerId = when (winner) {
                PlayerId.ONE -> pair?.playerOneId ?: "player_one"
                PlayerId.TWO -> pair?.playerTwoId ?: "player_two"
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
            val plan = OnlineMatchRecorder.planResult(
                record,
                session.mode,
                onlineMatchId ?: lastOnlineMatchId,
            )
            val stored = plan.record
            if (plan.updateExisting) {
                matchRepository.updateMatchResult(stored)
            } else {
                matchRepository.recordMatch(stored)
            }
            runCatching {
                val playerOneId = pair?.playerOneId ?: "player_one"
                val playerTwoId = pair?.playerTwoId?.takeIf { it.isNotEmpty() } ?: "player_two"
                // In BOT mode only the human player (player one) earns hearts.
                val playerIds = if (session.mode == GameMode.BOT) {
                    listOf(playerOneId)
                } else {
                    listOf(playerOneId, playerTwoId)
                }
                for (playerId in playerIds) {
                    val hearts = HeartsEngine.heartsForMatch(stored, playerId, pair)
                    if (hearts > 0) {
                        heartsRepository.award(
                            playerId,
                            pairId,
                            hearts,
                            HeartsEngine.reasonForMatch(stored, playerId, pair),
                            stored.id,
                        )
                    }
                }
            }
            if (pair != null) {
                val streakInfo = streakRepository.recordPlayedToday(pair.id, LocalDate.now().toString())
                runCatching {
                    val bonus = HeartsEngine.milestoneBonus(streakInfo.currentDays)
                    if (bonus > 0) {
                        val profileId = authRepository.currentProfile()?.id ?: return@runCatching
                        val reason = if (streakInfo.currentDays >= 30) REASON_STREAK_30 else REASON_STREAK_7
                        heartsRepository.award(profileId, pair.id, bonus, reason)
                    }
                }
            }
        }
    }
}
