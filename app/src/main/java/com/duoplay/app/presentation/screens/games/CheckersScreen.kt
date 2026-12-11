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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.domain.engine.CheckersEngine
import com.duoplay.app.domain.engine.CheckersMove
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.presentation.viewmodel.GameViewModel
import kotlinx.coroutines.delay
import java.util.UUID

@Composable
fun CheckersScreen(
    mode: GameMode,
    onExit: () -> Unit,
    viewModel: GameViewModel = hiltViewModel(),
) {
    val session = viewModel.session
    val engine = remember { CheckersEngine() }
    val onlineConfigured by viewModel.onlineConfigured.collectAsState()
    var effectiveMode by remember { mutableStateOf(mode) }
    var state by remember { mutableStateOf(engine.newGame()) }
    var selected by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var scoreOne by remember { mutableStateOf(0) }
    var scoreTwo by remember { mutableStateOf(0) }
    val haptics = LocalHapticFeedback.current

    val winner = engine.winner(state)
    val isDraw = engine.isDraw(state)
    val gameOver = winner != null || isDraw
    val movesForCurrent = engine.validMoves(state, state.currentPlayer)

    // Live online play (flexible turn mode: a multi-jump keeps the turn
    // with the jumping piece, so the engine, not alternation, decides
    // whose turn it is).
    val onlineMoves by viewModel.onlineMoves.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    val onlineSyncState by viewModel.onlineSyncState.collectAsState()

    fun onlineRecord(): MatchRecord = MatchRecord(
        id = UUID.randomUUID().toString(),
        pairId = "local",
        gameType = GameType.CHECKERS,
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
    // sequence order. Each landing of a multi-jump chain arrives as its
    // own move, so replaying in order replays the chain exactly.
    // Re-applying a move onto the current state is NOT a no-op in every
    // engine, so the whole ordered list is replayed from
    // engine.newGame() instead. GameViewModel holds every accepted move
    // in sequence order and resets the list on startOnlineMatch, so the
    // replay is exact and also handles rejoining. The turn is published
    // from the engine state after each replay, so a jump that can
    // continue keeps the turn with the jumping player.
    LaunchedEffect(onlineMoves) {
        if (effectiveMode == GameMode.ONLINE) {
            var next = engine.newGame()
            for (move in onlineMoves) {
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
            val move = engine.botMove(state, session.difficulty, kotlin.random.Random.Default)
            state = engine.applyMove(state, move)
            selected = null
        }
    }

    fun reset() {
        state = engine.newGame()
        selected = null
        viewModel.resetRecorded()
        if (effectiveMode == GameMode.ONLINE) {
            startOnline()
        }
    }

    val turnText = when {
        gameOver && winner != null -> if (winner == PlayerId.ONE) "Player One wins" else "Player Two wins"
        gameOver -> "Draw"
        effectiveMode == GameMode.ONLINE && onlineConfigured ->
            if (state.currentPlayer == onlineSlot) {
                if (state.mustContinueFrom != null) "Your move - keep jumping with the same piece" else "Your move"
            } else {
                "Waiting for your partner"
            }
        selected != null -> "Tap a highlighted square to move"
        state.currentPlayer == PlayerId.ONE -> "Player One to move (gold)"
        else -> if (effectiveMode == GameMode.BOT) "Bot is thinking (coral)" else "Player Two to move (coral)"
    }

    GameScreenScaffold(
        title = "Checkers",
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
        val lightSquare = MaterialTheme.colorScheme.surfaceVariant
        val darkSquare = MaterialTheme.colorScheme.primaryContainer
        val highlight = MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
        val kingDot = MaterialTheme.colorScheme.onPrimary
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .pointerInput(state, selected, gameOver) {
                    detectTapGestures { offset ->
                        if (gameOver) return@detectTapGestures
                        if (effectiveMode == GameMode.BOT && state.currentPlayer == PlayerId.TWO) return@detectTapGestures
                        if (effectiveMode == GameMode.ONLINE && onlineConfigured) {
                            // Two devices: only move on this device's turn,
                            // judged by the engine (a multi-jump keeps the
                            // turn), and never while a partner move is still
                            // missing, or the boards diverge.
                            if (state.currentPlayer != onlineSlot) return@detectTapGestures
                            if (onlineSyncState.bufferedMoves.isNotEmpty()) return@detectTapGestures
                        }
                        val step = size.width / 8f
                        val col = (offset.x / step).toInt().coerceIn(0, 7)
                        val row = (offset.y / step).toInt().coerceIn(0, 7)
                        val tapped = row to col
                        val sel = selected
                        if (sel != null) {
                            val move = movesForCurrent.firstOrNull {
                                it.fromRow == sel.first && it.fromCol == sel.second &&
                                    it.toRow == row && it.toCol == col
                            }
                            if (move != null) {
                                val mover = state.currentPlayer
                                val next = engine.applyMove(state, move)
                                if (next != state) {
                                    state = next
                                    selected = null
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    if (effectiveMode == GameMode.ONLINE) {
                                        viewModel.sendOnlineMove(
                                            engine.moveToJson(move),
                                            viewModel.nextOnlineSequence(),
                                            mover,
                                        )
                                        viewModel.setOnlineTurn(next.currentPlayer == onlineSlot)
                                    }
                                }
                                return@detectTapGestures
                            }
                        }
                        val piece = state.board.getOrNull(row)?.getOrNull(col)
                        if (piece?.owner == state.currentPlayer) {
                            selected = tapped
                        } else {
                            selected = null
                        }
                    }
                },
        ) {
            val step = size.width / 8f
            for (r in 0 until 8) {
                for (c in 0 until 8) {
                    val isDark = (r + c) % 2 == 1
                    drawRect(
                        color = if (isDark) darkSquare else lightSquare,
                        topLeft = Offset(c * step, r * step),
                        size = Size(step, step),
                    )
                }
            }
            // Highlight legal destinations for the selected piece.
            selected?.let { sel ->
                movesForCurrent.filter { it.fromRow == sel.first && it.fromCol == sel.second }
                    .forEach { move ->
                        drawRect(
                            color = highlight,
                            topLeft = Offset(move.toCol * step, move.toRow * step),
                            size = Size(step, step),
                        )
                    }
            }
            state.board.forEachIndexed { row, rowList ->
                rowList.forEachIndexed { col, piece ->
                    if (piece != null) {
                        val cx = col * step + step / 2
                        val cy = row * step + step / 2
                        drawCircle(
                            color = if (piece.owner == PlayerId.ONE) gold else coral,
                            radius = step * 0.38f,
                            center = Offset(cx, cy),
                        )
                        if (piece.isKing) {
                            drawCircle(
                                color = kingDot,
                                radius = step * 0.16f,
                                center = Offset(cx, cy),
                            )
                        }
                    }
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
