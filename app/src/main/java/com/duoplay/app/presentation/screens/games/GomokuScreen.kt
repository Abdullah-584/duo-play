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
import com.duoplay.app.domain.engine.GomokuEngine
import com.duoplay.app.domain.engine.GomokuMove
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.presentation.viewmodel.GameViewModel
import kotlinx.coroutines.delay
import java.util.UUID

@Composable
fun GomokuScreen(
    mode: GameMode,
    onExit: () -> Unit,
    viewModel: GameViewModel = hiltViewModel(),
) {
    val session = viewModel.session
    val engine = remember { GomokuEngine() }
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

    // Apply every live move to the board, in sequence order. The whole
    // ordered list is replayed from a fresh game on each change: the
    // list holds every accepted move in sequence order, so the replay
    // is exact, and it also handles rejoining a match the partner
    // already started. (Re-applying a Gomoku move onto the current
    // board would also be a no-op, since the cell is occupied, but
    // replaying from a fresh game keeps the fold identical for both
    // games and immune to any future engine change.)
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

    val turnText = when {
        gameOver && winner != null -> if (winner == PlayerId.ONE) "Player One wins" else "Player Two wins"
        gameOver -> "Board full. Draw."
        effectiveMode == GameMode.ONLINE && onlineConfigured ->
            if (onlineIsMyTurn) "Your move" else "Waiting for your partner"
        state.currentPlayer == PlayerId.ONE -> "Player One to place (gold)"
        else -> if (effectiveMode == GameMode.BOT) "Bot is thinking (coral)" else "Player Two to place (coral)"
    }

    GameScreenScaffold(
        title = "Gomoku",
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
                            // and never while a partner move is still missing
                            // (a gap in the sequence), or the boards diverge.
                            if (!onlineIsMyTurn) return@detectTapGestures
                            if (onlineSyncState.bufferedMoves.isNotEmpty()) return@detectTapGestures
                        }
                        val step = size.width / 15f
                        val col = ((offset.x / step).toInt()).coerceIn(0, 14)
                        val row = ((offset.y / step).toInt()).coerceIn(0, 14)
                        val move = GomokuMove(row, col)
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
            val step = size.width / 15f
            for (i in 0 until 15) {
                val pos = i * step + step / 2
                drawLine(gridColor, Offset(step / 2, pos), Offset(size.width - step / 2, pos), strokeWidth = 2f)
                drawLine(gridColor, Offset(pos, step / 2), Offset(pos, size.height - step / 2), strokeWidth = 2f)
            }
            state.board.forEachIndexed { row, rowList ->
                rowList.forEachIndexed { col, player ->
                    if (player != null) {
                        drawCircle(
                            color = if (player == PlayerId.ONE) gold else coral,
                            radius = step * 0.42f,
                            center = Offset(col * step + step / 2, row * step + step / 2),
                        )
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
