package com.duoplay.app.presentation.screens.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.core.util.connectFourLandingRow
import com.duoplay.app.core.util.connectFourWinningLine
import com.duoplay.app.core.util.gridLastMove
import com.duoplay.app.presentation.components.DarkBoardCard
import com.duoplay.app.presentation.components.DuoPlayMotion
import com.duoplay.app.presentation.components.markColorOn
import com.duoplay.app.presentation.components.rememberAnimationsEnabled
import com.duoplay.app.presentation.components.PlayerSide
import com.duoplay.app.presentation.components.rememberGatedHaptics
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.core.util.GameBoardSnapshot
import com.duoplay.app.domain.engine.ConnectFourEngine
import com.duoplay.app.domain.engine.ConnectFourMove
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.presentation.viewmodel.GameViewModel
import com.duoplay.app.presentation.viewmodel.OnlineConnectionState
import kotlinx.coroutines.delay
import java.util.UUID

@Composable
fun ConnectFourScreen(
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
    val session = viewModel.session
    val engine = remember { ConnectFourEngine() }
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
            save = { GameBoardSnapshot.encodeConnectFour(it) },
            restore = { GameBoardSnapshot.decodeConnectFour(it) ?: engine.newGame() },
        ),
    ) { mutableStateOf(engine.newGame()) }
    var scoreOne by rememberSaveable { mutableStateOf(0) }
    var scoreTwo by rememberSaveable { mutableStateOf(0) }
    // Phase 5: settings-gated haptics — off means no vibration anywhere.
    val haptics = rememberGatedHaptics(viewModel.hapticsEnabled)
    // The column the last tap was in, for the dashed drop-preview
    // circle (v1.18 redesign, spec §4.5): it marks where the current
    // player's disc would land in that column.
    var previewColumn by remember { mutableStateOf<Int?>(null) }

    // Live online play (strict turn mode: turns alternate by sequence
    // parity, same as Tic Tac Toe — see README, "Live online play").
    val onlineMoves by viewModel.onlineMoves.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    val onlineIsMyTurn by viewModel.onlineIsMyTurn.collectAsState()
    val onlineSyncState by viewModel.onlineSyncState.collectAsState()

    fun onlineRecord(): MatchRecord = MatchRecord(
        id = UUID.randomUUID().toString(),
        pairId = "local",
        gameType = GameType.CONNECT_FOUR,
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

    // Apply every live move to the board, in sequence order. The whole
    // ordered list is replayed from a fresh game on each change: unlike
    // Tic Tac Toe, re-applying a Connect Four move is NOT a no-op (a
    // repeated column drop stacks another disc), so folding onto the
    // current board would corrupt it. Replaying from a fresh game is
    // exact — the list holds every accepted move in sequence order —
    // and also handles rejoining a match the partner already started.
    LaunchedEffect(onlineMoves) {
        if (effectiveMode == GameMode.ONLINE) {
            var next = engine.newGame()
            for (move in onlineMoves) {
                val parsed = engine.moveFromJson(move.moveJson) ?: continue
                next = engine.applyMove(next, parsed)
            }
            if (next != state) state = next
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
            delay(650)
            val move = engine.botMove(state, session.difficulty, kotlin.random.Random.Default)
            state = engine.applyMove(state, move)
        }
    }

    fun reset() {
        state = engine.newGame()
        previewColumn = null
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
        gameOver && winner != null -> if (winner == PlayerId.ONE) "$nameOne wins" else "$nameTwo wins"
        gameOver -> "Board full. Draw."
        effectiveMode == GameMode.ONLINE && onlineConfigured ->
            if (onlineIsMyTurn) "Your move" else "Waiting for your partner"
        state.currentPlayer == PlayerId.ONE -> "$nameOne to drop (X)"
        else -> if (effectiveMode == GameMode.BOT) "Bot is thinking (O)" else "$nameTwo to drop (O)"
    }

    // Phase 6 board: the last move (for the tint and the placement
    // pop) is the one cell that filled since the previous board. A
    // reset or a replay fills none / several at once, so no pop.
    val animationsEnabled = rememberAnimationsEnabled()
    var prevBoard by remember { mutableStateOf(state.board) }
    val lastMove by remember(state.board) {
        mutableStateOf(gridLastMove(prevBoard, state.board))
    }
    LaunchedEffect(state.board) { prevBoard = state.board }
    val winningLine by remember(state.board) {
        mutableStateOf(connectFourWinningLine(state.board))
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
        title = GameType.CONNECT_FOUR.title,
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
            "Bot"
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
        onlineConnection = onlineConnection,
        onRefresh = { reset() },
        rematchEnabled = gameOver,
    ) {
        val colors = DuoPlayThemeTokens.colors
        // Dark board (v1.18 redesign, spec §4.5 / pg-06): a dark card
        // with dark holes, discs in the theme's P1/P2 colours with
        // X/O marks, a small column chevron above each column, and a
        // dashed circle in the current player's colour marking where
        // a disc would land in the last-tapped column.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            for (col in 0 until 7) {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = null,
                        tint = if (gameOver) colors.bodyText else if (state.currentPlayer == PlayerId.ONE) colors.playerOne else colors.playerTwo,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        DarkBoardCard {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(7f / 6f)
                    .pointerInput(state, gameOver) {
                    detectTapGestures { offset ->
                        if (gameOver) return@detectTapGestures
                        if (effectiveMode == GameMode.BOT && state.currentPlayer == PlayerId.TWO) return@detectTapGestures
                        if (effectiveMode == GameMode.ONLINE && onlineConfigured) {
                            // Two devices: only move on this device's turn,
                            // and never while a partner move is still missing
                            // (a gap in the sequence), or the boards diverge.
                            if (!onlineIsMyTurn) return@detectTapGestures
                            if (onlineSyncState.bufferedMoves.isNotEmpty()) return@detectTapGestures
                        }
                        val column = (offset.x / (size.width / 7)).toInt().coerceIn(0, 6)
                        previewColumn = column
                        val move = ConnectFourMove(column)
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
                val cellW = size.width / 7
                val cellH = size.height / 6
                for (row in 0 until 6) {
                    for (col in 0 until 7) {
                        val cx = col * cellW + cellW / 2
                        val cy = row * cellH + cellH / 2
                        val r = minOf(cellW, cellH) * 0.38f
                        val player = state.board.getOrNull(row)?.getOrNull(col)
                        fun drawDisc() {
                            when (player) {
                                PlayerId.ONE -> {
                                    drawCircle(colors.playerOne, radius = r, center = Offset(cx, cy))
                                    val mark = markColorOn(colors.playerOne)
                                    val mr = r * 0.45f
                                    val stroke = r * 0.22f
                                    drawLine(
                                        mark,
                                        Offset(cx - mr, cy - mr),
                                        Offset(cx + mr, cy + mr),
                                        strokeWidth = stroke,
                                        cap = StrokeCap.Round,
                                    )
                                    drawLine(
                                        mark,
                                        Offset(cx + mr, cy - mr),
                                        Offset(cx - mr, cy + mr),
                                        strokeWidth = stroke,
                                        cap = StrokeCap.Round,
                                    )
                                }
                                PlayerId.TWO -> {
                                    drawCircle(colors.playerTwo, radius = r, center = Offset(cx, cy))
                                    drawCircle(
                                        markColorOn(colors.playerTwo),
                                        radius = r * 0.55f,
                                        center = Offset(cx, cy),
                                        style = Stroke(width = r * 0.22f),
                                    )
                                }
                                null -> drawCircle(colors.background, radius = r, center = Offset(cx, cy))
                            }
                        }
                        if (lastMove == row to col) {
                            // Quick scale pop (~120 ms) on the dropped
                            // disc, gated on the system animation setting.
                            withTransform({
                                scale(popScale.value, popScale.value, Offset(cx, cy))
                            }) {
                                drawDisc()
                            }
                        } else {
                            drawDisc()
                        }
                    }
                }
                // Dashed drop preview: where the current player's disc
                // would land in the last-tapped column (nothing when
                // the game is over or that column is full).
                if (!gameOver) {
                    val previewCol = previewColumn
                    val landingRow = previewCol?.let { connectFourLandingRow(state.board, it) }
                    if (previewCol != null && landingRow != null) {
                        val cx = previewCol * cellW + cellW / 2
                        val cy = landingRow * cellH + cellH / 2
                        val r = minOf(cellW, cellH) * 0.38f
                        val previewColor = if (state.currentPlayer == PlayerId.ONE) {
                            colors.playerOne
                        } else {
                            colors.playerTwo
                        }
                        drawCircle(
                            color = previewColor,
                            radius = r,
                            center = Offset(cx, cy),
                            style = Stroke(
                                width = r * 0.18f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
                            ),
                        )
                    }
                }
                // Winning line struck through the four winning cells.
                val line = winningLine
                if (line != null && winner != null) {
                    val first = line.first()
                    val last = line.last()
                    drawLine(
                        if (winner == PlayerId.ONE) colors.playerOne else colors.playerTwo,
                        Offset(first.second * cellW + cellW / 2, first.first * cellH + cellH / 2),
                        Offset(last.second * cellW + cellW / 2, last.first * cellH + cellH / 2),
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
                    "Score: $nameOne $scoreOne - $scoreTwo $nameTwo.",
                )
            }
        }
    }
}
