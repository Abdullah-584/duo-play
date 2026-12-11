package com.duoplay.app.engine

import com.duoplay.app.domain.engine.GomokuEngine
import com.duoplay.app.domain.engine.GomokuMove
import com.duoplay.app.domain.engine.GomokuState
import com.duoplay.app.domain.model.BotDifficulty
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class GomokuEngineTest {

    private val engine = GomokuEngine()

    private fun play(vararg moves: GomokuMove): GomokuState {
        var state = engine.newGame()
        for (move in moves) state = engine.applyMove(state, move)
        return state
    }

    /** Builds a board from explicit placements, ignoring turn order. */
    private fun boardState(vararg placements: Triple<Int, Int, PlayerId>): GomokuState {
        val board = List(15) { MutableList<PlayerId?>(15) { null } }
        for ((row, col, player) in placements) board[row][col] = player
        return GomokuState(board = board.map { it.toList() })
    }

    @Test
    fun horizontalWinDetected() {
        val state = boardState(
            Triple(7, 3, PlayerId.ONE), Triple(7, 4, PlayerId.ONE),
            Triple(7, 5, PlayerId.ONE), Triple(7, 6, PlayerId.ONE),
            Triple(7, 7, PlayerId.ONE),
        )
        assertEquals(PlayerId.ONE, engine.winner(state))
    }

    @Test
    fun verticalWinDetected() {
        val state = boardState(
            Triple(2, 9, PlayerId.TWO), Triple(3, 9, PlayerId.TWO),
            Triple(4, 9, PlayerId.TWO), Triple(5, 9, PlayerId.TWO),
            Triple(6, 9, PlayerId.TWO),
        )
        assertEquals(PlayerId.TWO, engine.winner(state))
    }

    @Test
    fun diagonalWinDetected() {
        val state = boardState(
            Triple(1, 1, PlayerId.ONE), Triple(2, 2, PlayerId.ONE),
            Triple(3, 3, PlayerId.ONE), Triple(4, 4, PlayerId.ONE),
            Triple(5, 5, PlayerId.ONE),
        )
        assertEquals(PlayerId.ONE, engine.winner(state))
    }

    @Test
    fun antiDiagonalWinDetected() {
        val state = boardState(
            Triple(1, 13, PlayerId.TWO), Triple(2, 12, PlayerId.TWO),
            Triple(3, 11, PlayerId.TWO), Triple(4, 10, PlayerId.TWO),
            Triple(5, 9, PlayerId.TWO),
        )
        assertEquals(PlayerId.TWO, engine.winner(state))
    }

    @Test
    fun sixInRowAlsoWins() {
        val state = boardState(
            Triple(0, 0, PlayerId.ONE), Triple(0, 1, PlayerId.ONE),
            Triple(0, 2, PlayerId.ONE), Triple(0, 3, PlayerId.ONE),
            Triple(0, 4, PlayerId.ONE), Triple(0, 5, PlayerId.ONE),
        )
        assertEquals(PlayerId.ONE, engine.winner(state))
    }

    @Test
    fun fourInRowDoesNotWin() {
        val state = boardState(
            Triple(7, 3, PlayerId.ONE), Triple(7, 4, PlayerId.ONE),
            Triple(7, 5, PlayerId.ONE), Triple(7, 6, PlayerId.ONE),
        )
        assertNull(engine.winner(state))
    }

    @Test
    fun drawOnFullBoardWithoutFiveInRow() {
        val board = List(15) { row ->
            List(15) { col ->
                if ((row + 2 * col) % 4 < 2) PlayerId.ONE else PlayerId.TWO
            }
        }
        val state = GomokuState(board = board)
        assertNull(engine.winner(state))
        assertTrue(engine.isDraw(state))
    }

    @Test
    fun occupiedCellMoveRejected() {
        val state = play(GomokuMove(7, 7))
        assertEquals(state, engine.applyMove(state, GomokuMove(7, 7)))
    }

    @Test
    fun outOfBoundsMoveRejected() {
        val state = engine.newGame()
        assertEquals(state, engine.applyMove(state, GomokuMove(15, 0)))
        assertEquals(state, engine.applyMove(state, GomokuMove(0, -1)))
    }

    @Test
    fun moveAfterGameOverRejected() {
        val state = play(
            GomokuMove(7, 3), GomokuMove(0, 0),
            GomokuMove(7, 4), GomokuMove(0, 1),
            GomokuMove(7, 5), GomokuMove(0, 2),
            GomokuMove(7, 6), GomokuMove(0, 3),
            GomokuMove(7, 7),
        )
        assertEquals(PlayerId.ONE, engine.winner(state))
        assertEquals(state, engine.applyMove(state, GomokuMove(1, 1)))
    }

    @Test
    fun freshBoardHas225ValidMoves() {
        assertEquals(225, engine.validMoves(engine.newGame()).size)
    }

    @Test
    fun botMoveIsLegal() {
        for (difficulty in BotDifficulty.entries) {
            val state = play(GomokuMove(7, 7), GomokuMove(7, 8))
            val move = engine.botMove(state, difficulty, Random(8))
            assertTrue(engine.validMoves(state).contains(move))
        }
    }

    @Test
    fun botTakesWinningMove() {
        val state = boardState(
            Triple(7, 3, PlayerId.ONE), Triple(7, 4, PlayerId.ONE),
            Triple(7, 5, PlayerId.ONE), Triple(7, 6, PlayerId.ONE),
            Triple(0, 0, PlayerId.TWO),
        ).copy(currentPlayer = PlayerId.ONE)
        val move = engine.botMove(state, BotDifficulty.HARD, Random(8))
        val after = engine.applyMove(state, move)
        assertEquals(PlayerId.ONE, engine.winner(after))
    }

    @Test
    fun botBlocksOpponentWin() {
        val state = boardState(
            Triple(7, 3, PlayerId.TWO), Triple(7, 4, PlayerId.TWO),
            Triple(7, 5, PlayerId.TWO), Triple(7, 6, PlayerId.TWO),
            Triple(0, 0, PlayerId.ONE),
        ).copy(currentPlayer = PlayerId.ONE)
        val move = engine.botMove(state, BotDifficulty.HARD, Random(8))
        assertTrue(move == GomokuMove(7, 2) || move == GomokuMove(7, 7))
        val after = engine.applyMove(state, move)
        assertNull(engine.winner(after))
    }

    @Test
    fun botPlaysCentreOnEmptyBoard() {
        val move = engine.botMove(engine.newGame(), BotDifficulty.MEDIUM, Random(8))
        assertEquals(GomokuMove(7, 7), move)
    }

    @Test
    fun newGameResetsState() {
        val played = play(GomokuMove(7, 7), GomokuMove(7, 8), GomokuMove(6, 6))
        assertEquals(PlayerId.ONE, played.board[7][7])
        val fresh = engine.newGame()
        assertTrue(fresh.board.all { row -> row.all { it == null } })
        assertEquals(PlayerId.ONE, fresh.currentPlayer)
        assertNull(fresh.winner)
        assertFalse(fresh.isDraw)
        assertEquals(225, engine.validMoves(fresh).size)
    }
}
