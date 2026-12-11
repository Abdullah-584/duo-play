package com.duoplay.app.domain.engine

import com.duoplay.app.domain.model.BotDifficulty
import com.duoplay.app.domain.model.PlayerId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.random.Random

/** Move in Reversi: place a disc on an empty square. */
data class ReversiMove(val row: Int, val col: Int)

/**
 * Reversi (Othello) on an 8x8 board. Player ONE plays first.
 * A move is legal only if it flips at least one opponent disc.
 * If a player has no legal move their turn is passed; two consecutive
 * passes, or a full board, ends the game. Winner is the player with
 * the most discs; equal discs is a draw.
 */
data class ReversiState(
    val board: List<List<PlayerId?>>,
    val currentPlayer: PlayerId = PlayerId.ONE,
    val consecutivePasses: Int = 0,
) {
    fun discCount(player: PlayerId): Int = board.sumOf { row -> row.count { it == player } }
    fun isFull(): Boolean = board.all { row -> row.all { it != null } }
    fun isGameOver(): Boolean = isFull() || consecutivePasses >= 2
}

class ReversiEngine {

    private val directions = listOf(
        -1 to -1, -1 to 0, -1 to 1,
        0 to -1, 0 to 1,
        1 to -1, 1 to 0, 1 to 1,
    )

    fun newGame(): ReversiState {
        val board = List(8) { MutableList<PlayerId?>(8) { null } }
        board[3][3] = PlayerId.ONE
        board[4][4] = PlayerId.ONE
        board[3][4] = PlayerId.TWO
        board[4][3] = PlayerId.TWO
        return ReversiState(board = board.map { it.toList() }, currentPlayer = PlayerId.ONE)
    }

    fun reset(): ReversiState = newGame()

    private fun inBounds(row: Int, col: Int): Boolean = row in 0..7 && col in 0..7

    private fun flipsInDirection(state: ReversiState, row: Int, col: Int, dRow: Int, dCol: Int, player: PlayerId): List<Pair<Int, Int>> {
        val opponent = player.other()
        val found = mutableListOf<Pair<Int, Int>>()
        var r = row + dRow
        var c = col + dCol
        while (inBounds(r, c)) {
            val cell = state.board[r][c]
            if (cell == opponent) {
                found.add(r to c)
            } else if (cell == player) {
                return found
            } else {
                return emptyList()
            }
            r += dRow
            c += dCol
        }
        return emptyList()
    }

    private fun flippedCells(state: ReversiState, move: ReversiMove, player: PlayerId): List<Pair<Int, Int>> {
        if (!inBounds(move.row, move.col)) return emptyList()
        if (state.board[move.row][move.col] != null) return emptyList()
        return directions.flatMap { (dRow, dCol) ->
            flipsInDirection(state, move.row, move.col, dRow, dCol, player)
        }
    }

    fun flippedCount(state: ReversiState, move: ReversiMove): Int =
        flippedCells(state, move, state.currentPlayer).size

    fun validMoves(state: ReversiState): List<ReversiMove> =
        validMovesFor(state, state.currentPlayer)

    fun validMovesFor(state: ReversiState, player: PlayerId): List<ReversiMove> {
        val moves = mutableListOf<ReversiMove>()
        for (row in 0..7) {
            for (col in 0..7) {
                if (state.board[row][col] == null) {
                    val move = ReversiMove(row, col)
                    if (flippedCells(state, move, player).isNotEmpty()) moves.add(move)
                }
            }
        }
        return moves
    }

    fun applyMove(state: ReversiState, move: ReversiMove): ReversiState {
        if (state.isGameOver()) return state
        val flips = flippedCells(state, move, state.currentPlayer)
        if (flips.isEmpty()) return state
        val newBoard = state.board.map { it.toMutableList() }
        newBoard[move.row][move.col] = state.currentPlayer
        for ((r, c) in flips) newBoard[r][c] = state.currentPlayer
        val nextPlayer = state.currentPlayer.other()
        return if (validMovesFor(state.copy(board = newBoard.map { it.toList() }), nextPlayer).isEmpty()) {
            if (validMovesFor(state.copy(board = newBoard.map { it.toList() }), state.currentPlayer).isEmpty()) {
                ReversiState(board = newBoard.map { it.toList() }, currentPlayer = state.currentPlayer, consecutivePasses = 2)
            } else {
                // Next player must pass; current player moves again.
                ReversiState(board = newBoard.map { it.toList() }, currentPlayer = state.currentPlayer, consecutivePasses = 1)
            }
        } else {
            ReversiState(board = newBoard.map { it.toList() }, currentPlayer = nextPlayer, consecutivePasses = 0)
        }
    }

