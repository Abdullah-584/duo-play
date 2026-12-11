package com.duoplay.app.domain.engine

import com.duoplay.app.domain.model.BotDifficulty
import com.duoplay.app.domain.model.PlayerId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.random.Random

/** Ship types with their lengths. Each type is placed once per player. */
enum class ShipType(val size: Int) {
    CARRIER(5),
    BATTLESHIP(4),
    CRUISER(3),
    SUBMARINE(3),
    DESTROYER(2),
}

/** One placed ship: its type, the top-left (or top) cell, and its orientation. */
data class PlacedShip(
    val type: ShipType,
    val row: Int,
    val col: Int,
    val horizontal: Boolean,
) {
    /** All cells this ship occupies. */
    fun cells(): List<Pair<Int, Int>> =
        (0 until type.size).map { if (horizontal) row to col + it else row + it to col }
}

/** Result of firing one shot. */
enum class ShotResult { MISS, HIT, SUNK, ALREADY }

/** A shot at [row], [col] on the opponent's 10 by 10 board, each 0..9. */
data class BattleshipMove(val row: Int, val col: Int)

/**
 * Game state. [shotsOne] holds the cells player ONE has fired at, [shotsTwo] the
 * cells player TWO has fired at. Ship lists are `var` fields by design: the
 * contract specifies `placeShip` returning Boolean, so placement mutates the
 * state's ship list in place and reports success, while shots are applied with
 * copy-based [BattleshipEngine.applyMove].
 */
data class BattleshipState(
    val shotsOne: Set<Pair<Int, Int>> = emptySet(),
    val shotsTwo: Set<Pair<Int, Int>> = emptySet(),
    var shipsOne: List<PlacedShip> = emptyList(),
    var shipsTwo: List<PlacedShip> = emptyList(),
    val currentPlayer: PlayerId = PlayerId.ONE,
    val winner: PlayerId? = null,
)

/** Battleship engine on a 10 by 10 board. A hit grants another shot; a miss passes the turn. */
class BattleshipEngine {

    fun newGame(): BattleshipState = BattleshipState()

    /** The player whose opponent's fleet is fully sunk, or null while the game runs. */
    fun winner(state: BattleshipState): PlayerId? = when {
        allShipsSunk(state, PlayerId.TWO) -> PlayerId.ONE
        allShipsSunk(state, PlayerId.ONE) -> PlayerId.TWO
        else -> null
    }

    /** Battleship has no draw: a game ends when one fleet is sunk. */
    fun isDraw(state: BattleshipState): Boolean = false

    fun validMoves(state: BattleshipState): List<BattleshipMove> {
        if (winner(state) != null) return emptyList()
        val shot = if (state.currentPlayer == PlayerId.ONE) state.shotsOne else state.shotsTwo
        val moves = mutableListOf<BattleshipMove>()
        for (row in 0 until BOARD_SIZE) {
            for (col in 0 until BOARD_SIZE) {
                if (row to col !in shot) moves.add(BattleshipMove(row, col))
            }
        }
        return moves
    }

    /**
     * Places [ship] for [player] at ([row], [col]). Returns false, leaving the
     * state unchanged, when the ship would run off the board, overlap another
     * ship of the same player, or when that ship type is already placed.
     * On success the placement is added to the state's ship list and true is returned.
     */
    fun placeShip(
        state: BattleshipState,
        player: PlayerId,
        ship: ShipType,
        row: Int,
        col: Int,
        horizontal: Boolean,
    ): Boolean {
        val placed = PlacedShip(ship, row, col, horizontal)
        val cells = placed.cells()
        if (cells.any { (r, c) -> r !in 0 until BOARD_SIZE || c !in 0 until BOARD_SIZE }) return false
        val existing = if (player == PlayerId.ONE) state.shipsOne else state.shipsTwo
        if (existing.any { it.type == ship }) return false
        val occupied = existing.flatMap { it.cells() }.toSet()
        if (cells.any { it in occupied }) return false
        if (player == PlayerId.ONE) state.shipsOne = state.shipsOne + placed
        else state.shipsTwo = state.shipsTwo + placed
        return true
    }

