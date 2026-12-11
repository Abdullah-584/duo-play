package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import com.duoplay.app.domain.engine.RockPaperScissorsEngine
import com.duoplay.app.domain.engine.RpsChoice
import com.duoplay.app.domain.engine.RpsThrow
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.presentation.viewmodel.GameViewModel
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
) {
    val session = viewModel.session
    val onlineConfigured by viewModel.onlineConfigured.collectAsState()
    var effectiveMode by remember { mutableStateOf(mode) }
    val engine = remember { RockPaperScissorsEngine() }
    var state by remember { mutableStateOf(engine.newGame(bestOf = session.bestOf)) }
    var pendingOne by remember { mutableStateOf<RpsChoice?>(null) }
    var botThinking by remember { mutableStateOf(false) }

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

    val turnText = when {
        effectiveMode == GameMode.ONLINE && displaySeriesOver && displayWinner == PlayerId.ONE -> "Player One wins the series"
        effectiveMode == GameMode.ONLINE && displaySeriesOver && displayWinner == PlayerId.TWO -> "Player Two wins the series"
        effectiveMode == GameMode.ONLINE && displaySeriesOver -> "Series drawn"
        effectiveMode == GameMode.ONLINE && onlineIHaveThrown -> "Waiting for your partner's throw"
        effectiveMode == GameMode.ONLINE -> "Round ${onlineCurrentRound + 1} of ${session.bestOf}: pick rock, paper or scissors"
        seriesOver && seriesWinner == PlayerId.ONE -> "Player One wins the series"
        seriesOver && seriesWinner == PlayerId.TWO -> if (effectiveMode == GameMode.BOT) "Bot wins the series" else "Player Two wins the series"
        seriesOver -> "Series drawn"
        botThinking -> "Bot is choosing"
        pendingOne != null -> "Player Two: pick now (Player One has picked)"
        else -> "Player One: pick rock, paper or scissors"
    }

    GameScreenScaffold(
        title = "Rock Paper Scissors",
        scoreOne = displayScoreOne,
        scoreTwo = displayScoreTwo,
        turnText = turnText,
        mode = effectiveMode,
        onlineConfigured = onlineConfigured,
        isPartnerTurn = effectiveMode == GameMode.ONLINE && onlineIHaveThrown && !onlineSeriesOver,
        onPlayLocalInstead = { effectiveMode = GameMode.LOCAL },
        onBack = onExit,
        onRematch = { reset() },
        onHome = onExit,
    ) {
        if (effectiveMode == GameMode.ONLINE) {
            for (round in 0 until onlineState.rounds.size) {
                val pair = onlinePairs[round] ?: continue
                val roundWinner = engine.roundWinner(pair.first, pair.second)
                Text(
                    text = "Round ${round + 1}: Player One ${pair.first.name.lowercase()} vs " +
                        "Player Two ${pair.second.name.lowercase()} - " +
                        when (roundWinner) {
                            PlayerId.ONE -> "Player One wins the round"
                            PlayerId.TWO -> "Player Two wins the round"
                            null -> "Tie"
                        },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
            if (!onlineSeriesOver) {
                Text(
                    text = "Round ${onlineCurrentRound + 1} of ${session.bestOf}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
        } else if (state.lastChoiceOne != null) {
            Text(
                text = "Player One last picked: ${state.lastChoiceOne!!.name.lowercase()}",
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Round ${state.rounds.size} of ${session.bestOf}",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            RpsChoice.entries.forEach { choice ->
                Button(
                    onClick = { onPick(choice) },
                    enabled = if (effectiveMode == GameMode.ONLINE) {
                        !onlineSeriesOver && !onlineIHaveThrown
                    } else {
                        !seriesOver && !botThinking
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(choice.name.lowercase().replaceFirstChar { it.uppercase() })
                }
            }
        }
        if (displaySeriesOver) {
            EndGameDialog(
                title = when (displayWinner) {
                    PlayerId.ONE -> "Player One wins"
                    PlayerId.TWO -> if (effectiveMode == GameMode.BOT) "Bot wins" else "Player Two wins"
                    null -> "Draw"
                },
                subtitle = "Rounds won: Player One $displayScoreOne - $displayScoreTwo Player Two. Best of ${session.bestOf}.",
                onRematch = { reset() },
                onHome = onExit,
            )
        }
    }
}
