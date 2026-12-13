package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.Canvas
import androidx.compose.ui.res.stringResource
import com.duoplay.app.R
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.duoplay.app.core.util.GameBoardSnapshot
import com.duoplay.app.core.util.rangeToApply
import com.duoplay.app.domain.engine.DrawAndGuessEngine
import com.duoplay.app.domain.engine.DrawAndGuessEngine.Companion.ONLINE_ROUNDS
import com.duoplay.app.domain.engine.OnlineSetup
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.core.theme.DuoPlayColors
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.presentation.viewmodel.GameViewModel
import com.duoplay.app.presentation.components.DuoButton
import com.duoplay.app.presentation.components.DuoFilterChip
import com.duoplay.app.presentation.components.PaperBoardCard
import com.duoplay.app.presentation.components.rememberGatedHaptics
import com.duoplay.app.presentation.components.tokenTextFieldColors
import com.duoplay.app.presentation.viewmodel.OnlineConnectionState
import kotlinx.coroutines.delay
import java.util.UUID

private fun drawPalette(colors: DuoPlayColors): List<Color> = listOf(
    colors.ink,
    colors.playerOne,
    colors.playerTwo,
    colors.reward,
    Color(0xFF4A90E2),
)

/**
 * Draw and Guess: the drawer picks a word and draws it on the canvas while
 * the guesser has 60 seconds to guess. Scoring uses
 * engine.scoreFor(secondsLeft). 3 rounds, roles swap each round.
 *
 * Online play (simultaneous / shared-state, no turns): the host
 * (player ONE) sends the match setup envelope as sequence 0. Roles swap
 * per round: the drawer for round r (0-based) is player ONE when r is
 * even, player TWO when r is odd. The drawer sends one round setup
 * ({"type":"setup","round":R,"word":"cat"}) per round — the word is
 * derived deterministically from the match seed, so both devices agree
 * on it — then one move per finished stroke, with points normalised to
 * 0..1000 so both screen sizes render the same drawing. The guesser
 * sends one move per guess; a correct guess ends the round immediately
 * and scores scoreFor(secondsLeft stamped on the guess). The guesser's
 * device never displays the word. The canvas on the guesser's device is
 * rebuilt by folding the stroke moves in order. The shared state is
 * rebuilt from scratch on every onlineMoves change by replaying the
 * whole ordered move list from a fresh state, never by applying a move
 * onto the current state.
 */
