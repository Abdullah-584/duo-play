package com.duoplay.app.domain.engine

import com.duoplay.app.domain.model.BotDifficulty
import com.duoplay.app.domain.model.PlayerId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.random.Random

/** A move places a mark on one cell of the 3 by 3 board, index 0..8, row-major. */
data class TicTacToeMove(val cell: Int)

/** Immutable board state. [board] holds 9 cells, row-major, null means empty. */
data class TicTacToeState(
    val board: List<PlayerId?> = List(9) { null },
    val currentPlayer: PlayerId = PlayerId.ONE,
    val winner: PlayerId? = null,
    val isDraw: Boolean = false,
)

/** Classic Tic Tac Toe engine. Pure Kotlin, no Android imports. */
class TicTacToeEngine {

    fun newGame(): TicTacToeState = TicTacToeState()

    fun winner(state: TicTacToeState): PlayerId? = computeWinner(state.board)

    fun isDraw(state: TicTacToeState): Boolean =
        state.board.all { it != null } && computeWinner(state.board) == null

    fun validMoves(state: TicTacToeState): List<TicTacToeMove> {
        if (winner(state) != null || isDraw(state)) return emptyList()
        return state.board.mapIndexedNotNull { index, cell ->
            if (cell == null) TicTacToeMove(index) else null
        }
    }

    /** Illegal move (out of range, occupied cell, or finished game) returns state unchanged. */
    fun applyMove(state: TicTacToeState, move: TicTacToeMove): TicTacToeState {
        if (move.cell !in 0..8) return state
        if (state.board[move.cell] != null) return state
        if (winner(state) != null || isDraw(state)) return state
        val board = state.board.toMutableList()
        board[move.cell] = state.currentPlayer
        val newBoard = board.toList()
        val win = computeWinner(newBoard)
        val draw = win == null && newBoard.all { it != null }
        return state.copy(
            board = newBoard,
            currentPlayer = state.currentPlayer.other(),
            winner = win,
            isDraw = draw,
        )
    }

    /**
     * Encodes a move as the LiveMove payload for online play, for
     * example `{"cell":4}`. The transport never interprets this JSON.
     */
    fun moveToJson(move: TicTacToeMove): String = """{"cell":${move.cell}}"""

    /**
     * Decodes a LiveMove payload produced by [moveToJson]. Returns null
     * for malformed JSON, a missing or non-numeric cell, or a cell
     * outside 0..8, so a corrupt payload can never crash a game.
     */
    fun moveFromJson(moveJson: String): TicTacToeMove? {
        val cell = runCatching {
            Json.parseToJsonElement(moveJson).jsonObject["cell"]
                ?.jsonPrimitive?.intOrNull
        }.getOrNull() ?: return null
        if (cell !in 0..8) return null
        return TicTacToeMove(cell)
    }

    /**
     * Bot move. EASY plays a random legal cell. MEDIUM takes a win, blocks a loss,
     * otherwise plays randomly. HARD takes a win, blocks a loss, then prefers the
     * centre, then a corner, then a random cell.
     */
    fun botMove(
        state: TicTacToeState,
        difficulty: BotDifficulty,
        random: Random = Random.Default,
    ): TicTacToeMove {
        val moves = validMoves(state)
        require(moves.isNotEmpty()) { "No legal moves available" }
        if (difficulty == BotDifficulty.EASY) return moves.random(random)
        val me = state.currentPlayer
        winningMove(state, me)?.let { return it }
        winningMove(state, me.other())?.let { return it }
        if (difficulty == BotDifficulty.HARD) {
            val centre = TicTacToeMove(4)
            if (centre in moves) return centre
            val corners = listOf(0, 2, 6, 8).map { TicTacToeMove(it) }.filter { it in moves }
            if (corners.isNotEmpty()) return corners.random(random)
        }
        return moves.random(random)
    }

    /** A move that would complete a line for [player], or null if there is none. */
    private fun winningMove(state: TicTacToeState, player: PlayerId): TicTacToeMove? {
        for (move in validMoves(state)) {
            val board = state.board.toMutableList()
            board[move.cell] = player
            if (computeWinner(board.toList()) == player) return move
        }
        return null
    }

    private fun computeWinner(board: List<PlayerId?>): PlayerId? {
        val lines = listOf(
            listOf(0, 1, 2), listOf(3, 4, 5), listOf(6, 7, 8),
            listOf(0, 3, 6), listOf(1, 4, 7), listOf(2, 5, 8),
            listOf(0, 4, 8), listOf(2, 4, 6),
        )
        for (line in lines) {
            val first = board[line[0]]
            if (first != null && line.all { board[it] == first }) return first
        }
        return null
    }
}
