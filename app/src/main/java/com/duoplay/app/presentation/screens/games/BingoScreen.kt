package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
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
import com.duoplay.app.domain.engine.BingoEngine
import com.duoplay.app.domain.engine.BingoEngine.BingoClaimKind
import com.duoplay.app.domain.engine.OnlineSetup
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.presentation.viewmodel.GameViewModel
import java.util.UUID

/**
 * Bingo Duel: both players get a card from engine.newCard. Numbers are
 * drawn from the shared pool; both cards are marked. First line wins the
 * round; a full house wins outright.
 *
 * Online play (simultaneous / shared-state, no turns): the host
 * (player ONE) sends the setup envelope as sequence 0; each device
 * builds its own card from a per-slot seed (cardOne = newCard(seed),
 * cardTwo = newCard(seed + 1)), so the cards differ but are identical
 * on both devices. Only the host draws, sending one draw move per
 * number in the deterministic draw order for the seed; both devices
 * mark it on their own card. A player who completes a line or full
 * house sends a claim move; the first valid claim in sequence order
 * wins the game. The online game is a single duel (not the local
 * 5-round duel): the first claim wins outright. The shared state is
 * rebuilt from scratch on every onlineMoves change by replaying the
 * whole ordered move list from a fresh state, never by applying a move
 * onto the current state.
 */
