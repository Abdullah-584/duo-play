package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import com.duoplay.app.data.content.CardKind
import com.duoplay.app.data.content.CoupleQuizBank
import com.duoplay.app.data.content.TruthDareDeck
import com.duoplay.app.domain.engine.CoupleQuizEngine
import com.duoplay.app.domain.engine.CoupleQuizEngine.Companion.ONLINE_QUESTION_COUNT
import com.duoplay.app.domain.engine.DareEngine
import com.duoplay.app.domain.engine.OnlineSetup
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.presentation.viewmodel.GameViewModel
import com.duoplay.app.presentation.viewmodel.HeartsViewModel
import com.duoplay.app.presentation.viewmodel.OnlineConnectionState
import java.time.LocalDate
import java.util.UUID

/**
 * Who Knows Me Best: quiz mode (10 questions from CoupleQuizBank, both
 * players answer, scored by engine.score) and Truth or Dare mode
 * (daily cards from TruthDareDeck.dailyCards, deterministic by date).
 *
 * Online play (simultaneous / shared-state, no turns): the host
 * (player ONE) sends the setup envelope {"type":"setup","seed":N,
 * "count":10} as sequence 0; both devices pick the same 10 questions
 * deterministically from the seed (the bank indices shuffled with
 * Random(seed), the first 10 taken in shuffled order). Each player
 * answers every question at their own pace, one move per answer
 * ({"type":"answer","q":Q,"choice":C,"player":P}); both devices score
 * with engine.score(answers, questions) once both players have
 * answered all questions. The screen never reveals the partner's
 * answer to a question before you have answered it yourself. Truth or
 * Dare cards are NOT synced move-by-move: they are local to each
 * device from the daily deck, and the screen says so in online mode.
 * The shared state is rebuilt from scratch on every onlineMoves change
 * by replaying the whole ordered move list from a fresh state, never
 * by applying a move onto the current state.
 */
