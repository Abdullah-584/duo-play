package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Diamond
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NightlightRound
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.R
import com.duoplay.app.core.theme.DuoPlayShapes
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.core.util.GameBoardSnapshot
import com.duoplay.app.core.util.rangeToApply
import com.duoplay.app.domain.engine.MemoryCard
import com.duoplay.app.domain.engine.MemoryMatchEngine
import com.duoplay.app.domain.engine.MemoryMatchState
import com.duoplay.app.domain.engine.MemoryMove
import com.duoplay.app.domain.engine.OnlineSetup
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.presentation.viewmodel.GameViewModel
import com.duoplay.app.presentation.components.DarkBoardCard
import com.duoplay.app.presentation.components.PlayerSide
import com.duoplay.app.presentation.components.fill
import com.duoplay.app.presentation.components.mark
import com.duoplay.app.presentation.components.markColorOn
import com.duoplay.app.presentation.components.placementPop
import com.duoplay.app.presentation.components.rememberAnimationsEnabled
import com.duoplay.app.presentation.components.rememberGatedHaptics
import com.duoplay.app.presentation.viewmodel.OnlineConnectionState
import kotlinx.coroutines.delay
import java.util.UUID

/**
 * Memory Match: same shuffled board for both players. A matched pair scores
 * for the player who found it (tracked in MemoryMatchState) and they go
 * again; a miss passes the turn. Two face-up non-matching cards stay
 * visible until the next move, which flips them back down first. In ONLINE
 * mode the host sends a setup move first so both devices build the same
 * shuffled board from the same seed.
 */