@Composable
fun DrawAndGuessScreen(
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
    val engine = remember { DrawAndGuessEngine() }
    var effectiveMode by remember { mutableStateOf(mode) }
    // Board survives rotation and process death (Phase 3 item 1):
    // the full local state (word, strokes as normalised points,
    // brush, guess, seconds left, round, scores) encodes to one
    // String that rememberSaveable persists. A corrupt snapshot
    // restarts the game instead of crashing. Timer choice: the
    // countdown restores PAUSED with the seconds left preserved
    // (decode forces timerRunning = false) and the Resume button
    // below restarts it, so rotation never resurrects a stale
    // running clock. In ONLINE mode the fold below rebuilds the
    // shared state from the move list, which stays the source of
    // truth; only the shared guess field rides in this board.
    var board by rememberSaveable(
        stateSaver = Saver(
            save = { GameBoardSnapshot.encodeDrawAndGuess(it) },
            restore = {
                GameBoardSnapshot.decodeDrawAndGuess(it)
                    ?: GameBoardSnapshot.DrawAndGuessBoard(word = engine.randomWord())
            },
        ),
    ) { mutableStateOf(GameBoardSnapshot.DrawAndGuessBoard(word = engine.randomWord())) }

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
    // never a client-generated id. The host builds the setup envelope
    // from it, so both devices share one match seed.
    val onlineMatchId by viewModel.onlineMatchId.collectAsState()
    var onlineState by remember { mutableStateOf(engine.foldOnlineMoves(emptyList(), null)) }
    var onlineSetupSent by rememberSaveable { mutableStateOf(false) }
    var onlineTimeLeft by rememberSaveable { mutableStateOf(60) }
    var onlineCurrentPoints by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    // Rounds this device's own 60-second timer has ended with no
    // correct guess. Timers run locally from each round setup's arrival,
    // so the two devices can differ by network latency; the next round
    // setup arriving re-syncs both devices.
    // Saveable (Phase 3 item 1): a round this device timed out must
    // stay timed out after rotation, or the round would reopen.
    var timedOutRounds by rememberSaveable { mutableStateOf<List<Int>>(emptyList()) }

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
        gameType = GameType.DRAW_AND_GUESS,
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

    // The match seed is the setup envelope {"type":"setup","seed":N};
    // round setups have no seed, so they never match this parse.
    // Phase 2: the seed is picked out of the new tail only (below),
    // not by rescanning the whole move list on every stroke.
    var onlineMatchSeed by remember(onlineMatchId) { mutableStateOf<Long?>(null) }

    // Phase 2 incremental fold: rangeToApply skips no-op changes
    // and the seed scan reads only the new tail, but the engine's
    // foldOnlineMoves only folds from a fresh state (it takes no
    // seed state), so a non-empty tail still refolds the whole
    // list here. Making this truly incremental needs an engine
    // fold-from-state overload, which is outside the screen layer;
    // the applied count is tracked so that change is a drop-in
    // when it lands.
    var appliedOnlineCount by remember(onlineMatchId) { mutableIntStateOf(0) }
    LaunchedEffect(onlineMoves) {
        if (effectiveMode == GameMode.ONLINE) {
            val range = rangeToApply(appliedOnlineCount, onlineMoves.size)
            if (range != null) {
                if (range.first == 0) onlineMatchSeed = null
                if (onlineMatchSeed == null) {
                    onlineMatchSeed = range.firstNotNullOfOrNull {
                        OnlineSetup.parseSetupJson(onlineMoves[it].moveJson)?.seed
                    }
                }
                onlineState = engine.foldOnlineMoves(
                    onlineMoves.map { it.moveJson },
                    onlineMatchSeed,
                )
                appliedOnlineCount = onlineMoves.size
            }
        }
    }

    // Phase 2 turn publishing: drawer and guesser act at the same
    // time in their own roles, so this device may always act once
    // READY (role checks stay in the stroke/guess handlers).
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
            onlineTimeLeft = 60
            onlineCurrentPoints = emptyList()
            timedOutRounds = emptyList()
            board = board.copy(guess = "")
        }
    }

    // The host sends the match setup envelope (sequence 0) once the
    // match exists.
    LaunchedEffect(onlineMoves, onlineSlot, onlineConnection, onlineMatchId) {
        val matchId = onlineMatchId ?: return@LaunchedEffect
        if (effectiveMode == GameMode.ONLINE && !onlineSetupSent &&
            onlineConnection == OnlineConnectionState.READY &&
            onlineSlot == PlayerId.ONE && onlineMatchSeed == null
        ) {
            viewModel.sendOnlineMove(
                OnlineSetup.buildSetupJsonForMatch(matchId),
                viewModel.nextOnlineSequence(),
                PlayerId.ONE,
            )
            onlineSetupSent = true
        }
    }

    // Online round bookkeeping: a round is finished when it was solved
    // or when this device's timer ran out. The current round is the
    // first unfinished round; the game is over when all three are.
    fun isOnlineRoundFinished(r: Int): Boolean =
        onlineState.rounds[r]?.solvedBy != null || r in timedOutRounds
    val onlineCurrentRound: Int? = (0 until ONLINE_ROUNDS).firstOrNull { !isOnlineRoundFinished(it) }
    val onlineGameOver: Boolean = (0 until ONLINE_ROUNDS).all { isOnlineRoundFinished(it) }
    val onlineWinner: PlayerId? = when {
        !onlineGameOver -> null
        onlineState.scoreOne > onlineState.scoreTwo -> PlayerId.ONE
        onlineState.scoreTwo > onlineState.scoreOne -> PlayerId.TWO
        else -> null
    }

    // The drawer of the current round sends its setup (with the word
    // derived from the match seed) once the match seed is known.
    LaunchedEffect(onlineState, onlineSlot, onlineCurrentRound, onlineConnection) {
        val current = onlineCurrentRound ?: return@LaunchedEffect
        val seed = onlineMatchSeed ?: return@LaunchedEffect
        if (effectiveMode != GameMode.ONLINE) return@LaunchedEffect
        if (onlineConnection != OnlineConnectionState.READY) return@LaunchedEffect
        if (engine.drawerForRound(current) != onlineSlot) return@LaunchedEffect
        if (onlineState.rounds.containsKey(current)) return@LaunchedEffect
        viewModel.sendOnlineMove(
            engine.roundSetupJson(current, engine.wordForRound(seed, current)),
            viewModel.nextOnlineSequence(),
            onlineSlot,
        )
    }

    // Online timer (Phase 2 server clock): 60 seconds anchored at
    // the server time when this device first sees the round setup,
    // ticking from viewModel.serverNowMs() so device-clock skew and
    // delay-loop drift no longer stretch or shrink the round. The
    // guess's secondsLeft stamp comes from the same clock. Limit:
    // the anchor is still setup *arrival* on each device, so the
    // two timers differ by the setup's delivery latency; a truly
    // shared deadline needs the round setup move to carry a server
    // epoch, which is an engine/VM change.
    // Saveable (Phase 3 item 1): the server-clock anchor survives
    // rotation, so the remaining time is recomputed from the same
    // anchor instead of resetting the round to a fresh 60 seconds.
    var onlineTimerRound by rememberSaveable { mutableStateOf<Int?>(null) }
    var onlineRoundStartServerMs by rememberSaveable { mutableStateOf<Long?>(null) }
    val onlineCurrentHasSetup = onlineCurrentRound?.let {
        onlineState.rounds.containsKey(it)
    } == true
    LaunchedEffect(onlineCurrentRound, onlineCurrentHasSetup) {
        val current = onlineCurrentRound ?: return@LaunchedEffect
        if (effectiveMode != GameMode.ONLINE) return@LaunchedEffect
        if (!onlineCurrentHasSetup) {
            // Between rounds (or a fresh match after start-new):
            // drop the old anchor so the next setup re-anchors.
            onlineTimerRound = null
            onlineRoundStartServerMs = null
            return@LaunchedEffect
        }
        if (onlineTimerRound != current) {
            onlineTimerRound = current
            onlineRoundStartServerMs = viewModel.serverNowMs()
            onlineTimeLeft = 60
        }
    }
    LaunchedEffect(onlineCurrentRound, onlineTimerRound, onlineGameOver) {
        if (effectiveMode != GameMode.ONLINE) return@LaunchedEffect
        val current = onlineCurrentRound ?: return@LaunchedEffect
        if (onlineGameOver || onlineTimerRound != current) return@LaunchedEffect
        while (true) {
            val startMs = onlineRoundStartServerMs ?: break
            val elapsedSec = ((viewModel.serverNowMs() - startMs) / 1000L).toInt()
            val remaining = (60 - elapsedSec).coerceIn(0, 60)
            if (remaining != onlineTimeLeft) onlineTimeLeft = remaining
            if (remaining <= 0) {
                timedOutRounds = timedOutRounds + current
                break
            }
            delay(250)
        }
    }

    val gameOver = if (effectiveMode == GameMode.ONLINE) onlineGameOver else board.round > 3
    val winner: PlayerId? = when {
        effectiveMode == GameMode.ONLINE -> onlineWinner
        !gameOver -> null
        board.scoreOne > board.scoreTwo -> PlayerId.ONE
        board.scoreTwo > board.scoreOne -> PlayerId.TWO
        else -> null
    }
    val displayScoreOne = if (effectiveMode == GameMode.ONLINE) onlineState.scoreOne else board.scoreOne
    val displayScoreTwo = if (effectiveMode == GameMode.ONLINE) onlineState.scoreTwo else board.scoreTwo
    val drawerIsOne = board.round % 2 == 1
    val drawerName = if (drawerIsOne) "$nameOne" else "$nameTwo"
    val guesserName = if (drawerIsOne) "$nameTwo" else "$nameOne"

    LaunchedEffect(gameOver) {
        if (gameOver) {
            viewModel.recordMatch(winner, displayScoreOne, displayScoreTwo)
        }
    }

    LaunchedEffect(board.timerRunning, board.timeLeft, board.roundOver) {
        if (effectiveMode == GameMode.ONLINE) return@LaunchedEffect
        if (board.timerRunning && !board.roundOver && !gameOver && board.timeLeft > 0) {
            delay(1000)
            val newTimeLeft = board.timeLeft - 1
            board = if (newTimeLeft == 0) {
                board.copy(
                    timeLeft = 0,
                    message = context.getString(R.string.games_draw_and_guess_time_up_the_word_was, board.word),
                    roundOver = true,
                )
            } else {
                board.copy(timeLeft = newTimeLeft)
            }
        }
    }

    fun nextRound() {
        board = board.copy(
            round = board.round + 1,
            word = engine.randomWord(),
            strokes = emptyList(),
            currentStroke = null,
            guess = "",
            timeLeft = 60,
            message = "",
            roundOver = false,
            timerRunning = true,
        )
    }

    fun reset() {
        if (effectiveMode == GameMode.ONLINE) {
            onlineSetupSent = false
            onlineTimeLeft = 60
            onlineTimerRound = null
            onlineRoundStartServerMs = null
            onlineCurrentPoints = emptyList()
            timedOutRounds = emptyList()
            board = board.copy(guess = "")
            onlineState = engine.foldOnlineMoves(emptyList(), null)
            viewModel.resetRecorded()
            viewModel.setOnlineTurnMode(true)
            viewModel.startOnlineMatch(onlineRecord())
            return
        }
        // round = 0: nextRound() increments to round 1 (was 1 -> rematch started at round 2).
        board = board.copy(round = 0, scoreOne = 0, scoreTwo = 0)
        nextRound()
        viewModel.resetRecorded()
    }

    fun submitGuess() {
        haptics.tap()
        if (board.roundOver || gameOver) return
        if (engine.isCorrectGuess(board.guess, board.word)) {
            val points = engine.scoreFor(board.timeLeft)
            board = board.copy(
                scoreOne = if (drawerIsOne) board.scoreOne else board.scoreOne + points,
                scoreTwo = if (drawerIsOne) board.scoreTwo + points else board.scoreTwo,
                message = context.getString(R.string.games_draw_and_guess_correct_scores_points, guesserName, points),
                roundOver = true,
                guess = "",
            )
        } else {
            board = board.copy(message = context.getString(R.string.games_draw_and_guess_not_quite_keep_guessing), guess = "")
        }
    }

    fun submitGuessOnline() {
        haptics.tap()
        if (!onlineInputEnabled) return
        val current = onlineCurrentRound ?: return
        if (onlineGameOver) return
        if (board.guess.isBlank()) return
        if (engine.drawerForRound(current) == onlineSlot) return
        viewModel.sendOnlineMove(
            engine.guessJson(current, board.guess.trim(), onlineTimeLeft.coerceIn(0, 60)),
            viewModel.nextOnlineSequence(),
            onlineSlot,
        )
        board = board.copy(guess = "")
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
        effectiveMode == GameMode.ONLINE && onlineMatchSeed == null ->
            stringResource(R.string.games_draw_and_guess_waiting_for_to_start_the_game, nameOne)
        effectiveMode == GameMode.ONLINE && gameOver -> stringResource(R.string.games_game_finished)
        effectiveMode == GameMode.ONLINE -> {
            val current = onlineCurrentRound
            if (current == null) stringResource(R.string.games_game_finished) else {
                val drawer = engine.drawerForRound(current)
                val hasSetup = onlineState.rounds.containsKey(current)
                when {
                    !hasSetup && drawer == onlineSlot -> stringResource(R.string.games_draw_and_guess_round_of_3_you_draw_starting, current + 1)
                    !hasSetup -> stringResource(R.string.games_draw_and_guess_round_of_3_waiting_for_your, current + 1)
                    onlineState.rounds[current]?.solvedBy != null -> stringResource(R.string.games_round_done, current + 1)
                    drawer == onlineSlot -> stringResource(R.string.games_draw_and_guess_round_of_3_you_draw_your, current + 1, onlineTimeLeft)
                    else -> stringResource(R.string.games_draw_and_guess_round_of_3_your_partner_draws, current + 1, onlineTimeLeft)
                }
            }
        }
        gameOver -> stringResource(R.string.games_game_finished)
        board.roundOver -> stringResource(R.string.games_round_done, board.round)
        else -> stringResource(R.string.games_draw_and_guess_round_of_3_draws_guesses_seconds, board.round, drawerName, guesserName, board.timeLeft)
    }

    GameScreenScaffold(
        recordError = recordError,
        onRetryRecord = { viewModel.retryRecordMatch() },
        onDismissRecordError = { viewModel.clearRecordError() },
        title = stringResource(R.string.games_draw_and_guess_draw_and_guess),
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
        subtitle = if (gameOver) {
            stringResource(R.string.games_match_complete)
        } else {
            stringResource(
                R.string.games_draw_round_of,
                if (effectiveMode == GameMode.ONLINE) (onlineCurrentRound ?: 2) + 1 else board.round,
            )
        },
        viewModel = viewModel,
        onRetryOnline = { viewModel.setOnlineTurnMode(true); viewModel.startOnlineMatch(onlineRecord()) },
        onRefresh = { reset() },
        rematchEnabled = gameOver,
        hintTrailing = when {
            effectiveMode == GameMode.ONLINE && !onlineGameOver && onlineCurrentRound != null ->
                "%02d:%02d".format(onlineTimeLeft / 60, onlineTimeLeft % 60)
            effectiveMode != GameMode.ONLINE && !board.roundOver && !gameOver && board.timerRunning ->
                "%02d:%02d".format(board.timeLeft / 60, board.timeLeft % 60)
            else -> null
        },
        // The canvas needs vertical drag gestures: a scrolling parent
        // would steal them. This screen's content fits without scroll.
        contentScrollable = false,
    ) {
        val colors = DuoPlayThemeTokens.colors
        if (effectiveMode == GameMode.ONLINE) {
            val current = onlineCurrentRound
            val matchSeed = onlineMatchSeed
            if (matchSeed == null) {
                Text(stringResource(R.string.draw_guess_waiting_for_the_host_to_start_the_game),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            } else if (current != null) {
                val drawer = engine.drawerForRound(current)
                val iAmDrawer = drawer == onlineSlot
                val roundState = onlineState.rounds[current]
                // The word is shown only to the drawer, never to the guesser.
                if (iAmDrawer) {
                    Text(
                        text = stringResource(R.string.games_draw_and_guess_word_to_draw, roundState?.word ?: engine.wordForRound(matchSeed, current)),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    Text(stringResource(R.string.draw_guess_only_you_should_look_at_the_word),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                } else {
                    Text(stringResource(R.string.draw_guess_guess_the_word_your_partner_is_drawing),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    Text(stringResource(R.string.draw_guess_the_word_is_hidden_from_you_until_you_gu),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                if (iAmDrawer) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        drawPalette(colors).forEachIndexed { index, color ->
                            val brushColourLabel = context.getString(
                                R.string.games_draw_and_guess_brush_colour, index + 1,
                            )
                            androidx.compose.foundation.layout.Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .background(color, androidx.compose.foundation.shape.CircleShape)
                                    .then(
                                        if (board.brushColorArgb == color.toArgb()) {
                                            Modifier.border(
                                                3.dp,
                                                colors.playerOneText,
                                                androidx.compose.foundation.shape.CircleShape,
                                            )
                                        } else Modifier,
                                    )
                                    .clickable(role = Role.RadioButton) {
                                        board = board.copy(brushColorArgb = color.toArgb())
                                    }
                                    .semantics {
                                        contentDescription = brushColourLabel
                                        selected = board.brushColorArgb == color.toArgb()
                                    },
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(4f to stringResource(R.string.games_draw_and_guess_thin), 8f to stringResource(R.string.duo_redesign_medium), 14f to stringResource(R.string.games_draw_and_guess_thick)).forEach { (size, label) ->
                            DuoFilterChip(
                                selected = board.brushSize == size,
                                onClick = { board = board.copy(brushSize = size) },
                                label = label,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
                val onlineStrokes = roundState?.strokes.orEmpty()
                PaperBoardCard {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1.6f)
                            .pointerInput(board.brushColorArgb, board.brushSize, iAmDrawer, current, onlineInputEnabled) {
                            if (!iAmDrawer) return@pointerInput
                            val canvasSize = size
                            detectDragGestures(
                                onDragStart = { offset ->
                                    if (!onlineInputEnabled) return@detectDragGestures
                                    onlineCurrentPoints = listOf(
                                        offset.x / canvasSize.width * 1000f to
                                            offset.y / canvasSize.height * 1000f,
                                    )
                                },
                                onDrag = { change, _ ->
                                    if (!onlineInputEnabled) return@detectDragGestures
                                    onlineCurrentPoints = onlineCurrentPoints + (
                                        change.position.x / canvasSize.width * 1000f to
                                            change.position.y / canvasSize.height * 1000f
                                        )
                                },
                                onDragEnd = {
                                    val points = onlineCurrentPoints
                                    onlineCurrentPoints = emptyList()
                                    if (onlineInputEnabled && points.isNotEmpty() && roundState?.solvedBy == null) {
                                        viewModel.sendOnlineMove(
                                            engine.strokeJson(
                                                current,
                                                DrawAndGuessEngine.DrawOnlineStroke(
                                                    points = points,
                                                    colorArgb = board.brushColorArgb,
                                                    width = board.brushSize,
                                                ),
                                            ),
                                            viewModel.nextOnlineSequence(),
                                            onlineSlot,
                                        )
                                    }
                                },
                            )
                        },
                ) {
                    fun drawOnlineStroke(stroke: DrawAndGuessEngine.DrawOnlineStroke) {
                        if (stroke.points.isEmpty()) return
                        val path = Path()
                        stroke.points.forEachIndexed { index, (x, y) ->
                            val px = x / 1000f * size.width
                            val py = y / 1000f * size.height
                            if (index == 0) path.moveTo(px, py) else path.lineTo(px, py)
                        }
                        drawPath(
                            path,
                            Color(stroke.colorArgb),
                            style = Stroke(width = stroke.width, cap = StrokeCap.Round),
                        )
                    }
                    onlineStrokes.forEach { drawOnlineStroke(it) }
                    if (onlineCurrentPoints.isNotEmpty()) {
                        drawOnlineStroke(
                            DrawAndGuessEngine.DrawOnlineStroke(
                                points = onlineCurrentPoints,
                                colorArgb = board.brushColorArgb,
                                width = board.brushSize,
                            ),
                        )
                    }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                if (roundState != null && roundState.solvedBy == null && !iAmDrawer && !gameOver) {
                    OutlinedTextField(
                        value = board.guess,
                        onValueChange = { board = board.copy(guess = it) },
                        label = { Text(stringResource(R.string.draw_guess_type_your_guess)) },
                        singleLine = true,
                        colors = tokenTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    DuoButton(
                        text = stringResource(R.string.games_draw_and_guess_guess),
                        onClick = { submitGuessOnline() },
                        enabled = board.guess.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (roundState != null && roundState.guesses.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.games_draw_and_guess_guesses, roundState.guesses.joinToString(", ")),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                }
                if (roundState?.solvedBy != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    val solver = if (roundState.solvedBy == PlayerId.ONE) "$nameOne" else "$nameTwo"
                    Text(
                        text = stringResource(R.string.games_draw_and_guess_correct_guessed_and_scored_points, solver, roundState.word, roundState.points),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.playerTwoText,
                    )
                } else if (current in timedOutRounds) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.games_draw_and_guess_time_up_the_word_was, roundState?.word ?: ""),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                }
            }
        } else {
            Text(
                text = stringResource(R.string.games_draw_and_guess_word_to_draw, board.word),
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            Text(stringResource(R.string.draw_guess_only_the_drawer_should_look_at_the_word),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                drawPalette(colors).forEachIndexed { index, color ->
                    val brushColourLabel = context.getString(
                        R.string.games_draw_and_guess_brush_colour, index + 1,
                    )
                    androidx.compose.foundation.layout.Box(
                        modifier = Modifier
                            .size(48.dp)
                            .background(color, androidx.compose.foundation.shape.CircleShape)
                            .then(
                                if (board.brushColorArgb == color.toArgb()) {
                                    Modifier.border(
                                        3.dp,
                                        colors.playerOneText,
                                        androidx.compose.foundation.shape.CircleShape,
                                    )
                                } else Modifier,
                            )
                            .clickable(role = Role.RadioButton) {
                                board = board.copy(brushColorArgb = color.toArgb())
                            }
                            .semantics {
                                contentDescription = brushColourLabel
                                selected = board.brushColorArgb == color.toArgb()
                            },
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            // Brush sizes + Clear do not fit a narrow row at large
            // font scale, so the row scrolls horizontally.
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                listOf(4f to stringResource(R.string.games_draw_and_guess_thin), 8f to stringResource(R.string.duo_redesign_medium), 14f to stringResource(R.string.games_draw_and_guess_thick)).forEach { (size, label) ->
                    DuoFilterChip(
                        selected = board.brushSize == size,
                        onClick = { board = board.copy(brushSize = size) },
                        label = label,
                    )
                }
                DuoButton(
                    text = stringResource(R.string.games_draw_and_guess_clear),
                    onClick = { board = board.copy(strokes = emptyList(), currentStroke = null) },
                    primary = false,
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            PaperBoardCard {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1.6f)
                        .pointerInput(board.brushColorArgb, board.brushSize) {
                        val canvasSize = size
                        detectDragGestures(
                            onDragStart = { offset ->
                                // Points are normalised to 0..1000 (the
                                // online stroke format) so the drawing
                                // survives rotation at any canvas size.
                                board = board.copy(
                                    currentStroke = DrawAndGuessEngine.DrawOnlineStroke(
                                        points = listOf(
                                            offset.x / canvasSize.width * 1000f to
                                                offset.y / canvasSize.height * 1000f,
                                        ),
                                        colorArgb = board.brushColorArgb,
                                        width = board.brushSize,
                                    ),
                                )
                            },
                            onDrag = { change, _ ->
                                val stroke = board.currentStroke ?: return@detectDragGestures
                                board = board.copy(
                                    currentStroke = stroke.copy(
                                        points = stroke.points + (
                                            change.position.x / canvasSize.width * 1000f to
                                                change.position.y / canvasSize.height * 1000f
                                            ),
                                    ),
                                )
                            },
                            onDragEnd = {
                                board.currentStroke?.let { finished ->
                                    board = board.copy(
                                        strokes = board.strokes + finished,
                                        currentStroke = null,
                                    )
                                }
                            },
                        )
                    },
                ) {
                    fun drawLocalStroke(stroke: DrawAndGuessEngine.DrawOnlineStroke) {
                        if (stroke.points.isEmpty()) return
                        val path = Path()
                        stroke.points.forEachIndexed { index, (x, y) ->
                            val px = x / 1000f * size.width
                            val py = y / 1000f * size.height
                            if (index == 0) path.moveTo(px, py) else path.lineTo(px, py)
                        }
                        drawPath(
                            path,
                            Color(stroke.colorArgb),
                            style = Stroke(width = stroke.width, cap = StrokeCap.Round),
                        )
                    }
                    board.strokes.forEach { drawLocalStroke(it) }
                    board.currentStroke?.let { drawLocalStroke(it) }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            if (!board.roundOver && !gameOver) {
                OutlinedTextField(
                    value = board.guess,
                    onValueChange = { board = board.copy(guess = it) },
                    label = { Text(stringResource(R.string.games_draw_and_guess_type_your_guess, guesserName)) },
                    singleLine = true,
                    colors = tokenTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                DuoButton(
                    text = stringResource(R.string.games_draw_and_guess_guess),
                    onClick = { submitGuess() },
                    enabled = board.guess.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (board.message.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(text = board.message, style = MaterialTheme.typography.bodyMedium, color = colors.bodyText)
            }
            if (!board.timerRunning && !board.roundOver && !gameOver) {
                // The countdown restored paused after rotation /
                // process death (see the board declaration).
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.games_draw_and_guess_paused_with_seconds_left, board.timeLeft),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
                Spacer(modifier = Modifier.height(8.dp))
                DuoButton(
                    text = stringResource(R.string.games_draw_and_guess_resume_timer),
                    onClick = { board = board.copy(timerRunning = true) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (board.roundOver && !gameOver) {
                Spacer(modifier = Modifier.height(12.dp))
                DuoButton(text = stringResource(R.string.games_next_round), onClick = { nextRound() }, modifier = Modifier.fillMaxWidth())
            }
        }
        if (gameOver) {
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
                    context.getString(R.string.games_points_line, nameOne, displayScoreOne, displayScoreTwo, nameTwo),
                )
            }
        }
    }
}
