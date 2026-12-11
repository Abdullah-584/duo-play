package com.duoplay.app.domain.engine

import com.duoplay.app.domain.model.BotDifficulty
import com.duoplay.app.domain.model.PlayerId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.random.Random

/**
 * A move draws one line. For a horizontal line, [row] is the dot row 0..4 and
 * [col] the box column 0..3. For a vertical line, [row] is the box row 0..3 and
 * [col] the dot column 0..4.
 */
data class DotsMove(val isHorizontal: Boolean, val row: Int, val col: Int)

/**
 * Immutable board state for a 4 by 4 grid of boxes (5 by 5 dots).
 * [hLines] is 5 rows by 4 columns, [vLines] is 4 rows by 5 columns,
 * [boxes] is 4 by 4 and holds the owner of each claimed box.
 */
data class DotsAndBoxesState(
    val hLines: List<List<Boolean>> = List(5) { List(4) { false } },
    val vLines: List<List<Boolean>> = List(4) { List(5) { false } },
    val boxes: List<List<PlayerId?>> = List(4) { List(4) { null } },
    val currentPlayer: PlayerId = PlayerId.ONE,
    val scoreOne: Int = 0,
    val scoreTwo: Int = 0,
)

/** Dots and Boxes engine: draw lines, claim boxes, a claimed box grants an extra turn. */
class DotsAndBoxesEngine {

    fun newGame(): DotsAndBoxesState = DotsAndBoxesState()

    fun winner(state: DotsAndBoxesState): PlayerId? {
        if (!state.boxes.all { row -> row.all { it != null } }) return null
        return when {
            state.scoreOne > state.scoreTwo -> PlayerId.ONE
            state.scoreTwo > state.scoreOne -> PlayerId.TWO
            else -> null
        }
    }

    fun isDraw(state: DotsAndBoxesState): Boolean =
        state.boxes.all { row -> row.all { it != null } } && state.scoreOne == state.scoreTwo

    fun validMoves(state: DotsAndBoxesState): List<DotsMove> {
        if (winner(state) != null || isDraw(state)) return emptyList()
        val moves = mutableListOf<DotsMove>()
        for (row in 0..4) {
            for (col in 0..3) {
                if (!state.hLines[row][col]) moves.add(DotsMove(isHorizontal = true, row = row, col = col))
            }
        }
        for (row in 0..3) {
            for (col in 0..4) {
                if (!state.vLines[row][col]) moves.add(DotsMove(isHorizontal = false, row = row, col = col))
            }
        }
        return moves
    }

    /** Illegal move (out of range, line already drawn, finished game) returns state unchanged. */
    fun applyMove(state: DotsAndBoxesState, move: DotsMove): DotsAndBoxesState {
        if (!isInBounds(move)) return state
        if (isDrawn(state, move)) return state
        if (winner(state) != null || isDraw(state)) return state

        val hLines = state.hLines.map { it.toMutableList() }
        val vLines = state.vLines.map { it.toMutableList() }
        if (move.isHorizontal) hLines[move.row][move.col] = true else vLines[move.row][move.col] = true
        val newHLines = hLines.map { it.toList() }
        val newVLines = vLines.map { it.toList() }

        // Boxes adjacent to the new line that are now complete.
        val completed = adjacentBoxes(move).filter { (row, col) ->
            state.boxes[row][col] == null && isBoxComplete(newHLines, newVLines, row, col)
        }
        var boxes = state.boxes
        var scoreOne = state.scoreOne
        var scoreTwo = state.scoreTwo
        if (completed.isNotEmpty()) {
            val mutableBoxes = state.boxes.map { it.toMutableList() }
            for ((row, col) in completed) {
                mutableBoxes[row][col] = state.currentPlayer
            }
            boxes = mutableBoxes.map { it.toList() }
            if (state.currentPlayer == PlayerId.ONE) scoreOne += completed.size else scoreTwo += completed.size
        }
        // Claiming at least one box grants an extra turn; otherwise the turn passes.
        val nextPlayer = if (completed.isNotEmpty()) state.currentPlayer else state.currentPlayer.other()
        return state.copy(
            hLines = newHLines,
            vLines = newVLines,
            boxes = boxes,
            currentPlayer = nextPlayer,
            scoreOne = scoreOne,
            scoreTwo = scoreTwo,
        )
    }

    /**
     * Encodes a move as the LiveMove payload for online play, for
     * example `{"h":true,"row":0,"col":1}`. The transport never
     * interprets this JSON.
     */
    fun moveToJson(move: DotsMove): String =
        """{"h":${move.isHorizontal},"row":${move.row},"col":${move.col}}"""

