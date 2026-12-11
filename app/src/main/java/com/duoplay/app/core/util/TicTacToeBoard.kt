package com.duoplay.app.core.util

import com.duoplay.app.domain.model.PlayerId

/**
 * Tic Tac Toe board helpers for the Phase 6 board (Workstream C).
 * Pure Kotlin, no Android imports, so the standalone unit-test suite
 * can assert them. The engine itself is untouched: these only read a
 * board to draw the winning line and the last-move tint.
 */

/** The 8 winning lines of a 3 by 3 board, row-major cell indices. */
val TIC_TAC_TOE_LINES: List<List<Int>> = listOf(
    listOf(0, 1, 2),
    listOf(3, 4, 5),
    listOf(6, 7, 8),
    listOf(0, 3, 6),
    listOf(1, 4, 7),
    listOf(2, 5, 8),
    listOf(0, 4, 8),
    listOf(2, 4, 6),
)

/** The winning line for [board], or null when nobody has won yet. */
fun ticTacToeWinningLine(board: List<PlayerId?>): List<Int>? {
    if (board.size != 9) return null
    return TIC_TAC_TOE_LINES.firstOrNull { line ->
        val first = board[line[0]]
        first != null && board[line[1]] == first && board[line[2]] == first
    }
}

/**
 * The cell that changed from empty to filled between two boards — the
 * last move, for the tint and the placement pop. Null when the boards
 * are the same size but no single cell was filled (reset, restore, or
 * a replay that filled several at once).
 */
fun ticTacToeLastMove(previous: List<PlayerId?>, current: List<PlayerId?>): Int? {
    if (previous.size != 9 || current.size != 9) return null
    val filled = (0..8).filter { previous[it] == null && current[it] != null }
    return if (filled.size == 1) filled[0] else null
}
