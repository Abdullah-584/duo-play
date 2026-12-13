package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.res.stringResource
import com.duoplay.app.R
import androidx.compose.foundation.layout.Column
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
import com.duoplay.app.core.util.DateUtils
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
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.presentation.viewmodel.GameViewModel
import com.duoplay.app.presentation.components.AnswerButton
import com.duoplay.app.presentation.components.DuoButton
import com.duoplay.app.presentation.components.DuoFilterChip
import com.duoplay.app.presentation.components.PaperBoardCard
import com.duoplay.app.presentation.components.rememberGatedHaptics
import com.duoplay.app.presentation.components.tokenTextFieldColors
import com.duoplay.app.presentation.viewmodel.HeartsViewModel
import com.duoplay.app.presentation.viewmodel.OnlineConnectionState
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
    val onlineConfigured by viewModel.onlineConfigured.collectAsState()
    val recordError by viewModel.recordError.collectAsState()
    val nameOne by viewModel.playerOneName.collectAsState()
    val nameTwo by viewModel.playerTwoName.collectAsState()
    val heartsState by heartsViewModel.state.collectAsState()
    val engine = remember { CoupleQuizEngine() }
    var effectiveMode by remember { mutableStateOf(mode) }
    var subMode by remember { mutableStateOf(CoupleSubMode.QUIZ) }
    var questions by remember { mutableStateOf(CoupleQuizBank.questions.shuffled().take(10)) }
    var index by rememberSaveable { mutableStateOf(0) }
    var answersOne by rememberSaveable { mutableStateOf<List<Int>>(emptyList()) }
    var answersTwo by rememberSaveable { mutableStateOf<List<Int>>(emptyList()) }
    var phase by remember { mutableStateOf(CoupleQuizPhase.PLAYER_ONE) }
    var scoreOne by rememberSaveable { mutableStateOf(0) }
    var scoreTwo by rememberSaveable { mutableStateOf(0) }
    var quizDone by rememberSaveable { mutableStateOf(false) }
    var cardFilter by remember { mutableStateOf<CardKind?>(null) }
    var cardIndex by rememberSaveable { mutableStateOf(0) }
    var revealed by rememberSaveable { mutableStateOf(false) }
    var customDare by rememberSaveable { mutableStateOf("") }

    // Live online play: replay the whole ordered move list from a
    // fresh state on every change (see the engine foldOnlineMoves).
    val onlineMoves by viewModel.onlineMoves.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    val onlineConnection by viewModel.onlineConnection.collectAsState()
    // Phase 6: whether the result screen asked for a rematch
    // (see GameViewModel.rematchRequested). Read at composition
    // time, so the record effect, the restart effect and the
    // result navigation below all agree about a rematch return.
    val rematchRequested by viewModel.rematchRequested.collectAsState()
    // The SERVER match id (same on both phones), from the ViewModel —
    // never a client-generated id. The host derives the setup seed
    // from it, so both devices pick the same questions from it.
    val onlineMatchId by viewModel.onlineMatchId.collectAsState()
    var onlineState by remember { mutableStateOf(engine.foldOnlineMoves(emptyList())) }
    var onlineSetupSent by rememberSaveable { mutableStateOf(false) }

    // The record is only a template (pair + game): its id is ignored
    // — the server returns the real match id (see GameViewModel).
    fun onlineRecord(): MatchRecord = MatchRecord(
        id = UUID.randomUUID().toString(),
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
    // exists. The seed is derived from the server match id, so both
    // devices pick the same questions from it.
    LaunchedEffect(onlineMoves, onlineSlot, onlineConnection, onlineState, onlineMatchId) {
        val matchId = onlineMatchId ?: return@LaunchedEffect
        if (effectiveMode == GameMode.ONLINE && !onlineSetupSent &&
            onlineConnection != OnlineConnectionState.OFFLINE &&
            onlineSlot == PlayerId.ONE && onlineState.seed == null
        ) {
            val seed = OnlineSetup.seedForMatch(matchId)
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
        // Daily content uses the UTC date (Phase 4 date rule), so both
        // partners see the same deck on the same UTC day.
        val today = DateUtils.todayString()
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
        haptics.tap()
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
        haptics.tap()
        if (effectiveMode != GameMode.ONLINE) return
        if (onlineQuizDone) return
        if (onlineMyIndex >= onlineState.questions.size) return
        viewModel.sendOnlineMove(
            engine.answerJson(onlineMyIndex, optionIndex, onlineSlot),
            viewModel.nextOnlineSequence(),
            onlineSlot,
        )
    }

    // Phase 6: returning from the full-screen result via Rematch
    // restarts the game (the old EndGameDialog's Rematch did this
    // inline). This runs before the scaffold content below, so the
    // finished board is reset before the result navigation could
    // re-fire on return.
    LaunchedEffect(rematchRequested) {
        if (rematchRequested) {
            viewModel.clearRematchRequest()
            resetQuiz()
        }
    }

    val turnText = when (subMode) {
        CoupleSubMode.QUIZ -> when {
            effectiveMode == GameMode.ONLINE && onlineState.seed == null ->
                "Waiting for $nameOne to start the quiz"
            effectiveMode == GameMode.ONLINE && onlineQuizDone -> "Quiz finished"
            effectiveMode == GameMode.ONLINE && onlineMyIndex >= onlineState.questions.size ->
                "You finished - waiting for your partner to finish"
            effectiveMode == GameMode.ONLINE ->
                "Question ${onlineMyIndex + 1} of ${onlineState.questions.size} - answer about your partner"
            quizDone -> "Quiz finished"
            phase == CoupleQuizPhase.PLAYER_ONE -> "$nameOne: question ${index + 1} of ${questions.size}"
            else -> "$nameTwo: question ${index + 1} of ${questions.size}"
        }
        CoupleSubMode.TRUTH_DARE -> "Truth or Dare - today's cards"
    }

    GameScreenScaffold(
        recordError = recordError,
        onRetryRecord = { viewModel.retryRecordMatch() },
        onDismissRecordError = { viewModel.clearRecordError() },
        title = "Who Knows Me Best",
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
        onRematch = { resetQuiz() },
        onHome = onExit,
        subtitle = when {
            subMode == CoupleSubMode.TRUTH_DARE -> stringResource(R.string.games_truth_or_dare)
            isQuizDone -> stringResource(R.string.games_quiz_complete)
            effectiveMode == GameMode.ONLINE -> stringResource(
                R.string.games_couple_question_of,
                (onlineMyIndex ?: (onlineState.questions.size - 1)) + 1,
                onlineState.questions.size,
            )
            else -> stringResource(R.string.games_couple_question_of, index + 1, questions.size)
        },
        onlineConnection = onlineConnection,
        onRefresh = { resetQuiz() },
        rematchEnabled = isQuizDone,
    ) {
        val colors = DuoPlayThemeTokens.colors
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DuoFilterChip(
                selected = subMode == CoupleSubMode.QUIZ,
                onClick = { subMode = CoupleSubMode.QUIZ },
                label = "Couple quiz",
            )
            DuoFilterChip(
                selected = subMode == CoupleSubMode.TRUTH_DARE,
                onClick = { subMode = CoupleSubMode.TRUTH_DARE },
                label = "Truth or Dare",
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        if (subMode == CoupleSubMode.QUIZ) {
            if (effectiveMode == GameMode.ONLINE) {
                Text(stringResource(R.string.couple_quiz_online_the_quiz_is_synced_with_your_part),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
                Spacer(modifier = Modifier.height(16.dp))
                if (onlineState.seed == null) {
                    Text(stringResource(R.string.couple_quiz_waiting_for_the_host_to_send_the_questio),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                } else if (onlineQuizDone) {
                    Text(
                        text = "$nameOne: ${onlineScores.first} / ${onlineState.questions.size} correct",
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.playerOneText,
                    )
                    Text(
                        text = "$nameTwo: ${onlineScores.second} / ${onlineState.questions.size} correct",
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.playerTwoText,
                    )
                } else {
                    val onlineQuestion = onlineState.questions.getOrNull(onlineMyIndex)
                    if (onlineQuestion != null) {
                        PaperBoardCard {
                            Text(
                                text = onlineQuestion.question,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.ink,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Category: ${onlineQuestion.category}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.bodyText,
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Column(
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                onlineQuestion.options.forEachIndexed { optionIndex, option ->
                                    AnswerButton(
                                        text = option,
                                        onClick = { answerOnline(optionIndex) },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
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
                                    color = colors.bodyText,
                                )
                                Text(
                                    text = if (partnerPrevious != null) {
                                        "Your partner answered " +
                                            "\"${previousQuestion.options.getOrNull(partnerPrevious) ?: ""}\"."
                                    } else {
                                        "Waiting for your partner's answer to question ${previous + 1}."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.bodyText,
                                )
                            }
                        }
                    } else {
                        Text(
                            text = "You answered all ${onlineState.questions.size} questions. Waiting for your partner to finish.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                    }
                }
            } else if (question != null && !quizDone) {
                PaperBoardCard {
                    Text(
                        text = question.question,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Category: ${question.category}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        question.options.forEachIndexed { optionIndex, option ->
                            AnswerButton(
                                text = option,
                                onClick = { answer(optionIndex) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            } else if (quizDone) {
                Text(
                    text = "$nameOne: $scoreOne / ${questions.size} correct",
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.playerOneText,
                )
                Text(
                    text = "$nameTwo: $scoreTwo / ${questions.size} correct",
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.playerTwoText,
                )
            }
        } else {
            if (effectiveMode == GameMode.ONLINE) {
                Text(stringResource(R.string.couple_quiz_online_truth_or_dare_cards_are_local_to),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DuoFilterChip(
                    selected = cardFilter == null,
                    onClick = { cardFilter = null; cardIndex = 0; revealed = false },
                    label = "All",
                )
                DuoFilterChip(
                    selected = cardFilter == CardKind.TRUTH,
                    onClick = { cardFilter = CardKind.TRUTH; cardIndex = 0; revealed = false },
                    label = "Truth",
                )
                DuoFilterChip(
                    selected = cardFilter == CardKind.DARE,
                    onClick = { cardFilter = CardKind.DARE; cardIndex = 0; revealed = false },
                    label = "Dare",
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            // The card sits on a paper card: Truth is teal, Dare is
            // coral — the kind is a word and a colour, never colour alone.
            PaperBoardCard(modifier = Modifier.fillMaxWidth()) {
                if (currentCard != null) {
                    val isDare = currentCard.kind == CardKind.DARE
                    Text(
                        text = currentCard.kind.name.lowercase().replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isDare) colors.playerOneText else colors.playerTwoText,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = if (revealed) currentCard.text else "Tap reveal to see today's card.",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                } else {
                    Text(stringResource(R.string.couple_quiz_no_cards_for_this_filter_today),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DuoButton(
                    text = "Reveal card",
                    onClick = { revealed = true },
                    enabled = currentCard != null && !revealed,
                    modifier = Modifier.weight(1f),
                )
                DuoButton(
                    text = "Next card",
                    onClick = {
                        if (filteredCards.isNotEmpty()) {
                            cardIndex = (cardIndex + 1) % filteredCards.size
                            revealed = false
                        }
                    },
                    enabled = filteredCards.isNotEmpty(),
                    primary = false,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Cards change daily. ${filteredCards.size} cards for today.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
            Spacer(modifier = Modifier.height(16.dp))
            if (currentCard != null && currentCard.kind == CardKind.DARE && revealed) {
                DuoButton(
                    text = "Send this dare to your partner (${DareEngine.SEND_COST} hearts)",
                    onClick = { heartsViewModel.sendDare(currentCard.text, currentCard.id) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
            OutlinedTextField(
                value = customDare,
                onValueChange = { customDare = it },
                label = { Text(stringResource(R.string.couple_quiz_or_write_a_custom_dare)) },
                colors = tokenTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(8.dp))
            DuoButton(
                text = "Send custom dare (${DareEngine.SEND_COST} hearts)",
                onClick = {
                    heartsViewModel.sendDare(customDare, null)
                    customDare = ""
                },
                enabled = customDare.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            )
            heartsState.message?.let { message ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.playerOneText,
                )
            }
        }
        if (isQuizDone && subMode == CoupleSubMode.QUIZ) {
            // Phase 6: the game ends on the full-screen result, not a
            // dialog. Fires once per finished game (LaunchedEffect
            // keyed on Unit inside the game-over branch).
            LaunchedEffect(Unit) {
                // A rematch return restores the finished board:
                // the result is already shown, so do not navigate again.
                if (rematchRequested) return@LaunchedEffect
                onGameOver(
                    winner,
                    displayScoreOne,
                    displayScoreTwo,
                    "Correct answers: $nameOne $displayScoreOne - $displayScoreTwo $nameTwo.",
                )
            }
        }
    }
}

private enum class CoupleSubMode { QUIZ, TRUTH_DARE }
private enum class CoupleQuizPhase { PLAYER_ONE, PLAYER_TWO }
