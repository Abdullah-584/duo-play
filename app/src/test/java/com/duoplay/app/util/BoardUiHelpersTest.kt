package com.duoplay.app.util

import com.duoplay.app.core.util.connectFourWinningLine
import com.duoplay.app.core.util.gomokuWinningLine
import com.duoplay.app.core.util.gridLastMove
import com.duoplay.app.core.util.reversiChangedCells
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 6 board helpers (Workstream D): last-move, winning-line and
 * flip detection for the Connect Four, Gomoku and Reversi boards.
 * Pure Kotlin, runs in the standalone suite.
 */
class BoardUiHelpersTest {

    private fun emptyGrid(rows: Int, cols: Int): List<List<PlayerId?>> =
        List(rows) { List(cols) { null } }

    // ---- gridLastMove ----

    @Test
    fun gridLastMoveFindsSingleNewDisc() {
        val prev = emptyGrid(6, 7)
        val cur = emptyGrid(6, 7).mapIndexed { r, row ->
            row.mapIndexed { c, cell -> if (r == 5 && c == 3) PlayerId.ONE else cell }
        }
        assertEquals(5 to 3, gridLastMove(prev, cur))
    }

    @Test
    fun gridLastMoveIsNullOnReset() {
        val prev = emptyGrid(6, 7).mapIndexed { r, row ->
            row.mapIndexed { c, cell -> if (r == 5 && c == 3) PlayerId.ONE else cell }
        }
        assertNull(gridLastMove(prev, emptyGrid(6, 7)))
    }

    @Test
    fun gridLastMoveIsNullWhenSeveralCellsFill() {
        // An online replay that fills two discs at once has no single last move.
        val prev = emptyGrid(6, 7)
        val cur = emptyGrid(6, 7).mapIndexed { r, row ->
            row.mapIndexed { c, cell ->
                if ((r == 5 && c == 3) || (r == 5 && c == 4)) PlayerId.ONE else cell
            }
        }
        assertNull(gridLastMove(prev, cur))
    }

    @Test
    fun gridLastMoveIsNullOnShapeMismatch() {
        assertNull(gridLastMove(emptyGrid(6, 7), emptyGrid(8, 8)))
    }

    // ---- connectFourWinningLine ----

    @Test
    fun connectFourHorizontalWin() {
        val board = emptyGrid(6, 7).mapIndexed { r, row ->
            row.mapIndexed { c, cell ->
                if (r == 5 && c in 2..5) PlayerId.TWO else cell
            }
        }
        assertEquals(
            listOf(5 to 2, 5 to 3, 5 to 4, 5 to 5),
            connectFourWinningLine(board),
        )
    }

    @Test
    fun connectFourVerticalWin() {
        val board = emptyGrid(6, 7).mapIndexed { r, row ->
            row.mapIndexed { c, cell ->
                if (c == 0 && r in 2..5) PlayerId.ONE else cell
            }
        }
        assertEquals(
            listOf(2 to 0, 3 to 0, 4 to 0, 5 to 0),
            connectFourWinningLine(board),
        )
    }

    @Test
    fun connectFourDiagonalWin() {
        val board = emptyGrid(6, 7).mapIndexed { r, row ->
            row.mapIndexed { c, cell ->
                if (r - c == 2 && r in 2..5) PlayerId.ONE else cell
            }
        }
        assertEquals(
            listOf(2 to 0, 3 to 1, 4 to 2, 5 to 3),
            connectFourWinningLine(board),
        )
    }

    @Test
    fun connectFourNoWinForThree() {
        val board = emptyGrid(6, 7).mapIndexed { r, row ->
            row.mapIndexed { c, cell ->
                if (r == 5 && c in 2..4) PlayerId.ONE else cell
            }
        }
        assertNull(connectFourWinningLine(board))
    }

    @Test
    fun connectFourRejectsWrongShape() {
        assertNull(connectFourWinningLine(emptyGrid(8, 8)))
    }

    // ---- gomokuWinningLine ----

    @Test
    fun gomokuHorizontalWin() {
        val board = emptyGrid(15, 15).mapIndexed { r, row ->
            row.mapIndexed { c, cell ->
                if (r == 7 && c in 5..9) PlayerId.TWO else cell
            }
        }
        assertEquals(
            listOf(7 to 5, 7 to 6, 7 to 7, 7 to 8, 7 to 9),
            gomokuWinningLine(board),
        )
    }

    @Test
    fun gomokuDiagonalWin() {
        val board = emptyGrid(15, 15).mapIndexed { r, row ->
            row.mapIndexed { c, cell ->
                if (r == c && r in 3..7) PlayerId.ONE else cell
            }
        }
        assertEquals(
            listOf(3 to 3, 4 to 4, 5 to 5, 6 to 6, 7 to 7),
            gomokuWinningLine(board),
        )
    }

    @Test
    fun gomokuNoWinForFour() {
        val board = emptyGrid(15, 15).mapIndexed { r, row ->
            row.mapIndexed { c, cell ->
                if (r == 7 && c in 5..8) PlayerId.ONE else cell
            }
        }
        assertNull(gomokuWinningLine(board))
    }

    // ---- reversiChangedCells ----

    @Test
    fun reversiChangedCellsFindsPlacementAndFlips() {
        val prev = emptyGrid(8, 8).mapIndexed { r, row ->
            row.mapIndexed { c, cell ->
                when {
                    r == 3 && c == 3 -> PlayerId.TWO
                    r == 3 && c == 4 -> PlayerId.ONE
                    r == 4 && c == 3 -> PlayerId.ONE
                    r == 4 && c == 4 -> PlayerId.TWO
                    else -> cell
                }
            }
        }
        // Black (ONE) plays 3,2: flips 3,3 to ONE and places 3,2.
        val cur = prev.mapIndexed { r, row ->
            row.mapIndexed { c, cell ->
                when {
                    r == 3 && c == 2 -> PlayerId.ONE
                    r == 3 && c == 3 -> PlayerId.ONE
                    else -> cell
                }
            }
        }
        assertEquals(setOf(3 to 2, 3 to 3), reversiChangedCells(prev, cur))
    }

    @Test
    fun reversiChangedCellsEmptyOnPass() {
        val board = emptyGrid(8, 8)
        assertTrue(reversiChangedCells(board, board).isEmpty())
    }

    @Test
    fun reversiChangedCellsEmptyOnShapeMismatch() {
        assertTrue(reversiChangedCells(emptyGrid(8, 8), emptyGrid(6, 7)).isEmpty())
    }
}