    /**
     * Decodes a LiveMove payload produced by [moveToJson]. Returns null
     * for malformed JSON, a missing or non-boolean `h`, missing or
     * non-numeric coordinates, or coordinates outside the board for
     * that line direction, so a corrupt payload can never crash a game.
     */
    fun moveFromJson(moveJson: String): DotsMove? {
        val obj = runCatching {
            Json.parseToJsonElement(moveJson).jsonObject
        }.getOrNull() ?: return null
        val isHorizontal = obj["h"]?.jsonPrimitive?.asBoolean() ?: return null
        val row = obj["row"]?.jsonPrimitive?.asInt() ?: return null
        val col = obj["col"]?.jsonPrimitive?.asInt() ?: return null
        if (isHorizontal) {
            if (row !in 0..4 || col !in 0..3) return null
        } else {
            if (row !in 0..3 || col !in 0..4) return null
        }
        return DotsMove(isHorizontal, row, col)
    }

    /** Strict JSON number parsing: a quoted string such as `"0"` is not a number. */
    private fun kotlinx.serialization.json.JsonPrimitive.asInt(): Int? =
        if (isString) null else intOrNull

    /** Strict JSON boolean parsing: a quoted string such as `"true"` is not a boolean. */
    private fun kotlinx.serialization.json.JsonPrimitive.asBoolean(): Boolean? =
        if (isString) null else booleanOrNull

    /**
     * Bot move. EASY plays a random legal line. MEDIUM takes a box-completing
     * line when one exists, otherwise plays randomly. HARD also takes a
     * box-completing line, then avoids drawing the third side of an open box
     * (which would hand the box to the opponent), otherwise plays randomly.
     */
    fun botMove(
        state: DotsAndBoxesState,
        difficulty: BotDifficulty,
        random: Random = Random.Default,
    ): DotsMove {
        val moves = validMoves(state)
        require(moves.isNotEmpty()) { "No legal moves available" }
        if (difficulty == BotDifficulty.EASY) return moves.random(random)
        completingMove(state)?.let { return it }
        if (difficulty == BotDifficulty.HARD) {
            val safe = moves.filter { !givesAwayBox(state, it) }
            if (safe.isNotEmpty()) return safe.random(random)
        }
        return moves.random(random)
    }

    /** A line that completes a box, or null if there is none. */
    private fun completingMove(state: DotsAndBoxesState): DotsMove? {
        for (move in validMoves(state)) {
            val next = applyMove(state, move)
            val gained = if (state.currentPlayer == PlayerId.ONE) {
                next.scoreOne - state.scoreOne
            } else {
                next.scoreTwo - state.scoreTwo
            }
            if (gained > 0) return move
        }
        return null
    }

    /** True if drawing [move] leaves an open box with three sides drawn. */
    private fun givesAwayBox(state: DotsAndBoxesState, move: DotsMove): Boolean {
        val next = applyMove(state, move)
        for ((row, col) in adjacentBoxes(move)) {
            if (next.boxes[row][col] == null && boxSideCount(next, row, col) == 3) return true
        }
        return false
    }

    private fun isInBounds(move: DotsMove): Boolean {
        return if (move.isHorizontal) {
            move.row in 0..4 && move.col in 0..3
        } else {
            move.row in 0..3 && move.col in 0..4
        }
    }

    private fun isDrawn(state: DotsAndBoxesState, move: DotsMove): Boolean {
        return if (move.isHorizontal) state.hLines[move.row][move.col] else state.vLines[move.row][move.col]
    }

    /** Boxes touching a line: one for an edge line, two for an interior line. */
    private fun adjacentBoxes(move: DotsMove): List<Pair<Int, Int>> {
        return if (move.isHorizontal) {
            buildList {
                if (move.row > 0) add(move.row - 1 to move.col)
                if (move.row < 4) add(move.row to move.col)
            }
        } else {
            buildList {
                if (move.col > 0) add(move.row to move.col - 1)
                if (move.col < 4) add(move.row to move.col)
            }
        }
    }

    private fun isBoxComplete(
        hLines: List<List<Boolean>>,
        vLines: List<List<Boolean>>,
        row: Int,
        col: Int,
    ): Boolean {
        return hLines[row][col] && hLines[row + 1][col] && vLines[row][col] && vLines[row][col + 1]
    }

    private fun boxSideCount(state: DotsAndBoxesState, row: Int, col: Int): Int {
        var count = 0
        if (state.hLines[row][col]) count++
        if (state.hLines[row + 1][col]) count++
        if (state.vLines[row][col]) count++
        if (state.vLines[row][col + 1]) count++
        return count
    }
}
