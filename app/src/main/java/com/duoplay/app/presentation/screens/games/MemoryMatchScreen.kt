package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.core.util.GameBoardSnapshot
import com.duoplay.app.domain.engine.MemoryMatchEngine
import com.duoplay.app.domain.engine.MemoryMove
import com.duoplay.app.domain.engine.OnlineSetup
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.presentation.viewmodel.GameViewModel
import com.duoplay.app.presentation.components.PaperBoardCard
import com.duoplay.app.presentation.components.PlayerSide
import com.duoplay.app.presentation.components.fill
import com.duoplay.app.presentation.components.placementPop
import com.duoplay.app.presentation.components.rememberAnimationsEnabled
import com.duoplay.app.presentation.components.rememberGatedHaptics
import com.duoplay.app.presentation.viewmodel.OnlineConnectionState
import kotlinx.coroutines.delay
import java.util.UUID

/**
 * Memory Match: same shuffled board for both players. A matched pair scores
 * for the player who found it (tracked in MemoryMatchState) and they go
 * again; a miss passes the turn. Two face-up non-matching cards stay
 * visible until the next move, which flips them back down first. In ONLINE
 * mode the host sends a setup move first so both devices build the same
 * shuffled board from the same seed.
 */
@Composable
fun MemoryMatchScreen(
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
    // Phase 5: settings-gated haptics — off means no vibration anywhere.
    val haptics = rememberGatedHaptics(viewModel.hapticsEnabled)
    val session = viewModel.session
    val onlineConfigured by viewModel.onlineConfigured.collectAsState()
    val recordError by viewModel.recordError.collectAsState()
    val nameOne by viewModel.playerOneName.collectAsState()
    val nameTwo by viewModel.playerTwoName.collectAsState()
    var effectiveMode by remember { mutableStateOf(mode) }
    val engine = remember { MemoryMatchEngine() }
    // Board survives rotation and process death (Phase 4 item 9):
    // the board encodes to one String that rememberSaveable persists.
    // A corrupt snapshot restarts the game instead of crashing.
    var state by rememberSaveable(
        stateSaver = Saver(
            save = { GameBoardSnapshot.encodeMemoryMatch(it.value) },
            restore = { mutableStateOf(GameBoardSnapshot.decodeMemoryMatch(it) ?: engine.newGame(pairCount = 8)) },
        ),
    ) { mutableStateOf(engine.newGame(pairCount = 8)) }

    // Live online play (flexible turn mode: a matched pair keeps the
    // turn, so the engine, not alternation, decides whose turn it is).
    val onlineMoves by viewModel.onlineMoves.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    val onlineSyncState by viewModel.onlineSyncState.collectAsState()
    val onlineConnection by viewModel.onlineConnection.collectAsState()
    // Phase 6: whether the result screen asked for a rematch
    // (see GameViewModel.rematchRequested). Read at composition
    // time, so the record effect, the restart effect and the
    // result navigation below all agree about a rematch return.
    val rematchRequested by viewModel.rematchRequested.collectAsState()
    // The SERVER match id (same on both phones), from the ViewModel —
    // never a client-generated id. The host derives the setup seed
    // from it, so both devices share one shuffled board.
    val onlineMatchId by viewModel.onlineMatchId.collectAsState()
    var setupSentMatchId by rememberSaveable { mutableStateOf<String?>(null) }

    // The record is only a template (pair + game): its id is ignored
    // — the server returns the real match id (see GameViewModel).
    fun onlineRecord(): MatchRecord {
        val record = MatchRecord(
            id = UUID.randomUUID().toString(),
            pairId = "local",
            gameType = GameType.MEMORY_MATCH,
            winnerId = null,
            scoreOne = 0,
            scoreTwo = 0,
            playedAtEpochMs = System.currentTimeMillis(),
            mode = GameMode.ONLINE,
        )
        return record
    }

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

    // The host (player ONE) sends the setup move as sequence 0 once the
    // match is live, and builds its own board from the same seed. The
    // partner builds its board when the setup move arrives in the fold
    // below, so both devices share one shuffled board.
    LaunchedEffect(onlineConnection, onlineMatchId, onlineSlot) {
        val matchId = onlineMatchId
        if (effectiveMode == GameMode.ONLINE && matchId != null &&
            onlineConnection != OnlineConnectionState.OFFLINE &&
            setupSentMatchId != matchId && onlineSlot == PlayerId.ONE
        ) {
            val seed = OnlineSetup.seedForMatch(matchId)
            state = engine.newGame(pairCount = 8, seed = seed)
            viewModel.sendOnlineMove(
                engine.setupToJson(seed, 8),
                viewModel.nextOnlineSequence(),
                onlineSlot,
            )
            setupSentMatchId = matchId
        }
    }

    // Replay every live move from the shared setup board on each change,
    // in sequence order. The board is rebuilt from the setup move
    // (sequence 0) and every flip is replayed through the same engine
    // in order, so both devices reach the same state. Re-applying a
    // flip onto the current state is NOT a no-op in every engine, so
    // the whole ordered list is replayed from the setup board instead
    // of folded onto the current state. Until the setup move has
    // arrived there is nothing to replay. The turn is published from
    // the engine state after each replay, so a matched pair keeps the
    // turn with the player who found it.
    LaunchedEffect(onlineMoves) {
        if (effectiveMode == GameMode.ONLINE) {
            val setup = onlineMoves.firstNotNullOfOrNull { engine.setupFromJson(it.moveJson) }
            if (setup != null) {
                var next = engine.newGame(pairCount = setup.second, seed = setup.first)
                for (move in onlineMoves) {
                    val parsed = engine.moveFromJson(move.moveJson) ?: continue
                    next = engine.applyMove(next, parsed)
                }
                if (next != state) state = next
                viewModel.setOnlineTurn(next.currentPlayer == onlineSlot)
            }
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
            delay(700)
            val move = engine.botMove(state, session.difficulty, kotlin.random.Random.Default)
            state = engine.applyMove(state, move)
        }
    }

    fun reset() {
        state = engine.newGame(pairCount = 8)
        setupSentMatchId = null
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
        gameOver && winner != null -> if (winner == PlayerId.ONE) "$nameOne wins" else "$nameTwo wins"
        gameOver -> "Draw"
        effectiveMode == GameMode.ONLINE && onlineConfigured ->
            if (state.currentPlayer == onlineSlot) "Your move" else "Waiting for your partner"
        state.currentPlayer == PlayerId.ONE -> "$nameOne: flip a card"
        else -> if (effectiveMode == GameMode.BOT) "Bot is flipping" else "$nameTwo: flip a card"
    }

    GameScreenScaffold(
        recordError = recordError,
        onRetryRecord = { viewModel.retryRecordMatch() },
        onDismissRecordError = { viewModel.clearRecordError() },
        title = "Memory Match",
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
    ) {
        val colors = DuoPlayThemeTokens.colors
        val animationsEnabled = rememberAnimationsEnabled()
        // Paper board card (DESIGN_NOTE.md): face-down cards are the
        // line colour with a "?" in body text; a face-up card is paper
        // with a border in the current player's fill; a matched pair
        // is marigold-tinted. The pair number is ink, never colour
        // alone. Flips pop (~120 ms), gated on the animation setting.
        PaperBoardCard {
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp),
                contentPadding = PaddingValues(4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(state.cards) { index, card ->
                    val isFaceUp = card.isFaceUp || card.isMatched
                    val borderColor = if (isFaceUp && !card.isMatched) {
                        (if (state.currentPlayer == PlayerId.ONE) PlayerSide.ONE else PlayerSide.TWO)
                            .fill(colors)
                    } else {
                        colors.line
                    }
                    val background = when {
                        card.isMatched -> colors.goldTint
                        isFaceUp -> colors.paper
                        else -> colors.line
                    }
                    Box(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .background(background, DuoPlayShapes.avatarSquare)
                            .border(2.dp, borderColor, DuoPlayShapes.avatarSquare)
                            .clickable {
                                if (gameOver) return@clickable
                                if (effectiveMode == GameMode.BOT && state.currentPlayer == PlayerId.TWO) return@clickable
                                if (effectiveMode == GameMode.ONLINE && onlineConfigured) {
                                    // Two devices: only flip on this device's turn,
                                    // judged by the engine (a match keeps the turn),
                                    // and never while a partner move is still missing.
                                    if (state.currentPlayer != onlineSlot) return@clickable
                                    if (onlineSyncState.bufferedMoves.isNotEmpty()) return@clickable
                                }
                                if (card.isFaceUp || card.isMatched) return@clickable
                                val mover = state.currentPlayer
                                val next = engine.applyMove(state, MemoryMove(index))
                                if (next != state) {
                                    state = next
                                    haptics.flip()
                                    if (effectiveMode == GameMode.ONLINE) {
                                        viewModel.sendOnlineMove(
                                            engine.moveToJson(MemoryMove(index)),
                                            viewModel.nextOnlineSequence(),
                                            mover,
                                        )
                                        viewModel.setOnlineTurn(next.currentPlayer == onlineSlot)
                                    }
                                }
                            }
                            .placementPop(card.isFaceUp, animationsEnabled),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (isFaceUp) card.pairId.toString() else "?",
                            style = MaterialTheme.typography.titleLarge,
                            color = if (isFaceUp) colors.ink else colors.bodyText,
                        )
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
                    "Pairs: $nameOne ${state.scoreOne} - ${state.scoreTwo} $nameTwo.",
                )
            }
        }
    }
}
