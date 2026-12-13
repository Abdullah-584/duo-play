package com.duoplay.app.core.util

import com.duoplay.app.domain.model.PlayerId

/**
 * Board helpers for the Phase 6 boards (Workstream D). Pure Kotlin,
 * no Android imports, so the standalone unit-test suite can assert
 * them. The engines themselves are untouched: these only read a board
 * to draw last-move tints, placement pops, flip pops and winning
 * lines — the same role as [TicTacToeBoard.kt] for Tic Tac Toe.
 */

/**
 * The cell that changed from empty to filled between two grid boards
 * — the last move, for the tint and the placement pop. Null when no
 * single cell was filled (reset, restore, or a replay that filled
 * several at once). Boards are row-major `List<List<PlayerId?>>`.
 */
fun gridLastMove(
    previous: List<List<PlayerId?>>,
    current: List<List<PlayerId?>>,
): Pair<Int, Int>? {
    if (previous.size != current.size) return null
    var found: Pair<Int, Int>? = null
    var count = 0
    for (row in current.indices) {
        val prevRow = previous.getOrNull(row) ?: return null
        val curRow = current[row]
        if (prevRow.size != curRow.size) return null
        for (col in curRow.indices) {
            if (prevRow[col] == null && curRow[col] != null) {
                found = row to col
                count++
            }
        }
    }
    return if (count == 1) found else null
}

/** Four-in-a-row directions: right, down, down-right, down-left. */
private val FOUR_DIRECTIONS: List<Pair<Int, Int>> = listOf(
    0 to 1,
    1 to 0,
    1 to 1,
    1 to -1,
)

/**
 * The four winning cells of a Connect Four board (6 rows x 7 cols),
 * or null when nobody has won yet. Scans the same directions as
 * [com.duoplay.app.domain.engine.ConnectFourEngine].
 */
fun connectFourWinningLine(board: List<List<PlayerId?>>): List<Pair<Int, Int>>? {
    if (board.size != 6 || board.any { it.size != 7 }) return null
    for (row in 0 until 6) {
        for (col in 0 until 7) {
            val player = board[row][col] ?: continue
            for ((dr, dc) in FOUR_DIRECTIONS) {
                val line = (0 until 4).map { i -> row + i * dr to col + i * dc }
                if (line.all { (r, c) -> r in 0 until 6 && c in 0 until 7 && board[r][c] == player }) {
                    return line
                }
            }
        }
    }
    return null
}

/** Five-in-a-row directions: right, down, down-right, down-left. */
private val FIVE_DIRECTIONS: List<Pair<Int, Int>> = FOUR_DIRECTIONS

/**
 * The row a Connect Four disc would land in if dropped in [column]
 * (the lowest empty row, 0-based from the top), or null when the
 * column is full or the board/column is out of range. Used for the
 * dashed drop-preview circle (v1.18 redesign, spec §4.5).
 */
fun connectFourLandingRow(board: List<List<PlayerId?>>, column: Int): Int? {
    if (board.size != 6 || board.any { it.size != 7 }) return null
    if (column !in 0 until 7) return null
    for (row in 5 downTo 0) {
        if (board[row][column] == null) return row
    }
    return null
}

/**
 * The five winning cells of a Gomoku board (15 rows x 15 cols), or
 * null when nobody has won yet.
 */
fun gomokuWinningLine(board: List<List<PlayerId?>>): List<Pair<Int, Int>>? {
    if (board.size != 15 || board.any { it.size != 15 }) return null
    for (row in 0 until 15) {
        for (col in 0 until 15) {
            val player = board[row][col] ?: continue
            for ((dr, dc) in FIVE_DIRECTIONS) {
                val line = (0 until 5).map { i -> row + i * dr to col + i * dc }
                if (line.all { (r, c) -> r in 0 until 15 && c in 0 until 15 && board[r][c] == player }) {
                    return line
                }
            }
        }
    }
    return null
}

/**
 * The cells whose owner changed between two Reversi boards — the
 * placed disc plus every disc the move flipped — for the flip pop.
 * Empty when the boards are the same size but nothing changed (a
 * pass) or the shapes differ (reset / restore).
 */
fun reversiChangedCells(
    previous: List<List<PlayerId?>>,
    current: List<List<PlayerId?>>,
): Set<Pair<Int, Int>> {
    if (previous.size != current.size) return emptySet()
    val changed = mutableSetOf<Pair<Int, Int>>()
    for (row in current.indices) {
        val prevRow = previous.getOrNull(row) ?: return emptySet()
        val curRow = current[row]
        if (prevRow.size != curRow.size) return emptySet()
        for (col in curRow.indices) {
            if (prevRow[col] != curRow[col]) changed += row to col
        }
    }
    return changed
}
