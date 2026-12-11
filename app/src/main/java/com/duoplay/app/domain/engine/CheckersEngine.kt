package com.duoplay.app.domain.engine

import com.duoplay.app.domain.model.BotDifficulty
import com.duoplay.app.domain.model.PlayerId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.random.Random

/** A piece on the board: a man or a king for either player. */
enum class CheckerPiece(val owner: PlayerId, val isKing: Boolean) {
    ONE(PlayerId.ONE, false),
    ONE_KING(PlayerId.ONE, true),
    TWO(PlayerId.TWO, false),
    TWO_KING(PlayerId.TWO, true),
}

/** A move from one square to another; a two-square diagonal step is a capture. */
data class CheckersMove(val fromRow: Int, val fromCol: Int, val toRow: Int, val toCol: Int)

/**
 * Immutable board state. Pieces sit on dark squares only. [mustContinueFrom]
 * holds the landing square of a capture when the same piece can capture again:
 * the player must keep jumping with that piece instead of ending the turn.
 */
data class CheckersState(
    val board: List<List<CheckerPiece?>> = initialBoard(),
    val currentPlayer: PlayerId = PlayerId.ONE,
    val mustContinueFrom: Pair<Int, Int>? = null,
)

/** Standard starting board: TWO on rows 0..2, ONE on rows 5..7, all on dark squares. */
private fun initialBoard(): List<List<CheckerPiece?>> =
    List(CheckersEngine.SIZE) { row ->
        List(CheckersEngine.SIZE) { col ->
            if ((row + col) % 2 == 0) {
                null
            } else {
                when (row) {
                    in 0..2 -> CheckerPiece.TWO
                    in 5..7 -> CheckerPiece.ONE
                    else -> null
                }
            }
        }
    }

/** Checkers engine: forced captures, multi-jumps, kings, full 8 by 8 board. */
class CheckersEngine {

    fun newGame(): CheckersState = CheckersState()

    /** Winner when the opponent has no pieces left or no legal move; null while the game runs. */
    fun winner(state: CheckersState): PlayerId? {
        if (!hasAnyPiece(state, PlayerId.ONE) || validMoves(state, PlayerId.ONE).isEmpty()) {
            return PlayerId.TWO
        }
        if (!hasAnyPiece(state, PlayerId.TWO) || validMoves(state, PlayerId.TWO).isEmpty()) {
            return PlayerId.ONE
        }
        return null
    }

    /** Checkers has no agreed draw rule here: a game ends when one side cannot move. */
    fun isDraw(state: CheckersState): Boolean = false

    /**
     * Legal moves for [player]. Captures are forced: when any capture exists,
     * only captures are returned. While [CheckersState.mustContinueFrom] is set,
     * only further captures by that piece are returned.
     */
    fun validMoves(state: CheckersState, player: PlayerId): List<CheckersMove> {
        val continueFrom = state.mustContinueFrom
        if (continueFrom != null && state.currentPlayer == player) {
            return capturesFrom(state, continueFrom.first, continueFrom.second)
        }
        val captures = mutableListOf<CheckersMove>()
        val steps = mutableListOf<CheckersMove>()
        for (row in 0 until SIZE) {
            for (col in 0 until SIZE) {
                val piece = state.board[row][col] ?: continue
                if (piece.owner != player) continue
                captures.addAll(capturesFrom(state, row, col))
                steps.addAll(stepsFrom(state, row, col))
            }
        }
        return if (captures.isNotEmpty()) captures else steps
    }

    /** Legal moves for the player whose turn it is. */
    fun validMoves(state: CheckersState): List<CheckersMove> = validMoves(state, state.currentPlayer)

    /** Illegal move (not in [validMoves]) returns the state unchanged. */
    fun applyMove(state: CheckersState, move: CheckersMove): CheckersState {
        if (move !in validMoves(state, state.currentPlayer)) return state
        val board = state.board.map { it.toMutableList() }
        val piece = board[move.fromRow][move.fromCol] ?: return state
        board[move.fromRow][move.fromCol] = null
        val isCapture = kotlin.math.abs(move.toRow - move.fromRow) == 2
        if (isCapture) {
            val jumpedRow = (move.fromRow + move.toRow) / 2
            val jumpedCol = (move.fromCol + move.toCol) / 2
            board[jumpedRow][jumpedCol] = null
        }
        val promoted = when {
            piece == CheckerPiece.ONE && move.toRow == 0 -> CheckerPiece.ONE_KING
            piece == CheckerPiece.TWO && move.toRow == SIZE - 1 -> CheckerPiece.TWO_KING
            else -> piece
        }
        board[move.toRow][move.toCol] = promoted
        val newBoard = board.map { it.toList() }
        // A capture that can continue with the same piece keeps the turn.
        val furtherCaptures = if (isCapture) {
            capturesFrom(state.copy(board = newBoard), move.toRow, move.toCol)
        } else {
            emptyList()
        }
        return if (furtherCaptures.isNotEmpty()) {
            state.copy(board = newBoard, mustContinueFrom = move.toRow to move.toCol)
        } else {
            state.copy(
                board = newBoard,
                currentPlayer = state.currentPlayer.other(),
                mustContinueFrom = null,
            )
        }
    }