@Composable
fun MemoryMatchScreen(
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
    val onlineConfigured by viewModel.onlineConfigured.collectAsState()
    val recordError by viewModel.recordError.collectAsState()
    val nameOne by viewModel.playerOneName.collectAsState()
    val nameTwo by viewModel.playerTwoName.collectAsState()
    var effectiveMode by remember { mutableStateOf(mode) }
    val engine = remember { MemoryMatchEngine() }
    // Board survives rotation and process death (Phase 4 item 9):
    // the board encodes to one String that rememberSaveable persists.
    // A corrupt snapshot restarts the game instead of crashing.
    var state by rememberSaveable(
        stateSaver = Saver(
            save = { GameBoardSnapshot.encodeMemoryMatch(it) },
            restore = { GameBoardSnapshot.decodeMemoryMatch(it) ?: engine.newGame(pairCount = 8) },
        ),
    ) { mutableStateOf(engine.newGame(pairCount = 8)) }

    // Live online play (flexible turn mode: a matched pair keeps the
    // turn, so the engine, not alternation, decides whose turn it is).
    val onlineMoves by viewModel.onlineMoves.collectAsState()
    val onlineIsMyTurn by viewModel.onlineIsMyTurn.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    val onlineSyncState by viewModel.onlineSyncState.collectAsState()
    val onlineConnection by viewModel.onlineConnection.collectAsState()
    // Phase 6: whether the result screen asked for a rematch
    // (see GameViewModel.rematchRequested). Read at composition
    // time, so the record effect, the restart effect and the
    // result navigation below all agree about a rematch return.
    val rematchRequested by viewModel.rematchRequested.collectAsState()
    // The SERVER match id (same on both phones), from the ViewModel —
    // never a client-generated id. The host derives the setup seed
    // from it, so both devices share one shuffled board.
    val onlineMatchId by viewModel.onlineMatchId.collectAsState()
    var setupSentMatchId by rememberSaveable { mutableStateOf<String?>(null) }
    // Which player owns each matched pair (pairId -> player). The
    // engine does not store an owner, so the screen tracks it: a pair
    // that becomes matched belongs to the player who flipped it.
    // Encoded as one saveable String ("0:ONE,3:TWO") so it survives
    // rotation and process death with the board snapshot.
    var ownersEncoded by rememberSaveable { mutableStateOf("") }
    val matchedOwners = remember(ownersEncoded) { decodeMemoryOwners(ownersEncoded) }
    // The most recently flipped card — the "currently selected" card
    // gets the gold border and gold-tinted background (spec §4.5).
    var lastFlippedIndex by rememberSaveable { mutableStateOf<Int?>(null) }

    /**
     * Applies one flip and records its side effects: a pair that
     * becomes matched is owned by [mover], and the flipped card
     * becomes the selected card. Returns the state unchanged for an
     * illegal flip (no owner recorded).
     */
    fun applyFlip(index: Int, mover: PlayerId): MemoryMatchState {
        val next = engine.applyMove(state, MemoryMove(index))
        if (next == state) return state
        ownersEncoded = encodeMemoryOwners(
            ownersAfterFlip(state.cards, next.cards, mover, matchedOwners),
        )
        lastFlippedIndex = index
        return next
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
    fun onlineRecord(): MatchRecord {
        val record = MatchRecord(
            id = UUID.randomUUID().toString(),
            pairId = "local",
            gameType = GameType.MEMORY_MATCH,
            winnerId = null,
            scoreOne = 0,
            scoreTwo = 0,
            playedAtEpochMs = System.currentTimeMillis(),
            mode = GameMode.ONLINE,
        )
        return record
    }

    fun startOnline() {
        viewModel.setOnlineTurnMode(true)
        viewModel.startOnlineMatch(onlineRecord())
    }

    LaunchedEffect(effectiveMode) {
        if (effectiveMode == GameMode.ONLINE) {
            startOnline()
        } else {
            viewModel.stopOnlineMatch()
        }
    }

    // The host (player ONE) sends the setup move as sequence 0 once the
    // match is live, and builds its own board from the same seed. The
    // partner builds its board when the setup move arrives in the fold
    // below, so both devices share one shuffled board.
    LaunchedEffect(onlineConnection, onlineMatchId, onlineSlot) {
        val matchId = onlineMatchId
        if (effectiveMode == GameMode.ONLINE && matchId != null &&
            onlineConnection == OnlineConnectionState.READY &&
            setupSentMatchId != matchId && onlineSlot == PlayerId.ONE
        ) {
            val seed = OnlineSetup.seedForMatch(matchId)
            state = engine.newGame(pairCount = 8, seed = seed)
            viewModel.sendOnlineMove(
                engine.setupToJson(seed, 8),
                viewModel.nextOnlineSequence(),
                onlineSlot,
            )
            setupSentMatchId = matchId
        }
    }

    // Phase 2 incremental fold: fold only the new tail of the move
    // list onto the already-folded board, kept separate from the
    // displayed [state] (which already includes this device's
    // optimistic flip, arriving again in the list). The folded
    // board starts from the setup move (sequence 0); until the
    // setup has arrived there is nothing to fold and the applied
    // count does not advance, so the setup is picked up when it
    // lands. A range starting at 0 (first fold, rejoin, list
    // reset) rebuilds from the setup board, exactly as the old
    // full replay did. Pair ownership and the last flip are folded
    // incrementally alongside the board. The turn is published on
    // every run once a board exists, so a matched pair keeps the
    // turn with the player who found it.
    var appliedOnlineCount by remember(onlineMatchId) { mutableIntStateOf(0) }
    var foldedOnlineState by remember(onlineMatchId) { mutableStateOf<MemoryMatchState?>(null) }
    var foldedOwners by remember(onlineMatchId) { mutableStateOf<Map<Int, PlayerId>>(emptyMap()) }
    var foldedLastFlip by remember(onlineMatchId) { mutableStateOf<Int?>(null) }
    LaunchedEffect(onlineMoves, onlineSlot, onlineMatchId) {
        if (effectiveMode == GameMode.ONLINE) {
            val range = rangeToApply(appliedOnlineCount, onlineMoves.size)
            if (range != null) {
                var next = if (range.first == 0) null else foldedOnlineState
                var owners = if (range.first == 0) emptyMap() else foldedOwners
                var lastFlip = if (range.first == 0) null else foldedLastFlip
                if (next == null) {
                    // Find the setup in the new tail first, so flips
                    // in the same tail still fold after it.
                    val setup = range.firstNotNullOfOrNull {
                        engine.setupFromJson(onlineMoves[it].moveJson)
                    }
                    if (setup != null) {
                        next = engine.newGame(pairCount = setup.second, seed = setup.first)
                    }
                }
                if (next != null) {
                    var board: MemoryMatchState = next
                    for (i in range) {
                        val parsed = engine.moveFromJson(onlineMoves[i].moveJson) ?: continue
                        val mover = board.currentPlayer
                        val applied = engine.applyMove(board, parsed)
                        owners = ownersAfterFlip(board.cards, applied.cards, mover, owners)
                        lastFlip = parsed.cardIndex
                        board = applied
                    }
                    foldedOnlineState = board
                    foldedOwners = owners
                    foldedLastFlip = lastFlip
                    appliedOnlineCount = onlineMoves.size
                    if (board != state) state = board
                    val encoded = encodeMemoryOwners(owners)
                    if (encoded != ownersEncoded) ownersEncoded = encoded
                    if (lastFlip != lastFlippedIndex) lastFlippedIndex = lastFlip
                }
            }
            if (onlineMoves.isEmpty() && foldedOnlineState == null && onlineMatchId != null) {
                // New match (incl. start-new from a resume offer):
                // clear the old board/owners while waiting for the
                // setup move.
                state = engine.newGame(pairCount = 8)
                ownersEncoded = ""
                lastFlippedIndex = null
            }
            foldedOnlineState?.let { board ->
                viewModel.setOnlineTurn(board.currentPlayer == onlineSlot)
            }
        }
    }

    val winner = engine.winner(state)
    val isDraw = engine.isDraw(state)
    val gameOver = winner != null || isDraw

    LaunchedEffect(gameOver) {
        if (gameOver) {
            viewModel.recordMatch(winner, state.scoreOne, state.scoreTwo)
        }
    }

    LaunchedEffect(state, effectiveMode) {
        if (effectiveMode == GameMode.BOT && !gameOver && state.currentPlayer == PlayerId.TWO) {
            delay(700)
            val move = engine.botMove(state, session.difficulty, kotlin.random.Random.Default)
            state = applyFlip(move.cardIndex, PlayerId.TWO)
        }
    }

    fun reset() {
        state = engine.newGame(pairCount = 8)
        setupSentMatchId = null
        ownersEncoded = ""
        lastFlippedIndex = null
        viewModel.resetRecorded()
        if (effectiveMode == GameMode.ONLINE) {
            startOnline()
        }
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
        gameOver && winner != null -> if (winner == PlayerId.ONE) stringResource(R.string.games_player_wins, nameOne) else stringResource(R.string.games_player_wins, nameTwo)
        gameOver -> stringResource(R.string.draw)
        effectiveMode == GameMode.ONLINE && onlineConfigured ->
            if (state.currentPlayer == onlineSlot) stringResource(R.string.games_your_move_text) else stringResource(R.string.games_waiting_for_partner_text)
        state.currentPlayer == PlayerId.ONE -> stringResource(R.string.games_memory_match_flip_a_card, nameOne)
        else -> if (effectiveMode == GameMode.BOT) stringResource(R.string.games_memory_match_bot_is_flipping) else stringResource(R.string.games_memory_match_flip_a_card, nameTwo)
    }

    GameScreenScaffold(
        recordError = recordError,
        onRetryRecord = { viewModel.retryRecordMatch() },
        onDismissRecordError = { viewModel.clearRecordError() },
        title = stringResource(R.string.games_memory_match_memory_match_duel),
        scoreOne = state.scoreOne,
        scoreTwo = state.scoreTwo,
        turnText = turnText,
        turnPlayer = if (gameOver) {
            null
        } else {
            if (state.currentPlayer == PlayerId.ONE) PlayerSide.ONE else PlayerSide.TWO
        },
        turnPlayerName = if (state.currentPlayer == PlayerId.ONE) {
            nameOne
        } else if (effectiveMode == GameMode.BOT) {
            stringResource(R.string.bot)
        } else {
            nameTwo
        },
        mode = effectiveMode,
        onlineConfigured = onlineConfigured,
        isPartnerTurn = effectiveMode == GameMode.ONLINE && onlineConfigured &&
            state.currentPlayer != onlineSlot,
        playerOneName = nameOne,
        playerTwoName = nameTwo,
        onlineError = onlineConnection == OnlineConnectionState.ERROR,
        onPlayLocalInstead = { effectiveMode = GameMode.LOCAL },
        onBack = onExit,
        onRematch = { reset() },
        onHome = onExit,
        subtitle = if (gameOver) {
            stringResource(R.string.games_memory_all_found)
        } else {
            stringResource(
                R.string.games_memory_pairs_left,
                8 - state.scoreOne - state.scoreTwo,
            )
        },
        viewModel = viewModel,
        onRetryOnline = { startOnline() },
        onRefresh = { reset() },
        rematchEnabled = gameOver,
    ) {
        val colors = DuoPlayThemeTokens.colors
        val animationsEnabled = rememberAnimationsEnabled()
        // Dark board (v1.18 redesign, spec §4.5 / pg-07): dark rounded
        // cards on a dark container. A matched pair shows its icon in
        // the owning player's colour with a small X/O badge; the
        // currently selected (last flipped) card gets a gold border
        // and a gold-tinted background; face-down cards stay plain
        // dark with no mark at all.
        DarkBoardCard {
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp),
                contentPadding = PaddingValues(4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(state.cards) { index, card ->
                    val isFaceUp = card.isFaceUp || card.isMatched
                    val isSelected = isFaceUp && !card.isMatched && index == lastFlippedIndex
                    val owner = if (card.isMatched) matchedOwners[card.pairId] else null
                    val ownerSide = when (owner) {
                        PlayerId.ONE -> PlayerSide.ONE
                        PlayerId.TWO -> PlayerSide.TWO
                        null -> null
                    }
                    val borderColor = when {
                        card.isMatched && ownerSide != null -> ownerSide.fill(colors)
                        isSelected -> colors.reward
                        isFaceUp -> (if (state.currentPlayer == PlayerId.ONE) PlayerSide.ONE else PlayerSide.TWO)
                            .fill(colors)
                        else -> colors.line
                    }
                    val cardDescription = when {
                        card.isMatched && owner != null -> stringResource(
                            R.string.games_memory_match_matched_pair_found_by,
                            if (owner == PlayerId.ONE) nameOne else nameTwo,
                        )
                        isFaceUp -> stringResource(R.string.games_memory_match_face_up_card)
                        else -> stringResource(R.string.games_memory_match_face_down_card)
                    }
                    val background = if (isSelected) colors.goldTint else colors.surfaceElevated
                    val iconTint = when {
                        card.isMatched && ownerSide != null -> ownerSide.fill(colors)
                        isSelected -> colors.reward
                        isFaceUp -> colors.ink
                        else -> colors.ink
                    }
                    Box(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .background(background, DuoPlayShapes.avatarSquare)
                            .border(2.dp, borderColor, DuoPlayShapes.avatarSquare)
                            .clickable {
                                if (gameOver) return@clickable
                                if (effectiveMode == GameMode.BOT && state.currentPlayer == PlayerId.TWO) return@clickable
                                if (effectiveMode == GameMode.ONLINE) {
                                    // Only flip once READY and on this
                                    // device's turn (published from the
                                    // folded state; a match keeps the
                                    // turn), never while a partner move
                                    // is still missing.
                                    if (!onlineInputEnabled) return@clickable
                                    if (onlineConfigured && onlineSyncState.bufferedMoves.isNotEmpty()) return@clickable
                                }
                                if (card.isFaceUp || card.isMatched) return@clickable
                                val mover = state.currentPlayer
                                val next = applyFlip(index, mover)
                                if (next != state) {
                                    state = next
                                    haptics.flip()
                                    if (effectiveMode == GameMode.ONLINE) {
                                        viewModel.sendOnlineMove(
                                            engine.moveToJson(MemoryMove(index)),
                                            viewModel.nextOnlineSequence(),
                                            mover,
                                        )
                                        viewModel.setOnlineTurn(next.currentPlayer == onlineSlot)
                                    }
                                }
                            }
                            .placementPop(card.isFaceUp, animationsEnabled)
                            .semantics { contentDescription = cardDescription },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isFaceUp) {
                            Icon(
                                imageVector = memoryPairIcon(card.pairId),
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                        if (card.isMatched && ownerSide != null) {
                            val badgeFill = ownerSide.fill(colors)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .offset(x = 2.dp, y = 2.dp)
                                    .size(18.dp)
                                    .background(badgeFill, androidx.compose.foundation.shape.CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = ownerSide.mark,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = markColorOn(badgeFill),
                                    fontSize = 10.sp,
                                )
                            }
                        }
                    }
                }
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
                    state.scoreOne,
                    state.scoreTwo,
                    context.getString(R.string.games_memory_match_pairs, nameOne, state.scoreOne, state.scoreTwo, nameTwo),
                )
            }
        }
    }
}

