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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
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

private data class DrawStroke(val color: Color, val width: Float, val path: Path)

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
    // Phase 5: settings-gated haptics — off means no vibration anywhere.
    val haptics = rememberGatedHaptics(viewModel.hapticsEnabled)
    val onlineConfigured by viewModel.onlineConfigured.collectAsState()
    val recordError by viewModel.recordError.collectAsState()
    val nameOne by viewModel.playerOneName.collectAsState()
    val nameTwo by viewModel.playerTwoName.collectAsState()
    val engine = remember { DrawAndGuessEngine() }
    var effectiveMode by remember { mutableStateOf(mode) }
    var word by rememberSaveable { mutableStateOf(engine.randomWord()) }
    var strokes by remember { mutableStateOf<List<DrawStroke>>(emptyList()) }
    var currentStroke by remember { mutableStateOf<DrawStroke?>(null) }
    var brushColor by remember { mutableStateOf(Color.Black) }
    var brushSize by rememberSaveable { mutableStateOf(8f) }
    var guess by rememberSaveable { mutableStateOf("") }
    var timeLeft by rememberSaveable { mutableStateOf(60) }
    var round by rememberSaveable { mutableStateOf(1) }
    var scoreOne by rememberSaveable { mutableStateOf(0) }
    var scoreTwo by rememberSaveable { mutableStateOf(0) }
    var message by rememberSaveable { mutableStateOf("") }
    var roundOver by rememberSaveable { mutableStateOf(false) }
    var timerRunning by rememberSaveable { mutableStateOf(true) }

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
    var timedOutRounds by remember { mutableStateOf<Set<Int>>(emptySet()) }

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
    val onlineMatchSeed: Long? = remember(onlineMoves) {
        onlineMoves.mapNotNull { OnlineSetup.parseSetupJson(it.moveJson)?.seed }.firstOrNull()
    }

    // Replay from fresh: rebuild the shared state from the whole
    // ordered move list whenever it changes. This also handles
    // rejoining a match the partner already started.
    LaunchedEffect(onlineMoves, onlineMatchSeed) {
        if (effectiveMode == GameMode.ONLINE) {
            onlineState = engine.foldOnlineMoves(onlineMoves.map { it.moveJson }, onlineMatchSeed)
        }
    }

    // The host sends the match setup envelope (sequence 0) once the
    // match exists.
    LaunchedEffect(onlineMoves, onlineSlot, onlineConnection, onlineMatchId) {
        val matchId = onlineMatchId ?: return@LaunchedEffect
        if (effectiveMode == GameMode.ONLINE && !onlineSetupSent &&
            onlineConnection != OnlineConnectionState.OFFLINE &&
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
        if (onlineConnection == OnlineConnectionState.OFFLINE) return@LaunchedEffect
        if (engine.drawerForRound(current) != onlineSlot) return@LaunchedEffect
        if (onlineState.rounds.containsKey(current)) return@LaunchedEffect
        viewModel.sendOnlineMove(
            engine.roundSetupJson(current, engine.wordForRound(seed, current)),
            viewModel.nextOnlineSequence(),
            onlineSlot,
        )
    }

    // Online timer: 60 seconds from the current round's setup. Resets
    // when the round changes.
    LaunchedEffect(onlineCurrentRound) {
        onlineTimeLeft = 60
    }
    LaunchedEffect(onlineCurrentRound, onlineTimeLeft, onlineState) {
        if (effectiveMode != GameMode.ONLINE) return@LaunchedEffect
        val current = onlineCurrentRound ?: return@LaunchedEffect
        if (onlineGameOver) return@LaunchedEffect
        if (!onlineState.rounds.containsKey(current)) return@LaunchedEffect
        if (onlineTimeLeft <= 0) return@LaunchedEffect
        delay(1000)
        onlineTimeLeft--
        if (onlineTimeLeft == 0) {
            timedOutRounds = timedOutRounds + current
        }
    }

    val gameOver = if (effectiveMode == GameMode.ONLINE) onlineGameOver else round > 3
    val winner: PlayerId? = when {
        effectiveMode == GameMode.ONLINE -> onlineWinner
        !gameOver -> null
        scoreOne > scoreTwo -> PlayerId.ONE
        scoreTwo > scoreOne -> PlayerId.TWO
        else -> null
    }
    val displayScoreOne = if (effectiveMode == GameMode.ONLINE) onlineState.scoreOne else scoreOne
    val displayScoreTwo = if (effectiveMode == GameMode.ONLINE) onlineState.scoreTwo else scoreTwo
    val drawerIsOne = round % 2 == 1
    val drawerName = if (drawerIsOne) "$nameOne" else "$nameTwo"
    val guesserName = if (drawerIsOne) "$nameTwo" else "$nameOne"

    LaunchedEffect(gameOver) {
        if (gameOver) {
            viewModel.recordMatch(winner, displayScoreOne, displayScoreTwo)
        }
    }

    LaunchedEffect(timerRunning, timeLeft, roundOver) {
        if (effectiveMode == GameMode.ONLINE) return@LaunchedEffect
        if (timerRunning && !roundOver && !gameOver && timeLeft > 0) {
            delay(1000)
            timeLeft--
            if (timeLeft == 0) {
                message = "Time up. The word was $word."
                roundOver = true
            }
        }
    }

    fun nextRound() {
        round++
        word = engine.randomWord()
        strokes = emptyList()
        currentStroke = null
        guess = ""
        timeLeft = 60
        message = ""
        roundOver = false
        timerRunning = true
    }

    fun reset() {
        if (effectiveMode == GameMode.ONLINE) {
            onlineSetupSent = false
            onlineTimeLeft = 60
            onlineCurrentPoints = emptyList()
            timedOutRounds = emptySet()
            guess = ""
            onlineState = engine.foldOnlineMoves(emptyList(), null)
            viewModel.resetRecorded()
            viewModel.setOnlineTurnMode(true)
            viewModel.startOnlineMatch(onlineRecord())
            return
        }
        round = 1
        scoreOne = 0
        scoreTwo = 0
        nextRound()
        viewModel.resetRecorded()
    }

    fun submitGuess() {
        haptics.tap()
        if (roundOver || gameOver) return
        if (engine.isCorrectGuess(guess, word)) {
            val points = engine.scoreFor(timeLeft)
            if (drawerIsOne) scoreTwo += points else scoreOne += points
            message = "Correct! $guesserName scores $points points."
            roundOver = true
        } else {
            message = "Not quite. Keep guessing."
        }
        guess = ""
    }

    fun submitGuessOnline() {
        haptics.tap()
        val current = onlineCurrentRound ?: return
        if (onlineGameOver) return
        if (guess.isBlank()) return
        if (engine.drawerForRound(current) == onlineSlot) return
        viewModel.sendOnlineMove(
            engine.guessJson(current, guess.trim(), onlineTimeLeft.coerceIn(0, 60)),
            viewModel.nextOnlineSequence(),
            onlineSlot,
        )
        guess = ""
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
            "Waiting for $nameOne to start the game"
        effectiveMode == GameMode.ONLINE && gameOver -> "Game finished"
        effectiveMode == GameMode.ONLINE -> {
            val current = onlineCurrentRound
            if (current == null) "Game finished" else {
                val drawer = engine.drawerForRound(current)
                val hasSetup = onlineState.rounds.containsKey(current)
                when {
                    !hasSetup && drawer == onlineSlot -> "Round ${current + 1} of 3. You draw - starting the round."
                    !hasSetup -> "Round ${current + 1} of 3. Waiting for your partner to start the round."
                    onlineState.rounds[current]?.solvedBy != null -> "Round ${current + 1} done."
                    drawer == onlineSlot -> "Round ${current + 1} of 3. You draw, your partner guesses. $onlineTimeLeft seconds left."
                    else -> "Round ${current + 1} of 3. Your partner draws, you guess. $onlineTimeLeft seconds left."
                }
            }
        }
        gameOver -> "Game finished"
        roundOver -> "Round $round done."
        else -> "Round $round of 3. $drawerName draws, $guesserName guesses. $timeLeft seconds left."
    }

    GameScreenScaffold(
        recordError = recordError,
        onRetryRecord = { viewModel.retryRecordMatch() },
        onDismissRecordError = { viewModel.clearRecordError() },
        title = "Draw and Guess",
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
                if (effectiveMode == GameMode.ONLINE) (onlineCurrentRound ?: 2) + 1 else round,
            )
        },
        onlineConnection = onlineConnection,
        onRefresh = { reset() },
        rematchEnabled = gameOver,
        hintTrailing = when {
            effectiveMode == GameMode.ONLINE && !onlineGameOver && onlineCurrentRound != null ->
                "%02d:%02d".format(onlineTimeLeft / 60, onlineTimeLeft % 60)
            effectiveMode != GameMode.ONLINE && !roundOver && !gameOver && timerRunning ->
                "%02d:%02d".format(timeLeft / 60, timeLeft % 60)
            else -> null
        },
        // The canvas needs vertical drag gestures: a scrolling parent
        // would steal them. This screen's content fits without scroll.
        contentScrollable = false,
    ) {
        val colors = DuoPlayThemeTokens.colors
        if (effectiveMode == GameMode.ONLINE) {
            val current = onlineCurrentRound
            if (onlineMatchSeed == null) {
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
                        text = "Word to draw: ${roundState?.word ?: engine.wordForRound(onlineMatchSeed, current)}",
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
                        drawPalette(colors).forEach { color ->
                            androidx.compose.foundation.layout.Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .background(color, androidx.compose.foundation.shape.CircleShape)
                                    .then(
                                        if (brushColor == color) {
                                            Modifier.border(
                                                3.dp,
                                                colors.playerOneText,
                                                androidx.compose.foundation.shape.CircleShape,
                                            )
                                        } else Modifier,
                                    )
                                    .clickable { brushColor = color },
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(4f to "Thin", 8f to "Medium", 14f to "Thick").forEach { (size, label) ->
                            DuoFilterChip(
                                selected = brushSize == size,
                                onClick = { brushSize = size },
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
                            .pointerInput(brushColor, brushSize, iAmDrawer, current) {
                            if (!iAmDrawer) return@pointerInput
                            val canvasSize = size
                            detectDragGestures(
                                onDragStart = { offset ->
                                    onlineCurrentPoints = listOf(
                                        offset.x / canvasSize.width * 1000f to
                                            offset.y / canvasSize.height * 1000f,
                                    )
                                },
                                onDrag = { change, _ ->
                                    onlineCurrentPoints = onlineCurrentPoints + (
                                        change.position.x / canvasSize.width * 1000f to
                                            change.position.y / canvasSize.height * 1000f
                                        )
                                },
                                onDragEnd = {
                                    val points = onlineCurrentPoints
                                    onlineCurrentPoints = emptyList()
                                    if (points.isNotEmpty() && roundState?.solvedBy == null) {
                                        viewModel.sendOnlineMove(
                                            engine.strokeJson(
                                                current,
                                                DrawAndGuessEngine.DrawOnlineStroke(
                                                    points = points,
                                                    colorArgb = brushColor.toArgb(),
                                                    width = brushSize,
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
                                colorArgb = brushColor.toArgb(),
                                width = brushSize,
                            ),
                        )
                    }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                if (roundState != null && roundState.solvedBy == null && !iAmDrawer && !gameOver) {
                    OutlinedTextField(
                        value = guess,
                        onValueChange = { guess = it },
                        label = { Text(stringResource(R.string.draw_guess_type_your_guess)) },
                        singleLine = true,
                        colors = tokenTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    DuoButton(
                        text = "Guess",
                        onClick = { submitGuessOnline() },
                        enabled = guess.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (roundState != null && roundState.guesses.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Guesses: ${roundState.guesses.joinToString(", ")}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                }
                if (roundState?.solvedBy != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    val solver = if (roundState.solvedBy == PlayerId.ONE) "$nameOne" else "$nameTwo"
                    Text(
                        text = "Correct! $solver guessed \"${roundState.word}\" and scored ${roundState.points} points.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.playerTwoText,
                    )
                } else if (current in timedOutRounds) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Time up. The word was ${roundState?.word ?: ""}.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.bodyText,
                    )
                }
            }
        } else {
            Text(
                text = "Word to draw: $word",
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            Text(stringResource(R.string.draw_guess_only_the_drawer_should_look_at_the_word),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                drawPalette(colors).forEach { color ->
                    androidx.compose.foundation.layout.Box(
                        modifier = Modifier
                            .size(40.dp)
                            .background(color, androidx.compose.foundation.shape.CircleShape)
                            .then(
                                if (brushColor == color) {
                                    Modifier.border(
                                        3.dp,
                                        colors.playerOneText,
                                        androidx.compose.foundation.shape.CircleShape,
                                    )
                                } else Modifier,
                            )
                            .clickable { brushColor = color },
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
                listOf(4f to "Thin", 8f to "Medium", 14f to "Thick").forEach { (size, label) ->
                    DuoFilterChip(
                        selected = brushSize == size,
                        onClick = { brushSize = size },
                        label = label,
                    )
                }
                DuoButton(
                    text = "Clear",
                    onClick = { strokes = emptyList(); currentStroke = null },
                    primary = false,
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            PaperBoardCard {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1.6f)
                        .pointerInput(brushColor, brushSize) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                currentStroke = DrawStroke(brushColor, brushSize, Path().apply { moveTo(offset.x, offset.y) })
                            },
                            onDrag = { change, _ ->
                                val stroke = currentStroke ?: return@detectDragGestures
                                stroke.path.lineTo(change.position.x, change.position.y)
                                currentStroke = stroke.copy(path = stroke.path)
                            },
                            onDragEnd = {
                                currentStroke?.let { strokes = strokes + it }
                                currentStroke = null
                            },
                        )
                    },
                ) {
                    strokes.forEach { stroke ->
                        drawPath(stroke.path, stroke.color, style = Stroke(width = stroke.width, cap = StrokeCap.Round))
                    }
                    currentStroke?.let { stroke ->
                        drawPath(stroke.path, stroke.color, style = Stroke(width = stroke.width, cap = StrokeCap.Round))
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            if (!roundOver && !gameOver) {
                OutlinedTextField(
                    value = guess,
                    onValueChange = { guess = it },
                    label = { Text("$guesserName: type your guess") },
                    singleLine = true,
                    colors = tokenTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(8.dp))
                DuoButton(
                    text = "Guess",
                    onClick = { submitGuess() },
                    enabled = guess.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (message.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(text = message, style = MaterialTheme.typography.bodyMedium, color = colors.bodyText)
            }
            if (roundOver && !gameOver) {
                Spacer(modifier = Modifier.height(12.dp))
                DuoButton(text = "Next round", onClick = { nextRound() }, modifier = Modifier.fillMaxWidth())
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
                    "Points: $nameOne $displayScoreOne - $displayScoreTwo $nameTwo.",
                )
            }
        }
    }
}
