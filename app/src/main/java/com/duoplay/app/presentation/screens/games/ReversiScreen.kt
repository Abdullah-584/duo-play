package com.duoplay.app.presentation.screens.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import com.duoplay.app.presentation.components.DuoButton
import com.duoplay.app.presentation.components.DuoPlayMotion
import com.duoplay.app.presentation.components.DarkBoardCard
import com.duoplay.app.presentation.components.PlayerSide
import com.duoplay.app.presentation.components.markColorOn
import com.duoplay.app.presentation.components.rememberAnimationsEnabled
import com.duoplay.app.presentation.components.rememberGatedHaptics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.core.util.GameBoardSnapshot
import com.duoplay.app.domain.engine.ReversiEngine
import com.duoplay.app.domain.engine.ReversiMove
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.core.util.reversiChangedCells
import com.duoplay.app.presentation.viewmodel.GameViewModel
import com.duoplay.app.presentation.viewmodel.OnlineConnectionState
import kotlinx.coroutines.delay
import java.util.UUID

@Composable
fun ReversiScreen(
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
    val engine = remember { ReversiEngine() }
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
            save = { GameBoardSnapshot.encodeReversi(it) },
            restore = { GameBoardSnapshot.decodeReversi(it) ?: engine.newGame() },
        ),
    ) { mutableStateOf(engine.newGame()) }
    var scoreOne by rememberSaveable { mutableStateOf(0) }
    var scoreTwo by rememberSaveable { mutableStateOf(0) }
    // Phase 5: settings-gated haptics — off means no vibration anywhere.
    val haptics = rememberGatedHaptics(viewModel.hapticsEnabled)

    val winner = engine.winner(state)
    val isDraw = engine.isDraw(state)
    val gameOver = winner != null || isDraw
    val valid = engine.validMoves(state)
    val discsOne = state.board.sumOf { row -> row.count { it == PlayerId.ONE } }
    val discsTwo = state.board.sumOf { row -> row.count { it == PlayerId.TWO } }

    // Live online play (flexible turn mode: a pass means the same player
    // moves again, so the engine, not alternation, decides whose turn
    // it is).
    val onlineMoves by viewModel.onlineMoves.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    val onlineSyncState by viewModel.onlineSyncState.collectAsState()

    fun onlineRecord(): MatchRecord = MatchRecord(
        id = UUID.randomUUID().toString(),
        pairId = "local",
        gameType = GameType.REVERSI,
        winnerId = null,
        scoreOne = 0,
        scoreTwo = 0,
        playedAtEpochMs = System.currentTimeMillis(),
        mode = GameMode.ONLINE,
    )

    fun startOnline() {
        viewModel.setOnlineTurnMode(true)
        viewModel.startOnlineMatch(onlineRecord())
    }

    LaunchedEffect(effectiveMode) {
        if (effectiveMode == GameMode.ONLINE) {
            startOnline()
        } else {
            viewModel.stopOnlineMatch()
        }
    }

    // Replay every live move from a fresh game on each change, in
    // sequence order, including pass moves, which the engine folds the
    // same way on both devices. Re-applying a move onto the current
    // state is NOT a no-op in every engine, so the whole ordered list
    // is replayed from engine.newGame() instead. GameViewModel holds
    // every accepted move in sequence order and resets the list on
    // startOnlineMatch, so the replay is exact and also handles
    // rejoining. The turn is published from the engine state after each
    // replay, so a pass leaves the turn with the player who moves again.
    LaunchedEffect(onlineMoves) {
        if (effectiveMode == GameMode.ONLINE) {
            var next = engine.newGame()
            for (move in onlineMoves) {
                if (engine.isPassJson(move.moveJson)) {
                    next = engine.pass(next)
                    continue
                }
                val parsed = engine.moveFromJson(move.moveJson) ?: continue
                next = engine.applyMove(next, parsed)
            }
            if (next != state) state = next
            viewModel.setOnlineTurn(next.currentPlayer == onlineSlot)
        }
    }

    LaunchedEffect(gameOver) {
        if (gameOver && !rematchRequested) {
            if (winner == PlayerId.ONE) scoreOne++ else if (winner == PlayerId.TWO) scoreTwo++
            viewModel.recordMatch(winner, scoreOne, scoreTwo)
        }
    }

    LaunchedEffect(state, effectiveMode) {
        if (effectiveMode == GameMode.BOT && !gameOver && state.currentPlayer == PlayerId.TWO) {
            delay(700)
            engine.botMove(state, session.difficulty, kotlin.random.Random.Default)?.let { move ->
                state = engine.applyMove(state, move)
            }
        }
    }

    fun reset() {
        state = engine.newGame()
        viewModel.resetRecorded()
        if (effectiveMode == GameMode.ONLINE) {
            startOnline()
        }
    }

    // Sends an explicit pass when the current player has no legal move.
    // The partner folds the same pass through the engine, so the game
    // can never stall with no legal move and no pass.
    fun passTurn() {
        if (gameOver) return
        if (valid.isNotEmpty()) return
        val mover = state.currentPlayer
        val next = engine.pass(state)
        if (next != state) {
            state = next
            if (effectiveMode == GameMode.ONLINE) {
                viewModel.sendOnlineMove(
                    engine.passToJson(),
                    viewModel.nextOnlineSequence(),
                    mover,
                )
                viewModel.setOnlineTurn(next.currentPlayer == onlineSlot)
            }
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
        gameOver -> "Draw"
        effectiveMode == GameMode.ONLINE && onlineConfigured ->
            if (state.currentPlayer == onlineSlot) {
                if (valid.isEmpty()) "Your move - you have no legal move, pass" else "Your move"
            } else {
                "Waiting for your partner"
            }
        valid.isEmpty() -> "No legal move - pass the turn"
        state.currentPlayer == PlayerId.ONE -> "$nameOne to move (filled disc) - $discsOne discs"
        else -> if (effectiveMode == GameMode.BOT) "Bot is thinking (ring)" else "$nameTwo to move (ring) - $discsTwo discs"
    }

    // Phase 6 board: the placed disc plus every disc the move flips
    // pops (~120 ms), gated on the system animation setting. A pass
    // changes nothing, so nothing pops.
    val animationsEnabled = rememberAnimationsEnabled()
    var prevBoard by remember { mutableStateOf(state.board) }
    val changedCells by remember(state.board) {
        mutableStateOf(reversiChangedCells(prevBoard, state.board))
    }
    LaunchedEffect(state.board) { prevBoard = state.board }
    val popScale = remember { Animatable(1f) }
    LaunchedEffect(changedCells) {
        if (changedCells.isEmpty() || !animationsEnabled) {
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
        title = "Reversi",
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
        // Dark board (v1.18 redesign, spec §4.5): coral FILLED discs
        // with an X mark for player one, teal RINGED discs for player
        // two. Legal moves are hinted with a dot in the mover's tint.
        DarkBoardCard {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                .pointerInput(state, gameOver) {
                    detectTapGestures { offset ->
                        if (gameOver) return@detectTapGestures
                        if (effectiveMode == GameMode.BOT && state.currentPlayer == PlayerId.TWO) return@detectTapGestures
                        if (effectiveMode == GameMode.ONLINE && onlineConfigured) {
                            // Two devices: only move on this device's turn,
                            // judged by the engine (a pass means the same
                            // player moves again), and never while a partner
                            // move is still missing, or the boards diverge.
                            if (state.currentPlayer != onlineSlot) return@detectTapGestures
                            if (onlineSyncState.bufferedMoves.isNotEmpty()) return@detectTapGestures
                        }
                        val step = size.width / 8f
                        val col = (offset.x / step).toInt().coerceIn(0, 7)
                        val row = (offset.y / step).toInt().coerceIn(0, 7)
                        val move = ReversiMove(row, col)
                        if (move !in valid) return@detectTapGestures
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
                                viewModel.setOnlineTurn(next.currentPlayer == onlineSlot)
                            }
                        }
                    }
                },
            ) {
                val step = size.width / 8f
                for (i in 1 until 8) {
                    drawLine(
                        colors.line,
                        Offset(i * step, 0f),
                        Offset(i * step, size.height),
                        strokeWidth = 2f,
                    )
                    drawLine(
                        colors.line,
                        Offset(0f, i * step),
                        Offset(size.width, i * step),
                        strokeWidth = 2f,
                    )
                }
                val hintColor = if (state.currentPlayer == PlayerId.ONE) {
                    colors.coralTint
                } else {
                    colors.tealTint
                }
                valid.forEach { move ->
                    drawCircle(
                        hintColor,
                        radius = step * 0.14f,
                        center = Offset(move.col * step + step / 2, move.row * step + step / 2),
                    )
                }
                state.board.forEachIndexed { row, rowList ->
                    rowList.forEachIndexed { col, player ->
                        if (player != null) {
                            val center = Offset(col * step + step / 2, row * step + step / 2)
                            val r = step * 0.4f
                            fun drawDisc() {
                                if (player == PlayerId.ONE) {
                                    drawCircle(colors.playerOne, radius = r, center = center)
                                    val mark = markColorOn(colors.playerOne)
                                    val mr = r * 0.45f
                                    val stroke = r * 0.2f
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
                                        radius = r,
                                        center = center,
                                        style = Stroke(width = r * 0.32f),
                                    )
                                }
                            }
                            if (row to col in changedCells) {
                                withTransform({
                                    scale(popScale.value, popScale.value, center)
                                }) {
                                    drawDisc()
                                }
                            } else {
                                drawDisc()
                            }
                        }
                    }
                }
            }
        }
        if (!gameOver && valid.isEmpty()) {
            Spacer(modifier = Modifier.height(12.dp))
            DuoButton(text = "Pass", onClick = { passTurn() })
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
                    "Discs: $nameOne $discsOne - $discsTwo $nameTwo.",
                )
            }
        }
    }
}
