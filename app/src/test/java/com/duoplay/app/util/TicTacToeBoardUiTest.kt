package com.duoplay.app.util

import com.duoplay.app.core.util.ticTacToeLastMove
import com.duoplay.app.core.util.ticTacToeWinningLine
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Tic Tac Toe board helpers (Phase 6, Workstream C): the winning line
 * struck through the board and the last-move tint.
 */
class TicTacToeBoardUiTest {

    private fun board(vararg marks: Pair<Int, PlayerId>): List<PlayerId?> {
        val cells = MutableList<PlayerId?>(9) { null }
        for ((index, player) in marks) cells[index] = player
        return cells
    }

    @Test
    fun winningLineTopRow() {
        val cells = board(0 to PlayerId.ONE, 1 to PlayerId.ONE, 2 to PlayerId.ONE)
        assertEquals(listOf(0, 1, 2), ticTacToeWinningLine(cells))
    }

    @Test
    fun winningLineDiagonal() {
        val cells = board(0 to PlayerId.TWO, 4 to PlayerId.TWO, 8 to PlayerId.TWO)
        assertEquals(listOf(0, 4, 8), ticTacToeWinningLine(cells))
    }

    @Test
    fun winningLineColumn() {
        val cells = board(1 to PlayerId.ONE, 4 to PlayerId.ONE, 7 to PlayerId.ONE)
        assertEquals(listOf(1, 4, 7), ticTacToeWinningLine(cells))
    }

    @Test
    fun noWinningLineWithoutThreeInARow() {
        val cells = board(0 to PlayerId.ONE, 1 to PlayerId.ONE, 4 to PlayerId.TWO)
        assertNull(ticTacToeWinningLine(cells))
    }

    @Test
    fun noWinningLineOnEmptyBoard() {
        assertNull(ticTacToeWinningLine(List(9) { null }))
    }

    @Test
    fun noWinningLineOnWrongSizeBoard() {
        assertNull(ticTacToeWinningLine(List(4) { null }))
    }

    @Test
    fun lastMoveIsTheNewlyFilledCell() {
        val before = board(0 to PlayerId.ONE, 4 to PlayerId.TWO)
        val after = board(0 to PlayerId.ONE, 4 to PlayerId.TWO, 8 to PlayerId.ONE)
        assertEquals(8, ticTacToeLastMove(before, after))
    }

    @Test
    fun lastMoveIsNullOnResetOrReplay() {
        val before = board(0 to PlayerId.ONE, 4 to PlayerId.TWO)
        // Reset: everything cleared, nothing newly filled.
        assertNull(ticTacToeLastMove(before, List(9) { null }))
        // Replay from fresh: several cells filled at once.
        assertNull(ticTacToeLastMove(List(9) { null }, before))
        // No change at all.
        assertNull(ticTacToeLastMove(before, before))
    }
}