@Composable
fun BingoScreen(
    mode: GameMode,
    onExit: () -> Unit,
    viewModel: GameViewModel = hiltViewModel(),
) {
    val onlineConfigured by viewModel.onlineConfigured.collectAsState()
    val engine = remember { BingoEngine() }
    var effectiveMode by remember { mutableStateOf(mode) }
    var cardOne by remember { mutableStateOf(engine.newCard(System.currentTimeMillis())) }
    var cardTwo by remember { mutableStateOf(engine.newCard(System.currentTimeMillis() + 1)) }
    var drawn by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var lastDrawn by remember { mutableStateOf<Int?>(null) }
    var scoreOne by remember { mutableStateOf(0) }
    var scoreTwo by remember { mutableStateOf(0) }
    var round by remember { mutableStateOf(1) }
    var roundOver by remember { mutableStateOf(false) }
    var roundWinner by remember { mutableStateOf<PlayerId?>(null) }

    // Live online play: replay the whole ordered move list from a
    // fresh state on every change (see the engine foldOnlineMoves).
    val onlineMoves by viewModel.onlineMoves.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    val onlineConnection by viewModel.onlineConnection.collectAsState()
    var onlineMatchId by remember { mutableStateOf(UUID.randomUUID().toString()) }
    var onlineState by remember { mutableStateOf(engine.foldOnlineMoves(emptyList())) }
    var onlineSetupSent by remember { mutableStateOf(false) }
    var onlineClaimSent by remember { mutableStateOf(false) }
    // Shared-device online play (no Supabase): both cards are on this
    // phone, so both completing on the same draw is a drawn round.
    var onlineSharedDraw by remember { mutableStateOf(false) }

    fun onlineRecord(): MatchRecord = MatchRecord(
        id = onlineMatchId,
        pairId = "local",
        gameType = GameType.BINGO_DUEL,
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
    // exists. The seed is derived from the match id, so both devices
    // derive the same cards and draw order from it.
    LaunchedEffect(onlineMoves, onlineSlot, onlineConnection, onlineState) {
        if (effectiveMode == GameMode.ONLINE && !onlineSetupSent &&
            onlineConnection != com.duoplay.app.presentation.viewmodel.OnlineConnectionState.OFFLINE &&
            onlineSlot == PlayerId.ONE && onlineState.seed == null
        ) {
            val seed = OnlineSetup.seedForMatch(onlineMatchId)
            viewModel.sendOnlineMove(
                engine.setupJson(seed),
                viewModel.nextOnlineSequence(),
                PlayerId.ONE,
            )
            onlineSetupSent = true
        }
    }

    // Claim when a card completes. On two devices each device claims
    // only for its own card; on one shared device the phone claims for
    // whichever card completed, or calls it a draw when both completed
    // on the same draw. The fold decides the winner from the ordered
    // claim moves, never from local timing.
    LaunchedEffect(onlineState, onlineConfigured) {
        if (effectiveMode != GameMode.ONLINE) return@LaunchedEffect
        val state = onlineState
        if (state.seed == null || state.isOver || onlineSharedDraw || onlineClaimSent) return@LaunchedEffect
        val one = state.cardOne ?: return@LaunchedEffect
        val two = state.cardTwo ?: return@LaunchedEffect
        fun claimKindFor(card: com.duoplay.app.domain.engine.BingoCard): BingoClaimKind? = when {
            engine.hasFullHouse(card) -> BingoClaimKind.FULL_HOUSE
            engine.hasLine(card) -> BingoClaimKind.LINE
            else -> null
        }
        if (onlineConfigured) {
            val myCard = if (onlineSlot == PlayerId.ONE) one else two
            val kind = claimKindFor(myCard) ?: return@LaunchedEffect
            viewModel.sendOnlineMove(
                engine.claimJson(kind, onlineSlot),
                viewModel.nextOnlineSequence(),
                onlineSlot,
            )
            onlineClaimSent = true
        } else {
            val kindOne = claimKindFor(one)
            val kindTwo = claimKindFor(two)
            when {
                kindOne != null && kindTwo == null -> {
                    viewModel.sendOnlineMove(
                        engine.claimJson(kindOne, PlayerId.ONE),
                        viewModel.nextOnlineSequence(),
                        PlayerId.ONE,
                    )
                    onlineClaimSent = true
                }
                kindTwo != null && kindOne == null -> {
                    viewModel.sendOnlineMove(
                        engine.claimJson(kindTwo, PlayerId.TWO),
                        viewModel.nextOnlineSequence(),
                        PlayerId.TWO,
                    )
                    onlineClaimSent = true
                }
                kindOne != null && kindTwo != null -> onlineSharedDraw = true
            }
        }
    }

    val onlineWinner = onlineState.claimWinner
    val duelOver = if (effectiveMode == GameMode.ONLINE) {
        onlineState.isOver || onlineSharedDraw
    } else {
        round > 5
    }
    val winner: PlayerId? = when {
        effectiveMode == GameMode.ONLINE -> onlineWinner
        !duelOver -> null
        scoreOne > scoreTwo -> PlayerId.ONE
        scoreTwo > scoreOne -> PlayerId.TWO
        else -> null
    }
    val displayScoreOne = if (effectiveMode == GameMode.ONLINE) onlineState.scoreOne else scoreOne
    val displayScoreTwo = if (effectiveMode == GameMode.ONLINE) onlineState.scoreTwo else scoreTwo

    LaunchedEffect(duelOver) {
        if (duelOver) {
            viewModel.recordMatch(winner, displayScoreOne, displayScoreTwo)
        }
    }

    fun checkRoundEnd() {
        val oneLine = engine.hasLine(cardOne)
        val twoLine = engine.hasLine(cardTwo)
        val oneFull = engine.hasFullHouse(cardOne)
        val twoFull = engine.hasFullHouse(cardTwo)
        when {
            oneFull && !twoFull -> { roundWinner = PlayerId.ONE; scoreOne += 2; roundOver = true }
            twoFull && !oneFull -> { roundWinner = PlayerId.TWO; scoreTwo += 2; roundOver = true }
            oneFull && twoFull -> { roundWinner = null; roundOver = true }
            oneLine && !twoLine -> { roundWinner = PlayerId.ONE; scoreOne++; roundOver = true }
            twoLine && !oneLine -> { roundWinner = PlayerId.TWO; scoreTwo++; roundOver = true }
            oneLine && twoLine -> { roundWinner = null; roundOver = true }
        }
    }

    fun drawNumber() {
        if (roundOver || duelOver || drawn.size >= 75) return
        val number = engine.drawNumber(drawn, kotlin.random.Random.Default)
        drawn = drawn + number
        lastDrawn = number
        cardOne = engine.mark(cardOne, number)
        cardTwo = engine.mark(cardTwo, number)
        checkRoundEnd()
    }

    fun drawNumberOnline() {
        if (effectiveMode != GameMode.ONLINE) return
        val state = onlineState
        val seed = state.seed ?: return
        if (state.isOver || onlineSharedDraw) return
        if (onlineSlot != PlayerId.ONE) return
        val number = engine.nextDraw(seed, state.drawn) ?: return
        viewModel.sendOnlineMove(
            engine.drawJson(number),
            viewModel.nextOnlineSequence(),
            PlayerId.ONE,
        )
    }

    fun nextRound() {
        round++
        cardOne = engine.newCard(System.currentTimeMillis())
        cardTwo = engine.newCard(System.currentTimeMillis() + round)
        drawn = emptySet()
        lastDrawn = null
        roundOver = false
        roundWinner = null
    }

    fun reset() {
        if (effectiveMode == GameMode.ONLINE) {
            onlineMatchId = UUID.randomUUID().toString()
            onlineSetupSent = false
            onlineClaimSent = false
            onlineSharedDraw = false
            onlineState = engine.foldOnlineMoves(emptyList())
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

    val turnText = when {
        effectiveMode == GameMode.ONLINE && onlineState.seed == null ->
            "Waiting for Player One to start the duel"
        effectiveMode == GameMode.ONLINE && duelOver && onlineSharedDraw ->
            "Both players completed a line at the same time - drawn round"
        effectiveMode == GameMode.ONLINE && duelOver && onlineWinner != null ->
            if (onlineWinner == PlayerId.ONE) "Player One wins the duel" else "Player Two wins the duel"
        effectiveMode == GameMode.ONLINE && onlineSlot == PlayerId.ONE ->
            "You draw the numbers - tap Draw a number"
        effectiveMode == GameMode.ONLINE ->
            "Waiting for Player One to draw a number"
        duelOver -> "Duel finished"
        roundOver -> "Round $round done."
        else -> "Round $round of 5. Draw a number - both cards are marked."
    }

    GameScreenScaffold(
        title = "Bingo Duel",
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
            val state = onlineState
            if (state.seed == null) {
                Text(text = "Waiting for the host to send the cards.", style = MaterialTheme.typography.bodyMedium)
            } else {
                state.lastDrawn?.let { number ->
                    Text(text = "Last drawn: $number", style = MaterialTheme.typography.headlineMedium)
                    Text(text = "Numbers drawn: ${state.drawn.size} of 75", style = MaterialTheme.typography.bodyMedium)
                }
                Text(
                    text = "Marked: Player One ${state.cardOne?.let { engine.markedCount(it) } ?: 0} - " +
                        "${state.cardTwo?.let { engine.markedCount(it) } ?: 0} Player Two",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(modifier = Modifier.height(12.dp))
                if (!duelOver && onlineSlot == PlayerId.ONE) {
                    Button(onClick = { drawNumberOnline() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Draw a number")
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }
                state.cardOne?.let { BingoCardView(title = "Player One's card", card = it) }
                Spacer(modifier = Modifier.height(12.dp))
                state.cardTwo?.let {
                    BingoCardView(title = "Player Two's card", card = it)
                }
            }
        } else {
            lastDrawn?.let { number ->
                Text(text = "Last drawn: $number", style = MaterialTheme.typography.headlineMedium)
                Text(text = "Numbers drawn: ${drawn.size} of 75", style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(modifier = Modifier.height(12.dp))
            if (!roundOver && !duelOver) {
                Button(onClick = { drawNumber() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Draw a number")
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
            BingoCardView(title = "Player One's card", card = cardOne)
            Spacer(modifier = Modifier.height(12.dp))
            BingoCardView(title = if (effectiveMode == GameMode.BOT) "Bot's card" else "Player Two's card", card = cardTwo)
            if (roundOver && !duelOver) {
                Spacer(modifier = Modifier.height(12.dp))
                Button(onClick = { nextRound() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Next round")
                }
            }
        }
        if (duelOver) {
            EndGameDialog(
                title = when (winner) {
                    PlayerId.ONE -> "Player One wins"
                    PlayerId.TWO -> if (effectiveMode == GameMode.BOT) "Bot wins" else "Player Two wins"
                    null -> "Draw"
                },
                subtitle = "Points: Player One $displayScoreOne - $displayScoreTwo Player Two.",
                onRematch = { reset() },
                onHome = onExit,
            )
        }
    }
}

@Composable
private fun BingoCardView(
    title: String,
    card: com.duoplay.app.domain.engine.BingoCard,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(8.dp))
            val numbers = card.numbers
            for (row in 0 until 5) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    for (col in 0 until 5) {
                        val number = numbers.getOrNull(row * 5 + col)
                        val isFree = row == 2 && col == 2
                        val marked = isFree || card.isMarkedAt(row * 5 + col)
                        Text(
                            text = if (isFree) "FREE" else number?.toString().orEmpty(),
                            style = MaterialTheme.typography.titleMedium,
                            color = if (marked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}
