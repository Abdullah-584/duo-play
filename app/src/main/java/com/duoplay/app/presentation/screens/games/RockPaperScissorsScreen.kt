package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.R
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.core.util.GameBoardSnapshot
import com.duoplay.app.core.util.rangeToApply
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
    val context = LocalContext.current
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
    val onlineIsMyTurn by viewModel.onlineIsMyTurn.collectAsState()
    val onlineMatchId by viewModel.onlineMatchId.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    // Phase 2 incremental fold: only the new tail of the move list
    // is parsed and appended; a range starting at 0 (first fold,
    // rejoin, list reset) starts the parsed lists again. The
    // engine replay below still runs over the parsed lists on each
    // change — that part is engine-owned.
    var onlineThrows by remember(onlineMatchId) { mutableStateOf<List<RpsThrow>>(emptyList()) }
    var appliedOnlineCount by remember(onlineMatchId) { mutableIntStateOf(0) }
    LaunchedEffect(onlineMoves) {
        if (effectiveMode == GameMode.ONLINE) {
            val range = rangeToApply(appliedOnlineCount, onlineMoves.size)
            if (range != null) {
                var throws = if (range.first == 0) emptyList() else onlineThrows
                for (i in range) {
                    engine.moveFromJson(onlineMoves[i].moveJson)?.let { throws = throws + it }
                }
                onlineThrows = throws
                appliedOnlineCount = onlineMoves.size
            }
        }
    }

    // Phase 2 turn publishing: simultaneous throws, so this device
    // may always act once READY.
    // Keyed on the connection too: setOnlineTurn is ignored until
    // flexible mode is selected, so republishing on READY covers
    // any declaration-order race with the start effect.
    LaunchedEffect(effectiveMode, onlineConnection) {
        if (effectiveMode == GameMode.ONLINE) {
            viewModel.setOnlineTurn(true)
        }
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
            if (!onlineInputEnabled) return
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
        effectiveMode == GameMode.ONLINE && displaySeriesOver && displayWinner == PlayerId.ONE -> stringResource(R.string.games_rock_paper_scissors_wins_the_series, nameOne)
        effectiveMode == GameMode.ONLINE && displaySeriesOver && displayWinner == PlayerId.TWO -> stringResource(R.string.games_rock_paper_scissors_wins_the_series, nameTwo)
        effectiveMode == GameMode.ONLINE && displaySeriesOver -> stringResource(R.string.games_rock_paper_scissors_series_drawn)
        effectiveMode == GameMode.ONLINE && onlineIHaveThrown -> stringResource(R.string.games_rock_paper_scissors_waiting_for_your_partner_s_throw)
        effectiveMode == GameMode.ONLINE -> stringResource(R.string.games_rock_paper_scissors_round_of_pick_rock_paper_or, onlineCurrentRound + 1, session.bestOf)
        seriesOver && seriesWinner == PlayerId.ONE -> stringResource(R.string.games_rock_paper_scissors_wins_the_series, nameOne)
        seriesOver && seriesWinner == PlayerId.TWO -> if (effectiveMode == GameMode.BOT) stringResource(R.string.games_rock_paper_scissors_bot_wins_the_series) else stringResource(R.string.games_rock_paper_scissors_wins_the_series, nameTwo)
        seriesOver -> stringResource(R.string.games_rock_paper_scissors_series_drawn)
        botThinking -> stringResource(R.string.games_rock_paper_scissors_bot_is_choosing)
        pendingOne != null -> stringResource(R.string.games_rock_paper_scissors_pick_now_has_picked, nameTwo, nameOne)
        else -> stringResource(R.string.games_rock_paper_scissors_pick_rock_paper_or_scissors, nameOne)
    }

    GameScreenScaffold(
        recordError = recordError,
        onRetryRecord = { viewModel.retryRecordMatch() },
        onDismissRecordError = { viewModel.clearRecordError() },
        title = stringResource(R.string.games_rock_paper_scissors_rock_paper_scissors),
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
            stringResource(R.string.bot)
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
        viewModel = viewModel,
        onRetryOnline = { viewModel.setOnlineTurnMode(true); viewModel.startOnlineMatch(onlineRecord()) },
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
                            text = stringResource(
                                R.string.games_rock_paper_scissors_round_result,
                                round + 1,
                                nameOne,
                                pair.first.name.lowercase(),
                                nameTwo,
                                pair.second.name.lowercase(),
                                when (roundWinner) {
                                    PlayerId.ONE -> stringResource(R.string.games_rock_paper_scissors_wins_the_round, nameOne)
                                    PlayerId.TWO -> stringResource(R.string.games_rock_paper_scissors_wins_the_round, nameTwo)
                                    null -> stringResource(R.string.games_rock_paper_scissors_tie)
                                },
                            ),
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
                    text = stringResource(R.string.games_rock_paper_scissors_round_of, onlineCurrentRound + 1, session.bestOf),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
        } else if (state.lastChoiceOne != null) {
            Text(
                text = stringResource(R.string.games_rock_paper_scissors_last_picked, nameOne, state.lastChoiceOne!!.name.lowercase()),
                style = MaterialTheme.typography.titleMedium,
                color = colors.playerOneText,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.games_rock_paper_scissors_round_of, state.rounds.size, session.bestOf),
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
                    context.getString(R.string.games_rock_paper_scissors_rounds_won_best_of, nameOne, displayScoreOne, displayScoreTwo, nameTwo, session.bestOf),
                )
            }
        }
    }
}
