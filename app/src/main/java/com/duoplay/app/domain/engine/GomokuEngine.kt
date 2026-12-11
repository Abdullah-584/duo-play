package com.duoplay.app.domain.engine

import com.duoplay.app.domain.model.BotDifficulty
import com.duoplay.app.domain.model.PlayerId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.random.Random

/** A move places a stone at [row], [col], each 0..14. */
data class GomokuMove(val row: Int, val col: Int)

/** Immutable board state: 15 by 15, row 0 is the top row, null means empty. */
data class GomokuState(
    val board: List<List<PlayerId?>> = List(SIZE) { List(SIZE) { null } },
    val currentPlayer: PlayerId = PlayerId.ONE,
    val winner: PlayerId? = null,
    val isDraw: Boolean = false,
) {
    companion object {
        const val SIZE = 15
    }
}

/** Gomoku engine: five or more stones in a row in any direction wins. */
class GomokuEngine {

    fun newGame(): GomokuState = GomokuState()

    fun winner(state: GomokuState): PlayerId? = computeWinner(state.board)

    fun isDraw(state: GomokuState): Boolean =
        state.board.all { row -> row.all { it != null } } && computeWinner(state.board) == null

    fun validMoves(state: GomokuState): List<GomokuMove> {
        if (winner(state) != null || isDraw(state)) return emptyList()
        val moves = mutableListOf<GomokuMove>()
        for (row in 0 until GomokuState.SIZE) {
            for (col in 0 until GomokuState.SIZE) {
                if (state.board[row][col] == null) moves.add(GomokuMove(row, col))
            }
        }
        return moves
    }

    /** Illegal move (out of range, occupied cell, finished game) returns state unchanged. */
    fun applyMove(state: GomokuState, move: GomokuMove): GomokuState {
        if (move.row !in 0 until GomokuState.SIZE || move.col !in 0 until GomokuState.SIZE) return state
        if (state.board[move.row][move.col] != null) return state
        if (winner(state) != null || isDraw(state)) return state
        val board = state.board.map { it.toMutableList() }
        board[move.row][move.col] = state.currentPlayer
        val newBoard = board.map { it.toList() }
        val win = computeWinner(newBoard)
        val draw = win == null && newBoard.all { row -> row.all { it != null } }
        return state.copy(
            board = newBoard,
            currentPlayer = state.currentPlayer.other(),
            winner = win,
            isDraw = draw,
        )
    }

    /**
     * Encodes a move as the LiveMove payload for online play, for
     * example `{"row":7,"col":7}`. The transport never interprets this JSON.
     */
    fun moveToJson(move: GomokuMove): String = """{"row":${move.row},"col":${move.col}}"""

    /**
     * Decodes a LiveMove payload produced by [moveToJson]. Returns null
     * for malformed JSON, a missing or non-numeric row or column, or a
     * row or column outside 0..14, so a corrupt payload can never crash
     * a game.
     */
    fun moveFromJson(moveJson: String): GomokuMove? {
        val (row, col) = runCatching {
            val obj = Json.parseToJsonElement(moveJson).jsonObject
            val row = obj["row"]?.jsonPrimitive?.intOrNull
            val col = obj["col"]?.jsonPrimitive?.intOrNull
            if (row == null || col == null) null else row to col
        }.getOrNull() ?: return null
        if (row !in 0 until GomokuState.SIZE || col !in 0 until GomokuState.SIZE) return null
        return GomokuMove(row, col)
    }

    /**
     * Bot move. EASY plays a random empty cell next to an existing stone (or the
     * centre on an empty board). MEDIUM and HARD first take a winning move, then
     * block an opponent win. HARD then picks the neighbouring cell with the most
     * friendly stones around it; MEDIUM picks a random neighbouring cell.
     */
    fun botMove(
        state: GomokuState,
        difficulty: BotDifficulty,
        random: Random = Random.Default,
    ): GomokuMove {
        val candidates = candidateMoves(state)
        require(candidates.isNotEmpty()) { "No legal moves available" }
        if (difficulty == BotDifficulty.EASY) return candidates.random(random)
        val me = state.currentPlayer
        for (move in candidates) {
            if (winsAfter(state, move, me)) return move
        }
        for (move in candidates) {
            if (winsAfter(state, move, me.other())) return move
        }
        if (difficulty == BotDifficulty.HARD) {
            val best = candidates.maxByOrNull { neighbouringStones(state, it, me) }
            if (best != null) return best
        }
        return candidates.random(random)
    }

    /** Empty cells adjacent to an existing stone; the centre if the board is empty. */
    private fun candidateMoves(state: GomokuState): List<GomokuMove> {
        val occupied = mutableListOf<Pair<Int, Int>>()
        for (row in 0 until GomokuState.SIZE) {
            for (col in 0 until GomokuState.SIZE) {
                if (state.board[row][col] != null) occupied.add(row to col)
            }
        }
        if (occupied.isEmpty()) return listOf(GomokuMove(7, 7))
        val candidates = linkedSetOf<GomokuMove>()
        for ((row, col) in occupied) {
            for (dr in -1..1) {
                for (dc in -1..1) {
                    if (dr == 0 && dc == 0) continue
                    val r = row + dr
                    val c = col + dc
                    if (r in 0 until GomokuState.SIZE && c in 0 until GomokuState.SIZE &&
                        state.board[r][c] == null
                    ) {
                        candidates.add(GomokuMove(r, c))
                    }
                }
            }
        }
        return candidates.toList()
    }

    private fun winsAfter(state: GomokuState, move: GomokuMove, player: PlayerId): Boolean {
        val board = state.board.map { it.toMutableList() }
        board[move.row][move.col] = player
        return hasFiveInRow(board.map { it.toList() }, move.row, move.col, player)
    }

    private fun neighbouringStones(state: GomokuState, move: GomokuMove, player: PlayerId): Int {
        var count = 0
        for (dr in -1..1) {
            for (dc in -1..1) {
                if (dr == 0 && dc == 0) continue
                val r = move.row + dr
                val c = move.col + dc
                if (r in 0 until GomokuState.SIZE && c in 0 until GomokuState.SIZE &&
                    state.board[r][c] == player
                ) {
                    count++
                }
            }
        }
        return count
    }

    private fun computeWinner(board: List<List<PlayerId?>>): PlayerId? {
        for (row in 0 until GomokuState.SIZE) {
            for (col in 0 until GomokuState.SIZE) {
                val player = board[row][col] ?: continue
                if (hasFiveInRow(board, row, col, player)) return player
            }
        }
        return null
    }

    private fun hasFiveInRow(
        board: List<List<PlayerId?>>,
        row: Int,
        col: Int,
        player: PlayerId,
    ): Boolean {
        val directions = listOf(0 to 1, 1 to 0, 1 to 1, 1 to -1)
        for ((dr, dc) in directions) {
            var count = 1
            var r = row + dr
            var c = col + dc
            while (r in 0 until GomokuState.SIZE && c in 0 until GomokuState.SIZE && board[r][c] == player) {
                count++
                r += dr
                c += dc
            }
            r = row - dr
            c = col - dc
            while (r in 0 until GomokuState.SIZE && c in 0 until GomokuState.SIZE && board[r][c] == player) {
                count++
                r -= dr
                c -= dc
            }
            if (count >= 5) return true
        }
        return false
    }
}
