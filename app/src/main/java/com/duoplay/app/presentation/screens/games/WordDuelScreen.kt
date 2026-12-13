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
import com.duoplay.app.core.util.GameBoardSnapshot
import com.duoplay.app.core.util.rangeToApply
import com.duoplay.app.domain.engine.LetterResult
import com.duoplay.app.domain.engine.WordDuelEngine
import com.duoplay.app.domain.engine.WordGuess
import com.duoplay.app.domain.engine.WordSetup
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
    val context = LocalContext.current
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
    // Board survives rotation and process death (Phase 3 item 1):
    // the full local state (sub-mode, answer and scramble words,
    // guesses, attempts, round, scores) encodes to one String that
    // rememberSaveable persists. The sub-mode used to reset to
    // Wordle on rotation even though the scramble board survived.
    // A corrupt snapshot restarts the duel instead of crashing;
    // botThinking restores false and the bot effect re-runs when
    // it is the bot's round. In ONLINE mode the replay below
    // rebuilds the shared scores from the move list, which stays
    // the source of truth; only the shared guess/message fields
    // ride in this board.
    var board by rememberSaveable(
        stateSaver = Saver(
            save = { GameBoardSnapshot.encodeWordDuel(it) },
            restore = {
                GameBoardSnapshot.decodeWordDuel(it) ?: freshWordDuelBoard(engine)
            },
        ),
    ) { mutableStateOf(freshWordDuelBoard(engine)) }

    val duelOver = board.round > 5
    val winner: PlayerId? = when {
        !duelOver -> null
        board.scoreOne > board.scoreTwo -> PlayerId.ONE
        board.scoreTwo > board.scoreOne -> PlayerId.TWO
        else -> null
    }
    val guesserIsOne = board.round % 2 == 1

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
    val onlineIsMyTurn by viewModel.onlineIsMyTurn.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    // The SERVER match id (same on both phones), from the ViewModel —
    // never a client-generated id. The host derives the setup seed
    // from it, so both devices play the same words.
    val onlineMatchId by viewModel.onlineMatchId.collectAsState()
    var onlineSetupSentFor by rememberSaveable { mutableStateOf<String?>(null) }
    // Saveable (Phase 3 item 1): on one shared phone the guessing
    // actor flips after each guess; rotation must not flip it back.
    var onlineLocalActor by rememberSaveable(
        stateSaver = Saver<PlayerId, String>(
            save = { it.name },
            restore = {
                runCatching { PlayerId.valueOf(it) }.getOrNull() ?: PlayerId.ONE
            },
        ),
    ) { mutableStateOf(PlayerId.ONE) }
    // Phase 2 incremental fold: only the new tail of the move list
    // is parsed and appended; a range starting at 0 (first fold,
    // rejoin, list reset) starts the parsed lists again. The
    // engine replay below still runs over the parsed lists on each
    // change — that part is engine-owned.
    var onlineSetup by remember(onlineMatchId) { mutableStateOf<WordSetup?>(null) }
    var onlineGuesses by remember(onlineMatchId) { mutableStateOf<List<WordGuess>>(emptyList()) }
    var appliedOnlineCount by remember(onlineMatchId) { mutableIntStateOf(0) }
    LaunchedEffect(onlineMoves) {
        if (effectiveMode == GameMode.ONLINE) {
            val range = rangeToApply(appliedOnlineCount, onlineMoves.size)
            if (range != null) {
                var setup = if (range.first == 0) null else onlineSetup
                var parsedGuesses = if (range.first == 0) emptyList() else onlineGuesses
                for (i in range) {
                    if (setup == null) setup = engine.setupFromJson(onlineMoves[i].moveJson)
                    engine.moveFromJson(onlineMoves[i].moveJson)?.let { parsedGuesses = parsedGuesses + it }
                }
                onlineSetup = setup
                onlineGuesses = parsedGuesses
                appliedOnlineCount = onlineMoves.size
            }
        }
    }

    // Phase 2 turn publishing: both players guess at their own
    // pace, so this device may always act once READY.
    // Keyed on the connection too: setOnlineTurn is ignored until
    // flexible mode is selected, so republishing on READY covers
    // any declaration-order race with the start effect.
    LaunchedEffect(effectiveMode, onlineConnection) {
        if (effectiveMode == GameMode.ONLINE) {
            viewModel.setOnlineTurn(true)
        }
    }
    val onlineSeed = onlineSetup?.seed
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
            viewModel.recordMatch(winner, board.scoreOne, board.scoreTwo)
        }
    }

    // Bot guesses in Wordle mode on its rounds, once per attempt, until the
    // round ends. Attempts is a key so the effect loops after each bot guess.
    LaunchedEffect(board.round, effectiveMode, board.attempts) {
        if (effectiveMode == GameMode.BOT && !guesserIsOne && !duelOver && !board.roundOver && board.subMode == WordSubMode.WORDLE) {
            board = board.copy(botThinking = true)
            delay(900)
            val botGuess = engine.randomWord()
            val newAttempts = board.attempts + 1
            board = board.copy(
                guesses = board.guesses + botGuess,
                attempts = newAttempts,
                scoreTwo = board.scoreTwo +
                    if (botGuess.equals(board.answer, ignoreCase = true)) {
                        engine.scoreFor(newAttempts)
                    } else {
                        0
                    },
                roundOver = botGuess.equals(board.answer, ignoreCase = true) || newAttempts >= 6,
                botThinking = false,
            )
        }
    }

    fun nextRound() {
        val newScrambleWord = engine.randomScrambleWord()
        board = board.copy(
            round = board.round + 1,
            answer = engine.randomWord(),
            scrambleWord = newScrambleWord,
            scrambled = engine.scramble(newScrambleWord, kotlin.random.Random.Default),
            guesses = emptyList(),
            attempts = 0,
            guess = "",
            message = "",
            roundOver = false,
        )
    }

    fun reset() {
        if (effectiveMode == GameMode.ONLINE) {
            viewModel.resetRecorded()
            board = board.copy(guess = "", message = "")
            startOnlineMatch()
            return
        }
        // round = 0: nextRound() increments to round 1 (was 1 -> rematch started at round 2).
        board = board.copy(round = 0, scoreOne = 0, scoreTwo = 0)
        nextRound()
        viewModel.resetRecorded()
    }

    fun submitWordleGuess() {
        haptics.tap()
        if (effectiveMode == GameMode.ONLINE) {
            if (!onlineInputEnabled) return
            val roundIndex = onlineCurrentRound ?: return
            val word = board.guess.trim().lowercase()
            if (word.length != 5) {
                board = board.copy(message = context.getString(R.string.games_word_duel_enter_a_5_letter_word))
                return
            }
            if (!engine.isValidWord(word)) {
                board = board.copy(message = context.getString(R.string.games_word_duel_that_is_not_a_valid_word))
                return
            }
            if (!onlineCanGuess) return
            viewModel.sendOnlineMove(
                engine.moveToJson(WordGuess(onlineActor, roundIndex, word)),
                viewModel.nextOnlineSequence(),
                onlineActor,
            )
            board = board.copy(guess = "", message = "")
            if (!onlineConfigured) onlineLocalActor = onlineActor.other()
            return
        }
        val word = board.guess.trim().lowercase()
        if (word.length != 5) {
            board = board.copy(message = context.getString(R.string.games_word_duel_enter_a_5_letter_word))
            return
        }
        if (!engine.isValidWord(word)) {
            board = board.copy(message = context.getString(R.string.games_word_duel_that_is_not_a_valid_word))
            return
        }
        val newAttempts = board.attempts + 1
        board = when {
            word.equals(board.answer, ignoreCase = true) -> {
                val points = engine.scoreFor(newAttempts)
                board.copy(
                    guesses = board.guesses + word,
                    attempts = newAttempts,
                    guess = "",
                    scoreOne = if (guesserIsOne) board.scoreOne + points else board.scoreOne,
                    scoreTwo = if (guesserIsOne) board.scoreTwo else board.scoreTwo + points,
                    message = context.getString(R.string.games_word_duel_correct_points, points),
                    roundOver = true,
                )
            }
            newAttempts >= 6 -> board.copy(
                guesses = board.guesses + word,
                attempts = newAttempts,
                guess = "",
                message = context.getString(R.string.games_word_duel_out_of_tries_the_word_was, board.answer.uppercase()),
                roundOver = true,
            )
            else -> board.copy(
                guesses = board.guesses + word,
                attempts = newAttempts,
                guess = "",
                message = "",
            )
        }
    }

    fun submitScrambleGuess() {
        haptics.tap()
        val word = board.guess.trim().lowercase()
        board = if (word.equals(board.scrambleWord, ignoreCase = true)) {
            val points = engine.scoreFor(board.attempts + 1)
            board.copy(
                scoreOne = if (guesserIsOne) board.scoreOne + points else board.scoreOne,
                scoreTwo = if (guesserIsOne) board.scoreTwo else board.scoreTwo + points,
                message = context.getString(R.string.games_word_duel_correct_points, points),
                roundOver = true,
                guess = "",
            )
        } else {
            board.copy(
                attempts = board.attempts + 1,
                message = context.getString(R.string.games_word_duel_not_quite_try_again),
                guess = "",
            )
        }
    }

    val displayScoreOne = if (effectiveMode == GameMode.ONLINE) onlineScoreOne else board.scoreOne
    val displayScoreTwo = if (effectiveMode == GameMode.ONLINE) onlineScoreTwo else board.scoreTwo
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
        effectiveMode == GameMode.ONLINE && onlineSetup == null -> stringResource(R.string.games_waiting_duel_start)
        effectiveMode == GameMode.ONLINE && onlineDuelOver -> stringResource(R.string.games_duel_finished)
        effectiveMode == GameMode.ONLINE -> stringResource(R.string.games_word_duel_round_of_5_both_players_guess, (onlineCurrentRound ?: 4) + 1)
        duelOver -> stringResource(R.string.games_duel_finished)
        board.roundOver -> stringResource(R.string.games_word_duel_round_done_start_the_next_round, board.round)
        board.subMode == WordSubMode.WORDLE -> stringResource(R.string.games_word_duel_round_of_5_guesses_the_5, board.round, if (guesserIsOne) nameOne else nameTwo)
        else -> stringResource(R.string.games_word_duel_round_of_5_unscrambles_the_word, board.round, if (guesserIsOne) nameOne else nameTwo)
    }

    GameScreenScaffold(
        recordError = recordError,
        onRetryRecord = { viewModel.retryRecordMatch() },
        onDismissRecordError = { viewModel.clearRecordError() },
        title = stringResource(R.string.games_word_duel_word_duel),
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
            else -> stringResource(R.string.games_word_round_of, board.round)
        },
        viewModel = viewModel,
        onRetryOnline = { startOnlineMatch() },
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
                            text = stringResource(
                                R.string.games_word_duel_round_result,
                                roundIndex + 1,
                                word.uppercase(),
                                nameOne,
                                if (result.solvedOne) {
                                    stringResource(R.string.games_word_duel_solved_it)
                                } else {
                                    stringResource(R.string.games_word_duel_did_not_solve_it)
                                },
                                result.scoreOne,
                                nameTwo,
                                if (result.solvedTwo) {
                                    stringResource(R.string.games_word_duel_solved_it)
                                } else {
                                    stringResource(R.string.games_word_duel_did_not_solve_it)
                                },
                                result.scoreTwo,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }
                if (onlineDuelOver) {
                    Text(
                        text = stringResource(R.string.games_duel_finished_points_line, nameOne, onlineScoreOne, onlineScoreTwo, nameTwo),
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
                                label = stringResource(R.string.games_word_duel_guessing_as, nameOne),
                            )
                            DuoFilterChip(
                                selected = onlineActor == PlayerId.TWO,
                                onClick = { onlineLocalActor = PlayerId.TWO },
                                label = stringResource(R.string.games_word_duel_guessing_as, nameTwo),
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
                        text = stringResource(R.string.games_word_duel_attempts_used_6, onlineMyGuesses.size),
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
                            text = stringResource(R.string.games_word_duel_partner_guesses, onlinePartnerGuesses.size),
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
                            text = stringResource(R.string.games_word_duel_partner_has_made_guess_es_this, onlinePartnerGuesses.size),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    if (onlineCanGuess) {
                        OutlinedTextField(
                            value = board.guess,
                            onValueChange = { board = board.copy(guess = it.filter { ch -> ch.isLetter() }.take(5).lowercase()) },
                            label = { Text(stringResource(R.string.word_duel_your_guess_5_letters)) },
                            singleLine = true,
                            colors = tokenTextFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        DuoButton(
                            text = stringResource(R.string.games_word_duel_submit_guess),
                            onClick = { submitWordleGuess() },
                            enabled = board.guess.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Text(
                            text = if (onlineISolvedCurrent) {
                                stringResource(R.string.games_word_duel_you_solved_round_waiting_for_your, roundIndex + 1)
                            } else {
                                stringResource(R.string.games_word_duel_out_of_tries_for_round_waiting, roundIndex + 1)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.bodyText,
                        )
                    }
                    if (board.message.isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(text = board.message, style = MaterialTheme.typography.bodyMedium, color = colors.bodyText)
                    }
                }
            }
        } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DuoFilterChip(
                selected = board.subMode == WordSubMode.WORDLE,
                onClick = { board = board.copy(subMode = WordSubMode.WORDLE) },
                label = stringResource(R.string.games_word_duel_wordle),
            )
            DuoFilterChip(
                selected = board.subMode == WordSubMode.SCRAMBLE,
                onClick = { board = board.copy(subMode = WordSubMode.SCRAMBLE) },
                label = stringResource(R.string.games_word_duel_scramble),
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        if (board.subMode == WordSubMode.WORDLE) {
            PaperBoardCard {
                Text(stringResource(R.string.word_duel_your_guesses),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink,
                )
                Spacer(modifier = Modifier.height(8.dp))
                board.guesses.forEach { past ->
                val feedback = engine.feedback(past, board.answer)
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
                    text = stringResource(R.string.games_word_duel_attempts_used_6, board.attempts),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            }
        } else {
            PaperBoardCard {
                Text(stringResource(R.string.word_duel_unscramble), style = MaterialTheme.typography.titleMedium, color = colors.ink)
                Text(text = board.scrambled.uppercase(), style = MaterialTheme.typography.headlineLarge, color = colors.ink)
                Text(text = stringResource(R.string.games_word_duel_attempts, board.attempts), style = MaterialTheme.typography.bodyMedium, color = colors.bodyText)
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        if (!board.roundOver && !duelOver) {
            OutlinedTextField(
                value = board.guess,
                onValueChange = { board = board.copy(guess = it.filter { ch -> ch.isLetter() }.take(5).lowercase()) },
                label = { Text(if (board.subMode == WordSubMode.WORDLE) stringResource(R.string.word_duel_your_guess_5_letters) else stringResource(R.string.games_word_duel_your_answer)) },
                singleLine = true,
                colors = tokenTextFieldColors(),
                modifier = Modifier.fillMaxWidth(),
                enabled = !board.botThinking && (guesserIsOne || effectiveMode != GameMode.BOT),
            )
            Spacer(modifier = Modifier.height(8.dp))
            DuoButton(
                text = stringResource(R.string.games_word_duel_submit_guess),
                onClick = { if (board.subMode == WordSubMode.WORDLE) submitWordleGuess() else submitScrambleGuess() },
                enabled = board.guess.isNotBlank() && !board.botThinking && (guesserIsOne || effectiveMode != GameMode.BOT),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (board.message.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = board.message, style = MaterialTheme.typography.bodyMedium, color = colors.bodyText)
        }
        if (board.roundOver && !duelOver) {
            Spacer(modifier = Modifier.height(12.dp))
            DuoButton(
                text = stringResource(R.string.games_next_round),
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
                    context.getString(R.string.games_points_line, nameOne, displayScoreOne, displayScoreTwo, nameTwo),
                )
            }
        }
    }
}

private typealias WordSubMode = GameBoardSnapshot.WordSubMode

private fun freshWordDuelBoard(engine: WordDuelEngine): GameBoardSnapshot.WordDuelBoard {
    val scrambleWord = engine.randomScrambleWord()
    return GameBoardSnapshot.WordDuelBoard(
        answer = engine.randomWord(),
        scrambleWord = board.scrambleWord,
        scrambled = engine.scramble(board.scrambleWord, kotlin.random.Random.Default),
    )
}
