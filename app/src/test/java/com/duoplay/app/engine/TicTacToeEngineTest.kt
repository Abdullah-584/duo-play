package com.duoplay.app.engine

import com.duoplay.app.domain.engine.TicTacToeEngine
import com.duoplay.app.domain.engine.TicTacToeMove
import com.duoplay.app.domain.engine.TicTacToeState
import com.duoplay.app.domain.model.BotDifficulty
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TicTacToeEngineTest {

    private val engine = TicTacToeEngine()

    private fun play(vararg cells: Int): TicTacToeState {
        var state = engine.newGame()
        for (cell in cells) state = engine.applyMove(state, TicTacToeMove(cell))
        return state
    }

    @Test
    fun rowWinDetected() {
        val state = play(0, 3, 1, 4, 2)
        assertEquals(PlayerId.ONE, engine.winner(state))
        assertEquals(PlayerId.ONE, state.winner)
    }

    @Test
    fun columnWinDetected() {
        val state = play(0, 1, 3, 2, 6)
        assertEquals(PlayerId.ONE, engine.winner(state))
    }

    @Test
    fun diagonalWinDetected() {
        val state = play(0, 1, 4, 2, 8)
        assertEquals(PlayerId.ONE, engine.winner(state))
    }

    @Test
    fun secondPlayerWinDetected() {
        val state = play(0, 2, 1, 5, 3, 8)
        assertEquals(PlayerId.TWO, engine.winner(state))
    }

    @Test
    fun drawDetected() {
        val state = play(0, 1, 2, 4, 3, 5, 7, 6, 8)
        assertNull(engine.winner(state))
        assertTrue(engine.isDraw(state))
        assertTrue(state.isDraw)
    }

    @Test
    fun noWinnerOrDrawOnEmptyBoard() {
        val state = engine.newGame()
        assertNull(engine.winner(state))
        assertFalse(engine.isDraw(state))
    }

    @Test
    fun occupiedCellMoveRejected() {
        val state = play(0)
        val after = engine.applyMove(state, TicTacToeMove(0))
        assertEquals(state, after)
    }

    @Test
    fun outOfRangeMoveRejected() {
        val state = engine.newGame()
        assertEquals(state, engine.applyMove(state, TicTacToeMove(9)))
        assertEquals(state, engine.applyMove(state, TicTacToeMove(-1)))
    }

    @Test
    fun moveAfterGameOverRejected() {
        val state = play(0, 3, 1, 4, 2)
        assertEquals(state, engine.applyMove(state, TicTacToeMove(5)))
    }

    @Test
    fun playersAlternate() {
        val state = play(0)
        assertEquals(PlayerId.TWO, state.currentPlayer)
        assertEquals(PlayerId.ONE, state.board[0])
    }

    @Test
    fun validMovesShrinkAsBoardFills() {
        val state = play(0, 1, 2)
        assertEquals(6, engine.validMoves(state).size)
        assertTrue(engine.validMoves(state).none { it.cell in listOf(0, 1, 2) })
    }

    @Test
    fun botMoveIsLegal() {
        for (difficulty in BotDifficulty.entries) {
            val state = play(0, 4)
            val move = engine.botMove(state, difficulty, Random(7))
            assertTrue(engine.validMoves(state).contains(move))
        }
    }

    @Test
    fun botTakesWinningMoveOnHard() {
        val state = play(0, 3, 1, 4)
        val move = engine.botMove(state, BotDifficulty.HARD, Random(7))
        assertEquals(TicTacToeMove(2), move)
    }

    @Test
    fun botBlocksOpponentWinOnHard() {
        val state = play(0, 4, 8, 5)
        // TWO threatens 3, 4, 5; ONE must block cell 3.
        val move = engine.botMove(state, BotDifficulty.HARD, Random(7))
        assertEquals(TicTacToeMove(3), move)
    }

    @Test
    fun botPrefersCentreOnEmptyBoardOnHard() {
        val move = engine.botMove(engine.newGame(), BotDifficulty.HARD, Random(7))
        assertEquals(TicTacToeMove(4), move)
    }

    @Test
    fun newGameResetsState() {
        val finished = play(0, 3, 1, 4, 2)
        assertEquals(PlayerId.ONE, engine.winner(finished))
        val fresh = engine.newGame()
        assertEquals(List(9) { null }, fresh.board)
        assertEquals(PlayerId.ONE, fresh.currentPlayer)
        assertNull(fresh.winner)
        assertFalse(fresh.isDraw)
        assertEquals(9, engine.validMoves(fresh).size)
    }
}