/**
 * The icon for a Memory Match pair, by pair id (0..7). The engine
 * only stores a pair number, so the screen maps it to a fixed icon:
 * heart, star, lightning, leaf, cloud, moon, music note, diamond.
 * Unknown ids fall back to the star.
 */
private fun memoryPairIcon(pairId: Int): ImageVector = when (pairId) {
    0 -> Icons.Filled.Favorite
    1 -> Icons.Filled.Star
    2 -> Icons.Filled.Bolt
    3 -> Icons.Filled.Eco
    4 -> Icons.Filled.Cloud
    5 -> Icons.Filled.NightlightRound
    6 -> Icons.Filled.MusicNote
    7 -> Icons.Filled.Diamond
    else -> Icons.Filled.Star
}

/**
 * Pair ownership after one flip: every pair that is matched in
 * [nextCards] but was not matched in [prevCards] belongs to [mover].
 * Pairs already owned keep their owner.
 */
private fun ownersAfterFlip(
    prevCards: List<MemoryCard>,
    nextCards: List<MemoryCard>,
    mover: PlayerId,
    current: Map<Int, PlayerId>,
): Map<Int, PlayerId> {
    val updated = current.toMutableMap()
    for ((index, card) in nextCards.withIndex()) {
        val wasMatched = prevCards.getOrNull(index)?.isMatched == true
        if (card.isMatched && !wasMatched) {
            updated[card.pairId] = mover
        }
    }
    return updated
}

/** Encodes pair ownership as one saveable String ("0:ONE,3:TWO"). */
private fun encodeMemoryOwners(owners: Map<Int, PlayerId>): String =
    owners.entries.sortedBy { it.key }.joinToString(",") { "${it.key}:${it.value.name}" }

/** Decodes [encodeMemoryOwners]; a corrupt entry is skipped, never a crash. */
private fun decodeMemoryOwners(encoded: String): Map<Int, PlayerId> {
    if (encoded.isBlank()) return emptyMap()
    val owners = mutableMapOf<Int, PlayerId>()
    for (part in encoded.split(",")) {
        val pair = part.split(":")
        if (pair.size != 2) continue
        val pairId = pair[0].toIntOrNull() ?: continue
        val player = runCatching { PlayerId.valueOf(pair[1]) }.getOrNull() ?: continue
        owners[pairId] = player
    }
    return owners
}
