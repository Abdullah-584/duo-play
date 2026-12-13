package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.core.util.GameBoardSnapshot
import com.duoplay.app.core.util.ticTacToeLastMove
import com.duoplay.app.core.util.ticTacToeWinningLine
import com.duoplay.app.domain.engine.TicTacToeEngine
import com.duoplay.app.domain.engine.TicTacToeMove
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.presentation.components.LightBoardCard
import com.duoplay.app.presentation.components.PlayerSide
import com.duoplay.app.presentation.components.placementPop
import com.duoplay.app.presentation.components.rememberAnimationsEnabled
import com.duoplay.app.presentation.components.rememberGatedHaptics
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.presentation.viewmodel.GameViewModel
import com.duoplay.app.presentation.viewmodel.OnlineConnectionState
import kotlinx.coroutines.delay
import java.util.UUID

@Composable
fun TicTacToeScreen(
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
    val engine = remember { TicTacToeEngine() }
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
            save = { GameBoardSnapshot.encodeTicTacToe(it) },
            restore = { GameBoardSnapshot.decodeTicTacToe(it) ?: engine.newGame() },
        ),
    ) { mutableStateOf(engine.newGame()) }
    var scoreOne by rememberSaveable { mutableStateOf(0) }
    var scoreTwo by rememberSaveable { mutableStateOf(0) }
    // Phase 5: settings-gated haptics — off means no vibration anywhere.
    val haptics = rememberGatedHaptics(viewModel.hapticsEnabled)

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

    // Replay the whole ordered move list from a fresh game on each
    // change, in sequence order. Re-applying a move onto the current
    // board is a no-op in this engine (the cell is occupied), so
    // folding onto the current state happens to work — but replaying
    // from fresh keeps the fold identical to the other strict games
    // and immune to any future engine change, and it also handles
    // rejoining a match the partner already started.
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
        gameOver && winner != null -> if (winner == PlayerId.ONE) "$nameOne wins this round" else "$nameTwo wins this round"
        gameOver -> "Draw"
        effectiveMode == GameMode.ONLINE && onlineConfigured ->
            if (onlineIsMyTurn) "Your move" else "Waiting for your partner"
        state.currentPlayer == PlayerId.ONE -> "$nameOne to move (X)"
        else -> if (effectiveMode == GameMode.BOT) "Bot is thinking (O)" else "$nameTwo to move (O)"
    }

    // Phase 6 board: the last move (for the tint and the placement
    // pop) is the one cell that filled since the previous board. A
    // reset or a replay fills none / several at once, so no pop.
    val animationsEnabled = rememberAnimationsEnabled()
    var prevBoard by remember { mutableStateOf(state.board) }
    val lastMove by remember(state.board) {
        mutableStateOf(ticTacToeLastMove(prevBoard, state.board))
    }
    LaunchedEffect(state.board) { prevBoard = state.board }
    val winningLine by remember(state.board) {
        mutableStateOf(ticTacToeWinningLine(state.board))
    }

    fun onCellTap(cell: Int) {
        if (gameOver) return
        if (effectiveMode == GameMode.BOT && state.currentPlayer == PlayerId.TWO) return
        if (effectiveMode == GameMode.ONLINE && onlineConfigured) {
            // Two devices: only move on this device's turn, and never
            // while a partner move is still missing (a gap in the
            // sequence), or the boards diverge.
            if (!onlineIsMyTurn) return
            if (onlineSyncState.bufferedMoves.isNotEmpty()) return
        }
        if (cell !in 0..8) return
        val move = TicTacToeMove(cell)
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

    GameScreenScaffold(
        recordError = recordError,
        onRetryRecord = { viewModel.retryRecordMatch() },
        onDismissRecordError = { viewModel.clearRecordError() },
        title = "Tic Tac Toe",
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
        // Light board (v1.18 redesign, spec §4.5 / pg-05): a white card
        // with white cells. X is coral, O is teal (the theme's P1/P2
        // colours, so shop themes restyle the pieces); an empty cell
        // is a small gray dot. Winning cells get the winner's tint.
        // Each cell is its own touch target with a spoken description.
        LightBoardCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (row in 0 until 3) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (col in 0 until 3) {
                            val index = row * 3 + col
                            val player = state.board.getOrNull(index)
                            val isWinningCell = winningLine?.contains(index) == true
                            val cellBackground = when {
                                isWinningCell && player == PlayerId.ONE -> colors.coralTint
                                isWinningCell && player == PlayerId.TWO -> colors.tealTint
                                else -> Color.White
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .background(cellBackground, DuoPlayShapes.avatarSquare)
                                    .border(1.dp, colors.line, DuoPlayShapes.avatarSquare)
                                    .clickable(enabled = !gameOver) { onCellTap(index) }
                                    .semantics {
                                        contentDescription = when (player) {
                                            PlayerId.ONE -> "Cell row ${row + 1} column ${col + 1}, X"
                                            PlayerId.TWO -> "Cell row ${row + 1} column ${col + 1}, O"
                                            null -> "Cell row ${row + 1} column ${col + 1}, empty"
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                when (player) {
                                    PlayerId.ONE -> Text(
                                        text = "X",
                                        style = MaterialTheme.typography.displayMedium,
                                        color = colors.playerOne,
                                        modifier = Modifier.placementPop(
                                            if (index == lastMove) index else null,
                                            animationsEnabled,
                                        ),
                                    )
                                    PlayerId.TWO -> Text(
                                        text = "O",
                                        style = MaterialTheme.typography.displayMedium,
                                        color = colors.playerTwo,
                                        modifier = Modifier.placementPop(
                                            if (index == lastMove) index else null,
                                            animationsEnabled,
                                        ),
                                    )
                                    null -> Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .background(colors.sectionLabel, CircleShape),
                                    )
                                }
                            }
                        }
                    }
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
                    "Score: $nameOne $scoreOne - $scoreTwo $nameTwo. Best of ${session.bestOf}.",
                )
            }
        }
    }
}