@Composable
fun CoupleQuizScreen(
    mode: GameMode,
    onExit: () -> Unit,
    viewModel: GameViewModel = hiltViewModel(),
    heartsViewModel: HeartsViewModel = hiltViewModel(),
) {
    val onlineConfigured by viewModel.onlineConfigured.collectAsState()
    val heartsState by heartsViewModel.state.collectAsState()
    val engine = remember { CoupleQuizEngine() }
    var effectiveMode by remember { mutableStateOf(mode) }
    var subMode by remember { mutableStateOf(CoupleSubMode.QUIZ) }
    var questions by remember { mutableStateOf(CoupleQuizBank.questions.shuffled().take(10)) }
    var index by remember { mutableStateOf(0) }
    var answersOne by remember { mutableStateOf<List<Int>>(emptyList()) }
    var answersTwo by remember { mutableStateOf<List<Int>>(emptyList()) }
    var phase by remember { mutableStateOf(CoupleQuizPhase.PLAYER_ONE) }
    var scoreOne by remember { mutableStateOf(0) }
    var scoreTwo by remember { mutableStateOf(0) }
    var quizDone by remember { mutableStateOf(false) }
    var cardFilter by remember { mutableStateOf<CardKind?>(null) }
    var cardIndex by remember { mutableStateOf(0) }
    var revealed by remember { mutableStateOf(false) }
    var customDare by remember { mutableStateOf("") }

    // Live online play: replay the whole ordered move list from a
    // fresh state on every change (see the engine foldOnlineMoves).
    val onlineMoves by viewModel.onlineMoves.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    val onlineConnection by viewModel.onlineConnection.collectAsState()
    var onlineMatchId by remember { mutableStateOf(UUID.randomUUID().toString()) }
    var onlineState by remember { mutableStateOf(engine.foldOnlineMoves(emptyList())) }
    var onlineSetupSent by remember { mutableStateOf(false) }

    fun onlineRecord(): MatchRecord = MatchRecord(
        id = onlineMatchId,
        pairId = "local",
        gameType = GameType.COUPLE_QUIZ,
        winnerId = null,
        scoreOne = 0,
        scoreTwo = 0,
        playedAtEpochMs = System.currentTimeMillis(),
        mode = GameMode.ONLINE,
    )

    LaunchedEffect(effectiveMode) {
        if (effectiveMode == GameMode.ONLINE) {
            // Simultaneous game: no turns, moves are accepted in
            // sequence order regardless of player.
            viewModel.setOnlineTurnMode(true)
            viewModel.startOnlineMatch(onlineRecord())
        } else {
            viewModel.stopOnlineMatch()
        }
    }

    // Replay from fresh: rebuild the shared state from the whole
    // ordered move list whenever it changes. This also handles
    // rejoining a match the partner already started.
    LaunchedEffect(onlineMoves) {
        if (effectiveMode == GameMode.ONLINE) {
            onlineState = engine.foldOnlineMoves(onlineMoves.map { it.moveJson })
        }
    }

    // The host sends the setup envelope (sequence 0) once the match
    // exists. The seed is derived from the match id, so both devices
    // pick the same questions from it.
    LaunchedEffect(onlineMoves, onlineSlot, onlineConnection, onlineState) {
        if (effectiveMode == GameMode.ONLINE && !onlineSetupSent &&
            onlineConnection != OnlineConnectionState.OFFLINE &&
            onlineSlot == PlayerId.ONE && onlineState.seed == null
        ) {
            val seed = OnlineSetup.seedForMatch(onlineMatchId)
            viewModel.sendOnlineMove(
                engine.setupJson(seed, ONLINE_QUESTION_COUNT),
                viewModel.nextOnlineSequence(),
                PlayerId.ONE,
            )
            onlineSetupSent = true
        }
    }

    // Online quiz progress: my current question is my first
    // unanswered one; the partner's answers are only shown for
    // questions I have already answered.
    val onlineMyAnswers = if (onlineSlot == PlayerId.ONE) onlineState.answersOne else onlineState.answersTwo
    val onlinePartnerAnswers = if (onlineSlot == PlayerId.ONE) onlineState.answersTwo else onlineState.answersOne
    val onlineMyIndex = onlineMyAnswers.indexOfFirst { it == null }.takeIf { it >= 0 }
        ?: onlineMyAnswers.size
    val onlineQuizDone = onlineState.isComplete
    val onlineScores = onlineState.scores()
    val onlineWinner = onlineState.winner

    val dailyCards = remember {
        val today = LocalDate.now().toString()
        TruthDareDeck.dailyCards(today, today.hashCode().toLong())
    }
    val filteredCards = dailyCards.filter { cardFilter == null || it.kind == cardFilter }
    val currentCard = filteredCards.getOrNull(cardIndex)

    val question = questions.getOrNull(index)
    val localWinner: PlayerId? = when {
        !quizDone -> null
        scoreOne > scoreTwo -> PlayerId.ONE
        scoreTwo > scoreOne -> PlayerId.TWO
        else -> null
    }
    val isQuizDone = if (effectiveMode == GameMode.ONLINE) onlineQuizDone else quizDone
    val winner: PlayerId? = if (effectiveMode == GameMode.ONLINE) onlineWinner else localWinner
    val displayScoreOne = if (effectiveMode == GameMode.ONLINE) onlineScores.first else scoreOne
    val displayScoreTwo = if (effectiveMode == GameMode.ONLINE) onlineScores.second else scoreTwo

    LaunchedEffect(isQuizDone) {
        if (isQuizDone) {
            viewModel.recordMatch(winner, displayScoreOne, displayScoreTwo)
        }
    }

    fun resetQuiz() {
        if (effectiveMode == GameMode.ONLINE) {
            onlineMatchId = UUID.randomUUID().toString()
            onlineSetupSent = false
            onlineState = engine.foldOnlineMoves(emptyList())
            viewModel.resetRecorded()
            viewModel.setOnlineTurnMode(true)
            viewModel.startOnlineMatch(onlineRecord())
            return
        }
        questions = CoupleQuizBank.questions.shuffled().take(10)
        index = 0
        answersOne = emptyList()
        answersTwo = emptyList()
        phase = CoupleQuizPhase.PLAYER_ONE
        scoreOne = 0
        scoreTwo = 0
        quizDone = false
        viewModel.resetRecorded()
    }

    fun answer(optionIndex: Int) {
        if (question == null || quizDone) return
        if (phase == CoupleQuizPhase.PLAYER_ONE) {
            answersOne = answersOne + optionIndex
            phase = CoupleQuizPhase.PLAYER_TWO
        } else {
            answersTwo = answersTwo + optionIndex
            if (index + 1 >= questions.size) {
                scoreOne = engine.score(answersOne, questions)
                scoreTwo = engine.score(answersTwo, questions)
                quizDone = true
            } else {
                index++
                phase = CoupleQuizPhase.PLAYER_ONE
            }
        }
    }

    fun answerOnline(optionIndex: Int) {
        if (effectiveMode != GameMode.ONLINE) return
        if (onlineQuizDone) return
        if (onlineMyIndex >= onlineState.questions.size) return
        viewModel.sendOnlineMove(
            engine.answerJson(onlineMyIndex, optionIndex, onlineSlot),
            viewModel.nextOnlineSequence(),
            onlineSlot,
        )
    }

    val turnText = when (subMode) {
        CoupleSubMode.QUIZ -> when {
            effectiveMode == GameMode.ONLINE && onlineState.seed == null ->
                "Waiting for Player One to start the quiz"
            effectiveMode == GameMode.ONLINE && onlineQuizDone -> "Quiz finished"
            effectiveMode == GameMode.ONLINE && onlineMyIndex >= onlineState.questions.size ->
                "You finished - waiting for your partner to finish"
            effectiveMode == GameMode.ONLINE ->
                "Question ${onlineMyIndex + 1} of ${onlineState.questions.size} - answer about your partner"
            quizDone -> "Quiz finished"
            phase == CoupleQuizPhase.PLAYER_ONE -> "Player One: question ${index + 1} of ${questions.size}"
            else -> "Player Two: question ${index + 1} of ${questions.size}"
        }
        CoupleSubMode.TRUTH_DARE -> "Truth or Dare - today's cards"
    }

    GameScreenScaffold(
        title = "Who Knows Me Best",
        scoreOne = displayScoreOne,
        scoreTwo = displayScoreTwo,
        turnText = turnText,
        mode = effectiveMode,
        onlineConfigured = onlineConfigured,
        isPartnerTurn = false,
        onPlayLocalInstead = { effectiveMode = GameMode.LOCAL },
        onBack = onExit,
        onRematch = { resetQuiz() },
        onHome = onExit,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = subMode == CoupleSubMode.QUIZ,
                onClick = { subMode = CoupleSubMode.QUIZ },
                label = { Text("Couple quiz") },
            )
            FilterChip(
                selected = subMode == CoupleSubMode.TRUTH_DARE,
                onClick = { subMode = CoupleSubMode.TRUTH_DARE },
                label = { Text("Truth or Dare") },
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        if (subMode == CoupleSubMode.QUIZ) {
            if (effectiveMode == GameMode.ONLINE) {
                Text(
                    text = "Online: the quiz is synced with your partner. Truth or Dare cards are local to each device and are not shared.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(16.dp))
                if (onlineState.seed == null) {
                    Text(
                        text = "Waiting for the host to send the questions.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else if (onlineQuizDone) {
                    Text(
                        text = "Player One: ${onlineScores.first} / ${onlineState.questions.size} correct",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = "Player Two: ${onlineScores.second} / ${onlineState.questions.size} correct",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                } else {
                    val onlineQuestion = onlineState.questions.getOrNull(onlineMyIndex)
                    if (onlineQuestion != null) {
                        Text(text = onlineQuestion.question, style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(text = "Category: ${onlineQuestion.category}", style = MaterialTheme.typography.bodyMedium)
                        Spacer(modifier = Modifier.height(16.dp))
                        Column(
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            onlineQuestion.options.forEachIndexed { optionIndex, option ->
                                OutlinedButton(
                                    onClick = { answerOnline(optionIndex) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(option)
                                }
                            }
                        }
                        // The partner's answer to the previous question
                        // is shown only once I have answered it.
                        if (onlineMyIndex > 0) {
                            val previous = onlineMyIndex - 1
                            val myPrevious = onlineMyAnswers.getOrNull(previous)
                            val partnerPrevious = onlinePartnerAnswers.getOrNull(previous)
                            val previousQuestion = onlineState.questions.getOrNull(previous)
                            if (myPrevious != null && previousQuestion != null) {
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = "Question ${previous + 1}: you answered " +
                                        "\"${previousQuestion.options.getOrNull(myPrevious) ?: ""}\".",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = if (partnerPrevious != null) {
                                        "Your partner answered " +
                                            "\"${previousQuestion.options.getOrNull(partnerPrevious) ?: ""}\"."
                                    } else {
                                        "Waiting for your partner's answer to question ${previous + 1}."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "You answered all ${onlineState.questions.size} questions. Waiting for your partner to finish.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            } else if (question != null && !quizDone) {
                Text(text = question.question, style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                Text(text = "Category: ${question.category}", style = MaterialTheme.typography.bodyMedium)
                Spacer(modifier = Modifier.height(16.dp))
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    question.options.forEachIndexed { optionIndex, option ->
                        OutlinedButton(
                            onClick = { answer(optionIndex) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(option)
                        }
                    }
                }
            } else if (quizDone) {
                Text(
                    text = "Player One: $scoreOne / ${questions.size} correct",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = "Player Two: $scoreTwo / ${questions.size} correct",
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        } else {
            if (effectiveMode == GameMode.ONLINE) {
                Text(
                    text = "Online: Truth or Dare cards are local to each device from the daily deck and are not shared with your partner. Only the quiz is synced.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = cardFilter == null,
                    onClick = { cardFilter = null; cardIndex = 0; revealed = false },
                    label = { Text("All") },
                )
                FilterChip(
                    selected = cardFilter == CardKind.TRUTH,
                    onClick = { cardFilter = CardKind.TRUTH; cardIndex = 0; revealed = false },
                    label = { Text("Truth") },
                )
                FilterChip(
                    selected = cardFilter == CardKind.DARE,
                    onClick = { cardFilter = CardKind.DARE; cardIndex = 0; revealed = false },
                    label = { Text("Dare") },
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(20.dp)) {
                    if (currentCard != null) {
                        Text(
                            text = currentCard.kind.name.lowercase().replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = if (revealed) currentCard.text else "Tap reveal to see today's card.",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    } else {
                        Text(text = "No cards for this filter today.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = { revealed = true },
                    enabled = currentCard != null && !revealed,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Reveal card")
                }
                OutlinedButton(
                    onClick = {
                        if (filteredCards.isNotEmpty()) {
                            cardIndex = (cardIndex + 1) % filteredCards.size
                            revealed = false
                        }
                    },
                    enabled = filteredCards.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Next card")
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Cards change daily. ${filteredCards.size} cards for today.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(16.dp))
            if (currentCard != null && currentCard.kind == CardKind.DARE && revealed) {
                Button(
                    onClick = { heartsViewModel.sendDare(currentCard.text, currentCard.id) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Send this dare to your partner (${DareEngine.SEND_COST} hearts)")
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
            OutlinedTextField(
                value = customDare,
                onValueChange = { customDare = it },
                label = { Text("Or write a custom dare") },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = {
                    heartsViewModel.sendDare(customDare, null)
                    customDare = ""
                },
                enabled = customDare.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Send custom dare (${DareEngine.SEND_COST} hearts)")
            }
            heartsState.message?.let { message ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (isQuizDone && subMode == CoupleSubMode.QUIZ) {
            EndGameDialog(
                title = when (winner) {
                    PlayerId.ONE -> "Player One wins"
                    PlayerId.TWO -> "Player Two wins"
                    null -> "Draw"
                },
                subtitle = "Correct answers: Player One $displayScoreOne - $displayScoreTwo Player Two.",
                onRematch = { resetQuiz() },
                onHome = onExit,
            )
        }
    }
}

private enum class CoupleSubMode { QUIZ, TRUTH_DARE }
private enum class CoupleQuizPhase { PLAYER_ONE, PLAYER_TWO }
