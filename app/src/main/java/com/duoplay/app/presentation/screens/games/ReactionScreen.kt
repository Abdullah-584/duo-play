package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.clickable
import androidx.compose.ui.res.stringResource
import com.duoplay.app.R
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.core.util.GameBoardSnapshot
import com.duoplay.app.core.util.rangeToApply
import com.duoplay.app.domain.engine.OnlineSetup
import com.duoplay.app.domain.engine.ReactionEngine
import com.duoplay.app.domain.engine.ReactionEngine.Companion.ONLINE_ROUNDS
import com.duoplay.app.domain.engine.ReactionPhase
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.presentation.viewmodel.GameViewModel
import com.duoplay.app.presentation.components.markColorOn
import com.duoplay.app.presentation.components.rememberGatedHaptics
import com.duoplay.app.presentation.viewmodel.OnlineConnectionState
import kotlinx.coroutines.delay
import java.util.UUID
import kotlin.random.Random

/**
 * Reaction Race, best of 7. Each round both players take a turn: wait for
 * green, then tap as fast as you can. Tapping before green is a false start
 * and loses the round. The faster tap wins the round; the series winner
 * comes from engine.seriesWinner.
 *
 * Online play (simultaneous / shared-state, no turns): the host
 * (player ONE) sends the match setup envelope as sequence 0, then one
 * "go" move per round ({"type":"go","round":R,"delayMs":D}). Both devices
 * show green when that move arrives, each waiting the same delayMs, and
 * each device measures its own tap time from its own green display.
 * Green timing is approximate, not millisecond-perfect: network latency
 * makes the two green times differ by a small amount, so this is an
 * approximate race. Each player sends one tap per round
 * ({"type":"tap","round":R,"ms":243} or ms -1 for a too-early tap, which
 * counts as no valid tap). Taps feed a SimultaneousSync collector keyed
 * by round; when both taps resolve, the round winner is
 * engine.roundWinner(msOne, msTwo) on both devices. A too-early tap by
 * one player alone does not end the round for the other. The shared
 * state is rebuilt from scratch on every onlineMoves change by
 * replaying the whole ordered move list from a fresh state, never by
 * applying a move onto the current state.
 */
