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
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.duoplay.app.R
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.core.util.GameBoardSnapshot
import com.duoplay.app.core.util.ticTacToeLastMove
import com.duoplay.app.core.util.ticTacToeWinningLine
import com.duoplay.app.core.util.rangeToApply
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
    val context = LocalContext.current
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

    // Phase 2 incremental fold: fold only the new tail of the move
    // list onto the already-folded board. The folded board is kept
    // separate from the displayed [state] because the displayed
    // board already includes this device's optimistic move, and the
    // same move then arrives in the list — folding the tail onto
    // the display would apply it twice in engines where re-applying
    // is not a no-op. A range starting at 0 (first fold, rejoin,
    // list reset) rebuilds from a fresh game, exactly as the old
    // full replay did.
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
        gameOver && winner != null -> if (winner == PlayerId.ONE) stringResource(R.string.games_tic_tac_toe_wins_this_round, nameOne) else stringResource(R.string.games_tic_tac_toe_wins_this_round, nameTwo)
        gameOver -> stringResource(R.string.draw)
        effectiveMode == GameMode.ONLINE && onlineConfigured ->
            if (onlineIsMyTurn) stringResource(R.string.games_your_move_text) else stringResource(R.string.games_waiting_for_partner_text)
        state.currentPlayer == PlayerId.ONE -> stringResource(R.string.games_tic_tac_toe_to_move_x, nameOne)
        else -> if (effectiveMode == GameMode.BOT) stringResource(R.string.games_connect_four_bot_is_thinking_o) else stringResource(R.string.games_tic_tac_toe_to_move_o, nameTwo)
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
        if (effectiveMode == GameMode.ONLINE) {
            // Only move once READY and on this device's turn, and
            // never while a partner move is still missing (a gap in
            // the sequence), or the boards diverge.
            if (!onlineInputEnabled) return
            if (onlineConfigured && onlineSyncState.bufferedMoves.isNotEmpty()) return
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
        title = stringResource(R.string.games_tic_tac_toe_tic_tac_toe),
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
                            val cellDescription = when (player) {
                                PlayerId.ONE -> stringResource(
                                    R.string.games_tic_tac_toe_cell_x, row + 1, col + 1,
                                )
                                PlayerId.TWO -> stringResource(
                                    R.string.games_tic_tac_toe_cell_o, row + 1, col + 1,
                                )
                                null -> stringResource(
                                    R.string.games_tic_tac_toe_cell_empty, row + 1, col + 1,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .background(cellBackground, DuoPlayShapes.avatarSquare)
                                    .border(1.dp, colors.line, DuoPlayShapes.avatarSquare)
                                    .clickable(enabled = !gameOver) { onCellTap(index) }
                                    .semantics { contentDescription = cellDescription },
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
                    context.getString(R.string.games_tic_tac_toe_score_best_of, nameOne, scoreOne, scoreTwo, nameTwo, session.bestOf),
                )
            }
        }
    }
}
