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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.duoplay.app.domain.engine.BattleshipEngine
import com.duoplay.app.domain.engine.BattleshipMove
import com.duoplay.app.domain.engine.ShipType
import com.duoplay.app.domain.engine.ShotResult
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

private enum class BattlePhase { PLACING_ONE, PLACING_TWO, FIRING }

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
    var state by remember { mutableStateOf(engine.newGame()) }
    var phase by remember { mutableStateOf(BattlePhase.PLACING_ONE) }
    var placingIndex by rememberSaveable { mutableStateOf(0) }
    var horizontal by rememberSaveable { mutableStateOf(true) }
    // placeShip mutates the state's ship list in place, so this counter
    // forces recomposition after each placement (a copied equal state would not).
    var placementTick by rememberSaveable { mutableStateOf(0) }
    var lastShot by remember { mutableStateOf<ShotResult?>(null) }
    var scoreOne by rememberSaveable { mutableStateOf(0) }
    var scoreTwo by rememberSaveable { mutableStateOf(0) }

    // Live online play (flexible turn mode: a hit grants another shot,
    // so the engine, not alternation, decides whose turn it is).
    val onlineMoves by viewModel.onlineMoves.collectAsState()
    val onlineSlot by viewModel.onlinePlayerSlot.collectAsState()
    val onlineSyncState by viewModel.onlineSyncState.collectAsState()
    // True once this device has sent its own placement move.
    var ownPlacementSent by rememberSaveable { mutableStateOf(false) }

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

    // Replay every live move from a fresh game on each change, in
    // sequence order: placement moves first, then shots. Re-applying a
    // move onto the current state is NOT a no-op in every engine, so the
    // whole ordered list is replayed from engine.newGame() instead.
    // GameViewModel holds every accepted move in sequence order and
    // resets the list on startOnlineMatch, so the replay is exact and
    // also handles rejoining. Ships placed locally but not yet sent are
    // merged into the replay so they are not lost when a partner move
    // arrives mid-placement. The turn is published from the engine
    // state after each replay, so a hit keeps the turn with the shooter.
    LaunchedEffect(onlineMoves) {
        if (effectiveMode == GameMode.ONLINE) {
            val localOwnShips = if (onlineSlot == PlayerId.ONE) state.shipsOne else state.shipsTwo
            var next = engine.newGame()
            if (localOwnShips.size == ShipType.entries.size) {
                engine.applyPlacement(next, onlineSlot, localOwnShips)?.let { next = it }
            }
            for (move in onlineMoves) {
                val placement = engine.placementFromJson(move.moveJson)
                if (placement != null) {
                    engine.applyPlacement(next, placement.first, placement.second)?.let { next = it }
                    continue
                }
                val shot = engine.moveFromJson(move.moveJson) ?: continue
                next = engine.applyMove(next, shot)
            }
            if (next != state) state = next
            viewModel.setOnlineTurn(next.currentPlayer == onlineSlot)
        }
    }

    val winner = engine.winner(state)
    val gameOver = winner != null
    val placingShip = ShipType.entries.getOrNull(placingIndex)
    // In ONLINE mode each device places only its own fleet.
    val placingPlayer = if (effectiveMode == GameMode.ONLINE) onlineSlot
        else if (phase == BattlePhase.PLACING_ONE) PlayerId.ONE else PlayerId.TWO
    val ownShips = if (onlineSlot == PlayerId.ONE) state.shipsOne else state.shipsTwo
    val partnerShips = if (onlineSlot == PlayerId.ONE) state.shipsTwo else state.shipsOne
    val bothPlaced = ownShips.size == ShipType.entries.size &&
        partnerShips.size == ShipType.entries.size

    // Sends this device's full fleet as one placement move, once.
    fun sendOwnPlacement() {
        if (effectiveMode != GameMode.ONLINE || ownPlacementSent) return
        val ships = if (onlineSlot == PlayerId.ONE) state.shipsOne else state.shipsTwo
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
            if (winner == PlayerId.ONE) scoreOne++ else if (winner == PlayerId.TWO) scoreTwo++
            viewModel.recordMatch(winner, scoreOne, scoreTwo)
        }
    }

    // Bot places its ships automatically and fires with the engine bot.
    LaunchedEffect(phase, effectiveMode) {
        if (effectiveMode == GameMode.BOT && phase == BattlePhase.PLACING_TWO) {
            var placed = 0
            while (placed < ShipType.entries.size) {
                val ship = ShipType.entries[placed]
                var ok = false
                var guard = 0
                while (!ok && guard++ < 200) {
                    ok = engine.placeShip(
                        state, PlayerId.TWO, ship,
                        Random.Default.nextInt(10), Random.Default.nextInt(10),
                        Random.Default.nextBoolean(),
                    )
                }
                placed++
            }
            phase = BattlePhase.FIRING
        }
    }
    // State is a key so the bot shoots again after a hit (a hit grants
    // another shot and the turn does not pass).
    LaunchedEffect(state, phase, effectiveMode) {
        if (effectiveMode == GameMode.BOT && phase == BattlePhase.FIRING && state.currentPlayer == PlayerId.TWO && !gameOver) {
            delay(800)
            val move = engine.botMove(state, viewModel.session.difficulty, Random.Default)
            val (next, result) = engine.shoot(state, move)
            state = next
            lastShot = result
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
                    state, player, ship,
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
        state = engine.newGame()
        phase = BattlePhase.PLACING_ONE
        placingIndex = 0
        lastShot = null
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
        gameOver && winner == PlayerId.ONE -> "$nameOne sank the whole fleet"
        gameOver -> "$nameTwo sank the whole fleet"
        phase == BattlePhase.PLACING_ONE || phase == BattlePhase.PLACING_TWO ->
            if (effectiveMode == GameMode.ONLINE) {
                "Place your ${placingShip?.name?.lowercase()} (${placingShip?.size} cells)"
            } else if (phase == BattlePhase.PLACING_ONE) {
                "$nameOne: place your ${placingShip?.name?.lowercase()} (${placingShip?.size} cells)"
            } else {
                "$nameTwo: place your ${placingShip?.name?.lowercase()} (${placingShip?.size} cells)"
            }
        effectiveMode == GameMode.ONLINE && !bothPlaced -> "Waiting for your partner to place ships"
        effectiveMode == GameMode.ONLINE && onlineConfigured ->
            if (state.currentPlayer == onlineSlot) {
                "Your move: fire at your partner's fleet" + (lastShot?.let { " - last shot: ${it.name.lowercase()}" } ?: "")
            } else {
                "Waiting for your partner"
            }
        state.currentPlayer == PlayerId.ONE -> "$nameOne: fire at $nameTwo's fleet" + (lastShot?.let { " - last shot: ${it.name.lowercase()}" } ?: "")
        else -> if (effectiveMode == GameMode.BOT) "Bot is firing" else "$nameTwo: fire at $nameOne's fleet"
    }

    GameScreenScaffold(
        recordError = recordError,
        onRetryRecord = { viewModel.retryRecordMatch() },
        onDismissRecordError = { viewModel.clearRecordError() },
        title = GameType.BATTLESHIP.title,
        scoreOne = scoreOne,
        scoreTwo = scoreTwo,
        turnText = turnText,
        turnPlayer = if (gameOver || phase != BattlePhase.FIRING) {
            null
        } else {
            if (state.currentPlayer == PlayerId.ONE) PlayerSide.ONE else PlayerSide.TWO
        },
        turnPlayerName = if (state.currentPlayer == PlayerId.ONE) {
            nameOne
        } else if (effectiveMode == GameMode.BOT) {
            "Bot"
        } else {
            nameTwo
        },
        mode = effectiveMode,
        onlineConfigured = onlineConfigured,
        isPartnerTurn = effectiveMode == GameMode.ONLINE && onlineConfigured &&
            phase == BattlePhase.FIRING && state.currentPlayer != onlineSlot,
        playerOneName = nameOne,
        playerTwoName = nameTwo,
        onlineError = onlineConnection == OnlineConnectionState.ERROR,
        onPlayLocalInstead = { effectiveMode = GameMode.LOCAL },
        onBack = onExit,
        onRematch = { reset() },
        onHome = onExit,
        bestOf = viewModel.session.bestOf,
        round = if (gameOver) null else scoreOne + scoreTwo + 1,
        onlineConnection = onlineConnection,
        onRefresh = { reset() },
        rematchEnabled = gameOver,
    ) {
        val colors = DuoPlayThemeTokens.colors
        // Paper board card: empty sea is the line colour, a placed ship
        // is the placing player's fill, a hit is an X in the shooter's
        // fill, a miss is a plum dot. The fleet belongs to a player, so
        // its colour is that player's fill, never a generic primary.
        if (phase == BattlePhase.PLACING_ONE || phase == BattlePhase.PLACING_TWO) {
            val player = placingPlayer
            val placedCells = (if (player == PlayerId.ONE) state.shipsOne else state.shipsTwo)
                .flatMap { it.cells() }.toSet()
            val shipColor = if (player == PlayerId.ONE) colors.playerOne else colors.playerTwo
            PaperBoardCard {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                    .pointerInput(phase, placingIndex, horizontal, state) {
                        detectTapGestures { offset ->
                            val ship = placingShip ?: return@detectTapGestures
                            val step = size.width / 10f
                            val col = (offset.x / step).toInt().coerceIn(0, 9)
                            val row = (offset.y / step).toInt().coerceIn(0, 9)
                            val ok = engine.placeShip(state, player, ship, row, col, horizontal)
                            if (!ok) return@detectTapGestures
                            haptics.place()
                            placementTick++
                            if (placingIndex + 1 >= ShipType.entries.size) {
                                if (effectiveMode == GameMode.ONLINE) {
                                    sendOwnPlacement()
                                    phase = BattlePhase.FIRING
                                } else if (phase == BattlePhase.PLACING_ONE) {
                                    phase = BattlePhase.PLACING_TWO
                                    placingIndex = 0
                                } else {
                                    phase = BattlePhase.FIRING
                                }
                            } else {
                                placingIndex++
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
                    text = if (horizontal) "Horizontal" else "Vertical",
                    onClick = { horizontal = !horizontal },
                    primary = false,
                )
                DuoButton(onClick = {
                    autoPlace(player)
                    if (effectiveMode == GameMode.ONLINE) {
                        sendOwnPlacement()
                        phase = BattlePhase.FIRING
                    } else if (phase == BattlePhase.PLACING_ONE) {
                        phase = BattlePhase.PLACING_TWO
                        placingIndex = 0
                    } else {
                        phase = BattlePhase.FIRING
                    }
                }, text = "Auto place all")
            }
        } else {
            // Firing: the current player shoots at the opponent's fleet.
            // Only cells already shot at are marked (hit or miss); the
            // opponent's unshot ship positions are never shown.
            val targetShips = if (state.currentPlayer == PlayerId.ONE) state.shipsTwo else state.shipsOne
            val targetCells = targetShips.flatMap { it.cells() }.toSet()
            val shots = if (state.currentPlayer == PlayerId.ONE) state.shotsOne else state.shotsTwo
            Text(
                text = if (effectiveMode == GameMode.ONLINE && onlineConfigured) {
                    if (state.currentPlayer == onlineSlot) "Target: your partner's waters" else "Target: your waters"
                } else if (state.currentPlayer == PlayerId.ONE) {
                    "Target: $nameTwo's waters"
                } else {
                    "Target: $nameOne's waters"
                },
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
            )
            Spacer(modifier = Modifier.height(8.dp))
            // The shooter's hits are X marks in the shooter's fill.
            val hitColor = if (state.currentPlayer == PlayerId.ONE) colors.playerOne else colors.playerTwo
            PaperBoardCard {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                    .pointerInput(state, gameOver) {
                        detectTapGestures { offset ->
                            if (gameOver) return@detectTapGestures
                            if (effectiveMode == GameMode.BOT && state.currentPlayer == PlayerId.TWO) return@detectTapGestures
                            if (effectiveMode == GameMode.ONLINE) {
                                // No shots until both fleets are placed.
                                if (!bothPlaced) return@detectTapGestures
                                if (onlineConfigured) {
                                    // Two devices: only shoot on this
                                    // device's turn, judged by the engine
                                    // (a hit grants another shot), and
                                    // never while a partner move is still
                                    // missing, or the boards diverge.
                                    if (state.currentPlayer != onlineSlot) return@detectTapGestures
                                    if (onlineSyncState.bufferedMoves.isNotEmpty()) return@detectTapGestures
                                }
                            }
                            val step = size.width / 10f
                            val col = (offset.x / step).toInt().coerceIn(0, 9)
                            val row = (offset.y / step).toInt().coerceIn(0, 9)
                            val mover = state.currentPlayer
                            val (next, result) = engine.shoot(state, BattleshipMove(row, col))
                            if (next != state) {
                                state = next
                                haptics.place()
                                lastShot = result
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
                    scoreOne,
                    scoreTwo,
                    "Score: $nameOne $scoreOne - $scoreTwo $nameTwo.",
                )
            }
        }
    }
}
