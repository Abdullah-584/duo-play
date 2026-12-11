package com.duoplay.app.domain.engine

import com.duoplay.app.domain.model.BotDifficulty
import com.duoplay.app.domain.model.PlayerId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.random.Random

/** A move drops a disc into a column, 0..6. */
data class ConnectFourMove(val column: Int)

/**
 * Immutable board state. [board] is 6 rows by 7 columns, row 0 is the top row,
 * null means empty. Discs rest on the lowest empty row of their column.
 */
data class ConnectFourState(
    val board: List<List<PlayerId?>> = List(ROWS) { List(COLUMNS) { null } },
    val currentPlayer: PlayerId = PlayerId.ONE,
    val winner: PlayerId? = null,
    val isDraw: Boolean = false,
) {
    companion object {
        const val ROWS = 6
        const val COLUMNS = 7
    }
}

/** Connect Four engine: 7 columns by 6 rows, win is 4 in a row in any direction. */
class ConnectFourEngine {

    fun newGame(): ConnectFourState = ConnectFourState()

    fun winner(state: ConnectFourState): PlayerId? = computeWinner(state.board)

    fun isDraw(state: ConnectFourState): Boolean =
        state.board.all { row -> row.all { it != null } } && computeWinner(state.board) == null

    fun validMoves(state: ConnectFourState): List<ConnectFourMove> {
        if (winner(state) != null || isDraw(state)) return emptyList()
        return (0 until ConnectFourState.COLUMNS)
            .filter { column -> state.board[0][column] == null }
            .map { ConnectFourMove(it) }
    }

    /** Illegal move (out of range, full column, or finished game) returns state unchanged. */
    fun applyMove(state: ConnectFourState, move: ConnectFourMove): ConnectFourState {
        if (move.column !in 0 until ConnectFourState.COLUMNS) return state
        if (state.board[0][move.column] != null) return state
        if (winner(state) != null || isDraw(state)) return state
        val row = lowestEmptyRow(state.board, move.column) ?: return state
        val board = state.board.map { it.toMutableList() }
        board[row][move.column] = state.currentPlayer
        val newBoard = board.map { it.toList() }
        val win = computeWinner(newBoard)
        val draw = win == null && newBoard.all { r -> r.all { it != null } }
        return state.copy(
            board = newBoard,
            currentPlayer = state.currentPlayer.other(),
            winner = win,
            isDraw = draw,
        )
    }

    /**
     * Encodes a move as the LiveMove payload for online play, for
     * example `{"column":3}`. The transport never interprets this JSON.
     */
    fun moveToJson(move: ConnectFourMove): String = """{"column":${move.column}}"""

    /**
     * Decodes a LiveMove payload produced by [moveToJson]. Returns null
     * for malformed JSON, a missing or non-numeric column, or a column
     * outside 0..6, so a corrupt payload can never crash a game.
     */
    fun moveFromJson(moveJson: String): ConnectFourMove? {
        val column = runCatching {
            Json.parseToJsonElement(moveJson).jsonObject["column"]
                ?.jsonPrimitive?.intOrNull
        }.getOrNull() ?: return null
        if (column !in 0 until ConnectFourState.COLUMNS) return null
        return ConnectFourMove(column)
    }

    /**
     * Bot move. EASY plays a random legal column. MEDIUM and HARD take a win, then
     * block an opponent win. HARD then prefers the centre column and works outwards
     * (3, 2, 4, 1, 5, 0, 6); MEDIUM picks randomly after win/block.
     */
    fun botMove(
        state: ConnectFourState,
        difficulty: BotDifficulty,
        random: Random = Random.Default,
    ): ConnectFourMove {
        val moves = validMoves(state)
        require(moves.isNotEmpty()) { "No legal moves available" }
        if (difficulty == BotDifficulty.EASY) return moves.random(random)
        val me = state.currentPlayer
        winningMove(state, me)?.let { return it }
        winningMove(state, me.other())?.let { return it }
        if (difficulty == BotDifficulty.HARD) {
            val preference = listOf(3, 2, 4, 1, 5, 0, 6)
            for (column in preference) {
                val move = ConnectFourMove(column)
                if (move in moves) return move
            }
        }
        return moves.random(random)
    }

    private fun lowestEmptyRow(board: List<List<PlayerId?>>, column: Int): Int? {
        for (row in ConnectFourState.ROWS - 1 downTo 0) {
            if (board[row][column] == null) return row
        }
        return null
    }

    /** A column drop that would complete four in a row for [player], or null. */
    private fun winningMove(state: ConnectFourState, player: PlayerId): ConnectFourMove? {
        for (move in validMoves(state)) {
            val row = lowestEmptyRow(state.board, move.column) ?: continue
            val board = state.board.map { it.toMutableList() }
            board[row][move.column] = player
            if (computeWinner(board.map { it.toList() }) == player) return move
        }
        return null
    }

    private fun computeWinner(board: List<List<PlayerId?>>): PlayerId? {
        val directions = listOf(0 to 1, 1 to 0, 1 to 1, 1 to -1)
        for (row in 0 until ConnectFourState.ROWS) {
            for (col in 0 until ConnectFourState.COLUMNS) {
                val player = board[row][col] ?: continue
                for ((dr, dc) in directions) {
                    var count = 0
                    var r = row
                    var c = col
                    while (r in 0 until ConnectFourState.ROWS &&
                        c in 0 until ConnectFourState.COLUMNS && board[r][c] == player
                    ) {
                        count++
                        r += dr
                        c += dc
                    }
                    if (count >= 4) return player
                }
            }
        }
        return null
    }
}
