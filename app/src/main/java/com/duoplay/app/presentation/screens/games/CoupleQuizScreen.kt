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
import com.duoplay.app.core.util.DateUtils
import com.duoplay.app.core.util.GameBoardSnapshot
import com.duoplay.app.data.content.CardKind
import com.duoplay.app.data.content.CoupleQuizBank
import com.duoplay.app.data.content.TruthDareDeck
import com.duoplay.app.core.util.rangeToApply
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
    val context = LocalContext.current
    // Phase 5: settings-gated haptics — off means no vibration anywhere.
    val haptics = rememberGatedHaptics(viewModel.hapticsEnabled)
    val onlineConfigured by viewModel.onlineConfigured.collectAsState()
    val recordError by viewModel.recordError.collectAsState()
    val nameOne by viewModel.playerOneName.collectAsState()
    val nameTwo by viewModel.playerTwoName.collectAsState()
    val heartsState by heartsViewModel.state.collectAsState()
    val engine = remember { CoupleQuizEngine() }
    var effectiveMode by remember { mutableStateOf(mode) }
    // Board survives rotation and process death (Phase 3 item 1):
    // the full local state (question ids, answers, phase, scores,
    // Truth or Dare card state) encodes to one String that
    // rememberSaveable persists, so the same ten questions come back
    // instead of a fresh shuffle that no longer matches the saved
    // answers. A corrupt snapshot restarts the quiz instead of
    // crashing. In ONLINE mode the fold below rebuilds the shared
    // state from the move list, which stays the source of truth.
    var board by rememberSaveable(
        stateSaver = Saver(
            save = { GameBoardSnapshot.encodeCoupleQuiz(it) },
            restore = {
                GameBoardSnapshot.decodeCoupleQuiz(it) ?: GameBoardSnapshot.CoupleQuizBoard(
                    questionIds = CoupleQuizBank.questions.shuffled().take(10).map { q -> q.id },
                )
            },
        ),
    ) {
        mutableStateOf(
            GameBoardSnapshot.CoupleQuizBoard(
                questionIds = CoupleQuizBank.questions.shuffled().take(10).map { it.id },
            ),
        )
    }
    val questions = board.questionIds.mapNotNull { id ->
        CoupleQuizBank.questions.firstOrNull { it.id == id }
    }

    // Live online play: replay the whole ordered move list from a
    // fresh state on every change (see the engine foldOnlineMoves).
    val onlineMoves by viewModel.onlineMoves.collectAsState()
    val onlineIsMyTurn by viewModel.onlineIsMyTurn.collectAsState()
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

    // Phase 2 input gate: online taps only once the match is READY
    // (id known, initial moves applied, channel subscribed) and it
    // is this device's turn. On one shared phone (online not
    // configured) both players tap here, so the turn half is skipped
    // and only READY gates. Local/bot modes are unaffected.
    val onlineInputEnabled = effectiveMode != GameMode.ONLINE ||
        (onlineConnection == OnlineConnectionState.READY &&
            (!onlineConfigured || onlineIsMyTurn))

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

    // Phase 2 incremental fold: rangeToApply skips no-op changes,
    // but the engine's foldOnlineMoves only folds from a fresh
    // state (it takes no seed state), so a non-empty tail still
    // refolds the whole list here. Making this truly incremental
    // needs an engine fold-from-state overload, which is outside
    // the screen layer; the applied count is tracked so that
    // change is a drop-in when it lands.
    var appliedOnlineCount by remember(onlineMatchId) { mutableIntStateOf(0) }
    LaunchedEffect(onlineMoves) {
        if (effectiveMode == GameMode.ONLINE) {
            if (rangeToApply(appliedOnlineCount, onlineMoves.size) != null) {
                onlineState = engine.foldOnlineMoves(onlineMoves.map { it.moveJson })
                appliedOnlineCount = onlineMoves.size
            }
        }
    }

    // Phase 2 turn publishing: simultaneous answers at each
    // player's own pace, so this device may always act once READY.
    // Keyed on the connection too: setOnlineTurn is ignored until
    // flexible mode is selected, so republishing on READY covers
    // any declaration-order race with the start effect.
    LaunchedEffect(effectiveMode, onlineConnection) {
        if (effectiveMode == GameMode.ONLINE) {
            viewModel.setOnlineTurn(true)
        }
    }


    // Phase 2 start-new: when the match id changes from one match
    // to another (start-new from a resume offer; a rematch goes
    // through reset() instead), clear this screen's per-match
    // online flags so the fresh match can set up again. The first
    // id (null -> id, joining/resuming) must not clear anything.
    var previousOnlineMatchId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(onlineMatchId) {
        val previous = previousOnlineMatchId
        previousOnlineMatchId = onlineMatchId
        if (previous != null && onlineMatchId != null &&
            previous != onlineMatchId && effectiveMode == GameMode.ONLINE
        ) {
            onlineSetupSent = false
        }
    }

    // The host sends the setup envelope (sequence 0) once the match
    // exists. The seed is derived from the server match id, so both
    // devices pick the same questions from it.
    LaunchedEffect(onlineMoves, onlineSlot, onlineConnection, onlineState, onlineMatchId) {
        val matchId = onlineMatchId ?: return@LaunchedEffect
        if (effectiveMode == GameMode.ONLINE && !onlineSetupSent &&
            onlineConnection == OnlineConnectionState.READY &&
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
    val filteredCards = dailyCards.filter { board.cardFilter == null || it.kind == board.cardFilter }
    val currentCard = filteredCards.getOrNull(board.cardIndex)

    val question = questions.getOrNull(board.index)
    val localWinner: PlayerId? = when {
        !board.quizDone -> null
        board.scoreOne > board.scoreTwo -> PlayerId.ONE
        board.scoreTwo > board.scoreOne -> PlayerId.TWO
        else -> null
    }
    val isQuizDone = if (effectiveMode == GameMode.ONLINE) onlineQuizDone else board.quizDone
    val winner: PlayerId? = if (effectiveMode == GameMode.ONLINE) onlineWinner else localWinner
    val displayScoreOne = if (effectiveMode == GameMode.ONLINE) onlineScores.first else board.scoreOne
    val displayScoreTwo = if (effectiveMode == GameMode.ONLINE) onlineScores.second else board.scoreTwo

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
        board = GameBoardSnapshot.CoupleQuizBoard(
            subMode = board.subMode,
            questionIds = CoupleQuizBank.questions.shuffled().take(10).map { it.id },
            cardFilter = board.cardFilter,
            cardIndex = board.cardIndex,
            revealed = board.revealed,
            customDare = board.customDare,
        )
        viewModel.resetRecorded()
    }

    fun answer(optionIndex: Int) {
        haptics.tap()
        if (question == null || board.quizDone) return
        if (board.phase == CoupleQuizPhase.PLAYER_ONE) {
            board = board.copy(
                answersOne = board.answersOne + optionIndex,
                phase = CoupleQuizPhase.PLAYER_TWO,
            )
        } else {
            val newAnswersTwo = board.answersTwo + optionIndex
            board = if (board.index + 1 >= questions.size) {
                board.copy(
                    answersTwo = newAnswersTwo,
                    scoreOne = engine.score(board.answersOne, questions),
                    scoreTwo = engine.score(newAnswersTwo, questions),
                    quizDone = true,
                )
            } else {
                board.copy(
                    answersTwo = newAnswersTwo,
                    index = board.index + 1,
                    phase = CoupleQuizPhase.PLAYER_ONE,
                )
            }
        }
    }

    fun answerOnline(optionIndex: Int) {
        haptics.tap()
        if (effectiveMode != GameMode.ONLINE) return
        if (!onlineInputEnabled) return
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

    val turnText = when (board.subMode) {
        CoupleSubMode.QUIZ -> when {
            effectiveMode == GameMode.ONLINE && onlineState.seed == null ->
                stringResource(R.string.games_couple_quiz_waiting_for_to_start_the_quiz, nameOne)
            effectiveMode == GameMode.ONLINE && onlineQuizDone -> stringResource(R.string.games_quiz_finished)
            effectiveMode == GameMode.ONLINE && onlineMyIndex >= onlineState.questions.size ->
                stringResource(R.string.games_couple_quiz_you_finished_waiting_for_your_partner)
            effectiveMode == GameMode.ONLINE ->
                stringResource(R.string.games_couple_quiz_question_of_answer_about_your_partner, onlineMyIndex + 1, onlineState.questions.size)
            board.quizDone -> stringResource(R.string.games_quiz_finished)
            board.phase == CoupleQuizPhase.PLAYER_ONE -> stringResource(R.string.games_couple_quiz_question_of, nameOne, board.index + 1, questions.size)
            else -> stringResource(R.string.games_couple_quiz_question_of, nameTwo, board.index + 1, questions.size)
        }
        CoupleSubMode.TRUTH_DARE -> stringResource(R.string.games_couple_quiz_truth_or_dare_today_s_cards)
    }

    GameScreenScaffold(
        recordError = recordError,
        onRetryRecord = { viewModel.retryRecordMatch() },
        onDismissRecordError = { viewModel.clearRecordError() },
        title = stringResource(R.string.games_couple_quiz_who_knows_me_best),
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
            board.subMode == CoupleSubMode.TRUTH_DARE -> stringResource(R.string.games_truth_or_dare)
            isQuizDone -> stringResource(R.string.games_quiz_complete)
            effectiveMode == GameMode.ONLINE -> stringResource(
                R.string.games_couple_question_of,
                (onlineMyIndex ?: (onlineState.questions.size - 1)) + 1,
                onlineState.questions.size,
            )
            else -> stringResource(R.string.games_couple_question_of, board.index + 1, questions.size)
        },
        viewModel = viewModel,
        onRetryOnline = { viewModel.setOnlineTurnMode(true); viewModel.startOnlineMatch(onlineRecord()) },
        onRefresh = { resetQuiz() },
        rematchEnabled = isQuizDone,
    ) {
        val colors = DuoPlayThemeTokens.colors
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DuoFilterChip(
                selected = board.subMode == CoupleSubMode.QUIZ,
                onClick = { board = board.copy(subMode = CoupleSubMode.QUIZ) },
                label = stringResource(R.string.games_couple_quiz_couple_quiz),
            )
            DuoFilterChip(
                selected = board.subMode == CoupleSubMode.TRUTH_DARE,
                onClick = { board = board.copy(subMode = CoupleSubMode.TRUTH_DARE) },
                label = stringResource(R.string.games_truth_or_dare),
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        if (board.subMode == CoupleSubMode.QUIZ) {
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
                        text = stringResource(R.string.games_couple_quiz_correct, nameOne, onlineScores.first, onlineState.questions.size),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.playerOneText,
                    )
                    Text(
                        text = stringResource(R.string.games_couple_quiz_correct, nameTwo, onlineScores.second, onlineState.questions.size),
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
                                text = stringResource(R.string.games_couple_quiz_category, onlineQuestion.category),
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
                                    text = stringResource(
                                        R.string.games_couple_quiz_question_you_answered_full,
                                        previous + 1,
                                        previousQuestion.options.getOrNull(myPrevious) ?: "",
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.bodyText,
                                )
                                Text(
                                    text = if (partnerPrevious != null) {
                                        stringResource(
                                            R.string.games_couple_quiz_your_partner_answered_full,
                                            previousQuestion.options.getOrNull(partnerPrevious) ?: "",
                                        )
                                    } else {
                                        stringResource(R.string.games_couple_quiz_waiting_for_your_partner_s_answer, previous + 1)
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.bodyText,
                                )
                            }
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.games_couple_quiz_you_answered_all_questions_waiting_for, onlineState.questions.size),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                    }
                }
            } else if (question != null && !board.quizDone) {
                PaperBoardCard {
                    Text(
                        text = question.question,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.games_couple_quiz_category, question.category),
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
            } else if (board.quizDone) {
                Text(
                    text = stringResource(R.string.games_couple_quiz_correct, nameOne, board.scoreOne, questions.size),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.playerOneText,
                )
                Text(
                    text = stringResource(R.string.games_couple_quiz_correct, nameTwo, board.scoreTwo, questions.size),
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
                    selected = board.cardFilter == null,
                    onClick = { board = board.copy(cardFilter = null, cardIndex = 0, revealed = false) },
                    label = stringResource(R.string.duo_redesign_category_all),
                )
                DuoFilterChip(
                    selected = board.cardFilter == CardKind.TRUTH,
                    onClick = { board = board.copy(cardFilter = CardKind.TRUTH, cardIndex = 0, revealed = false) },
                    label = stringResource(R.string.games_couple_quiz_truth),
                )
                DuoFilterChip(
                    selected = board.cardFilter == CardKind.DARE,
                    onClick = { board = board.copy(cardFilter = CardKind.DARE, cardIndex = 0, revealed = false) },
                    label = stringResource(R.string.games_couple_quiz_dare),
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
                        text = if (board.revealed) currentCard.text else stringResource(R.string.games_couple_quiz_tap_reveal_to_see_today_s),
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
                    text = stringResource(R.string.games_couple_quiz_reveal_card),
                    onClick = { board = board.copy(revealed = true) },
                    enabled = currentCard != null && !board.revealed,
                    modifier = Modifier.weight(1f),
                )
                DuoButton(
                    text = stringResource(R.string.games_couple_quiz_next_card),
                    onClick = {
                        if (filteredCards.isNotEmpty()) {
                            board = board.copy(
                                cardIndex = (board.cardIndex + 1) % filteredCards.size,
                                revealed = false,
                            )
                        }
                    },
                    enabled = filteredCards.isNotEmpty(),
                    primary = false,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.games_couple_quiz_cards_change_daily_cards_for_today, filteredCards.size),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
            Spacer(modifier = Modifier.height(16.dp))
            if (currentCard != null && currentCard.kind == CardKind.DARE && board.revealed) {
                DuoButton(
                    text = stringResource(R.string.games_couple_quiz_send_this_dare_to_your_partner, DareEngine.SEND_COST),
                    onClick = { heartsViewModel.sendDare(currentCard.text, currentCard.id) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
            OutlinedTextField(
                value = board.customDare,
                onValueChange = { board = board.copy(customDare = it) },
                label = { Text(stringResource(R.string.couple_quiz_or_write_a_custom_dare)) },
                colors = tokenTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(8.dp))
            DuoButton(
                text = stringResource(R.string.games_couple_quiz_send_custom_dare_hearts, DareEngine.SEND_COST),
                onClick = {
                    heartsViewModel.sendDare(board.customDare, null)
                    board = board.copy(customDare = "")
                },
                enabled = board.customDare.isNotBlank(),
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
        if (isQuizDone && board.subMode == CoupleSubMode.QUIZ) {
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
                    context.getString(R.string.games_couple_quiz_correct_answers, nameOne, displayScoreOne, displayScoreTwo, nameTwo),
                )
            }
        }
    }
}

private typealias CoupleSubMode = GameBoardSnapshot.CoupleSubMode
private typealias CoupleQuizPhase = GameBoardSnapshot.CoupleQuizPhase
