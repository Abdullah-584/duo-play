package com.duoplay.app.presentation.screens.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.R
import com.duoplay.app.core.util.GameBoardSnapshot
import com.duoplay.app.core.util.rangeToApply
import com.duoplay.app.domain.engine.BattleshipEngine
import com.duoplay.app.domain.engine.BattleshipMove
import com.duoplay.app.domain.engine.ShipType
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.PlayerId
import com.duoplay.app.core.theme.DuoPlayThemeTokens
import com.duoplay.app.presentation.viewmodel.GameViewModel
import com.duoplay.app.presentation.components.DuoButton
import com.duoplay.app.presentation.components.PaperBoardCard
import com.duoplay.app.presentation.components.PlayerSide
import com.duoplay.app.presentation.components.rememberGatedHaptics
import com.duoplay.app.presentation.viewmodel.OnlineConnectionState
import kotlinx.coroutines.delay
import java.util.UUID
import kotlin.random.Random

private typealias BattlePhase = GameBoardSnapshot.BattleshipPhase

/**
 * Battleship, wired to BattleshipEngine: ShipType placement via placeShip,
 * firing via shoot (which returns the new state plus the ShotResult), win
 * detection via winner. A hit grants another shot; a miss passes the turn.
 * In ONLINE mode each player places ships locally, then sends one placement
 * move with the whole fleet; no shots are allowed until both placements
 * have arrived. The opponent's ship positions are never shown: the
 * tracking board only marks cells that were already shot at.
 */
