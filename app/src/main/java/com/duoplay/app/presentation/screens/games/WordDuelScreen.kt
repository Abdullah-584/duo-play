package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.res.stringResource
import com.duoplay.app.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.domain.engine.LetterResult
import com.duoplay.app.domain.engine.WordDuelEngine
import com.duoplay.app.domain.engine.WordGuess
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.presentation.viewmodel.GameViewModel
import com.duoplay.app.presentation.components.DuoButton
import com.duoplay.app.presentation.components.DuoFilterChip
import com.duoplay.app.presentation.components.PaperBoardCard
import com.duoplay.app.presentation.components.WordTile
import com.duoplay.app.presentation.components.rememberGatedHaptics
import com.duoplay.app.presentation.components.tokenTextFieldColors
import com.duoplay.app.presentation.viewmodel.OnlineConnectionState
import kotlinx.coroutines.delay
import java.util.UUID

/**
 * Word Duel: Wordle mode (guess the 5-letter word in 6 tries, coloured
 * feedback from engine.feedback) and Scramble mode (unscramble the
 * word). 5 rounds, players alternate as the guesser.
 */
@Composable
fun WordDuelScreen(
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
    val engine = remember { WordDuelEngine() }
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
    var subMode by remember { mutableStateOf(WordSubMode.WORDLE) }
    var answer by rememberSaveable { mutableStateOf(engine.randomWord()) }
    var scrambleWord by rememberSaveable { mutableStateOf(engine.randomScrambleWord()) }
    var scrambled by rememberSaveable { mutableStateOf(engine.scramble(scrambleWord, kotlin.random.Random.Default)) }
    var guess by rememberSaveable { mutableStateOf("") }
    var guesses by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var attempts by rememberSaveable { mutableStateOf(0) }
    var round by rememberSaveable { mutableStateOf(1) }
    var scoreOne by rememberSaveable { mutableStateOf(0) }
    var scoreTwo by rememberSaveable { mutableStateOf(0) }
    var message by rememberSaveable { mutableStateOf("") }
    var roundOver by rememberSaveable { mutableStateOf(false) }
    var botThinking by rememberSaveable { mutableStateOf(false) }

    val duelOver = round > 5
    val winner: PlayerId? = when {
        !duelOver -> null
        scoreOne > scoreTwo -> PlayerId.ONE
        scoreTwo > scoreOne -> PlayerId.TWO
        else -> null
    }
    val guesserIsOne = round % 2 == 1

    // Live online play: both players guess the same word in each of
    // 5 rounds. The host (player ONE) sends a setup envelope as the
    // first move and both devices derive the same word per round from
    // its seed with engine.wordForRound. The shared scores are rebuilt
    // from scratch on every onlineMoves change by replaying the whole
    // ordered move list through engine.replayGuesses — never folded
    // onto current state, so a re-delivered guess can never score
    // twice. The first player to solve a round scores by attempts
    // used; a round ends when both players are done (solved, or 6
    // attempts used). Online play is Wordle mode only.
    val onlineMoves by viewModel.onlineMoves.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    // The SERVER match id (same on both phones), from the ViewModel —
    // never a client-generated id. The host derives the setup seed
    // from it, so both devices play the same words.
    val onlineMatchId by viewModel.onlineMatchId.collectAsState()
    var onlineSetupSentFor by rememberSaveable { mutableStateOf<String?>(null) }
    var onlineLocalActor by remember { mutableStateOf(PlayerId.ONE) }
    val onlineSetup = remember(onlineMoves) {
        onlineMoves.mapNotNull { engine.setupFromJson(it.moveJson) }.firstOrNull()
    }
    val onlineSeed = onlineSetup?.seed
    val onlineGuesses = remember(onlineMoves) {
        onlineMoves.mapNotNull { engine.moveFromJson(it.moveJson) }
    }
    val onlineReplay = remember(onlineSeed, onlineGuesses) {
        onlineSeed?.let { engine.replayGuesses(it, onlineGuesses) }
    }
    val onlineScoreOne = onlineReplay?.scoreOne ?: 0
    val onlineScoreTwo = onlineReplay?.scoreTwo ?: 0
    val onlineDuelOver = onlineReplay?.duelOver == true
    val onlineWinner: PlayerId? = when {
        !onlineDuelOver -> null
        onlineScoreOne > onlineScoreTwo -> PlayerId.ONE
        onlineScoreTwo > onlineScoreOne -> PlayerId.TWO
        else -> null
    }
    // The round in play: the first round that is not over yet.
    val onlineCurrentRound: Int? = (0..4).firstOrNull { r ->
        onlineReplay?.rounds?.get(r)?.roundOver != true
    }
    val onlineCurrentWord: String? = if (onlineSeed == null || onlineCurrentRound == null) {
        null
    } else {
        engine.wordForRound(onlineSeed, onlineCurrentRound)
    }
    // Who guesses next on this device: this device's slot in Supabase
    // mode; on one shared phone the players take turns guessing and
    // the input flips to the other player after each guess.
    val onlineActor: PlayerId = if (onlineConfigured) onlineSlot else onlineLocalActor
    val onlinePartnerSlot: PlayerId = if (onlineConfigured) onlineSlot.other() else onlineActor.other()
    val onlineMyGuesses: List<String> = if (onlineCurrentRound == null) {
        emptyList()
    } else {
        onlineGuesses.filter { it.round == onlineCurrentRound && it.player == onlineActor }.map { it.guess }
    }
    val onlinePartnerGuesses: List<String> = if (onlineCurrentRound == null) {
        emptyList()
    } else {
        onlineGuesses.filter { it.round == onlineCurrentRound && it.player == onlinePartnerSlot }.map { it.guess }
    }
    val onlineISolvedCurrent = onlineCurrentWord != null &&
        onlineMyGuesses.any { it.equals(onlineCurrentWord, ignoreCase = true) }
    // This device has finished the current round (solved it, or used
    // all 6 attempts). The partner's guesses — with their coloured
    // feedback — stay hidden until then: each guess leaks letter
    // information about the shared word, so showing them early would
    // let this device solve the round from the partner's work.
    val onlineIFinishedCurrent = onlineISolvedCurrent || onlineMyGuesses.size >= 6
    val onlineCanGuess = onlineSeed != null && onlineCurrentRound != null && !onlineDuelOver &&
        !onlineISolvedCurrent && onlineMyGuesses.size < 6

    fun onlineRecord(): MatchRecord = MatchRecord(
        id = UUID.randomUUID().toString(),
        pairId = "local",
        gameType = GameType.WORD_DUEL,
        winnerId = null,
        scoreOne = 0,
        scoreTwo = 0,
        playedAtEpochMs = System.currentTimeMillis(),
        mode = GameMode.ONLINE,
    )

    fun startOnlineMatch() {
        val record = onlineRecord()
        onlineSetupSentFor = null
        onlineLocalActor = PlayerId.ONE
        viewModel.setOnlineTurnMode(true)
        viewModel.startOnlineMatch(record)
    }

    // Starting or leaving online mode starts or stops the live match.
    // Simultaneous mode is selected before the match starts so moves
    // are accepted in sequence order regardless of player. A rematch
    // starts a fresh online match with a new match id and a fresh setup.
    LaunchedEffect(effectiveMode) {
        if (effectiveMode == GameMode.ONLINE) {
            startOnlineMatch()
        } else {
            viewModel.stopOnlineMatch()
        }
    }

    // The host sends the setup once per match. startOnlineMatch sets
    // the match id asynchronously, so an early send is dropped and
    // retried until the setup appears in the move list; the effect
    // restarts on every move change, so a successful send cancels the
    // retry loop before it can send twice.
    LaunchedEffect(onlineMatchId, onlineMoves) {
        if (effectiveMode != GameMode.ONLINE) return@LaunchedEffect
        if (onlineSlot != PlayerId.ONE) return@LaunchedEffect
        val matchId = onlineMatchId ?: return@LaunchedEffect
        if (onlineSetupSentFor == matchId) return@LaunchedEffect
        if (onlineSetup != null) {
            onlineSetupSentFor = matchId
            return@LaunchedEffect
        }
        repeat(10) {
            viewModel.sendOnlineMove(
                engine.setupJsonForMatch(matchId),
                viewModel.nextOnlineSequence(),
                PlayerId.ONE,
            )
            delay(300)
            if (onlineSetupSentFor == matchId) return@LaunchedEffect
        }
    }

    // Record the shared result only once the replayed duel is over on
    // this device, so a device never records a result its partner has
    // not reached.
    LaunchedEffect(onlineDuelOver) {
        if (effectiveMode == GameMode.ONLINE && onlineDuelOver) {
            viewModel.recordMatch(onlineWinner, onlineScoreOne, onlineScoreTwo)
        }
    }

    LaunchedEffect(duelOver) {
        if (duelOver) {
            viewModel.recordMatch(winner, scoreOne, scoreTwo)
        }
    }

    // Bot guesses in Wordle mode on its rounds, once per attempt, until the
    // round ends. Attempts is a key so the effect loops after each bot guess.
    LaunchedEffect(round, effectiveMode, attempts) {
        if (effectiveMode == GameMode.BOT && !guesserIsOne && !duelOver && !roundOver && subMode == WordSubMode.WORDLE) {
            botThinking = true
            delay(900)
            val botGuess = engine.randomWord()
            guesses = guesses + botGuess
            attempts++
            if (botGuess.equals(answer, ignoreCase = true)) {
                scoreTwo += engine.scoreFor(attempts)
                roundOver = true
            } else if (attempts >= 6) {
                roundOver = true
            }
            botThinking = false
        }
    }

    fun nextRound() {
        round++
        answer = engine.randomWord()
        scrambleWord = engine.randomScrambleWord()
        scrambled = engine.scramble(scrambleWord, kotlin.random.Random.Default)
        guesses = emptyList()
        attempts = 0
        guess = ""
        message = ""
        roundOver = false
    }

    fun reset() {
        if (effectiveMode == GameMode.ONLINE) {
            viewModel.resetRecorded()
            guess = ""
            message = ""
            startOnlineMatch()
            return
        }
        round = 1
        scoreOne = 0
        scoreTwo = 0
        nextRound()
        viewModel.resetRecorded()
    }

    fun submitWordleGuess() {
        haptics.tap()
        if (effectiveMode == GameMode.ONLINE) {
            val roundIndex = onlineCurrentRound ?: return
            val word = guess.trim().lowercase()
            if (word.length != 5) {
                message = "Enter a 5 letter word."
                return
            }
            if (!engine.isValidWord(word)) {
                message = "That is not a valid word."
                return
            }
            if (!onlineCanGuess) return
            viewModel.sendOnlineMove(
                engine.moveToJson(WordGuess(onlineActor, roundIndex, word)),
                viewModel.nextOnlineSequence(),
                onlineActor,
            )
            guess = ""
            message = ""
            if (!onlineConfigured) onlineLocalActor = onlineActor.other()
            return
        }
        val word = guess.trim().lowercase()
        if (word.length != 5) {
            message = "Enter a 5 letter word."
            return
        }
        if (!engine.isValidWord(word)) {
            message = "That is not a valid word."
            return
        }
        guesses = guesses + word
        attempts++
        guess = ""
        if (word.equals(answer, ignoreCase = true)) {
            val points = engine.scoreFor(attempts)
            if (guesserIsOne) scoreOne += points else scoreTwo += points
            message = "Correct! $points points."
            roundOver = true
        } else if (attempts >= 6) {
            message = "Out of tries. The word was ${answer.uppercase()}."
            roundOver = true
        } else {
            message = ""
        }
    }

    fun submitScrambleGuess() {
        haptics.tap()
        val word = guess.trim().lowercase()
        if (word.equals(scrambleWord, ignoreCase = true)) {
            val points = engine.scoreFor(attempts + 1)
            if (guesserIsOne) scoreOne += points else scoreTwo += points
            message = "Correct! $points points."
            roundOver = true
        } else {
            attempts++
            message = "Not quite. Try again."
        }
        guess = ""
    }

    val displayScoreOne = if (effectiveMode == GameMode.ONLINE) onlineScoreOne else scoreOne
    val displayScoreTwo = if (effectiveMode == GameMode.ONLINE) onlineScoreTwo else scoreTwo
    val displayDuelOver = if (effectiveMode == GameMode.ONLINE) onlineDuelOver else duelOver
    val displayWinner = if (effectiveMode == GameMode.ONLINE) onlineWinner else winner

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
        effectiveMode == GameMode.ONLINE && onlineSetup == null -> "Waiting for the duel to start"
        effectiveMode == GameMode.ONLINE && onlineDuelOver -> "Duel finished"
        effectiveMode == GameMode.ONLINE -> "Round ${(onlineCurrentRound ?: 4) + 1} of 5. Both players guess the same word."
        duelOver -> "Duel finished"
        roundOver -> "Round $round done. Start the next round."
        subMode == WordSubMode.WORDLE -> "Round $round of 5. ${if (guesserIsOne) nameOne else nameTwo} guesses the 5 letter word."
        else -> "Round $round of 5. ${if (guesserIsOne) nameOne else nameTwo} unscrambles the word."
    }

    GameScreenScaffold(
        recordError = recordError,
        onRetryRecord = { viewModel.retryRecordMatch() },
        onDismissRecordError = { viewModel.clearRecordError() },
        title = "Word Duel",
        scoreOne = displayScoreOne,
        scoreTwo = displayScoreTwo,
        turnText = turnText,
        mode = effectiveMode,
        onlineConfigured = onlineConfigured,
        isPartnerTurn = false,
        playerOneName = nameOne,
        playerTwoName = nameTwo,
        onlineError = onlineConnection == OnlineConnectionState.ERROR,
        onPlayLocalInstead = { effectiveMode = GameMode.LOCAL },
        onBack = onExit,
        onRematch = { reset() },
        onHome = onExit,
        subtitle = when {
            displayDuelOver -> stringResource(R.string.games_duel_complete)
            effectiveMode == GameMode.ONLINE -> stringResource(
                R.string.games_word_round_of,
                (onlineCurrentRound ?: 4) + 1,
            )
            else -> stringResource(R.string.games_word_round_of, round)
        },
        onlineConnection = onlineConnection,
        onRefresh = { reset() },
        rematchEnabled = displayDuelOver,
    ) {
        val colors = DuoPlayThemeTokens.colors
        if (effectiveMode == GameMode.ONLINE) {
            if (onlineSetup == null) {
                Text(stringResource(R.string.word_duel_waiting_for_the_duel_to_start_the_host_s),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            } else {
                // Finished rounds, with the word revealed now the round is over.
                for (roundIndex in 0..4) {
                    val result = onlineReplay?.rounds?.get(roundIndex)
                    if (result?.roundOver == true && roundIndex != onlineCurrentRound) {
                        val word = onlineSeed?.let { engine.wordForRound(it, roundIndex) }.orEmpty()
                        Text(
                            text = "Round ${roundIndex + 1}: the word was ${word.uppercase()}. " +
                                "$nameOne " + if (result.solvedOne) "solved it" else "did not solve it" +
                                " (${result.scoreOne} points). $nameTwo " +
                                if (result.solvedTwo) "solved it" else "did not solve it" +
                                " (${result.scoreTwo} points).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }
                if (onlineDuelOver) {
                    Text(
                        text = "Duel finished. Points: $nameOne $onlineScoreOne - $onlineScoreTwo $nameTwo.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                } else if (onlineCurrentRound != null && onlineCurrentWord != null) {
                    val roundIndex = onlineCurrentRound
                    if (!onlineConfigured) {
                        // Player names can be long: scroll rather than clip.
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                        ) {
                            DuoFilterChip(
                                selected = onlineActor == PlayerId.ONE,
                                onClick = { onlineLocalActor = PlayerId.ONE },
                                label = "Guessing as $nameOne",
                            )
                            DuoFilterChip(
                                selected = onlineActor == PlayerId.TWO,
                                onClick = { onlineLocalActor = PlayerId.TWO },
                                label = "Guessing as $nameTwo",
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                    Text(stringResource(R.string.word_duel_your_guesses),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    onlineMyGuesses.forEach { past ->
                        val feedback = engine.feedback(past, onlineCurrentWord)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            past.uppercase().forEachIndexed { i, ch ->
                                val result = feedback.getOrNull(i)
                                WordTile(
                                    letter = ch,
                                    result = result ?: LetterResult.ABSENT,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                    Text(
                        text = "Attempts used: ${onlineMyGuesses.size} / 6",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    // The partner's guesses stay hidden until this
                    // device has finished the round (see
                    // onlineIFinishedCurrent): their feedback leaks
                    // letter information about the shared word.
                    if (onlineIFinishedCurrent) {
                        Text(
                            text = "Partner guesses (${onlinePartnerGuesses.size}):",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.ink,
                        )
                        onlinePartnerGuesses.forEach { past ->
                            val feedback = engine.feedback(past, onlineCurrentWord)
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                past.uppercase().forEachIndexed { i, ch ->
                                    val result = feedback.getOrNull(i)
                                    WordTile(
                                        letter = ch,
                                        result = result ?: LetterResult.ABSENT,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                        }
                    } else {
                        Text(
                            text = "Partner has made ${onlinePartnerGuesses.size} guess(es) this round.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    if (onlineCanGuess) {
                        OutlinedTextField(
                            value = guess,
                            onValueChange = { guess = it.filter { ch -> ch.isLetter() }.take(5).lowercase() },
                            label = { Text(stringResource(R.string.word_duel_your_guess_5_letters)) },
                            singleLine = true,
                            colors = tokenTextFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        DuoButton(
                            text = "Submit guess",
                            onClick = { submitWordleGuess() },
                            enabled = guess.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Text(
                            text = if (onlineISolvedCurrent) {
                                "You solved round ${roundIndex + 1}. Waiting for your partner to finish the round."
                            } else {
                                "Out of tries for round ${roundIndex + 1}. Waiting for your partner to finish the round."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                    }
                    if (message.isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(text = message, style = MaterialTheme.typography.bodyMedium, color = colors.bodyText)
                    }
                }
            }
        } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DuoFilterChip(
                selected = subMode == WordSubMode.WORDLE,
                onClick = { subMode = WordSubMode.WORDLE },
                label = "Wordle",
            )
            DuoFilterChip(
                selected = subMode == WordSubMode.SCRAMBLE,
                onClick = { subMode = WordSubMode.SCRAMBLE },
                label = "Scramble",
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        if (subMode == WordSubMode.WORDLE) {
            PaperBoardCard {
                Text(stringResource(R.string.word_duel_your_guesses),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink,
                )
                Spacer(modifier = Modifier.height(8.dp))
                guesses.forEach { past ->
                val feedback = engine.feedback(past, answer)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    past.uppercase().forEachIndexed { i, ch ->
                        val result = feedback.getOrNull(i)
                        WordTile(
                            letter = ch,
                            result = result ?: LetterResult.ABSENT,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
            }
                Text(
                    text = "Attempts used: $attempts / 6",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            }
        } else {
            PaperBoardCard {
                Text(stringResource(R.string.word_duel_unscramble), style = MaterialTheme.typography.titleMedium, color = colors.ink)
                Text(text = scrambled.uppercase(), style = MaterialTheme.typography.headlineLarge, color = colors.ink)
                Text(text = "Attempts: $attempts", style = MaterialTheme.typography.bodyMedium, color = colors.bodyText)
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        if (!roundOver && !duelOver) {
            OutlinedTextField(
                value = guess,
                onValueChange = { guess = it.filter { ch -> ch.isLetter() }.take(5).lowercase() },
                label = { Text(if (subMode == WordSubMode.WORDLE) "Your guess (5 letters)" else "Your answer") },
                singleLine = true,
                colors = tokenTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
                enabled = !botThinking && (guesserIsOne || effectiveMode != GameMode.BOT),
            )
            Spacer(modifier = Modifier.height(8.dp))
            DuoButton(
                text = "Submit guess",
                onClick = { if (subMode == WordSubMode.WORDLE) submitWordleGuess() else submitScrambleGuess() },
                enabled = guess.isNotBlank() && !botThinking && (guesserIsOne || effectiveMode != GameMode.BOT),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (message.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = message, style = MaterialTheme.typography.bodyMedium, color = colors.bodyText)
        }
        if (roundOver && !duelOver) {
            Spacer(modifier = Modifier.height(12.dp))
            DuoButton(
                text = "Next round",
                onClick = { nextRound() },
                primary = false,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        }
        if (displayDuelOver) {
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
                    "Points: $nameOne $displayScoreOne - $displayScoreTwo $nameTwo.",
                )
            }
        }
    }
}

private enum class WordSubMode { WORDLE, SCRAMBLE }
