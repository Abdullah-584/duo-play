package com.duoplay.app.engine

import com.duoplay.app.domain.engine.ConnectFourEngine
import com.duoplay.app.domain.engine.ConnectFourMove
import com.duoplay.app.domain.engine.ConnectFourState
import com.duoplay.app.domain.model.BotDifficulty
import com.duoplay.app.domain.model.PlayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ConnectFourEngineTest {

    private val engine = ConnectFourEngine()

    private fun play(vararg columns: Int): ConnectFourState {
        var state = engine.newGame()
        for (column in columns) state = engine.applyMove(state, ConnectFourMove(column))
        return state
    }

    @Test
    fun horizontalWinDetected() {
        // ONE takes the bottom row of columns 0..3 while TWO fills column 6.
        val state = play(0, 6, 1, 6, 2, 6, 3)
        assertEquals(PlayerId.ONE, engine.winner(state))
    }

    @Test
    fun verticalWinDetected() {
        val state = play(0, 1, 0, 1, 0, 1, 0)
        assertEquals(PlayerId.ONE, engine.winner(state))
    }

    @Test
    fun diagonalWinDetected() {
        // Build a rising diagonal for ONE: (5,0) (4,1) (3,2) (2,3).
        val state = play(0, 1, 1, 2, 2, 3, 2, 3, 3, 6, 3)
        assertEquals(PlayerId.ONE, engine.winner(state))
    }

    @Test
    fun drawDetectedOnFullBoard() {
        val one = PlayerId.ONE
        val two = PlayerId.TWO
        val rows = listOf(
            listOf(one, two, one, two, one, two, one),
            listOf(one, two, one, two, one, two, one),
            listOf(one, two, one, two, one, two, one),
            listOf(two, one, two, one, two, one, two),
            listOf(two, one, two, one, two, one, two),
            listOf(two, one, two, one, two, one, two),
        )
        val state = ConnectFourState(board = rows)
        assertNull(engine.winner(state))
        assertTrue(engine.isDraw(state))
        assertTrue(engine.validMoves(state).isEmpty())
    }

    @Test
    fun discDropsToLowestEmptyRow() {
        val state = play(3, 3)
        assertEquals(PlayerId.ONE, state.board[5][3])
        assertEquals(PlayerId.TWO, state.board[4][3])
        assertNull(state.board[3][3])
    }

    @Test
    fun fullColumnMoveRejected() {
        var state = engine.newGame()
        repeat(6) { state = engine.applyMove(state, ConnectFourMove(0)) }
        assertEquals(state, engine.applyMove(state, ConnectFourMove(0)))
        assertFalse(engine.validMoves(state).any { it.column == 0 })
    }

    @Test
    fun outOfRangeMoveRejected() {
        val state = engine.newGame()
        assertEquals(state, engine.applyMove(state, ConnectFourMove(7)))
        assertEquals(state, engine.applyMove(state, ConnectFourMove(-1)))
    }

    @Test
    fun moveAfterGameOverRejected() {
        val state = play(0, 1, 0, 1, 0, 1, 0)
        assertEquals(state, engine.applyMove(state, ConnectFourMove(2)))
    }

    @Test
    fun playersAlternate() {
        val state = play(2)
        assertEquals(PlayerId.TWO, state.currentPlayer)
    }

    @Test
    fun botMoveIsLegal() {
        for (difficulty in BotDifficulty.entries) {
            val state = play(0, 1, 2)
            val move = engine.botMove(state, difficulty, Random(3))
            assertTrue(engine.validMoves(state).contains(move))
        }
    }

    @Test
    fun botTakesWinningMoveOnHard() {
        val state = play(0, 6, 1, 6, 2, 6)
        val move = engine.botMove(state, BotDifficulty.HARD, Random(3))
        assertEquals(ConnectFourMove(3), move)
    }

    @Test
    fun botBlocksOpponentWinOnHard() {
        // TWO has three discs stacked in column 6 and would win next; ONE has no
        // winning move of its own, so the bot must block in column 6.
        val state = play(0, 6, 1, 6, 4, 6)
        val move = engine.botMove(state, BotDifficulty.HARD, Random(3))
        assertEquals(ConnectFourMove(6), move)
    }

    @Test
    fun botPrefersCentreColumnOnEmptyBoardOnHard() {
        val move = engine.botMove(engine.newGame(), BotDifficulty.HARD, Random(3))
        assertEquals(ConnectFourMove(3), move)
    }

    @Test
    fun newGameResetsState() {
        val finished = play(0, 1, 0, 1, 0, 1, 0)
        assertEquals(PlayerId.ONE, engine.winner(finished))
        val fresh = engine.newGame()
        assertTrue(fresh.board.all { row -> row.all { it == null } })
        assertEquals(PlayerId.ONE, fresh.currentPlayer)
        assertNull(fresh.winner)
        assertFalse(fresh.isDraw)
        assertEquals(7, engine.validMoves(fresh).size)
    }
}
