package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.domain.engine.ReversiEngine
import com.duoplay.app.domain.engine.ReversiMove
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.presentation.viewmodel.GameViewModel
import kotlinx.coroutines.delay
import java.util.UUID

@Composable
fun ReversiScreen(
    mode: GameMode,
    onExit: () -> Unit,
    viewModel: GameViewModel = hiltViewModel(),
) {
    val session = viewModel.session
    val engine = remember { ReversiEngine() }
    val onlineConfigured by viewModel.onlineConfigured.collectAsState()
    var effectiveMode by remember { mutableStateOf(mode) }
    var state by remember { mutableStateOf(engine.newGame()) }
    var scoreOne by remember { mutableStateOf(0) }
    var scoreTwo by remember { mutableStateOf(0) }
    val haptics = LocalHapticFeedback.current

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
        if (gameOver) {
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

    val turnText = when {
        gameOver && winner != null -> if (winner == PlayerId.ONE) "Player One wins" else "Player Two wins"
        gameOver -> "Draw"
        effectiveMode == GameMode.ONLINE && onlineConfigured ->
            if (state.currentPlayer == onlineSlot) {
                if (valid.isEmpty()) "Your move - you have no legal move, pass" else "Your move"
            } else {
                "Waiting for your partner"
            }
        valid.isEmpty() -> "No legal move - pass the turn"
        state.currentPlayer == PlayerId.ONE -> "Player One to move (gold) - $discsOne discs"
        else -> if (effectiveMode == GameMode.BOT) "Bot is thinking (coral)" else "Player Two to move (coral) - $discsTwo discs"
    }

    GameScreenScaffold(
        title = "Reversi",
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
        val boardColor = MaterialTheme.colorScheme.primaryContainer
        val hintColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
        val gridColor = MaterialTheme.colorScheme.outline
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
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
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
            drawRect(boardColor)
            for (i in 1 until 8) {
                drawLine(
                    gridColor,
                    Offset(i * step, 0f),
                    Offset(i * step, size.height),
                    strokeWidth = 2f,
                )
                drawLine(
                    gridColor,
                    Offset(0f, i * step),
                    Offset(size.width, i * step),
                    strokeWidth = 2f,
                )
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
                        drawCircle(
                            color = if (player == PlayerId.ONE) gold else coral,
                            radius = step * 0.4f,
                            center = Offset(col * step + step / 2, row * step + step / 2),
                        )
                    }
                }
            }
        }
        if (!gameOver && valid.isEmpty()) {
            Spacer(modifier = Modifier.height(12.dp))
            Button(onClick = { passTurn() }) {
                Text("Pass")
            }
        }
        if (gameOver) {
            EndGameDialog(
                title = when {
                    winner == PlayerId.ONE -> "Player One wins"
                    winner == PlayerId.TWO -> if (effectiveMode == GameMode.BOT) "Bot wins" else "Player Two wins"
                    else -> "Draw"
                },
                subtitle = "Discs: Player One $discsOne - $discsTwo Player Two.",
                onRematch = { reset() },
                onHome = onExit,
            )
        }
    }
}
