package com.duoplay.app.presentation.screens.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import com.duoplay.app.R
import com.duoplay.app.presentation.components.DuoPlayMotion
import com.duoplay.app.presentation.components.PaperBoardCard
import com.duoplay.app.presentation.components.markColorOn
import com.duoplay.app.presentation.components.PlayerSide
import com.duoplay.app.presentation.components.rememberAnimationsEnabled
import com.duoplay.app.presentation.components.rememberGatedHaptics
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.core.util.GameBoardSnapshot
import com.duoplay.app.core.util.rangeToApply
import com.duoplay.app.domain.engine.GomokuEngine
import com.duoplay.app.domain.engine.GomokuMove
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.core.util.gomokuWinningLine
import com.duoplay.app.core.util.gridLastMove
import com.duoplay.app.presentation.viewmodel.GameViewModel
import com.duoplay.app.presentation.viewmodel.OnlineConnectionState
import kotlinx.coroutines.delay
import java.util.UUID

@Composable
fun GomokuScreen(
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
    val session = viewModel.session
    val engine = remember { GomokuEngine() }
    val onlineConfigured by viewModel.onlineConfigured.collectAsState()
    val recordError by viewModel.recordError.collectAsState()
    val nameOne by viewModel.playerOneName.collectAsState()
    val nameTwo by viewModel.playerTwoName.collectAsState()
    val onlineConnection by viewModel.onlineConnection.collectAsState()
    // Phase 6: whether the result screen asked for a rematch
    // (see GameViewModel.rematchRequested). Read at composition
    // time, so the record effect, the restart effect and the
    // result navigation below all agree about a rematch return.
    val rematchRequested by viewModel.rematchRequested.collectAsState()
    var effectiveMode by remember { mutableStateOf(mode) }
    // Board survives rotation and process death (Phase 4 item 9):
    // the board encodes to one String that rememberSaveable persists.
    // A corrupt snapshot restarts the game instead of crashing.
    var state by rememberSaveable(
        stateSaver = Saver(
            save = { GameBoardSnapshot.encodeGomoku(it) },
            restore = { GameBoardSnapshot.decodeGomoku(it) ?: engine.newGame() },
        ),
    ) { mutableStateOf(engine.newGame()) }
    var scoreOne by rememberSaveable { mutableStateOf(0) }
    var scoreTwo by rememberSaveable { mutableStateOf(0) }
    // Phase 5: settings-gated haptics — off means no vibration anywhere.
    val haptics = rememberGatedHaptics(viewModel.hapticsEnabled)

    // Live online play (strict turn mode: turns alternate by sequence
    // parity, same as Tic Tac Toe — see README, "Live online play").
    val onlineMoves by viewModel.onlineMoves.collectAsState()
    val onlineMatchId by viewModel.onlineMatchId.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    val onlineIsMyTurn by viewModel.onlineIsMyTurn.collectAsState()
    val onlineSyncState by viewModel.onlineSyncState.collectAsState()

    // Phase 2 input gate: online taps only once the match is READY
    // (id known, initial moves applied, channel subscribed) and it
    // is this device's turn. On one shared phone (online not
    // configured) both players tap here, so the turn half is skipped
    // and only READY gates. Local/bot modes are unaffected.
    val onlineInputEnabled = effectiveMode != GameMode.ONLINE ||
        (onlineConnection == OnlineConnectionState.READY &&
            (!onlineConfigured || onlineIsMyTurn))

    fun onlineRecord(): MatchRecord = MatchRecord(
        id = UUID.randomUUID().toString(),
        pairId = "local",
        gameType = GameType.GOMOKU,
        winnerId = null,
        scoreOne = 0,
        scoreTwo = 0,
        playedAtEpochMs = System.currentTimeMillis(),
        mode = GameMode.ONLINE,
    )

    // Starting or leaving online mode starts or stops the live match.
    // A rematch starts a fresh online match with a new match id.
    LaunchedEffect(effectiveMode) {
        if (effectiveMode == GameMode.ONLINE) {
            viewModel.setOnlineTurnMode(false)
            viewModel.startOnlineMatch(onlineRecord())
        } else {
            viewModel.stopOnlineMatch()
        }
    }

    // Phase 2 incremental fold: fold only the new tail of the move
    // list onto the already-folded board, kept separate from the
    // displayed [state] (which already includes this device's
    // optimistic stone, arriving again in the list). A range
    // starting at 0 (first fold, rejoin, list reset) rebuilds from
    // a fresh game, exactly as the old full replay did.
    var appliedOnlineCount by remember(onlineMatchId) { mutableIntStateOf(0) }
    var foldedOnlineState by remember(onlineMatchId) { mutableStateOf(engine.newGame()) }
    LaunchedEffect(onlineMoves, onlineMatchId) {
        if (effectiveMode == GameMode.ONLINE) {
            val range = rangeToApply(appliedOnlineCount, onlineMoves.size)
            if (range != null) {
                var next = if (range.first == 0) engine.newGame() else foldedOnlineState
                for (i in range) {
                    val parsed = engine.moveFromJson(onlineMoves[i].moveJson) ?: continue
                    next = engine.applyMove(next, parsed)
                }
                foldedOnlineState = next
                appliedOnlineCount = onlineMoves.size
                if (next != state) state = next
            } else if (onlineMoves.isEmpty() && foldedOnlineState != state) {
                // New match (incl. start-new from a resume offer):
                // the folded board was reset by the match-id key,
                // so the display resets with it even though no
                // move has arrived yet.
                state = foldedOnlineState
            }
        }
    }

    val winner = engine.winner(state)
    val isDraw = engine.isDraw(state)
    val gameOver = winner != null || isDraw

    LaunchedEffect(gameOver) {
        if (gameOver && !rematchRequested) {
            if (winner == PlayerId.ONE) scoreOne++ else if (winner == PlayerId.TWO) scoreTwo++
            viewModel.recordMatch(winner, scoreOne, scoreTwo)
        }
    }

    LaunchedEffect(state, effectiveMode) {
        if (effectiveMode == GameMode.BOT && !gameOver && state.currentPlayer == PlayerId.TWO) {
            delay(700)
            val move = engine.botMove(state, session.difficulty, kotlin.random.Random.Default)
            state = engine.applyMove(state, move)
        }
    }

    fun reset() {
        state = engine.newGame()
        viewModel.resetRecorded()
        if (effectiveMode == GameMode.ONLINE) {
            viewModel.setOnlineTurnMode(false)
            viewModel.startOnlineMatch(onlineRecord())
        }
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
        gameOver && winner != null -> if (winner == PlayerId.ONE) stringResource(R.string.games_player_wins, nameOne) else stringResource(R.string.games_player_wins, nameTwo)
        gameOver -> stringResource(R.string.games_board_full_draw)
        effectiveMode == GameMode.ONLINE && onlineConfigured ->
            if (onlineIsMyTurn) stringResource(R.string.games_your_move_text) else stringResource(R.string.games_waiting_for_partner_text)
        state.currentPlayer == PlayerId.ONE -> stringResource(R.string.games_gomoku_to_place_filled_disc, nameOne)
        else -> if (effectiveMode == GameMode.BOT) stringResource(R.string.games_gomoku_bot_is_thinking_ring) else stringResource(R.string.games_gomoku_to_place_ring, nameTwo)
    }

    // Phase 6 board: the last move (for the placement pop) is the
    // one cell that filled since the previous board.
    val animationsEnabled = rememberAnimationsEnabled()
    var prevBoard by remember { mutableStateOf(state.board) }
    val lastMove by remember(state.board) {
        mutableStateOf(gridLastMove(prevBoard, state.board))
    }
    LaunchedEffect(state.board) { prevBoard = state.board }
    val winningLine by remember(state.board) {
        mutableStateOf(gomokuWinningLine(state.board))
    }
    val popScale = remember { Animatable(1f) }
    LaunchedEffect(lastMove) {
        if (lastMove == null || !animationsEnabled) {
            popScale.snapTo(1f)
            return@LaunchedEffect
        }
        popScale.snapTo(DuoPlayMotion.PLACEMENT_POP_PEAK)
        popScale.animateTo(1f, tween(DuoPlayMotion.PLACEMENT_POP_MS))
    }

    GameScreenScaffold(
        recordError = recordError,
        onRetryRecord = { viewModel.retryRecordMatch() },
        onDismissRecordError = { viewModel.clearRecordError() },
        title = stringResource(R.string.games_gomoku_gomoku),
        scoreOne = scoreOne,
        scoreTwo = scoreTwo,
        turnText = turnText,
        turnPlayer = if (gameOver) {
            null
        } else {
            if (state.currentPlayer == PlayerId.ONE) PlayerSide.ONE else PlayerSide.TWO
        },
        turnPlayerName = if (state.currentPlayer == PlayerId.ONE) {
            nameOne
        } else if (effectiveMode == GameMode.BOT) {
            stringResource(R.string.bot)
        } else {
            nameTwo
        },
        mode = effectiveMode,
        onlineConfigured = onlineConfigured,
        isPartnerTurn = effectiveMode == GameMode.ONLINE && onlineConfigured &&
            state.currentPlayer != onlineSlot,
        playerOneName = nameOne,
        playerTwoName = nameTwo,
        onlineError = onlineConnection == OnlineConnectionState.ERROR,
        onPlayLocalInstead = { effectiveMode = GameMode.LOCAL },
        onBack = onExit,
        onRematch = { reset() },
        onHome = onExit,
        bestOf = session.bestOf,
        round = if (gameOver) null else scoreOne + scoreTwo + 1,
        viewModel = viewModel,
        onRetryOnline = { viewModel.setOnlineTurnMode(false); viewModel.startOnlineMatch(onlineRecord()) },
        onRefresh = { reset() },
        rematchEnabled = gameOver,
    ) {
        val colors = DuoPlayThemeTokens.colors
        // Paper board card: P1 stones are filled coral discs, P2
        // stones are teal rings — shape as well as colour, which
        // matters on a 15x15 board where the stones are small.
        PaperBoardCard {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                .pointerInput(state, gameOver, onlineInputEnabled, onlineSyncState) {
                    detectTapGestures { offset ->
                        if (gameOver) return@detectTapGestures
                        if (effectiveMode == GameMode.BOT && state.currentPlayer == PlayerId.TWO) return@detectTapGestures
                        if (effectiveMode == GameMode.ONLINE) {
                            // Only move once READY and on this device's
                            // turn, and never while a partner move is
                            // still missing (a gap in the sequence), or
                            // the boards diverge.
                            if (!onlineInputEnabled) return@detectTapGestures
                            if (onlineConfigured && onlineSyncState.bufferedMoves.isNotEmpty()) return@detectTapGestures
                        }
                        val step = size.width / 15f
                        val col = ((offset.x / step).toInt()).coerceIn(0, 14)
                        val row = ((offset.y / step).toInt()).coerceIn(0, 14)
                        val move = GomokuMove(row, col)
                        val mover = state.currentPlayer
                        val next = engine.applyMove(state, move)
                        if (next != state) {
                            haptics.place()
                            state = next
                            if (effectiveMode == GameMode.ONLINE) {
                                viewModel.sendOnlineMove(
                                    engine.moveToJson(move),
                                    viewModel.nextOnlineSequence(),
                                    mover,
                                )
                            }
                        }
                    }
                },
            ) {
                val step = size.width / 15f
                for (i in 0 until 15) {
                    val pos = i * step + step / 2
                    drawLine(colors.line, Offset(step / 2, pos), Offset(size.width - step / 2, pos), strokeWidth = 2f)
                    drawLine(colors.line, Offset(pos, step / 2), Offset(pos, size.height - step / 2), strokeWidth = 2f)
                }
                state.board.forEachIndexed { row, rowList ->
                    rowList.forEachIndexed { col, player ->
                        if (player != null) {
                            val center = Offset(col * step + step / 2, row * step + step / 2)
                            fun drawStone() {
                                if (player == PlayerId.ONE) {
                                    drawCircle(
                                        colors.playerOne,
                                        radius = step * 0.42f,
                                        center = center,
                                    )
                                    // Small X in the readable mark colour,
                                    // so a stone is never colour alone.
                                    val mark = markColorOn(colors.playerOne)
                                    val mr = step * 0.16f
                                    val stroke = step * 0.07f
                                    drawLine(
                                        mark,
                                        Offset(center.x - mr, center.y - mr),
                                        Offset(center.x + mr, center.y + mr),
                                        strokeWidth = stroke,
                                        cap = StrokeCap.Round,
                                    )
                                    drawLine(
                                        mark,
                                        Offset(center.x + mr, center.y - mr),
                                        Offset(center.x - mr, center.y + mr),
                                        strokeWidth = stroke,
                                        cap = StrokeCap.Round,
                                    )
                                } else {
                                    drawCircle(
                                        colors.playerTwo,
                                        radius = step * 0.42f,
                                        center = center,
                                        style = Stroke(width = step * 0.16f),
                                    )
                                }
                            }
                            if (lastMove == row to col) {
                                withTransform({
                                    scale(popScale.value, popScale.value, center)
                                }) {
                                    drawStone()
                                }
                            } else {
                                drawStone()
                            }
                        }
                    }
                }
                // Winning line struck through the five winning stones.
                val line = winningLine
                if (line != null && winner != null) {
                    val first = line.first()
                    val last = line.last()
                    drawLine(
                        if (winner == PlayerId.ONE) colors.playerOne else colors.playerTwo,
                        Offset(first.second * step + step / 2, first.first * step + step / 2),
                        Offset(last.second * step + step / 2, last.first * step + step / 2),
                        strokeWidth = size.width * 0.0175f,
                        cap = StrokeCap.Round,
                        alpha = 0.85f,
                    )
                }
            }
        }
        if (gameOver) {
            // Phase 6: the game ends on the full-screen result, not a
            // dialog. Fires once per finished game (LaunchedEffect
            // keyed on Unit inside the game-over branch).
            LaunchedEffect(Unit) {
                // A rematch return restores the finished board:
                // the result is already shown, so do not navigate again.
                if (rematchRequested) return@LaunchedEffect
                onGameOver(
                    winner,
                    scoreOne,
                    scoreTwo,
                    context.getString(R.string.games_score_line, nameOne, scoreOne, scoreTwo, nameTwo),
                )
            }
        }
    }
}
