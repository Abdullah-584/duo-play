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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.domain.engine.TicTacToeEngine
import com.duoplay.app.domain.engine.TicTacToeMove
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.presentation.viewmodel.GameViewModel
import kotlinx.coroutines.delay
import java.util.UUID

@Composable
fun TicTacToeScreen(
    mode: GameMode,
    onExit: () -> Unit,
    viewModel: GameViewModel = hiltViewModel(),
) {
    val session = viewModel.session
    val engine = remember { TicTacToeEngine() }
    val onlineConfigured by viewModel.onlineConfigured.collectAsState()
    var effectiveMode by remember { mutableStateOf(mode) }
    var state by remember { mutableStateOf(engine.newGame()) }
    var scoreOne by remember { mutableStateOf(0) }
    var scoreTwo by remember { mutableStateOf(0) }
    val haptics = LocalHapticFeedback.current

    // Live online play (Tic Tac Toe is the reference game wired
    // end-to-end; the other games use the same pattern, see README).
    val onlineMoves by viewModel.onlineMoves.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    val onlineIsMyTurn by viewModel.onlineIsMyTurn.collectAsState()
    val onlineSyncState by viewModel.onlineSyncState.collectAsState()

    fun onlineRecord(): MatchRecord = MatchRecord(
        id = UUID.randomUUID().toString(),
        pairId = "local",
        gameType = GameType.TIC_TAC_TOE,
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
            viewModel.startOnlineMatch(onlineRecord())
        } else {
            viewModel.stopOnlineMatch()
        }
    }

    // Apply every live move to the board, in sequence order. Moves
    // already on the board (including this device's own moves, which
    // were applied on tap) are no-ops in the engine, so folding the
    // whole list on each change is safe and also handles rejoining a
    // match the partner already started.
    LaunchedEffect(onlineMoves) {
        if (effectiveMode == GameMode.ONLINE) {
            var next = state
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

    // Bot takes its turn after a short pause.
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
            viewModel.startOnlineMatch(onlineRecord())
        }
    }

    val turnText = when {
        gameOver && winner != null -> if (winner == PlayerId.ONE) "Player One wins this round" else "Player Two wins this round"
        gameOver -> "Draw"
        effectiveMode == GameMode.ONLINE && onlineConfigured ->
            if (onlineIsMyTurn) "Your move" else "Waiting for your partner"
        state.currentPlayer == PlayerId.ONE -> "Player One to move (X)"
        else -> if (effectiveMode == GameMode.BOT) "Bot is thinking (O)" else "Player Two to move (O)"
    }

    GameScreenScaffold(
        title = "Tic Tac Toe",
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
        val line = MaterialTheme.colorScheme.outline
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
                            // and never while a partner move is still missing
                            // (a gap in the sequence), or the boards diverge.
                            if (!onlineIsMyTurn) return@detectTapGestures
                            if (onlineSyncState.bufferedMoves.isNotEmpty()) return@detectTapGestures
                        }
                        val cell = (offset.y / (size.height / 3)).toInt() * 3 +
                            (offset.x / (size.width / 3)).toInt()
                        if (cell !in 0..8) return@detectTapGestures
                        val move = TicTacToeMove(cell)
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
            val cellW = size.width / 3
            val cellH = size.height / 3
            for (i in 1..2) {
                drawLine(line, Offset(i * cellW, 0f), Offset(i * cellW, size.height), strokeWidth = 4f)
                drawLine(line, Offset(0f, i * cellH), Offset(size.width, i * cellH), strokeWidth = 4f)
            }
            state.board.forEachIndexed { index, player ->
                val row = index / 3
                val col = index % 3
                val cx = col * cellW + cellW / 2
                val cy = row * cellH + cellH / 2
                val r = minOf(cellW, cellH) * 0.32f
                when (player) {
                    PlayerId.ONE -> {
                        drawLine(gold, Offset(cx - r, cy - r), Offset(cx + r, cy + r), strokeWidth = 10f)
                        drawLine(gold, Offset(cx + r, cy - r), Offset(cx - r, cy + r), strokeWidth = 10f)
                    }
                    PlayerId.TWO -> {
                        drawCircle(coral, radius = r, center = Offset(cx, cy), style = Stroke(width = 10f))
                    }
                    null -> Unit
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
                subtitle = "Score: Player One $scoreOne - $scoreTwo Player Two. Best of ${session.bestOf}.",
                onRematch = { reset() },
                onHome = onExit,
            )
        }
    }
}
