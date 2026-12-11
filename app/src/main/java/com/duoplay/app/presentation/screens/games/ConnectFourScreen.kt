package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.domain.engine.ConnectFourEngine
import com.duoplay.app.domain.engine.ConnectFourMove
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.presentation.viewmodel.GameViewModel
import kotlinx.coroutines.delay
import java.util.UUID

@Composable
fun ConnectFourScreen(
    mode: GameMode,
    onExit: () -> Unit,
    viewModel: GameViewModel = hiltViewModel(),
) {
    val session = viewModel.session
    val engine = remember { ConnectFourEngine() }
    val onlineConfigured by viewModel.onlineConfigured.collectAsState()
    var effectiveMode by remember { mutableStateOf(mode) }
    var state by remember { mutableStateOf(engine.newGame()) }
    var scoreOne by remember { mutableStateOf(0) }
    var scoreTwo by remember { mutableStateOf(0) }
    val haptics = LocalHapticFeedback.current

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
        if (gameOver) {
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
        viewModel.resetRecorded()
        if (effectiveMode == GameMode.ONLINE) {
            viewModel.setOnlineTurnMode(false)
            viewModel.startOnlineMatch(onlineRecord())
        }
    }

    val turnText = when {
        gameOver && winner != null -> if (winner == PlayerId.ONE) "Player One wins" else "Player Two wins"
        gameOver -> "Board full. Draw."
        effectiveMode == GameMode.ONLINE && onlineConfigured ->
            if (onlineIsMyTurn) "Your move" else "Waiting for your partner"
        state.currentPlayer == PlayerId.ONE -> "Player One to drop (gold)"
        else -> if (effectiveMode == GameMode.BOT) "Bot is thinking (coral)" else "Player Two to drop (coral)"
    }

    GameScreenScaffold(
        title = "Connect Four",
        scoreOne = scoreOne,
        scoreTwo = scoreTwo,
        turnText = turnText,
        mode = effectiveMode,
        onlineConfigured = onlineConfigured,
        isPartnerTurn = effectiveMode == GameMode.ONLINE && onlineConfigured &&
            state.currentPlayer != onlineSlot,
        onPlayLocalInstead = { effectiveMode = GameMode.LOCAL },
        onBack = onExit,
        onRematch = { reset() },
        onHome = onExit,
    ) {
        val gold = MaterialTheme.colorScheme.secondary
        val coral = MaterialTheme.colorScheme.tertiary
        val boardColor = MaterialTheme.colorScheme.primary
        val emptyColor = MaterialTheme.colorScheme.surfaceVariant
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
                        val move = ConnectFourMove(column)
                        val mover = state.currentPlayer
                        val next = engine.applyMove(state, move)
                        if (next != state) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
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
            drawRect(boardColor)
            val cellW = size.width / 7
            val cellH = size.height / 6
            for (row in 0 until 6) {
                for (col in 0 until 7) {
                    val cx = col * cellW + cellW / 2
                    val cy = row * cellH + cellH / 2
                    val r = minOf(cellW, cellH) * 0.38f
                    val player = state.board.getOrNull(row)?.getOrNull(col)
                    drawCircle(
                        color = when (player) {
                            PlayerId.ONE -> gold
                            PlayerId.TWO -> coral
                            null -> emptyColor
                        },
                        radius = r,
                        center = Offset(cx, cy),
                    )
                }
            }
        }
        if (gameOver) {
            EndGameDialog(
                title = when {
                    winner == PlayerId.ONE -> "Player One wins"
                    winner == PlayerId.TWO -> if (effectiveMode == GameMode.BOT) "Bot wins" else "Player Two wins"
                    else -> "Draw"
                },
                subtitle = "Score: Player One $scoreOne - $scoreTwo Player Two.",
                onRematch = { reset() },
                onHome = onExit,
            )
        }
    }
}