    /**
     * Encodes a move as the LiveMove payload for online play, for
     * example `{"fr":5,"fc":2,"tr":4,"tc":3}`. Each landing of a
     * multi-jump chain is sent as its own move. The transport never
     * interprets this JSON.
     */
    fun moveToJson(move: CheckersMove): String =
        """{"fr":${move.fromRow},"fc":${move.fromCol},"tr":${move.toRow},"tc":${move.toCol}}"""

    /**
     * Decodes a LiveMove payload produced by [moveToJson]. Returns null
     * for malformed JSON or any missing, non-numeric or out-of-range
     * coordinate, so a corrupt payload can never crash a game.
     */
    fun moveFromJson(moveJson: String): CheckersMove? {
        val obj = runCatching {
            Json.parseToJsonElement(moveJson).jsonObject
        }.getOrNull() ?: return null
        val fromRow = obj["fr"]?.jsonPrimitive?.asInt() ?: return null
        val fromCol = obj["fc"]?.jsonPrimitive?.asInt() ?: return null
        val toRow = obj["tr"]?.jsonPrimitive?.asInt() ?: return null
        val toCol = obj["tc"]?.jsonPrimitive?.asInt() ?: return null
        if (fromRow !in 0 until SIZE || fromCol !in 0 until SIZE) return null
        if (toRow !in 0 until SIZE || toCol !in 0 until SIZE) return null
        return CheckersMove(fromRow, fromCol, toRow, toCol)
    }

    /** Strict JSON number parsing: a quoted string such as `"0"` is not a number. */
    private fun kotlinx.serialization.json.JsonPrimitive.asInt(): Int? =
        if (isString) null else intOrNull

    /**
     * Bot move. Captures are forced by the rules, so the bot always takes one
     * when available. Otherwise EASY and MEDIUM pick a random legal move; HARD
     * prefers a move that crowns a king, then a random legal move.
     */
    fun botMove(
        state: CheckersState,
        difficulty: BotDifficulty,
        random: Random = Random.Default,
    ): CheckersMove {
        val moves = validMoves(state, state.currentPlayer)
        require(moves.isNotEmpty()) { "No legal moves available" }
        if (difficulty == BotDifficulty.HARD) {
            val crowning = moves.filter { move ->
                val piece = state.board[move.fromRow][move.fromCol]
                (piece == CheckerPiece.ONE && move.toRow == 0) ||
                    (piece == CheckerPiece.TWO && move.toRow == SIZE - 1)
            }
            if (crowning.isNotEmpty()) return crowning.random(random)
        }
        return moves.random(random)
    }

    private fun capturesFrom(state: CheckersState, row: Int, col: Int): List<CheckersMove> {
        val piece = state.board[row][col] ?: return emptyList()
        val moves = mutableListOf<CheckersMove>()
        for ((dr, dc) in moveDirections(piece)) {
            val midRow = row + dr
            val midCol = col + dc
            val landRow = row + 2 * dr
            val landCol = col + 2 * dc
            if (landRow !in 0 until SIZE || landCol !in 0 until SIZE) continue
            val jumped = state.board.getOrNull(midRow)?.getOrNull(midCol) ?: continue
            if (jumped.owner == piece.owner) continue
            if (state.board[landRow][landCol] != null) continue
            moves.add(CheckersMove(row, col, landRow, landCol))
        }
        return moves
    }

    private fun stepsFrom(state: CheckersState, row: Int, col: Int): List<CheckersMove> {
        val piece = state.board[row][col] ?: return emptyList()
        val moves = mutableListOf<CheckersMove>()
        for ((dr, dc) in moveDirections(piece)) {
            val toRow = row + dr
            val toCol = col + dc
            if (toRow !in 0 until SIZE || toCol !in 0 until SIZE) continue
            if (state.board[toRow][toCol] != null) continue
            moves.add(CheckersMove(row, col, toRow, toCol))
        }
        return moves
    }

    /** Men move forward only (ONE up the board, TWO down); kings move both ways. */
    private fun moveDirections(piece: CheckerPiece): List<Pair<Int, Int>> {
        val forward = if (piece.owner == PlayerId.ONE) -1 else 1
        return if (piece.isKing) {
            listOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)
        } else {
            listOf(forward to -1, forward to 1)
        }
    }

    private fun hasAnyPiece(state: CheckersState, player: PlayerId): Boolean =
        state.board.any { row -> row.any { it?.owner == player } }

    companion object {
        const val SIZE = 8
    }
}
