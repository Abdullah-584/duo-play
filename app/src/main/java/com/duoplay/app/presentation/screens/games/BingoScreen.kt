package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.background
import androidx.compose.ui.res.stringResource
import com.duoplay.app.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.core.util.GameBoardSnapshot
import com.duoplay.app.domain.engine.BingoEngine
import com.duoplay.app.domain.engine.BingoEngine.BingoClaimKind
import com.duoplay.app.domain.engine.OnlineSetup
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.presentation.viewmodel.GameViewModel
import com.duoplay.app.presentation.components.DuoButton
import com.duoplay.app.presentation.components.PaperBoardCard
import com.duoplay.app.presentation.components.PlayerSide
import com.duoplay.app.presentation.components.fill
import com.duoplay.app.presentation.components.markColorOn
import com.duoplay.app.presentation.components.rememberGatedHaptics
import com.duoplay.app.presentation.components.text
import com.duoplay.app.presentation.viewmodel.OnlineConnectionState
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
    val engine = remember { BingoEngine() }
    var effectiveMode by remember { mutableStateOf(mode) }
    // Cards and draws survive rotation and process death (Phase 4
    // item 9): each card encodes to one String, and the drawn numbers
    // are a saveable list. A corrupt snapshot deals fresh cards.
    var cardOne by rememberSaveable(
        stateSaver = Saver(
            save = { GameBoardSnapshot.encodeBingoCard(it) },
            restore = { GameBoardSnapshot.decodeBingoCard(it) ?: engine.newCard(System.currentTimeMillis()) },
        ),
    ) { mutableStateOf(engine.newCard(System.currentTimeMillis())) }
    var cardTwo by rememberSaveable(
        stateSaver = Saver(
            save = { GameBoardSnapshot.encodeBingoCard(it) },
            restore = { GameBoardSnapshot.decodeBingoCard(it) ?: engine.newCard(System.currentTimeMillis() + 1) },
        ),
    ) { mutableStateOf(engine.newCard(System.currentTimeMillis() + 1)) }
    var drawnList by rememberSaveable { mutableStateOf<List<Int>>(emptyList()) }
    // The rest of the screen reads `drawn` as a set; it is derived
    // from the saveable list so the two can never disagree. (A plain
    // val, recomputed each composition: a local property cannot carry
    // a custom getter.)
    val drawn: Set<Int> = drawnList.toSet()
    var lastDrawn by rememberSaveable { mutableStateOf<Int?>(null) }
    var scoreOne by rememberSaveable { mutableStateOf(0) }
    var scoreTwo by rememberSaveable { mutableStateOf(0) }
    var round by rememberSaveable { mutableStateOf(1) }
    var roundOver by rememberSaveable { mutableStateOf(false) }
    var roundWinner by remember { mutableStateOf<PlayerId?>(null) }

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
    // never a client-generated id. The host derives the setup seed
    // from it, so both devices derive the same cards and draw order.
    val onlineMatchId by viewModel.onlineMatchId.collectAsState()
    var onlineState by remember { mutableStateOf(engine.foldOnlineMoves(emptyList())) }
    var onlineSetupSent by rememberSaveable { mutableStateOf(false) }
    var onlineClaimSent by rememberSaveable { mutableStateOf(false) }
    // Shared-device online play (no Supabase): both cards are on this
    // phone, so both completing on the same draw is a drawn round.
    var onlineSharedDraw by rememberSaveable { mutableStateOf(false) }

    // The record is only a template (pair + game): its id is ignored
    // — the server returns the real match id (see GameViewModel).
    fun onlineRecord(): MatchRecord = MatchRecord(
        id = UUID.randomUUID().toString(),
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
    // exists. The seed is derived from the server match id, so both
    // devices derive the same cards and draw order from it.
    LaunchedEffect(onlineMoves, onlineSlot, onlineConnection, onlineState, onlineMatchId) {
        val matchId = onlineMatchId ?: return@LaunchedEffect
        if (effectiveMode == GameMode.ONLINE && !onlineSetupSent &&
            onlineConnection != com.duoplay.app.presentation.viewmodel.OnlineConnectionState.OFFLINE &&
            onlineSlot == PlayerId.ONE && onlineState.seed == null
        ) {
            val seed = OnlineSetup.seedForMatch(matchId)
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
        haptics.tap()
        if (roundOver || duelOver || drawn.size >= 75) return
        val number = engine.drawNumber(drawn, kotlin.random.Random.Default)
        drawnList = drawnList + number
        lastDrawn = number
        cardOne = engine.mark(cardOne, number)
        cardTwo = engine.mark(cardTwo, number)
        checkRoundEnd()
    }

    fun drawNumberOnline() {
        haptics.tap()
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
        drawnList = emptyList()
        lastDrawn = null
        roundOver = false
        roundWinner = null
    }

    fun reset() {
        if (effectiveMode == GameMode.ONLINE) {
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
        effectiveMode == GameMode.ONLINE && onlineState.seed == null ->
            "Waiting for $nameOne to start the duel"
        effectiveMode == GameMode.ONLINE && duelOver && onlineSharedDraw ->
            "Both players completed a line at the same time - drawn round"
        effectiveMode == GameMode.ONLINE && duelOver && onlineWinner != null ->
            if (onlineWinner == PlayerId.ONE) "$nameOne wins the duel" else "$nameTwo wins the duel"
        effectiveMode == GameMode.ONLINE && onlineSlot == PlayerId.ONE ->
            "You draw the numbers - tap Draw a number"
        effectiveMode == GameMode.ONLINE ->
            "Waiting for $nameOne to draw a number"
        duelOver -> "Duel finished"
        roundOver -> "Round $round done."
        else -> "Round $round of 5. Draw a number - both cards are marked."
    }

    GameScreenScaffold(
        recordError = recordError,
        onRetryRecord = { viewModel.retryRecordMatch() },
        onDismissRecordError = { viewModel.clearRecordError() },
        title = "Bingo Duel",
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
            duelOver -> stringResource(R.string.games_duel_complete)
            effectiveMode == GameMode.ONLINE -> stringResource(R.string.games_bingo_duel)
            else -> stringResource(R.string.games_bingo_round_of, round)
        },
        onlineConnection = onlineConnection,
        onRefresh = { reset() },
        rematchEnabled = duelOver,
    ) {
        val colors = DuoPlayThemeTokens.colors
        // The last drawn ball is a marigold pill with plum text (the
        // reward fill is never used as text). Each card is a paper
        // card whose marked cells are filled in that card owner's
        // player colour with a readable mark.
        if (effectiveMode == GameMode.ONLINE) {
            val state = onlineState
            if (state.seed == null) {
                Text(stringResource(R.string.bingo_waiting_for_the_host_to_send_the_cards),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
            } else {
                state.lastDrawn?.let { number ->
                    LastDrawnBall(number = number, drawn = state.drawn.size)
                    Spacer(modifier = Modifier.height(12.dp))
                }
                Text(
                    text = "Marked: $nameOne ${state.cardOne?.let { engine.markedCount(it) } ?: 0} - " +
                        "${state.cardTwo?.let { engine.markedCount(it) } ?: 0} $nameTwo",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.bodyText,
                )
                Spacer(modifier = Modifier.height(12.dp))
                if (!duelOver && onlineSlot == PlayerId.ONE) {
                    DuoButton(
                        text = "Draw a number",
                        onClick = { drawNumberOnline() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                }
                state.cardOne?.let { BingoCardView(title = "$nameOne's card", card = it, player = PlayerSide.ONE) }
                Spacer(modifier = Modifier.height(12.dp))
                state.cardTwo?.let {
                    BingoCardView(title = "$nameTwo's card", card = it, player = PlayerSide.TWO)
                }
            }
        } else {
            lastDrawn?.let { number ->
                LastDrawnBall(number = number, drawn = drawn.size)
            }
            Spacer(modifier = Modifier.height(12.dp))
            if (!roundOver && !duelOver) {
                DuoButton(
                    text = "Draw a number",
                    onClick = { drawNumber() },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
            BingoCardView(title = "$nameOne's card", card = cardOne, player = PlayerSide.ONE)
            Spacer(modifier = Modifier.height(12.dp))
            BingoCardView(
                title = if (effectiveMode == GameMode.BOT) "Bot's card" else "$nameTwo's card",
                card = cardTwo,
                player = PlayerSide.TWO,
            )
            if (roundOver && !duelOver) {
                Spacer(modifier = Modifier.height(12.dp))
                DuoButton(text = "Next round", onClick = { nextRound() }, modifier = Modifier.fillMaxWidth())
            }
        }
        if (duelOver) {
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

/** The last drawn ball: marigold fill, always with plum text. */
@Composable
private fun LastDrawnBall(
    number: Int,
    drawn: Int,
) {
    val colors = DuoPlayThemeTokens.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .aspectRatio(1f)
                .weight(0.22f)
                .background(colors.reward, RoundedCornerShape(50)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = number.toString(),
                style = MaterialTheme.typography.headlineMedium,
                color = colors.rewardText,
            )
        }
        Column {
            Text(stringResource(R.string.bingo_last_drawn),
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            Text(
                text = "Numbers drawn: $drawn of 75",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.bodyText,
            )
        }
    }
}

@Composable
private fun BingoCardView(
    title: String,
    card: com.duoplay.app.domain.engine.BingoCard,
    player: PlayerSide,
) {
    val colors = DuoPlayThemeTokens.colors
    val playerFill = player.fill(colors)
    PaperBoardCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = player.text(colors),
        )
        Spacer(modifier = Modifier.height(8.dp))
        val numbers = card.numbers
        for (row in 0 until 5) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                for (col in 0 until 5) {
                    val number = numbers.getOrNull(row * 5 + col)
                    val isFree = row == 2 && col == 2
                    val marked = isFree || card.isMarkedAt(row * 5 + col)
                    val background = when {
                        isFree -> colors.reward
                        marked -> playerFill
                        else -> colors.paper
                    }
                    val content = when {
                        isFree -> colors.rewardText
                        marked -> markColorOn(playerFill)
                        else -> colors.ink
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .background(background, RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (isFree) "FREE" else number?.toString().orEmpty(),
                            style = if (isFree) {
                                MaterialTheme.typography.titleSmall
                            } else {
                                MaterialTheme.typography.titleMedium
                            },
                            color = content,
                        )
                    }
                }
            }
            if (row < 4) Spacer(modifier = Modifier.height(6.dp))
        }
    }
}
