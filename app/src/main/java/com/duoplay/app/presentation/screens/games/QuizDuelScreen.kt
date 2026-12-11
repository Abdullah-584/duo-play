package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.duoplay.app.data.content.QuizCategory
import com.duoplay.app.domain.engine.QuizAnswer
import com.duoplay.app.domain.engine.QuizDuelEngine
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.presentation.viewmodel.GameViewModel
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
) {
    val onlineConfigured by viewModel.onlineConfigured.collectAsState()
    val engine = remember { QuizDuelEngine() }
    var effectiveMode by remember { mutableStateOf(mode) }
    var category by remember { mutableStateOf(QuizCategory.GENERAL) }
    var questions by remember { mutableStateOf(engine.questionsFor(QuizCategory.GENERAL, 10, System.currentTimeMillis())) }
    var index by remember { mutableStateOf(0) }
    var scoreOne by remember { mutableStateOf(0) }
    var scoreTwo by remember { mutableStateOf(0) }
    var phase by remember { mutableStateOf(QuizPhase.PLAYER_ONE) }
    var selected by remember { mutableStateOf<Int?>(null) }
    var questionStartMs by remember { mutableStateOf(System.currentTimeMillis()) }
    var botAnswering by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(false) }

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
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    var onlineMatchId by remember { mutableStateOf<String?>(null) }
    var onlineSetupSentFor by remember { mutableStateOf<String?>(null) }
    val onlineSetup = remember(onlineMoves) {
        onlineMoves.mapNotNull { engine.setupFromJson(it.moveJson) }.firstOrNull()
    }
    val onlineQuestions = remember(onlineSetup) {
        onlineSetup?.let { engine.questionsForAll(it.count, it.seed) }.orEmpty()
    }
    val onlineCount = onlineSetup?.count ?: 10
    val onlineAnswers = remember(onlineMoves) {
        onlineMoves.mapNotNull { engine.moveFromJson(it.moveJson) }
    }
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
        onlineMatchId = record.id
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
    LaunchedEffect(onlineDisplayQ, onlineActor, effectiveMode) {
        if (effectiveMode == GameMode.ONLINE) {
            questionStartMs = System.currentTimeMillis()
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

    // Declared before the bot effect below, which calls it.
    fun advance() {
        index++
        selected = null
        phase = QuizPhase.PLAYER_ONE
        questionStartMs = System.currentTimeMillis()
    }

    // Bot answers the same question after a pause.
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
        if (effectiveMode == GameMode.ONLINE) {
            val q = onlineDisplayQ ?: return
            if (onlineReplay?.answers?.get(q)?.containsKey(onlineActor) == true) return
            val millis = System.currentTimeMillis() - questionStartMs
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
        questions = engine.questionsFor(category, 10, System.currentTimeMillis())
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

    val turnText = when {
        effectiveMode == GameMode.ONLINE && onlineSetup == null -> "Waiting for the duel to start"
        effectiveMode == GameMode.ONLINE && onlineDuelOver -> "Duel finished"
        effectiveMode == GameMode.ONLINE && onlineDisplayQ == null ->
            "You answered all $onlineCount questions. Waiting for your partner to finish."
        effectiveMode == GameMode.ONLINE -> {
            val q = onlineDisplayQ ?: 0
            "Question ${q + 1} of $onlineCount. Player One answered $onlineAnsweredOne, Player Two answered $onlineAnsweredTwo."
        }
        !started -> "Pick a category, then start the duel"
        duelOver -> "Duel finished"
        phase == QuizPhase.PLAYER_ONE -> "Player One: answer question ${index + 1} of ${questions.size}"
        botAnswering -> "Bot is answering"
        else -> "Player Two: answer question ${index + 1} of ${questions.size}"
    }

    GameScreenScaffold(
        title = "Quiz Duel",
        scoreOne = displayScoreOne,
        scoreTwo = displayScoreTwo,
        turnText = turnText,
        mode = effectiveMode,
        onlineConfigured = onlineConfigured,
        isPartnerTurn = false,
        onPlayLocalInstead = { effectiveMode = GameMode.LOCAL },
        onBack = onExit,
        onRematch = { startGame() },
        onHome = onExit,
    ) {
        if (effectiveMode == GameMode.ONLINE) {
            if (onlineSetup == null) {
                Text(
                    text = "Waiting for the duel to start. The host sends the 10 shared questions when the match opens.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else if (onlineDuelOver) {
                Text(
                    text = "Duel finished. Points: Player One $onlineScoreOne - $onlineScoreTwo Player Two.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                val onlineQuestion = onlineDisplayQ?.let { onlineQuestions.getOrNull(it) }
                if (onlineQuestion != null) {
                    val q = onlineDisplayQ!!
                    val myAnswer = onlineReplay?.answers?.get(q)?.get(onlineActor)
                    val partnerAnswer = onlineReplay?.answers?.get(q)?.get(onlinePartnerSlot)
                    Text(text = onlineQuestion.question, style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Category: ${onlineQuestion.category.name.lowercase()}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        onlineQuestion.options.forEachIndexed { optionIndex, option ->
                            OutlinedButton(
                                onClick = { answer(optionIndex) },
                                enabled = myAnswer == null,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(option)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    if (myAnswer != null) {
                        Text(
                            text = if (myAnswer.choice == onlineQuestion.correctIndex) {
                                "Correct"
                            } else {
                                "Wrong answer. The correct answer was ${onlineQuestion.options[onlineQuestion.correctIndex]}."
                            },
                            color = MaterialTheme.colorScheme.primary,
                        )
                        if (partnerAnswer != null) {
                            Text(
                                text = "Partner chose ${onlineQuestion.options[partnerAnswer.choice]} - " +
                                    if (partnerAnswer.choice == onlineQuestion.correctIndex) "correct" else "wrong",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        } else {
                            Text(
                                text = "Partner has not answered this question yet.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    } else if (partnerAnswer != null) {
                        Text(
                            text = "Partner answered question ${q + 1}. Your answer is still hidden from them until you answer.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Player One answered $onlineAnsweredOne of $onlineCount. " +
                            "Player Two answered $onlineAnsweredTwo of $onlineCount.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    Text(
                        text = "You answered all $onlineCount questions. Waiting for your partner to finish the duel.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        } else if (!started) {
            Text(text = "Category", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuizCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = category == cat,
                        onClick = { category = cat },
                        label = { Text(cat.name.lowercase().replaceFirstChar { it.uppercase() }) },
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = { startGame() }, modifier = Modifier.fillMaxWidth()) {
                Text("Start duel")
            }
        } else if (question != null && !duelOver) {
            Text(text = question.question, style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = "Category: ${question.category.name.lowercase()}", style = MaterialTheme.typography.bodyMedium)
            Spacer(modifier = Modifier.height(16.dp))
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                question.options.forEachIndexed { optionIndex, option ->
                    val isSelected = selected == optionIndex
                    OutlinedButton(
                        onClick = { answer(optionIndex) },
                        enabled = selected == null && !botAnswering &&
                            !(phase == QuizPhase.PLAYER_TWO && effectiveMode == GameMode.BOT),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(option)
                    }
                    if (isSelected) {
                        Text(
                            text = if (optionIndex == question.correctIndex) "Correct" else "Wrong answer",
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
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
                onRematch = { startGame() },
                onHome = onExit,
            )
        }
    }
}

private enum class QuizPhase { PLAYER_ONE, PLAYER_TWO }