@Composable
fun BattleshipScreen(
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
    val onlineConnection by viewModel.onlineConnection.collectAsState()
    // Phase 6: whether the result screen asked for a rematch
    // (see GameViewModel.rematchRequested). Read at composition
    // time, so the record effect, the restart effect and the
    // result navigation below all agree about a rematch return.
    val rematchRequested by viewModel.rematchRequested.collectAsState()
    var effectiveMode by remember { mutableStateOf(mode) }
    val engine = remember { BattleshipEngine() }
    // Board survives rotation and process death (Phase 3 item 1):
    // the full local state (fleet, shots, turn, phase, placing
    // progress, scores) encodes to one String that rememberSaveable
    // persists. A corrupt snapshot restarts the game instead of
    // crashing. In ONLINE mode the fold below overwrites
    // board.state from the move list, which stays the source of
    // truth; the snapshot only preserves the local game and the
    // display until the fold replays.
    var board by rememberSaveable(
        stateSaver = Saver(
            save = { GameBoardSnapshot.encodeBattleship(it) },
            restore = { GameBoardSnapshot.decodeBattleship(it) ?: GameBoardSnapshot.BattleshipBoard() },
        ),
    ) { mutableStateOf(GameBoardSnapshot.BattleshipBoard()) }
    // placeShip mutates the state's ship list in place, so this counter
    // forces recomposition after each placement (a copied equal state would not).
    var placementTick by remember { mutableStateOf(0) }

    // Live online play (flexible turn mode: a hit grants another shot,
    // so the engine, not alternation, decides whose turn it is).
    val onlineMoves by viewModel.onlineMoves.collectAsState()
    val onlineIsMyTurn by viewModel.onlineIsMyTurn.collectAsState()
    val onlineMatchId by viewModel.onlineMatchId.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    val onlineSyncState by viewModel.onlineSyncState.collectAsState()
    // True once this device has sent its own placement move.
    var ownPlacementSent by rememberSaveable { mutableStateOf(false) }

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
        gameType = GameType.BATTLESHIP,
        winnerId = null,
        scoreOne = 0,
        scoreTwo = 0,
        playedAtEpochMs = System.currentTimeMillis(),
        mode = GameMode.ONLINE,
    )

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

    // Phase 2 incremental fold: fold only the new tail of the move
    // list (placements first, then shots) onto the already-folded
    // board, kept separate from the displayed state (which
    // already includes this device's optimistic shot/placement,
    // arriving again in the list). A range starting at 0 (first
    // fold, rejoin, list reset) rebuilds from a fresh game, exactly
    // as the old full replay did. Ships placed locally but not yet
    // sent are merged into the display so they are not lost when a
    // partner move arrives mid-placement (a copy, so local
    // placement mutations never leak into the folded board). The
    // turn is published on every run: true while either fleet is
    // still placing (both devices place at once), then the folded
    // current player, so a hit keeps the turn with the shooter.
    var appliedOnlineCount by remember(onlineMatchId) { mutableIntStateOf(0) }
    var foldedOnlineState by remember(onlineMatchId) { mutableStateOf(engine.newGame()) }
    LaunchedEffect(onlineMoves, onlineSlot, onlineMatchId) {
        if (effectiveMode == GameMode.ONLINE) {
            val range = rangeToApply(appliedOnlineCount, onlineMoves.size)
            if (range != null) {
                var next = if (range.first == 0) engine.newGame() else foldedOnlineState
                for (i in range) {
                    val placement = engine.placementFromJson(onlineMoves[i].moveJson)
                    if (placement != null) {
                        engine.applyPlacement(next, placement.first, placement.second)?.let { next = it }
                        continue
                    }
                    val shot = engine.moveFromJson(onlineMoves[i].moveJson) ?: continue
                    next = engine.applyMove(next, shot)
                }
                foldedOnlineState = next
                appliedOnlineCount = onlineMoves.size
                val localOwnShips = if (onlineSlot == PlayerId.ONE) board.state.shipsOne else board.state.shipsTwo
                val foldedOwnShips = if (onlineSlot == PlayerId.ONE) next.shipsOne else next.shipsTwo
                var display = next
                if (localOwnShips.size == ShipType.entries.size &&
                    foldedOwnShips.size != ShipType.entries.size
                ) {
                    engine.applyPlacement(display, onlineSlot, localOwnShips.toList())
                        ?.let { display = it }
                }
                if (display != board.state) board = board.copy(state = display)
            } else if (onlineMoves.isEmpty() && foldedOnlineState != board.state) {
                // New match (incl. start-new from a resume offer):
                // reset the display with the folded board even
                // though no move has arrived yet.
                board = board.copy(state = foldedOnlineState)
            }
            val folded = foldedOnlineState
            val bothPlacedFolded = folded.shipsOne.size == ShipType.entries.size &&
                folded.shipsTwo.size == ShipType.entries.size
            viewModel.setOnlineTurn(!bothPlacedFolded || folded.currentPlayer == onlineSlot)
        }
    }

    val winner = engine.winner(board.state)
    val gameOver = winner != null
    val placingShip = ShipType.entries.getOrNull(board.placingIndex)
    // In ONLINE mode each device places only its own fleet.
    val placingPlayer = if (effectiveMode == GameMode.ONLINE) onlineSlot
        else if (board.phase == BattlePhase.PLACING_ONE) PlayerId.ONE else PlayerId.TWO
    val ownShips = if (onlineSlot == PlayerId.ONE) board.state.shipsOne else board.state.shipsTwo
    val partnerShips = if (onlineSlot == PlayerId.ONE) board.state.shipsTwo else board.state.shipsOne
    val bothPlaced = ownShips.size == ShipType.entries.size &&
        partnerShips.size == ShipType.entries.size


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
            board = board.copy(
                phase = BattlePhase.PLACING_ONE,
                placingIndex = 0,
                lastShot = null,
            )
            ownPlacementSent = false
        }
    }

    // Sends this device's full fleet as one placement move, once.
    fun sendOwnPlacement() {
        if (effectiveMode != GameMode.ONLINE || ownPlacementSent) return
        val ships = if (onlineSlot == PlayerId.ONE) board.state.shipsOne else board.state.shipsTwo
        if (ships.size != ShipType.entries.size) return
        ownPlacementSent = true
        viewModel.sendOnlineMove(
            engine.placementToJson(onlineSlot, ships),
            viewModel.nextOnlineSequence(),
            onlineSlot,
        )
    }

    LaunchedEffect(gameOver) {
        if (gameOver && !rematchRequested) {
            board = if (winner == PlayerId.ONE) board.copy(scoreOne = board.scoreOne + 1) else if (winner == PlayerId.TWO) board.copy(scoreTwo = board.scoreTwo + 1) else board
            viewModel.recordMatch(winner, board.scoreOne, board.scoreTwo)
        }
    }

    // Bot places its ships automatically and fires with the engine bot.
    LaunchedEffect(board.phase, effectiveMode) {
        if (effectiveMode == GameMode.BOT && board.phase == BattlePhase.PLACING_TWO) {
            var placed = 0
            while (placed < ShipType.entries.size) {
                val ship = ShipType.entries[placed]
                var ok = false
                var guard = 0
                while (!ok && guard++ < 200) {
                    ok = engine.placeShip(
                        board.state, PlayerId.TWO, ship,
                        Random.Default.nextInt(10), Random.Default.nextInt(10),
                        Random.Default.nextBoolean(),
                    )
                }
                placed++
            }
            board = board.copy(phase = BattlePhase.FIRING)
        }
    }
    // State is a key so the bot shoots again after a hit (a hit grants
    // another shot and the turn does not pass).
    LaunchedEffect(board.state, board.phase, effectiveMode) {
        if (effectiveMode == GameMode.BOT && board.phase == BattlePhase.FIRING && board.state.currentPlayer == PlayerId.TWO && !gameOver) {
            delay(800)
            val move = engine.botMove(board.state, viewModel.session.difficulty, Random.Default)
            val (next, result) = engine.shoot(board.state, move)
            board = board.copy(state = next, lastShot = result)
        }
    }

    fun autoPlace(player: PlayerId) {
        var placed = 0
        while (placed < ShipType.entries.size) {
            val ship = ShipType.entries[placed]
            var ok = false
            var guard = 0
            while (!ok && guard++ < 200) {
                ok = engine.placeShip(
                    board.state, player, ship,
                    Random.Default.nextInt(10), Random.Default.nextInt(10),
                    Random.Default.nextBoolean(),
                )
            }
            placed++
        }
        // Force recomposition: placeShip mutates the state's ship list.
        placementTick++
    }

    fun reset() {
        board = GameBoardSnapshot.BattleshipBoard(
            horizontal = board.horizontal,
            scoreOne = board.scoreOne,
            scoreTwo = board.scoreTwo,
        )
        ownPlacementSent = false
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
        gameOver && winner == PlayerId.ONE -> stringResource(R.string.games_battleship_sank_the_whole_fleet, nameOne)
        gameOver -> stringResource(R.string.games_battleship_sank_the_whole_fleet, nameTwo)
        board.phase == BattlePhase.PLACING_ONE || board.phase == BattlePhase.PLACING_TWO ->
            if (effectiveMode == GameMode.ONLINE) {
                stringResource(R.string.games_battleship_place_your_cells, placingShip?.name?.lowercase() ?: "", placingShip?.size ?: 0)
            } else if (board.phase == BattlePhase.PLACING_ONE) {
                stringResource(R.string.games_battleship_place_your_cells_2, nameOne, placingShip?.name?.lowercase() ?: "", placingShip?.size ?: 0)
            } else {
                stringResource(R.string.games_battleship_place_your_cells_2, nameTwo, placingShip?.name?.lowercase() ?: "", placingShip?.size ?: 0)
            }
        effectiveMode == GameMode.ONLINE && !bothPlaced -> stringResource(R.string.games_battleship_waiting_for_your_partner_to_place)
        effectiveMode == GameMode.ONLINE && onlineConfigured ->
            if (board.state.currentPlayer == onlineSlot) {
                stringResource(R.string.games_battleship_your_move_fire_at_your_partner) + (board.lastShot?.let { context.getString(R.string.games_battleship_last_shot, it.name.lowercase()) } ?: "")
            } else {
                stringResource(R.string.games_waiting_for_partner_text)
            }
        board.state.currentPlayer == PlayerId.ONE -> stringResource(R.string.games_battleship_fire_at_s_fleet, nameOne, nameTwo) + (board.lastShot?.let { context.getString(R.string.games_battleship_last_shot, it.name.lowercase()) } ?: "")
        else -> if (effectiveMode == GameMode.BOT) stringResource(R.string.games_battleship_bot_is_firing) else stringResource(R.string.games_battleship_fire_at_s_fleet, nameTwo, nameOne)
    }

    GameScreenScaffold(
        recordError = recordError,
        onRetryRecord = { viewModel.retryRecordMatch() },
        onDismissRecordError = { viewModel.clearRecordError() },
        title = GameType.BATTLESHIP.title,
        scoreOne = board.scoreOne,
        scoreTwo = board.scoreTwo,
        turnText = turnText,
        turnPlayer = if (gameOver || board.phase != BattlePhase.FIRING) {
            null
        } else {
            if (board.state.currentPlayer == PlayerId.ONE) PlayerSide.ONE else PlayerSide.TWO
        },
        turnPlayerName = if (board.state.currentPlayer == PlayerId.ONE) {
            nameOne
        } else if (effectiveMode == GameMode.BOT) {
            stringResource(R.string.bot)
        } else {
            nameTwo
        },
        mode = effectiveMode,
        onlineConfigured = onlineConfigured,
        isPartnerTurn = effectiveMode == GameMode.ONLINE && onlineConfigured &&
            board.phase == BattlePhase.FIRING && board.state.currentPlayer != onlineSlot,
        playerOneName = nameOne,
        playerTwoName = nameTwo,
        onlineError = onlineConnection == OnlineConnectionState.ERROR,
        onPlayLocalInstead = { effectiveMode = GameMode.LOCAL },
        onBack = onExit,
        onRematch = { reset() },
        onHome = onExit,
        bestOf = viewModel.session.bestOf,
        round = if (gameOver) null else board.scoreOne + board.scoreTwo + 1,
        viewModel = viewModel,
        onRetryOnline = { startOnline() },
        onRefresh = { reset() },
        rematchEnabled = gameOver,
    ) {
        val colors = DuoPlayThemeTokens.colors
        // Paper board card: empty sea is the line colour, a placed ship
        // is the placing player's fill, a hit is an X in the shooter's
        // fill, a miss is a plum dot. The fleet belongs to a player, so
        // its colour is that player's fill, never a generic primary.
        if (board.phase == BattlePhase.PLACING_ONE || board.phase == BattlePhase.PLACING_TWO) {
            val player = placingPlayer
            val placedCells = (if (player == PlayerId.ONE) board.state.shipsOne else board.state.shipsTwo)
                .flatMap { it.cells() }.toSet()
            val shipColor = if (player == PlayerId.ONE) colors.playerOne else colors.playerTwo
            PaperBoardCard {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                    .pointerInput(board.phase, board.placingIndex, board.horizontal, board.state, onlineInputEnabled) {
                        detectTapGestures { offset ->
                            // Online placement waits for READY like
                            // every other online input.
                            if (!onlineInputEnabled) return@detectTapGestures
                            val ship = placingShip ?: return@detectTapGestures
                            val step = size.width / 10f
                            val col = (offset.x / step).toInt().coerceIn(0, 9)
                            val row = (offset.y / step).toInt().coerceIn(0, 9)
                            val ok = engine.placeShip(board.state, player, ship, row, col, board.horizontal)
                            if (!ok) return@detectTapGestures
                            haptics.place()
                            placementTick++
                            if (board.placingIndex + 1 >= ShipType.entries.size) {
                                if (effectiveMode == GameMode.ONLINE) {
                                    sendOwnPlacement()
                                    board = board.copy(phase = BattlePhase.FIRING)
                                } else if (board.phase == BattlePhase.PLACING_ONE) {
                                    board = board.copy(
                                        phase = BattlePhase.PLACING_TWO,
                                        placingIndex = 0,
                                    )
                                } else {
                                    board = board.copy(phase = BattlePhase.FIRING)
                                }
                            } else {
                                board = board.copy(placingIndex = board.placingIndex + 1)
                            }
                        }
                    },
                ) {
                    val step = size.width / 10f
                    for (r in 0 until 10) {
                        for (c in 0 until 10) {
                            drawRect(
                                color = if (r to c in placedCells) shipColor else colors.line,
                                topLeft = Offset(c * step + 1, r * step + 1),
                                size = Size(step - 2, step - 2),
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DuoButton(
                    text = if (board.horizontal) stringResource(R.string.games_battleship_horizontal) else stringResource(R.string.games_battleship_vertical),
                    onClick = { board = board.copy(horizontal = !board.horizontal) },
                    primary = false,
                )
                DuoButton(onClick = {
                    if (!onlineInputEnabled) return@DuoButton
                    autoPlace(player)
                    if (effectiveMode == GameMode.ONLINE) {
                        sendOwnPlacement()
                        board = board.copy(phase = BattlePhase.FIRING)
                    } else if (board.phase == BattlePhase.PLACING_ONE) {
                        board = board.copy(
                            phase = BattlePhase.PLACING_TWO,
                            placingIndex = 0,
                        )
                    } else {
                        board = board.copy(phase = BattlePhase.FIRING)
                    }
                }, text = stringResource(R.string.games_battleship_auto_place_all))
            }
        } else {
            // Firing: the current player shoots at the opponent's fleet.
            // Only cells already shot at are marked (hit or miss); the
            // opponent's unshot ship positions are never shown.
            val targetShips = if (board.state.currentPlayer == PlayerId.ONE) board.state.shipsTwo else board.state.shipsOne
            val targetCells = targetShips.flatMap { it.cells() }.toSet()
            val shots = if (board.state.currentPlayer == PlayerId.ONE) board.state.shotsOne else board.state.shotsTwo
            Text(
                text = if (effectiveMode == GameMode.ONLINE && onlineConfigured) {
                    if (board.state.currentPlayer == onlineSlot) stringResource(R.string.games_battleship_target_your_partner_s_waters) else stringResource(R.string.games_battleship_target_your_waters)
                } else if (board.state.currentPlayer == PlayerId.ONE) {
                    stringResource(R.string.games_battleship_target_s_waters, nameTwo)
                } else {
                    stringResource(R.string.games_battleship_target_s_waters, nameOne)
                },
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            Spacer(modifier = Modifier.height(8.dp))
            // The shooter's hits are X marks in the shooter's fill.
            val hitColor = if (board.state.currentPlayer == PlayerId.ONE) colors.playerOne else colors.playerTwo
            PaperBoardCard {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                    .pointerInput(board.state, gameOver, onlineInputEnabled, onlineSyncState, bothPlaced) {
                        detectTapGestures { offset ->
                            if (gameOver) return@detectTapGestures
                            if (effectiveMode == GameMode.BOT && board.state.currentPlayer == PlayerId.TWO) return@detectTapGestures
                            if (effectiveMode == GameMode.ONLINE) {
                                // No shots until both fleets are placed,
                                // and only once READY and on this
                                // device's turn (published from the
                                // folded state; a hit grants another
                                // shot), never while a partner move is
                                // still missing, or the boards diverge.
                                if (!bothPlaced) return@detectTapGestures
                                if (!onlineInputEnabled) return@detectTapGestures
                                if (onlineConfigured && onlineSyncState.bufferedMoves.isNotEmpty()) return@detectTapGestures
                            }
                            val step = size.width / 10f
                            val col = (offset.x / step).toInt().coerceIn(0, 9)
                            val row = (offset.y / step).toInt().coerceIn(0, 9)
                            val mover = board.state.currentPlayer
                            val (next, result) = engine.shoot(board.state, BattleshipMove(row, col))
                            if (next != board.state) {
                                board = board.copy(state = next, lastShot = result)
                                haptics.place()
                                if (effectiveMode == GameMode.ONLINE) {
                                    viewModel.sendOnlineMove(
                                        engine.moveToJson(BattleshipMove(row, col)),
                                        viewModel.nextOnlineSequence(),
                                        mover,
                                    )
                                    viewModel.setOnlineTurn(next.currentPlayer == onlineSlot)
                                }
                            }
                        }
                    },
                ) {
                    val step = size.width / 10f
                    for (r in 0 until 10) {
                        for (c in 0 until 10) {
                            val cell = r to c
                            val wasShot = cell in shots
                            val isHit = wasShot && cell in targetCells
                            drawRect(
                                color = colors.line,
                                topLeft = Offset(c * step + 1, r * step + 1),
                                size = Size(step - 2, step - 2),
                            )
                            if (wasShot) {
                                if (isHit) {
                                    drawLine(
                                        hitColor,
                                        Offset(c * step + 4, r * step + 4),
                                        Offset((c + 1) * step - 4, (r + 1) * step - 4),
                                        strokeWidth = 6f,
                                        cap = StrokeCap.Round,
                                    )
                                    drawLine(
                                        hitColor,
                                        Offset((c + 1) * step - 4, r * step + 4),
                                        Offset(c * step + 4, (r + 1) * step - 4),
                                        strokeWidth = 6f,
                                        cap = StrokeCap.Round,
                                    )
                                } else {
                                    drawCircle(
                                        colors.bodyText,
                                        radius = step * 0.18f,
                                        center = Offset(c * step + step / 2, r * step + step / 2),
                                    )
                                }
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
                    board.scoreOne,
                    board.scoreTwo,
                    context.getString(R.string.games_score_line, nameOne, board.scoreOne, board.scoreTwo, nameTwo),
                )
            }
        }
    }
}
