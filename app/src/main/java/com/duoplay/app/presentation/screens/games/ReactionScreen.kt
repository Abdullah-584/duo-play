package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.clickable
import androidx.compose.ui.res.stringResource
import com.duoplay.app.R
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.domain.engine.OnlineSetup
import com.duoplay.app.domain.engine.ReactionEngine
import com.duoplay.app.domain.engine.ReactionEngine.Companion.ONLINE_ROUNDS
import com.duoplay.app.domain.engine.ReactionPhase
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.presentation.viewmodel.GameViewModel
import com.duoplay.app.presentation.components.markColorOn
import com.duoplay.app.presentation.components.rememberGatedHaptics
import com.duoplay.app.presentation.viewmodel.OnlineConnectionState
import kotlinx.coroutines.delay
import java.util.UUID
import kotlin.random.Random

/**
 * Reaction Race, best of 7. Each round both players take a turn: wait for
 * green, then tap as fast as you can. Tapping before green is a false start
 * and loses the round. The faster tap wins the round; the series winner
 * comes from engine.seriesWinner.
 *
 * Online play (simultaneous / shared-state, no turns): the host
 * (player ONE) sends the match setup envelope as sequence 0, then one
 * "go" move per round ({"type":"go","round":R,"delayMs":D}). Both devices
 * show green when that move arrives, each waiting the same delayMs, and
 * each device measures its own tap time from its own green display.
 * Green timing is approximate, not millisecond-perfect: network latency
 * makes the two green times differ by a small amount, so this is an
 * approximate race. Each player sends one tap per round
 * ({"type":"tap","round":R,"ms":243} or ms -1 for a too-early tap, which
 * counts as no valid tap). Taps feed a SimultaneousSync collector keyed
 * by round; when both taps resolve, the round winner is
 * engine.roundWinner(msOne, msTwo) on both devices. A too-early tap by
 * one player alone does not end the round for the other. The shared
 * state is rebuilt from scratch on every onlineMoves change by
 * replaying the whole ordered move list from a fresh state, never by
 * applying a move onto the current state.
 */
