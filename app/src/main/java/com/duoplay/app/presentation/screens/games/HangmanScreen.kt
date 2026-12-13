package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.res.stringResource
import com.duoplay.app.R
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
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.core.util.GameBoardSnapshot
import com.duoplay.app.core.util.rangeToApply
import com.duoplay.app.domain.engine.HangmanEngine
import com.duoplay.app.domain.engine.HangmanGuess
import com.duoplay.app.domain.engine.HangmanSetup
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.presentation.viewmodel.GameViewModel
import com.duoplay.app.presentation.components.DuoButton
import com.duoplay.app.presentation.components.LetterKeyButton
import com.duoplay.app.presentation.components.LetterKeyState
import com.duoplay.app.presentation.components.PaperBoardCard
import com.duoplay.app.presentation.components.PlayerSide
import com.duoplay.app.presentation.components.rememberGatedHaptics
import com.duoplay.app.presentation.viewmodel.OnlineConnectionState
import java.util.UUID

/**
 * Hangman Duel, 5 rounds. Players take turns guessing letters. The player
 * who reveals the final letter wins the round; if the gallows fills up
 * (6 wrong guesses) the other player wins the round.
 */
@Composable
fun HangmanScreen(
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
    val engine = remember { HangmanEngine() }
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
    // Board survives rotation and process death (Phase 4 item 9):
    // the board encodes to one String that rememberSaveable persists.
    // A corrupt snapshot restarts the game instead of crashing.
    var state by rememberSaveable(
        stateSaver = Saver(
            save = { GameBoardSnapshot.encodeHangman(it) },
            restore = { GameBoardSnapshot.decodeHangman(it) ?: engine.newGame(random = kotlin.random.Random.Default) },
        ),
    ) { mutableStateOf(engine.newGame(random = kotlin.random.Random.Default)) }
    var round by rememberSaveable { mutableStateOf(1) }
    var scoreOne by rememberSaveable { mutableStateOf(0) }
    var scoreTwo by rememberSaveable { mutableStateOf(0) }
    var roundOver by rememberSaveable { mutableStateOf(false) }
    var roundWinner by remember { mutableStateOf<PlayerId?>(null) }
    var message by rememberSaveable { mutableStateOf("") }

    val duelOver = round > 5
    val winner: PlayerId? = when {
        !duelOver -> null
        scoreOne > scoreTwo -> PlayerId.ONE
        scoreTwo > scoreOne -> PlayerId.TWO
        else -> null
    }
    val guesser = if (round % 2 == 1) PlayerId.ONE else PlayerId.TWO

    // Live online play: 5 rounds, roles swap per round — the setter
    // for round r is player ONE when r is even, player TWO when r is
    // odd. The setter sends a setup as the first move of the round,
    // `{"type":"setup","round":0,"word":"apple"}`, and the guesser
    // sends one guess per letter,
    // `{"type":"guess","player":"TWO","round":0,"letter":"a"}`. The
    // guesser's screen never displays the word, only the masked word.
    // The shared scores are rebuilt from scratch on every onlineMoves
    // change by replaying the whole ordered move list through
    // engine.replayDuel — never folded onto current state, so a
    // re-delivered guess can never count twice. A round ends on a
    // solve (guesser scores) or a full gallows (setter scores).
    val onlineMoves by viewModel.onlineMoves.collectAsState()
    val onlineIsMyTurn by viewModel.onlineIsMyTurn.collectAsState()
    val onlineMatchId by viewModel.onlineMatchId.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    var onlineSetupSentRounds by remember { mutableStateOf<Set<Int>>(emptySet()) }
    // Phase 2 incremental fold: only the new tail of the move list
    // is parsed and appended; a range starting at 0 (first fold,
    // rejoin, list reset) starts the parsed lists again. The
    // engine replay below still runs over the parsed lists on each
    // change — that part is engine-owned.
    var onlineSetups by remember(onlineMatchId) { mutableStateOf<List<HangmanSetup>>(emptyList()) }
    var onlineGuesses by remember(onlineMatchId) { mutableStateOf<List<HangmanGuess>>(emptyList()) }
    var appliedOnlineCount by remember(onlineMatchId) { mutableIntStateOf(0) }
    LaunchedEffect(onlineMoves) {
        if (effectiveMode == GameMode.ONLINE) {
            val range = rangeToApply(appliedOnlineCount, onlineMoves.size)
            if (range != null) {
                var setups = if (range.first == 0) emptyList() else onlineSetups
                var guesses = if (range.first == 0) emptyList() else onlineGuesses
                for (i in range) {
                    engine.setupFromJson(onlineMoves[i].moveJson)?.let { setups = setups + it }
                    engine.moveFromJson(onlineMoves[i].moveJson)?.let { guesses = guesses + it }
                }
                onlineSetups = setups
                onlineGuesses = guesses
                appliedOnlineCount = onlineMoves.size
            }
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
            onlineSetupSentRounds = emptySet()
        }
    }

    val onlineReplay = remember(onlineSetups, onlineGuesses) {
        engine.replayDuel(onlineSetups, onlineGuesses)
    }
    val onlineScoreOne = onlineReplay.scoreOne
    val onlineScoreTwo = onlineReplay.scoreTwo
    val onlineDuelOver = onlineReplay.duelOver
    val onlineWinner: PlayerId? = when {
        !onlineDuelOver -> null
        onlineScoreOne > onlineScoreTwo -> PlayerId.ONE
        onlineScoreTwo > onlineScoreOne -> PlayerId.TWO
        else -> null
    }
    // The round in play: the first round that is not over yet.
    val onlineCurrentRound: Int? = (0 until 5).firstOrNull { r ->
        onlineReplay.rounds[r]?.roundOver != true
    }
    val onlineCurrentReplay = onlineCurrentRound?.let { onlineReplay.rounds[it] }
    val onlineCurrentState = onlineCurrentReplay?.state
    val onlineSetter = onlineCurrentRound?.let { engine.setterForRound(it) }
    val onlineGuesser = onlineCurrentRound?.let { engine.guesserForRound(it) }
    val onlineCurrentRoundOver = onlineCurrentReplay?.roundOver == true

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
        gameType = GameType.HANGMAN_DUEL,
        winnerId = null,
        scoreOne = 0,
        scoreTwo = 0,
        playedAtEpochMs = System.currentTimeMillis(),
        mode = GameMode.ONLINE,
    )

    fun startOnlineMatch() {
        val record = onlineRecord()
        onlineSetupSentRounds = emptySet()
        viewModel.setOnlineTurnMode(true)
        viewModel.startOnlineMatch(record)
    }

    // Starting or leaving online mode starts or stops the live match.
    // Simultaneous mode is selected before the match starts so moves
    // are accepted in sequence order regardless of player. A rematch
    // starts a fresh online match with a new match id.
    LaunchedEffect(effectiveMode) {
        if (effectiveMode == GameMode.ONLINE) {
            startOnlineMatch()
        } else {
            viewModel.stopOnlineMatch()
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

    // The setter picks a secret word for the current round. The word
    // is never shown on either screen while the round is in play, so
    // it stays secret on one shared phone too.
    fun pickOnlineWord() {
        if (!onlineInputEnabled) return
        val roundIndex = onlineCurrentRound ?: return
        if (roundIndex in onlineSetupSentRounds) return
        if (onlineReplay.rounds.containsKey(roundIndex)) return
        val setter = engine.setterForRound(roundIndex)
        if (onlineConfigured && onlineSlot != setter) return
        val word = engine.wordBank.random(kotlin.random.Random.Default)
        onlineSetupSentRounds = onlineSetupSentRounds + roundIndex
        viewModel.sendOnlineMove(
            engine.setupToJson(HangmanSetup(roundIndex, word)),
            viewModel.nextOnlineSequence(),
            setter,
        )
    }


    LaunchedEffect(duelOver) {
        if (duelOver) {
            viewModel.recordMatch(winner, scoreOne, scoreTwo)
        }
    }

    fun nextRound() {
        round++
        state = engine.newGame(random = kotlin.random.Random.Default)
        roundOver = false
        roundWinner = null
        message = ""
    }

    fun reset() {
        if (effectiveMode == GameMode.ONLINE) {
            viewModel.resetRecorded()
            message = ""
            startOnlineMatch()
            return
        }
        round = 1
        scoreOne = 0
        scoreTwo = 0
        state = engine.newGame(random = kotlin.random.Random.Default)
        roundOver = false
        roundWinner = null
        message = ""
        viewModel.resetRecorded()
    }

    fun guessLetter(letter: Char) {
        haptics.tap()
        if (effectiveMode == GameMode.ONLINE) {
            if (!onlineInputEnabled) return
            val roundIndex = onlineCurrentRound ?: return
            val currentState = onlineCurrentState ?: return
            if (onlineCurrentRoundOver || onlineDuelOver) return
            val roundGuesser = engine.guesserForRound(roundIndex)
            if (onlineConfigured && onlineSlot != roundGuesser) return
            if (letter.lowercaseChar() in currentState.guessed) return
            viewModel.sendOnlineMove(
                engine.moveToJson(HangmanGuess(roundGuesser, roundIndex, letter)),
                viewModel.nextOnlineSequence(),
                roundGuesser,
            )
            return
        }
        if (roundOver || duelOver) return
        if (letter in state.guessed) {
            message = context.getString(R.string.games_hangman_already_guessed, letter)
            return
        }
        val before = state.wrongGuesses
        state = engine.guess(state, letter)
        val correct = state.wrongGuesses == before
        if (engine.isWon(state)) {
            roundWinner = guesser
            if (guesser == PlayerId.ONE) scoreOne++ else scoreTwo++
            message = context.getString(R.string.games_hangman_word_solved_the_word_was, state.word)
            roundOver = true
        } else if (engine.isLost(state)) {
            roundWinner = guesser.other()
            if (guesser.other() == PlayerId.ONE) scoreOne++ else scoreTwo++
            message = context.getString(R.string.games_hangman_out_of_guesses_the_word_was, state.word)
            roundOver = true
        } else {
            message = if (correct) context.getString(R.string.games_hangman_is_in_the_word, letter) else context.getString(R.string.games_hangman_is_not_in_the_word, letter)
        }
    }

    // Bot guesses on its rounds. State is a key so the bot keeps guessing
    // after each of its letters until the round ends.
    LaunchedEffect(guesser, round, effectiveMode, state) {
        if (effectiveMode == GameMode.BOT && guesser == PlayerId.TWO && !roundOver && !duelOver) {
            kotlinx.coroutines.delay(800)
            val pick = engine.botMove(state, session.difficulty, kotlin.random.Random.Default)
                ?: return@LaunchedEffect
            guessLetter(pick)
        }
    }

    val displayScoreOne = if (effectiveMode == GameMode.ONLINE) onlineScoreOne else scoreOne
    val displayScoreTwo = if (effectiveMode == GameMode.ONLINE) onlineScoreTwo else scoreTwo
    val displayDuelOver = if (effectiveMode == GameMode.ONLINE) onlineDuelOver else duelOver
    val displayWinner = if (effectiveMode == GameMode.ONLINE) onlineWinner else winner
    val displayRound = if (effectiveMode == GameMode.ONLINE) (onlineCurrentRound ?: 4) + 1 else round
    val displayRoundOver = if (effectiveMode == GameMode.ONLINE) onlineCurrentRoundOver else roundOver

    // In Supabase mode this device waits for its partner when it is
    // the guesser and no word has been picked yet, or when it is the
    // setter and the guesser has not guessed yet.
    val onlineWaitingForPartner = effectiveMode == GameMode.ONLINE && onlineConfigured &&
        !onlineDuelOver && onlineCurrentRound != null &&
        ((onlineSlot == onlineGuesser && onlineCurrentState == null) ||
            (onlineSlot == onlineSetter && onlineCurrentState != null && onlineCurrentState.guessed.isEmpty()))

    // Phase 2 turn publishing: the setter acts while no word is
    // picked for the round, the guesser acts once it is. On one
    // shared phone both roles are here, so input stays open.
    val onlineCanAct = effectiveMode == GameMode.ONLINE && !onlineDuelOver &&
        onlineCurrentRound != null &&
        (!onlineConfigured ||
            (onlineCurrentState == null && onlineSlot == onlineSetter) ||
            (onlineCurrentState != null && onlineSlot == onlineGuesser))
    LaunchedEffect(onlineCanAct, effectiveMode, onlineConnection) {
        if (effectiveMode == GameMode.ONLINE) {
            viewModel.setOnlineTurn(onlineCanAct)
        }
    }

    val onlineMessage = when {
        effectiveMode != GameMode.ONLINE -> message
        onlineDuelOver -> ""
        onlineCurrentState == null && (!onlineConfigured || onlineSlot == onlineSetter) -> stringResource(R.string.games_hangman_pick_a_secret_word_for_your)
        onlineCurrentState == null -> stringResource(R.string.games_hangman_waiting_for_your_partner_to_pick)
        onlineCurrentRoundOver -> stringResource(R.string.games_hangman_round_over_the_word_was, onlineCurrentReplay?.word?.uppercase() ?: "")
        else -> ""
    }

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
        effectiveMode == GameMode.ONLINE && onlineDuelOver -> stringResource(R.string.games_duel_finished)
        effectiveMode == GameMode.ONLINE && onlineCurrentState == null ->
            stringResource(R.string.games_hangman_round_of_5_waiting_for_your, displayRound)
        effectiveMode == GameMode.ONLINE && onlineCurrentState != null ->
            stringResource(
                R.string.games_hangman_round_of_5_guesses_a_letter_2,
                displayRound,
                if (onlineGuesser == PlayerId.ONE) nameOne else nameTwo,
                onlineCurrentState.wrongGuesses,
                onlineCurrentState.maxWrong,
            )
        duelOver -> stringResource(R.string.games_duel_finished)
        roundOver -> stringResource(R.string.games_round_done, round)
        else -> stringResource(R.string.games_hangman_round_of_5_guesses_a_letter_2, round, if (guesser == PlayerId.ONE) nameOne else nameTwo, state.wrongGuesses, state.maxWrong)
    }

    GameScreenScaffold(
        recordError = recordError,
        onRetryRecord = { viewModel.retryRecordMatch() },
        onDismissRecordError = { viewModel.clearRecordError() },
        title = stringResource(R.string.games_hangman_hangman_duel),
        scoreOne = displayScoreOne,
        scoreTwo = displayScoreTwo,
        turnText = turnText,
        // Local play alternates the guesser by round, so the TurnPill
        // names whose letters are awaited. Online roles are per-device,
        // so the plain turn line covers those.
        turnPlayer = if (displayDuelOver || roundOver || effectiveMode == GameMode.ONLINE) {
            null
        } else if (guesser == PlayerId.ONE) {
            PlayerSide.ONE
        } else {
            PlayerSide.TWO
        },
        turnPlayerName = if (guesser == PlayerId.ONE) {
            nameOne
        } else if (effectiveMode == GameMode.BOT) {
            stringResource(R.string.bot)
        } else {
            nameTwo
        },
        mode = effectiveMode,
        onlineConfigured = onlineConfigured,
        isPartnerTurn = onlineWaitingForPartner,
        playerOneName = nameOne,
        playerTwoName = nameTwo,
        onlineError = onlineConnection == OnlineConnectionState.ERROR,
        onPlayLocalInstead = { effectiveMode = GameMode.LOCAL },
        onBack = onExit,
        onRematch = { reset() },
        onHome = onExit,
        subtitle = if (displayDuelOver) {
            stringResource(R.string.games_duel_complete)
        } else {
            stringResource(R.string.games_hangman_round_of, displayRound)
        },
        viewModel = viewModel,
        onRetryOnline = { startOnlineMatch() },
        onRefresh = { reset() },
        rematchEnabled = displayDuelOver,
    ) {
        val colors = DuoPlayThemeTokens.colors
        if (effectiveMode == GameMode.ONLINE && onlineDuelOver) {
            Text(
                text = stringResource(R.string.games_hangman_duel_finished_rounds, nameOne, onlineScoreOne, onlineScoreTwo, nameTwo),
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
        } else if (effectiveMode == GameMode.ONLINE && onlineCurrentState == null) {
            Text(
                text = if (onlineConfigured && onlineSlot != onlineSetter) {
                    stringResource(R.string.games_hangman_waiting_for_your_partner_to_pick)
                } else {
                    stringResource(R.string.games_hangman_round_of_5_pick_a_secret, displayRound)
                },
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            Spacer(modifier = Modifier.height(16.dp))
            DuoButton(
                text = stringResource(R.string.games_hangman_pick_a_secret_word),
                onClick = { pickOnlineWord() },
                enabled = !onlineConfigured || onlineSlot == onlineSetter,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            // Paper board card: the gallows is drawn from the wrong
            // guesses (one part per wrong guess), the masked word sits
            // under it, and the guessed letters are listed below.
            val wrong = if (effectiveMode == GameMode.ONLINE) {
                onlineCurrentState?.wrongGuesses ?: 0
            } else {
                state.wrongGuesses
            }
            val maxWrong = if (effectiveMode == GameMode.ONLINE) {
                onlineCurrentState?.maxWrong ?: 6
            } else {
                state.maxWrong
            }
            PaperBoardCard {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2.2f),
                ) {
                    val stroke = size.width * 0.018f
                    val ink = colors.ink
                    fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
                        drawLine(
                            ink,
                            Offset(x1 * size.width, y1 * size.height),
                            Offset(x2 * size.width, y2 * size.height),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round,
                        )
                    }
                    // The frame is always drawn; the figure grows with
                    // each wrong guess (head, body, two arms, two legs).
                    line(0.12f, 0.92f, 0.48f, 0.92f)
                    line(0.28f, 0.92f, 0.28f, 0.08f)
                    line(0.28f, 0.08f, 0.66f, 0.08f)
                    line(0.66f, 0.08f, 0.66f, 0.22f)
                    if (wrong >= 1) {
                        drawCircle(
                            ink,
                            radius = size.height * 0.11f,
                            center = Offset(0.66f * size.width, 0.33f * size.height),
                            style = Stroke(width = stroke),
                        )
                    }
                    if (wrong >= 2) line(0.66f, 0.44f, 0.66f, 0.66f)
                    if (wrong >= 3) line(0.66f, 0.50f, 0.54f, 0.60f)
                    if (wrong >= 4) line(0.66f, 0.50f, 0.78f, 0.60f)
                    if (wrong >= 5) line(0.66f, 0.66f, 0.54f, 0.82f)
                    if (wrong >= 6) line(0.66f, 0.66f, 0.78f, 0.82f)
                }
                Text(
                    text = if (effectiveMode == GameMode.ONLINE) {
                        onlineCurrentState?.let { engine.maskedWord(it) }.orEmpty()
                    } else {
                        engine.maskedWord(state)
                    },
                    style = MaterialTheme.typography.headlineLarge,
                    color = colors.ink,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.games_hangman_wrong_guesses_of, wrong, maxWrong),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (wrong >= maxWrong) colors.playerOneText else colors.bodyText,
                )
                Text(
                    text = if (effectiveMode == GameMode.ONLINE) {
                        stringResource(R.string.games_hangman_guessed, onlineCurrentState?.guessed?.sorted()?.joinToString(" ").orEmpty())
                    } else {
                        stringResource(R.string.games_hangman_guessed, state.guessed.sorted().joinToString(" "))
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        val alphabet = ('A'..'Z').toList()
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            alphabet.chunked(7).forEach { row ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    row.forEach { letter ->
                        // Used keys are tinted by result (teal = in the
                        // word, coral = not in the word) with the letter
                        // still legible; unused keys are plain paper.
                        val word = if (effectiveMode == GameMode.ONLINE) {
                            onlineCurrentState?.word.orEmpty()
                        } else {
                            state.word
                        }
                        val guessedSet = if (effectiveMode == GameMode.ONLINE) {
                            onlineCurrentState?.guessed ?: emptySet()
                        } else {
                            state.guessed
                        }
                        val keyState = when {
                            letter.lowercaseChar() !in guessedSet -> LetterKeyState.Unused
                            letter.lowercaseChar() in word -> LetterKeyState.Correct
                            else -> LetterKeyState.Wrong
                        }
                        LetterKeyButton(
                            letter = letter,
                            onClick = { guessLetter(letter) },
                            enabled = if (effectiveMode == GameMode.ONLINE) {
                                onlineCurrentState != null && !displayRoundOver && !displayDuelOver &&
                                    letter.lowercaseChar() !in (onlineCurrentState?.guessed ?: emptySet()) &&
                                    (!onlineConfigured || onlineSlot == onlineGuesser)
                            } else {
                                !roundOver && !duelOver && letter.lowercaseChar() !in state.guessed &&
                                    !(effectiveMode == GameMode.BOT && guesser == PlayerId.TWO)
                            },
                            state = keyState,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        if (onlineMessage.isNotBlank()) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(text = onlineMessage, style = MaterialTheme.typography.bodyMedium, color = colors.bodyText)
        } else if (message.isNotBlank()) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(text = message, style = MaterialTheme.typography.bodyMedium, color = colors.bodyText)
        }
        if (roundOver && !duelOver && effectiveMode != GameMode.ONLINE) {
            Spacer(modifier = Modifier.height(12.dp))
            DuoButton(text = stringResource(R.string.games_next_round), onClick = { nextRound() }, modifier = Modifier.fillMaxWidth())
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
                    context.getString(R.string.games_rounds_line, nameOne, displayScoreOne, displayScoreTwo, nameTwo),
                )
            }
        }
    }
}
