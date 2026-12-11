package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.duoplay.app.presentation.viewmodel.GameViewModel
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
) {
    val session = viewModel.session
    val engine = remember { ReactionEngine() }
    val onlineConfigured by viewModel.onlineConfigured.collectAsState()
    var effectiveMode by remember { mutableStateOf(mode) }
    var phase by remember { mutableStateOf(ReactionPhase.WAITING) }
    var roundWinners by remember { mutableStateOf<List<PlayerId?>>(emptyList()) }
    var scoreOne by remember { mutableStateOf(0) }
    var scoreTwo by remember { mutableStateOf(0) }
    var attemptPlayer by remember { mutableStateOf(PlayerId.ONE) }
    var timeOneMs by remember { mutableStateOf<Long?>(null) }
    var timeTwoMs by remember { mutableStateOf<Long?>(null) }
    var lastTimeMs by remember { mutableStateOf<Long?>(null) }
    var goAtMs by remember { mutableStateOf(0L) }
    var message by remember { mutableStateOf("Tap Start to begin round 1.") }
    var botPlaying by remember { mutableStateOf(false) }

    // Live online play: replay the whole ordered move list from a
    // fresh state on every change (see the engine foldOnlineMoves).
    val onlineMoves by viewModel.onlineMoves.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    val onlineConnection by viewModel.onlineConnection.collectAsState()
    var onlineMatchId by remember { mutableStateOf(UUID.randomUUID().toString()) }
    var onlineState by remember { mutableStateOf(engine.foldOnlineMoves(emptyList(), null)) }
    var onlineSetupSent by remember { mutableStateOf(false) }
    var onlinePhase by remember { mutableStateOf(ReactionPhase.WAITING) }
    var onlineGoAtMs by remember { mutableStateOf(0L) }
    var onlineGoHandledRound by remember { mutableStateOf(-1) }
    var onlineLastTimeMs by remember { mutableStateOf<Long?>(null) }
    var onlineMessage by remember { mutableStateOf("Waiting for Player One to start the race.") }
    var onlineReportedRound by remember { mutableStateOf(-1) }

    fun onlineRecord(): MatchRecord = MatchRecord(
        id = onlineMatchId,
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
    LaunchedEffect(onlineMoves, onlineSlot, onlineConnection) {
        if (effectiveMode == GameMode.ONLINE && !onlineSetupSent &&
            onlineConnection != OnlineConnectionState.OFFLINE &&
            onlineSlot == PlayerId.ONE && onlineMatchSeed == null
        ) {
            viewModel.sendOnlineMove(
                OnlineSetup.buildSetupJsonForMatch(onlineMatchId),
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
            PlayerId.ONE -> "Player One takes round ${lastResolved + 1}."
            PlayerId.TWO -> "Player Two takes round ${lastResolved + 1}."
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

    // Declared before the bot effect below, which calls it.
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
            one != null && two != null -> "Player One: ${one}ms, Player Two: ${two}ms. " +
                if (roundWinner == PlayerId.ONE) "Player One takes the round." else "Player Two takes the round."
            one != null -> "Player One: ${one}ms. Player Two false-started."
            two != null -> "Player Two: ${two}ms. Player One false-started."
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
        when (phase) {
            ReactionPhase.WAITING -> startAttempt()
            ReactionPhase.READY -> {
                // Too early.
                phase = ReactionPhase.TOO_EARLY
                message = "${if (attemptPlayer == PlayerId.ONE) "Player One" else "Player Two"} tapped too early."
                if (attemptPlayer == PlayerId.ONE) {
                    if (effectiveMode == GameMode.BOT) {
                        timeTwoMs = Random.nextLong(200, 480)
                        finishRound()
                    } else {
                        attemptPlayer = PlayerId.TWO
                        phase = ReactionPhase.WAITING
                        message = "Player One false-started. Player Two: tap Start when ready."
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
                        message = "Player One: ${ms}ms. Bot is up next."
                    } else {
                        attemptPlayer = PlayerId.TWO
                        phase = ReactionPhase.WAITING
                        message = "Player One: ${ms}ms. Player Two: tap Start when ready."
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
            onlineMatchId = UUID.randomUUID().toString()
            onlineSetupSent = false
            onlinePhase = ReactionPhase.WAITING
            onlineGoHandledRound = -1
            onlineLastTimeMs = null
            onlineMessage = "Waiting for Player One to start the race."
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

    val turnText = when {
        effectiveMode == GameMode.ONLINE && onlineMatchSeed == null ->
            "Waiting for Player One to start the race"
        effectiveMode == GameMode.ONLINE && seriesOver -> "Race finished"
        effectiveMode == GameMode.ONLINE ->
            "Round ${(onlineCurrentRound ?: ONLINE_ROUNDS - 1) + 1} of 7 - first to 4 wins"
        seriesOver -> "Race finished"
        attemptPlayer == PlayerId.ONE -> "Player One's attempt - round ${roundWinners.size + 1}"
        else -> if (effectiveMode == GameMode.BOT) "Bot's attempt" else "Player Two's attempt - round ${roundWinners.size + 1}"
    }

    GameScreenScaffold(
        title = "Reaction Race",
        scoreOne = displayScoreOne,
        scoreTwo = displayScoreTwo,
        turnText = turnText,
        mode = effectiveMode,
        onlineConfigured = onlineConfigured,
        isPartnerTurn = false,
        onPlayLocalInstead = { effectiveMode = GameMode.LOCAL },
        onBack = onExit,
        onRematch = { reset() },
        onHome = onExit,
    ) {
        if (effectiveMode == GameMode.ONLINE) {
            val padColor = when (onlinePhase) {
                ReactionPhase.GO -> MaterialTheme.colorScheme.primary
                ReactionPhase.TOO_EARLY -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.errorContainer
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.2f)
                    .background(padColor),
                contentAlignment = Alignment.Center,
            ) {
                val iTapped = onlineCurrentRound?.let {
                    onlineState.tappedPlayers[it].orEmpty().contains(onlineSlot)
                } ?: false
                Button(
                    onClick = { onTapOnline() },
                    enabled = !seriesOver && onlineMatchSeed != null &&
                        (onlinePhase == ReactionPhase.GO || onlinePhase == ReactionPhase.READY) && !iTapped,
                ) {
                    Text(
                        when (onlinePhase) {
                            ReactionPhase.WAITING -> "Wait for green"
                            ReactionPhase.READY -> "Wait for green"
                            ReactionPhase.GO -> "Tap now"
                            ReactionPhase.TOO_EARLY -> "Too early"
                            ReactionPhase.DONE -> "Waiting for partner"
                        },
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(text = onlineMessage, style = MaterialTheme.typography.bodyLarge)
            onlineLastTimeMs?.let { ms ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(text = "Last reaction: ${ms}ms", style = MaterialTheme.typography.titleMedium)
            }
            Text(
                text = "Rounds won: Player One $displayScoreOne - $displayScoreTwo Player Two. First to 4 wins.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "Each device shows green from its own clock, so the race is approximate, not millisecond-perfect.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val padColor = when (phase) {
                ReactionPhase.GO -> MaterialTheme.colorScheme.primary
                ReactionPhase.TOO_EARLY -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.errorContainer
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.2f)
                    .background(padColor),
                contentAlignment = Alignment.Center,
            ) {
                Button(onClick = { onTap() }, enabled = !botPlaying && !seriesOver) {
                    Text(
                        when (phase) {
                            ReactionPhase.WAITING -> "Start"
                            ReactionPhase.READY -> "Wait for green"
                            ReactionPhase.GO -> "Tap now"
                            ReactionPhase.TOO_EARLY -> "Too early"
                            ReactionPhase.DONE -> "Next round"
                        },
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(text = message, style = MaterialTheme.typography.bodyLarge)
            lastTimeMs?.let { ms ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(text = "Last reaction: ${ms}ms", style = MaterialTheme.typography.titleMedium)
            }
            Text(
                text = "Rounds won: Player One $scoreOne - $scoreTwo Player Two. First to 4 wins.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (seriesOver) {
            EndGameDialog(
                title = when (displaySeriesWinner) {
                    PlayerId.ONE -> "Player One wins"
                    PlayerId.TWO -> if (effectiveMode == GameMode.BOT) "Bot wins" else "Player Two wins"
                    null -> "Draw"
                },
                subtitle = "Rounds: Player One $displayScoreOne - $displayScoreTwo Player Two.",
                onRematch = { reset() },
                onHome = onExit,
            )
        }
    }
}