    /** Fires one shot and returns the new state together with the shot's result. */
    fun shoot(state: BattleshipState, move: BattleshipMove): Pair<BattleshipState, ShotResult> {
        if (move.row !in 0 until BOARD_SIZE || move.col !in 0 until BOARD_SIZE) {
            return state to ShotResult.ALREADY
        }
        if (winner(state) != null) return state to ShotResult.ALREADY
        val shooter = state.currentPlayer
        val targetShips = if (shooter == PlayerId.ONE) state.shipsTwo else state.shipsOne
        val shots = if (shooter == PlayerId.ONE) state.shotsOne else state.shotsTwo
        val cell = move.row to move.col
        if (cell in shots) return state to ShotResult.ALREADY

        val newShots = shots + cell
        val hitShip = targetShips.firstOrNull { cell in it.cells() }
        val result = when {
            hitShip == null -> ShotResult.MISS
            hitShip.cells().all { it in newShots } -> ShotResult.SUNK
            else -> ShotResult.HIT
        }
        val nextState = if (shooter == PlayerId.ONE) {
            state.copy(shotsOne = newShots)
        } else {
            state.copy(shotsTwo = newShots)
        }
        // A hit (or sinking) grants another shot; a miss passes the turn.
        val withTurn = if (result == ShotResult.MISS) {
            nextState.copy(currentPlayer = shooter.other())
        } else {
            nextState
        }
        val win = winner(withTurn)
        return withTurn.copy(winner = win) to result
    }

    /**
     * Applies a shot, returning the new state. Repeating a shot, shooting off the
     * board, or shooting after the game is over returns the state unchanged.
     * The [ShotResult] is available from [shoot].
     */
    fun applyMove(state: BattleshipState, move: BattleshipMove): BattleshipState =
        shoot(state, move).first

    /**
     * Encodes a shot as the LiveMove payload for online play, for
     * example `{"type":"shot","row":3,"col":4}`. The transport never
     * interprets this JSON.
     */
    fun moveToJson(move: BattleshipMove): String =
        """{"type":"shot","row":${move.row},"col":${move.col}}"""

    /**
     * Decodes a LiveMove payload produced by [moveToJson]. Returns null
     * for malformed JSON, a missing or non-"shot" type, or a missing,
     * non-numeric or out-of-range row or column, so a corrupt payload
     * can never crash a game. Placement payloads are not shots and
     * return null here; use [placementFromJson] for those.
     */
    fun moveFromJson(moveJson: String): BattleshipMove? {
        val obj = runCatching {
            Json.parseToJsonElement(moveJson).jsonObject
        }.getOrNull() ?: return null
        val type = obj["type"]?.jsonPrimitive?.let { if (it.isString) it.content else null }
        if (type != "shot") return null
        val row = obj["row"]?.jsonPrimitive?.asInt() ?: return null
        val col = obj["col"]?.jsonPrimitive?.asInt() ?: return null
        if (row !in 0 until BOARD_SIZE || col !in 0 until BOARD_SIZE) return null
        return BattleshipMove(row, col)
    }

    /**
     * Encodes one player's full fleet placement as the LiveMove payload
     * for online play, for example
     * `{"type":"place","player":"ONE","ships":[{"type":"CARRIER","row":0,"col":0,"horizontal":true},...]}`.
     * Each player sends exactly one placement move, before any shot.
     */
    fun placementToJson(player: PlayerId, ships: List<PlacedShip>): String {
        val shipsJson = ships.joinToString(separator = ",") { ship ->
            """{"type":"${ship.type.name}","row":${ship.row},"col":${ship.col},"horizontal":${ship.horizontal}}"""
        }
        return """{"type":"place","player":"${player.name}","ships":[$shipsJson]}"""
    }

    /**
     * Decodes a placement payload produced by [placementToJson],
     * returning the player and their five ships, or null for malformed
     * JSON, a missing or non-"place" type, an unknown player, a fleet
     * that is not exactly the five ship types, or ships that run off
     * the board or overlap, so a corrupt placement can never crash a
     * game or reveal an illegal fleet.
     */
    fun placementFromJson(moveJson: String): Pair<PlayerId, List<PlacedShip>>? {
        val obj = runCatching {
            Json.parseToJsonElement(moveJson).jsonObject
        }.getOrNull() ?: return null
        val type = obj["type"]?.jsonPrimitive?.let { if (it.isString) it.content else null }
        if (type != "place") return null
        val playerName = obj["player"]?.jsonPrimitive?.let { if (it.isString) it.content else null }
            ?: return null
        val player = runCatching { PlayerId.valueOf(playerName) }.getOrNull() ?: return null
        val shipsArray = runCatching {
            obj["ships"]?.jsonArray
        }.getOrNull() ?: return null
        if (shipsArray.size != ShipType.entries.size) return null
        val ships = mutableListOf<PlacedShip>()
        for (element in shipsArray) {
            val shipObj = runCatching { element.jsonObject }.getOrNull() ?: return null
            val typeName = shipObj["type"]?.jsonPrimitive?.let { if (it.isString) it.content else null }
                ?: return null
            val shipType = runCatching { ShipType.valueOf(typeName) }.getOrNull() ?: return null
            val row = shipObj["row"]?.jsonPrimitive?.asInt() ?: return null
            val col = shipObj["col"]?.jsonPrimitive?.asInt() ?: return null
            val horizontal = shipObj["horizontal"]?.jsonPrimitive?.asBoolean() ?: return null
            ships.add(PlacedShip(shipType, row, col, horizontal))
        }
        if (!isValidPlacement(ships)) return null
        return player to ships
    }

