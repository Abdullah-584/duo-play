package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.core.util.GameBoardSnapshot
import com.duoplay.app.domain.engine.RockPaperScissorsEngine
import com.duoplay.app.domain.engine.RpsChoice
import com.duoplay.app.domain.engine.RpsThrow
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.presentation.viewmodel.GameViewModel
import com.duoplay.app.presentation.components.DuoButton
import com.duoplay.app.presentation.components.PaperBoardCard
import com.duoplay.app.presentation.components.PlayerSide
import com.duoplay.app.presentation.components.rememberGatedHaptics
import com.duoplay.app.presentation.viewmodel.OnlineConnectionState
import kotlinx.coroutines.delay
import java.util.UUID

/**
 * Rock Paper Scissors, best of 5 by default. Local play: Player One picks
 * first (hidden), then Player Two picks on the same phone, then the round is
 * revealed. Bot play uses RockPaperScissorsEngine.botMove. Series state
 * lives in RpsState via playRound.
 */
@Composable
fun RockPaperScissorsScreen(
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
    val onlineConnection by viewModel.onlineConnection.collectAsState()
    // Phase 6: whether the result screen asked for a rematch
    // (see GameViewModel.rematchRequested). Read at composition
    // time, so the record effect, the restart effect and the
    // result navigation below all agree about a rematch return.
    val rematchRequested by viewModel.rematchRequested.collectAsState()
    var effectiveMode by remember { mutableStateOf(mode) }
    val engine = remember { RockPaperScissorsEngine() }
    // Board survives rotation and process death (Phase 4 item 9):
    // the board encodes to one String that rememberSaveable persists.
    // A corrupt snapshot restarts the game instead of crashing.
    var state by rememberSaveable(
        stateSaver = Saver(
            save = { GameBoardSnapshot.encodeRockPaperScissors(it) },
            restore = { GameBoardSnapshot.decodeRockPaperScissors(it) ?: engine.newGame(bestOf = session.bestOf) },
        ),
    ) { mutableStateOf(engine.newGame(bestOf = session.bestOf)) }
    var pendingOne by remember { mutableStateOf<RpsChoice?>(null) }
    var botThinking by rememberSaveable { mutableStateOf(false) }

    val seriesWinner = engine.winner(state)
    val seriesOver = seriesWinner != null || state.rounds.size >= session.bestOf

    // Live online play: simultaneous throws, no setup envelope. The
    // shared series is rebuilt from scratch on every onlineMoves
    // change by replaying the whole ordered move list through
    // engine.replayThrows (SimultaneousSync per round, player order,
    // never arrival order). Nothing is folded onto current state, so a
    // re-delivered move can never score twice.
    val onlineMoves by viewModel.onlineMoves.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    val onlineThrows = remember(onlineMoves) {
        onlineMoves.mapNotNull { engine.moveFromJson(it.moveJson) }
    }
    val onlineState = remember(onlineThrows, session.bestOf) {
        engine.replayThrows(onlineThrows, session.bestOf)
    }
    val onlineWinner = engine.winner(onlineState)
    val onlineSeriesOver = onlineWinner != null || engine.isDraw(onlineState)
    // Resolved rounds are contiguous from round 0 in the replay, so
    // the next round to play is the count of resolved rounds.
    val onlineCurrentRound = onlineState.rounds.size
    // In Supabase mode this device is one player; on one shared phone
    // (online not configured) the first throw of a round is Player
    // One's and the second is Player Two's.
    val onlineActor: PlayerId = if (onlineConfigured) {
        onlineSlot
    } else if (onlineThrows.any { it.round == onlineCurrentRound && it.player == PlayerId.ONE }) {
        PlayerId.TWO
    } else {
        PlayerId.ONE
    }
    val onlineIHaveThrown = onlineThrows.any {
        it.round == onlineCurrentRound && it.player == onlineActor
    }
    // Both throws of each resolved round, for the round history.
    val onlinePairs = remember(onlineThrows) {
        val byRound = mutableMapOf<Int, MutableMap<PlayerId, RpsChoice>>()
        for (throwMove in onlineThrows) {
            byRound.getOrPut(throwMove.round) { mutableMapOf() }
                .putIfAbsent(throwMove.player, throwMove.choice)
        }
        byRound.mapNotNull { (round, choices) ->
            val one = choices[PlayerId.ONE]
            val two = choices[PlayerId.TWO]
            if (one != null && two != null) round to (one to two) else null
        }.toMap()
    }

    fun onlineRecord(): MatchRecord = MatchRecord(
        id = UUID.randomUUID().toString(),
        pairId = "local",
        gameType = GameType.ROCK_PAPER_SCISSORS,
        winnerId = null,
        scoreOne = 0,
        scoreTwo = 0,
        playedAtEpochMs = System.currentTimeMillis(),
        mode = GameMode.ONLINE,
    )

    // Starting or leaving online mode starts or stops the live match.
    // Simultaneous mode is selected before the match starts so moves
    // are accepted in sequence order regardless of player. A rematch
    // starts a fresh online match with a new match id.
    LaunchedEffect(effectiveMode) {
        if (effectiveMode == GameMode.ONLINE) {
            viewModel.setOnlineTurnMode(true)
            viewModel.startOnlineMatch(onlineRecord())
        } else {
            viewModel.stopOnlineMatch()
        }
    }

    // Record the shared result only once the replayed series is over
    // on this device, so a device never records a result its partner
    // has not reached.
    LaunchedEffect(onlineSeriesOver) {
        if (effectiveMode == GameMode.ONLINE && onlineSeriesOver) {
            viewModel.recordMatch(onlineWinner, onlineState.scoreOne, onlineState.scoreTwo)
        }
    }

    LaunchedEffect(seriesOver) {
        if (seriesOver) {
            viewModel.recordMatch(seriesWinner, state.scoreOne, state.scoreTwo)
        }
    }

    // Bot picks after a short pause once Player One has chosen.
    LaunchedEffect(pendingOne, effectiveMode) {
        if (effectiveMode == GameMode.BOT && pendingOne != null) {
            botThinking = true
            delay(700)
            val botChoice = engine.botMove(state, session.difficulty, kotlin.random.Random.Default).choice
            state = engine.playRound(state, pendingOne!!, botChoice)
            pendingOne = null
            botThinking = false
        }
    }

    fun onPick(choice: RpsChoice) {
        haptics.tap()
        if (effectiveMode == GameMode.ONLINE) {
            if (onlineSeriesOver || onlineIHaveThrown) return
            viewModel.sendOnlineMove(
                engine.moveToJson(RpsThrow(onlineActor, onlineCurrentRound, choice)),
                viewModel.nextOnlineSequence(),
                onlineActor,
            )
            return
        }
        if (seriesOver || botThinking) return
        if (effectiveMode == GameMode.BOT) {
            pendingOne = choice
            return
        }
        if (pendingOne == null) {
            pendingOne = choice
        } else {
            state = engine.playRound(state, pendingOne!!, choice)
            pendingOne = null
        }
    }

    fun reset() {
        state = engine.newGame(bestOf = session.bestOf)
        pendingOne = null
        botThinking = false
        viewModel.resetRecorded()
        if (effectiveMode == GameMode.ONLINE) {
            viewModel.setOnlineTurnMode(true)
            viewModel.startOnlineMatch(onlineRecord())
        }
    }

    val displayScoreOne = if (effectiveMode == GameMode.ONLINE) onlineState.scoreOne else state.scoreOne
    val displayScoreTwo = if (effectiveMode == GameMode.ONLINE) onlineState.scoreTwo else state.scoreTwo
    val displayWinner = if (effectiveMode == GameMode.ONLINE) onlineWinner else seriesWinner
    val displaySeriesOver = if (effectiveMode == GameMode.ONLINE) onlineSeriesOver else seriesOver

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
        effectiveMode == GameMode.ONLINE && displaySeriesOver && displayWinner == PlayerId.ONE -> "$nameOne wins the series"
        effectiveMode == GameMode.ONLINE && displaySeriesOver && displayWinner == PlayerId.TWO -> "$nameTwo wins the series"
        effectiveMode == GameMode.ONLINE && displaySeriesOver -> "Series drawn"
        effectiveMode == GameMode.ONLINE && onlineIHaveThrown -> "Waiting for your partner's throw"
        effectiveMode == GameMode.ONLINE -> "Round ${onlineCurrentRound + 1} of ${session.bestOf}: pick rock, paper or scissors"
        seriesOver && seriesWinner == PlayerId.ONE -> "$nameOne wins the series"
        seriesOver && seriesWinner == PlayerId.TWO -> if (effectiveMode == GameMode.BOT) "Bot wins the series" else "$nameTwo wins the series"
        seriesOver -> "Series drawn"
        botThinking -> "Bot is choosing"
        pendingOne != null -> "$nameTwo: pick now ($nameOne has picked)"
        else -> "$nameOne: pick rock, paper or scissors"
    }

    GameScreenScaffold(
        recordError = recordError,
        onRetryRecord = { viewModel.retryRecordMatch() },
        onDismissRecordError = { viewModel.clearRecordError() },
        title = "Rock Paper Scissors",
        scoreOne = displayScoreOne,
        scoreTwo = displayScoreTwo,
        turnText = turnText,
        // Local play is a pass-and-play pick: the TurnPill names the
        // player whose pick is awaited (in words, never colour alone).
        // Online throws are simultaneous, so there is no current player.
        turnPlayer = if (effectiveMode == GameMode.ONLINE || displaySeriesOver) {
            null
        } else if (pendingOne == null) {
            PlayerSide.ONE
        } else {
            PlayerSide.TWO
        },
        turnPlayerName = if (pendingOne == null) {
            nameOne
        } else if (effectiveMode == GameMode.BOT) {
            "Bot"
        } else {
            nameTwo
        },
        mode = effectiveMode,
        onlineConfigured = onlineConfigured,
        isPartnerTurn = effectiveMode == GameMode.ONLINE && onlineIHaveThrown && !onlineSeriesOver,
        playerOneName = nameOne,
        playerTwoName = nameTwo,
        onlineError = onlineConnection == OnlineConnectionState.ERROR,
        onPlayLocalInstead = { effectiveMode = GameMode.LOCAL },
        onBack = onExit,
        onRematch = { reset() },
        onHome = onExit,
        bestOf = session.bestOf,
        round = if (displaySeriesOver) null else (if (effectiveMode == GameMode.ONLINE) onlineCurrentRound else state.rounds.size) + 1,
        onlineConnection = onlineConnection,
        onRefresh = { reset() },
        rematchEnabled = displaySeriesOver,
    ) {
        val colors = DuoPlayThemeTokens.colors
        if (effectiveMode == GameMode.ONLINE) {
            if (onlineState.rounds.isNotEmpty()) {
                // Round history on a paper card: each round names the
                // winner in words, with the winner's player colour.
                PaperBoardCard {
                    for (round in 0 until onlineState.rounds.size) {
                        val pair = onlinePairs[round] ?: continue
                        val roundWinner = engine.roundWinner(pair.first, pair.second)
                        Text(
                            text = "Round ${round + 1}: $nameOne ${pair.first.name.lowercase()} vs " +
                                "$nameTwo ${pair.second.name.lowercase()} - " +
                                when (roundWinner) {
                                    PlayerId.ONE -> "$nameOne wins the round"
                                    PlayerId.TWO -> "$nameTwo wins the round"
                                    null -> "Tie"
                                },
                            style = MaterialTheme.typography.bodyMedium,
                            color = when (roundWinner) {
                                PlayerId.ONE -> colors.playerOneText
                                PlayerId.TWO -> colors.playerTwoText
                                null -> colors.bodyText
                            },
                        )
                        if (round < onlineState.rounds.size - 1) {
                            Spacer(modifier = Modifier.height(4.dp))
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
            if (!onlineSeriesOver) {
                Text(
                    text = "Round ${onlineCurrentRound + 1} of ${session.bestOf}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
        } else if (state.lastChoiceOne != null) {
            Text(
                text = "$nameOne last picked: ${state.lastChoiceOne!!.name.lowercase()}",
                style = MaterialTheme.typography.titleMedium,
                color = colors.playerOneText,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Round ${state.rounds.size} of ${session.bestOf}",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            RpsChoice.entries.forEach { choice ->
                DuoButton(
                    text = choice.name.lowercase().replaceFirstChar { it.uppercase() },
                    onClick = { onPick(choice) },
                    primary = false,
                    enabled = if (effectiveMode == GameMode.ONLINE) {
                        !onlineSeriesOver && !onlineIHaveThrown
                    } else {
                        !seriesOver && !botThinking
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (displaySeriesOver) {
            // Phase 6: the game ends on the full-screen result, not a
            // dialog. Fires once per finished game (LaunchedEffect
            // keyed on Unit inside the game-over branch).
            LaunchedEffect(Unit) {
                // A rematch return restores the finished board:
                // the result is already shown, so do not navigate again.
                if (rematchRequested) return@LaunchedEffect
                onGameOver(
                    displayWinner,
                    displayScoreOne,
                    displayScoreTwo,
                    "Rounds won: $nameOne $displayScoreOne - $displayScoreTwo $nameTwo. Best of ${session.bestOf}.",
                )
            }
        }
    }
}
