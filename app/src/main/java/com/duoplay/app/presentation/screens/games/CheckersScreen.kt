package com.duoplay.app.presentation.screens.games

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import com.duoplay.app.R
import com.duoplay.app.presentation.components.DuoPlayMotion
import com.duoplay.app.presentation.components.DarkBoardCard
import com.duoplay.app.presentation.components.PlayerSide
import com.duoplay.app.presentation.components.markColorOn
import com.duoplay.app.presentation.components.rememberAnimationsEnabled
import com.duoplay.app.presentation.components.rememberGatedHaptics
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.core.util.GameBoardSnapshot
import com.duoplay.app.core.util.rangeToApply
import com.duoplay.app.domain.engine.CheckersEngine
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.core.util.gridLastMove
import com.duoplay.app.presentation.viewmodel.GameViewModel
import com.duoplay.app.presentation.viewmodel.OnlineConnectionState
import kotlinx.coroutines.delay
import java.util.UUID

@Composable
fun CheckersScreen(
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
    val engine = remember { CheckersEngine() }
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
            save = { GameBoardSnapshot.encodeCheckers(it) },
            restore = { GameBoardSnapshot.decodeCheckers(it) ?: engine.newGame() },
        ),
    ) { mutableStateOf(engine.newGame()) }
    var selected by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var scoreOne by rememberSaveable { mutableStateOf(0) }
    var scoreTwo by rememberSaveable { mutableStateOf(0) }
    // Phase 5: settings-gated haptics — off means no vibration anywhere.
    val haptics = rememberGatedHaptics(viewModel.hapticsEnabled)

    val winner = engine.winner(state)
    val isDraw = engine.isDraw(state)
    val gameOver = winner != null || isDraw
    val movesForCurrent = engine.validMoves(state, state.currentPlayer)

    // Live online play (flexible turn mode: a multi-jump keeps the turn
    // with the jumping piece, so the engine, not alternation, decides
    // whose turn it is).
    val onlineMoves by viewModel.onlineMoves.collectAsState()
    val onlineIsMyTurn by viewModel.onlineIsMyTurn.collectAsState()
    val onlineMatchId by viewModel.onlineMatchId.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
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

    // Phase 2 incremental fold: fold only the new tail of the move
    // list onto the already-folded board, kept separate from the
    // displayed [state] (which already includes this device's
    // optimistic move, arriving again in the list; re-applying is
    // not a no-op in every engine). A range starting at 0 (first
    // fold, rejoin, list reset) rebuilds from a fresh game, exactly
    // as the old full replay did. The turn is published from the
    // folded state on every run — including a no-op range — so the
    // first composition and a late slot resolution still publish it.
    var appliedOnlineCount by remember(onlineMatchId) { mutableIntStateOf(0) }
    var foldedOnlineState by remember(onlineMatchId) { mutableStateOf(engine.newGame()) }
    LaunchedEffect(onlineMoves, onlineSlot, onlineMatchId) {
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
                // reset the display with the folded board even
                // though no move has arrived yet.
                state = foldedOnlineState
            }
            viewModel.setOnlineTurn(foldedOnlineState.currentPlayer == onlineSlot)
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
        gameOver && winner != null -> if (winner == PlayerId.ONE) stringResource(R.string.games_player_wins, nameOne) else stringResource(R.string.games_player_wins, nameTwo)
        gameOver -> stringResource(R.string.draw)
        effectiveMode == GameMode.ONLINE && onlineConfigured ->
            if (state.currentPlayer == onlineSlot) {
                if (state.mustContinueFrom != null) stringResource(R.string.games_checkers_your_move_keep_jumping_with_the) else stringResource(R.string.games_your_move_text)
            } else {
                stringResource(R.string.games_waiting_for_partner_text)
            }
        selected != null -> stringResource(R.string.games_checkers_tap_a_highlighted_square_to_move)
        state.currentPlayer == PlayerId.ONE -> stringResource(R.string.games_checkers_to_move_square, nameOne)
        else -> if (effectiveMode == GameMode.BOT) stringResource(R.string.games_checkers_bot_is_thinking_round) else stringResource(R.string.games_checkers_to_move_round, nameTwo)
    }

    // Phase 6 board: the last move is the one newly filled cell on
    // the owner grid (a move empties its origin, so the destination
    // is the single filled cell). Its piece pops on placement.
    val animationsEnabled = rememberAnimationsEnabled()
    val ownerGrid = remember(state.board) {
        state.board.map { row -> row.map { it?.owner } }
    }
    var prevOwners by remember { mutableStateOf(ownerGrid) }
    val lastMove by remember(ownerGrid) {
        mutableStateOf(gridLastMove(prevOwners, ownerGrid))
    }
    LaunchedEffect(ownerGrid) { prevOwners = ownerGrid }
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
        title = stringResource(R.string.games_checkers_checkers),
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
        onRetryOnline = { startOnline() },
        onRefresh = { reset() },
        rematchEnabled = gameOver,
    ) {
        val colors = DuoPlayThemeTokens.colors
        // Dark board (v1.18 redesign, spec §4.5): the board is the
        // dark surface now, so the squares are the background token
        // (dark squares) and the elevated surface (light squares).
        // Pieces keep their Phase 6 shapes and marks: coral SQUARE
        // pieces with an X mark for player one, teal ROUND pieces
        // with an O ring mark for player two. Kings get a marigold
        // ring. Legal destinations are tinted in the mover's colour;
        // the selected piece gets a ring in the mover's fill.
        DarkBoardCard {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                .pointerInput(state, selected, gameOver, onlineInputEnabled, onlineSyncState) {
                    detectTapGestures { offset ->
                        if (gameOver) return@detectTapGestures
                        if (effectiveMode == GameMode.BOT && state.currentPlayer == PlayerId.TWO) return@detectTapGestures
                        if (effectiveMode == GameMode.ONLINE) {
                            // Only move once READY and on this device's
                            // turn (published from the folded engine
                            // state), and never while a partner move is
                            // still missing, or the boards diverge.
                            if (!onlineInputEnabled) return@detectTapGestures
                            if (onlineConfigured && onlineSyncState.bufferedMoves.isNotEmpty()) return@detectTapGestures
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
                                    haptics.place()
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
                            color = if (isDark) colors.background else colors.surfaceElevated,
                            topLeft = Offset(c * step, r * step),
                            size = Size(step, step),
                        )
                    }
                }
                // Highlight legal destinations for the selected piece.
                val moverTint = if (state.currentPlayer == PlayerId.ONE) {
                    colors.coralTint
                } else {
                    colors.tealTint
                }
                selected?.let { sel ->
                    movesForCurrent.filter { it.fromRow == sel.first && it.fromCol == sel.second }
                        .forEach { move ->
                            drawRect(
                                color = moverTint,
                                topLeft = Offset(move.toCol * step, move.toRow * step),
                                size = Size(step, step),
                            )
                        }
                    // Ring around the selected piece, in the mover's fill.
                    drawRect(
                        color = if (state.currentPlayer == PlayerId.ONE) colors.playerOne else colors.playerTwo,
                        topLeft = Offset(sel.second * step + 2f, sel.first * step + 2f),
                        size = Size(step - 4f, step - 4f),
                        style = Stroke(width = step * 0.05f),
                    )
                }
                state.board.forEachIndexed { row, rowList ->
                    rowList.forEachIndexed { col, piece ->
                        if (piece != null) {
                            val cx = col * step + step / 2
                            val cy = row * step + step / 2
                            val r = step * 0.38f
                            fun drawPiece() {
                                if (piece.owner == PlayerId.ONE) {
                                    drawRoundRect(
                                        color = colors.playerOne,
                                        topLeft = Offset(cx - r, cy - r),
                                        size = Size(r * 2, r * 2),
                                        cornerRadius = CornerRadius(r * 0.35f, r * 0.35f),
                                    )
                                    val mark = markColorOn(colors.playerOne)
                                    val mr = r * 0.45f
                                    val stroke = r * 0.2f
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
                                } else {
                                    drawCircle(colors.playerTwo, radius = r, center = Offset(cx, cy))
                                    drawCircle(
                                        markColorOn(colors.playerTwo),
                                        radius = r * 0.55f,
                                        center = Offset(cx, cy),
                                        style = Stroke(width = r * 0.2f),
                                    )
                                }
                                if (piece.isKing) {
                                    drawCircle(
                                        colors.reward,
                                        radius = r * 0.16f,
                                        center = Offset(cx, cy),
                                    )
                                }
                            }
                            if (lastMove == row to col) {
                                withTransform({
                                    scale(popScale.value, popScale.value, Offset(cx, cy))
                                }) {
                                    drawPiece()
                                }
                            } else {
                                drawPiece()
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
                    context.getString(R.string.games_score_line, nameOne, scoreOne, scoreTwo, nameTwo),
                )
            }
        }
    }
}