@Composable
fun ReactionScreen(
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
    val session = viewModel.session
    val engine = remember { ReactionEngine() }
    val onlineConfigured by viewModel.onlineConfigured.collectAsState()
    val recordError by viewModel.recordError.collectAsState()
    val nameOne by viewModel.playerOneName.collectAsState()
    val nameTwo by viewModel.playerTwoName.collectAsState()
    var effectiveMode by remember { mutableStateOf(mode) }
    var phase by remember { mutableStateOf(ReactionPhase.WAITING) }
    var roundWinners by remember { mutableStateOf<List<PlayerId?>>(emptyList()) }
    var scoreOne by rememberSaveable { mutableStateOf(0) }
    var scoreTwo by rememberSaveable { mutableStateOf(0) }
    var attemptPlayer by remember { mutableStateOf(PlayerId.ONE) }
    var timeOneMs by rememberSaveable { mutableStateOf<Long?>(null) }
    var timeTwoMs by rememberSaveable { mutableStateOf<Long?>(null) }
    var lastTimeMs by rememberSaveable { mutableStateOf<Long?>(null) }
    var goAtMs by rememberSaveable { mutableStateOf(0L) }
    var message by rememberSaveable { mutableStateOf("Tap Start to begin round 1.") }
    var botPlaying by rememberSaveable { mutableStateOf(false) }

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
    var onlinePhase by remember { mutableStateOf(ReactionPhase.WAITING) }
    var onlineGoAtMs by rememberSaveable { mutableStateOf(0L) }
    var onlineGoHandledRound by rememberSaveable { mutableStateOf(-1) }
    var onlineLastTimeMs by rememberSaveable { mutableStateOf<Long?>(null) }
    var onlineMessage by rememberSaveable { mutableStateOf("Waiting for $nameOne to start the race.") }
    var onlineReportedRound by rememberSaveable { mutableStateOf(-1) }

    // The record is only a template (pair + game): its id is ignored
    // — the server returns the real match id (see GameViewModel).
    fun onlineRecord(): MatchRecord = MatchRecord(
        id = UUID.randomUUID().toString(),
        pairId = "local",
        gameType = GameType.REACTION_RACE,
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

    val onlineCurrentRound = onlineState.currentRound
    val onlineSeriesOver = onlineState.isOver
    val onlineSeriesWinner = onlineState.seriesWinner

    // The host sends one "go" per round, only after the previous round
    // resolved, with the deterministic delay for the round.
    LaunchedEffect(onlineState, onlineCurrentRound, onlineSlot, onlineConnection) {
        val current = onlineCurrentRound ?: return@LaunchedEffect
        val seed = onlineMatchSeed ?: return@LaunchedEffect
        if (effectiveMode != GameMode.ONLINE) return@LaunchedEffect
        if (onlineConnection == OnlineConnectionState.OFFLINE) return@LaunchedEffect
        if (onlineSlot != PlayerId.ONE) return@LaunchedEffect
        if (onlineState.goDelays.containsKey(current)) return@LaunchedEffect
        viewModel.sendOnlineMove(
            engine.goJson(current, engine.delayForRound(seed, current)),
            viewModel.nextOnlineSequence(),
            PlayerId.ONE,
        )
    }

    // When the "go" for the current round arrives, wait its delay and
    // then show green. This effect is keyed only on the round and on
    // whether its go has arrived, so later moves (for example the
    // partner's tap) cannot restart the wait. Each device shows green
    // from its own clock, so the two green times differ by network
    // latency: the race is approximate, not millisecond-perfect.
    LaunchedEffect(onlineCurrentRound, onlineState.goDelays.containsKey(onlineCurrentRound ?: -1)) {
        val current = onlineCurrentRound ?: return@LaunchedEffect
        if (effectiveMode != GameMode.ONLINE) return@LaunchedEffect
        val delayMs = onlineState.goDelays[current] ?: return@LaunchedEffect
        if (onlineGoHandledRound == current) return@LaunchedEffect
        onlineGoHandledRound = current
        onlinePhase = ReactionPhase.READY
        onlineMessage = "Wait for green, then tap as fast as you can."
        delay(delayMs)
        onlineGoAtMs = System.currentTimeMillis()
        onlinePhase = ReactionPhase.GO
    }

    // A new round resets the pad to waiting.
    LaunchedEffect(onlineCurrentRound) {
        if (onlineCurrentRound != null && onlineGoHandledRound != onlineCurrentRound) {
            onlinePhase = ReactionPhase.WAITING
        }
    }

    // Report each resolved round once, from the folded state. The
    // guard keeps a tap's "Waiting for your partner's tap" message
    // from being overwritten by the previous round's result.
    LaunchedEffect(onlineState) {
        if (effectiveMode != GameMode.ONLINE) return@LaunchedEffect
        val lastResolved = onlineState.roundWinners.keys.maxOrNull() ?: return@LaunchedEffect
        if (lastResolved == onlineReportedRound) return@LaunchedEffect
        onlineReportedRound = lastResolved
        val winner = onlineState.roundWinners[lastResolved]
        onlineMessage = when (winner) {
            PlayerId.ONE -> "$nameOne takes round ${lastResolved + 1}."
            PlayerId.TWO -> "$nameTwo takes round ${lastResolved + 1}."
            null -> "Round ${lastResolved + 1} drawn - both too early or equal."
        }
    }

    val seriesWinner = engine.seriesWinner(roundWinners)
    val seriesOver = if (effectiveMode == GameMode.ONLINE) {
        onlineSeriesOver
    } else {
        roundWinners.size >= session.bestOf && seriesWinner != null ||
            scoreOne >= 4 || scoreTwo >= 4
    }
    val displaySeriesWinner = if (effectiveMode == GameMode.ONLINE) onlineSeriesWinner else seriesWinner
    val displayScoreOne = if (effectiveMode == GameMode.ONLINE) onlineState.scoreOne else scoreOne
    val displayScoreTwo = if (effectiveMode == GameMode.ONLINE) onlineState.scoreTwo else scoreTwo

    LaunchedEffect(seriesOver) {
        if (seriesOver) {
            viewModel.recordMatch(displaySeriesWinner, displayScoreOne, displayScoreTwo)
        }
    }

    // Random wait, then green.
    LaunchedEffect(phase) {
        if (effectiveMode == GameMode.ONLINE) return@LaunchedEffect
        if (phase == ReactionPhase.READY) {
            delay(Random.nextLong(1000, 4000))
            if (phase == ReactionPhase.READY) {
                goAtMs = System.currentTimeMillis()
                phase = ReactionPhase.GO
            }
        }
    }

    fun finishRound() {
        val one = timeOneMs
        val two = timeTwoMs
        val roundWinner: PlayerId? = when {
            one != null && two != null -> if (one < two) PlayerId.ONE else PlayerId.TWO
            one != null -> PlayerId.ONE
            two != null -> PlayerId.TWO
            else -> null
        }
        roundWinners = roundWinners + roundWinner
        if (roundWinner == PlayerId.ONE) scoreOne++ else if (roundWinner == PlayerId.TWO) scoreTwo++
        message = when {
            one != null && two != null -> "$nameOne: ${one}ms, $nameTwo: ${two}ms. " +
                if (roundWinner == PlayerId.ONE) "$nameOne takes the round." else "$nameTwo takes the round."
            one != null -> "$nameOne: ${one}ms. $nameTwo false-started."
            two != null -> "$nameTwo: ${two}ms. $nameOne false-started."
            else -> "Both false-started. No winner this round."
        }
        timeOneMs = null
        timeTwoMs = null
        attemptPlayer = PlayerId.ONE
        phase = ReactionPhase.DONE
    }

    // Bot takes its attempt after Player One.
    LaunchedEffect(attemptPlayer, phase, effectiveMode) {
        if (effectiveMode == GameMode.BOT && attemptPlayer == PlayerId.TWO && phase == ReactionPhase.WAITING && !seriesOver) {
            botPlaying = true
            delay(900)
            val botMs = Random.nextLong(200, 480)
            timeTwoMs = botMs
            lastTimeMs = botMs
            finishRound()
            botPlaying = false
        }
    }

    fun startAttempt() {
        phase = ReactionPhase.READY
        message = "Wait for green, then tap as fast as you can."
    }

    fun onTap() {
        haptics.tap()
        when (phase) {
            ReactionPhase.WAITING -> startAttempt()
            ReactionPhase.READY -> {
                // Too early.
                phase = ReactionPhase.TOO_EARLY
                message = "${if (attemptPlayer == PlayerId.ONE) nameOne else nameTwo} tapped too early."
                if (attemptPlayer == PlayerId.ONE) {
                    if (effectiveMode == GameMode.BOT) {
                        timeTwoMs = Random.nextLong(200, 480)
                        finishRound()
                    } else {
                        attemptPlayer = PlayerId.TWO
                        phase = ReactionPhase.WAITING
                        message = "$nameOne false-started. $nameTwo: tap Start when ready."
                    }
                } else {
                    finishRound()
                }
            }
            ReactionPhase.GO -> {
                val ms = System.currentTimeMillis() - goAtMs
                lastTimeMs = ms
                if (attemptPlayer == PlayerId.ONE) {
                    timeOneMs = ms
                    if (effectiveMode == GameMode.BOT) {
                        attemptPlayer = PlayerId.TWO
                        phase = ReactionPhase.WAITING
                        message = "$nameOne: ${ms}ms. Bot is up next."
                    } else {
                        attemptPlayer = PlayerId.TWO
                        phase = ReactionPhase.WAITING
                        message = "$nameOne: ${ms}ms. $nameTwo: tap Start when ready."
                    }
                } else {
                    timeTwoMs = ms
                    finishRound()
                }
            }
            ReactionPhase.TOO_EARLY, ReactionPhase.DONE -> {
                if (phase == ReactionPhase.DONE && !seriesOver) {
                    phase = ReactionPhase.WAITING
                    message = "Tap Start to begin round ${roundWinners.size + 1}."
                }
            }
        }
    }

    fun onTapOnline() {
        haptics.tap()
        val current = onlineCurrentRound ?: return
        if (seriesOver) return
        if (onlineState.tappedPlayers[current].orEmpty().contains(onlineSlot)) return
        when (onlinePhase) {
            ReactionPhase.GO -> {
                val ms = System.currentTimeMillis() - onlineGoAtMs
                onlineLastTimeMs = ms
                viewModel.sendOnlineMove(
                    engine.tapJson(current, ms, onlineSlot),
                    viewModel.nextOnlineSequence(),
                    onlineSlot,
                )
                onlinePhase = ReactionPhase.DONE
                onlineMessage = "Waiting for your partner's tap."
            }
            ReactionPhase.READY -> {
                // Too early: counts as no valid tap for this round, and
                // does not end the round for the partner.
                viewModel.sendOnlineMove(
                    engine.tapJson(current, -1, onlineSlot),
                    viewModel.nextOnlineSequence(),
                    onlineSlot,
                )
                onlinePhase = ReactionPhase.DONE
                onlineMessage = "Too early. Waiting for your partner's tap."
            }
            else -> Unit
        }
    }

    fun reset() {
        if (effectiveMode == GameMode.ONLINE) {
            onlineSetupSent = false
            onlinePhase = ReactionPhase.WAITING
            onlineGoHandledRound = -1
            onlineLastTimeMs = null
            onlineMessage = "Waiting for $nameOne to start the race."
            onlineReportedRound = -1
            onlineState = engine.foldOnlineMoves(emptyList(), null)
            viewModel.resetRecorded()
            viewModel.setOnlineTurnMode(true)
            viewModel.startOnlineMatch(onlineRecord())
            return
        }
        roundWinners = emptyList()
        scoreOne = 0
        scoreTwo = 0
        attemptPlayer = PlayerId.ONE
        timeOneMs = null
        timeTwoMs = null
        lastTimeMs = null
        phase = ReactionPhase.WAITING
        message = "Tap Start to begin round 1."
        viewModel.resetRecorded()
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
            "Waiting for $nameOne to start the race"
        effectiveMode == GameMode.ONLINE && seriesOver -> "Race finished"
        effectiveMode == GameMode.ONLINE ->
            "Round ${(onlineCurrentRound ?: ONLINE_ROUNDS - 1) + 1} of 7 - first to 4 wins"
        seriesOver -> "Race finished"
        attemptPlayer == PlayerId.ONE -> "$nameOne's attempt - round ${roundWinners.size + 1}"
        else -> if (effectiveMode == GameMode.BOT) "Bot's attempt" else "$nameTwo's attempt - round ${roundWinners.size + 1}"
    }

    GameScreenScaffold(
        recordError = recordError,
        onRetryRecord = { viewModel.retryRecordMatch() },
        onDismissRecordError = { viewModel.clearRecordError() },
        title = "Reaction Race",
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
            seriesOver -> stringResource(R.string.games_race_finished)
            effectiveMode == GameMode.ONLINE -> stringResource(
                R.string.games_reaction_round_of,
                (onlineCurrentRound ?: ONLINE_ROUNDS - 1) + 1,
            )
            else -> stringResource(R.string.games_reaction_round_of, roundWinners.size + 1)
        },
        onlineConnection = onlineConnection,
        onRefresh = { reset() },
        rematchEnabled = seriesOver,
    ) {
        val colors = DuoPlayThemeTokens.colors
        // The pad IS the board: a paper-shaped card whose fill is the
        // state — teal for GO, coral for a false start, line while
        // waiting. The whole pad is the tap target (a reaction pad
        // should not make you hunt for a small button), and the label
        // is drawn in the readable mark colour for that fill.
        if (effectiveMode == GameMode.ONLINE) {
            val padColor = when (onlinePhase) {
                ReactionPhase.GO -> colors.playerTwo
                ReactionPhase.TOO_EARLY -> colors.playerOne
                else -> colors.line
            }
            val padLabelColor = if (onlinePhase == ReactionPhase.GO ||
                onlinePhase == ReactionPhase.TOO_EARLY
            ) {
                markColorOn(padColor)
            } else {
                colors.ink
            }
            val iTapped = onlineCurrentRound?.let {
                onlineState.tappedPlayers[it].orEmpty().contains(onlineSlot)
            } ?: false
            Card(
                shape = DuoPlayShapes.sheet,
                colors = CardDefaults.cardColors(containerColor = padColor),
                elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1.2f)
                        .clickable(
                            enabled = !seriesOver && onlineMatchSeed != null &&
                                (onlinePhase == ReactionPhase.GO || onlinePhase == ReactionPhase.READY) && !iTapped,
                            onClick = { onTapOnline() },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = when (onlinePhase) {
                            ReactionPhase.WAITING -> "Wait for green"
                            ReactionPhase.READY -> "Wait for green"
                            ReactionPhase.GO -> "Tap now"
                            ReactionPhase.TOO_EARLY -> "Too early"
                            ReactionPhase.DONE -> "Waiting for partner"
                        },
                        style = MaterialTheme.typography.headlineMedium,
                        color = padLabelColor,
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(text = onlineMessage, style = MaterialTheme.typography.bodyLarge, color = colors.ink)
            onlineLastTimeMs?.let { ms ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(text = "Last reaction: ${ms}ms", style = MaterialTheme.typography.titleMedium, color = colors.ink)
            }
            Text(
                text = "Rounds won: $nameOne $displayScoreOne - $displayScoreTwo $nameTwo. First to 4 wins.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
            Text(stringResource(R.string.reaction_each_device_shows_green_from_its_own_clo),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
        } else {
            val padColor = when (phase) {
                ReactionPhase.GO -> colors.playerTwo
                ReactionPhase.TOO_EARLY -> colors.playerOne
                else -> colors.line
            }
            val padLabelColor = if (phase == ReactionPhase.GO ||
                phase == ReactionPhase.TOO_EARLY
            ) {
                markColorOn(padColor)
            } else {
                colors.ink
            }
            Card(
                shape = DuoPlayShapes.sheet,
                colors = CardDefaults.cardColors(containerColor = padColor),
                elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1.2f)
                        .clickable(
                            enabled = !botPlaying && !seriesOver,
                            onClick = { onTap() },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = when (phase) {
                            ReactionPhase.WAITING -> "Start"
                            ReactionPhase.READY -> "Wait for green"
                            ReactionPhase.GO -> "Tap now"
                            ReactionPhase.TOO_EARLY -> "Too early"
                            ReactionPhase.DONE -> "Next round"
                        },
                        style = MaterialTheme.typography.headlineMedium,
                        color = padLabelColor,
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(text = message, style = MaterialTheme.typography.bodyLarge, color = colors.ink)
            lastTimeMs?.let { ms ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(text = "Last reaction: ${ms}ms", style = MaterialTheme.typography.titleMedium, color = colors.ink)
            }
            Text(
                text = "Rounds won: $nameOne $scoreOne - $scoreTwo $nameTwo. First to 4 wins.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
        }
        if (seriesOver) {
            // Phase 6: the game ends on the full-screen result, not a
            // dialog. Fires once per finished game (LaunchedEffect
            // keyed on Unit inside the game-over branch).
            LaunchedEffect(Unit) {
                // A rematch return restores the finished board:
                // the result is already shown, so do not navigate again.
                if (rematchRequested) return@LaunchedEffect
                onGameOver(
                    displaySeriesWinner,
                    displayScoreOne,
                    displayScoreTwo,
                    "Rounds: $nameOne $displayScoreOne - $displayScoreTwo $nameTwo.",
                )
            }
        }
    }
}
