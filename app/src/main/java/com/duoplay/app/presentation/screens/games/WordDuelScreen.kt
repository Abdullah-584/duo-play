package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.duoplay.app.domain.engine.LetterResult
import com.duoplay.app.domain.engine.WordDuelEngine
import com.duoplay.app.domain.engine.WordGuess
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.presentation.viewmodel.GameViewModel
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
) {
    val engine = remember { WordDuelEngine() }
    val onlineConfigured by viewModel.onlineConfigured.collectAsState()
    var effectiveMode by remember { mutableStateOf(mode) }
    var subMode by remember { mutableStateOf(WordSubMode.WORDLE) }
    var answer by remember { mutableStateOf(engine.randomWord()) }
    var scrambleWord by remember { mutableStateOf(engine.randomScrambleWord()) }
    var scrambled by remember { mutableStateOf(engine.scramble(scrambleWord, kotlin.random.Random.Default)) }
    var guess by remember { mutableStateOf("") }
    var guesses by remember { mutableStateOf<List<String>>(emptyList()) }
    var attempts by remember { mutableStateOf(0) }
    var round by remember { mutableStateOf(1) }
    var scoreOne by remember { mutableStateOf(0) }
    var scoreTwo by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf("") }
    var roundOver by remember { mutableStateOf(false) }
    var botThinking by remember { mutableStateOf(false) }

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
    var onlineMatchId by remember { mutableStateOf<String?>(null) }
    var onlineSetupSentFor by remember { mutableStateOf<String?>(null) }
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
        onlineMatchId = record.id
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

    val turnText = when {
        effectiveMode == GameMode.ONLINE && onlineSetup == null -> "Waiting for the duel to start"
        effectiveMode == GameMode.ONLINE && onlineDuelOver -> "Duel finished"
        effectiveMode == GameMode.ONLINE -> "Round ${(onlineCurrentRound ?: 4) + 1} of 5. Both players guess the same word."
        duelOver -> "Duel finished"
        roundOver -> "Round $round done. Start the next round."
        subMode == WordSubMode.WORDLE -> "Round $round of 5. ${if (guesserIsOne) "Player One" else "Player Two"} guesses the 5 letter word."
        else -> "Round $round of 5. ${if (guesserIsOne) "Player One" else "Player Two"} unscrambles the word."
    }

    GameScreenScaffold(
        title = "Word Duel",
        scoreOne = displayScoreOne,
        scoreTwo = displayScoreTwo,
        turnText = turnText,
        mode = effectiveMode,
        onlineConfigured = onlineConfigured,
        isPartnerTurn = false,
        onPlayLocalInstead = { effectiveMode = GameMode.LOCAL },
        onBack = onExit,
        onRematch = { reset() },
        onHome = onExit,
    ) {
        if (effectiveMode == GameMode.ONLINE) {
            if (onlineSetup == null) {
                Text(
                    text = "Waiting for the duel to start. The host sends the shared word when the match opens.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                // Finished rounds, with the word revealed now the round is over.
                for (roundIndex in 0..4) {
                    val result = onlineReplay?.rounds?.get(roundIndex)
                    if (result?.roundOver == true && roundIndex != onlineCurrentRound) {
                        val word = onlineSeed?.let { engine.wordForRound(it, roundIndex) }.orEmpty()
                        Text(
                            text = "Round ${roundIndex + 1}: the word was ${word.uppercase()}. " +
                                "Player One " + if (result.solvedOne) "solved it" else "did not solve it" +
                                " (${result.scoreOne} points). Player Two " +
                                if (result.solvedTwo) "solved it" else "did not solve it" +
                                " (${result.scoreTwo} points).",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }
                if (onlineDuelOver) {
                    Text(
                        text = "Duel finished. Points: Player One $onlineScoreOne - $onlineScoreTwo Player Two.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else if (onlineCurrentRound != null && onlineCurrentWord != null) {
                    val roundIndex = onlineCurrentRound
                    if (!onlineConfigured) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = onlineActor == PlayerId.ONE,
                                onClick = { onlineLocalActor = PlayerId.ONE },
                                label = { Text("Guessing as Player One") },
                            )
                            FilterChip(
                                selected = onlineActor == PlayerId.TWO,
                                onClick = { onlineLocalActor = PlayerId.TWO },
                                label = { Text("Guessing as Player Two") },
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                    Text(
                        text = "Your guesses:",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    onlineMyGuesses.forEach { past ->
                        val feedback = engine.feedback(past, onlineCurrentWord)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            past.uppercase().forEachIndexed { i, ch ->
                                val result = feedback.getOrNull(i)
                                Text(
                                    text = ch.toString(),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = when (result) {
                                        LetterResult.CORRECT -> MaterialTheme.colorScheme.primary
                                        LetterResult.PRESENT -> MaterialTheme.colorScheme.secondary
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                    Text(
                        text = "Attempts used: ${onlineMyGuesses.size} / 6",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Partner guesses (${onlinePartnerGuesses.size}):",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    onlinePartnerGuesses.forEach { past ->
                        val feedback = engine.feedback(past, onlineCurrentWord)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            past.uppercase().forEachIndexed { i, ch ->
                                val result = feedback.getOrNull(i)
                                Text(
                                    text = ch.toString(),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = when (result) {
                                        LetterResult.CORRECT -> MaterialTheme.colorScheme.primary
                                        LetterResult.PRESENT -> MaterialTheme.colorScheme.secondary
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    if (onlineCanGuess) {
                        OutlinedTextField(
                            value = guess,
                            onValueChange = { guess = it.filter { ch -> ch.isLetter() }.take(5).lowercase() },
                            label = { Text("Your guess (5 letters)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = { submitWordleGuess() },
                            enabled = guess.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Submit guess")
                        }
                    } else {
                        Text(
                            text = if (onlineISolvedCurrent) {
                                "You solved round ${roundIndex + 1}. Waiting for your partner to finish the round."
                            } else {
                                "Out of tries for round ${roundIndex + 1}. Waiting for your partner to finish the round."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (message.isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(text = message, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = subMode == WordSubMode.WORDLE,
                onClick = { subMode = WordSubMode.WORDLE },
                label = { Text("Wordle") },
            )
            FilterChip(
                selected = subMode == WordSubMode.SCRAMBLE,
                onClick = { subMode = WordSubMode.SCRAMBLE },
                label = { Text("Scramble") },
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        if (subMode == WordSubMode.WORDLE) {
            guesses.forEach { past ->
                val feedback = engine.feedback(past, answer)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    past.uppercase().forEachIndexed { i, ch ->
                        val result = feedback.getOrNull(i)
                        Text(
                            text = ch.toString(),
                            style = MaterialTheme.typography.titleLarge,
                            color = when (result) {
                                LetterResult.CORRECT -> MaterialTheme.colorScheme.primary
                                LetterResult.PRESENT -> MaterialTheme.colorScheme.secondary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
            }
            Text(text = "Attempts used: $attempts / 6", style = MaterialTheme.typography.bodyMedium)
        } else {
            Text(text = "Unscramble:", style = MaterialTheme.typography.titleMedium)
            Text(text = scrambled.uppercase(), style = MaterialTheme.typography.headlineLarge)
            Text(text = "Attempts: $attempts", style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(modifier = Modifier.height(16.dp))
        if (!roundOver && !duelOver) {
            OutlinedTextField(
                value = guess,
                onValueChange = { guess = it.filter { ch -> ch.isLetter() }.take(5).lowercase() },
                label = { Text(if (subMode == WordSubMode.WORDLE) "Your guess (5 letters)" else "Your answer") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                enabled = !botThinking && (guesserIsOne || effectiveMode != GameMode.BOT),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = { if (subMode == WordSubMode.WORDLE) submitWordleGuess() else submitScrambleGuess() },
                enabled = guess.isNotBlank() && !botThinking && (guesserIsOne || effectiveMode != GameMode.BOT),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Submit guess")
            }
        }
        if (message.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = message, style = MaterialTheme.typography.bodyMedium)
        }
        if (roundOver && !duelOver) {
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(onClick = { nextRound() }, modifier = Modifier.fillMaxWidth()) {
                Text("Next round")
            }
        }
        }
        if (displayDuelOver) {
            EndGameDialog(
                title = when (displayWinner) {
                    PlayerId.ONE -> "Player One wins"
                    PlayerId.TWO -> if (effectiveMode == GameMode.BOT) "Bot wins" else "Player Two wins"
                    null -> "Draw"
                },
                subtitle = "Points: Player One $displayScoreOne - $displayScoreTwo Player Two.",
                onRematch = { reset() },
                onHome = onExit,
            )
        }
    }
}

private enum class WordSubMode { WORDLE, SCRAMBLE }
