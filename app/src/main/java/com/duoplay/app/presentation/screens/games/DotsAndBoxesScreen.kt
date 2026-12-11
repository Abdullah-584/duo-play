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
import com.duoplay.app.domain.engine.DotsAndBoxesEngine
import com.duoplay.app.domain.engine.DotsMove
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.presentation.viewmodel.GameViewModel
import kotlinx.coroutines.delay
import java.util.UUID
import kotlin.math.abs

/**
 * Dots and Boxes on a 4 by 4 box board (5 by 5 dots). Tap near an edge to
 * draw it. Completing a box claims it and earns another turn. Scores come
 * from DotsAndBoxesState. In ONLINE mode moves are published live and the
 * turn follows the engine, because a claimed box grants an extra turn.
 */
@Composable
fun DotsAndBoxesScreen(
    mode: GameMode,
    onExit: () -> Unit,
    viewModel: GameViewModel = hiltViewModel(),
) {
    val session = viewModel.session
    val onlineConfigured by viewModel.onlineConfigured.collectAsState()
    var effectiveMode by remember { mutableStateOf(mode) }
    val engine = remember { DotsAndBoxesEngine() }
    var state by remember { mutableStateOf(engine.newGame()) }
    val haptics = LocalHapticFeedback.current

    // Live online play (flexible turn mode: a claimed box grants an
    // extra turn, so the engine, not alternation, decides whose turn
    // it is).
    val onlineMoves by viewModel.onlineMoves.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    val onlineSyncState by viewModel.onlineSyncState.collectAsState()

    fun onlineRecord(): MatchRecord = MatchRecord(
        id = UUID.randomUUID().toString(),
        pairId = "local",
        gameType = GameType.DOTS_AND_BOXES,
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
    // sequence order. Re-applying a move onto the current state is NOT
    // a no-op in every engine, so the whole ordered list is replayed
    // from engine.newGame() instead. GameViewModel holds every accepted
    // move in sequence order and resets the list on startOnlineMatch,
    // so the replay is exact and also handles rejoining. The turn is
    // published from the engine state after each replay, so an extra
    // turn on a claimed box stays with the player who claimed it.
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

    val winner = engine.winner(state)
    val isDraw = engine.isDraw(state)
    val gameOver = winner != null || isDraw

    LaunchedEffect(gameOver) {
        if (gameOver) {
            viewModel.recordMatch(winner, state.scoreOne, state.scoreTwo)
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
            startOnline()
        }
    }

    val turnText = when {
        gameOver && winner != null -> if (winner == PlayerId.ONE) "Player One wins" else "Player Two wins"
        gameOver -> "Draw"
        effectiveMode == GameMode.ONLINE && onlineConfigured ->
            if (state.currentPlayer == onlineSlot) "Your move" else "Waiting for your partner"
        state.currentPlayer == PlayerId.ONE -> "Player One: draw a line"
        else -> if (effectiveMode == GameMode.BOT) "Bot is drawing" else "Player Two: draw a line"
    }

    GameScreenScaffold(
        title = "Dots and Boxes",
        scoreOne = state.scoreOne,
        scoreTwo = state.scoreTwo,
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
        val lineColor = MaterialTheme.colorScheme.onSurface
        val dotColor = MaterialTheme.colorScheme.onSurfaceVariant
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
                            // judged by the engine (a claimed box grants an
                            // extra turn), and never while a partner move is
                            // still missing, or the boards diverge.
                            if (state.currentPlayer != onlineSlot) return@detectTapGestures
                            if (onlineSyncState.bufferedMoves.isNotEmpty()) return@detectTapGestures
                        }
                        val stepX = size.width / 4f
                        val stepY = size.height / 4f
                        val fx = offset.x / stepX
                        val fy = offset.y / stepY
                        val col = fx.toInt().coerceIn(0, 3)
                        val row = fy.toInt().coerceIn(0, 3)
                        val dx = fx - col
                        val dy = fy - row
                        val move = if (abs(dx - 0.5f) < abs(dy - 0.5f)) {
                            DotsMove(isHorizontal = false, row = row, col = if (dx < 0.5f) col else col + 1)
                        } else {
                            DotsMove(isHorizontal = true, row = if (dy < 0.5f) row else row + 1, col = col)
                        }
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
            val stepX = size.width / 4f
            val stepY = size.height / 4f
            // Claimed boxes: boxes[row][col] holds the owner, 4 by 4.
            state.boxes.forEachIndexed { row, rowList ->
                rowList.forEachIndexed { col, owner ->
                    if (owner != null) {
                        drawRect(
                            color = if (owner == PlayerId.ONE) gold.copy(alpha = 0.45f) else coral.copy(alpha = 0.45f),
                            topLeft = Offset(col * stepX, row * stepY),
                            size = Size(stepX, stepY),
                        )
                    }
                }
            }
            // Horizontal lines: hLines[row][col], 5 rows by 4 cols.
            state.hLines.forEachIndexed { row, rowList ->
                rowList.forEachIndexed { col, drawn ->
                    if (drawn) {
                        drawLine(
                            lineColor,
                            Offset(col * stepX, row * stepY),
                            Offset((col + 1) * stepX, row * stepY),
                            strokeWidth = 8f,
                        )
                    }
                }
            }
            // Vertical lines: vLines[row][col], 4 rows by 5 cols.
            state.vLines.forEachIndexed { row, rowList ->
                rowList.forEachIndexed { col, drawn ->
                    if (drawn) {
                        drawLine(
                            lineColor,
                            Offset(col * stepX, row * stepY),
                            Offset(col * stepX, (row + 1) * stepY),
                            strokeWidth = 8f,
                        )
                    }
                }
            }
            // Dots.
            for (r in 0..4) {
                for (c in 0..4) {
                    drawCircle(dotColor, radius = 10f, center = Offset(c * stepX, r * stepY))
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
                subtitle = "Boxes: Player One ${state.scoreOne} - ${state.scoreTwo} Player Two.",
                onRematch = { reset() },
                onHome = onExit,
            )
        }
    }
}
