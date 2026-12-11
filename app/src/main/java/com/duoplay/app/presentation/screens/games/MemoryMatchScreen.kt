package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.domain.engine.MemoryMatchEngine
import com.duoplay.app.domain.engine.MemoryMove
import com.duoplay.app.domain.engine.OnlineSetup
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.presentation.viewmodel.GameViewModel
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
) {
    val session = viewModel.session
    val onlineConfigured by viewModel.onlineConfigured.collectAsState()
    var effectiveMode by remember { mutableStateOf(mode) }
    val engine = remember { MemoryMatchEngine() }
    var state by remember { mutableStateOf(engine.newGame(pairCount = 8)) }

    // Live online play (flexible turn mode: a matched pair keeps the
    // turn, so the engine, not alternation, decides whose turn it is).
    val onlineMoves by viewModel.onlineMoves.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    val onlineSyncState by viewModel.onlineSyncState.collectAsState()
    val onlineConnection by viewModel.onlineConnection.collectAsState()
    var onlineMatchId by remember { mutableStateOf<String?>(null) }
    var setupSentMatchId by remember { mutableStateOf<String?>(null) }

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
        onlineMatchId = record.id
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

    val turnText = when {
        gameOver && winner != null -> if (winner == PlayerId.ONE) "Player One wins" else "Player Two wins"
        gameOver -> "Draw"
        effectiveMode == GameMode.ONLINE && onlineConfigured ->
            if (state.currentPlayer == onlineSlot) "Your move" else "Waiting for your partner"
        state.currentPlayer == PlayerId.ONE -> "Player One: flip a card"
        else -> if (effectiveMode == GameMode.BOT) "Bot is flipping" else "Player Two: flip a card"
    }

    GameScreenScaffold(
        title = "Memory Match",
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
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(state.cards) { index, card ->
                Button(
                    onClick = {
                        if (gameOver) return@Button
                        if (effectiveMode == GameMode.BOT && state.currentPlayer == PlayerId.TWO) return@Button
                        if (effectiveMode == GameMode.ONLINE && onlineConfigured) {
                            // Two devices: only flip on this device's turn,
                            // judged by the engine (a match keeps the turn),
                            // and never while a partner move is still missing.
                            if (state.currentPlayer != onlineSlot) return@Button
                            if (onlineSyncState.bufferedMoves.isNotEmpty()) return@Button
                        }
                        if (card.isFaceUp || card.isMatched) return@Button
                        val mover = state.currentPlayer
                        val next = engine.applyMove(state, MemoryMove(index))
                        if (next != state) {
                            state = next
                            if (effectiveMode == GameMode.ONLINE) {
                                viewModel.sendOnlineMove(
                                    engine.moveToJson(MemoryMove(index)),
                                    viewModel.nextOnlineSequence(),
                                    mover,
                                )
                                viewModel.setOnlineTurn(next.currentPlayer == onlineSlot)
                            }
                        }
                    },
                    modifier = Modifier.aspectRatio(1f),
                ) {
                    Text(
                        text = if (card.isFaceUp || card.isMatched) card.pairId.toString() else "?",
                        style = MaterialTheme.typography.titleLarge,
                    )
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
                subtitle = "Pairs: Player One ${state.scoreOne} - ${state.scoreTwo} Player Two.",
                onRematch = { reset() },
                onHome = onExit,
            )
        }
    }
}
