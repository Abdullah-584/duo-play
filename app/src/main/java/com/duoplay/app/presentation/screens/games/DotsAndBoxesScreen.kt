package com.duoplay.app.presentation.screens.games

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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import com.duoplay.app.R
import com.duoplay.app.presentation.components.PaperBoardCard
import com.duoplay.app.presentation.components.PlayerSide
import com.duoplay.app.presentation.components.rememberGatedHaptics
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.core.util.GameBoardSnapshot
import com.duoplay.app.core.util.rangeToApply
import com.duoplay.app.domain.engine.DotsAndBoxesEngine
import com.duoplay.app.domain.engine.DotsMove
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.presentation.viewmodel.GameViewModel
import com.duoplay.app.presentation.viewmodel.OnlineConnectionState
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
    val engine = remember { DotsAndBoxesEngine() }
    // Board survives rotation and process death (Phase 4 item 9):
    // the board encodes to one String that rememberSaveable persists.
    // A corrupt snapshot restarts the game instead of crashing.
    var state by rememberSaveable(
        stateSaver = Saver(
            save = { GameBoardSnapshot.encodeDotsAndBoxes(it) },
            restore = { GameBoardSnapshot.decodeDotsAndBoxes(it) ?: engine.newGame() },
        ),
    ) { mutableStateOf(engine.newGame()) }
    // Phase 5: settings-gated haptics — off means no vibration anywhere.
    val haptics = rememberGatedHaptics(viewModel.hapticsEnabled)

    // Live online play (flexible turn mode: a claimed box grants an
    // extra turn, so the engine, not alternation, decides whose turn
    // it is).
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
            if (state.currentPlayer == onlineSlot) stringResource(R.string.games_your_move_text) else stringResource(R.string.games_waiting_for_partner_text)
        state.currentPlayer == PlayerId.ONE -> stringResource(R.string.games_dots_and_boxes_draw_a_line, nameOne)
        else -> if (effectiveMode == GameMode.BOT) stringResource(R.string.games_dots_and_boxes_bot_is_drawing) else stringResource(R.string.games_dots_and_boxes_draw_a_line, nameTwo)
    }

    GameScreenScaffold(
        recordError = recordError,
        onRetryRecord = { viewModel.retryRecordMatch() },
        onDismissRecordError = { viewModel.clearRecordError() },
        title = stringResource(R.string.games_dots_and_boxes_dots_and_boxes),
        scoreOne = state.scoreOne,
        scoreTwo = state.scoreTwo,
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
        round = if (gameOver) null else state.scoreOne + state.scoreTwo + 1,
        viewModel = viewModel,
        onRetryOnline = { startOnline() },
        onRefresh = { reset() },
        rematchEnabled = gameOver,
    ) {
        val colors = DuoPlayThemeTokens.colors
        // Paper board card: claimed boxes are tinted in the owner's
        // colour with that player's mark (X for One, O ring for Two)
        // at the centre, so a box is never colour alone. Drawn lines
        // and dots are plum ink.
        PaperBoardCard {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                .pointerInput(state, gameOver, onlineInputEnabled, onlineSyncState) {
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
            val stepX = size.width / 4f
            val stepY = size.height / 4f
            // Claimed boxes: boxes[row][col] holds the owner, 4 by 4.
            state.boxes.forEachIndexed { row, rowList ->
                rowList.forEachIndexed { col, owner ->
                    if (owner != null) {
                        val tint = if (owner == PlayerId.ONE) colors.coralTint else colors.tealTint
                        val mark = if (owner == PlayerId.ONE) colors.playerOne else colors.playerTwo
                        drawRect(
                            color = tint,
                            topLeft = Offset(col * stepX, row * stepY),
                            size = Size(stepX, stepY),
                        )
                        val cx = col * stepX + stepX / 2
                        val cy = row * stepY + stepY / 2
                        val mr = minOf(stepX, stepY) * 0.18f
                        if (owner == PlayerId.ONE) {
                            drawLine(
                                mark,
                                Offset(cx - mr, cy - mr),
                                Offset(cx + mr, cy + mr),
                                strokeWidth = 7f,
                                cap = StrokeCap.Round,
                            )
                            drawLine(
                                mark,
                                Offset(cx + mr, cy - mr),
                                Offset(cx - mr, cy + mr),
                                strokeWidth = 7f,
                                cap = StrokeCap.Round,
                            )
                        } else {
                            drawCircle(
                                mark,
                                radius = mr,
                                center = Offset(cx, cy),
                                style = Stroke(width = 7f),
                            )
                        }
                    }
                }
            }
            // Horizontal lines: hLines[row][col], 5 rows by 4 cols.
            state.hLines.forEachIndexed { row, rowList ->
                rowList.forEachIndexed { col, drawn ->
                    if (drawn) {
                        drawLine(
                            colors.ink,
                            Offset(col * stepX, row * stepY),
                            Offset((col + 1) * stepX, row * stepY),
                            strokeWidth = 8f,
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }
            // Vertical lines: vLines[row][col], 4 rows by 5 cols.
            state.vLines.forEachIndexed { row, rowList ->
                rowList.forEachIndexed { col, drawn ->
                    if (drawn) {
                        drawLine(
                            colors.ink,
                            Offset(col * stepX, row * stepY),
                            Offset(col * stepX, (row + 1) * stepY),
                            strokeWidth = 8f,
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }
            // Dots.
            for (r in 0..4) {
                for (c in 0..4) {
                    drawCircle(colors.ink, radius = 10f, center = Offset(c * stepX, r * stepY))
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
                    state.scoreOne,
                    state.scoreTwo,
                    context.getString(R.string.games_dots_and_boxes_boxes, nameOne, state.scoreOne, state.scoreTwo, nameTwo),
                )
            }
        }
    }
}