    /** Strict JSON number parsing: a quoted string such as `"0"` is not a number. */
    private fun JsonPrimitive.asInt(): Int? =
        if (isString) null else intOrNull

    /** Strict JSON boolean parsing: a quoted string such as `"true"` is not a boolean. */
    private fun JsonPrimitive.asBoolean(): Boolean? =
        if (isString) null else booleanOrNull

    /**
     * True when [ships] is exactly the five ship types, every ship lies
     * fully on the board, and no two ships overlap.
     */
    fun isValidPlacement(ships: List<PlacedShip>): Boolean {
        if (ships.size != ShipType.entries.size) return false
        if (ships.map { it.type }.toSet().size != ShipType.entries.size) return false
        val cells = ships.flatMap { it.cells() }
        if (cells.any { (row, col) -> row !in 0 until BOARD_SIZE || col !in 0 until BOARD_SIZE }) return false
        if (cells.toSet().size != cells.size) return false
        return true
    }

    /**
     * Returns a new state with [ships] placed for [player], or null
     * when the fleet is invalid (see [isValidPlacement]). The original
     * state is left unchanged.
     */
    fun applyPlacement(
        state: BattleshipState,
        player: PlayerId,
        ships: List<PlacedShip>,
    ): BattleshipState? {
        if (!isValidPlacement(ships)) return null
        val copy = state.copy()
        if (player == PlayerId.ONE) copy.shipsOne = ships else copy.shipsTwo = ships
        return copy
    }

    /**
     * True when every cell of every ship of [player] has been hit by the opponent.
     * False while any ship is still unplaced or any cell is unhit.
     */
    fun allShipsSunk(state: BattleshipState, player: PlayerId): Boolean {
        val ships = if (player == PlayerId.ONE) state.shipsOne else state.shipsTwo
        if (ships.size != ShipType.entries.size) return false
        val shots = if (player == PlayerId.ONE) state.shotsTwo else state.shotsOne
        return ships.all { ship -> ship.cells().all { it in shots } }
    }

    /**
     * Bot move. EASY fires at a random unshot cell. MEDIUM hunts the cells next
     * to an unresolved hit, otherwise fires randomly. HARD also hunts next to
     * unresolved hits, then prefers unshot cells on a checkerboard parity, which
     * guarantees finding every ship of size 2 or more.
     */
    fun botMove(
        state: BattleshipState,
        difficulty: BotDifficulty,
        random: Random = Random.Default,
    ): BattleshipMove {
        val moves = validMoves(state)
        require(moves.isNotEmpty()) { "No legal moves available" }
        if (difficulty == BotDifficulty.EASY) return moves.random(random)
        val targets = huntTargets(state)
        if (targets.isNotEmpty()) return targets.random(random)
        if (difficulty == BotDifficulty.HARD) {
            val parity = moves.filter { (it.row + it.col) % 2 == 0 }
            if (parity.isNotEmpty()) return parity.random(random)
        }
        return moves.random(random)
    }

    /** Unshot cells adjacent to a hit that belongs to a ship not yet sunk. */
    private fun huntTargets(state: BattleshipState): List<BattleshipMove> {
        val shooter = state.currentPlayer
        val targetShips = if (shooter == PlayerId.ONE) state.shipsTwo else state.shipsOne
        val shots = if (shooter == PlayerId.ONE) state.shotsOne else state.shotsTwo
        val unresolvedHits = targetShips
            .filter { ship -> !ship.cells().all { it in shots } }
            .flatMap { ship -> ship.cells().filter { it in shots } }
        val targets = linkedSetOf<BattleshipMove>()
        for ((row, col) in unresolvedHits) {
            for ((dr, dc) in listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)) {
                val r = row + dr
                val c = col + dc
                if (r in 0 until BOARD_SIZE && c in 0 until BOARD_SIZE && r to c !in shots) {
                    targets.add(BattleshipMove(r, c))
                }
            }
        }
        return targets.toList()
    }

    companion object {
        const val BOARD_SIZE = 10
    }
}