    /**
     * Encodes a move as the LiveMove payload for online play, for
     * example `{"row":2,"col":3}`. The transport never interprets this
     * JSON.
     */
    fun moveToJson(move: ReversiMove): String =
        """{"row":${move.row},"col":${move.col}}"""

    /**
     * Decodes a LiveMove payload produced by [moveToJson]. Returns null
     * for malformed JSON or a missing, non-numeric or out-of-range row
     * or column, so a corrupt payload can never crash a game. A pass
     * payload is not a move and returns null here; use [isPassJson]
     * for those.
     */
    fun moveFromJson(moveJson: String): ReversiMove? {
        val obj = runCatching {
            Json.parseToJsonElement(moveJson).jsonObject
        }.getOrNull() ?: return null
        val row = obj["row"]?.jsonPrimitive?.asInt() ?: return null
        val col = obj["col"]?.jsonPrimitive?.asInt() ?: return null
        if (row !in 0..7 || col !in 0..7) return null
        return ReversiMove(row, col)
    }

    /** Encodes an explicit pass as a LiveMove payload: `{"type":"pass"}`. */
    fun passToJson(): String = """{"type":"pass"}"""

    /** True when [moveJson] is a pass payload produced by [passToJson]. */
    fun isPassJson(moveJson: String): Boolean {
        val obj = runCatching {
            Json.parseToJsonElement(moveJson).jsonObject
        }.getOrNull() ?: return false
        val type = obj["type"]?.jsonPrimitive?.let { if (it.isString) it.content else null }
        return type == "pass"
    }

    /** Strict JSON number parsing: a quoted string such as `"0"` is not a number. */
    private fun kotlinx.serialization.json.JsonPrimitive.asInt(): Int? =
        if (isString) null else intOrNull

    /** Explicit pass: only legal when the current player has no valid move. */
    fun pass(state: ReversiState): ReversiState {
        if (state.isGameOver()) return state
        if (validMoves(state).isNotEmpty()) return state
        val nextPlayer = state.currentPlayer.other()
        val passes = state.consecutivePasses + 1
        return if (passes >= 2 || validMovesFor(state, nextPlayer).isEmpty()) {
            state.copy(currentPlayer = nextPlayer, consecutivePasses = 2)
        } else {
            state.copy(currentPlayer = nextPlayer, consecutivePasses = passes)
        }
    }

    fun winner(state: ReversiState): PlayerId? {
        if (!state.isGameOver()) return null
        val one = state.discCount(PlayerId.ONE)
        val two = state.discCount(PlayerId.TWO)
        return when {
            one > two -> PlayerId.ONE
            two > one -> PlayerId.TWO
            else -> null
        }
    }

    fun isDraw(state: ReversiState): Boolean = state.isGameOver() && winner(state) == null

    fun botMove(state: ReversiState, difficulty: BotDifficulty, random: Random = Random.Default): ReversiMove? {
        val moves = validMoves(state)
        if (moves.isEmpty()) return null
        return when (difficulty) {
            BotDifficulty.EASY -> moves.random(random)
            BotDifficulty.MEDIUM -> {
                // Prefer corners, then edges, then most flips.
                val scored = moves.map { move ->
                    val corner = if ((move.row == 0 || move.row == 7) && (move.col == 0 || move.col == 7)) 100 else 0
                    val edge = if (move.row == 0 || move.row == 7 || move.col == 0 || move.col == 7) 10 else 0
                    corner + edge + flippedCount(state, move) to move
                }
                scored.maxByOrNull { it.first }?.second ?: moves.random(random)
            }
            BotDifficulty.HARD -> {
                // Most flips, tie-broken by corner preference, with slight randomness.
                val best = moves.maxOf { flippedCount(state, it) }
                val bestMoves = moves.filter { flippedCount(state, it) == best }
                val corners = bestMoves.filter { (it.row == 0 || it.row == 7) && (it.col == 0 || it.col == 7) }
                (corners.ifEmpty { bestMoves }).random(random)
            }
        }
    }
}