@Composable
fun ReactionScreen(
    mode: GameMode,
    onExit: () -> Unit,
    viewModel: GameViewModel = hiltViewModel(),
    /**
     * Called once when the game ends, with the winner (null for a
     * draw), the two scores and the detail line for the full-screen
     * result (Phase 6: the old EndGameDialog is gone). Defaults to a
     * no-op so previews and tests can omit it.
     */
    onGameOver: (PlayerId?, Int, Int, String) -> Unit = { _, _, _, _ -> },
) {
    val context = LocalContext.current
    // Phase 5: settings-gated haptics — off means no vibration anywhere.
    val haptics = rememberGatedHaptics(viewModel.hapticsEnabled)
    val session = viewModel.session
    val engine = remember { ReactionEngine() }
    val onlineConfigured by viewModel.onlineConfigured.collectAsState()
    val recordError by viewModel.recordError.collectAsState()
    val nameOne by viewModel.playerOneName.collectAsState()
    val nameTwo by viewModel.playerTwoName.collectAsState()
    var effectiveMode by remember { mutableStateOf(mode) }
    // Board survives rotation and process death (Phase 3 item 1):
    // the full local state (phase, round winners, scores, attempt
    // player, recorded times) encodes to one String that
    // rememberSaveable persists. A corrupt snapshot restarts the
    // series instead of crashing. Timer choice: a round saved in
    // READY or GO restores to WAITING (decode does this), so the
    // attempt restarts from Start with scores and winners kept;
    // the green timestamp below is deliberately NOT saveable, so
    // no reaction time is ever measured against a pre-rotation
    // clock. In ONLINE mode the fold below rebuilds the shared
    // state from the move list, which stays the source of truth.
    var board by rememberSaveable(
        stateSaver = Saver(
            save = { GameBoardSnapshot.encodeReaction(it) },
            restore = { GameBoardSnapshot.decodeReaction(it) ?: GameBoardSnapshot.ReactionBoard() },
        ),
    ) { mutableStateOf(GameBoardSnapshot.ReactionBoard()) }
    var goAtMs by remember { mutableStateOf(0L) }

    // Live online play: replay the whole ordered move list from a
    // fresh state on every change (see the engine foldOnlineMoves).
    val onlineMoves by viewModel.onlineMoves.collectAsState()
    val onlineIsMyTurn by viewModel.onlineIsMyTurn.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    val onlineConnection by viewModel.onlineConnection.collectAsState()
    // Phase 6: whether the result screen asked for a rematch
    // (see GameViewModel.rematchRequested). Read at composition
    // time, so the record effect, the restart effect and the
    // result navigation below all agree about a rematch return.
    val rematchRequested by viewModel.rematchRequested.collectAsState()
    // The SERVER match id (same on both phones), from the ViewModel —
    // never a client-generated id. The host builds the setup envelope
    // from it, so both devices share one match seed.
    val onlineMatchId by viewModel.onlineMatchId.collectAsState()
    var onlineState by remember { mutableStateOf(engine.foldOnlineMoves(emptyList(), null)) }
    var onlineSetupSent by rememberSaveable { mutableStateOf(false) }
    // Saveable (Phase 3 item 1): without this, rotation during
    // READY/GO reset the pad to WAITING while onlineGoHandledRound
    // stayed set, so the go effect never re-ran and the round stuck.
    var onlinePhase by rememberSaveable(
        stateSaver = Saver<ReactionPhase, String>(
            save = { it.name },
            restore = {
                runCatching { ReactionPhase.valueOf(it) }.getOrNull() ?: ReactionPhase.WAITING
            },
        ),
    ) { mutableStateOf(ReactionPhase.WAITING) }
    var onlineGoAtMs by rememberSaveable { mutableStateOf(0L) }
    var onlineGoHandledRound by rememberSaveable { mutableStateOf(-1) }
    var onlineLastTimeMs by rememberSaveable { mutableStateOf<Long?>(null) }
    var onlineMessage by rememberSaveable { mutableStateOf(context.getString(R.string.games_reaction_waiting_for_to_start_the_race, nameOne)) }
    var onlineReportedRound by rememberSaveable { mutableStateOf(-1) }

    // Phase 2 input gate: online taps only once the match is READY
    // (id known, initial moves applied, channel subscribed) and it
    // is this device's turn. On one shared phone (online not
    // configured) both players tap here, so the turn half is skipped
    // and only READY gates. Local/bot modes are unaffected.
    val onlineInputEnabled = effectiveMode != GameMode.ONLINE ||
        (onlineConnection == OnlineConnectionState.READY &&
            (!onlineConfigured || onlineIsMyTurn))

    // The record is only a template (pair + game): its id is ignored
    // — the server returns the real match id (see GameViewModel).
    fun onlineRecord(): MatchRecord = MatchRecord(
        id = UUID.randomUUID().toString(),
        pairId = "local",
        gameType = GameType.REACTION_RACE,
        winnerId = null,
        scoreOne = 0,
        scoreTwo = 0,
        playedAtEpochMs = System.currentTimeMillis(),
        mode = GameMode.ONLINE,
    )

    LaunchedEffect(effectiveMode) {
        if (effectiveMode == GameMode.ONLINE) {
            // Simultaneous game: no turns, moves are accepted in
            // sequence order regardless of player.
            viewModel.setOnlineTurnMode(true)
            viewModel.startOnlineMatch(onlineRecord())
        } else {
            viewModel.stopOnlineMatch()
        }
    }

    // Phase 2: the match seed is picked out of the new tail only
    // (below), not by rescanning the whole move list per tap.
    var onlineMatchSeed by remember(onlineMatchId) { mutableStateOf<Long?>(null) }

    // Phase 2 incremental fold: rangeToApply skips no-op changes
    // and the seed scan reads only the new tail, but the engine's
    // foldOnlineMoves only folds from a fresh state (it takes no
    // seed state), so a non-empty tail still refolds the whole
    // list here. Making this truly incremental needs an engine
    // fold-from-state overload, which is outside the screen layer;
    // the applied count is tracked so that change is a drop-in
    // when it lands.
    var appliedOnlineCount by remember(onlineMatchId) { mutableIntStateOf(0) }
    LaunchedEffect(onlineMoves) {
        if (effectiveMode == GameMode.ONLINE) {
            val range = rangeToApply(appliedOnlineCount, onlineMoves.size)
            if (range != null) {
                if (range.first == 0) onlineMatchSeed = null
                if (onlineMatchSeed == null) {
                    onlineMatchSeed = range.firstNotNullOfOrNull {
                        OnlineSetup.parseSetupJson(onlineMoves[it].moveJson)?.seed
                    }
                }
                onlineState = engine.foldOnlineMoves(
                    onlineMoves.map { it.moveJson },
                    onlineMatchSeed,
                )
                appliedOnlineCount = onlineMoves.size
            }
        }
    }

    // Phase 2 turn publishing: both players tap in the same round,
    // so this device may always act once READY.
    // Keyed on the connection too: setOnlineTurn is ignored until
    // flexible mode is selected, so republishing on READY covers
    // any declaration-order race with the start effect.
    LaunchedEffect(effectiveMode, onlineConnection) {
        if (effectiveMode == GameMode.ONLINE) {
            viewModel.setOnlineTurn(true)
        }
    }


    // Phase 2 start-new: when the match id changes from one match
    // to another (start-new from a resume offer; a rematch goes
    // through reset() instead), clear this screen's per-match
    // online flags so the fresh match can set up again. The first
    // id (null -> id, joining/resuming) must not clear anything.
    var previousOnlineMatchId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(onlineMatchId) {
        val previous = previousOnlineMatchId
        previousOnlineMatchId = onlineMatchId
        if (previous != null && onlineMatchId != null &&
            previous != onlineMatchId && effectiveMode == GameMode.ONLINE
        ) {
            onlineSetupSent = false
            onlinePhase = ReactionPhase.WAITING
            onlineGoHandledRound = -1
            onlineLastTimeMs = null
            onlineReportedRound = -1
            onlineMessage = context.getString(R.string.games_reaction_waiting_for_to_start_the_race, nameOne)
        }
    }

    // The host sends the match setup envelope (sequence 0) once the
    // match exists.
    LaunchedEffect(onlineMoves, onlineSlot, onlineConnection, onlineMatchId) {
        val matchId = onlineMatchId ?: return@LaunchedEffect
        if (effectiveMode == GameMode.ONLINE && !onlineSetupSent &&
            onlineConnection == OnlineConnectionState.READY &&
            onlineSlot == PlayerId.ONE && onlineMatchSeed == null
        ) {
            viewModel.sendOnlineMove(
                OnlineSetup.buildSetupJsonForMatch(matchId),
                viewModel.nextOnlineSequence(),
                PlayerId.ONE,
            )
            onlineSetupSent = true
        }
    }

    val onlineCurrentRound = onlineState.currentRound
    val onlineSeriesOver = onlineState.isOver
    val onlineSeriesWinner = onlineState.seriesWinner

    // The host sends one "go" per round, only after the previous round
    // resolved, with the deterministic delay for the round.
    LaunchedEffect(onlineState, onlineCurrentRound, onlineSlot, onlineConnection) {
        val current = onlineCurrentRound ?: return@LaunchedEffect
        val seed = onlineMatchSeed ?: return@LaunchedEffect
        if (effectiveMode != GameMode.ONLINE) return@LaunchedEffect
        if (onlineConnection != OnlineConnectionState.READY) return@LaunchedEffect
        if (onlineSlot != PlayerId.ONE) return@LaunchedEffect
        if (onlineState.goDelays.containsKey(current)) return@LaunchedEffect
        viewModel.sendOnlineMove(
            engine.goJson(current, engine.delayForRound(seed, current)),
            viewModel.nextOnlineSequence(),
            PlayerId.ONE,
        )
    }

    // When the "go" for the current round arrives, wait its delay and
    // then show green. This effect is keyed only on the round and on
    // whether its go has arrived, so later moves (for example the
    // partner's tap) cannot restart the wait. Phase 2 server clock:
    // green is anchored at serverNowMs() + delayMs on arrival and
    // the tap is measured against the same server clock, so
    // device-clock skew no longer counts as reaction time. Limit:
    // the anchor is still go *arrival* on each device (the host's
    // own go arrives immediately, the partner's after network
    // latency), so green still differs by that latency; a truly
    // shared green needs the go move to carry a server epoch,
    // which is an engine/VM change.
    LaunchedEffect(onlineCurrentRound, onlineState.goDelays.containsKey(onlineCurrentRound ?: -1)) {
        val current = onlineCurrentRound ?: return@LaunchedEffect
        if (effectiveMode != GameMode.ONLINE) return@LaunchedEffect
        val delayMs = onlineState.goDelays[current] ?: return@LaunchedEffect
        if (onlineGoHandledRound == current) return@LaunchedEffect
        onlineGoHandledRound = current
        onlinePhase = ReactionPhase.READY
        onlineMessage = context.getString(R.string.games_reaction_wait_for_green_then_tap_as)
        onlineGoAtMs = viewModel.serverNowMs() + delayMs
        delay(delayMs)
        // A too-early tap during the wait set DONE; do not overwrite
        // it with GO (the pad would reopen for a second tap).
        if (onlinePhase == ReactionPhase.READY) {
            onlinePhase = ReactionPhase.GO
        }
    }

    // Phase 3 item 1: after rotation during READY, the go effect
    // above does not re-run (the round is already handled), so this
    // effect waits out the remaining time to the saved green
    // timestamp and then shows green. In the normal flow both
    // effects race to GO with the same result; a too-early tap
    // (phase DONE) cancels the wait via the phase check.
    LaunchedEffect(onlinePhase, onlineCurrentRound) {
        if (effectiveMode != GameMode.ONLINE) return@LaunchedEffect
        if (onlinePhase != ReactionPhase.READY) return@LaunchedEffect
        val remainingMs = onlineGoAtMs - viewModel.serverNowMs()
        if (remainingMs > 0) delay(remainingMs)
        if (onlinePhase == ReactionPhase.READY) {
            onlinePhase = ReactionPhase.GO
        }
    }

    // A new round resets the pad to waiting.
    LaunchedEffect(onlineCurrentRound) {
        if (onlineCurrentRound != null && onlineGoHandledRound != onlineCurrentRound) {
            onlinePhase = ReactionPhase.WAITING
        }
    }

    // Report each resolved round once, from the folded state. The
    // guard keeps a tap's "Waiting for your partner's tap" message
    // from being overwritten by the previous round's result.
    LaunchedEffect(onlineState) {
        if (effectiveMode != GameMode.ONLINE) return@LaunchedEffect
        val lastResolved = onlineState.roundWinners.keys.maxOrNull() ?: return@LaunchedEffect
        if (lastResolved == onlineReportedRound) return@LaunchedEffect
        onlineReportedRound = lastResolved
        val winner = onlineState.roundWinners[lastResolved]
        onlineMessage = when (winner) {
            PlayerId.ONE -> context.getString(R.string.games_reaction_takes_round, nameOne, lastResolved + 1)
            PlayerId.TWO -> context.getString(R.string.games_reaction_takes_round, nameTwo, lastResolved + 1)
            null -> context.getString(R.string.games_reaction_round_drawn_both_too_early_or, lastResolved + 1)
        }
    }

    val seriesWinner = engine.seriesWinner(board.roundWinners)
    val seriesOver = if (effectiveMode == GameMode.ONLINE) {
        onlineSeriesOver
    } else {
        board.roundWinners.size >= session.bestOf && seriesWinner != null ||
            board.scoreOne >= 4 || board.scoreTwo >= 4
    }
    val displaySeriesWinner = if (effectiveMode == GameMode.ONLINE) onlineSeriesWinner else seriesWinner
    val displayScoreOne = if (effectiveMode == GameMode.ONLINE) onlineState.scoreOne else board.scoreOne
    val displayScoreTwo = if (effectiveMode == GameMode.ONLINE) onlineState.scoreTwo else board.scoreTwo

    LaunchedEffect(seriesOver) {
        if (seriesOver) {
            viewModel.recordMatch(displaySeriesWinner, displayScoreOne, displayScoreTwo)
        }
    }

    // Random wait, then green.
    LaunchedEffect(board.phase) {
        if (effectiveMode == GameMode.ONLINE) return@LaunchedEffect
        if (board.phase == ReactionPhase.READY) {
            delay(Random.nextLong(1000, 4000))
            if (board.phase == ReactionPhase.READY) {
                goAtMs = System.currentTimeMillis()
                board = board.copy(phase = ReactionPhase.GO)
            }
        }
    }

    fun finishRound() {
        val one = board.timeOneMs
        val two = board.timeTwoMs
        val roundWinner: PlayerId? = when {
            one != null && two != null -> if (one < two) PlayerId.ONE else PlayerId.TWO
            one != null -> PlayerId.ONE
            two != null -> PlayerId.TWO
            else -> null
        }
        board = board.copy(
            roundWinners = board.roundWinners + roundWinner,
            scoreOne = board.scoreOne + if (roundWinner == PlayerId.ONE) 1 else 0,
            scoreTwo = board.scoreTwo + if (roundWinner == PlayerId.TWO) 1 else 0,
            message = when {
                one != null && two != null -> context.getString(R.string.games_reaction_ms_ms, nameOne, one, nameTwo, two) +
                    if (roundWinner == PlayerId.ONE) context.getString(R.string.games_reaction_takes_the_round, nameOne) else context.getString(R.string.games_reaction_takes_the_round, nameTwo)
                one != null -> context.getString(R.string.games_reaction_ms_false_started, nameOne, one, nameTwo)
                two != null -> context.getString(R.string.games_reaction_ms_false_started, nameTwo, two, nameOne)
                else -> context.getString(R.string.games_reaction_both_false_started_no_winner_this)
            },
            timeOneMs = null,
            timeTwoMs = null,
            attemptPlayer = PlayerId.ONE,
            phase = ReactionPhase.DONE,
        )
    }

    // Bot takes its attempt after Player One.
    LaunchedEffect(board.attemptPlayer, board.phase, effectiveMode) {
        if (effectiveMode == GameMode.BOT && board.attemptPlayer == PlayerId.TWO && board.phase == ReactionPhase.WAITING && !seriesOver) {
            board = board.copy(botPlaying = true)
            delay(900)
            val botMs = Random.nextLong(200, 480)
            board = board.copy(timeTwoMs = botMs, lastTimeMs = botMs)
            finishRound()
            board = board.copy(botPlaying = false)
        }
    }

    fun startAttempt() {
        board = board.copy(
            phase = ReactionPhase.READY,
            message = context.getString(R.string.games_reaction_wait_for_green_then_tap_as),
        )
    }

    fun onTap() {
        haptics.tap()
        when (board.phase) {
            ReactionPhase.WAITING -> startAttempt()
            ReactionPhase.READY -> {
                // Too early.
                if (board.attemptPlayer == PlayerId.ONE) {
                    if (effectiveMode == GameMode.BOT) {
                        board = board.copy(
                            phase = ReactionPhase.TOO_EARLY,
                            message = context.getString(R.string.games_reaction_tapped_too_early, nameOne),
                            timeTwoMs = Random.nextLong(200, 480),
                        )
                        finishRound()
                    } else {
                        board = board.copy(
                            attemptPlayer = PlayerId.TWO,
                            phase = ReactionPhase.WAITING,
                            message = context.getString(R.string.games_reaction_false_started_tap_start_when_ready, nameOne, nameTwo),
                        )
                    }
                } else {
                    board = board.copy(
                        phase = ReactionPhase.TOO_EARLY,
                        message = context.getString(R.string.games_reaction_tapped_too_early, nameTwo),
                    )
                    finishRound()
                }
            }
            ReactionPhase.GO -> {
                val ms = System.currentTimeMillis() - goAtMs
                if (board.attemptPlayer == PlayerId.ONE) {
                    board = board.copy(
                        lastTimeMs = ms,
                        timeOneMs = ms,
                        attemptPlayer = PlayerId.TWO,
                        phase = ReactionPhase.WAITING,
                        message = if (effectiveMode == GameMode.BOT) {
                            context.getString(R.string.games_reaction_ms_bot_is_up_next, nameOne, ms)
                        } else {
                            context.getString(R.string.games_reaction_ms_tap_start_when_ready, nameOne, ms, nameTwo)
                        },
                    )
                } else {
                    board = board.copy(lastTimeMs = ms, timeTwoMs = ms)
                    finishRound()
                }
            }
            ReactionPhase.TOO_EARLY, ReactionPhase.DONE -> {
                if (board.phase == ReactionPhase.DONE && !seriesOver) {
                    board = board.copy(
                        phase = ReactionPhase.WAITING,
                        message = context.getString(R.string.games_reaction_tap_start_to_begin_round, board.roundWinners.size + 1),
                    )
                }
            }
        }
    }

    fun onTapOnline() {
        haptics.tap()
        if (!onlineInputEnabled) return
        val current = onlineCurrentRound ?: return
        if (seriesOver) return
        if (onlineState.tappedPlayers[current].orEmpty().contains(onlineSlot)) return
        when (onlinePhase) {
            ReactionPhase.GO -> {
                val ms = viewModel.serverNowMs() - onlineGoAtMs
                onlineLastTimeMs = ms
                viewModel.sendOnlineMove(
                    engine.tapJson(current, ms, onlineSlot),
                    viewModel.nextOnlineSequence(),
                    onlineSlot,
                )
                onlinePhase = ReactionPhase.DONE
                onlineMessage = context.getString(R.string.games_reaction_waiting_for_your_partner_s_tap)
            }
            ReactionPhase.READY -> {
                // Too early: counts as no valid tap for this round, and
                // does not end the round for the partner.
                viewModel.sendOnlineMove(
                    engine.tapJson(current, -1, onlineSlot),
                    viewModel.nextOnlineSequence(),
                    onlineSlot,
                )
                onlinePhase = ReactionPhase.DONE
                onlineMessage = context.getString(R.string.games_reaction_too_early_waiting_for_your_partner)
            }
            else -> Unit
        }
    }

    fun reset() {
        if (effectiveMode == GameMode.ONLINE) {
            onlineSetupSent = false
            onlinePhase = ReactionPhase.WAITING
            onlineGoHandledRound = -1
            onlineLastTimeMs = null
            onlineMessage = context.getString(R.string.games_reaction_waiting_for_to_start_the_race, nameOne)
            onlineReportedRound = -1
            onlineState = engine.foldOnlineMoves(emptyList(), null)
            viewModel.resetRecorded()
            viewModel.setOnlineTurnMode(true)
            viewModel.startOnlineMatch(onlineRecord())
            return
        }
        board = GameBoardSnapshot.ReactionBoard()
        viewModel.resetRecorded()
    }

    // Phase 6: returning from the full-screen result via Rematch
    // restarts the game (the old EndGameDialog's Rematch did this
    // inline). This runs before the scaffold content below, so the
    // finished board is reset before the result navigation could
    // re-fire on return.
    LaunchedEffect(rematchRequested) {
        if (rematchRequested) {
            viewModel.clearRematchRequest()
            reset()
        }
    }

    val turnText = when {
        effectiveMode == GameMode.ONLINE && onlineMatchSeed == null ->
            stringResource(R.string.games_reaction_waiting_for_to_start_the_race_2, nameOne)
        effectiveMode == GameMode.ONLINE && seriesOver -> stringResource(R.string.games_race_finished)
        effectiveMode == GameMode.ONLINE ->
            stringResource(R.string.games_reaction_round_of_7_first_to_4, (onlineCurrentRound ?: ONLINE_ROUNDS - 1) + 1)
        seriesOver -> stringResource(R.string.games_race_finished)
        board.attemptPlayer == PlayerId.ONE -> stringResource(R.string.games_reaction_s_attempt_round, nameOne, board.roundWinners.size + 1)
        else -> if (effectiveMode == GameMode.BOT) stringResource(R.string.games_reaction_bot_s_attempt) else stringResource(R.string.games_reaction_s_attempt_round, nameTwo, board.roundWinners.size + 1)
    }

    GameScreenScaffold(
        recordError = recordError,
        onRetryRecord = { viewModel.retryRecordMatch() },
        onDismissRecordError = { viewModel.clearRecordError() },
        title = stringResource(R.string.games_reaction_reaction_race),
        scoreOne = displayScoreOne,
        scoreTwo = displayScoreTwo,
        turnText = turnText,
        mode = effectiveMode,
        onlineConfigured = onlineConfigured,
        isPartnerTurn = false,
        playerOneName = nameOne,
        playerTwoName = nameTwo,
        onlineError = onlineConnection == OnlineConnectionState.ERROR,
        onPlayLocalInstead = { effectiveMode = GameMode.LOCAL },
        onBack = onExit,
        onRematch = { reset() },
        onHome = onExit,
        subtitle = when {
            seriesOver -> stringResource(R.string.games_race_finished)
            effectiveMode == GameMode.ONLINE -> stringResource(
                R.string.games_reaction_round_of,
                (onlineCurrentRound ?: ONLINE_ROUNDS - 1) + 1,
            )
            else -> stringResource(R.string.games_reaction_round_of, board.roundWinners.size + 1)
        },
        viewModel = viewModel,
        onRetryOnline = { viewModel.setOnlineTurnMode(true); viewModel.startOnlineMatch(onlineRecord()) },
        onRefresh = { reset() },
        rematchEnabled = seriesOver,
    ) {
        val colors = DuoPlayThemeTokens.colors
        // The pad IS the board: a paper-shaped card whose fill is the
        // state — teal for GO, coral for a false start, line while
        // waiting. The whole pad is the tap target (a reaction pad
        // should not make you hunt for a small button), and the label
        // is drawn in the readable mark colour for that fill.
        if (effectiveMode == GameMode.ONLINE) {
            val padColor = when (onlinePhase) {
                ReactionPhase.GO -> colors.playerTwo
                ReactionPhase.TOO_EARLY -> colors.playerOne
                else -> colors.line
            }
            val padLabelColor = if (onlinePhase == ReactionPhase.GO ||
                onlinePhase == ReactionPhase.TOO_EARLY
            ) {
                markColorOn(padColor)
            } else {
                colors.ink
            }
            val iTapped = onlineCurrentRound?.let {
                onlineState.tappedPlayers[it].orEmpty().contains(onlineSlot)
            } ?: false
            Card(
                shape = DuoPlayShapes.sheet,
                colors = CardDefaults.cardColors(containerColor = padColor),
                elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1.2f)
                        .clickable(
                            enabled = onlineInputEnabled && !seriesOver && onlineMatchSeed != null &&
                                (onlinePhase == ReactionPhase.GO || onlinePhase == ReactionPhase.READY) && !iTapped,
                            onClick = { onTapOnline() },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = when (onlinePhase) {
                            ReactionPhase.WAITING -> stringResource(R.string.games_reaction_wait_for_green)
                            ReactionPhase.READY -> stringResource(R.string.games_reaction_wait_for_green)
                            ReactionPhase.GO -> stringResource(R.string.games_reaction_tap_now)
                            ReactionPhase.TOO_EARLY -> stringResource(R.string.games_reaction_too_early)
                            ReactionPhase.DONE -> stringResource(R.string.games_reaction_waiting_for_partner)
                        },
                        style = MaterialTheme.typography.headlineMedium,
                        color = padLabelColor,
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(text = onlineMessage, style = MaterialTheme.typography.bodyLarge, color = colors.ink)
            onlineLastTimeMs?.let { ms ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(text = context.getString(R.string.games_reaction_last_reaction_ms, ms), style = MaterialTheme.typography.titleMedium, color = colors.ink)
            }
            Text(
                text = stringResource(R.string.games_reaction_rounds_won_first_to_4_wins, nameOne, displayScoreOne, displayScoreTwo, nameTwo),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
            Text(stringResource(R.string.reaction_each_device_shows_green_from_its_own_clo),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
        } else {
            val padColor = when (board.phase) {
                ReactionPhase.GO -> colors.playerTwo
                ReactionPhase.TOO_EARLY -> colors.playerOne
                else -> colors.line
            }
            val padLabelColor = if (board.phase == ReactionPhase.GO ||
                board.phase == ReactionPhase.TOO_EARLY
            ) {
                markColorOn(padColor)
            } else {
                colors.ink
            }
            Card(
                shape = DuoPlayShapes.sheet,
                colors = CardDefaults.cardColors(containerColor = padColor),
                elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1.2f)
                        .clickable(
                            enabled = !board.botPlaying && !seriesOver,
                            onClick = { onTap() },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = when (board.phase) {
                            ReactionPhase.WAITING -> stringResource(R.string.games_reaction_start)
                            ReactionPhase.READY -> stringResource(R.string.games_reaction_wait_for_green)
                            ReactionPhase.GO -> stringResource(R.string.games_reaction_tap_now)
                            ReactionPhase.TOO_EARLY -> stringResource(R.string.games_reaction_too_early)
                            ReactionPhase.DONE -> stringResource(R.string.games_next_round)
                        },
                        style = MaterialTheme.typography.headlineMedium,
                        color = padLabelColor,
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(text = board.message, style = MaterialTheme.typography.bodyLarge, color = colors.ink)
            board.lastTimeMs?.let { ms ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(text = context.getString(R.string.games_reaction_last_reaction_ms, ms), style = MaterialTheme.typography.titleMedium, color = colors.ink)
            }
            Text(
                text = stringResource(R.string.games_reaction_rounds_won_first_to_4_wins, nameOne, board.scoreOne, board.scoreTwo, nameTwo),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
        }
        if (seriesOver) {
            // Phase 6: the game ends on the full-screen result, not a
            // dialog. Fires once per finished game (LaunchedEffect
            // keyed on Unit inside the game-over branch).
            LaunchedEffect(Unit) {
                // A rematch return restores the finished board:
                // the result is already shown, so do not navigate again.
                if (rematchRequested) return@LaunchedEffect
                onGameOver(
                    displaySeriesWinner,
                    displayScoreOne,
                    displayScoreTwo,
                    context.getString(R.string.games_rounds_line, nameOne, displayScoreOne, displayScoreTwo, nameTwo),
                )
            }
        }
    }
}
