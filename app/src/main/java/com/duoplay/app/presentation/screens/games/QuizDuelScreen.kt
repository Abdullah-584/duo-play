package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.res.stringResource
import com.duoplay.app.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.data.content.QuizCategory
import com.duoplay.app.core.util.rangeToApply
import com.duoplay.app.domain.engine.QuizAnswer
import com.duoplay.app.domain.engine.QuizDuelEngine
import com.duoplay.app.domain.engine.QuizSetup
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.presentation.viewmodel.GameViewModel
import com.duoplay.app.presentation.components.AnswerButton
import com.duoplay.app.presentation.components.AnswerState
import com.duoplay.app.presentation.components.DuoButton
import com.duoplay.app.presentation.components.DuoFilterChip
import com.duoplay.app.presentation.components.PaperBoardCard
import com.duoplay.app.presentation.components.PlayerSide
import com.duoplay.app.presentation.components.rememberGatedHaptics
import com.duoplay.app.presentation.viewmodel.OnlineConnectionState
import kotlinx.coroutines.delay
import java.util.UUID

/**
 * Quiz Duel: both players answer the same 10 questions. Faster correct
 * answers score more points via engine.pointsFor. Local play passes
 * the phone back and forth; the bot answers with a timed random result.
 */
@Composable
fun QuizDuelScreen(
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
    val engine = remember { QuizDuelEngine() }
    var effectiveMode by remember { mutableStateOf(mode) }
    var category by remember { mutableStateOf(QuizCategory.GENERAL) }
    // The question set is deterministic for a seed, so the seed (not
    // the questions) is what survives rotation and process death
    // (Phase 4 item 9): on restore the same ten questions come back.
    var questionSeed by rememberSaveable { mutableStateOf(System.currentTimeMillis()) }
    var questions by remember { mutableStateOf(engine.questionsFor(QuizCategory.GENERAL, 10, questionSeed)) }
    var index by rememberSaveable { mutableStateOf(0) }
    var scoreOne by rememberSaveable { mutableStateOf(0) }
    var scoreTwo by rememberSaveable { mutableStateOf(0) }
    var phase by rememberSaveable { mutableStateOf(QuizPhase.PLAYER_ONE) }
    var selected by rememberSaveable { mutableStateOf<Int?>(null) }
    var questionStartMs by rememberSaveable { mutableStateOf(System.currentTimeMillis()) }
    var botAnswering by rememberSaveable { mutableStateOf(false) }
    var started by rememberSaveable { mutableStateOf(false) }

    val question = questions.getOrNull(index)
    val duelOver = index >= questions.size
    val winner = if (duelOver) engine.duelWinner(scoreOne, scoreTwo) else null

    // Live online play: simultaneous answers to the same 10 questions.
    // The host (player ONE) sends a setup envelope as the first move
    // and both devices build the identical question list from its
    // seed. The shared scores are rebuilt from scratch on every
    // onlineMoves change by replaying the whole ordered move list
    // through engine.replayAnswers — never folded onto current state,
    // so a re-delivered answer can never score twice. A partner's
    // choice stays hidden until this player has answered that
    // question; only the fact they answered is shown before that.
    val onlineMoves by viewModel.onlineMoves.collectAsState()
    val onlineIsMyTurn by viewModel.onlineIsMyTurn.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    // The SERVER match id (same on both phones), from the ViewModel —
    // never a client-generated id. The host derives the setup seed
    // from it, so both devices build the identical question list.
    val onlineMatchId by viewModel.onlineMatchId.collectAsState()
    var onlineSetupSentFor by rememberSaveable { mutableStateOf<String?>(null) }
    // Phase 2 incremental fold: only the new tail of the move list
    // is parsed and appended; a range starting at 0 (first fold,
    // rejoin, list reset) starts the parsed lists again. The
    // engine replay below still runs over the parsed lists on each
    // change — that part is engine-owned.
    var onlineSetup by remember(onlineMatchId) { mutableStateOf<QuizSetup?>(null) }
    var onlineAnswers by remember(onlineMatchId) { mutableStateOf<List<QuizAnswer>>(emptyList()) }
    var appliedOnlineCount by remember(onlineMatchId) { mutableIntStateOf(0) }
    LaunchedEffect(onlineMoves) {
        if (effectiveMode == GameMode.ONLINE) {
            val range = rangeToApply(appliedOnlineCount, onlineMoves.size)
            if (range != null) {
                var setup = if (range.first == 0) null else onlineSetup
                var answers = if (range.first == 0) emptyList() else onlineAnswers
                for (i in range) {
                    if (setup == null) setup = engine.setupFromJson(onlineMoves[i].moveJson)
                    engine.moveFromJson(onlineMoves[i].moveJson)?.let { answers = answers + it }
                }
                onlineSetup = setup
                onlineAnswers = answers
                appliedOnlineCount = onlineMoves.size
            }
        }
    }

    // Phase 2 turn publishing: simultaneous answers, so this
    // device may always act once READY.
    // Keyed on the connection too: setOnlineTurn is ignored until
    // flexible mode is selected, so republishing on READY covers
    // any declaration-order race with the start effect.
    LaunchedEffect(effectiveMode, onlineConnection) {
        if (effectiveMode == GameMode.ONLINE) {
            viewModel.setOnlineTurn(true)
        }
    }
    val onlineQuestions = remember(onlineSetup) {
        onlineSetup?.let { engine.questionsForAll(it.count, it.seed) }.orEmpty()
    }
    val onlineCount = onlineSetup?.count ?: 10
    val onlineReplay = remember(onlineQuestions, onlineAnswers) {
        if (onlineQuestions.isEmpty()) null else engine.replayAnswers(onlineQuestions, onlineAnswers)
    }
    val onlineScoreOne = onlineReplay?.scoreOne ?: 0
    val onlineScoreTwo = onlineReplay?.scoreTwo ?: 0
    val onlineDuelOver = onlineReplay?.duelOver == true
    val onlineWinner = if (onlineDuelOver) {
        engine.duelWinner(onlineScoreOne, onlineScoreTwo)
    } else {
        null
    }
    // The question this device answers next: the first one this
    // player has not answered yet (Supabase mode), or the first one
    // not yet answered by both players on one shared phone.
    val onlineDisplayQ: Int? = if (onlineQuestions.isEmpty()) {
        null
    } else if (onlineConfigured) {
        (0 until onlineCount).firstOrNull { q ->
            onlineReplay?.answers?.get(q)?.containsKey(onlineSlot) != true
        }
    } else {
        (0 until onlineCount).firstOrNull { q ->
            (onlineReplay?.answers?.get(q)?.size ?: 0) < 2
        }
    }
    // Who answers next on this device: this device's slot in Supabase
    // mode; on one shared phone, Player One answers first, then
    // Player Two answers the same question.
    val onlineActor: PlayerId = if (onlineConfigured) {
        onlineSlot
    } else {
        val q = onlineDisplayQ
        if (q == null) PlayerId.ONE
        else if (onlineReplay?.answers?.get(q)?.containsKey(PlayerId.ONE) != true) PlayerId.ONE
        else PlayerId.TWO
    }
    val onlinePartnerSlot: PlayerId = if (onlineConfigured) onlineSlot.other() else onlineActor.other()
    val onlineAnsweredOne = (0 until onlineCount).count { q ->
        onlineReplay?.answers?.get(q)?.containsKey(PlayerId.ONE) == true
    }
    val onlineAnsweredTwo = (0 until onlineCount).count { q ->
        onlineReplay?.answers?.get(q)?.containsKey(PlayerId.TWO) == true
    }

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
        gameType = GameType.QUIZ_DUEL,
        winnerId = null,
        scoreOne = 0,
        scoreTwo = 0,
        playedAtEpochMs = System.currentTimeMillis(),
        mode = GameMode.ONLINE,
    )

    fun startOnlineMatch() {
        val record = onlineRecord()
        onlineSetupSentFor = null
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
    LaunchedEffect(onlineMatchId, onlineMoves, onlineSetup, onlineConnection) {
        if (effectiveMode != GameMode.ONLINE) return@LaunchedEffect
        // Phase 2: the setup is an online move — send it only once
        // READY instead of firing into a match that may not exist
        // yet and relying on the retry loop below.
        if (onlineConnection != OnlineConnectionState.READY) return@LaunchedEffect
        if (onlineSlot != PlayerId.ONE) return@LaunchedEffect
        val matchId = onlineMatchId ?: return@LaunchedEffect
        if (onlineSetupSentFor == matchId) return@LaunchedEffect
        if (onlineSetup != null) {
            onlineSetupSentFor = matchId
            return@LaunchedEffect
        }
        repeat(10) {
            viewModel.sendOnlineMove(
                engine.setupJsonForMatch(matchId, 10),
                viewModel.nextOnlineSequence(),
                PlayerId.ONE,
            )
            delay(300)
            if (onlineSetupSentFor == matchId) return@LaunchedEffect
        }
    }

    // The answer timer restarts whenever the question or the answering
    // player changes, so each player is timed on their own answer.
    // Phase 2 server clock: the online start stamp and the answer
    // millis both read viewModel.serverNowMs(), so device-clock
    // skew does not count as answer time. There is no shared start
    // to anchor to — each player is timed from when the question
    // reaches their own device, which is the game's design — so
    // the remaining limit is display latency, not clock error.
    // Kept separate from the local questionStartMs so switching
    // modes never mixes the two clocks.
    var onlineQuestionStartMs by remember { mutableStateOf(0L) }
    LaunchedEffect(onlineDisplayQ, onlineActor, effectiveMode) {
        if (effectiveMode == GameMode.ONLINE) {
            onlineQuestionStartMs = viewModel.serverNowMs()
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

    // Bot answers the same question after a pause.
    fun advance() {
        index++
        selected = null
        phase = QuizPhase.PLAYER_ONE
        questionStartMs = System.currentTimeMillis()
    }

    LaunchedEffect(phase, index) {
        if (effectiveMode == GameMode.BOT && phase == QuizPhase.PLAYER_TWO && question != null && started) {
            botAnswering = true
            delay(1200)
            val botCorrect = kotlin.random.Random.nextFloat() < 0.55f
            val botMillis = (1500 + kotlin.random.Random.nextLong(4000))
            if (botCorrect) {
                scoreTwo += engine.pointsFor(true, botMillis)
            }
            botAnswering = false
            advance()
        }
    }

    fun answer(optionIndex: Int) {
        haptics.tap()
        if (effectiveMode == GameMode.ONLINE) {
            if (!onlineInputEnabled) return
            val q = onlineDisplayQ ?: return
            if (onlineReplay?.answers?.get(q)?.containsKey(onlineActor) == true) return
            val millis = viewModel.serverNowMs() - onlineQuestionStartMs
            viewModel.sendOnlineMove(
                engine.moveToJson(QuizAnswer(onlineActor, q, optionIndex, millis)),
                viewModel.nextOnlineSequence(),
                onlineActor,
            )
            return
        }
        if (question == null || selected != null || duelOver) return
        // In bot mode only Player One answers; the bot answers on its own turn.
        if (effectiveMode == GameMode.BOT && phase == QuizPhase.PLAYER_TWO) return
        selected = optionIndex
        val millis = System.currentTimeMillis() - questionStartMs
        val correct = optionIndex == question.correctIndex
        if (phase == QuizPhase.PLAYER_ONE) {
            if (correct) scoreOne += engine.pointsFor(true, millis)
            if (effectiveMode == GameMode.BOT) {
                phase = QuizPhase.PLAYER_TWO
                selected = null
            } else {
                phase = QuizPhase.PLAYER_TWO
                selected = null
                questionStartMs = System.currentTimeMillis()
            }
        } else {
            if (correct) scoreTwo += engine.pointsFor(true, millis)
            advance()
        }
    }

    fun startGame() {
        if (effectiveMode == GameMode.ONLINE) {
            viewModel.resetRecorded()
            startOnlineMatch()
            return
        }
        questionSeed = System.currentTimeMillis()
        questions = engine.questionsFor(category, 10, questionSeed)
        index = 0
        scoreOne = 0
        scoreTwo = 0
        phase = QuizPhase.PLAYER_ONE
        selected = null
        questionStartMs = System.currentTimeMillis()
        started = true
        viewModel.resetRecorded()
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
            startGame()
        }
    }

    val turnText = when {
        effectiveMode == GameMode.ONLINE && onlineSetup == null -> stringResource(R.string.games_waiting_duel_start)
        effectiveMode == GameMode.ONLINE && onlineDuelOver -> stringResource(R.string.games_duel_finished)
        effectiveMode == GameMode.ONLINE && onlineDisplayQ == null ->
            stringResource(R.string.games_couple_quiz_you_answered_all_questions_waiting_for, onlineCount)
        effectiveMode == GameMode.ONLINE -> {
            val q = onlineDisplayQ ?: 0
            stringResource(R.string.games_quiz_duel_question_of_answered_answered, q + 1, onlineCount, nameOne, onlineAnsweredOne, nameTwo, onlineAnsweredTwo)
        }
        !started -> stringResource(R.string.games_quiz_duel_pick_a_category_then_start_the)
        duelOver -> stringResource(R.string.games_duel_finished)
        phase == QuizPhase.PLAYER_ONE -> stringResource(R.string.games_quiz_duel_answer_question_of, nameOne, index + 1, questions.size)
        botAnswering -> stringResource(R.string.games_quiz_duel_bot_is_answering)
        else -> stringResource(R.string.games_quiz_duel_answer_question_of, nameTwo, index + 1, questions.size)
    }

    GameScreenScaffold(
        recordError = recordError,
        onRetryRecord = { viewModel.retryRecordMatch() },
        onDismissRecordError = { viewModel.clearRecordError() },
        title = stringResource(R.string.games_quiz_duel_quiz_duel),
        scoreOne = displayScoreOne,
        scoreTwo = displayScoreTwo,
        turnText = turnText,
        // Local play passes the phone between the players, so the
        // TurnPill names whose answer is awaited. Online answers are
        // simultaneous, so there is no current player.
        turnPlayer = if (displayDuelOver || effectiveMode == GameMode.ONLINE || !started) {
            null
        } else if (phase == QuizPhase.PLAYER_ONE) {
            PlayerSide.ONE
        } else {
            PlayerSide.TWO
        },
        turnPlayerName = if (phase == QuizPhase.PLAYER_ONE) {
            nameOne
        } else if (effectiveMode == GameMode.BOT) {
            stringResource(R.string.bot)
        } else {
            nameTwo
        },
        mode = effectiveMode,
        onlineConfigured = onlineConfigured,
        isPartnerTurn = false,
        playerOneName = nameOne,
        playerTwoName = nameTwo,
        onlineError = onlineConnection == OnlineConnectionState.ERROR,
        onPlayLocalInstead = { effectiveMode = GameMode.LOCAL },
        onBack = onExit,
        onRematch = { startGame() },
        onHome = onExit,
        subtitle = when {
            displayDuelOver -> stringResource(R.string.games_duel_complete)
            effectiveMode == GameMode.ONLINE -> stringResource(
                R.string.games_quiz_question_of,
                (onlineDisplayQ ?: (onlineCount - 1)) + 1,
                onlineCount,
            )
            else -> stringResource(R.string.games_quiz_question_of, index + 1, questions.size)
        },
        viewModel = viewModel,
        onRetryOnline = { startOnlineMatch() },
        onRefresh = { startGame() },
        rematchEnabled = displayDuelOver,
    ) {
        val colors = DuoPlayThemeTokens.colors
        if (effectiveMode == GameMode.ONLINE) {
            if (onlineSetup == null) {
                Text(stringResource(R.string.quiz_duel_waiting_for_the_duel_to_start_the_host_s),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            } else if (onlineDuelOver) {
                Text(
                    text = stringResource(R.string.games_duel_finished_points_line, nameOne, onlineScoreOne, onlineScoreTwo, nameTwo),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            } else {
                val onlineQuestion = onlineDisplayQ?.let { onlineQuestions.getOrNull(it) }
                if (onlineQuestion != null) {
                    val q = onlineDisplayQ!!
                    val myAnswer = onlineReplay?.answers?.get(q)?.get(onlineActor)
                    val partnerAnswer = onlineReplay?.answers?.get(q)?.get(onlinePartnerSlot)
                    // The question sits on a paper card; the chosen
                    // answer is tinted correct (teal) or wrong (coral)
                    // with the words to match, never colour alone.
                    PaperBoardCard {
                        Text(
                            text = onlineQuestion.question,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.ink,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.games_couple_quiz_category, onlineQuestion.category.name.lowercase()),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Column(
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            onlineQuestion.options.forEachIndexed { optionIndex, option ->
                                val answerState = when {
                                    myAnswer?.choice == optionIndex &&
                                        optionIndex == onlineQuestion.correctIndex -> AnswerState.Correct
                                    myAnswer?.choice == optionIndex -> AnswerState.Wrong
                                    else -> AnswerState.Default
                                }
                                AnswerButton(
                                    text = option,
                                    onClick = { answer(optionIndex) },
                                    enabled = myAnswer == null,
                                    state = answerState,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    if (myAnswer != null) {
                        val correct = myAnswer.choice == onlineQuestion.correctIndex
                        Text(
                            text = if (correct) {
                                stringResource(R.string.games_quiz_duel_correct)
                            } else {
                                stringResource(R.string.games_quiz_duel_wrong_answer_the_correct_answer_was, onlineQuestion.options[onlineQuestion.correctIndex])
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = if (correct) colors.playerTwoText else colors.playerOneText,
                        )
                        if (partnerAnswer != null) {
                            Text(
                                text = if (partnerAnswer.choice == onlineQuestion.correctIndex) {
                                    stringResource(
                                        R.string.games_quiz_duel_partner_chose_correct,
                                        onlineQuestion.options[partnerAnswer.choice],
                                    )
                                } else {
                                    stringResource(
                                        R.string.games_quiz_duel_partner_chose_wrong,
                                        onlineQuestion.options[partnerAnswer.choice],
                                    )
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.bodyText,
                            )
                        } else {
                            Text(stringResource(R.string.quiz_duel_partner_has_not_answered_this_question_y),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.bodyText,
                            )
                        }
                    } else if (partnerAnswer != null) {
                        Text(
                            text = stringResource(R.string.games_quiz_duel_partner_answered_question_your_answer_is, q + 1),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(
                            R.string.games_quiz_duel_answered_both,
                            nameOne, onlineAnsweredOne, onlineCount,
                            nameTwo, onlineAnsweredTwo, onlineCount,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                } else {
                    Text(
                        text = stringResource(R.string.games_quiz_duel_you_answered_all_questions_waiting_for, onlineCount),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                }
            }
        } else if (!started) {
            Text(stringResource(R.string.quiz_duel_category), style = MaterialTheme.typography.titleMedium, color = colors.ink)
            Spacer(modifier = Modifier.height(8.dp))
            // Five categories do not fit a 360 dp row, so the row
            // scrolls horizontally instead of clipping the last chip.
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                QuizCategory.entries.forEach { cat ->
                    DuoFilterChip(
                        selected = category == cat,
                        onClick = { category = cat },
                        label = cat.name.lowercase().replaceFirstChar { it.uppercase() },
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            DuoButton(text = stringResource(R.string.games_quiz_duel_start_duel), onClick = { startGame() }, modifier = Modifier.fillMaxWidth())
        } else if (question != null && !duelOver) {
            PaperBoardCard {
                Text(text = question.question, style = MaterialTheme.typography.titleMedium, color = colors.ink)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.games_couple_quiz_category, question.category.name.lowercase()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
                Spacer(modifier = Modifier.height(16.dp))
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    question.options.forEachIndexed { optionIndex, option ->
                        val isSelected = selected == optionIndex
                        val answerState = when {
                            isSelected && optionIndex == question.correctIndex -> AnswerState.Correct
                            isSelected -> AnswerState.Wrong
                            else -> AnswerState.Default
                        }
                        AnswerButton(
                            text = option,
                            onClick = { answer(optionIndex) },
                            enabled = selected == null && !botAnswering &&
                                !(phase == QuizPhase.PLAYER_TWO && effectiveMode == GameMode.BOT),
                            state = answerState,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (isSelected) {
                            val correct = optionIndex == question.correctIndex
                            Text(
                                text = if (correct) stringResource(R.string.games_quiz_duel_correct) else stringResource(R.string.games_quiz_duel_wrong_answer),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (correct) colors.playerTwoText else colors.playerOneText,
                            )
                        }
                    }
                }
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
                    context.getString(R.string.games_points_line, nameOne, displayScoreOne, displayScoreTwo, nameTwo),
                )
            }
        }
    }
}

private enum class QuizPhase { PLAYER_ONE, PLAYER_TWO }
